package com.podspaw

import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.FilterType
import com.podspaw.audio.eq.PeqBand
import com.podspaw.audio.eq.PersonalTiltConfig
import com.podspaw.audio.eq.TargetCurve
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.ControlsConfig
import com.podspaw.data.PodsRepository
import com.podspaw.protocol.AacpOpcodes
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.BleProximityStatus
import com.podspaw.protocol.ControlCommandId
import com.podspaw.protocol.HeadGesture
import com.podspaw.protocol.ListeningMode
import com.podspaw.protocol.StemPressBudType
import com.podspaw.protocol.StemPressType
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Guarantees NO UI control silently mutates only in-memory state without emitting
 * its real AACP wire packet, and verifies remote-sync + persistence wiring.
 */
class PodsRepositoryWiringTest {
    private val sentAacp = mutableListOf<ByteArray>()
    private var persistCalls = 0
    private var notifCalls = 0

    @Before
    fun setUp() {
        sentAacp.clear()
        persistCalls = 0
        notifCalls = 0
        PodsRepository.onSendAacpPacket = { sentAacp += it }
        PodsRepository.onPersistEqState = { persistCalls++ }
        PodsRepository.onStateUpdatedForNotification = { notifCalls++ }
        // Reset controls deterministically without emitting wire packets.
        PodsRepository.onConnected(
            "AirPods Pro 2", "AA:BB:CC:11:22:33", AirPodsModels.AirPodsPro2USBC,
            initialEar = com.podspaw.protocol.EarDetectionState(leftInEar = true, rightInEar = true),
        )
        PodsRepository.hydrateLocalControls(headGestures = true)
        sentAacp.clear()
        persistCalls = 0
        notifCalls = 0
    }

    @After
    fun tearDown() {
        PodsRepository.stopObservingPairings()
        PodsRepository.onSendAacpPacket = null
        PodsRepository.onPersistEqState = null
        PodsRepository.onStateUpdatedForNotification = null
        PodsRepository.hydrateLocalControls(headGestures = true)
        PodsRepository.onDisconnected()
        PodsRepository.autoEq.updateTilt { PersonalTiltConfig() }
    }

    private fun controlPackets(): List<Pair<ControlCommandId, ByteArray>> =
        sentAacp
            .filter { it.size >= 11 && it[4] == AacpOpcodes.CONTROL_COMMAND }
            .mapNotNull { pkt ->
                val id = ControlCommandId.fromCode(pkt[6]) ?: return@mapNotNull null
                id to pkt.copyOfRange(7, 11)
            }

    @Test
    fun malformedRemoteValuesNeverOverrideTheLastTrustedSetting() {
        PodsRepository.applyRemoteControlCommand(ControlCommandId.CONVERSATION_DETECT_CONFIG, byteArrayOf(1))
        PodsRepository.applyRemoteControlCommand(ControlCommandId.CHIME_VOLUME, byteArrayOf(47))
        val original = PodsRepository.state.value
        PodsRepository.applyRemoteControlCommand(ControlCommandId.CONVERSATION_DETECT_CONFIG, byteArrayOf(0))
        PodsRepository.applyRemoteControlCommand(ControlCommandId.CHIME_VOLUME, byteArrayOf(-1))
        PodsRepository.applyRemoteControlCommand(ControlCommandId.MIC_MODE, byteArrayOf(4))
        PodsRepository.applyRemoteControlCommand(ControlCommandId.SLEEP_DETECTION_CONFIG, byteArrayOf(5))
        assertEquals(original, PodsRepository.state.value)
        assertTrue(sentAacp.isEmpty())
    }

