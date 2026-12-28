package com.podspaw

import com.podspaw.data.BluetoothLinks
import com.podspaw.data.ConnectionState
import com.podspaw.data.ListeningSync
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.ListeningMode
import com.podspaw.service.modeTile
import org.junit.Assert.*
import org.junit.Test

class SystemSurfacesTest {
    private val active = PodsUiState(
        connectionState = ConnectionState.CONNECTED, deviceName = "AirPods", deviceAddress = "A",
        aacpConnected = true, links = BluetoothLinks(sessionId = 17, music = true),
        earDetection = EarDetectionState(true, true),
        listeningSync = ListeningSync(modeKnown = true, oneBudKnown = true),
    )

    @Test fun motionAndPhoneBatteryUpdatesNeverRequireRepeatedTileRenders() {
        val samples = (1..300).map {
            active.copy(phoneBatteryLevel = it % 100, controls = active.controls.copy(headPitchDeg = it.toFloat()))
        }
        val displays = samples.map { it.modeTile() }.distinct()
        assertEquals(listOf(active.modeTile()), displays)
        assertTrue(displays.single().active)
        assertNotEquals(active.modeTile(), active.copy(listeningMode = ListeningMode.TRANSPARENCY).modeTile())
        assertFalse(active.copy(listeningMode = ListeningMode.OFF).modeTile().active)
    }

    @Test fun tileOwnershipChangesOnReplacementAndIsAbsentForCaseAndDemo() {
        val key = active.modeTile()
        assertEquals(17L, key.owner?.session)
        assertNotEquals(key, active.copy(links = active.links.copy(sessionId = 18)).modeTile())
        assertNotEquals(key, active.copy(deviceAddress = "B").modeTile())
        assertNull(active.copy(connectionState = ConnectionState.DISCONNECTED).modeTile().owner)
        assertNull(active.copy(previewDemoMode = true).modeTile().owner)
    }
}
