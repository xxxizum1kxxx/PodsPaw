package com.podspaw

import com.podspaw.data.BluetoothLinks
import com.podspaw.data.BudPosition
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.BluetoothSession
import com.podspaw.service.beginFromButton
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualReconnectTest {
    private val live = PodsUiState(
        deviceAddress = "A", aacpConnected = true,
        links = BluetoothLinks(sessionId = 17L, position = BudPosition.OUTSIDE),
    )

    @Test fun retryAudioOnTheSameLiveReaderDoesNotNeedAnotherPositionReport() {
        val session = BluetoothSession()
        session.begin("A")
        session.onPosition(true, false)
        session.releasedBySystem(0)
        session.beginFromButton("A", "A", live)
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
            session.beginFromButton("A", reader, state)
            session.finishManual()
            assertFalse(session.outside)
            assertFalse(session.requestAudio(12_000, false))
        }
    }
}
