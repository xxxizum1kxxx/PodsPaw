package com.podspaw.audio.eq

import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Projects a parametric EQ profile (plus optional [PersonalTiltConfig]) onto **127 log-spaced bands**
 * (20 Hz – 20 kHz) with **exact AOSP `DynamicsProcessing.EqBand` geometric upper-edge cutoff frequencies**:
 *
 * Each band `i` covers `(upperCutoff[i - 1], upperCutoff[i]]`, where
 * `upperCutoff[i] = sqrt(center[i] * center[i + 1])` and `upperCutoff[126] = 24000 Hz`.
 * Passing center frequencies directly as `cutoffFrequency` (as in v0.1.0) shifts every band down
 * by half a band and truncates the top octave.
 */
object GraphicEqProjector {
    const val BAND_COUNT = 127
    private const val MIN_FREQ_HZ = 20.0
    private const val MAX_CENTER_HZ = 20000.0
    private const val TOP_CUTOFF_HZ = 24000.0f

    val CenterFrequenciesHz: DoubleArray = DoubleArray(BAND_COUNT) { i ->
        MIN_FREQ_HZ * (MAX_CENTER_HZ / MIN_FREQ_HZ).pow(i.toDouble() / (BAND_COUNT - 1))
    }

    val UpperCutoffFrequenciesHz: FloatArray = FloatArray(BAND_COUNT) { i ->
        if (i < BAND_COUNT - 1) {
            sqrt(CenterFrequenciesHz[i] * CenterFrequenciesHz[i + 1]).toFloat()
        } else {
            TOP_CUTOFF_HZ
        }
    }

    /** Legacy 31 ISO 1/3-octave centers retained for compact visualizations/tests. */
    val Iso31FrequenciesHz: DoubleArray = doubleArrayOf(
        20.0, 25.0, 31.5, 40.0, 50.0, 63.0, 80.0, 100.0, 125.0, 160.0,
        200.0, 250.0, 315.0, 400.0, 500.0, 630.0, 800.0, 1000.0, 1250.0, 1600.0,
        2000.0, 2500.0, 3150.0, 4000.0, 5000.0, 6300.0, 8000.0, 10000.0, 12500.0, 16000.0,
        20000.0,
    )

    data class ProjectedEq(
        val centerFrequenciesHz: DoubleArray,
        val upperCutoffFrequenciesHz: FloatArray,
        val bandGainsDb: DoubleArray,
        val preampDb: Double,
    ) {
        val frequenciesHz: DoubleArray get() = centerFrequenciesHz
    }

    fun project(
        profile: AutoEqProfile,
        intensityPercent: Int = 100,
        tilt: PersonalTiltConfig = PersonalTiltConfig(),
    ): ProjectedEq {
        val scale = intensityPercent.coerceIn(0, 150) / 100.0
        val effectiveBands = profile.bands + tilt.toExtraBands()
        val gains = DoubleArray(BAND_COUNT) { i ->
            val f = CenterFrequenciesHz[i]
            val raw = BiquadFilter.compositeMagnitudeDb(effectiveBands, f, gainScale = scale) +
                tilt.tiltOffsetDb(f)
            val guarded = tilt.applyTrebleGuard(f, raw)
            guarded.coerceIn(-18.0, 18.0)
        }
        val safePreamp = computeSafePreamp(gains)
        return ProjectedEq(
            centerFrequenciesHz = CenterFrequenciesHz,
            upperCutoffFrequenciesHz = UpperCutoffFrequenciesHz,
            bandGainsDb = gains,
            preampDb = safePreamp,
        )
    }

    /** Computes safe preamp gain so peak boost stays at or below -0.5 dBFS. */
    fun computeSafePreamp(bandGainsDb: DoubleArray): Double {
        val maxBoost = bandGainsDb.maxOrNull()?.let { max(0.0, it) } ?: 0.0
        return if (maxBoost <= 0.0) 0.0 else -(maxBoost + 0.5)
    }

    /** Dense log-spaced curve points for smooth Compose FR canvas rendering. */
    fun sampleCurve(
        bands: List<PeqBand>,
        intensityPercent: Int = 100,
        tilt: PersonalTiltConfig = PersonalTiltConfig(),
        pointCount: Int = 128,
        minFreqHz: Double = 20.0,
        maxFreqHz: Double = 20000.0,
    ): List<Pair<Double, Double>> {
        val scale = intensityPercent.coerceIn(0, 150) / 100.0
        val effectiveBands = bands + tilt.toExtraBands()
        val ratio = maxFreqHz / minFreqHz
        return List(pointCount) { idx ->
            val t = idx.toDouble() / (pointCount - 1).coerceAtLeast(1)
            val freq = minFreqHz * ratio.pow(t)
            val raw = BiquadFilter.compositeMagnitudeDb(effectiveBands, freq, gainScale = scale) +
                tilt.tiltOffsetDb(freq)
            freq to tilt.applyTrebleGuard(freq, raw)
        }
    }
}
