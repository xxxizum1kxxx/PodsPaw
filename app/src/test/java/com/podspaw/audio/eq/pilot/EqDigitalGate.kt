package com.podspaw.audio.eq

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

internal data class ProjectionCheck(
    val rate: Int,
    val count: Int,
    val rms: Double,
    val worst: Double,
    val worstHz: Double,
    val minDb: Double,
    val peakDb: Double,
    val strictDb: Double,
    val pinkLu: Double,
    val capExcessDb: Double,
)

internal data class DigitalReview(
    val checks: List<ProjectionCheck>,
    val failures: List<String>,
    val warnings: List<String>,
) {
    val passed get() = failures.isEmpty()
}

/** Engineering gates for proposed factories only. These bounds do not describe the listener's ear. */
internal object EqDigitalGate {
    val budgets = linkedMapOf(127 to 0.10, 32 to 0.30, 16 to 0.50)
    val rates = listOf(44100, 48000)
    private val grid = GraphicEqProjector.centerFrequencies(12601)
    private val transitions = listOf(65, 160, 400, 2000, 3600, 4400, 4500, 6000, 6500, 7000, 7200, 9500, 10000)

    fun cap(coupling: AcousticCouplingClass, hz: Double): Double =
        coupling.maxPositiveBoostDbAt(hz) +
            if (coupling == AcousticCouplingClass.SEMI_OPEN_CONCHA && hz < 65.0) 0.05 else 0.0

    fun review(
        model: AutoEqProfile,
        balanced: Boolean = true,
        conflicts: List<IntRange> = emptyList(),
    ): DigitalReview {
        val failures = linkedSetOf<String>()
        val warnings = linkedSetOf<String>()
        val checks = mutableListOf<ProjectionCheck>()
        val coupling = model.couplingClass
        val active = model.bands.filter { it.enabled && it.gainDb != 0.0 }
        for (band in active) {
            if (band.q > coupling.maxQAt(band.freqHz)) failures.add("Q at ${band.freqHz} Hz")
        }
        for (rate in rates) {
            val response = EqResponse(model.bands, 100, PersonalTiltConfig(), coupling, rate.toDouble())
            val source = GraphicEqProjector.project(model, sampleRate = rate.toDouble())
            val continuous = DoubleArray(grid.size) { response.gainDb(grid[it]) }
            for ((count, budget) in budgets) {
                val gridModel = GraphicEqProjector.resampleToBandCount(source, count, rate)
                val gains = gridModel.bandGainsDb
                val edges = gridModel.upperCutoffFrequenciesHz
                var min = gains.min()
                var peak = gains.max()
                var maxError = 0.0
                var maxHz = 20.0
                var excess = 0.0
                var opposed = false
                fun inspect(hz: Double, exact: Double, band: Int): Double {
                    min = minOf(min, exact)
                    peak = maxOf(peak, exact)
                    excess = maxOf(excess, maxOf(gains[band], exact) - cap(coupling, hz))
                    if (conflicts.any { hz.toInt() in it } &&
                        maxOf(abs(exact), abs(gains[band])) > EqFitter.TAIL_DB
                    ) opposed = true
                    val error = abs(gains[band] - exact)
                    if (error > maxError) {
                        maxError = error
                        maxHz = hz
                    }
                    return error
                }
                // Nominal piecewise-constant bands expose a straddling band even when
                // its center lies on the more permissive side of a cap transition.
                var band = 0
                var sumSq = 0.0
                for (i in grid.indices) {
                    while (band < edges.lastIndex && grid[i] > edges[band]) band++
                    sumSq += inspect(grid[i], continuous[i], band).pow(2)
                }
                fun extra(hz: Double) {
                    if (hz !in 20.0..20000.0) return
                    val index = edges.indexOfFirst { it >= hz }
                    inspect(hz, response.gainDb(hz), index)
                }
                fun boundary(freq: Double) {
                    extra(Math.nextDown(freq))
                    extra(freq)
                    extra(Math.nextUp(freq))
                }
                transitions.forEach { boundary(it.toDouble()) }
                conflicts.forEach {
                    boundary(it.first.toDouble())
                    boundary(it.last + 1.0)
                }
                edges.forEach { boundary(it.toDouble()) }
                active.forEach { extra(it.freqHz) }
                gridModel.centerFrequenciesHz.forEach(::extra)
                val rms = sqrt(sumSq / grid.size)
                val label = "$rate/$count"
                if (opposed) failures.add("$label tail crosses conflicting region")
                if (excess > 1e-6) failures.add("$label coupling cap")
                if (rms > budget) failures.add("$label projection RMS")
                if (balanced && (min < -3.000001 || peak > 1.500001)) failures.add("$label Balanced range")
                if (balanced && gridModel.strictPreampDb < -2.000001) failures.add("$label preamp")
                if (gridModel.kWeightedLoudnessDeltaDb < -2.0) warnings.add("$label estimated loss over 2 LU")
                checks += ProjectionCheck(
                    rate, count, rms, maxError, maxHz, min, peak,
                    gridModel.strictPreampDb, gridModel.kWeightedLoudnessDeltaDb, excess,
                )
            }
        }
        return DigitalReview(checks, failures.toList(), warnings.toList())
    }
}
