package com.podspaw.audio.eq

import kotlinx.serialization.Serializable
import kotlin.math.ln

/**
 * Physical acoustic coupling taxonomy for AirPods models.
 *
 * Separates the lineup into three distinct ear-coupling regimes with different
 * B&K 5128 transfer targets, high-frequency anatomical variance, non-minimum-phase
 * cancellation zones, and low-frequency transducer excursion limits.
 */
@Serializable
enum class AcousticCouplingClass {
    /** Sealed silicone-tip in-ear monitors (AirPods Pro 1 / 2 / 3). */
    IN_EAR_OCCLUDED,

    /** Unsealed concha-coupled earbuds (AirPods 4 ANC, AirPods 1–4 open, AirPods 5). */
    SEMI_OPEN_CONCHA,

    /** Circum-aural over-ear headphones (AirPods Max Lightning / USB-C / Max 2). */
    OVER_EAR_CIRCUMAURAL;

    /** Maximum permitted biquad Q factor at [freqHz] to avoid fragile narrow-band inversion. */
    fun maxQAt(freqHz: Double): Double {
        val f = if (freqHz.isFinite()) freqHz.coerceIn(20.0, 20000.0) else 1000.0
        return when (this) {
            IN_EAR_OCCLUDED -> when {
                f < 4500.0 -> 1.75
                f < 9500.0 -> 1.85
                else -> 0.90
            }
            SEMI_OPEN_CONCHA -> if (f < 400.0) 1.15 else 1.25
            OVER_EAR_CIRCUMAURAL -> if (f in 4400.0..7200.0) 1.05 else 1.60
        }
    }

    /** Maximum permitted positive boost (dB) at [freqHz] given physical coupling uncertainty. */
    fun maxPositiveBoostDbAt(freqHz: Double): Double {
        val f = if (freqHz.isFinite()) freqHz.coerceIn(20.0, 20000.0) else 1000.0
        return when (this) {
            IN_EAR_OCCLUDED -> when {
                f < 4500.0 -> 3.4
                f < 6500.0 -> 1.8
                f < 10000.0 -> 0.8
                else -> 1.8
            }
            SEMI_OPEN_CONCHA -> when {
                f < 65.0 -> 0.0
                f <= 160.0 -> 2.8
                f < 2000.0 -> 2.4
                f <= 3600.0 -> 2.6
                f <= 6000.0 -> 1.2
                else -> 1.0
            }
            OVER_EAR_CIRCUMAURAL -> when {
                f in 4400.0..7000.0 -> 1.2
                f > 7000.0 -> 1.2
                else -> 3.4
            }
        }
    }

    /**
     * ERB-rate smoothing width sigma_ERB(f) reflecting auditory filter resolution below 4 kHz,
     * widened smoothly above 4 kHz by canal-length, concha-leakage, and pinna variance.
     */
    fun erbWidthFactorAt(freqHz: Double): Double {
        val f = if (freqHz.isFinite()) freqHz.coerceIn(20.0, 20000.0) else 1000.0
        val highT = if (f <= 4000.0) {
            0.0
        } else {
            (ln(f / 4000.0) / ln(12000.0 / 4000.0)).coerceIn(0.0, 1.0)
        }
        return when (this) {
            IN_EAR_OCCLUDED -> 1.0 + 1.4 * highT
            SEMI_OPEN_CONCHA -> 1.35 + 1.65 * highT
            OVER_EAR_CIRCUMAURAL -> 1.15 + 1.85 * highT
        }
    }

    companion object {
        fun fromModelKey(modelKey: String?): AcousticCouplingClass = when (modelKey?.trim()?.lowercase()) {
            "airpods_4_anc", "airpods_open" -> SEMI_OPEN_CONCHA
            "airpods_max" -> OVER_EAR_CIRCUMAURAL
            else -> IN_EAR_OCCLUDED
        }
    }
}
