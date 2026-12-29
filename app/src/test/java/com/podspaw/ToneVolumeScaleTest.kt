package com.podspaw

import com.podspaw.feature.controls.toneTrackInset
import com.podspaw.protocol.quirks.AirPodsPro3Quirks
import org.junit.Assert.assertEquals
import org.junit.Test

class ToneVolumeScaleTest {
    @Test fun proThreeReservesTheFirstFifteenPercentOfThumbTravel() {
        val minimum = AirPodsPro3Quirks.MIN_CHIME_PERCENT
        assertEquals(15, toneTrackInset(widthPx = 104, thumbPx = 4, minimum = minimum))
        for (width in listOf(213, 360, 557, 1064, 1321)) {
            for (thumb in listOf(4, 8, 11, 14)) {
                val inset = toneTrackInset(width, thumb, minimum)
                val travel = width - thumb
                for (level in minimum..100) {
                    val fraction = (level - minimum) / (100f - minimum)
                    val center = thumb / 2f + inset + (travel - inset) * fraction
                    assertEquals(thumb / 2f + travel * level / 100f, center, 0.501f)
                }
            }
        }
    }

    @Test fun zeroMinimumAndEmptyTracksReserveNothing() {
        assertEquals(0, toneTrackInset(widthPx = 104, thumbPx = 4, minimum = 0))
        assertEquals(0, toneTrackInset(widthPx = 3, thumbPx = 4, minimum = 15))
    }
}