    @Test
    fun everySmartAudioAndControlToggleEmitsWirePackets() {
        PodsRepository.onDeviceInfoReceived(com.podspaw.protocol.AirPodsDeviceInfo(modelNumber = "A3065"))
        PodsRepository.setListeningMode(ListeningMode.TRANSPARENCY)
        PodsRepository.setPersonalizedVolume(true)
        PodsRepository.setConversationalAwareness(true)
        PodsRepository.setPpeWorkspaceProtection(true)
        PodsRepository.setChimeVolume(65)
        val prevSwipeSpeed = PodsRepository.state.value.controls.volumeSwipeSpeed
        val nextSwipeSpeed = if (prevSwipeSpeed == 2) 1 else 2
        val prevMuteAction = PodsRepository.state.value.controls.muteCallAction
        val nextMuteAction = if (prevMuteAction == 1) 0 else 1
        val prevCrown = PodsRepository.state.value.controls.crownRotationReversed
        val prevCycleMask = PodsRepository.state.value.controls.listeningCycleMask
        val nextCycleMask = if (prevCycleMask == 0b1101) 0b1011 else 0b1101
        val prevOneBud = PodsRepository.state.value.controls.ancWithOneBud
        val prevSleep = PodsRepository.state.value.controls.pauseOnSleep
        val prevHeadTrack = PodsRepository.state.value.controls.headTrackingEnabled

        PodsRepository.updateControls {
            it.copy(
                listeningCycleMask = nextCycleMask,
                ancWithOneBud = !prevOneBud,
                pauseOnSleep = !prevSleep,
                headTrackingEnabled = !prevHeadTrack,
                volumeSwipeSpeed = nextSwipeSpeed,
                crownRotationReversed = !prevCrown,
                muteCallAction = nextMuteAction,
            )
        }

        val cmds = controlPackets()
        val controlIds = cmds.map { it.first }.toSet()

        assertTrue(ControlCommandId.LISTENING_MODE in controlIds)
        assertTrue(ControlCommandId.ADAPTIVE_VOLUME_CONFIG in controlIds)
        assertTrue(ControlCommandId.CONVERSATION_DETECT_CONFIG in controlIds)
        assertTrue(ControlCommandId.PPE_TOGGLE_CONFIG in controlIds)
        assertTrue(ControlCommandId.LISTENING_MODE_CONFIGS in controlIds)
        assertTrue(ControlCommandId.ONE_BUD_ANC_MODE in controlIds)
        assertTrue(ControlCommandId.SLEEP_DETECTION_CONFIG in controlIds)
        assertTrue(ControlCommandId.VOLUME_SWIPE_INTERVAL in controlIds)
        assertFalse(ControlCommandId.CROWN_ROTATION_DIRECTION in controlIds)
        assertEquals(prevCrown, PodsRepository.state.value.controls.crownRotationReversed)
        assertTrue(ControlCommandId.CALL_MANAGEMENT_CONFIG in controlIds)
        assertTrue(ControlCommandId.CHIME_VOLUME in controlIds)
        assertTrue(sentAacp.any { it[4] == AacpOpcodes.HEAD_TRACKING })

        // Verify volumeSwipeSpeed + 1 wire alignment
        val swipePayload = cmds.last { it.first == ControlCommandId.VOLUME_SWIPE_INTERVAL }.second
        assertEquals((nextSwipeSpeed + 1).toByte(), swipePayload[0])

        // Verify 2-byte CALL_MANAGEMENT_CONFIG (00 02 when flipped, 00 03 default)
        val callPayload = cmds.last { it.first == ControlCommandId.CALL_MANAGEMENT_CONFIG }.second
        assertArrayEquals(
            if (nextMuteAction == 1) byteArrayOf(0x00, 0x02, 0x00, 0x00) else byteArrayOf(0x00, 0x03, 0x00, 0x00),
            callPayload,
        )

        // Verify 2-byte CHIME_VOLUME ([level, 0x50])
        val chimePayload = cmds.last { it.first == ControlCommandId.CHIME_VOLUME }.second
        assertEquals(65.toByte(), chimePayload[0])
        assertEquals(0x50.toByte(), chimePayload[1])
    }

    @Test
    fun onlyTheCurrentMaxReportCanEnableTheCrownAndNeverThePro3Toggle() {
        PodsRepository.setPpeWorkspaceProtection(true)
        PodsRepository.updateControls { it.copy(crownRotationReversed = true, ppeWorkspaceProtection = true) }
        assertTrue(controlPackets().isEmpty())
        PodsRepository.onDeviceInfoReceived(com.podspaw.protocol.AirPodsDeviceInfo(modelNumber = "A3184"))
        PodsRepository.setPpeWorkspaceProtection(true)
        val previous = PodsRepository.state.value.controls.crownRotationReversed
        PodsRepository.updateControls {
            it.copy(crownRotationReversed = !previous, ppeWorkspaceProtection = true, ancWithOneBud = true)
        }
        val command = controlPackets().single()
        assertEquals(ControlCommandId.CROWN_ROTATION_DIRECTION, command.first)
        assertEquals(if (previous) 2 else 1, command.second[0].toInt())
        assertFalse(PodsRepository.state.value.controls.ancWithOneBud)
    }

