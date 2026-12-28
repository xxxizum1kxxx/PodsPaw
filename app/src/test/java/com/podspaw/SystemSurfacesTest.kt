package com.podspaw

import com.podspaw.data.BluetoothLinks
import com.podspaw.data.BudPosition
import com.podspaw.data.ConnectionState
import com.podspaw.data.ListeningSync
import com.podspaw.data.PodsUiState
import com.podspaw.data.reportsOutside
import com.podspaw.feature.dashboard.supportedListeningModes
import com.podspaw.feature.dashboard.toBatteryBentoSlice
import com.podspaw.feature.widgets.WidgetSnapshot
import com.podspaw.notification.liveStatus
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.EarSideResolver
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

    @Test fun olderChargingFlagsDoNotFollowRemovedBudsOntoTheDashboardWidgetOrLiveStatus() {
        val pair = active.copy(
            links = active.links.copy(position = BudPosition.OUTSIDE),
            leftBattery = BatteryReading(BatteryComponent.LEFT, 61, BatteryStatus.CHARGING),
            rightBattery = BatteryReading(BatteryComponent.RIGHT, 99, BatteryStatus.OPTIMIZED_CHARGING, approximate = true),
            caseBattery = BatteryReading(BatteryComponent.CASE, 87, BatteryStatus.CHARGING),
        )
        for (leftInCase in listOf(false, true)) for (rightInCase in listOf(false, true)) {
            for (music in listOf(true, false)) {
                val state = pair.copy(
                    links = pair.links.copy(music = music),
                    connectionState = if (music) ConnectionState.CONNECTED else ConnectionState.DISCONNECTED,
                    earDetection = EarDetectionState(leftInCase = leftInCase, rightInCase = rightInCase),
                )
                val widget = WidgetSnapshot.of(state, false).battery
                val live = state.liveStatus(null, true, null)
                assertEquals(leftInCase, state.displayLeftBattery.isCharging)
                assertEquals(rightInCase, state.displayRightBattery.isCharging)
                assertEquals(rightInCase, state.displayRightBattery.isOptimizedCharging)
                assertEquals("61%", state.displayLeftBattery.percentage)
                assertEquals("≈99%", state.displayRightBattery.percentage)
                assertEquals(state.displayLeftBattery, live.leftBattery)
                assertEquals(state.displayRightBattery, live.rightBattery)
                assertEquals(state.displayLeftBattery, widget.left)
                assertEquals(state.displayRightBattery, widget.right)
                assertEquals(pair.caseBattery, widget.case)
                assertTrue(state.leftBattery.isCharging && state.rightBattery.isCharging)
            }
        }
    }

    @Test fun anUnresolvedSwapCannotBringBackMoreChargingBadgesThanBudsLeftInTheCase() {
        val inside = EarDetectionState(leftInCase = true, rightInCase = true)
        for (inCase in listOf(true, false)) for (leftCharging in listOf(true, false)) {
            val order = EarSideResolver()
            order.observe(EarDetectionState(leftInEar = true, rightInCase = inCase), 0)
            order.observe(EarDetectionState(rightInEar = true, leftInCase = inCase), 10)
            val leftStatus = if (leftCharging) BatteryStatus.CHARGING else BatteryStatus.NOT_CHARGING
            val pair = active.copy(
                links = active.links.copy(position = BudPosition.OUTSIDE),
                leftBattery = BatteryReading(BatteryComponent.LEFT, 63, leftStatus),
                rightBattery = BatteryReading(BatteryComponent.RIGHT, 98, BatteryStatus.OPTIMIZED_CHARGING),
                caseBattery = BatteryReading(BatteryComponent.CASE, 84, BatteryStatus.CHARGING),
                earDetection = requireNotNull(order.expire(190)),
            )
            assertFalse(pair.earDetection.reportsOutside)
            assertFalse(pair.earDetection.leftKnown || pair.earDetection.rightKnown)
            val dashboard = pair.toBatteryBentoSlice()
            val widget = WidgetSnapshot.of(pair, false).battery
            val live = pair.liveStatus(null, true, null)
            assertFalse(dashboard.leftBattery.isCharging)
            assertEquals(inCase && !leftCharging, dashboard.rightBattery.isOptimizedCharging)
            assertEquals("63%", dashboard.leftBattery.percentage)
            assertEquals("98%", dashboard.rightBattery.percentage)
            assertEquals(pair.caseBattery, dashboard.caseBattery)
            assertEquals(dashboard.leftBattery, widget.left)
            assertEquals(dashboard.rightBattery, widget.right)
            assertEquals(dashboard.leftBattery, live.leftBattery)
            assertEquals(dashboard.rightBattery, live.rightBattery)
            assertTrue(pair.rightBattery.isOptimizedCharging)
            val returned = pair.copy(earDetection = order.observe(inside, 250))
            assertEquals(leftCharging, returned.displayLeftBattery.isCharging)
            assertTrue(returned.displayRightBattery.isOptimizedCharging)
            assertTrue(pair.copy(earDetection = EarDetectionState(leftKnown = false, rightKnown = false))
                .displayRightBattery.isCharging)
        }
    }

    @Test fun missingSidesAnUnconfirmedConnectionAndHeadsetsCannotInferAStoppedCharge() {
        val pair = active.copy(
            links = active.links.copy(position = BudPosition.OUTSIDE),
            leftBattery = BatteryReading(BatteryComponent.LEFT, 80, BatteryStatus.CHARGING),
            rightBattery = BatteryReading(BatteryComponent.RIGHT, 70, BatteryStatus.CHARGING),
        )
        val one = pair.copy(earDetection = EarDetectionState(leftKnown = false, rightInEar = true))
        assertTrue(one.displayLeftBattery.isCharging)
        assertFalse(one.displayRightBattery.isCharging)
        val beforeOrder = one.copy(earDetection = one.earDetection.copy(sidesAssigned = false))
        assertTrue(beforeOrder.displayLeftBattery.isCharging && beforeOrder.displayRightBattery.isCharging)
        val both = pair.copy(earDetection = pair.earDetection.copy(sidesAssigned = false))
        assertFalse(both.displayLeftBattery.isCharging || both.displayRightBattery.isCharging)
        assertTrue(pair.copy(aacpConnected = false).displayLeftBattery.isCharging)
        assertTrue(pair.copy(links = active.links).displayLeftBattery.isCharging)
        assertTrue(pair.copy(previewDemoMode = true).displayLeftBattery.isCharging)
        assertTrue(pair.copy(model = AirPodsModels.AirPodsMax, modelEvidence = ModelEvidence.DIRECT)
            .displayLeftBattery.isCharging)
        assertTrue(pair.copy(leftBattery = pair.leftBattery.copy(component = BatteryComponent.HEADSET))
            .displayLeftBattery.isCharging)
    }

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
