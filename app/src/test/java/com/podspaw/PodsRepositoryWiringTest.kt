package com.podspaw

import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.FilterType
import com.podspaw.audio.eq.PeqBand
import com.podspaw.audio.eq.PersonalTiltConfig
import com.podspaw.audio.eq.TargetCurve
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.ControlsConfig
import com.podspaw.data.PodsRepository
import com.podspaw.data.StemPressAction
import com.podspaw.protocol.AacpOpcodes
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.AttHandle
import com.podspaw.protocol.AttStructs
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.BleProximityStatus
import com.podspaw.protocol.ControlCommandId
import com.podspaw.protocol.HeadGesture
import com.podspaw.protocol.HearingAidConfig
import com.podspaw.protocol.ListeningMode
import com.podspaw.protocol.StemPressBudType
import com.podspaw.protocol.StemPressType
import com.podspaw.protocol.TransparencyConfig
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
 * its real AACP or ATT wire packet, and verifies remote-sync + persistence wiring.
 */
class PodsRepositoryWiringTest {
    private val sentAacp = mutableListOf<ByteArray>()
    private val sentAtt = mutableListOf<Pair<AttHandle, ByteArray>>()
    private var persistCalls = 0
    private var notifCalls = 0

    @Before
    fun setUp() {
        sentAacp.clear()
        sentAtt.clear()
        persistCalls = 0
        notifCalls = 0
        PodsRepository.onSendAacpPacket = { sentAacp += it }
        PodsRepository.onSendAttWrite = { h, d -> sentAtt += h to d }
        PodsRepository.onPersistEqState = { persistCalls++ }
        PodsRepository.onStateUpdatedForNotification = { notifCalls++ }
        // Reset controls and hearing aid baseline deterministically without emitting wire packets.
        PodsRepository.onConnected("AirPods Pro 2", "AA:BB:CC:11:22:33", AirPodsModels.AirPodsPro2USBC)
        PodsRepository.hydrateLocalControls(headGestures = true, cameraControl = false)
        PodsRepository.updateHearingAid(HearingAidConfig(enabled = false), fromRemote = true)
        sentAacp.clear()
        sentAtt.clear()
        persistCalls = 0
        notifCalls = 0
    }

    @After
    fun tearDown() {
        PodsRepository.headphoneAccommodationDebounceMs = PodsRepository.HEADPHONE_ACCOMMODATION_DEBOUNCE_MS
        PodsRepository.headphoneAccommodationClockMs = { System.currentTimeMillis() }
        PodsRepository.onSendAacpPacket = null
        PodsRepository.onSendAttWrite = null
        PodsRepository.onCameraShutterTrigger = null
        PodsRepository.onPersistEqState = null
        PodsRepository.onStateUpdatedForNotification = null
        PodsRepository.hydrateLocalControls(headGestures = true, cameraControl = false)
        PodsRepository.updateHearingAid(HearingAidConfig(enabled = false), fromRemote = true)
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
    fun everySmartAudioAndControlToggleEmitsWirePackets() {
        PodsRepository.setListeningMode(ListeningMode.TRANSPARENCY)
        PodsRepository.setPersonalizedVolume(true)
        PodsRepository.setConversationalAwareness(true)
        PodsRepository.setLoudSoundReduction(true)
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
                leftPressAndHold = StemPressAction.DIGITAL_ASSISTANT,
                rightPressAndHold = StemPressAction.NOISE_CONTROL,
                listeningCycleMask = nextCycleMask,
                ancWithOneBud = !prevOneBud,
                pauseOnSleep = !prevSleep,
                headTrackingEnabled = !prevHeadTrack,
                volumeSwipeSpeed = nextSwipeSpeed,
                crownRotationReversed = !prevCrown,
                muteCallAction = nextMuteAction,
                cameraControlEnabled = true,
            )
        }

        val cmds = controlPackets()
        val controlIds = cmds.map { it.first }.toSet()

