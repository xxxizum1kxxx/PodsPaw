package com.podspaw.audio.eq

import kotlin.math.pow

/**
 * Continuous response of the editable EQ. Preset intensity applies once, before
 * personal tone. The guard sees the sum. Constant preamp is a separate stage.
 */
internal class EqResponse(
    bands: List<PeqBand>,
    intensityPercent: Int,
    tilt: PersonalTiltConfig,
    couplingClass: AcousticCouplingClass,
    val sampleRate: Double = BiquadFilter.DEFAULT_SAMPLE_RATE,
) {
    val scale = intensityPercent.coerceIn(0, 150) / 100.0
    val tone = tilt.sanitized()
    val extraBands = tone.toExtraBands(couplingClass)
    private val coefficients = BiquadFilter.precomputeCoefficients(bands, scale, sampleRate) +
        BiquadFilter.precomputeCoefficients(extraBands, 1.0, sampleRate)

    fun beforeGuardDb(freqHz: Double): Double =
        BiquadFilter.compositeMagnitudeDb(coefficients, freqHz, sampleRate) + tone.tiltOffsetDb(freqHz)

    fun guardedDb(freqHz: Double): Double = tone.applyTrebleGuard(freqHz, beforeGuardDb(freqHz))

    fun gainDb(freqHz: Double): Double = guardedDb(freqHz).coerceIn(-18.0, 18.0)

    fun sampleCurve(pointCount: Int, minFreqHz: Double = 20.0, maxFreqHz: Double = 20000.0): List<Pair<Double, Double>> {
        val ratio = maxFreqHz / minFreqHz
        val denom = (pointCount - 1).coerceAtLeast(1)
        return List(pointCount) { idx ->
            val freq = minFreqHz * ratio.pow(idx.toDouble() / denom)
            freq to gainDb(freq)
        }
    }

    /**
     * Solve a dragged band's gain against this response **excluding that band**.
     * A shelf contributes half its dB gain at its corner. Invert the monotone
     * treble guard after summing the other filters and personal tone.
     */
    fun gainForNodeDb(band: PeqBand, freqHz: Double, targetDb: Double): Double {
        if (scale == 0.0 || !band.enabled || !targetDb.isFinite()) return band.gainDb
        val baseDb = beforeGuardDb(freqHz)
        val factor = if (band.type == FilterType.PEAKING) scale else scale * 0.5
        var low = -12.0
        var high = 12.0
        repeat(18) {
            val middle = (low + high) * 0.5
            val responseDb = tone.applyTrebleGuard(freqHz, baseDb + middle * factor)
            if (responseDb < targetDb) low = middle else high = middle
        }
        return (low + high) * 0.5
    }
}