    @Test
    fun autoEqPersistCallbackFiresOnTiltAndProfileChanges() {
        persistCalls = 0
        PodsRepository.autoEq.updateTilt { PersonalTiltConfig(bassShelfDb = 2.0f) }
        assertTrue("Expected onPersistEqState to fire on tilt update", persistCalls > 0)
    }

    @Test
    fun manualMatchingChoicePersistsWithProfileSelection() {
        val prior = PodsRepository.autoEq.state.value.autoMatch
        try {
            PodsRepository.autoEq.setAutoMatch(!prior)
            assertEquals(!prior, AppSettings.autoEqAutoMatch.value)
        } finally {
            PodsRepository.autoEq.setAutoMatch(prior)
        }
        assertEquals(prior, AppSettings.autoEqAutoMatch.value)
    }

    @Test
    fun selectedProfileIdPersistsAcrossSelectBandEditImportAndDelete() {
        val pro3 = BuiltInEqCatalog.defaultForModel("airpods_pro_3")
        PodsRepository.selectProfile(pro3)
        assertEquals(pro3.id, AppSettings.autoEqSelectedProfileId.value)

        // In-place edit on built-in preset keeps its ID and persists as an override
        val edited = PodsRepository.autoEq.withUpdatedBands(
            pro3,
            pro3.bands + PeqBand(FilterType.PEAKING, 1000.0, 1.0, 1.4),
        )
        PodsRepository.autoEq.updateActiveProfileBands(edited)
        assertEquals(pro3.id, AppSettings.autoEqSelectedProfileId.value)
        assertTrue(PodsRepository.autoEq.state.value.isActiveBuiltInModified)

        // Restore built-in preset back to factory
        assertTrue(PodsRepository.autoEq.restoreActiveBuiltInToFactory())
        assertFalse(PodsRepository.autoEq.state.value.isActiveBuiltInModified)

        // Import adds custom profile and persists its ID
        val imported = pro3.copy(
            id = "custom_import_wiring_test",
            name = "Imported Test",
            targetCurve = TargetCurve.CUSTOM,
            isBuiltIn = false,
        )
        PodsRepository.autoEq.addCustomProfile(imported)
        assertEquals(imported.id, AppSettings.autoEqSelectedProfileId.value)

        // Deleting active imported profile falls back to its modelKey default and persists it
        PodsRepository.autoEq.deleteCustomProfile(imported.id)
        assertEquals("pro3_jm1_tilt", AppSettings.autoEqSelectedProfileId.value)

        // Clean up repo singleton state
        PodsRepository.selectProfile(BuiltInEqCatalog.defaultForModel("airpods_pro_2"))
    }

