package com.podspaw

import com.podspaw.audio.eq.AcousticCouplingClass
import com.podspaw.audio.eq.AutoEqProfile
import com.podspaw.audio.eq.BiquadFilter
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.FilterType
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.audio.eq.PeqBand
import com.podspaw.audio.eq.PersonalTiltConfig
import com.podspaw.audio.eq.PsychoacousticEqSolver
import com.podspaw.audio.eq.TargetCurve
import com.podspaw.protocol.AirPodsModels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PsychoacousticEqSolverTest {

    @Test
    fun erbRateAndBandwidthAreStrictlyMonotonicAndCouplingWidthWidensAbove4kHz() {
        val freqs = listOf(20.0, 100.0, 500.0, 1000.0, 3000.0, 4000.0, 8000.0, 12000.0, 18000.0)
        for (i in 0 until freqs.lastIndex) {
            assertTrue(PsychoacousticEqSolver.erbRate(freqs[i]) < PsychoacousticEqSolver.erbRate(freqs[i + 1]))
            assertTrue(PsychoacousticEqSolver.erbBandwidthHz(freqs[i]) < PsychoacousticEqSolver.erbBandwidthHz(freqs[i + 1]))
        }
        assertEquals(0.0, PsychoacousticEqSolver.erbRate(0.0), 1e-9)
        assertEquals(24.7, PsychoacousticEqSolver.erbBandwidthHz(0.0), 1e-9)

        for (coupling in AcousticCouplingClass.entries) {
            val w1k = coupling.erbWidthFactorAt(1000.0)
            val w4k = coupling.erbWidthFactorAt(4000.0)
            val w8k = coupling.erbWidthFactorAt(8000.0)
            val w12k = coupling.erbWidthFactorAt(12000.0)
            assertEquals("ERB width stays constant below 4 kHz for $coupling", w1k, w4k, 1e-9)
            assertTrue("ERB width must widen above 4 kHz for $coupling", w8k > w4k)
            assertTrue("ERB width must continue widening toward 12 kHz for $coupling", w12k > w8k)
        }
    }

    @Test
    fun pinnaNotchDetectorSuppresses5600HzBoostOnAirPodsMax() {
        val freqs64 = GraphicEqProjector.centerFrequencies(64)
        val maxProfile = BuiltInEqCatalog.byId("max_jm1_tilt")!!
        val raw = DoubleArray(64) { maxProfile.rawResponsePointsDb[it].toDouble() }
        val target = DoubleArray(64) { maxProfile.targetResponsePointsDb[it].toDouble() }

        val delta = PsychoacousticEqSolver.computeRegularizedTargetDelta(
            freqsHz = freqs64,
            rawDb = raw,
            targetDb = target,
            couplingClass = AcousticCouplingClass.OVER_EAR_CIRCUMAURAL,
        )
        val fitted = PsychoacousticEqSolver.fitRegularizedPeq(
            freqsHz = freqs64,
            targetDeltaDb = delta,
            couplingClass = AcousticCouplingClass.OVER_EAR_CIRCUMAURAL,
        )
        val fittedGainAt5600 = BiquadFilter.compositeMagnitudeDb(fitted, 5600.0)
        assertTrue(
            "Solver must never boost 5.6 kHz pinna notch (> +1.3 dB), got $fittedGainAt5600",
            fittedGainAt5600 <= 1.3,
        )

        // Verify ALL 4 AirPods Max catalog profiles obey 5.6 kHz pinna-notch immunity & strict headroom
        for (profile in BuiltInEqCatalog.forModel("airpods_max")) {
            assertEquals(AcousticCouplingClass.OVER_EAR_CIRCUMAURAL, profile.couplingClass)
            val at5600 = BiquadFilter.compositeMagnitudeDb(profile.bands, 5600.0)
            val at2300 = BiquadFilter.compositeMagnitudeDb(profile.bands, 2300.0)
            val projected = GraphicEqProjector.project(profile, intensityPercent = 100)
            assertTrue("${profile.id}: 5.6 kHz gain must be <= +1.3 dB, got $at5600", at5600 <= 1.3)
            assertTrue("${profile.id}: 2.3 kHz vocal lift expected >= +1.5 dB, got $at2300", at2300 >= 1.5)
            assertTrue(
                "${profile.id}: strictPreampDb must be >= -2.5 dB, got ${projected.strictPreampDb}",
                projected.strictPreampDb >= -2.5,
            )
            for (band in profile.bands) {
                assertTrue(
                    "${profile.id}: band Q=${band.q} at ${band.freqHz} Hz exceeds maxQ",
                    band.q <= AcousticCouplingClass.OVER_EAR_CIRCUMAURAL.maxQAt(band.freqHz) + 1e-6,
                )
            }
        }
    }

    @Test
    fun semiOpenConchaCatalogProfilesEnforceZeroSub65HzBoostAndBoundedMidrange() {
        for (modelKey in listOf("airpods_4_anc", "airpods_open")) {
            val profiles = BuiltInEqCatalog.forModel(modelKey)
            assertEquals(4, profiles.size)
            for (profile in profiles) {
                assertEquals(AcousticCouplingClass.SEMI_OPEN_CONCHA, profile.couplingClass)
                val projected = GraphicEqProjector.project(profile, intensityPercent = 100)
                assertTrue(
                    "${profile.id}: strictPreampDb must be >= -2.4 dB, got ${projected.strictPreampDb}",
                    projected.strictPreampDb >= -2.4,
                )
                for (i in projected.centerFrequenciesHz.indices) {
                    val f = projected.centerFrequenciesHz[i]
                    val g = projected.bandGainsDb[i]
                    if (f <= 65.0) {
                        assertTrue(
                            "${profile.id}: sub-65 Hz gain at $f Hz must be <= 0.05 dB, got $g",
                            g <= 0.05,
                        )
                    }
                    if (f in 2000.0..5000.0) {
                        assertTrue(
                            "${profile.id}: 2-5 kHz gain at $f Hz must be <= +1.8 dB, got $g",
                            g <= 1.8,
                        )
                    }
                }
                for (band in profile.bands) {
                    assertTrue(
                        "${profile.id}: band Q=${band.q} at ${band.freqHz} Hz exceeds SEMI_OPEN_CONCHA maxQ",
                        band.q <= AcousticCouplingClass.SEMI_OPEN_CONCHA.maxQAt(band.freqHz) + 1e-6,
                    )
                }
            }
        }

        // Verify upper-bass 180-250 Hz mud unmasking on default open-concha presets
        for (id in listOf("ap4_jm1_tilt", "open_jm1_tilt")) {
            val profile = BuiltInEqCatalog.byId(id)!!
            val at210 = BiquadFilter.compositeMagnitudeDb(profile.bands, 210.0)
            assertTrue("$id: expected upper-bass unmasking in [-2.3, -1.5] dB at 210 Hz, got $at210", at210 in -2.3..-1.5)
        }
    }

    @Test
    fun airPodsPro3DefaultFixesBassOverCutAddsBodyAndSmooths8kHz() {
        val pro3 = BuiltInEqCatalog.byId("pro3_jm1_tilt")!!
        assertEquals(AcousticCouplingClass.IN_EAR_OCCLUDED, pro3.couplingClass)
        val projected = GraphicEqProjector.project(pro3, intensityPercent = 100)
        assertTrue("Pro 3 strictPreampDb must be >= -2.3 dB, got ${projected.strictPreampDb}", projected.strictPreampDb >= -2.3)

        val bassMin = projected.centerFrequenciesHz.indices
            .filter { projected.centerFrequenciesHz[it] in 60.0..120.0 }
            .minOf { projected.bandGainsDb[it] }
        assertTrue("Pro 3 60-120 Hz trim must stay gentle (>= -1.2 dB), got $bassMin", bassMin >= -1.2)

        val body520 = BiquadFilter.compositeMagnitudeDb(pro3.bands, 520.0)
        assertTrue("Pro 3 lower-mid 520 Hz body fill expected in [1.1, 1.8] dB, got $body520", body520 in 1.1..1.8)

        val treble8k = BiquadFilter.compositeMagnitudeDb(pro3.bands, 8000.0)
        assertTrue("Pro 3 8 kHz smoothing expected <= -2.0 dB, got $treble8k", treble8k <= -2.0)

        for (band in pro3.bands) {
            assertTrue(
                "pro3_jm1_tilt: band Q=${band.q} at ${band.freqHz} Hz exceeds IN_EAR_OCCLUDED maxQ",
                band.q <= AcousticCouplingClass.IN_EAR_OCCLUDED.maxQAt(band.freqHz) + 1e-6,
            )
        }
    }

    @Test
    fun ituBs1770KWeightingMatchesStandardReferenceCurveAndLoudnessDelta() {
        // Exact ITU-R BS.1770-5 48 kHz K-weighting characteristics:
        // sub-30 Hz RLB rolloff (< -10 dB at 25 Hz), near-unity mid passband (+0.68 dB @ 1 kHz), +4.0 dB high-shelf asymptote
        val k20 = PsychoacousticEqSolver.kWeightingDb(20.0)
        val k25 = PsychoacousticEqSolver.kWeightingDb(25.0)
        val k500 = PsychoacousticEqSolver.kWeightingDb(500.0)
        val k1k = PsychoacousticEqSolver.kWeightingDb(1000.0)
        val k16k = PsychoacousticEqSolver.kWeightingDb(16000.0)

        assertTrue("K-weighting at 20 Hz must be < -12 dB, got $k20", k20 < -12.0)
        assertTrue("K-weighting at 25 Hz must be < -10 dB, got $k25", k25 < -10.0)
        assertEquals("K-weighting at 500 Hz ~ +0.18 dB", 0.18, k500, 0.15)
        assertEquals("K-weighting at 1 kHz ~ +0.68 dB (BS.1770-5)", 0.68, k1k, 0.15)
        assertEquals("K-weighting high-shelf asymptote +4.0 dB", 4.0, k16k, 0.15)

        val freqs = GraphicEqProjector.CenterFrequenciesHz
        val flat = DoubleArray(freqs.size)
        assertEquals(0.0, PsychoacousticEqSolver.estimateKWeightedLoudnessDeltaDb(freqs, flat, 0.0), 1e-6)
        assertEquals(-2.5, PsychoacousticEqSolver.estimateKWeightedLoudnessDeltaDb(freqs, flat, -2.5), 1e-6)

        // Anchoring centers K-weighted pink loudness to targetOffsetDb (-0.3 dB)
        val shifted = DoubleArray(freqs.size) { 3.5 }
        val anchored = PsychoacousticEqSolver.anchorLoudnessCenter(freqs, shifted, targetLoudnessOffsetDb = -0.3)
        val anchoredLu = PsychoacousticEqSolver.estimateKWeightedLoudnessDeltaDb(freqs, anchored, preampDb = 0.0)
        assertEquals(-0.3, anchoredLu, 0.02)
    }

    @Test
    fun iec60268SmartHeadroomMatchesStrictBelow300HzAndRecoversAbove2kHz() {
        val bassProfile = AutoEqProfile(
            id = "test_bass",
            name = "Bass Only",
            modelKey = "airpods_pro_3",
            modelDisplayName = "Test",
            targetCurve = TargetCurve.CUSTOM,
            preampDb = -4.5,
            bands = listOf(PeqBand(FilterType.LOW_SHELF, 90.0, 4.0, 0.71)),
            couplingClass = AcousticCouplingClass.IN_EAR_OCCLUDED,
        )
        val projBassSmart = GraphicEqProjector.project(bassProfile, tilt = PersonalTiltConfig(smartHeadroom = true))
        val projBassStrict = GraphicEqProjector.project(bassProfile, tilt = PersonalTiltConfig(smartHeadroom = false))
        assertEquals(
            "Pure <300 Hz bass boost must keep 100% strict headroom",
            projBassStrict.strictPreampDb,
            projBassSmart.preampDb,
            0.05,
        )

        val presenceProfile = AutoEqProfile(
            id = "test_presence",
            name = "Presence Only",
            modelKey = "airpods_pro_2",
            modelDisplayName = "Test",
            targetCurve = TargetCurve.CUSTOM,
            preampDb = -3.0,
            bands = listOf(PeqBand(FilterType.PEAKING, 3500.0, 2.5, 1.4)),
            couplingClass = AcousticCouplingClass.IN_EAR_OCCLUDED,
        )
        val projPresSmart = GraphicEqProjector.project(presenceProfile, tilt = PersonalTiltConfig(smartHeadroom = true))
        val projPresStrict = GraphicEqProjector.project(presenceProfile, tilt = PersonalTiltConfig(smartHeadroom = false))
        assertEquals(projPresStrict.strictPreampDb, projPresStrict.preampDb, 1e-9)
        assertTrue(
            "Smart headroom must recover headroom for >2 kHz boosts (smart=${projPresSmart.preampDb}, strict=${projPresSmart.strictPreampDb})",
            projPresSmart.preampDb > projPresSmart.strictPreampDb + 0.5,
        )
        assertTrue("Smart headroom still keeps >= -0.5 dB floor", projPresSmart.preampDb <= -0.5)
    }

    @Test
    fun airPodsModelRoutingMapsOpenAndAncModelsToExpectedCouplingClasses() {
        for (openModel in listOf(AirPodsModels.AirPods1, AirPodsModels.AirPods2, AirPodsModels.AirPods3, AirPodsModels.AirPods4)) {
            assertEquals("airpods_open", openModel.eqModelKey)
            assertEquals(AcousticCouplingClass.SEMI_OPEN_CONCHA, AcousticCouplingClass.fromModelKey(openModel.eqModelKey))
        }
        for (ancOpen in listOf(AirPodsModels.AirPods4ANC, AirPodsModels.AirPods5, AirPodsModels.AirPods5WCC)) {
            assertEquals("airpods_4_anc", ancOpen.eqModelKey)
            assertEquals(AcousticCouplingClass.SEMI_OPEN_CONCHA, AcousticCouplingClass.fromModelKey(ancOpen.eqModelKey))
        }
        assertEquals(AcousticCouplingClass.OVER_EAR_CIRCUMAURAL, AcousticCouplingClass.fromModelKey(AirPodsModels.AirPodsMax.eqModelKey))
        assertEquals(AcousticCouplingClass.IN_EAR_OCCLUDED, AcousticCouplingClass.fromModelKey(AirPodsModels.AirPodsPro3.eqModelKey))
    }

    @Test
    fun semiOpenPositiveBassTiltShiftsTo115HzWith45HzExcursionRelief() {
        val tilt = PersonalTiltConfig(bassShelfDb = 4.0f, presenceGainDb = 1.5f)
        val openExtras = tilt.toExtraBands(AcousticCouplingClass.SEMI_OPEN_CONCHA)
        val ieExtras = tilt.toExtraBands(AcousticCouplingClass.IN_EAR_OCCLUDED)

        // Open concha gets 115 Hz punch shelf + 45 Hz counter-shelf + 2800 Hz presence bell
        assertEquals(3, openExtras.size)
        assertEquals(115.0, openExtras[0].freqHz, 0.1)
        assertEquals(4.0, openExtras[0].gainDb, 0.01)
        assertEquals(45.0, openExtras[1].freqHz, 0.1)
        assertTrue("45 Hz excursion relief must be negative", openExtras[1].gainDb < -1.5)
        assertEquals(2800.0, openExtras[2].freqHz, 0.1)
        assertEquals(1.5, openExtras[2].gainDb, 0.01)

        // Occluded in-ear keeps classic 105 Hz low shelf + 2800 Hz presence bell
        assertEquals(2, ieExtras.size)
        assertEquals(105.0, ieExtras[0].freqHz, 0.1)
        assertEquals(2800.0, ieExtras[1].freqHz, 0.1)

        // Sub-30 Hz gain on open-concha bass boost is noticeably attenuated compared to occluded in-ear
        val openGain25 = BiquadFilter.compositeMagnitudeDb(openExtras, 25.0)
        val ieGain25 = BiquadFilter.compositeMagnitudeDb(ieExtras, 25.0)
        assertTrue("Open-concha 25 Hz excursion ($openGain25) must be lower than in-ear ($ieGain25)", openGain25 < ieGain25 - 1.5)
        assertTrue("Mid-bass punch at 100 Hz remains positive", BiquadFilter.compositeMagnitudeDb(openExtras, 100.0) > 1.5)
        assertTrue("Abs presence at 2800 Hz hits +1.5 dB", abs(BiquadFilter.compositeMagnitudeDb(openExtras, 2800.0) - 1.5) < 0.15)
    }
}
