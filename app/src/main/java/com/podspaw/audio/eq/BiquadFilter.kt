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
        val scaledGain = band.gainDb * gainScale
        if (!band.enabled || kotlin.math.abs(scaledGain) < 1e-6) {
            return Coefficients(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
        }
        val safeFreq = band.freqHz.coerceIn(10.0, sampleRate * 0.49)
        val a = 10.0.pow(scaledGain / 40.0)
        val omega = 2.0 * PI * safeFreq / sampleRate
        val sn = sin(omega)
        val cs = cos(omega)
        val alpha = sn / (2.0 * band.q.coerceIn(0.1, 20.0))

        return when (band.type) {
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
    }

    /** Exact magnitude response in dB at [freqHz] using the digital z-plane evaluation. */
    fun magnitudeDb(coeff: Coefficients, freqHz: Double, sampleRate: Double = DEFAULT_SAMPLE_RATE): Double {
        val omega = 2.0 * PI * freqHz / sampleRate
        val cos1 = cos(omega)
        val sin1 = sin(omega)
        val cos2 = cos(2.0 * omega)
        val sin2 = sin(2.0 * omega)

        val numRe = coeff.b0 + coeff.b1 * cos1 + coeff.b2 * cos2
        val numIm = -(coeff.b1 * sin1 + coeff.b2 * sin2)
        val denRe = coeff.a0 + coeff.a1 * cos1 + coeff.a2 * cos2
        val denIm = -(coeff.a1 * sin1 + coeff.a2 * sin2)

        val numMagSq = numRe * numRe + numIm * numIm
        val denMagSq = (denRe * denRe + denIm * denIm).coerceAtLeast(1e-18)
        return 10.0 * log10((numMagSq / denMagSq).coerceAtLeast(1e-12))
    }

    /** Composite magnitude response of all enabled bands in dB (without preamp). */
    fun compositeMagnitudeDb(
        bands: List<PeqBand>,
        freqHz: Double,
        gainScale: Double = 1.0,
        sampleRate: Double = DEFAULT_SAMPLE_RATE,
    ): Double {
        var total = 0.0
        for (band in bands) {
            if (!band.enabled) continue
            total += magnitudeDb(coefficients(band, gainScale, sampleRate), freqHz, sampleRate)
        }
        return total
    }
}
