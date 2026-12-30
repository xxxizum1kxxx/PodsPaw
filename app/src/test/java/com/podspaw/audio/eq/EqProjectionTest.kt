package com.podspaw.audio.eq

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

class EqProjectionTest {
    private val model = BuiltInEqCatalog.defaultForModel("airpods_4_anc")

    @Test
    fun strictDefaultAndReducedBandsUseTheirOwnPeakAndPinkSpectrumEstimate() {
        assertFalse(PersonalTiltConfig().smartHeadroom)
        val profile = model.copy(bands = listOf(PeqBand(freqHz = 3556.56, gainDb = 8.0, q = 12.0)))
        for (rate in listOf(44100, 48000)) {
            val source = GraphicEqProjector.project(profile, sampleRate = rate.toDouble())
            for (count in listOf(16, 32, 127)) {
                for (smart in listOf(true, false)) {
                    val dst = GraphicEqProjector.resampleToBandCount(source, count, rate, smart)
                    assertEquals(count, dst.bandGainsDb.size)
                    assertEquals(rate / 2f, dst.upperCutoffFrequenciesHz.last(), 0f)
                    val strict = -(dst.bandGainsDb.max() + 0.5)
                    assertEquals(strict, dst.strictPreampDb, 1e-9)
                    if (!smart) assertEquals(strict, dst.preampDb, 1e-9)
                    if (count < 127) assertTrue(abs(source.strictPreampDb - strict) > 0.1)
                    // Uniform log spacing gives equal pink-noise energy per center.
                    val weights = dst.centerFrequenciesHz.map {
                        10.0.pow(PsychoacousticEqSolver.kWeightingDb(it) / 10.0)
                    }
                    val power = weights.indices.sumOf { weights[it] * 10.0.pow(dst.bandGainsDb[it] / 10.0) }
                    val expected = 10.0 * log10(power / weights.sum()) + dst.preampDb
                    assertEquals(expected, dst.kWeightedLoudnessDeltaDb, 1e-8)
                    if (smart) {
                        val weightedPeak = weights.indices.maxOf {
                            dst.bandGainsDb[it] * GraphicEqProjector.programSpectrumWeight(dst.centerFrequenciesHz[it])
                        }
                        assertEquals(-weightedPeak - 0.5, dst.preampDb, 1e-8)
                    }
                }
            }
        }
    }

    @Test
    fun displayedSamplesAndProjectionAgreeAtExtremesIncludingZeroIntensity() {
        val bands = listOf(PeqBand(freqHz = 2000.0, gainDb = 24.0, q = 0.5))
        val tone = PersonalTiltConfig(bassShelfDb = 6f, presenceGainDb = 4.5f, spectralTiltDbPerOct = 1.2f)
        for (coupling in AcousticCouplingClass.entries) {
            for (intensity in listOf(0, 50, 100, 150)) {
                val profile = model.copy(bands = bands, couplingClass = coupling)
                val projected = GraphicEqProjector.project(profile, intensity, tone)
                val samples = GraphicEqProjector.sampleCurve(bands, intensity, tone, 127, couplingClass = coupling)
                samples.forEachIndexed { i, (hz, db) ->
                    assertEquals(projected.centerFrequenciesHz[i], hz, 1e-8)
                    assertEquals(projected.bandGainsDb[i], db, 1e-8)
                    assertTrue(db in -18.0..18.0)
                }
                assertTrue(projected.peakDb > 0.0)
                assertEquals(-0.5, projected.peakDb + projected.preampDb, 1e-8)
                if (intensity == 0) {
                    val personalOnly = GraphicEqProjector.project(profile.copy(bands = emptyList()), 100, tone)
                    assertEquals(personalOnly, projected)
                }
            }
        }
    }

    @Test
    fun flatCutsAndRoundoffDoNotTriggerHalfADecibelOfAttenuation() {
        val gains = doubleArrayOf(-1.0, Double.NaN, 0.0, 1e-10)
        assertEquals(0.0, GraphicEqProjector.computeSafePreamp(gains), 0.0)
        assertEquals(0.0, GraphicEqProjector.computeProgramPreamp(GraphicEqProjector.CenterFrequenciesHz, gains), 0.0)
        assertEquals(-0.501, GraphicEqProjector.computeSafePreamp(doubleArrayOf(0.001)), 1e-12)
    }
}
