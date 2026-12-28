package com.podspaw

import com.podspaw.data.HardwareSettings
import com.podspaw.data.PodsUiState
import com.podspaw.data.validCycleEdit
import com.podspaw.protocol.AacpOpcodes
import com.podspaw.protocol.ControlCommandId
import com.podspaw.protocol.HardwareCustomEq
import com.podspaw.protocol.AacpPacketCodec
import com.podspaw.protocol.acceptsReport
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.AirPodsFormFactor
import com.podspaw.protocol.Capability
import com.podspaw.protocol.ModelEvidence
import org.junit.Assert.*
import org.junit.Test

class HardwareSettingsTest {
    @Test fun everyCycleEditContainsAtLeastTwoOptionsTheProductCanUse() {
        for (model in AirPodsModels.all) for (allowOff in listOf(false, true)) {
            val state = PodsUiState(model = model).let {
                it.copy(controls = it.controls.copy(allowOffListeningMode = allowOff))
            }
            for (proposal in 0..255) {
                var usable = proposal and 15
                if (!allowOff) usable = usable and 0b1110
                if (Capability.ADAPTIVE_AUDIO !in model.capabilities) usable = usable and 0b0111
                if (Capability.LISTENING_MODE !in model.capabilities) usable = 0
                assertEquals(usable.takeIf { Integer.bitCount(it) >= 2 }, state.validCycleEdit(proposal))
            }
        }
    }

    @Test fun modelExclusiveWritesRequireBothTheProductAndThisReadersReport() {
        for (model in AirPodsModels.all) for (source in ModelEvidence.entries) {
            val state = PodsUiState(
                deviceAddress = "A", model = model, modelEvidence = source, aacpConnected = true,
            )
            val direct = source == ModelEvidence.DIRECT
            assertEquals(direct && model == AirPodsModels.AirPodsPro3, HardwareSettings.ppe.supportedBy(state))
            assertEquals(direct && model.formFactor == AirPodsFormFactor.MAX, HardwareSettings.crown.supportedBy(state))
            assertEquals(Capability.SWIPE_FOR_VOLUME in model.capabilities, HardwareSettings.swipe.supportedBy(state))
            assertEquals(Capability.ADAPTIVE_VOLUME in model.capabilities, HardwareSettings.personalized.supportedBy(state))
            assertEquals(Capability.ADAPTIVE_AUDIO in model.capabilities, HardwareSettings.strength.supportedBy(state))
            assertEquals(Capability.SLEEP_DETECTION in model.capabilities, HardwareSettings.sleep.supportedBy(state))
            assertFalse(HardwareSettings.ppe.supportedBy(state.copy(aacpConnected = false)))
            assertFalse(HardwareSettings.crown.supportedBy(state.copy(deviceAddress = null)))
        }
    }

    @Test fun eachOrdinaryControlHasOneMatchingEncoderAndAnIsolatedRestore() {
        val original = PodsUiState()
        val edited = original.copy(
            deviceName = "B", adaptiveStrength = 11, conversationalAwareness = true, personalizedVolume = true,
            controls = original.controls.copy(
                listeningCycleMask = 3, pressSpeed = 2, holdDuration = 1, chimeVolume = 60,
                volumeSwipe = false, volumeSwipeSpeed = 1, crownRotationReversed = true,
                micMode = 1, muteCallAction = 1, endCallAction = 0, pauseOnSleep = true,
                allowOffListeningMode = false, optimizedBatteryCharging = false, ppeWorkspaceProtection = true,
                earDetectionHardwareEnabled = false, autoConnectHardwareEnabled = false,
            ),
        )
        assertEquals(18, HardwareSettings.commands.size)
        assertFalse(HardwareSettings.commands.containsKey(ControlCommandId.ONE_BUD_ANC_MODE))
        assertFalse(HardwareSettings.commands.containsKey(ControlCommandId.LISTENING_MODE))
        var restored = edited
        for ((id, setting) in HardwareSettings.commands) {
            val packet = setting.packet(edited)
            assertEquals(AacpOpcodes.CONTROL_COMMAND, packet[4])
            assertEquals(id.code, packet[6])
            assertTrue(id.name, id.acceptsReport(requireNotNull(AacpPacketCodec.decodeControlCommand(packet)).value))
            assertTrue(setting.changed(original, restored))
            restored = setting.restore(original, restored)
            assertFalse(setting.changed(original, restored))
        }
        assertEquals(original.copy(deviceName = "B"), restored)
    }

    @Test fun malformedValuesCannotTurnIntoFalseOrAClampedEndpoint() {
        for (id in ControlCommandId.entries) assertFalse(id.acceptsReport(byteArrayOf()))
        for (id in HardwareSettings.commands.keys - ControlCommandId.LISTENING_MODE_CONFIGS) {
            assertFalse(id.name, id.acceptsReport(byteArrayOf(-1)))
        }
        assertFalse(ControlCommandId.CALL_MANAGEMENT_CONFIG.acceptsReport(byteArrayOf(1, 2)))
        assertFalse(ControlCommandId.CALL_MANAGEMENT_CONFIG.acceptsReport(byteArrayOf(0)))
        assertFalse(ControlCommandId.ONE_BUD_ANC_MODE.acceptsReport(byteArrayOf(0)))
        assertFalse(ControlCommandId.CHIME_VOLUME.acceptsReport(byteArrayOf(101)))
        assertTrue(ControlCommandId.CHIME_VOLUME.acceptsReport(byteArrayOf(0, 0x50)))
        assertFalse(ControlCommandId.MIC_MODE.acceptsReport(byteArrayOf(3)))
        assertFalse(ControlCommandId.LISTENING_MODE_CONFIGS.acceptsReport(byteArrayOf(4)))
        assertFalse(ControlCommandId.VOLUME_SWIPE_INTERVAL.acceptsReport(byteArrayOf(0)))
        assertFalse(ControlCommandId.PPE_TOGGLE_CONFIG.acceptsReport(byteArrayOf(3)))
        assertNull(AacpPacketCodec.decodeListeningMode(byteArrayOf(0)))
        val control = AacpPacketCodec.encodeChimeVolume(60).also { it[5] = 1 }
        assertNull(AacpPacketCodec.decodeControlCommand(control))
        for (offset in 5..12) {
            val eq = HardwareCustomEq(true).toPacket().also { it[offset] = -1 }
            assertNull(HardwareCustomEq.fromPacket(eq))
        }
    }
}
