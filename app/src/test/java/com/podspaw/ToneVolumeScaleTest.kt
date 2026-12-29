package com.podspaw

import com.podspaw.feature.controls.ToneFloorFeedback
import com.podspaw.feature.controls.toneTrackInset
import com.podspaw.protocol.quirks.AirPodsPro3Quirks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToneVolumeScaleTest {
    @Test fun aHeldStopTicksOnceDespiteRoundingJitterAndRelease() {
        val feedback = ToneFloorFeedback(15)
        assertFalse(feedback.input(15.5f))
        assertTrue(feedback.input(15.49f))
        for (level in listOf(15f, 15f, 15.6f, 15.2f, 15f)) assertFalse(feedback.input(level))
        assertFalse(feedback.finish(15f))
    }

    @Test fun movingAwayAndReturningOrTappingTheStopAgainCanTick() {
        val feedback = ToneFloorFeedback(15)
        assertTrue(feedback.input(15f))
        assertFalse(feedback.input(16f))
        assertTrue(feedback.input(15f))
        assertFalse(feedback.finish(15f))
        assertTrue(feedback.finish(15f))
        assertTrue(feedback.input(15f))
        assertFalse(feedback.finish(15f))
    }

    @Test fun ordinaryLevelsAndUnrestrictedModelsHaveNoStopFeedback() {
        val limited = ToneFloorFeedback(15)
        assertFalse(limited.finish(40f))
        assertFalse(limited.input(20f))
        assertFalse(limited.finish(15f)) // Old model value in a single-frame tap.
        val unrestricted = ToneFloorFeedback(0)
        assertFalse(unrestricted.input(15f))
        assertFalse(unrestricted.input(0f))
        assertFalse(unrestricted.finish(0f))
        assertFalse(unrestricted.finish(0f))
    }

    @Test fun proThreeReservesTheFirstFifteenPercentOfTheBar() {
        val minimum = AirPodsPro3Quirks.MIN_CHIME_PERCENT
        assertEquals(15, toneTrackInset(widthPx = 100, minimum = minimum))
        for (width in listOf(213, 360, 557, 1064, 1321)) {
            val inset = toneTrackInset(width, minimum)
            for (level in minimum..100) {
                val fraction = (level - minimum) / (100f - minimum)
                val touch = inset + (width - inset) * fraction
                val fill = width * level / 100f
                assertEquals(fill, touch, 0.501f)
            }
        }
    }

    @Test fun zeroMinimumAndEmptyTracksReserveNothing() {
        assertEquals(0, toneTrackInset(widthPx = 104, minimum = 0))
        assertEquals(0, toneTrackInset(widthPx = 0, minimum = 15))
    }
}
