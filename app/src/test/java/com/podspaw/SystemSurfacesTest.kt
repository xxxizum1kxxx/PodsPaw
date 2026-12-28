package com.podspaw

import com.podspaw.data.BluetoothLinks
import com.podspaw.data.ConnectionState
import com.podspaw.data.ListeningSync
import com.podspaw.data.PodsUiState
import com.podspaw.feature.dashboard.supportedListeningModes
import com.podspaw.feature.widgets.WidgetSnapshot
import com.podspaw.notification.liveStatus
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.ListeningMode
import com.podspaw.protocol.ModelEvidence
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

    @Test fun aHeadsetUsesOneUnlabelledPercentageAndPreservesRawEvidence() {
        val sample = BatteryReading(BatteryComponent.LEFT, 80, BatteryStatus.NOT_CHARGING, approximate = true)
        val raw = active.copy(
            leftBattery = sample, rightBattery = sample.copy(component = BatteryComponent.RIGHT),
            caseBattery = sample.copy(component = BatteryComponent.CASE),
        )
        for (model in listOf(AirPodsModels.AirPodsMax, AirPodsModels.AirPodsMaxUSBC, AirPodsModels.AirPodsMax2)) {
            val named = raw.copy(model = model)
            assertEquals("L ≈80%  R ≈80%  C ≈80%", named.formatBatterySummary("L", "R", "C"))
            for (level in listOf(ModelEvidence.PAIRING, ModelEvidence.DIRECT)) {
                val state = named.copy(modelEvidence = level)
                val widget = WidgetSnapshot.of(state, false).battery
                val live = state.liveStatus(null, true, null)
                assertEquals(sample.copy(component = BatteryComponent.HEADSET), widget.left)
                assertEquals(widget.left, live.leftBattery)
                assertFalse(widget.right.isAvailable || widget.case.isAvailable)
                assertFalse(live.rightBattery.isAvailable || live.caseBattery.isAvailable)
                assertEquals("≈80%", state.formatBatterySummary("L", "R", "C"))
                assertEquals(sample, state.leftBattery)
                assertTrue(state.rightBattery.isAvailable && state.caseBattery.isAvailable)
                assertEquals(widget, WidgetSnapshot.of(state.copy(caseBattery = raw.caseBattery.copy(level = 2)), false).battery)
            }
        }
    }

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

    @Test fun phoneChargeAndControlChangesOnlyInvalidateTheWidgetThatShowsThem() {
        val initial = WidgetSnapshot.of(active, true)
        val phone = active.copy(phoneBatteryLevel = 91)
        assertEquals(initial, WidgetSnapshot.of(phone, false))
        assertNotEquals(initial.battery, WidgetSnapshot.of(phone, true).battery)
        assertEquals(initial.noise, WidgetSnapshot.of(phone, true).noise)
        val off = active.copy(controls = active.controls.copy(allowOffListeningMode = false))
        val on = active.copy(controls = active.controls.copy(allowOffListeningMode = true))
        assertEquals(WidgetSnapshot.of(off, true).battery, WidgetSnapshot.of(on, true).battery)
        assertFalse(ListeningMode.OFF in WidgetSnapshot.of(off, true).noise.visible)
        assertTrue(ListeningMode.OFF in WidgetSnapshot.of(on, true).noise.visible)
        val moved = active.copy(controls = active.controls.copy(headPitchDeg = 28f))
        assertEquals(initial, WidgetSnapshot.of(moved, true))
    }

    @Test fun widgetHidesUnsupportedModesAndOnlyDisablesThoseTemporarilyRestricted() {
        for (model in AirPodsModels.all) for (allowOff in listOf(false, true)) {
            val state = active.copy(
                model = model, modelEvidence = ModelEvidence.DIRECT,
                controls = active.controls.copy(allowOffListeningMode = allowOff, ancWithOneBud = false),
            )
            val stereo = WidgetSnapshot.of(state, false).noise
            val expected = supportedListeningModes(model.capabilities, allowOff, ListeningMode.ANC).toSet()
            assertEquals(model.name, expected, stereo.visible)
            assertEquals(expected, stereo.allowed)
            if (expected.isEmpty()) {
                assertNull(stereo.owner)
                assertEquals(R.string.status_connected, stereo.status)
                continue
            }
            val reportedOff = WidgetSnapshot.of(state.copy(listeningMode = ListeningMode.OFF), false).noise
            assertTrue(ListeningMode.OFF in reportedOff.visible)
            assertEquals(allowOff, ListeningMode.OFF in reportedOff.allowed)
            if (!state.isConfirmedMax) {
                val single = WidgetSnapshot.of(state.copy(earDetection = EarDetectionState(true, false)), false).noise
                assertEquals(stereo.visible, single.visible)
                assertEquals(setOf(ListeningMode.TRANSPARENCY), single.allowed)
            }
        }
    }

    @Test fun reconnectReplacesModeButtonsAndTeardownHasNoActionOrLiveLevels() {
        val box = BatteryReading(BatteryComponent.CASE, 79, BatteryStatus.CHARGING)
        val state = active.copy(caseBattery = box)
        val initial = WidgetSnapshot.of(state, false)
        val rotated = WidgetSnapshot.of(state.copy(links = state.links.copy(sessionId = 18)), false)
        assertNotEquals(initial.noise, rotated.noise)
        assertEquals(initial.battery, rotated.battery)
        val rest = WidgetSnapshot.of(state.copy(
            connectionState = ConnectionState.DISCONNECTED, caseStandbyUntil = 100L,
        ), false)
        assertTrue(rest.battery.case.historical)
        assertFalse(rest.battery.case.isCharging)
        assertNull(rest.noise.owner)
        assertTrue(rest.noise.allowed.isEmpty())
        val ended = WidgetSnapshot.of(PodsUiState(), false)
        assertNull(ended.noise.owner)
        assertFalse(ended.battery.case.isAvailable)
        assertTrue(ended.noise.allowed.isEmpty())
    }
}
