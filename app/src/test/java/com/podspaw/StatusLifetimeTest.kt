package com.podspaw

import com.podspaw.data.ConnectionState
import com.podspaw.data.PodsUiState
import com.podspaw.notification.StatusLifetime
import org.junit.Assert.assertEquals
import org.junit.Test

class StatusLifetimeTest {
    private val offline = PodsUiState()
    private val inCase = offline.copy(aacpConnected = true)
    private val connected = inCase.copy(connectionState = ConnectionState.CONNECTED)

    @Test fun firstReplyEndsTemporaryForegroundEvenForASilentReader() {
        fun status(state: PodsUiState, waiting: Boolean) = StatusLifetime.resolve(
            state, live = true, standby = false, auto = true, temporaryForeground = true, awaitingReply = waiting,
        )
        assertEquals(StatusLifetime.STARTING, status(offline, true))
        assertEquals(StatusLifetime.IDLE, status(offline, false))
        assertEquals(StatusLifetime.IDLE, status(inCase, true))
        assertEquals(StatusLifetime.IDLE, status(offline.copy(links = offline.links.copy(caseDismissed = true)), true))
        assertEquals(StatusLifetime.LIVE, status(connected, true))
    }

    @Test fun onlyOptedInStandbyAndAutomaticConnectionMayKeepForegroundAfterReturningToCase() {
        for (auto in listOf(true, false)) for (live in listOf(true, false)) for (standby in listOf(true, false)) {
            fun status(s: PodsUiState) = StatusLifetime.resolve(s, live, standby, auto, false, true)
            val idle = if (live && auto && standby) StatusLifetime.STANDBY else StatusLifetime.IDLE
            assertEquals(idle, status(inCase))
            assertEquals(idle, status(offline))
            assertEquals(if (live) StatusLifetime.LIVE else StatusLifetime.IDLE, status(connected))
            assertEquals(StatusLifetime.IDLE, status(connected.copy(previewDemoMode = true)))
        }
    }
}
