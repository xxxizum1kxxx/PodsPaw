package com.podspaw

import com.podspaw.core.settings.AppSettings
import com.podspaw.data.ConnectionState
import com.podspaw.data.DisconnectReason
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.HardwareCustomEq
import com.podspaw.protocol.ListeningMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ConnectionLifecycleTest {
    private val sentAacp = mutableListOf<ByteArray>()

    @Before
    fun setUp() {
        sentAacp.clear()
        PodsRepository.onSendAacpPacket = { sentAacp += it }
        if (PodsRepository.state.value.previewDemoMode) {
            PodsRepository.toggleDemoPreview()
        }
        PodsRepository.onDisconnected(DisconnectReason.NO_PAIRED_DEVICE)
        sentAacp.clear()
    }

    @After
    fun tearDown() {
        PodsRepository.onSendAacpPacket = null
        if (PodsRepository.state.value.previewDemoMode) {
            PodsRepository.toggleDemoPreview()
        }
        AppSettings.set(AppSettings.previewDemoModelId, AirPodsModels.AirPodsPro3.id)
        PodsRepository.onDisconnected(DisconnectReason.NONE)
    }

    @Test fun restoringTheRadioOrPermissionRestoresTheButtonWithoutInitiatingARead() {
        for (reason in DisconnectReason.entries) {
            PodsRepository.onDisconnected(reason)
            val before = PodsRepository.state.value
            PodsRepository.onPairedDeviceAvailable()
            val expected = if (reason == DisconnectReason.CONNECTION_FAILED) reason else DisconnectReason.NONE
            assertEquals(before.copy(disconnectReason = expected), PodsRepository.state.value)
            assertTrue(sentAacp.isEmpty())
        }
    }

    @Test
    fun earlyMusicCannotWriteControlsUntilDirectDataConfirmsUse() {
        val address = "AA:33:33:44:55:66"
        val model = AirPodsModels.AirPodsPro3
        PodsRepository.selectTarget(address, model.name)
        PodsRepository.markReading(address)
        PodsRepository.updateLinks { it.copy(music = true, routed = true, sessionId = 9L) }
        fun assertReadOnly() {
            val state = PodsRepository.state.value
            assertTrue(state.links.music)
            assertFalse(state.isConnected || state.mediaAvailable || state.acceptsControl(9L))
            PodsRepository.setListeningMode(ListeningMode.TRANSPARENCY)
            assertTrue(sentAacp.isEmpty())
        }
        assertReadOnly()
        PodsRepository.finishReading(address, failed = true)
        assertReadOnly()
        PodsRepository.onConnected(model.name, address, model, confirmedData = true)
        assertReadOnly()
        val inside = EarDetectionState(leftInCase = true, rightInCase = true)
        PodsRepository.updateEarDetection(inside.copy(leftInCase = false, leftInEar = true))
        assertTrue(PodsRepository.state.value.acceptsControl(9L))
        assertTrue(PodsRepository.state.value.mediaAvailable)
        PodsRepository.updateEarDetection(inside)
        assertReadOnly()
    }

    @Test
    fun confirmedDataDoesNotEnableControlsUntilMusicAndSurvivesProfileLoss() {
        val address = "AA:33:33:44:55:66"
        PodsRepository.selectTarget(address, "Pro 3")
        PodsRepository.onConnected("Pro 3", address, AirPodsModels.AirPodsPro3, confirmedData = true)
        assertTrue(PodsRepository.state.value.aacpConnected)
        assertFalse(PodsRepository.state.value.isConnected)
        PodsRepository.updateLinks { it.copy(calls = true) }
        assertFalse(PodsRepository.state.value.isConnected)
        PodsRepository.updateLinks { it.copy(music = true, routed = true, sessionId = 7L) }
        assertFalse(PodsRepository.state.value.isConnected)
        val inside = com.podspaw.protocol.EarDetectionState(leftInCase = true, rightInCase = true)
        PodsRepository.updateEarDetection(inside)
        assertFalse(PodsRepository.state.value.acceptsControl(7L))
        assertFalse(PodsRepository.state.value.mediaAvailable)
        PodsRepository.setListeningMode(ListeningMode.OFF)
        assertTrue(sentAacp.isEmpty())
        PodsRepository.updateEarDetection(inside.copy(rightInCase = false))
        assertTrue(PodsRepository.state.value.acceptsControl(7L))
        assertTrue(PodsRepository.state.value.mediaAvailable)
        assertTrue(PodsRepository.autoEq.state.value.airPodsConnected)
        PodsRepository.updateEarDetection(inside)
        assertFalse(PodsRepository.autoEq.state.value.airPodsConnected)
        assertFalse(PodsRepository.state.value.acceptsControl(7L))
        PodsRepository.updateEarDetection(inside.copy(leftInCase = false))
        assertTrue(PodsRepository.state.value.isConnected)
        PodsRepository.updateLinks { it.copy(music = false) }
        assertFalse(PodsRepository.state.value.isConnected)
        assertTrue(PodsRepository.state.value.aacpConnected)
        PodsRepository.updateLinks { it.copy(music = true) }
        PodsRepository.finishReading(address, failed = false)
        assertFalse(PodsRepository.state.value.aacpConnected)
        assertTrue(PodsRepository.state.value.links.music)
        PodsRepository.selectTarget("other", "Other")
        PodsRepository.onConnected("Pro 3", address, AirPodsModels.AirPodsPro3, confirmedData = true)
        assertFalse(PodsRepository.state.value.aacpConnected)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun caseExpiresWithNoUiRefreshEvenWhenTimerWakesOneMillisecondEarly() = runTest {
        val previousClock = PodsRepository.elapsedMs
        val previousScope = PodsRepository.expiryScope
        try {
            PodsRepository.expiryScope = this
            PodsRepository.elapsedMs = { testScheduler.currentTime.let { if (it >= 300_000L) it - 1 else it } }
            PodsRepository.selectTarget("A", "Pro 3")
            PodsRepository.updateBatteries(listOf(BatteryReading(BatteryComponent.CASE, 83, BatteryStatus.CHARGING)))
            advanceTimeBy(11_000)
            PodsRepository.finishReading("A", failed = false)
            PodsRepository.onDisconnected(keepCaseHistory = true)
            assertTrue(PodsRepository.state.value.caseBattery.historical)
            advanceTimeBy(289_000)
            runCurrent()
            assertTrue(PodsRepository.state.value.caseBattery.historical)
            advanceTimeBy(1)
            runCurrent()
            assertEquals("—", PodsRepository.state.value.caseBattery.percentage)
        } finally {
            PodsRepository.onDisconnected()
            PodsRepository.elapsedMs = previousClock
            PodsRepository.expiryScope = previousScope
        }
    }

    @Test
    fun physicalDisconnectKeepsOnlyFadedCaseUntilOriginalDeadline() {
        val previousClock = PodsRepository.elapsedMs
        try {
            var now = 100L
            PodsRepository.elapsedMs = { now }
            PodsRepository.selectTarget("A", "Pro 3")
            val box = BatteryReading(BatteryComponent.CASE, 67, BatteryStatus.CHARGING)
            PodsRepository.updateBatteries(listOf(box, box.copy(component = BatteryComponent.LEFT)))
            now += 500
            PodsRepository.finishReading("A", failed = false)
            assertTrue(PodsRepository.state.value.caseBattery.historical)
            PodsRepository.onDisconnected(keepCaseHistory = true)
            val state = PodsRepository.state.value
            assertFalse(state.leftBattery.isAvailable)
            assertEquals(67, state.caseBattery.level)
            assertFalse(state.caseBattery.isCharging)
            now = 300100L
            PodsRepository.refreshReadings()
            assertFalse(PodsRepository.state.value.caseBattery.isAvailable)
            PodsRepository.updateBatteries(listOf(box))
            PodsRepository.onDisconnected(keepCaseHistory = true)
            PodsRepository.selectTarget("B", "Other")
            assertFalse(PodsRepository.state.value.caseBattery.isAvailable)
        } finally {
            PodsRepository.elapsedMs = previousClock
        }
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
        PodsRepository.updateHardwareEq(HardwareCustomEq(enabled = true, low = 65, mid = 40, high = 70))
        PodsRepository.setChimeVolume(42)
        PodsRepository.updateControls {
            it.copy(
                ancWithOneBud = !it.ancWithOneBud,
                headTrackingEnabled = !it.headTrackingEnabled,
            )
        }
        PodsRepository.renameDevice("Should Not Apply")

        assertEquals(before, PodsRepository.state.value)
        assertTrue("Disconnected writes must emit zero AACP packets", sentAacp.isEmpty())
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
    fun simulatedControlsCannotUseRealTransportPreferencesOrSystemSurfaces() {
        val repo = PodsRepository
        repo.selectTarget("A", "Real")
        repo.updateLinks { it.copy(sessionId = 42, discovered = true) }
        val savedName = AppSettings.lastDeviceName.value
        val savedGestures = AppSettings.headGesturesEnabled.value
        val savedOff = AppSettings.allowOffListeningMode.value
        val originalProfile = repo.autoEq.state.value.activeProfile
        val sideEffects = mutableListOf<String>()
        repo.onRenameAlias = { sideEffects += "rename" }
        repo.onSetHeadTracking = { sideEffects += "track" }
        repo.onDisconnectRequested = { sideEffects += "disconnect" }
        try {
            repo.toggleDemoPreview(AirPodsModels.AirPodsPro3)
            repo.renameDevice("Test")
            repo.updateControls { it.copy(
                headTrackingEnabled = true, headGesturesEnabled = !savedGestures, allowOffListeningMode = !savedOff,
            ) }
            repo.setPpeWorkspaceProtection(true)
            repo.onConnected("Real", "A", AirPodsModels.AirPodsPro2USBC)
            repo.onDisconnected(DisconnectReason.BLUETOOTH_OFF)
            val demo = repo.state.value
            assertTrue(demo.previewDemoMode)
            assertTrue(demo.controls.ppeWorkspaceProtection)
            assertEquals("Test", demo.deviceName)
            assertNull(demo.deviceAddress)
            assertEquals(0L, demo.links.sessionId)
            assertFalse(demo.mediaAvailable)
            assertFalse(repo.autoEq.state.value.airPodsConnected)
            assertFalse(repo.autoEq.state.value.shouldAttachBackend)
            assertFalse(demo.forSystemSurface().isConnected)
            assertFalse(demo.forSystemSurface().caseBattery.isAvailable)
            repo.requestDisconnect()
            assertFalse(repo.state.value.previewDemoMode)
            assertFalse(repo.state.value.controls.ppeWorkspaceProtection)
            assertEquals(savedGestures, AppSettings.headGesturesEnabled.value)
            assertEquals(savedOff, AppSettings.allowOffListeningMode.value)
            assertEquals(savedName, AppSettings.lastDeviceName.value)
            assertEquals(originalProfile, repo.autoEq.state.value.activeProfile)
            assertTrue(sentAacp.isEmpty())
            assertTrue(sideEffects.isEmpty())
        } finally {
            repo.onRenameAlias = null
            repo.onSetHeadTracking = null
            repo.onDisconnectRequested = null
        }
    }

    @Test
    fun demoNeverDisplacesALiveDataOrAudioSession() {
        val repo = PodsRepository
        repo.selectTarget("A", "Real")
        repo.updateLinks { it.copy(calls = true) }
        repo.toggleDemoPreview()
        assertFalse(repo.state.value.previewDemoMode)
        repo.updateLinks { it.copy(calls = false) }
        repo.onConnected("Real", "A", AirPodsModels.AirPodsPro3, confirmedData = true)
        val before = repo.state.value
        assertTrue(before.dataOnly)
        repo.toggleDemoPreview()
        assertEquals(before, repo.state.value)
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

    @Test
    fun demoPreviewModelSelectionUpdatesStateCapabilitiesAndAutoEq() {
        PodsRepository.autoEq.setAutoMatch(true)
        PodsRepository.toggleDemoPreview(AirPodsModels.AirPodsPro3)
        assertEquals(AirPodsModels.AirPodsPro3, PodsRepository.state.value.model)
        assertEquals("airpods_pro_3", PodsRepository.autoEq.state.value.activeProfile.modelKey)

        PodsRepository.selectDemoPreviewModel(AirPodsModels.AirPodsMaxUSBC)
        val maxState = PodsRepository.state.value
        assertEquals(AirPodsModels.AirPodsMaxUSBC, maxState.model)
        assertEquals(BatteryComponent.HEADSET, maxState.leftBattery.component)
        assertFalse(maxState.rightBattery.isAvailable)
        assertFalse(maxState.caseBattery.isAvailable)
        assertFalse(maxState.conversationalAwareness)
        assertEquals(ListeningMode.ANC, maxState.listeningMode)
        assertEquals("airpods_max", PodsRepository.autoEq.state.value.activeProfile.modelKey)

        PodsRepository.selectDemoPreviewModel(AirPodsModels.AirPods1)
        val ap1State = PodsRepository.state.value
        assertEquals(AirPodsModels.AirPods1, ap1State.model)
        assertEquals(BatteryComponent.LEFT, ap1State.leftBattery.component)
        assertTrue(ap1State.rightBattery.isAvailable)
        assertTrue(ap1State.caseBattery.isAvailable)
        assertEquals(ListeningMode.OFF, ap1State.listeningMode)
        assertEquals("airpods_4_anc", PodsRepository.autoEq.state.value.activeProfile.modelKey)

        PodsRepository.toggleDemoPreview()
        assertFalse(PodsRepository.state.value.previewDemoMode)
        assertEquals(AirPodsModels.AirPods1.id, AppSettings.previewDemoModelId.value)
    }
}
