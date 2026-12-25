package com.podspaw

import com.podspaw.audio.eq.AutoEqParser
import com.podspaw.audio.eq.BiquadFilter
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.FilterType
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.audio.eq.PeqBand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BiquadAndAutoEqTest {

    @Test
    fun peakingFilterHitsTargetGainAtCenterFreq() {
        val band = PeqBand(FilterType.PEAKING, freqHz = 1000.0, gainDb = 3.5, q = 1.4)
        val coeff = BiquadFilter.coefficients(band)
        val dbAtCenter = BiquadFilter.magnitudeDb(coeff, 1000.0)
        assertEquals(3.5, dbAtCenter, 0.08)

        val dbFarLow = BiquadFilter.magnitudeDb(coeff, 40.0)
        assertEquals(0.0, dbFarLow, 0.15)
    }

    @Test
    fun lowShelfBoostsBassAndLeavesTrebleFlat() {
        val band = PeqBand(FilterType.LOW_SHELF, freqHz = 100.0, gainDb = 4.0, q = 0.7)
        val coeff = BiquadFilter.coefficients(band)
        assertTrue(BiquadFilter.magnitudeDb(coeff, 30.0) > 3.2)
        assertEquals(0.0, BiquadFilter.magnitudeDb(coeff, 10000.0), 0.15)
    }

    @Test
    fun highShelfCutsTrebleAndLeavesBassFlat() {
        val band = PeqBand(FilterType.HIGH_SHELF, freqHz = 8000.0, gainDb = -3.0, q = 0.75)
        val coeff = BiquadFilter.coefficients(band)
        assertEquals(0.0, BiquadFilter.magnitudeDb(coeff, 100.0), 0.1)
        assertTrue(BiquadFilter.magnitudeDb(coeff, 16000.0) < -2.0)
    }

    @Test
    fun disabledBandProducesZeroResponse() {
        val band = PeqBand(FilterType.PEAKING, freqHz = 1000.0, gainDb = 6.0, q = 1.0, enabled = false)
        assertEquals(0.0, BiquadFilter.compositeMagnitudeDb(listOf(band), 1000.0), 1e-6)
    }

    @Test
    fun projectorMapsTo127BandsWithSafePreampHeadroom() {
        val pro2 = BuiltInEqCatalog.defaultForModel("airpods_pro_2")
        val projected = GraphicEqProjector.project(pro2, intensityPercent = 100)
        assertEquals(127, projected.centerFrequenciesHz.size)
        assertEquals(127, projected.upperCutoffFrequenciesHz.size)
        assertEquals(127, projected.bandGainsDb.size)

        val maxGain = projected.bandGainsDb.maxOrNull() ?: 0.0
        assertTrue("Preamp must keep peak <= -0.5 dB", projected.preampDb + maxGain <= -0.49)
    }

    @Test
    fun intensityZeroFlattensCurveAndPreamp() {
        val pro3 = BuiltInEqCatalog.defaultForModel("airpods_pro_3")
        val projected = GraphicEqProjector.project(pro3, intensityPercent = 0)
        assertTrue(projected.bandGainsDb.all { kotlin.math.abs(it) < 1e-6 })
        assertEquals(0.0, projected.preampDb, 1e-6)
    }

    @Test
    fun pro3Jm1Tames8kHzPeakAndBassBloom() {
        val pro3 = BuiltInEqCatalog.defaultForModel("airpods_pro_3")
        val at8k = BiquadFilter.compositeMagnitudeDb(pro3.bands, 8000.0)
        val at60 = BiquadFilter.compositeMagnitudeDb(pro3.bands, 60.0)
        assertTrue("Expected Pro 3 8 kHz cut, got $at8k", at8k < -2.0)
        assertTrue("Expected Pro 3 sub-bass trim, got $at60", at60 < -1.0)
    }

    @Test
    fun autoEqParserRoundTripPreservesFilters() {
        val sample = """
            Preamp: -3.2 dB
            Filter 1: ON LSC Fc 105 Hz Gain -2.4 dB Q 0.70
            Filter 2: ON PK Fc 420 Hz Gain 1.8 dB Q 1.05
            Filter 3: OFF HSC Fc 11500 Hz Gain 1.2 dB Q 0.75
        """.trimIndent()

        val parsed = AutoEqParser.parse(sample, id = "test", name = "Test Profile")
        assertEquals(-3.2, parsed.preampDb, 0.01)
        assertEquals(3, parsed.bands.size)
        assertEquals(FilterType.LOW_SHELF, parsed.bands[0].type)
        assertEquals(false, parsed.bands[2].enabled)

        val exported = AutoEqParser.export(parsed)
        val reparsed = AutoEqParser.parse(exported, id = "test2", name = "Test Profile")
        assertEquals(parsed.bands.size, reparsed.bands.size)
        assertEquals(parsed.preampDb, reparsed.preampDb, 0.01)
        assertEquals(parsed.bands[1].freqHz, reparsed.bands[1].freqHz, 0.5)
        assertEquals(parsed.bands[1].gainDb, reparsed.bands[1].gainDb, 0.05)
    }
}
