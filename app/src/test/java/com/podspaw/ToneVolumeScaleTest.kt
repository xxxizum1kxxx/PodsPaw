package com.podspaw

import com.podspaw.feature.controls.toneTrackInset
import com.podspaw.protocol.quirks.AirPodsPro3Quirks
import org.junit.Assert.assertEquals
import org.junit.Test

class ToneVolumeScaleTest {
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
