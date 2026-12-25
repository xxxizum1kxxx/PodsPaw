package com.podspaw.audio.eq

import kotlin.math.max
import kotlin.math.pow

/**
 * Projects a parametric EQ profile onto 31 ISO 1/3-octave graphic EQ bands
 * (suitable for Android `DynamicsProcessing.Eq` PostEq) and computes safe
 * automatic preamp headroom to prevent digital clipping.
 */
object GraphicEqProjector {
    /** Standard 31 ISO 1/3-octave center frequencies (20 Hz – 20 kHz). */
    val Iso31FrequenciesHz: DoubleArray = doubleArrayOf(
        20.0, 25.0, 31.5, 40.0, 50.0, 63.0, 80.0, 100.0, 125.0, 160.0,
        200.0, 250.0, 315.0, 400.0, 500.0, 630.0, 800.0, 1000.0, 1250.0, 1600.0,
        2000.0, 2500.0, 3150.0, 4000.0, 5000.0, 6300.0, 8000.0, 10000.0, 12500.0, 16000.0,
        20000.0,
    )

    data class ProjectedEq(
        val frequenciesHz: DoubleArray,
        val bandGainsDb: DoubleArray,
        val preampDb: Double,
    )

    fun project(
        profile: AutoEqProfile,
        intensityPercent: Int = 100,
    ): ProjectedEq {
        val scale = (intensityPercent.coerceIn(0, 150)) / 100.0
        val gains = DoubleArray(Iso31FrequenciesHz.size) { i ->
            BiquadFilter.compositeMagnitudeDb(profile.bands, Iso31FrequenciesHz[i], gainScale = scale)
                .coerceIn(-18.0, 18.0)
        }
        val safePreamp = computeSafePreamp(gains)
        return ProjectedEq(
            frequenciesHz = Iso31FrequenciesHz,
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
        pointCount: Int = 128,
        minFreqHz: Double = 20.0,
        maxFreqHz: Double = 20000.0,
    ): List<Pair<Double, Double>> {
        val scale = (intensityPercent.coerceIn(0, 150)) / 100.0
        val ratio = maxFreqHz / minFreqHz
        return List(pointCount) { idx ->
            val t = idx.toDouble() / (pointCount - 1).coerceAtLeast(1)
            val freq = minFreqHz * ratio.pow(t)
            val db = BiquadFilter.compositeMagnitudeDb(bands, freq, gainScale = scale)
            freq to db
        }
    }
}
