package com.podspaw

import com.podspaw.data.AncRestriction
import com.podspaw.feature.dashboard.ModeHintState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ModeHintStateTest {
    @Test fun repeatedTapsKeepTheBannerOpenUntilThreeSecondsAfterTheLastOne() = runTest {
        val hint = ModeHintState(this)
        repeat(3) {
            hint.show(AncRestriction.ONE_BUD_DISABLED)
            advanceTimeBy(2_999)
            assertTrue(hint.visible)
        }
        advanceTimeBy(1)
        runCurrent()
        assertFalse(hint.visible)
        assertEquals(AncRestriction.ONE_BUD_DISABLED, hint.reason)
    }

    @Test fun aLongPressOrScrollRestartsTheFullDelayOnRelease() = runTest {
        val hint = ModeHintState(this)
        hint.show(AncRestriction.CHECKING)
        advanceTimeBy(2_950)
        hint.pauseTimer()
        advanceTimeBy(4_000)
        hint.onRestrictionChanged(AncRestriction.ONE_BUD_DISABLED)
        assertEquals(AncRestriction.ONE_BUD_DISABLED, hint.reason)
        hint.restartTimer()
        advanceTimeBy(2_999)
        assertTrue(hint.visible)
        advanceTimeBy(1)
        runCurrent()
        assertFalse(hint.visible)
    }

    @Test fun restoredWearAndNavigationCancelTheOldTimerAndRetainExitText() = runTest {
        val hint = ModeHintState(this)
        hint.show(AncRestriction.ONE_BUD_DISABLED)
        advanceTimeBy(2_000)
        hint.onRestrictionChanged(null)
        assertFalse(hint.visible)
        assertEquals(AncRestriction.ONE_BUD_DISABLED, hint.reason)
        hint.show(AncRestriction.WEAR_REQUIRED)
        advanceTimeBy(1_500)
        assertTrue(hint.visible)
        hint.dismiss()
        hint.restartTimer()
        assertFalse(hint.visible)
    }
}