        assertTrue(ControlCommandId.LISTENING_MODE in controlIds)
        assertTrue(ControlCommandId.ADAPTIVE_VOLUME_CONFIG in controlIds)
        assertTrue(ControlCommandId.CONVERSATION_DETECT_CONFIG in controlIds)
        assertTrue(ControlCommandId.PPE_TOGGLE_CONFIG in controlIds)
        assertTrue(ControlCommandId.CLICK_HOLD_MODE in controlIds)
        assertTrue(ControlCommandId.LISTENING_MODE_CONFIGS in controlIds)
        assertTrue(ControlCommandId.ONE_BUD_ANC_MODE in controlIds)
        assertTrue(ControlCommandId.SLEEP_DETECTION_CONFIG in controlIds)
        assertTrue(ControlCommandId.VOLUME_SWIPE_INTERVAL in controlIds)
        assertTrue(ControlCommandId.CROWN_ROTATION_DIRECTION in controlIds)
        assertTrue(ControlCommandId.CALL_MANAGEMENT_CONFIG in controlIds)
        assertTrue(ControlCommandId.CHIME_VOLUME in controlIds)
        assertTrue(ControlCommandId.STEM_CONFIG in controlIds)
        assertTrue(sentAacp.any { it[4] == AacpOpcodes.HEAD_TRACKING })
        assertTrue(sentAtt.any { it.first == AttHandle.LOUD_SOUND_REDUCTION })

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

        // Verify STEM_CONFIG includes singleCustomized (0x01) for cameraControlEnabled
        val stemPayloads = cmds.filter { it.first == ControlCommandId.STEM_CONFIG }.map { it.second[0].toInt() }
        assertTrue("Expected singleCustomized bit (0x01) in STEM_CONFIG", stemPayloads.any { (it and 0x01) != 0 })

