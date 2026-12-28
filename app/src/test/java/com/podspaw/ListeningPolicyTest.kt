package com.podspaw

import com.podspaw.data.AncRestriction
import com.podspaw.data.ConnectionState
import com.podspaw.data.ControlsConfig
import com.podspaw.data.ListeningSync
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.data.ancRestriction
import com.podspaw.data.canRequestMode
import com.podspaw.data.nextListeningMode
import com.podspaw.data.visibleMode
import com.podspaw.ui.components.nextSwipeMode
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.ControlCommandId
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.ListeningMode
import com.podspaw.protocol.StemPressBudType
import com.podspaw.protocol.StemPressType
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ListeningPolicyTest {
    private val both = EarDetectionState(leftInEar = true, rightInEar = true)
    private val right = EarDetectionState(rightInEar = true, leftInCase = true)
    private val base = PodsUiState(
        model = AirPodsModels.AirPodsPro3,
        connectionState = ConnectionState.CONNECTED,
        aacpConnected = true,
        listeningSync = ListeningSync(oneBudKnown = true),
    )

    @Test fun confirmedWearAndPermissionAreIndependent() {
        val enabled = base.copy(controls = ControlsConfig(ancWithOneBud = true))
        for (state in listOf(base, enabled)) {
            assertTrue(state.copy(earDetection = both).canRequestMode(ListeningMode.ANC))
            assertFalse(state.canRequestMode(ListeningMode.ANC))
            assertFalse(state.copy(earDetection = EarDetectionState(leftInCase = true, rightInCase = true))
                .canRequestMode(ListeningMode.ANC))
        }
        for (ear in listOf(right, right.copy(leftInCase = false), right.copy(leftKnown = false),
            EarDetectionState(leftInEar = true))) {
            assertEquals(AncRestriction.ONE_BUD_DISABLED, base.copy(earDetection = ear).ancRestriction)
            assertTrue(enabled.copy(earDetection = ear).canRequestMode(ListeningMode.ANC))
            val unknown = enabled.copy(earDetection = ear, listeningSync = ListeningSync())
            assertEquals(AncRestriction.CHECKING, unknown.ancRestriction)
            assertFalse(unknown.canRequestMode(ListeningMode.ANC))
        }
        assertTrue(base.copy(model = AirPodsModels.AirPodsMax).canRequestMode(ListeningMode.ANC))
        assertFalse(base.copy(model = AirPodsModels.AirPods1).canRequestMode(ListeningMode.ANC))
    }

    @Test fun swipesAndDisplayedSelectionRespectWearAndKnownMode() {
        val modes = listOf(ListeningMode.OFF, ListeningMode.TRANSPARENCY, ListeningMode.ADAPTIVE, ListeningMode.ANC)
        assertNull(nextSwipeMode(modes, ListeningMode.ADAPTIVE, 1, ListeningMode.ANC))
        assertEquals(ListeningMode.ADAPTIVE, nextSwipeMode(modes, ListeningMode.ANC, -1, ListeningMode.ANC))
        assertEquals(ListeningMode.ANC, nextSwipeMode(modes, ListeningMode.ADAPTIVE, 1, null))
        val unknown = base.copy(earDetection = both)
        assertNull(unknown.visibleMode)
        val known = unknown.copy(listeningSync = ListeningSync(oneBudKnown = true, modeKnown = true))
        assertEquals(ListeningMode.ANC, known.visibleMode)
        assertNull(known.copy(earDetection = right).visibleMode)
        assertEquals(ListeningMode.TRANSPARENCY, known.copy(earDetection = right,
            listeningMode = ListeningMode.TRANSPARENCY).visibleMode)
    }

    @Test fun cyclingNeverFallsBackToAnUnavailableMode() {
        val state = base.copy(earDetection = right, controls = ControlsConfig(listeningCycleMask = 0b0110))
        assertNull(state.nextListeningMode(ListeningMode.TRANSPARENCY))
        assertEquals(ListeningMode.TRANSPARENCY, state.nextListeningMode(ListeningMode.ANC))
        assertNull(state.copy(controls = ControlsConfig(listeningCycleMask = 0)).nextListeningMode(ListeningMode.ADAPTIVE))
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun singleBudRequestsFromEveryRepositoryPathAreBlockedUntilDeviceConfirms() = runTest {
        val repo = PodsRepository
        val scope = repo.listeningScope
        repo.listeningScope = this
        val sent = mutableListOf<ByteArray>()
        try {
            repo.onConnected("Pro", "A", AirPodsModels.AirPodsPro3, initialEar = right)
            repo.onSendAacpPacket = { sent.add(it) }
            repo.setListeningMode(ListeningMode.TRANSPARENCY, fromRemote = true)
            repo.applyRemoteControlCommand(ControlCommandId.ONE_BUD_ANC_MODE, byteArrayOf(2))
            repo.applyRemoteControlCommand(ControlCommandId.LISTENING_MODE_CONFIGS, byteArrayOf(6))
            repo.setListeningMode(ListeningMode.ANC)
            repo.cycleListeningMode()
            repo.onStemPress(StemPressType.LONG_PRESS, StemPressBudType.LEFT)
            assertTrue(sent.isEmpty())
            assertEquals(ListeningMode.TRANSPARENCY, repo.state.value.listeningMode)
            repo.updateControls { it.copy(ancWithOneBud = true) }
            repo.setListeningMode(ListeningMode.ANC)
            assertEquals(1, sent.size)
            repo.applyRemoteControlCommand(ControlCommandId.ONE_BUD_ANC_MODE, byteArrayOf(1))
            advanceTimeBy(151)
            repo.setListeningMode(ListeningMode.ANC)
            assertEquals(2, sent.size)
            repo.applyRemoteControlCommand(ControlCommandId.ONE_BUD_ANC_MODE, byteArrayOf(0x7f))
            assertEquals(AncRestriction.CHECKING, repo.state.value.ancRestriction)
        } finally {
            repo.listeningScope = scope
            repo.onSendAacpPacket = null
            repo.onDisconnected()
        }
    }
}
