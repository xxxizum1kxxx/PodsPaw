package com.podspaw.audio.eq

import org.junit.Assert.assertEquals
import org.junit.Test

class EqNodeTest {
    private val tone = PersonalTiltConfig(
        presenceGainDb = 1.25f,
        bassShelfDb = -1.5f,
        spectralTiltDbPerOct = 0.2f,
        trebleSmoothAbove8kHz = true,
    )

    @Test
    fun nodeGainRoundTripsWithPersonalToneAndGuardAtBothRates() {
        val other = listOf(PeqBand(freqHz = 7500.0, gainDb = 0.9))
        for (rate in listOf(44100.0, 48000.0)) for (strength in listOf(1, 50, 100, 150)) {
            val model = AcousticCouplingClass.SEMI_OPEN_CONCHA
            val base = EqResponse(other, strength, tone, model, rate)
            for (type in FilterType.entries) for (hz in listOf(100.0, 3700.0, 7600.0, 12000.0, 19000.0)) {
                for (gain in listOf(-5.0, 0.0, 5.0)) {
                    val band = PeqBand(type, hz, gain, 0.85)
                    val response = EqResponse(other + band, strength, tone, model, rate)
                    val y = response.gainDb(hz)
                    assertEquals(gain, base.gainForNodeDb(band.copy(gainDb = 0.0), hz, y), 0.0001)
                    val sampled = GraphicEqProjector.sampleCurve(other + band, strength, tone, 1, hz, hz, model, rate)
                    assertEquals(y, sampled.single().second, 1e-6)
                }
            }
        }
    }

    @Test
    fun zeroIntensityAndDisabledNodesKeepTheSavedGainAndUnreachableTargetsStayBounded() {
        val band = PeqBand(FilterType.HIGH_SHELF, 11000.0, 4.5)
        fun base(strength: Int) = EqResponse(emptyList(), strength, tone, AcousticCouplingClass.IN_EAR_OCCLUDED)
        assertEquals(4.5, base(0).gainForNodeDb(band, band.freqHz, 2.0), 0.0)
        assertEquals(4.5, base(100).gainForNodeDb(band.copy(enabled = false), band.freqHz, 2.0), 0.0)
        assertEquals(12.0, base(100).gainForNodeDb(band, band.freqHz, 14.0), 0.0001)
    }
}
