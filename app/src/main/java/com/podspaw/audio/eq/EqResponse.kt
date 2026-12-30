package com.podspaw.audio.eq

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
}
