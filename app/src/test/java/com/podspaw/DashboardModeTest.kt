package com.podspaw

import com.podspaw.core.settings.AppSettings
import com.podspaw.data.BluetoothLinks
import com.podspaw.data.BudPosition
import com.podspaw.data.ConnectionState
import com.podspaw.data.ControlsConfig
import com.podspaw.data.ListeningSync
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.data.canRequestMode
import com.podspaw.data.dashboardMode
import com.podspaw.data.visibleMode
import com.podspaw.feature.dashboard.DashboardStatus
import com.podspaw.feature.dashboard.toHeroStageSlice
import com.podspaw.feature.dashboard.toListeningModeSlice
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.ListeningMode.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class DashboardModeTest {
    private val both = EarDetectionState(leftInEar = true, rightInEar = true)
    private val one = EarDetectionState(leftInEar = true, rightInCase = true)
    private val waiting = PodsUiState(
        model = AirPodsModels.AirPodsPro3,
        connectionState = ConnectionState.CONNECTED,
        aacpConnected = true,
        earDetection = both,
        listeningSync = ListeningSync(previousStereoMode = ADAPTIVE),
    )

    @Test fun earlyModeDoesNotEnableControlsOrLeakIntoTheCase() {
        val dataOnly = waiting.copy(
            connectionState = ConnectionState.DISCONNECTED,
            links = BluetoothLinks(position = BudPosition.OUTSIDE),
        )
        assertEquals(DashboardStatus.DATA_CONNECTED, dataOnly.toHeroStageSlice().status)
        assertEquals(ADAPTIVE, dataOnly.toHeroStageSlice().listeningMode)
        assertFalse(dataOnly.canRequestMode(ADAPTIVE))
        assertNull(dataOnly.copy(links = BluetoothLinks()).dashboardMode)
        assertNull(dataOnly.copy(earDetection = EarDetectionState(leftInCase = true, rightInCase = true)).dashboardMode)
        assertNull(dataOnly.copy(aacpConnected = false).dashboardMode)
        assertEquals(TRANSPARENCY, waiting.copy(earDetection = one).dashboardMode)
        assertEquals(TRANSPARENCY, waiting.copy(model = AirPodsModels.AirPodsPro1).dashboardMode)
        assertNull(waiting.copy(model = AirPodsModels.AirPods1).dashboardMode)
        assertEquals(TRANSPARENCY, waiting.copy(
            listeningSync = ListeningSync(previousStereoMode = OFF),
            controls = ControlsConfig(allowOffListeningMode = false),
        ).dashboardMode)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun reconnectPreviewsOnlyThisPairsLastStereoReportUntilTheFirstFreshReply() = runTest {
        val repo = PodsRepository
        val scope = repo.listeningScope
        val key = AppSettings.stereoModesByAddress
        val history = key.value
        val writes = mutableListOf<ByteArray>()
        val sender = repo.onSendAacpPacket
        fun connect(address: String, ear: EarDetectionState = both) {
            repo.onConnected("Pro", address, AirPodsModels.AirPodsPro3, initialEar = ear)
        }
        try {
            AppSettings.set(key, "")
            repo.listeningScope = this
            repo.onSendAacpPacket = { writes += it }
            connect("pair-A")
            repo.setListeningMode(ADAPTIVE, fromRemote = true)
            repo.onDisconnected()
            connect("pair-A", one)
            repo.setListeningMode(TRANSPARENCY, fromRemote = true)
            repo.onDisconnected()
            connect("pair-B")
            assertEquals(TRANSPARENCY, repo.state.value.dashboardMode)
            repo.setListeningMode(ANC, fromRemote = true)
            repo.onDisconnected()
            connect("PAIR-A")
            val start = repo.state.value
            assertEquals(ADAPTIVE, start.toHeroStageSlice().listeningMode)
            assertEquals(ADAPTIVE, start.toListeningModeSlice().listeningMode)
            assertFalse(start.toListeningModeSlice().confirmed)
            assertFalse(start.listeningSync.modeKnown)
            assertFalse(start.listeningSync.oneBudKnown)
            assertNull(start.visibleMode)
            advanceTimeBy(3_000)
            assertEquals(ADAPTIVE, repo.state.value.dashboardMode)
            repo.setListeningMode(TRANSPARENCY, fromRemote = true)
            assertEquals(TRANSPARENCY, repo.state.value.dashboardMode)
            assertTrue(repo.state.value.toListeningModeSlice().confirmed)
            assertTrue(writes.isEmpty())
        } finally {
            repo.onDisconnected()
            repo.listeningScope = scope
            repo.onSendAacpPacket = sender
            AppSettings.set(key, history)
        }
    }
}