    @Test
    fun applyRemoteControlCommandSyncsStateWithoutEchoingPackets() {
        sentAacp.clear()

        PodsRepository.applyRemoteControlCommand(ControlCommandId.LISTENING_MODE, byteArrayOf(ListeningMode.ADAPTIVE.code))
        PodsRepository.applyRemoteControlCommand(ControlCommandId.AUTO_ANC_STRENGTH, byteArrayOf(30)) // inverted -> 70
        PodsRepository.applyRemoteControlCommand(ControlCommandId.CONVERSATION_DETECT_CONFIG, byteArrayOf(0x02))
        PodsRepository.applyRemoteControlCommand(ControlCommandId.ADAPTIVE_VOLUME_CONFIG, byteArrayOf(0x01))
        PodsRepository.applyRemoteControlCommand(ControlCommandId.PPE_TOGGLE_CONFIG, byteArrayOf(0x02))
        PodsRepository.applyRemoteControlCommand(ControlCommandId.ALLOW_OFF_OPTION, byteArrayOf(0x02))
        PodsRepository.applyRemoteControlCommand(ControlCommandId.ONE_BUD_ANC_MODE, byteArrayOf(0x01))
        PodsRepository.applyRemoteControlCommand(ControlCommandId.VOLUME_SWIPE_MODE, byteArrayOf(0x02))
        PodsRepository.applyRemoteControlCommand(ControlCommandId.VOLUME_SWIPE_INTERVAL, byteArrayOf(0x03)) // wire 3 -> ui 2
        PodsRepository.applyRemoteControlCommand(ControlCommandId.DOUBLE_CLICK_INTERVAL, byteArrayOf(0x02))
        PodsRepository.applyRemoteControlCommand(ControlCommandId.CLICK_HOLD_INTERVAL, byteArrayOf(0x01))
        PodsRepository.applyRemoteControlCommand(ControlCommandId.MIC_MODE, byteArrayOf(0x02))
        PodsRepository.applyRemoteControlCommand(ControlCommandId.LISTENING_MODE_CONFIGS, byteArrayOf(0x0A))
        PodsRepository.applyRemoteControlCommand(ControlCommandId.SLEEP_DETECTION_CONFIG, byteArrayOf(0x01))
        PodsRepository.applyRemoteControlCommand(ControlCommandId.CROWN_ROTATION_DIRECTION, byteArrayOf(0x01))
        PodsRepository.applyRemoteControlCommand(ControlCommandId.CLICK_HOLD_MODE, byteArrayOf(0x01, 0x05))
        PodsRepository.applyRemoteControlCommand(ControlCommandId.CALL_MANAGEMENT_CONFIG, byteArrayOf(0x00, 0x02))

        assertTrue("Remote sync must never echo AACP packets", sentAacp.isEmpty())

        val s = PodsRepository.state.value
        assertEquals(ListeningMode.ADAPTIVE, s.listeningMode)
        assertEquals(70, s.adaptiveStrength)
        assertFalse(s.conversationalAwareness)
        assertFalse(s.personalizedVolume.not())
        assertFalse(s.controls.ppeWorkspaceProtection)
        assertFalse(s.controls.allowOffListeningMode)
        assertTrue(s.controls.ancWithOneBud)
        assertFalse(s.controls.volumeSwipe)
        assertEquals(2, s.controls.volumeSwipeSpeed)
        assertEquals(2, s.controls.pressSpeed)
        assertEquals(1, s.controls.holdDuration)
        assertEquals(2, s.controls.micMode)
        assertEquals(0x0A, s.controls.listeningCycleMask)
        assertTrue(s.controls.pauseOnSleep)
        assertTrue(s.controls.crownRotationReversed)
        assertEquals(1, s.controls.muteCallAction)
        assertEquals(0, s.controls.endCallAction)
    }

    @Test
    fun headGesturesEnabledGatesEventsAndClearsLastGesture() {
        PodsRepository.updateControls { it.copy(headGesturesEnabled = true) }
        PodsRepository.onHeadGesture(HeadGesture.NOD_YES)
        assertEquals(HeadGesture.NOD_YES, PodsRepository.state.value.controls.lastHeadGesture)

        PodsRepository.updateControls { it.copy(headGesturesEnabled = false) }
        assertNull(PodsRepository.state.value.controls.lastHeadGesture)

        PodsRepository.onHeadGesture(HeadGesture.SHAKE_NO)
        assertNull(PodsRepository.state.value.controls.lastHeadGesture)
    }

    @Test
    fun notifySettingsChangedInvokesObserver() {
        notifCalls = 0
        PodsRepository.notifySettingsChanged()
        assertEquals(1, notifCalls)
    }

    @Test
    fun setListeningModeOffEnablesAllowOffOptionBeforeRequestingOff() {
        sentAacp.clear()
        PodsRepository.setListeningMode(ListeningMode.OFF)

        val cmds = controlPackets()
        val allowOffIdx = cmds.indexOfFirst {
            it.first == ControlCommandId.ALLOW_OFF_OPTION && it.second[0] == 0x01.toByte()
        }
        val modeOffIdx = cmds.indexOfFirst {
            it.first == ControlCommandId.LISTENING_MODE && it.second[0] == ListeningMode.OFF.code
        }
        assertTrue("Expected ALLOW_OFF_OPTION(0x01) before OFF listening mode", allowOffIdx >= 0)
        assertTrue("Expected LISTENING_MODE(OFF) packet", modeOffIdx > allowOffIdx)

        PodsRepository.updateControls { it.copy(allowOffListeningMode = false) }
        assertFalse(AppSettings.allowOffListeningMode.value)
        PodsRepository.updateControls { it.copy(allowOffListeningMode = true) }
        assertTrue(AppSettings.allowOffListeningMode.value)
    }

