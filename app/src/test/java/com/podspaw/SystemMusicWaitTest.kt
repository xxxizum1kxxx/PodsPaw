package com.podspaw

import com.podspaw.protocol.BluetoothSession
import com.podspaw.service.SystemMusicWait
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SystemMusicWaitTest {
    private val session = BluetoothSession()
    private val actions = mutableListOf<Long>()

    private fun TestScope.watch(extraTime: () -> Long = { 0L }) {
        val now = { testScheduler.currentTime + extraTime() }
        val wait = SystemMusicWait(session, "A", requireNotNull(session.observeSystemMusic(now())))
        launch {
            wait.observe(
                now = now,
                eligible = { session.outside },
                query = { actions += testScheduler.currentTime },
                onUnconfirmed = { actions += -testScheduler.currentTime },
            )
        }
    }

    private fun prepare() {
        session.musicStartedConnecting("A", 0)
        session.begin("A")
        session.onPosition(true, false)
    }

    @Test fun missingTerminalBroadcastStillReachesTheOriginalDeadlineWithoutANewReport() = runTest {
        prepare()
        watch()
        advanceTimeBy(17_000)
        assertEquals(listOf(6_500L), actions)
        session.musicStartedConnecting("A", 17_000)
        advanceTimeBy(8_000)
        runCurrent()
        assertEquals(listOf(6_500L, 23_500L, -25_000L), actions)
        assertFalse(session.canSubmitMusic(25_001))
    }

    @Test fun aDelayedWakeSkipsObsoleteQueriesAndNeverRestartsTheClock() = runTest {
        prepare()
        var slept = 0L
        watch { slept }
        runCurrent()
        slept = 50_000L
        advanceTimeBy(6_501)
        assertEquals(listOf(-6_500L), actions)
    }

    @Test fun anAlreadyLatePositionOnlyNeedsOnePassiveCheck() = runTest {
        prepare()
        advanceTimeBy(23_000)
        watch()
        advanceTimeBy(2_001)
        assertEquals(listOf(23_500L, -25_000L), actions)
    }

    @Test fun aResolvedOrRetiredAttemptHasNoLateButtonOrProfileQuery() = runTest {
        for (change in listOf<() -> Unit>(
            { session.resetAudio() }, { session.onPosition(false, true) },
            { session.begin("B") }, { session.begin("A", pressedAt = 0L) },
            { session.suppressAutomatic(100) }, { session.musicDisconnected("A", 100, true) },
        )) {
            session.invalidate()
            prepare()
            val origin = testScheduler.currentTime
            watch { -origin }
            runCurrent()
            change()
            advanceTimeBy(26_000)
            assertTrue(actions.isEmpty())
        }
    }

    @Test fun aRepeatPositionBeforeOrAfterTheDelayedTimerCannotTakeOverFromAndroid() = runTest {
        prepare()
        var slept = 0L
        watch { slept }
        runCurrent()
        slept = 25_001L
        // A repeat arrives before the first suspended check resumes.
        session.onPosition(true, false)
        assertEquals(25_000L, session.observeSystemMusic(slept))
        assertFalse(session.requestAudio(slept, false))
        session.musicStartedConnecting("A", slept)
        assertFalse(session.musicDisconnected("A", slept, true))
        assertEquals(25_000L, session.observeSystemMusic(slept))
        advanceTimeBy(6_501)
        assertEquals(listOf(-6_500L), actions)
        assertFalse(session.requestAudio(slept + 6_501, false))
        session.onPosition(false, true)
        session.onPosition(true, false)
        assertNull(session.observeSystemMusic(slept + 6_502))
        assertTrue(session.requestAudio(slept + 6_502, false))
    }

    @Test fun aFirstUseAfterAStaleSystemAttemptNeedsNoObservation() {
        session.musicStartedConnecting("A", 0)
        session.begin("A")
        session.onPosition(true, false)
        assertNull(session.observeSystemMusic(25_001))
        assertTrue(session.requestAudio(25_001, false))
    }

    @Test fun onlyATimelyConnectingFailureReleasesANewlyObservedWait() {
        prepare()
        assertEquals(25_000L, session.observeSystemMusic(1))
        assertFalse(session.musicDisconnected("A", 2, false))
        assertFalse(session.requestAudio(3, false))
        assertTrue(session.musicDisconnected("A", 5_000, true))
        assertNull(session.observeSystemMusic(5_001))
        assertTrue(session.requestAudio(5_001, false))
    }

    @Test fun anAppInitiatedRequestAlreadyHasItsOwnTimer() {
        session.begin("A")
        session.onPosition(true, false)
        assertTrue(session.requestAudio(0, false))
        session.musicStartedConnecting("A", 1)
        assertNull(session.pendingSystemDeadline)
    }
}
