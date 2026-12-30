package com.podspaw.audio.eq

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

internal object EvaluationGrid {
    val hz = GraphicEqProjector.centerFrequencies(253)
    val windows = listOf(40..6500, 100..6000, 60..8000, 20..16000)
    val regions = listOf(20..64, 65..99, 100..249, 250..499, 500..999, 1000..1999, 2000..3999,
        4000..6499, 6500..9999, 10000..15999, 16000..20000)

    fun indices(window: IntRange) = hz.indices.filter { hz[it] >= window.first && hz[it] < window.last + 1.0 }
    fun values(read: (Double) -> Double): DoubleArray = DoubleArray(hz.size) { read(hz[it]) }
    fun sample(projected: GraphicEqProjector.ProjectedEq) = values(projected::interpolateDb)

    /** Smooth contiguous overlap only. A gap cannot supply a sample or leak into another segment. */
    fun smooth(db: DoubleArray, coupling: AcousticCouplingClass): DoubleArray {
        require(db.size == hz.size)
        if (db.all { it.isFinite() }) return PsychoacousticEqSolver.smoothErb(hz, db, coupling)
        val out = DoubleArray(db.size) { Double.NaN }
        var i = 0
        while (i < db.size) {
            if (!db[i].isFinite()) {
                i++
                continue
            }
            val start = i
            while (i < db.size && db[i].isFinite()) i++
            val smoothed = PsychoacousticEqSolver.smoothErb(hz.copyOfRange(start, i), db.copyOfRange(start, i), coupling)
            smoothed.copyInto(out, destinationOffset = start)
        }
        return out
    }
}

internal data class EqScenario(
    val source: SourceRecord,
    val target: ReferenceRecord,
    val residualDb: DoubleArray, // raw minus reference, one broadband alignment, no EQ or preamp
    val label: String = source.id,
    val simulation: Boolean = false,
    val alignmentDb: Double = 0.0,
) {
    init {
        require(source.use == EvidenceUse.COMPARABLE || source.use == EvidenceUse.EXPLORATORY)
        require(source.rig == target.rig && source.rig != "unknown")
        require(source.model == target.model && source.coupling == target.coupling)
        require(residualDb.size == EvaluationGrid.hz.size)
    }

    val smoothDb by lazy { EvaluationGrid.smooth(residualDb, source.coupling) }

    /** Sensitivity perturbations only. Never give these independent measurement weight. */
    fun stress(): List<EqScenario> {
        val grid = EvaluationGrid.hz
        fun perturb(tag: String, shift: (Int, Double) -> Double) = copy(
            residualDb = DoubleArray(grid.size) { i ->
                if (residualDb[i].isFinite()) shift(i, grid[i]) else Double.NaN
            },
            label = "$label-$tag",
            simulation = true,
        )
        return listOf(-1, 1).flatMap { sign ->
            listOf(
                perturb("seal$sign") { i, f -> residualDb[i] + sign * 3.0 / (1.0 + (f / 125.0).pow(3)) },
                perturb("mode$sign") { i, f ->
                    residualDb[i] + sign * 1.5 * (ln(f / 750.0) / ln(6.0)).coerceIn(-1.0, 1.0)
                },
                perturb("resonance$sign") { i, f ->
                    // Move only high-frequency structure by four grid steps (about 12%).
                    val j = i + sign * 4
                    val mix = ((f - 4000.0) / 1500.0).coerceIn(0.0, 1.0)
                    if (mix == 0.0) residualDb[i]
                    else if (j !in grid.indices) Double.NaN
                    else residualDb[i] * (1.0 - mix) + residualDb[j] * mix
                },
            )
        }
    }

    companion object {
        fun align(
            source: SourceRecord,
            target: ReferenceRecord,
            raw: EvidenceCurve,
            reference: EvidenceCurve,
            wideAnchor: Boolean = false,
        ): EqScenario? {
            val diff = EvaluationGrid.values { raw.read(it) - reference.read(it) }
            val range = EvaluationGrid.indices(if (wideAnchor) 300..1500 else 500..1000)
            val available = range.map { diff[it] }.filter(Double::isFinite)
            if (available.size < range.size * 0.8) return null
            val offset = available.average()
            return EqScenario(
                source, target, DoubleArray(diff.size) { diff[it] - offset },
                label = source.id + if (wideAnchor) "-wide-anchor" else "",
                alignmentDb = offset,
            )
        }
    }
}

internal data class WindowScore(
    val overlap: Int,
    val total: Int,
    val centeredRms: Double?,
    val meanDb: Double?,
    val worstUnsmoothedDb: Double?,
) {
    val complete: Boolean get() = total > 0 && overlap == total
}

internal class EqResidual(scenario: EqScenario, applied: DoubleArray) {
    private val raw = DoubleArray(applied.size) { scenario.residualDb[it] + applied[it] }
    val smooth = EvaluationGrid.smooth(raw, scenario.source.coupling)

    fun score(window: IntRange): WindowScore {
        val all = EvaluationGrid.indices(window)
        val valid = all.filter { smooth[it].isFinite() }
        if (valid.isEmpty()) return WindowScore(0, all.size, null, null, null)
        val mean = valid.sumOf { smooth[it] } / valid.size
        val rms = sqrt(valid.sumOf { (smooth[it] - mean).pow(2) } / valid.size)
        return WindowScore(valid.size, all.size, rms, mean, valid.maxOf { abs(raw[it]) })
    }
}
