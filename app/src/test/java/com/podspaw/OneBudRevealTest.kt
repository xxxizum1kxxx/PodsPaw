package com.podspaw

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import com.podspaw.feature.controls.revealOneBudSetting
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