    @Test
    fun longPressCyclesNoiseControlRespectingMaskAndIgnoresSinglePress() {
        assertFalse(PodsRepository.onStemPress(StemPressType.SINGLE_PRESS, StemPressBudType.RIGHT))

        PodsRepository.updateControls { it.copy(listeningCycleMask = 0b1110) }
        PodsRepository.setListeningMode(ListeningMode.ANC, fromRemote = true)
        assertTrue(PodsRepository.onStemPress(StemPressType.LONG_PRESS, StemPressBudType.RIGHT))
        assertEquals(ListeningMode.TRANSPARENCY, PodsRepository.state.value.listeningSync.pendingMode)
        assertEquals(ListeningMode.ANC, PodsRepository.state.value.listeningMode)

        // When Transparency is excluded from listeningCycleMask (0b1010 = ANC + ADAPTIVE), skip it.
        PodsRepository.updateControls { it.copy(listeningCycleMask = 0b1010) }
        assertTrue(PodsRepository.onStemPress(StemPressType.LONG_PRESS, StemPressBudType.RIGHT))
        assertEquals(ListeningMode.ADAPTIVE, PodsRepository.state.value.listeningSync.pendingMode)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun staleRemoteListeningModeEchoDuringSettlingWindowDoesNotBounceUiState() = runTest {
        val previous = PodsRepository.listeningScope
        PodsRepository.listeningScope = this
        try {
            PodsRepository.setListeningMode(ListeningMode.ANC, fromRemote = true)
            PodsRepository.setListeningMode(ListeningMode.TRANSPARENCY)
            assertEquals(ListeningMode.TRANSPARENCY, PodsRepository.state.value.listeningSync.pendingMode)
            advanceTimeBy(300)
            PodsRepository.setListeningMode(ListeningMode.ANC, fromRemote = true)
            assertEquals(ListeningMode.ANC, PodsRepository.state.value.listeningMode)
            assertEquals(ListeningMode.TRANSPARENCY, PodsRepository.state.value.listeningSync.pendingMode)
            advanceTimeBy(600)
            PodsRepository.setListeningMode(ListeningMode.TRANSPARENCY, fromRemote = true)
            advanceTimeBy(150)
            runCurrent()
            assertEquals(ListeningMode.TRANSPARENCY, PodsRepository.state.value.listeningMode)
            assertNull(PodsRepository.state.value.listeningSync.pendingMode)
            PodsRepository.setListeningMode(ListeningMode.ADAPTIVE, fromRemote = true)
            advanceTimeBy(151)
            assertEquals(ListeningMode.ADAPTIVE, PodsRepository.state.value.listeningMode)
            PodsRepository.setListeningMode(ListeningMode.OFF)
            advanceTimeBy(2_001)
            PodsRepository.setListeningMode(ListeningMode.ANC, fromRemote = true)
            advanceTimeBy(151)
            assertEquals(ListeningMode.ANC, PodsRepository.state.value.listeningMode)
        } finally {
            PodsRepository.listeningScope = previous
        }
    }

    @Test
    fun listeningCycleMaskRequiresAtLeastTwoModesAndCallControlsAreCoupled() {
        val beforeMask = PodsRepository.state.value.controls.listeningCycleMask
        PodsRepository.updateControls { it.copy(listeningCycleMask = 0b0010) } // only 1 bit
        assertEquals(beforeMask, PodsRepository.state.value.controls.listeningCycleMask)

        PodsRepository.updateControls { it.copy(muteCallAction = 1) }
        assertEquals(1, PodsRepository.state.value.controls.muteCallAction)
        assertEquals(0, PodsRepository.state.value.controls.endCallAction)

        PodsRepository.updateControls { it.copy(endCallAction = 1) }
        assertEquals(0, PodsRepository.state.value.controls.muteCallAction)
        assertEquals(1, PodsRepository.state.value.controls.endCallAction)
    }

    @Test
    fun unknownRemoteListeningModeByteDoesNotRevertToOff() {
        PodsRepository.setListeningMode(ListeningMode.ADAPTIVE, fromRemote = true)
        PodsRepository.applyRemoteControlCommand(ControlCommandId.LISTENING_MODE, byteArrayOf(0x00))
        assertEquals(ListeningMode.ADAPTIVE, PodsRepository.state.value.listeningMode)
        PodsRepository.applyRemoteControlCommand(ControlCommandId.LISTENING_MODE, byteArrayOf(0x7F))
        assertEquals(ListeningMode.ADAPTIVE, PodsRepository.state.value.listeningMode)
    }

    @Test
    fun bleProximityFillsMissingBatteryWhenAacpConnectedWithoutOverridingLiveAacp() {
        PodsRepository.onDisconnected()
        PodsRepository.onConnected("AirPods Pro 3", "AA:BB:CC:11:22:33", AirPodsModels.AirPodsPro3)
        PodsRepository.updateBatteries(
            listOf(
                BatteryReading(BatteryComponent.LEFT, 0, BatteryStatus.DISCONNECTED),
                BatteryReading(BatteryComponent.RIGHT, 84, BatteryStatus.NOT_CHARGING),
                BatteryReading(BatteryComponent.CASE, 0, BatteryStatus.DISCONNECTED),
            ),
        )
        PodsRepository.onBleProximityUpdate(
            BleProximityStatus(
                address = "AA:BB:CC:11:22:33",
                modelName = "AirPods Pro 3",
                leftBattery = 80,
                rightBattery = 70,
                caseBattery = 50,
                leftCharging = false,
                rightCharging = false,
                caseCharging = true,
                leftInEar = true,
                rightInEar = true,
                lidOpen = false,
                exactPrecision = false,
            ),
        )
        val s = PodsRepository.state.value
        assertEquals(80, s.leftBattery.level)
        assertTrue(s.leftBattery.isAvailable)
        assertEquals(84, s.rightBattery.level)
        assertEquals(50, s.caseBattery.level)
        assertTrue(s.caseBattery.isAvailable)
    }

    @Test
    fun updateBatteriesPreservesValidCaseLevelWhenCaseReportsDisconnected() {
        PodsRepository.updateBatteries(
            listOf(BatteryReading(BatteryComponent.CASE, 62, BatteryStatus.NOT_CHARGING)),
        )
        PodsRepository.updateBatteries(
            listOf(BatteryReading(BatteryComponent.CASE, 0, BatteryStatus.DISCONNECTED)),
        )
        assertTrue(PodsRepository.state.value.caseBattery.isAvailable)
        assertEquals(62, PodsRepository.state.value.caseBattery.level)
    }

    @Test
    fun bleCaseRefreshRespectsLiveAacpAndCacheFlags() {
        PodsRepository.onDisconnected()
        PodsRepository.onConnected("AirPods Pro 3", "AA:BB:CC:11:22:33", AirPodsModels.AirPodsPro3)
        // Initial cached BLE fill populates missing case as NOT_CHARGING.
        PodsRepository.onBleProximityUpdate(
            BleProximityStatus(
                address = "AA:BB:CC:11:22:33",
                modelName = "AirPods Pro 3",
                leftBattery = 90,
                rightBattery = 92,
                caseBattery = 78,
                leftCharging = false,
                rightCharging = false,
                caseCharging = false,
                leftInEar = true,
                rightInEar = true,
                lidOpen = false,
                exactPrecision = true,
                caseFromCache = true,
            ),
        )
        assertEquals(78, PodsRepository.state.value.caseBattery.level)
        assertFalse(PodsRepository.state.value.caseBattery.isCharging)

        // While AACP case is disconnected, live BLE (!caseFromCache) refreshes case level & charging.
        PodsRepository.onBleProximityUpdate(
            BleProximityStatus(
                address = "AA:BB:CC:11:22:33",
                modelName = "AirPods Pro 3",
                leftBattery = 90,
                rightBattery = 92,
                caseBattery = 79,
                leftCharging = false,
                rightCharging = false,
                caseCharging = true,
                leftInEar = true,
                rightInEar = true,
                lidOpen = true,
                exactPrecision = true,
                caseFromCache = false,
            ),
        )
        assertEquals(79, PodsRepository.state.value.caseBattery.level)
        assertTrue(PodsRepository.state.value.caseBattery.isCharging)

        // Cached closed-case BLE must NOT clobber the already-populated case battery.
        PodsRepository.onBleProximityUpdate(
            BleProximityStatus(
                address = "AA:BB:CC:11:22:33",
                modelName = "AirPods Pro 3",
                leftBattery = 90,
                rightBattery = 92,
                caseBattery = 50,
                leftCharging = false,
                rightCharging = false,
                caseCharging = false,
                leftInEar = true,
                rightInEar = true,
                lidOpen = false,
                exactPrecision = true,
                caseFromCache = true,
            ),
        )
        assertEquals(79, PodsRepository.state.value.caseBattery.level)

        // Live AACP case reading always wins over BLE.
        PodsRepository.updateBatteries(
            listOf(BatteryReading(BatteryComponent.CASE, 81, BatteryStatus.NOT_CHARGING)),
        )
        PodsRepository.onBleProximityUpdate(
            BleProximityStatus(
                address = "AA:BB:CC:11:22:33",
                modelName = "AirPods Pro 3",
                leftBattery = 90,
                rightBattery = 92,
                caseBattery = 40,
                leftCharging = false,
                rightCharging = false,
                caseCharging = true,
                leftInEar = true,
                rightInEar = true,
                lidOpen = true,
                exactPrecision = true,
                caseFromCache = false,
            ),
        )
        assertEquals(81, PodsRepository.state.value.caseBattery.level)
        assertFalse(PodsRepository.state.value.caseBattery.isCharging)
    }

    @Test
    fun bleProximityUpdateDoesNotPopulateBatteryWhileDisconnected() {
        PodsRepository.onDisconnected()
        PodsRepository.onBleProximityUpdate(
            BleProximityStatus(
                address = "AA:BB:CC:11:22:33",
                modelName = "AirPods Pro 3",
                leftBattery = 100,
                rightBattery = 100,
                caseBattery = 65,
                leftCharging = false,
                rightCharging = false,
                caseCharging = false,
                leftInEar = true,
                rightInEar = true,
                lidOpen = true,
                exactPrecision = true,
            ),
        )
        val s = PodsRepository.state.value
        assertFalse(s.isConnected)
        assertFalse(s.leftBattery.isAvailable)
        assertFalse(s.rightBattery.isAvailable)
        assertFalse(s.caseBattery.isAvailable)
        assertTrue(s.bleLidOpen)
    }

    @Test
    fun losingOnlyTheDataChannelClearsTrackingAndIgnoresLateSamples() {
        PodsRepository.updateControls { it.copy(headTrackingEnabled = true) }
        val sample = com.podspaw.protocol.HeadOrientationSample(12f, -18f, 5f, calibrated = true)
        PodsRepository.onHeadOrientation(sample)
        PodsRepository.onHeadGesture(HeadGesture.NOD_YES)
        val address = requireNotNull(PodsRepository.state.value.deviceAddress)
        PodsRepository.finishReading(address, failed = true)
        PodsRepository.onHeadOrientation(sample)
        PodsRepository.onHeadGesture(HeadGesture.SHAKE_NO)
        val state = PodsRepository.state.value
        assertEquals(address, state.deviceAddress)
        assertFalse(state.controls.headTrackingEnabled)
        assertFalse(state.controls.headCalibrated)
        assertNull(state.controls.lastHeadGesture)
        assertEquals(0f, state.controls.headPitchDeg, 1e-4f)
    }

    @Test
    fun onDisconnectedResetsHeadTrackingStateAndOrientation() {
        PodsRepository.updateControls { it.copy(headTrackingEnabled = true) }
        PodsRepository.onHeadOrientation(
            com.podspaw.protocol.HeadOrientationSample(pitchDeg = 12f, yawDeg = -18f, rollDeg = 5f, calibrated = true),
        )
        assertTrue(PodsRepository.state.value.controls.headTrackingEnabled)
        assertTrue(PodsRepository.state.value.controls.headCalibrated)

        PodsRepository.onDisconnected()
        val c = PodsRepository.state.value.controls
        assertFalse(c.headTrackingEnabled)
        assertFalse(c.headCalibrated)
        assertEquals(0f, c.headPitchDeg, 1e-4f)
        assertEquals(0f, c.headYawDeg, 1e-4f)
        assertEquals(0f, c.headRollDeg, 1e-4f)
    }
}