        // Verify 2-byte CLICK_HOLD_MODE (byte 0 = right, byte 1 = left)
        val clickHoldPayload = cmds.last { it.first == ControlCommandId.CLICK_HOLD_MODE }.second
        assertEquals(1.toByte(), clickHoldPayload[0]) // right = NOISE_CONTROL
        assertEquals(5.toByte(), clickHoldPayload[1]) // left = DIGITAL_ASSISTANT
    }

    @Test
    fun transparencyAndHearingAidEmitExact104ByteAttStructsAndToggleCommands() {
        PodsRepository.updateTransparency(TransparencyConfig(enabled = true, amplification = 0.8f))
        PodsRepository.updateHearingAid(HearingAidConfig(enabled = true, ownVoiceAmplification = 0.6f))

        val transp = sentAtt.firstOrNull { it.first == AttHandle.TRANSPARENCY }
        val ha = sentAtt.firstOrNull { it.first == AttHandle.HEARING_AID }
        assertEquals(104, transp?.second?.size)
        assertEquals(104, ha?.second?.size)
        // Must NOT overwrite Headphone Accommodation (0x53) with all-zero floats on bare toggle.
        assertFalse(sentAacp.any { it[4] == AacpOpcodes.HEADPHONE_ACCOMMODATION })

        val cmds = controlPackets()
        val haToggle = cmds.firstOrNull { it.first == ControlCommandId.HEARING_AID }?.second
        val haAssist = cmds.firstOrNull { it.first == ControlCommandId.HEARING_ASSIST_CONFIG }?.second
        assertEquals(0x01.toByte(), haToggle?.get(0))
        assertEquals(0x01.toByte(), haToggle?.get(1))
        assertEquals(0x01.toByte(), haAssist?.get(0))
    }

    @Test
    fun autoEqPersistCallbackFiresOnTiltAndProfileChanges() {
        persistCalls = 0
        PodsRepository.autoEq.updateTilt { PersonalTiltConfig(bassShelfDb = 2.0f) }
        assertTrue("Expected onPersistEqState to fire on tilt update", persistCalls > 0)
    }

    @Test
    fun selectedProfileIdPersistsAcrossSelectBandEditImportAndDelete() {
        val pro3 = BuiltInEqCatalog.defaultForModel("airpods_pro_3")
        PodsRepository.selectProfile(pro3)
        assertEquals(pro3.id, AppSettings.autoEqSelectedProfileId.value)

        // Band edit forks built-in into custom preset and persists its new ID
        val forked = PodsRepository.autoEq.createEditableCopy(
            pro3,
            pro3.bands + PeqBand(FilterType.PEAKING, 1000.0, 1.0, 1.4),
        )
        PodsRepository.autoEq.updateActiveProfileBands(forked)
        assertEquals(forked.id, AppSettings.autoEqSelectedProfileId.value)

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

        // Clean up forked preset so repo singleton stays clean
        PodsRepository.autoEq.deleteCustomProfile(forked.id)
        PodsRepository.selectProfile(BuiltInEqCatalog.defaultForModel("airpods_pro_2"))
    }

    @Test
    fun applyRemoteControlCommandSyncsStateWithoutEchoingPackets() {
        sentAacp.clear()
        sentAtt.clear()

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
        PodsRepository.applyRemoteControlCommand(ControlCommandId.CLICK_HOLD_MODE, byteArrayOf(0x03, 0x02))
        PodsRepository.applyRemoteControlCommand(ControlCommandId.CALL_MANAGEMENT_CONFIG, byteArrayOf(0x00, 0x02))
        PodsRepository.applyRemoteControlCommand(ControlCommandId.STEM_CONFIG, byteArrayOf(0x01))
        PodsRepository.applyRemoteControlCommand(ControlCommandId.HEARING_AID, byteArrayOf(0x01, 0x01))

        assertTrue("Remote sync must never echo AACP packets", sentAacp.isEmpty())
        assertTrue("Remote sync must never echo ATT writes", sentAtt.isEmpty())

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
        assertEquals(StemPressAction.OFF, s.controls.rightPressAndHold)
        assertEquals(StemPressAction.DIGITAL_ASSISTANT, s.controls.leftPressAndHold)
        assertEquals(1, s.controls.muteCallAction)
        assertEquals(0, s.controls.endCallAction)
        assertTrue(s.controls.cameraControlEnabled)
        assertTrue(s.hearingAidConfig.enabled)

        PodsRepository.applyRemoteControlCommand(ControlCommandId.HEARING_ASSIST_CONFIG, byteArrayOf(0x02))
        assertFalse(PodsRepository.state.value.hearingAidConfig.enabled)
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
    fun rightPressAndHoldEditEncodesRightWithoutOverwritingLeft() {
        PodsRepository.applyRemoteControlCommand(ControlCommandId.CLICK_HOLD_MODE, byteArrayOf(0x01, 0x05))
        sentAacp.clear()

        PodsRepository.updateControls { it.copy(rightPressAndHold = StemPressAction.DIGITAL_ASSISTANT) }

        val clickHoldPayload = controlPackets().last { it.first == ControlCommandId.CLICK_HOLD_MODE }.second
        assertEquals(5.toByte(), clickHoldPayload[0]) // right = DIGITAL_ASSISTANT
        assertEquals(5.toByte(), clickHoldPayload[1]) // left = DIGITAL_ASSISTANT preserved

        sentAacp.clear()
        PodsRepository.updateControls { it.copy(rightPressAndHold = StemPressAction.OFF) }
        // Software-only OFF must NOT send invalid code 3 via CLICK_HOLD_MODE, only STEM_CONFIG(longCustomized=true).
        assertTrue(controlPackets().none { it.first == ControlCommandId.CLICK_HOLD_MODE })
        val stem = controlPackets().last { it.first == ControlCommandId.STEM_CONFIG }.second
        assertTrue((stem[0].toInt() and 0x08) != 0)
    }

    @Test
    fun cameraControlEnabledGatesStemPressShutterHandling() {
        val triggered = mutableListOf<Pair<StemPressType, StemPressBudType>>()
        PodsRepository.onCameraShutterTrigger = { type, bud -> triggered += type to bud }

        PodsRepository.updateControls { it.copy(cameraControlEnabled = false) }
        assertFalse(PodsRepository.onStemPress(StemPressType.SINGLE_PRESS, StemPressBudType.RIGHT))
        assertTrue(triggered.isEmpty())

        PodsRepository.updateControls { it.copy(cameraControlEnabled = true) }
        assertTrue(PodsRepository.onStemPress(StemPressType.SINGLE_PRESS, StemPressBudType.RIGHT))
        assertEquals(listOf(StemPressType.SINGLE_PRESS to StemPressBudType.RIGHT), triggered)

        // LONG_PRESS now executes configured per-bud action (NOISE_CONTROL cycles mode, DIGITAL_ASSISTANT launches assistant)
        var assistantLaunched = 0
        PodsRepository.onLaunchAssistant = { assistantLaunched++ }
        PodsRepository.updateControls {
            it.copy(
                leftPressAndHold = StemPressAction.DIGITAL_ASSISTANT,
                rightPressAndHold = StemPressAction.NOISE_CONTROL,
                listeningCycleMask = 0b1110,
            )
        }
        assertTrue(PodsRepository.onStemPress(StemPressType.LONG_PRESS, StemPressBudType.LEFT))
        assertEquals(1, assistantLaunched)

        PodsRepository.setListeningMode(ListeningMode.ANC, fromRemote = true)
        assertTrue(PodsRepository.onStemPress(StemPressType.LONG_PRESS, StemPressBudType.RIGHT))
        assertEquals(ListeningMode.TRANSPARENCY, PodsRepository.state.value.listeningMode)

        // When Transparency is excluded from listeningCycleMask (0b1010 = ANC + ADAPTIVE), skip it.
        PodsRepository.updateControls { it.copy(listeningCycleMask = 0b1010) }
        PodsRepository.setListeningMode(ListeningMode.ANC, fromRemote = true)
        assertTrue(PodsRepository.onStemPress(StemPressType.LONG_PRESS, StemPressBudType.RIGHT))
        assertEquals(ListeningMode.ADAPTIVE, PodsRepository.state.value.listeningMode)
        PodsRepository.onLaunchAssistant = null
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
    fun hearingAidDisableEmitsToggleOffAndAttDecodePreservesDisabledState() {
        PodsRepository.updateHearingAid(HearingAidConfig(enabled = true), fromRemote = true)
        sentAacp.clear()
        sentAtt.clear()

        PodsRepository.updateHearingAid(HearingAidConfig(enabled = false))
        val haToggle = controlPackets().last { it.first == ControlCommandId.HEARING_AID }.second
        assertEquals(0x01.toByte(), haToggle[0])
        assertEquals(0x02.toByte(), haToggle[1])

        // Simulate inbound ATT Hearing Aid update while Hearing Aid power is OFF
        sentAacp.clear()
        sentAtt.clear()
        val rawAtt = AttStructs.encodeHearingAid(HearingAidConfig(enabled = false, amplification = 0.4f))
        val decoded = AttStructs.decodeHearingAid(rawAtt, currentEnabled = PodsRepository.state.value.hearingAidConfig.enabled)!!
        PodsRepository.updateHearingAid(decoded, rawTemplate = rawAtt, fromRemote = true)

        assertFalse("Inbound ATT update must not reset Hearing Aid enabled to true", PodsRepository.state.value.hearingAidConfig.enabled)
        assertEquals(0.4f, PodsRepository.state.value.hearingAidConfig.amplification, 0.01f)
        assertTrue(sentAacp.isEmpty())
        assertTrue(sentAtt.isEmpty())
    }

    @Test
    fun rapidHearingAidEditsDebounceHeadphoneAccommodationAacpPackets() {
        var nowMs = 1_000L
        PodsRepository.headphoneAccommodationClockMs = { nowMs }
        PodsRepository.headphoneAccommodationDebounceMs = 100L
        PodsRepository.updateHearingAid(HearingAidConfig(enabled = true), fromRemote = true)
        sentAacp.clear()
        sentAtt.clear()

        // Simulate 6 rapid drag steps separated by 15ms each (< 100ms debounce window)
        for (step in 1..6) {
            val db = step * 5f
            PodsRepository.updateHearingAid(
                HearingAidConfig(
                    enabled = true,
                    leftAudiogram = listOf(db, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
                    rightAudiogram = listOf(db, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
                ),
            )
            nowMs += 15L
        }

        val immediateAccom = sentAacp.filter { it.size >= 5 && it[4] == AacpOpcodes.HEADPHONE_ACCOMMODATION }
        assertEquals("Rapid drags must not flood HEADPHONE_ACCOMMODATION packets", 1, immediateAccom.size)
        assertEquals(6, sentAtt.count { it.first == AttHandle.HEARING_AID })

        // Deterministically flush the pending coalesced trailing packet
        nowMs += 100L
        PodsRepository.flushPendingHeadphoneAccommodation()
        val afterFlushAccom = sentAacp.filter { it.size >= 5 && it[4] == AacpOpcodes.HEADPHONE_ACCOMMODATION }
        assertEquals("Coalesced trailing HEADPHONE_ACCOMMODATION packet should flush once", 2, afterFlushAccom.size)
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
