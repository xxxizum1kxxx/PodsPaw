package com.podspaw

import com.podspaw.audio.eq.AutoEqParser
import com.podspaw.audio.eq.BiquadFilter
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.FilterType
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.audio.eq.PeqBand
import com.podspaw.audio.eq.PersonalTiltConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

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
    fun disabledAndZeroGainBandsProduceZeroResponse() {
        val disabled = PeqBand(FilterType.PEAKING, freqHz = 1000.0, gainDb = 6.0, q = 1.0, enabled = false)
        assertEquals(0.0, BiquadFilter.compositeMagnitudeDb(listOf(disabled), 1000.0), 1e-6)

        val zeroGain = PeqBand(FilterType.PEAKING, freqHz = 1000.0, gainDb = 0.0, q = 1.4)
        for (f in listOf(20.0, 200.0, 1000.0, 8000.0, 18000.0)) {
            assertEquals(0.0, BiquadFilter.compositeMagnitudeDb(listOf(zeroGain), f), 1e-5)
        }
    }

    @Test
    fun dynamicsProcessingUpperCutoffsUseExactGeometricMidpointWithZeroShift() {
        val centers = GraphicEqProjector.CenterFrequenciesHz
        val cutoffs = GraphicEqProjector.UpperCutoffFrequenciesHz
        assertEquals(127, centers.size)
        assertEquals(127, cutoffs.size)
        for (i in 0 until cutoffs.lastIndex) {
            val expected = sqrt(centers[i] * centers[i + 1]).toFloat()
            assertEquals("Band $i cutoff must equal geometric midpoint", expected, cutoffs[i], 0.01f)
            assertTrue("Band $i cutoff must exceed center (no half-band downshift)", cutoffs[i] > centers[i].toFloat())
            assertTrue("Band $i cutoff must stay below next center", cutoffs[i] < centers[i + 1].toFloat())
        }
        assertEquals(24000f, cutoffs.last(), 1f)
    }

    @Test
    fun builtInCatalogProfilesAreValidAndKeepSafeHeadroom() {
        val profiles = BuiltInEqCatalog.all
        assertTrue(profiles.isNotEmpty())
        assertEquals("Profile IDs must be unique", profiles.size, profiles.map { it.id }.toSet().size)
        for (model in listOf("airpods_pro_1", "airpods_pro_2", "airpods_pro_3", "airpods_4_anc", "airpods_open", "airpods_max")) {
            val forModel = BuiltInEqCatalog.forModel(model)
            assertEquals("Expected 4 presets for $model", 4, forModel.size)
        }
        for (profile in profiles) {
            assertTrue("${profile.id}: must have bands", profile.bands.isNotEmpty())
            assertTrue("${profile.id}: must have source note", profile.sourceNote.isNotBlank())
            for (b in profile.bands) {
                assertTrue("${profile.id}: freq ${b.freqHz} out of range", b.freqHz in 20.0..20000.0)
                assertTrue("${profile.id}: gain ${b.gainDb} non-finite", b.gainDb.isFinite() && abs(b.gainDb) <= 18.0)
                assertTrue("${profile.id}: q ${b.q} must be positive", b.q > 0.0)
            }
            val projected = GraphicEqProjector.project(profile, intensityPercent = 100)
            val maxGain = projected.bandGainsDb.maxOrNull() ?: 0.0
            assertTrue(
                "${profile.id}: projected strictPreamp ${projected.strictPreampDb} + maxGain $maxGain must be <= -0.49 dB",
                projected.strictPreampDb + maxGain <= -0.49,
            )
            assertTrue(
                "${profile.id}: projected smart preamp ${projected.preampDb} must stay >= strictPreamp ${projected.strictPreampDb}",
                projected.preampDb >= projected.strictPreampDb - 1e-6,
            )
            assertTrue(
                "${profile.id}: catalog preampDb ${profile.preampDb} + maxGain $maxGain must be <= -0.49 dB",
                profile.preampDb + maxGain <= -0.49,
            )
        }
    }

    @Test
    fun safeUpperCutoffsClampCleanlyFor44100HzHal() {
        val cutoffs44k = GraphicEqProjector.safeUpperCutoffsForSampleRate(44100)
        assertEquals(127, cutoffs44k.size)
        assertEquals(22050f, cutoffs44k.last(), 1f)
        for (i in 0 until cutoffs44k.lastIndex) {
            assertTrue("Cutoff[$i] must be < Cutoff[${i + 1}]", cutoffs44k[i] < cutoffs44k[i + 1])
        }
        val cutoffs48k = GraphicEqProjector.safeUpperCutoffsForSampleRate(48000)
        assertEquals(24000f, cutoffs48k.last(), 1f)
    }

    @Test
    fun intensityZeroFlattensTargetWhilePreservingPersonalTilt() {
        val pro3 = BuiltInEqCatalog.defaultForModel("airpods_pro_3")
        val flat = GraphicEqProjector.project(pro3, intensityPercent = 0)
        assertTrue(flat.bandGainsDb.all { abs(it) < 1e-6 })
        assertEquals(0.0, flat.preampDb, 1e-6)

        val tilted = GraphicEqProjector.project(
            pro3,
            intensityPercent = 0,
            tilt = com.podspaw.audio.eq.PersonalTiltConfig(bassShelfDb = 3.0f),
        )
        assertTrue("Personal bass shelf must remain active at 0% target intensity", tilted.bandGainsDb[0] > 2.0)
    }

    @Test
    fun graphicEqFormatParsesIntoFittedPeqBandsWithSafePreamp() {
        val graphic = "GraphicEQ: 20 -3.0; 60 -2.0; 200 -0.5; 1000 0.0; 3000 2.5; 8000 -2.0; 16000 1.0"
        val parsed = AutoEqParser.parse(graphic, id = "g1", name = "Wavelet Test")
        assertTrue("Expected fitted PEQ bands from GraphicEQ input", parsed.bands.isNotEmpty())
        val peak = GraphicEqProjector.project(parsed, intensityPercent = 100).bandGainsDb.maxOrNull() ?: 0.0
        assertTrue("Auto preamp must preserve headroom: preamp=${parsed.preampDb}, peak=$peak", parsed.preampDb + peak <= -0.49)
    }

    @Test
    fun pro3Jm1Tames8kHzPeakAndKeepsBassTrimGentle() {
        val pro3 = BuiltInEqCatalog.defaultForModel("airpods_pro_3")
        val at8k2 = BiquadFilter.compositeMagnitudeDb(pro3.bands, 8200.0)
        val at60 = BiquadFilter.compositeMagnitudeDb(pro3.bands, 60.0)
        val at155 = BiquadFilter.compositeMagnitudeDb(pro3.bands, 155.0)
        val at480 = BiquadFilter.compositeMagnitudeDb(pro3.bands, 480.0)
        assertTrue("Expected Pro 3 8.2 kHz cut < -3.2 dB, got $at8k2", at8k2 < -3.2)
        assertTrue("Expected Pro 3 60 Hz sub-bass weight preserved in [-0.4, +0.5] dB, got $at60", at60 in -0.4..0.5)
        assertTrue("Expected Pro 3 155 Hz upper-bass bloom cleaned (< -0.7 dB), got $at155", at155 < -0.7)
        assertTrue("Expected Pro 3 480 Hz lower-mid body fill > +2.0 dB, got $at480", at480 > 2.0)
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

    @Test
    fun autoEqParserExportIncludesStrictPreampPresenceTiltBassShelfAndHeaderMetadata() {
        val profile = BuiltInEqCatalog.defaultForModel("airpods_pro_2")
        val tilt = PersonalTiltConfig(
            bassShelfDb = 3.0f,
            presenceGainDb = 1.5f,
            spectralTiltDbPerOct = -0.45f,
            trebleSmoothAbove8kHz = true,
            smartHeadroom = true,
        )
        val projected = GraphicEqProjector.project(profile, intensityPercent = 120, tilt = tilt)

        // Even when passed smart preampDb, desktop APO export must enforce strictPreampDb
        val exported = AutoEqParser.export(
            profile = profile,
            preampDb = projected.preampDb,
            tilt = tilt,
            intensityPercent = 120,
        )

        assertTrue(exported.contains("# Intensity: 120%"))
        assertTrue(exported.contains("Presence (2.6 kHz): +1.5 dB"))
        assertTrue(exported.contains("Spectral tilt: -0.45 dB/oct"))
        assertTrue(exported.contains("Treble guard (>6.5 kHz): ON"))
        assertTrue(exported.contains("# K-weighted loudness"))
        assertTrue(exported.contains("GraphicEQ:"))
        assertTrue(exported.contains("Max log interpolation error"))
        val refit = AutoEqParser.parse(exported)
        assertTrue(refit.preampDb <= projected.strictPreampDb + 0.01)
        assertTrue(refit.sourceNote.contains("fit"))

        // With only representable personal filters the exported PEQ is still editable.
        val plain = tilt.copy(spectralTiltDbPerOct = 0f, trebleSmoothAbove8kHz = false)
        val reparsed = AutoEqParser.parse(AutoEqParser.export(profile, tilt = plain, intensityPercent = 120))
        assertEquals(profile.bands.size + 2, reparsed.bands.size)
        // Profile bands are scaled by intensityPercent (120%) while personal tilt bands remain unscaled
        assertEquals(profile.bands.first().gainDb * 1.2, reparsed.bands.first().gainDb, 0.1)
        val appendedBassShelf = reparsed.bands[reparsed.bands.size - 2]
        assertEquals(FilterType.LOW_SHELF, appendedBassShelf.type)
        assertEquals(105.0, appendedBassShelf.freqHz, 0.1)
        assertEquals(3.0, appendedBassShelf.gainDb, 0.1)
        val appendedPresence = reparsed.bands.last()
        assertEquals(FilterType.PEAKING, appendedPresence.type)
        assertEquals(2600.0, appendedPresence.freqHz, 0.1)
        assertEquals(1.5, appendedPresence.gainDb, 0.1)
        assertEquals(0.75, appendedPresence.q, 0.01)
    }

    @Test
    fun autoEqParserRejectsBlankOrInvalidTextAndGeneratesUniqueIds() {
        assertTrue(AutoEqParser.parse("   \n  ").bands.isEmpty())
        assertTrue(AutoEqParser.parse("# comment only\nnot a filter line").bands.isEmpty())

        val valid = "Filter 1: ON PK Fc 1000 Hz Gain 2.0 dB Q 1.40"
        val first = AutoEqParser.parse(valid)
        val second = AutoEqParser.parse(valid)
        assertNotEquals(first.id, second.id)
    }

    private fun referenceMagnitudeDb(
        coeff: BiquadFilter.Coefficients,
        freqHz: Double,
        sampleRate: Double = BiquadFilter.DEFAULT_SAMPLE_RATE,
    ): Double {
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

    @Test
    fun precomputedDoubleAngleEvaluationMatchesReferenceWithin1e9Db() {
        val bands = listOf(
            PeqBand(FilterType.LOW_SHELF, freqHz = 85.0, gainDb = 4.2, q = 0.71),
            PeqBand(FilterType.PEAKING, freqHz = 320.0, gainDb = -2.8, q = 1.4),
            PeqBand(FilterType.PEAKING, freqHz = 2800.0, gainDb = 3.6, q = 2.1),
            PeqBand(FilterType.PEAKING, freqHz = 6400.0, gainDb = -4.5, q = 3.5),
            PeqBand(FilterType.HIGH_SHELF, freqHz = 11500.0, gainDb = 2.4, q = 0.75),
            PeqBand(FilterType.PEAKING, freqHz = 1000.0, gainDb = 5.0, q = 1.0, enabled = false),
            PeqBand(FilterType.PEAKING, freqHz = 500.0, gainDb = 0.0, q = 1.2, enabled = true),
        )
        val gainScale = 1.15
        val sampleRate = BiquadFilter.DEFAULT_SAMPLE_RATE
        val precomputed = BiquadFilter.precomputeCoefficients(bands, gainScale = gainScale, sampleRate = sampleRate)
        assertEquals(5, precomputed.size)

        val freqs = List(128) { idx ->
            20.0 * (20000.0 / 20.0).pow(idx.toDouble() / 127.0)
        }
        for (freq in freqs) {
            val expected = bands.filter { it.enabled }.sumOf { band ->
                referenceMagnitudeDb(BiquadFilter.coefficients(band, gainScale, sampleRate), freq, sampleRate)
            }
            val actualPrecomputed = BiquadFilter.compositeMagnitudeDb(precomputed, freq, sampleRate)
            val actualDirect = BiquadFilter.compositeMagnitudeDb(bands, freq, gainScale, sampleRate)
            assertEquals("Precomputed parity mismatch at $freq Hz", expected, actualPrecomputed, 1e-9)
            assertEquals("Direct composite parity mismatch at $freq Hz", expected, actualDirect, 1e-9)
        }

        // Also check single-band magnitudeDb parity for each filter type across 20 Hz..20 kHz
        for (band in bands.take(5)) {
            val coeff = BiquadFilter.coefficients(band, gainScale, sampleRate)
            for (freq in listOf(20.0, 50.0, 100.0, 500.0, 1000.0, 4000.0, 10000.0, 20000.0)) {
                val expected = referenceMagnitudeDb(coeff, freq, sampleRate)
                val actual = BiquadFilter.magnitudeDb(coeff, freq, sampleRate)
                assertEquals("${band.type} magnitudeDb parity mismatch at $freq Hz", expected, actual, 1e-9)
            }
        }
    }

    @Test
    fun edgeCasesZeroIntensityDisabledEmptyBandsAndSinglePointCurve() {
        val activeBands = listOf(
            PeqBand(FilterType.LOW_SHELF, freqHz = 100.0, gainDb = 3.0, q = 0.71),
            PeqBand(FilterType.PEAKING, freqHz = 2500.0, gainDb = -2.5, q = 1.5),
            PeqBand(FilterType.HIGH_SHELF, freqHz = 10000.0, gainDb = 2.0, q = 0.75),
        )
        val disabledBands = activeBands.map { it.copy(enabled = false) }
        val baseProfile = BuiltInEqCatalog.defaultForModel("airpods_pro_2")

        // intensityPercent = 0
        assertTrue(BiquadFilter.precomputeCoefficients(activeBands, gainScale = 0.0).isEmpty())
        val zeroIntensityCurve = GraphicEqProjector.sampleCurve(activeBands, intensityPercent = 0, pointCount = 64)
        assertEquals(64, zeroIntensityCurve.size)
        assertTrue(zeroIntensityCurve.all { (_, db) -> abs(db) < 1e-12 })

        // All bands disabled
        assertTrue(BiquadFilter.precomputeCoefficients(disabledBands).isEmpty())
        assertEquals(0.0, BiquadFilter.compositeMagnitudeDb(disabledBands, 1000.0), 1e-12)
        assertEquals(0.0, GraphicEqProjector.computeSafePreamp(disabledBands), 1e-12)
        val disabledProjected = GraphicEqProjector.project(baseProfile.copy(bands = disabledBands), intensityPercent = 100)
        assertEquals(GraphicEqProjector.BAND_COUNT, disabledProjected.bandGainsDb.size)
        assertTrue(disabledProjected.bandGainsDb.all { it == 0.0 })
        assertEquals(0.0, disabledProjected.preampDb, 1e-12)
        val disabledCurve = GraphicEqProjector.sampleCurve(disabledBands, intensityPercent = 100, pointCount = 32)
        assertEquals(32, disabledCurve.size)
        assertTrue(disabledCurve.all { (_, db) -> db == 0.0 })

        // Empty band lists
        val emptyBands = emptyList<PeqBand>()
        assertTrue(BiquadFilter.precomputeCoefficients(emptyBands).isEmpty())
        assertEquals(0.0, BiquadFilter.compositeMagnitudeDb(emptyBands, 1000.0), 1e-12)
        assertEquals(0.0, BiquadFilter.compositeMagnitudeDb(emptyList<BiquadFilter.Coefficients>(), 1000.0), 1e-12)
        assertEquals(0.0, GraphicEqProjector.computeSafePreamp(emptyBands), 1e-12)
        val emptyProjected = GraphicEqProjector.project(baseProfile.copy(bands = emptyBands), intensityPercent = 100)
        assertTrue(emptyProjected.bandGainsDb.all { it == 0.0 })
        assertEquals(0.0, emptyProjected.preampDb, 1e-12)
        val emptyCurve = GraphicEqProjector.sampleCurve(emptyBands, intensityPercent = 100, pointCount = 16)
        assertEquals(16, emptyCurve.size)
        assertTrue(emptyCurve.all { (_, db) -> db == 0.0 })

        // sampleCurve with pointCount = 1
        val singlePoint = GraphicEqProjector.sampleCurve(activeBands, intensityPercent = 100, pointCount = 1)
        assertEquals(1, singlePoint.size)
        assertEquals(20.0, singlePoint[0].first, 1e-9)
        assertTrue(singlePoint[0].second.isFinite())

        val singlePointZero = GraphicEqProjector.sampleCurve(emptyBands, intensityPercent = 100, pointCount = 1)
        assertEquals(1, singlePointZero.size)
        assertEquals(20.0, singlePointZero[0].first, 1e-9)
        assertEquals(0.0, singlePointZero[0].second, 1e-12)
    }

    @Test
    fun resampleTo32BandsPreservesMonotonicCutoffsAndCurveFidelity() {
        val pro3 = BuiltInEqCatalog.defaultForModel("airpods_pro_3")
        val projected127 = GraphicEqProjector.project(pro3, intensityPercent = 100)
        val resampled32 = GraphicEqProjector.resampleToBandCount(projected127, targetBandCount = 32, sampleRateHz = 48000)

        assertEquals(32, resampled32.centerFrequenciesHz.size)
        assertEquals(32, resampled32.upperCutoffFrequenciesHz.size)
        assertEquals(32, resampled32.bandGainsDb.size)
        assertEquals(GraphicEqProjector.computeSafePreamp(resampled32.bandGainsDb), resampled32.preampDb, 1e-9)
        assertEquals(24000f, resampled32.upperCutoffFrequenciesHz.last(), 1f)
        for (i in 0 until resampled32.upperCutoffFrequenciesHz.lastIndex) {
            assertTrue(
                "32-band cutoff[$i] must be < cutoff[${i + 1}]",
                resampled32.upperCutoffFrequenciesHz[i] < resampled32.upperCutoffFrequenciesHz[i + 1],
            )
        }

        // Verify 44.1 kHz Nyquist clamp
        val cutoffs44k = GraphicEqProjector.upperCutoffFrequencies(32, sampleRateHz = 44100)
        assertEquals(22050f, cutoffs44k.last(), 1f)
        for (i in 0 until cutoffs44k.lastIndex) {
            assertTrue(cutoffs44k[i] < cutoffs44k[i + 1])
        }

        // Verify interpolated gain fidelity matches 127-band target curve within ±0.5 dB
        val srcLogs = projected127.centerFrequenciesHz.map { kotlin.math.ln(it) }
        for (i in resampled32.centerFrequenciesHz.indices) {
            val f = resampled32.centerFrequenciesHz[i]
            val logF = kotlin.math.ln(f)
            val nearestIdx = srcLogs.indices.minByOrNull { abs(srcLogs[it] - logF) } ?: 0
            assertEquals(
                "32-band gain drift too large at $f Hz",
                projected127.bandGainsDb[nearestIdx],
                resampled32.bandGainsDb[i],
                0.5,
            )
        }
    }
}
