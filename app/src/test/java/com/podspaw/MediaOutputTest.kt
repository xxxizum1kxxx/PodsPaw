package com.podspaw

import android.media.AudioDeviceInfo
import com.podspaw.service.MediaOutput
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaOutputTest {
    private val target = "AA:BB:CC:DD:EE:FF"
    private val pods = MediaOutput(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, target.lowercase())
    private val speaker = MediaOutput(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "")
    private val other = MediaOutput(AudioDeviceInfo.TYPE_BLE_HEADSET, "11:22:33:44:55:66")

    @Test fun oneSelectedMediaOutputMustIdentifyTheIntendedDevice() {
        assertTrue(MediaOutput.matches(target, listOf(pods)))
        assertTrue(MediaOutput.matches(target, listOf(pods.copy(type = AudioDeviceInfo.TYPE_BLE_HEADSET))))
        assertFalse(MediaOutput.matches(target, listOf(other)))
        assertFalse(MediaOutput.matches(target, listOf(speaker.copy(address = target))))
        assertFalse(MediaOutput.matches(target, listOf(pods.copy(type = AudioDeviceInfo.TYPE_BLUETOOTH_SCO))))
        assertFalse(MediaOutput.matches(target, listOf(pods.copy(address = null))))
        assertFalse(MediaOutput.matches("", listOf(pods.copy(address = ""))))
        val hidden = "02:00:00:00:00:00"
        assertFalse(MediaOutput.matches(hidden, listOf(pods.copy(address = hidden))))
    }

    @Test fun emptyOrMirroredRoutesNeverOwnGlobalMediaControls() {
        assertFalse(MediaOutput.matches(target, emptyList()))
        assertFalse(MediaOutput.matches(target, listOf(pods, speaker)))
        assertFalse(MediaOutput.matches(target, listOf(other, pods)))
        assertFalse(MediaOutput.matches(target, listOf(pods, pods)))
    }

    @Test fun android12RequiresBluetoothSelectionAndASingleCandidate() {
        assertFalse(MediaOutput.matches(target, listOf(pods, speaker), legacyBluetoothSelected = false))
        assertTrue(MediaOutput.matches(target, listOf(pods, speaker), legacyBluetoothSelected = true))
        assertFalse(MediaOutput.matches(target, listOf(pods, other), legacyBluetoothSelected = true))
        assertFalse(MediaOutput.matches(target, listOf(other.copy(address = target)), legacyBluetoothSelected = true))
    }
}
