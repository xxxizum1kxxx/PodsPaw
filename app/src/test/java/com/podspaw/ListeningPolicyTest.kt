package com.podspaw

import com.podspaw.data.AncRestriction
import com.podspaw.data.ConnectionState
import com.podspaw.data.ControlsConfig
import com.podspaw.data.ListeningIssue
import com.podspaw.data.ListeningSync
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.data.ancRestriction
import com.podspaw.data.canRequestMode
import com.podspaw.data.nextListeningMode
import com.podspaw.data.visibleMode
import com.podspaw.feature.dashboard.toHeroStageSlice
import com.podspaw.feature.dashboard.toListeningModeSlice
import com.podspaw.feature.widgets.WidgetSnapshot
import com.podspaw.notification.liveStatus
import com.podspaw.service.modeTile
import com.podspaw.ui.theme.modeStatusLabel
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
        val namedMax = base.copy(model = AirPodsModels.AirPodsMax, deviceAddress = "A")
        assertFalse(namedMax.canRequestMode(ListeningMode.ANC))
        assertTrue(namedMax.copy(modelEvidence = com.podspaw.protocol.ModelEvidence.DIRECT)
            .canRequestMode(ListeningMode.ANC))
        assertFalse(base.copy(model = AirPodsModels.AirPods1).canRequestMode(ListeningMode.ANC))
    }

    @Test fun swipesAndDisplayedSelectionRespectWearAndKnownMode() {
        val modes = listOf(ListeningMode.OFF, ListeningMode.TRANSPARENCY, ListeningMode.ADAPTIVE, ListeningMode.ANC)
        val disabled = setOf(ListeningMode.ANC)
        assertNull(nextSwipeMode(modes, ListeningMode.ADAPTIVE, 1, disabled))
        assertEquals(ListeningMode.ADAPTIVE, nextSwipeMode(modes, ListeningMode.ANC, -1, disabled))
        assertEquals(ListeningMode.ANC, nextSwipeMode(modes, ListeningMode.ADAPTIVE, 1, emptySet()))
        val unknown = base.copy(earDetection = both)
        assertNull(unknown.visibleMode)
        val known = unknown.copy(listeningSync = ListeningSync(oneBudKnown = true, modeKnown = true))
        assertEquals(ListeningMode.ANC, known.visibleMode)
        assertEquals(ListeningMode.TRANSPARENCY, known.copy(earDetection = right).visibleMode)
        assertEquals(ListeningMode.TRANSPARENCY, known.copy(earDetection = right,
            listeningMode = ListeningMode.TRANSPARENCY).visibleMode)
    }

    @Test fun oneBudOnlyAllowsTransparencyUntilEnabledIncludingWhenOffIsAvailable() {
        val modes = ListeningMode.entries
        for (ear in listOf(right, right.copy(leftKnown = false), EarDetectionState(leftInEar = true))) {
            val single = base.copy(earDetection = ear, controls = ControlsConfig(listeningCycleMask = 15))
            val enabled = single.copy(controls = single.controls.copy(ancWithOneBud = true))
            for (limited in listOf(single, enabled.copy(listeningSync = ListeningSync()),
                enabled.copy(listeningSync = ListeningSync(oneBudKnown = true, pendingOneBud = false)))) {
                assertEquals(listOf(ListeningMode.TRANSPARENCY), modes.filter(limited::canRequestMode))
                assertNull(limited.nextListeningMode(ListeningMode.TRANSPARENCY))
                val disabled = modes.filter { limited.ancRestriction!!.blocks(it) }.toSet()
                for (delta in listOf(-1, 1)) {
                    assertNull(nextSwipeMode(modes, ListeningMode.TRANSPARENCY, delta, disabled))
                }
            }
            assertTrue(modes.all(enabled::canRequestMode))
            assertTrue(modes.all(single.copy(earDetection = both)::canRequestMode))
            assertFalse(enabled.copy(controls = enabled.controls.copy(allowOffListeningMode = false))
                .canRequestMode(ListeningMode.OFF))
        }
    }

    @Test fun dashboardKeepsTheLastModeWhileSwitchingAndOnlyPreviewsTheInitialMode() {
        val start = base.copy(earDetection = both)
        assertTrue(start.toHeroStageSlice().hasMode)
        assertEquals(ListeningMode.TRANSPARENCY, start.toHeroStageSlice().listeningMode)
        assertFalse(start.toListeningModeSlice().confirmed)
        assertNull(start.visibleMode)
        assertFalse(start.toHeroStageSlice().modeFailed)
        assertEquals(R.string.status_connected, start.modeStatusLabel)
        val known = start.copy(listeningSync = ListeningSync(oneBudKnown = true, modeKnown = true))
        val waiting = known.copy(listeningSync = known.listeningSync.copy(pendingMode = ListeningMode.ADAPTIVE))
        assertEquals(known.toHeroStageSlice(), waiting.toHeroStageSlice())
        assertEquals(known.toListeningModeSlice(), waiting.toListeningModeSlice())
        assertNull(waiting.modeStatusLabel)
        for (mode in ListeningMode.entries) {
            val locked = known.copy(earDetection = right, listeningMode = mode)
            assertEquals(ListeningMode.TRANSPARENCY, locked.toHeroStageSlice().listeningMode)
            assertEquals(ListeningMode.TRANSPARENCY, locked.toListeningModeSlice().listeningMode)
            assertTrue(locked.toHeroStageSlice().hasMode)
            assertNull(locked.modeStatusLabel)
        }
    }

    @Test fun noReplyKeepsTheLastRealModeAcrossTheDashboardTileNotificationAndWidget() {
        val known = base.copy(
            earDetection = both, listeningMode = ListeningMode.TRANSPARENCY,
            listeningSync = base.listeningSync.copy(modeKnown = true),
        )
        val silent = known.copy(listeningSync = known.listeningSync.copy(modeIssue = ListeningIssue.UNCONFIRMED))
        val rejected = known.copy(listeningSync = known.listeningSync.copy(modeIssue = ListeningIssue.FAILED))
        assertEquals(known.toHeroStageSlice(), silent.toHeroStageSlice())
        assertEquals(known.toListeningModeSlice(), silent.toListeningModeSlice())
        assertNull(silent.modeStatusLabel)
        assertEquals(known.modeTile(), silent.modeTile())
        assertEquals(known.liveStatus(null, true, null), silent.liveStatus(null, true, null))
        assertEquals(WidgetSnapshot.of(known, false), WidgetSnapshot.of(silent, false))
        assertTrue(rejected.toHeroStageSlice().modeFailed)
        assertEquals(R.string.listening_failed, rejected.modeTile().subtitle)
        assertEquals(R.string.listening_failed, rejected.liveStatus(null, true, null).modeStatus)
        assertEquals(R.string.listening_failed, WidgetSnapshot.of(rejected, false).noise.status)
        assertEquals(ListeningMode.TRANSPARENCY, rejected.visibleMode)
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
            repo.applyRemoteControlCommand(ControlCommandId.LISTENING_MODE_CONFIGS, byteArrayOf(15))
            repo.setListeningMode(ListeningMode.ANC)
            repo.setListeningMode(ListeningMode.ADAPTIVE)
            repo.setListeningMode(ListeningMode.OFF)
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
