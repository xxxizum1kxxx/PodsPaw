package com.podspaw

import com.podspaw.data.HardwareSettings
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.AacpOpcodes
import com.podspaw.protocol.ControlCommandId
import org.junit.Assert.*
import org.junit.Test

class HardwareSettingsTest {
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
            assertTrue(setting.changed(original, restored))
            restored = setting.restore(original, restored)
            assertFalse(setting.changed(original, restored))
        }
        assertEquals(original.copy(deviceName = "B"), restored)
    }
}
