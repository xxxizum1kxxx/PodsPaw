package com.podspaw

import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import com.podspaw.feature.controls.revealOneBudSetting
import com.podspaw.ui.theme.YoinMotion
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OneBudRevealTest {
    @Test fun scrollProgressIsReadableOnLongAndShortListsWithoutOvershoot() {
        for (pixels in listOf(160f, 1050f, 1900f)) {
            val scroll = TargetBasedAnimation(
                YoinMotion.settingsScrollSpring(pixels), Float.VectorConverter, 0f, pixels,
            )
            fun fractionAt(ms: Long) = scroll.getValueFromNanos(ms * 1_000_000L) / pixels
            assertTrue(fractionAt(100) in 0.15f..0.35f)
            assertTrue(fractionAt(250) in 0.60f..0.80f)
            assertTrue(fractionAt(500) in 0.90f..0.99f)
            assertTrue(scroll.durationNanos in 600_000_000L..1_000_000_000L)
            assertEquals(1f, fractionAt(1_000), 0.001f)
        }
    }

    @Test fun waitForEntryAndTwoFramesThenWaitForScrollBeforeShowingTheMark() = runTest {
        val frames = BroadcastFrameClock()
        val settled = mutableStateOf(false)
        val landed = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        val job = launch(frames) {
            revealOneBudSetting(
                ready = { settled.value },
                userScrolled = { false },
                scrollToGroup = {
                    events += "scroll"
                    landed.await()
                },
                showHighlight = { events += if (it) "show" else "hide" },
            )
        }
        runCurrent()
        advanceTimeBy(2_000)
        assertTrue(events.isEmpty())
        settled.value = true
        Snapshot.sendApplyNotifications()
        runCurrent()
        frames.sendFrame(16_000_000)
        runCurrent()
        assertTrue(events.isEmpty())
        frames.sendFrame(32_000_000)
        runCurrent()
        advanceTimeBy(1_000)
        assertEquals(listOf("scroll"), events)
        landed.complete(Unit)
        runCurrent()
        advanceTimeBy(899)
        assertEquals(listOf("scroll", "show"), events)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("scroll", "show", "hide"), events)
        assertTrue(job.isCompleted)
    }

    @Test fun draggingDuringEntryOrLeavingBeforeTheSecondFrameCancelsTheJump() = runTest {
        for (dragging in listOf(false, true)) {
            val frames = BroadcastFrameClock()
            var interrupted = false
            val job = launch(frames) {
                revealOneBudSetting(
                    ready = { dragging || !interrupted },
                    userScrolled = { dragging && interrupted },
                    scrollToGroup = { error("An interrupted entry must not scroll") },
                    showHighlight = { error("An interrupted entry must not highlight") },
                )
            }
            runCurrent()
            frames.sendFrame(16_000_000)
            runCurrent()
            interrupted = true
            frames.sendFrame(32_000_000)
            runCurrent()
            assertTrue(job.isCompleted)
        }
    }
}
