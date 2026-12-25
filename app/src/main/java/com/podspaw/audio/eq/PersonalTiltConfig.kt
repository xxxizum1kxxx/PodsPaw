package com.podspaw.audio.eq

import kotlinx.serialization.Serializable
import kotlin.math.ln

/**
 * Listener-preference adjustments layered cleanly on top of any target compensation profile
 * (inspired by JM-1's preference bounds and B&K 5128 coupler safety practices).
 */
@Serializable
data class PersonalTiltConfig(
    /** Low-shelf bass adjustment at 105 Hz (Q = 0.71), -6.0 .. +6.0 dB. */
    val bassShelfDb: Float = 0f,
    /** Broadband spectral tilt pivoted at 1000 Hz, -1.2 .. +1.2 dB/octave. */
    val spectralTiltDbPerOct: Float = 0f,
    /** Clamps narrow positive boosts > +1.5 dB above 8 kHz to prevent 5128 coupler peak harshness. */
    val trebleSmoothAbove8kHz: Boolean = true,
) {
    fun sanitized(): PersonalTiltConfig = copy(
        bassShelfDb = if (bassShelfDb.isFinite()) bassShelfDb.coerceIn(-6f, 6f) else 0f,
        spectralTiltDbPerOct = if (spectralTiltDbPerOct.isFinite()) spectralTiltDbPerOct.coerceIn(-1.2f, 1.2f) else 0f,
    )

    fun toExtraBands(): List<PeqBand> {
        val safeBass = if (bassShelfDb.isFinite()) bassShelfDb.toDouble().coerceIn(-6.0, 6.0) else 0.0
        val extras = mutableListOf<PeqBand>()
        if (kotlin.math.abs(safeBass) > 0.05) {
            extras += PeqBand(
                type = FilterType.LOW_SHELF,
                freqHz = 105.0,
                gainDb = safeBass,
                q = 0.71,
            )
        }
        return extras
    }

    /** Computes broadband tilt offset in dB at [freqHz] pivoted around 1 kHz. */
    fun tiltOffsetDb(freqHz: Double): Double {
        if (!spectralTiltDbPerOct.isFinite() || kotlin.math.abs(spectralTiltDbPerOct) < 0.01f) return 0.0
        val safeFreq = (if (freqHz.isFinite()) freqHz else 1000.0).coerceIn(20.0, 20000.0)
        val octavesFrom1k = ln(safeFreq / 1000.0) / ln(2.0)
        val offset = spectralTiltDbPerOct.toDouble().coerceIn(-1.2, 1.2) * octavesFrom1k
        return if (offset.isFinite()) offset.coerceIn(-6.0, 6.0) else 0.0
    }

    /** Applies the optional >8 kHz positive boost guard cleanly. */
    fun applyTrebleGuard(freqHz: Double, gainDb: Double): Double {
        if (!gainDb.isFinite()) return 0.0
        if (!trebleSmoothAbove8kHz || !freqHz.isFinite() || freqHz < 8000.0 || gainDb <= 1.5) return gainDb
        return 1.5 + (gainDb - 1.5) * 0.25
    }
}
