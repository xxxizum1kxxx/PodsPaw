package com.podspaw.audio.eq

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * RBJ Audio EQ Cookbook biquad transfer-function evaluator.
 * Pure Kotlin math — zero Android dependencies, fully JVM unit-testable.
 */
object BiquadFilter {
    const val DEFAULT_SAMPLE_RATE = 48000.0

    data class Coefficients(
        val b0: Double,
        val b1: Double,
        val b2: Double,
        val a0: Double,
        val a1: Double,
        val a2: Double,
    )

    fun coefficients(
        band: PeqBand,
        gainScale: Double = 1.0,
        sampleRate: Double = DEFAULT_SAMPLE_RATE,
    ): Coefficients {
        val safeScale = if (gainScale.isFinite()) gainScale else 0.0
        val scaledGain = band.gainDb * safeScale
        if (!band.enabled || !scaledGain.isFinite() || kotlin.math.abs(scaledGain) < 1e-6) {
            return Coefficients(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
        }
        val safeFs = if (sampleRate.isFinite() && sampleRate > 1000.0) sampleRate else DEFAULT_SAMPLE_RATE
        val safeFreq = (if (band.freqHz.isFinite()) band.freqHz else 1000.0).coerceIn(10.0, safeFs * 0.49)
        val safeQ = (if (band.q.isFinite()) band.q else 1.0).coerceIn(0.1, 20.0)
        val a = 10.0.pow(scaledGain.coerceIn(-36.0, 36.0) / 40.0)
        val omega = 2.0 * PI * safeFreq / safeFs
        val sn = sin(omega)
        val cs = cos(omega)
        val alpha = sn / (2.0 * safeQ)

        val raw = when (band.type) {
            FilterType.PEAKING -> Coefficients(
                b0 = 1.0 + alpha * a,
                b1 = -2.0 * cs,
                b2 = 1.0 - alpha * a,
                a0 = 1.0 + alpha / a,
                a1 = -2.0 * cs,
                a2 = 1.0 - alpha / a,
            )

            FilterType.LOW_SHELF -> {
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                Coefficients(
                    b0 = a * ((a + 1.0) - (a - 1.0) * cs + twoSqrtAAlpha),
                    b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cs),
                    b2 = a * ((a + 1.0) - (a - 1.0) * cs - twoSqrtAAlpha),
                    a0 = (a + 1.0) + (a - 1.0) * cs + twoSqrtAAlpha,
                    a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cs),
                    a2 = (a + 1.0) + (a - 1.0) * cs - twoSqrtAAlpha,
                )
            }

            FilterType.HIGH_SHELF -> {
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                Coefficients(
                    b0 = a * ((a + 1.0) + (a - 1.0) * cs + twoSqrtAAlpha),
                    b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cs),
                    b2 = a * ((a + 1.0) + (a - 1.0) * cs - twoSqrtAAlpha),
                    a0 = (a + 1.0) - (a - 1.0) * cs + twoSqrtAAlpha,
                    a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cs),
                    a2 = (a + 1.0) - (a - 1.0) * cs - twoSqrtAAlpha,
                )
            }
        }
        return if (kotlin.math.abs(raw.a0) < 1e-12 || !raw.a0.isFinite()) {
            Coefficients(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
        } else {
            raw
        }
    }

    /**
     * Precomputes active biquad coefficients once per enabled band with non-negligible scaled gain.
     * Reuse the returned list across frequency sweeps to avoid recomputing filter coefficients per point.
     */
    fun precomputeCoefficients(
        bands: List<PeqBand>,
        gainScale: Double = 1.0,
        sampleRate: Double = DEFAULT_SAMPLE_RATE,
    ): List<Coefficients> {
        val safeScale = if (gainScale.isFinite()) gainScale else 0.0
        if (bands.isEmpty() || safeScale == 0.0) return emptyList()
        val result = ArrayList<Coefficients>(bands.size)
        for (i in bands.indices) {
            val band = bands[i]
            if (!band.enabled) continue
            val scaledGain = band.gainDb * safeScale
            if (!scaledGain.isFinite() || kotlin.math.abs(scaledGain) < 1e-6) continue
            result.add(coefficients(band, safeScale, sampleRate))
        }
        return result
    }

    private fun magnitudeDb(
        coeff: Coefficients,
        cos1: Double,
        sin1: Double,
        cos2: Double,
        sin2: Double,
    ): Double {
        val numRe = coeff.b0 + coeff.b1 * cos1 + coeff.b2 * cos2
        val numIm = -(coeff.b1 * sin1 + coeff.b2 * sin2)
        val denRe = coeff.a0 + coeff.a1 * cos1 + coeff.a2 * cos2
        val denIm = -(coeff.a1 * sin1 + coeff.a2 * sin2)

        val numMagSq = numRe * numRe + numIm * numIm
        val denMagSq = (denRe * denRe + denIm * denIm).coerceAtLeast(1e-18)
        val db = 10.0 * log10((numMagSq / denMagSq).coerceAtLeast(1e-12))
        return if (db.isFinite()) db else 0.0
    }

    /** Exact magnitude response in dB at [freqHz] using the digital z-plane evaluation. */
    fun magnitudeDb(coeff: Coefficients, freqHz: Double, sampleRate: Double = DEFAULT_SAMPLE_RATE): Double {
        val safeFs = if (sampleRate.isFinite() && sampleRate > 1000.0) sampleRate else DEFAULT_SAMPLE_RATE
        val safeFreq = (if (freqHz.isFinite()) freqHz else 1000.0).coerceIn(0.0, safeFs * 0.5)
        val omega = 2.0 * PI * safeFreq / safeFs
        val cos1 = cos(omega)
        val sin1 = sin(omega)
        val cos2 = 2.0 * cos1 * cos1 - 1.0
        val sin2 = 2.0 * sin1 * cos1
        return magnitudeDb(coeff, cos1, sin1, cos2, sin2)
    }

    /** Composite magnitude response in dB using precomputed active biquad coefficients. */
    fun compositeMagnitudeDb(
        precomputed: List<Coefficients>,
        freqHz: Double,
        sampleRate: Double = DEFAULT_SAMPLE_RATE,
    ): Double {
        if (precomputed.isEmpty()) return 0.0
        val safeFs = if (sampleRate.isFinite() && sampleRate > 1000.0) sampleRate else DEFAULT_SAMPLE_RATE
        val safeFreq = (if (freqHz.isFinite()) freqHz else 1000.0).coerceIn(0.0, safeFs * 0.5)
        val omega = 2.0 * PI * safeFreq / safeFs
        val cos1 = cos(omega)
        val sin1 = sin(omega)
        val cos2 = 2.0 * cos1 * cos1 - 1.0
        val sin2 = 2.0 * sin1 * cos1

        var total = 0.0
        for (i in precomputed.indices) {
            total += magnitudeDb(precomputed[i], cos1, sin1, cos2, sin2)
        }
        return total
    }

    /** Composite magnitude response of all enabled bands in dB (without preamp). */
    fun compositeMagnitudeDb(
        bands: List<PeqBand>,
        freqHz: Double,
        gainScale: Double = 1.0,
        sampleRate: Double = DEFAULT_SAMPLE_RATE,
    ): Double {
        val safeScale = if (gainScale.isFinite()) gainScale else 0.0
        if (bands.isEmpty() || safeScale == 0.0) return 0.0
        val safeFs = if (sampleRate.isFinite() && sampleRate > 1000.0) sampleRate else DEFAULT_SAMPLE_RATE
        val safeFreq = (if (freqHz.isFinite()) freqHz else 1000.0).coerceIn(0.0, safeFs * 0.5)
        val omega = 2.0 * PI * safeFreq / safeFs
        val cos1 = cos(omega)
        val sin1 = sin(omega)
        val cos2 = 2.0 * cos1 * cos1 - 1.0
        val sin2 = 2.0 * sin1 * cos1

        var total = 0.0
        for (i in bands.indices) {
            val band = bands[i]
            if (!band.enabled) continue
            val scaledGain = band.gainDb * safeScale
            if (!scaledGain.isFinite() || kotlin.math.abs(scaledGain) < 1e-6) continue
            total += magnitudeDb(coefficients(band, safeScale, safeFs), cos1, sin1, cos2, sin2)
        }
        return total
    }
}
