package com.podspaw.audio.eq

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ln
import kotlin.math.pow

class EqTextExportTest {
    private val profile = BuiltInEqCatalog.defaultForModel("airpods_pro_3")

    @Test
    fun editorProjectionKeepsIntentionalImportedAttenuationAndLabelsFactoryStyles() {
        val original = AutoEqParser.parse(
            "Preamp: -9 dB\nFilter 1: ON PK Fc 1200 Hz Gain 1 dB Q 1",
            name = "Personal copy",
        )
        val live = GraphicEqProjector.project(original).preampDb
        assertTrue(live > -9.0)
        val text = AutoEqParser.export(original, preampDb = live)
        assertTrue(text.lineSequence().first().endsWith("Personal copy"))
        assertEquals(-9.0, AutoEqParser.parse(text).preampDb, 0.0)
        assertEquals(-10.0, AutoEqParser.parse(AutoEqParser.export(original, preampDb = -10.0)).preampDb, 0.0)
        val flat = AutoEqParser.export(original, preampDb = 0.0, intensityPercent = 0)
        assertEquals(0.0, AutoEqParser.parse(flat).preampDb, 0.0)
        val title = AutoEqParser.export(profile).lineSequence().first()
        assertTrue(title.endsWith("AirPods Pro 3 (Balanced)"))
        assertFalse(title.contains("5128"))
    }

    @Test
    fun peakBetweenCentersUsesRoundedPeqAndConservativePreamp() {
        val narrow = profile.copy(
            name = "My preset\nPreamp: 30 dB",
            bands = listOf(
                PeqBand(freqHz = 1027.894601, gainDb = 8.0123499, q = 19.996466),
                PeqBand(freqHz = 1030.012345, gainDb = 3.0, q = 17.0),
            ),
        )
        val text = AutoEqParser.export(narrow, preampDb = 4.0)
        assertEquals(1, text.lines().count { it.startsWith("Preamp:") })
        val parsed = AutoEqParser.parse(text)
        assertEquals(2, parsed.bands.size)
        assertEquals(8.01235, parsed.bands.first().gainDb, 1e-9)
        val coeffs = BiquadFilter.precomputeCoefficients(parsed.bands)
        val peak = (0..10000).maxOf { i -> BiquadFilter.compositeMagnitudeDb(coeffs, 1020.0 + i / 500.0) }
        assertTrue(parsed.preampDb + peak in -0.502..-0.499999)
        assertTrue(parsed.preampDb < GraphicEqProjector.project(narrow).strictPreampDb)
        val moreNegative = AutoEqParser.export(narrow, preampDb = -16.0032)
        assertEquals(-16.004, AutoEqParser.parse(moreNegative).preampDb, 1e-9)
    }

    @Test
    fun graphicOutputRepresentsTiltGuardAndClampsOnAnIndependentGrid() {
        val boosted = profile.copy(bands = listOf(PeqBand(freqHz = 8700.0, gainDb = 5.0, q = 2.2)))
        val saturated = profile.copy(bands = listOf(PeqBand(freqHz = 650.0, gainDb = 22.0, q = 0.5)))
        val guard = PersonalTiltConfig()
        val tilt = guard.copy(spectralTiltDbPerOct = -0.75f, bassShelfDb = 3f, presenceGainDb = 2f)
        for ((model, tone) in listOf(boosted to guard, saturated to guard, profile to tilt)) {
            val text = AutoEqParser.export(model, tilt = tone, intensityPercent = 150, sampleRateHz = 44100)
            assertTrue(text.contains("Sampled GraphicEQ"))
            assertFalse(text.contains("Filter 1:"))
            val response = EqResponse(model.bands, 150, tone, model.couplingClass, 44100.0)
            val points = text.substringAfter("GraphicEQ: ").split("; ").map {
                val (f, db) = it.split(" ")
                f.toDouble() to db.toDouble()
            }
            val preamp = text.substringAfter("Preamp: ").substringBefore(" dB").toDouble()
            assertTrue(points.maxOf { it.second } + preamp <= -0.499999)
            assertEquals(20.0, points.first().first, 0.0)
            assertEquals(20000.0, points.last().first, 0.0)
            var j = 1
            for (i in 0..15000) {
                val hz = 20.0 * 1000.0.pow(i / 15000.0)
                while (points[j].first < hz) j++
                val (f0, g0) = points[j - 1]
                val (f1, g1) = points[j]
                val gain = g0 + (g1 - g0) * ln(hz / f0) / ln(f1 / f0)
                assertEquals(response.gainDb(hz), gain, 0.01)
            }
        }
    }

    @Test
    fun inactiveGuardAndFlatCurvesStayParametric() {
        val cut = profile.copy(bands = listOf(PeqBand(freqHz = 8000.0, gainDb = -4.0)))
        val text = AutoEqParser.export(cut)
        assertTrue(text.contains("Filter 1: ON PK"))
        assertEquals(0.0, AutoEqParser.parse(text).preampDb, 0.0)
        val flat = AutoEqParser.export(profile, intensityPercent = 0)
        assertFalse(flat.contains("GraphicEQ:"))
        assertEquals(0.0, AutoEqParser.parse(flat).preampDb, 0.0)
    }
}
