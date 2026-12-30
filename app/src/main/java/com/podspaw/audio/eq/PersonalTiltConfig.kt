package com.podspaw.audio.eq

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.ln

/**
 * Listener-preference adjustments layered cleanly on top of any target compensation profile,
 * spanning the three orthogonal preference dimensions from 5128/JM-1 research:
 * 1. Bass shelf (~105 Hz, or 115 Hz + 45 Hz excursion relief on semi-open concha earbuds)
 * 2. Ear-gain / vocal presence bell (2600 Hz, Q = 0.75)
 * 3. Broadband spectral tilt pivoted at 1000 Hz
 */
@Serializable
data class PersonalTiltConfig(
    /** Low-shelf bass adjustment (-6.0 .. +6.0 dB). */
    val bassShelfDb: Float = 0f,
    /** Broadband spectral tilt pivoted at 1000 Hz (-1.2 .. +1.2 dB/octave). */
    val spectralTiltDbPerOct: Float = 0f,
    /** Soft-knee sibilance / coupler-resonance boost guard starting smoothly above 6.5 kHz. */
    val trebleSmoothAbove8kHz: Boolean = true,
    /** Wide ear-gain / vocal presence bell at 2600 Hz (Q = 0.75), -4.5 .. +4.5 dB. */
    val presenceGainDb: Float = 0f,
    /** IEC 60268-1 program-weighted headroom when hardware lookahead limiter is active. */
    val smartHeadroom: Boolean = true,
    /** 0.0 LU ITU-R BS.1770-5 K-weighted loudness matching during manual A/B bypass. */
    val loudnessMatchedBypass: Boolean = true,
) {
    fun sanitized(): PersonalTiltConfig = copy(
        bassShelfDb = if (bassShelfDb.isFinite()) bassShelfDb.coerceIn(-6f, 6f) else 0f,
        spectralTiltDbPerOct = if (spectralTiltDbPerOct.isFinite()) spectralTiltDbPerOct.coerceIn(-1.2f, 1.2f) else 0f,
        presenceGainDb = if (presenceGainDb.isFinite()) presenceGainDb.coerceIn(-4.5f, 4.5f) else 0f,
    )

    fun toExtraBands(
        couplingClass: AcousticCouplingClass = AcousticCouplingClass.IN_EAR_OCCLUDED,
    ): List<PeqBand> {
        val safeBass = if (bassShelfDb.isFinite()) bassShelfDb.toDouble().coerceIn(-6.0, 6.0) else 0.0
        val safePresence = if (presenceGainDb.isFinite()) presenceGainDb.toDouble().coerceIn(-4.5, 4.5) else 0.0
        val extras = mutableListOf<PeqBand>()
        if (abs(safeBass) > 0.05) {
            if (couplingClass == AcousticCouplingClass.SEMI_OPEN_CONCHA && safeBass > 0.0) {
                // Shift positive bass shelf to 115 Hz mid-bass punch + 45 Hz excursion-relief counter-shelf
                extras += PeqBand(
                    type = FilterType.LOW_SHELF,
                    freqHz = 115.0,
                    gainDb = safeBass,
                    q = 0.71,
                )
                extras += PeqBand(
                    type = FilterType.LOW_SHELF,
                    freqHz = 45.0,
                    gainDb = (-safeBass * 0.65).coerceIn(-6.0, 0.0),
                    q = 0.71,
                )
            } else {
                extras += PeqBand(
                    type = FilterType.LOW_SHELF,
                    freqHz = 105.0,
                    gainDb = safeBass,
                    q = 0.71,
                )
            }
        }
        if (abs(safePresence) > 0.05) {
            extras += PeqBand(
                type = FilterType.PEAKING,
                freqHz = 2600.0,
                gainDb = safePresence,
                q = 0.75,
            )
        }
        return extras
    }

    /** Computes broadband tilt offset in dB at [freqHz] pivoted around 1 kHz. */
    fun tiltOffsetDb(freqHz: Double): Double {
        if (!spectralTiltDbPerOct.isFinite() || abs(spectralTiltDbPerOct) < 0.01f) return 0.0
        val safeFreq = (if (freqHz.isFinite()) freqHz else 1000.0).coerceIn(20.0, 20000.0)
        val octavesFrom1k = ln(safeFreq / 1000.0) / ln(2.0)
        val offset = spectralTiltDbPerOct.toDouble().coerceIn(-1.2, 1.2) * octavesFrom1k
        return if (offset.isFinite()) offset.coerceIn(-6.0, 6.0) else 0.0
    }

    /**
     * Smooth C1 soft-knee treble boost guard starting above 6.5 kHz and reaching full strength
     * at 8.5 kHz+. Preserves all negative cuts and gentle positive boosts <= 1.0 dB while
     * smoothly compressing excessive positive treble boosts (> +1.5 dB) at a 4:1 ratio.
     */
    fun applyTrebleGuard(freqHz: Double, gainDb: Double): Double {
        if (!gainDb.isFinite()) return 0.0
        if (!trebleSmoothAbove8kHz || !freqHz.isFinite() || freqHz <= 6500.0 || gainDb <= 1.0) return gainDb
        val freqT = ((ln(freqHz) - ln(6500.0)) / (ln(8500.0) - ln(6500.0))).coerceIn(0.0, 1.0)
        val freqWeight = freqT * freqT * (3.0 - 2.0 * freqT)
        val compressed = if (gainDb < 2.0) {
            val x = gainDb - 1.0
            gainDb - 0.375 * x * x
        } else {
            1.625 + (gainDb - 2.0) * 0.25
        }
        return gainDb + freqWeight * (compressed - gainDb)
    }
}
