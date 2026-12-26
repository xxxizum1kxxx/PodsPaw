package com.podspaw

import com.podspaw.data.ConnectionState
import com.podspaw.data.DisconnectReason
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.data.StemPressAction
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.AttHandle
import com.podspaw.protocol.HardwareCustomEq
import com.podspaw.protocol.HearingAidConfig
import com.podspaw.protocol.ListeningMode
import com.podspaw.protocol.TransparencyConfig
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ConnectionLifecycleTest {
    private val sentAacp = mutableListOf<ByteArray>()
    private val sentAtt = mutableListOf<Pair<AttHandle, ByteArray>>()

    @Before
    fun setUp() {
        sentAacp.clear()
        sentAtt.clear()
        PodsRepository.onSendAacpPacket = { sentAacp += it }
        PodsRepository.onSendAttWrite = { h, d -> sentAtt += h to d }
        if (PodsRepository.state.value.previewDemoMode) {
            PodsRepository.toggleDemoPreview()
        }
        PodsRepository.onDisconnected(DisconnectReason.NO_PAIRED_DEVICE)
        sentAacp.clear()
        sentAtt.clear()
    }

    @After
    fun tearDown() {
        PodsRepository.onSendAacpPacket = null
        PodsRepository.onSendAttWrite = null
        if (PodsRepository.state.value.previewDemoMode) {
            PodsRepository.toggleDemoPreview()
        }
        PodsRepository.onDisconnected(DisconnectReason.NONE)
    }

    @Test
    fun defaultUiStateHasNoHardcodedDeviceName() {
        val fresh = PodsUiState()
        assertEquals(ConnectionState.DISCONNECTED, fresh.connectionState)
        assertEquals(DisconnectReason.NONE, fresh.disconnectReason)
        assertEquals("", fresh.deviceName)
        assertFalse(fresh.isConnected)
    }

    @Test
    fun disconnectedWritesDoNotMutateStateOrEmitPackets() {
        val before = PodsRepository.state.value
        assertFalse(before.isConnected)

        PodsRepository.setListeningMode(
            if (before.listeningMode == ListeningMode.TRANSPARENCY) ListeningMode.ANC else ListeningMode.TRANSPARENCY,
        )
        PodsRepository.cycleListeningMode()
        PodsRepository.setAdaptiveStrength((before.adaptiveStrength + 17) % 100)
        PodsRepository.setConversationalAwareness(!before.conversationalAwareness)
        PodsRepository.setPersonalizedVolume(!before.personalizedVolume)
        PodsRepository.setLoudSoundReduction(!before.loudSoundReduction)
        PodsRepository.updateHardwareEq(HardwareCustomEq(enabled = true, low = 65, mid = 40, high = 70))
        PodsRepository.updateTransparency(TransparencyConfig(enabled = !before.transparencyConfig.enabled, amplification = 0.75f))
        PodsRepository.updateHearingAid(HearingAidConfig(enabled = !before.hearingAidConfig.enabled))
        PodsRepository.setChimeVolume(42)
        PodsRepository.updateControls {
            it.copy(
                leftPressAndHold = StemPressAction.OFF,
                ancWithOneBud = !it.ancWithOneBud,
                headTrackingEnabled = !it.headTrackingEnabled,
            )
        }
        PodsRepository.renameDevice("Should Not Apply")

        assertEquals(before, PodsRepository.state.value)
        assertTrue("Disconnected writes must emit zero AACP packets", sentAacp.isEmpty())
        assertTrue("Disconnected writes must emit zero ATT writes", sentAtt.isEmpty())
    }

    @Test
    fun connectionLifecycleTransitionsThroughConnectingConnectedAndDisconnectReasons() {
        PodsRepository.onDisconnected(DisconnectReason.BLUETOOTH_OFF)
        assertEquals(ConnectionState.DISCONNECTED, PodsRepository.state.value.connectionState)
        assertEquals(DisconnectReason.BLUETOOTH_OFF, PodsRepository.state.value.disconnectReason)

        PodsRepository.onConnecting("My AirPods", "11:22:33:44:55:66", AirPodsModels.AirPodsPro2USBC)
        assertEquals(ConnectionState.CONNECTING, PodsRepository.state.value.connectionState)
        assertEquals(DisconnectReason.NONE, PodsRepository.state.value.disconnectReason)
        assertEquals("My AirPods", PodsRepository.state.value.deviceName)
        assertFalse(PodsRepository.state.value.isConnected)

        PodsRepository.onConnected("My AirPods", "11:22:33:44:55:66", AirPodsModels.AirPodsPro2USBC)
        assertEquals(ConnectionState.CONNECTED, PodsRepository.state.value.connectionState)
        assertEquals(DisconnectReason.NONE, PodsRepository.state.value.disconnectReason)
        assertTrue(PodsRepository.state.value.isConnected)

        PodsRepository.onDisconnected(DisconnectReason.CONNECTION_FAILED)
        assertEquals(ConnectionState.DISCONNECTED, PodsRepository.state.value.connectionState)
        assertEquals(DisconnectReason.CONNECTION_FAILED, PodsRepository.state.value.disconnectReason)
        assertFalse(PodsRepository.state.value.isConnected)

        PodsRepository.onDisconnected(DisconnectReason.NO_PAIRED_DEVICE)
        assertEquals("", PodsRepository.state.value.deviceName)
        assertNull(PodsRepository.state.value.deviceAddress)
    }

    @Test
    fun demoPreviewPreservesInteractiveControlsAndCleansUpOnExit() {
        PodsRepository.toggleDemoPreview(AirPodsModels.AirPodsPro2USBC)
        assertTrue(PodsRepository.state.value.previewDemoMode)
        assertTrue(PodsRepository.state.value.isConnected)
        assertEquals(DisconnectReason.NONE, PodsRepository.state.value.disconnectReason)

        PodsRepository.setListeningMode(ListeningMode.TRANSPARENCY)
        assertEquals(ListeningMode.TRANSPARENCY, PodsRepository.state.value.listeningMode)

        PodsRepository.toggleDemoPreview()
        assertFalse(PodsRepository.state.value.previewDemoMode)
        assertFalse(PodsRepository.state.value.isConnected)
        assertEquals("", PodsRepository.state.value.deviceName)
        assertNull(PodsRepository.state.value.firmwareVersion)
    }
}
