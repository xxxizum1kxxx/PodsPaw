package com.podspaw

import com.podspaw.data.BluetoothLinks
import com.podspaw.data.BudPosition
import com.podspaw.data.ConnectionState
import com.podspaw.data.PodsUiState
import com.podspaw.feature.dashboard.toHeroStageSlice
import com.podspaw.protocol.BluetoothSession
import com.podspaw.service.AudioAttempt
import com.podspaw.service.ReconnectRequest
import com.podspaw.service.ReconnectTarget
import com.podspaw.service.beginFromButton
import com.podspaw.service.mayRequestAudio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualReconnectTest {
    private val live = PodsUiState(
        deviceAddress = "A", aacpConnected = true,
        links = BluetoothLinks(sessionId = 17L, position = BudPosition.OUTSIDE),
    )

    @Test fun aFailedProbeNameOutlivesTheSelectedSessionButStillOwnsItsButton() {
        val displayed = PodsUiState(deviceAddress = "A", deviceName = "AirPods")
        val target = requireNotNull(displayed.toHeroStageSlice().reconnectTarget)
        assertEquals(ReconnectTarget(displayed), target)
        val session = BluetoothSession()
        session.begin("A")
        session.invalidate()
        val button = ReconnectRequest(target, 100)
        assertTrue(button.current(session, displayed, 150))
        val preferred = { BluetoothSession.select(listOf("A", "B"), "B") }
        assertEquals("A", target.resolve({ it }, preferred))
        assertNull(target.resolve({ null }, preferred))
        session.begin("B")
        assertFalse(button.current(session, displayed, 151))
    }

    @Test fun aTrulyUnboundStartupCanResolveOnlyTheUsualPreferredOrUniquePair() {
        val empty = PodsUiState()
        val target = ReconnectTarget(empty)
        val session = BluetoothSession()
        val button = ReconnectRequest(target, 100)
        assertTrue(button.current(session, empty, 102))
        fun select(names: List<String>, last: String?) = target.resolve(
            { error("no displayed device") }, { BluetoothSession.select(names, last) },
        )
        assertEquals("B", select(listOf("A", "B"), "B"))
        assertEquals("A", select(listOf("A"), null))
        assertNull(select(listOf("A", "B"), null))
        assertFalse(button.current(session, live, 103))
        session.begin("B")
        assertFalse(button.current(session, empty, 104))
    }

    @Test fun aQueuedTapCannotReachAnotherPairReaderOrInCaseSession() {
        val session = BluetoothSession()
        session.begin("A")
        assertNull(live.toHeroStageSlice().reconnectTarget)
        val retry = live.copy(links = live.links.copy(musicReleased = true))
        val button = ReconnectRequest(requireNotNull(retry.toHeroStageSlice().reconnectTarget), 100)
        assertTrue(button.current(session, live, 101))
        for (changed in listOf(
            live.copy(deviceAddress = null), live.copy(deviceAddress = "B"),
            live.copy(links = live.links.copy(sessionId = 18)),
            live.copy(links = live.links.copy(position = BudPosition.INSIDE)),
            live.copy(links = live.links.copy(requestingMusic = true)),
            live.copy(links = live.links.copy(caseDismissed = true)),
            live.copy(connectionState = ConnectionState.CONNECTED), live.copy(previewDemoMode = true),
        )) assertFalse(button.current(session, changed, 102))
        assertFalse(button.current(session, live, 10_100))
        session.suppressAutomatic(110)
        assertFalse(button.current(session, live, 111))
        assertTrue(ReconnectRequest(button.target, 112).current(session, live, 120))
        assertTrue(session.suppressed)
    }

    @Test fun buttonAuthorityEndsAtTenSecondsEvenIfTheServiceTimerHasNotRun() {
        val session = BluetoothSession()
        session.begin("A", pressedAt = 4_000)
        val unknown = PodsUiState(deviceAddress = "A")
        assertFalse(session.mayRequestAudio(unknown, 3_999))
        assertTrue(session.mayRequestAudio(unknown, 13_999))
        assertTrue(session.requestAudio(13_999, false))
        val late = AudioAttempt(session, "A", 13_999)
        assertTrue(late.canSuggestSettings(session, 13_999, true))
        assertTrue(session.canSubmitMusic(13_999))
        assertFalse(session.mayRequestAudio(unknown, 14_000))
        assertFalse(late.current(session, 14_000))
        assertFalse(session.canSubmitMusic(14_000))
        assertFalse(late.canSuggestSettings(session, 14_000, true))
        assertFalse(session.requestAudio(18_000, false, retry = true))
    }

    @Test fun aLateAndroidFailureCannotStartAudioOnAnUnknownPositionWhileAsleep() {
        for (time in listOf(9_999L, 10_000L, 11_000L)) {
            val session = BluetoothSession()
            session.musicStartedConnecting("A", 0)
            session.begin("A", pressedAt = 0)
            session.observeSystemMusic(100)
            val allowed = time < 10_000L
            assertEquals(allowed, session.musicDisconnected("A", time, wasConnecting = true))
            assertEquals(allowed, session.requestAudio(time, false))
            session.finishManual()
            session.onPosition(true, false)
            assertTrue(session.requestAudio(15_000, false))
        }
    }

    @Test fun negativeFutureExpiredAndPreDisconnectButtonIntentsAreRejected() {
        val session = BluetoothSession()
        assertFalse(session.acceptsButton(-1, 0))
        assertFalse(session.acceptsButton(1_000, 999))
        assertTrue(session.acceptsButton(1_000, 10_999))
        assertFalse(session.acceptsButton(1_000, 11_000))
        session.begin("A")
        session.suppressAutomatic(5_000)
        assertFalse(session.acceptsButton(4_999, 5_100))
        assertFalse(session.acceptsButton(5_000, 5_100))
        assertTrue(session.acceptsButton(5_001, 5_100))
        assertTrue(session.suppressed)
    }

    @Test fun retryAudioOnTheSameLiveReaderDoesNotNeedAnotherPositionReport() {
        val session = BluetoothSession()
        session.begin("A")
        session.onPosition(true, false)
        session.releasedBySystem(0)
        session.beginFromButton("A", "A", live, pressedAt = 1_000L)
        assertTrue(session.outside)
        assertTrue(session.requestAudio(1_000, false))
        assertTrue(session.requestAudio(5_000, false, retry = true))
        session.finishManual()
        assertFalse(session.releaseIdle(session.generation, hasAudio = false, lidOpen = false))
        session.onPosition(true, false)
        assertFalse(session.requestAudio(12_000, false))
        session.onPosition(false, true)
        session.onPosition(true, false)
        assertTrue(session.requestAudio(13_000, false))
    }

    @Test fun aMissingReaderOrHistoricalPositionCannotBeCarriedIntoAButtonRequest() {
        for ((reader, state) in listOf(
            null to live, "B" to live, "A" to live.copy(deviceAddress = "B"),
            "A" to live.copy(aacpConnected = false), "A" to live.copy(previewDemoMode = true),
            "A" to live.copy(links = live.links.copy(position = BudPosition.UNKNOWN)),
            "A" to live.copy(links = live.links.copy(position = BudPosition.INSIDE)),
        )) {
            val session = BluetoothSession()
            session.begin("A")
            session.onPosition(true, false)
            session.beginFromButton("A", reader, state, pressedAt = 1_000L)
            session.finishManual()
            assertFalse(session.outside)
            assertFalse(session.requestAudio(12_000, false))
        }
    }
}
