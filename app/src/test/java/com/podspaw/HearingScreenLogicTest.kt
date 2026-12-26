package com.podspaw

import com.podspaw.feature.hearing.AUDIOGRAM_FREQUENCIES_HZ
import com.podspaw.feature.hearing.AudiogramEarMode
import com.podspaw.feature.hearing.applyAudiogramBandEdit
import com.podspaw.feature.hearing.classifySignedDirection
import com.podspaw.feature.hearing.formatAudiogramFrequency
import com.podspaw.feature.hearing.hasNonZeroAudiogram
import com.podspaw.feature.hearing.snapAudiogramDb
import com.podspaw.feature.hearing.stepAudiogramBand
import com.podspaw.feature.hearing.xToAudiogramBand
import com.podspaw.feature.hearing.yToAudiogramDb
import com.podspaw.protocol.HearingAidConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HearingScreenLogicTest {

    @Test
    fun snapAudiogramDbClampsAndRoundsTo5DbSteps() {
        assertEquals(0f, snapAudiogramDb(-12f), 1e-4f)
        assertEquals(0f, snapAudiogramDb(2.4f), 1e-4f)
        assertEquals(5f, snapAudiogramDb(2.6f), 1e-4f)
        assertEquals(30f, snapAudiogramDb(28.5f), 1e-4f)
        assertEquals(60f, snapAudiogramDb(59.1f), 1e-4f)
        assertEquals(60f, snapAudiogramDb(85f), 1e-4f)
    }

    @Test
    fun pointerYAndXMapAccuratelyInsidePaddedCanvas() {
        val height = 220f
        val vPad = 10f
        assertEquals(0f, yToAudiogramDb(0f, height, vPad), 1e-4f)
        assertEquals(0f, yToAudiogramDb(10f, height, vPad), 1e-4f)
        assertEquals(30f, yToAudiogramDb(110f, height, vPad), 1e-4f)
        assertEquals(60f, yToAudiogramDb(210f, height, vPad), 1e-4f)
        assertEquals(60f, yToAudiogramDb(240f, height, vPad), 1e-4f)

        val width = 300f
        val hPad = 10f
        assertEquals(0, xToAudiogramBand(0f, width, hPad))
        assertEquals(0, xToAudiogramBand(10f, width, hPad))
        assertEquals(7, xToAudiogramBand(290f, width, hPad))
        assertEquals(7, xToAudiogramBand(320f, width, hPad))
        assertEquals(3, xToAudiogramBand(10f + 280f * 3f / 7f, width, hPad))
    }

    @Test
    fun applyAndStepAudiogramBandRespectEarSelectionAndBounds() {
        val zeros = List(8) { 0f }

        val (l1, r1) = applyAudiogramBandEdit(zeros, zeros, bandIndex = 2, db = 23f, mode = AudiogramEarMode.LEFT)
        assertEquals(25f, l1[2], 1e-4f)
        assertEquals(0f, r1[2], 1e-4f)

        val (l2, r2) = applyAudiogramBandEdit(l1, r1, bandIndex = 2, db = 41f, mode = AudiogramEarMode.RIGHT)
        assertEquals(25f, l2[2], 1e-4f)
        assertEquals(40f, r2[2], 1e-4f)

        val (l3, r3) = applyAudiogramBandEdit(l2, r2, bandIndex = 5, db = 15f, mode = AudiogramEarMode.BOTH)
        assertEquals(15f, l3[5], 1e-4f)
        assertEquals(15f, r3[5], 1e-4f)

        val (l4, r4) = stepAudiogramBand(l3, r3, bandIndex = 5, deltaDb = 5f, mode = AudiogramEarMode.BOTH)
        assertEquals(20f, l4[5], 1e-4f)
        assertEquals(20f, r4[5], 1e-4f)

        val (lClampedLow, _) = stepAudiogramBand(zeros, zeros, bandIndex = 0, deltaDb = -5f, mode = AudiogramEarMode.LEFT)
        assertEquals(0f, lClampedLow[0], 1e-4f)

        val maxed = List(8) { 60f }
        val (_, rClampedHigh) = stepAudiogramBand(maxed, maxed, bandIndex = 7, deltaDb = 5f, mode = AudiogramEarMode.RIGHT)
        assertEquals(60f, rClampedHigh[7], 1e-4f)
    }

    @Test
    fun hasNonZeroAudiogramDetectsCustomAdjustments() {
        assertFalse(hasNonZeroAudiogram(HearingAidConfig()))
        assertTrue(hasNonZeroAudiogram(HearingAidConfig(leftAudiogram = listOf(0f, 5f, 0f, 0f, 0f, 0f, 0f, 0f))))
        assertTrue(hasNonZeroAudiogram(HearingAidConfig(rightAudiogram = listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 10f))))
    }

    @Test
    fun formatAudiogramFrequencyIncludesHzAndKHzUnits() {
        assertEquals(listOf(250, 500, 1000, 2000, 3000, 4000, 6000, 8000), AUDIOGRAM_FREQUENCIES_HZ)
        assertEquals("250 Hz", formatAudiogramFrequency(250))
        assertEquals("500 Hz", formatAudiogramFrequency(500))
        assertEquals("1 kHz", formatAudiogramFrequency(1000))
        assertEquals("3 kHz", formatAudiogramFrequency(3000))
        assertEquals("8 kHz", formatAudiogramFrequency(8000))
    }

    @Test
    fun classifySignedDirectionFormatsCenterAndSidesAroundZeroMidpoint() {
        assertEquals(0 to 0, classifySignedDirection(0f))
        assertEquals(0 to 0, classifySignedDirection(0.01f))
        assertEquals(0 to 0, classifySignedDirection(-0.01f))
        assertEquals(-1 to 50, classifySignedDirection(-0.5f))
        assertEquals(1 to 75, classifySignedDirection(0.75f))
        assertEquals(-1 to 100, classifySignedDirection(-1.5f))
        assertEquals(1 to 100, classifySignedDirection(1.5f))
    }
}
