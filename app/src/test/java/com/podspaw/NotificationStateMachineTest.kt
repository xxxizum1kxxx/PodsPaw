package com.podspaw

import com.podspaw.data.ConnectionState
import com.podspaw.data.PodsUiState
import com.podspaw.notification.NotificationActionEffect
import com.podspaw.notification.NotificationStateMachine
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.ListeningMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationStateMachineTest {

    private fun bud(component: BatteryComponent, level: Int, status: BatteryStatus = BatteryStatus.NOT_CHARGING) =
        BatteryReading(component, level, status)

    @Test
    fun disconnectedDismissesNotificationByDefault() {
        val sm = NotificationStateMachine()
        val effects = sm.evaluate(
            state = PodsUiState(connectionState = ConnectionState.DISCONNECTED),
            liveStatusEnabled = true,
            liveActionsEnabled = true,
            silentStandbyEnabled = false,
            lowBatteryAlertEnabled = true,
            lowBatteryThreshold = 15,
            activeEqTag = "JM-1",
        )
        assertEquals(listOf(NotificationActionEffect.DismissLiveStatus), effects)
    }

    @Test
    fun connectingNeverEmitsErrorOrLiveStatusUnlessStandbyOptIn() {
        val sm = NotificationStateMachine()
        val connecting = PodsUiState(
            connectionState = ConnectionState.CONNECTING,
            leftBattery = bud(BatteryComponent.LEFT, 10),
        )
        val defaultEffects = sm.evaluate(connecting, true, true, false, true, 15, "JM-1")
        assertEquals(listOf(NotificationActionEffect.DismissLiveStatus), defaultEffects)

        val standbyEffects = sm.evaluate(connecting, true, true, true, true, 15, "JM-1")
        val live = standbyEffects.filterIsInstance<NotificationActionEffect.ShowLiveStatus>().single()
        assertTrue(live.isStandby)
        assertFalse(live.showActions)
        assertTrue(standbyEffects.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().isEmpty())
    }

    @Test
    fun disconnectedLowBatteryDoesNotTriggerSpuriousAlert() {
        val sm = NotificationStateMachine()
        val disconnectedLow = PodsUiState(
            connectionState = ConnectionState.DISCONNECTED,
            leftBattery = bud(BatteryComponent.LEFT, 8),
            rightBattery = bud(BatteryComponent.RIGHT, 5),
        )
        val effects = sm.evaluate(disconnectedLow, true, true, false, true, 15, null)
        assertEquals(listOf(NotificationActionEffect.DismissLiveStatus), effects)
    }

    @Test
    fun connectedShowsSingleLiveStatusWithBatteryAndEqTag() {
        val sm = NotificationStateMachine()
        val state = PodsUiState(
            connectionState = ConnectionState.CONNECTED,
            deviceName = "AirPods Pro 2",
            listeningMode = ListeningMode.ANC,
            leftBattery = bud(BatteryComponent.LEFT, 90),
            rightBattery = bud(BatteryComponent.RIGHT, 88),
            caseBattery = bud(BatteryComponent.CASE, 70),
        )
        val effects = sm.evaluate(
            state = state,
            liveStatusEnabled = true,
            liveActionsEnabled = true,
            silentStandbyEnabled = false,
            lowBatteryAlertEnabled = true,
            lowBatteryThreshold = 15,
            activeEqTag = "JM-1",
        )
        val live = effects.filterIsInstance<NotificationActionEffect.ShowLiveStatus>().single()
        assertEquals("AirPods Pro 2", live.deviceName)
        assertEquals(ListeningMode.ANC, live.listeningMode)
        assertFalse(live.isStandby)
        assertTrue(live.title.contains("AirPods Pro 2"))
        assertTrue(live.body.contains("L 90%"))
        assertTrue(live.body.contains("JM-1"))
        assertTrue(live.showActions)
    }

    @Test
    fun liveStatusDisabledStillAllowsSingleLowBatteryAlertWithoutLiveCard() {
        val sm = NotificationStateMachine()
        val low = PodsUiState(
            connectionState = ConnectionState.CONNECTED,
            leftBattery = bud(BatteryComponent.LEFT, 12),
        )
        val effects = sm.evaluate(
            state = low,
            liveStatusEnabled = false,
            liveActionsEnabled = true,
            silentStandbyEnabled = true,
            lowBatteryAlertEnabled = true,
            lowBatteryThreshold = 15,
            activeEqTag = "JM-1",
        )
        assertEquals(1, effects.filterIsInstance<NotificationActionEffect.DismissLiveStatus>().size)
        assertEquals(0, effects.filterIsInstance<NotificationActionEffect.ShowLiveStatus>().size)
        assertEquals(1, effects.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)
    }

    @Test
    fun lowBatteryExhaustiveLifecycleCoversHysteresisRechargeDisconnectAndReconnect() {
        val sm = NotificationStateMachine()
        val base = PodsUiState(
            connectionState = ConnectionState.CONNECTED,
            deviceName = "AirPods Pro 3",
            leftBattery = bud(BatteryComponent.LEFT, 85),
            rightBattery = bud(BatteryComponent.RIGHT, 84),
        )

        // 1. Connect healthy -> live card only
        val step1 = sm.evaluate(base, true, true, false, true, 15, "JM-1")
        assertEquals(1, step1.filterIsInstance<NotificationActionEffect.ShowLiveStatus>().size)
        assertEquals(0, step1.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)

        // 2. Drops to 16% (above threshold) -> still no alert
        val step2 = sm.evaluate(base.copy(leftBattery = bud(BatteryComponent.LEFT, 16)), true, true, false, true, 15, "JM-1")
        assertEquals(0, step2.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)

        // 3. Crosses threshold (15%) -> fires ONCE for Left
        val step3 = sm.evaluate(base.copy(leftBattery = bud(BatteryComponent.LEFT, 15)), true, true, false, true, 15, "JM-1")
        val firstAlert = step3.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().single()
        assertEquals(BatteryComponent.LEFT, firstAlert.component)
        assertEquals(15, firstAlert.level)

        // 4. Stays low (14%, 10%) -> ZERO duplicate alerts
        val step4a = sm.evaluate(base.copy(leftBattery = bud(BatteryComponent.LEFT, 14)), true, true, false, true, 15, null)
        val step4b = sm.evaluate(base.copy(leftBattery = bud(BatteryComponent.LEFT, 10)), true, true, false, true, 15, null)
        assertEquals(0, step4a.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)
        assertEquals(0, step4b.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)

        // 5. Partial non-charging rebound to 19% (below threshold+5% = 20%) -> latch stays armed, no new alert on drop
        sm.evaluate(base.copy(leftBattery = bud(BatteryComponent.LEFT, 19)), true, true, false, true, 15, null)
        val step5 = sm.evaluate(base.copy(leftBattery = bud(BatteryComponent.LEFT, 14)), true, true, false, true, 15, null)
        assertEquals(0, step5.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)

        // 6. Recharges above hysteresis (20%+) -> latch resets; subsequent drop fires ONCE again
        sm.evaluate(base.copy(leftBattery = bud(BatteryComponent.LEFT, 22, BatteryStatus.CHARGING)), true, true, false, true, 15, null)
        val step6 = sm.evaluate(base.copy(leftBattery = bud(BatteryComponent.LEFT, 13)), true, true, false, true, 15, null)
        assertEquals(1, step6.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)

        // 7. Disconnect -> live status dismissed, cycle reset
        val step7 = sm.evaluate(base.copy(connectionState = ConnectionState.DISCONNECTED), true, true, false, true, 15, null)
        assertEquals(listOf(NotificationActionEffect.DismissLiveStatus), step7)

        // 8. Reconnect while still low -> fresh cycle fires ONCE
        val step8 = sm.evaluate(base.copy(leftBattery = bud(BatteryComponent.LEFT, 12)), true, true, false, true, 15, null)
        assertEquals(1, step8.filterIsInstance<NotificationActionEffect.ShowLiveStatus>().size)
        assertEquals(1, step8.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)
    }

    @Test
    fun bothBudsCrossingThresholdEmitOneAlertEachOnce() {
        val sm = NotificationStateMachine()
        val lowBoth = PodsUiState(
            connectionState = ConnectionState.CONNECTED,
            leftBattery = bud(BatteryComponent.LEFT, 11),
            rightBattery = bud(BatteryComponent.RIGHT, 12),
        )
        val first = sm.evaluate(lowBoth, true, true, false, true, 15, null)
        val alerts = first.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>()
        assertEquals(2, alerts.size)
        assertEquals(setOf(BatteryComponent.LEFT, BatteryComponent.RIGHT), alerts.map { it.component }.toSet())

        val second = sm.evaluate(lowBoth, true, true, false, true, 15, null)
        assertEquals(0, second.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)
    }

    @Test
    fun optimizedChargingClearsLowBatteryLatchAndSuppressedWhenDisabled() {
        val sm = NotificationStateMachine()
        val low = PodsUiState(
            connectionState = ConnectionState.CONNECTED,
            leftBattery = bud(BatteryComponent.LEFT, 12),
        )
        // Disabled -> never fires
        val disabled = sm.evaluate(low, true, true, false, false, 15, null)
        assertEquals(0, disabled.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)

        // Enabled -> fires once
        assertEquals(1, sm.evaluate(low, true, true, false, true, 15, null).filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)
        // Optimized charging resets latch
        sm.evaluate(low.copy(leftBattery = bud(BatteryComponent.LEFT, 12, BatteryStatus.OPTIMIZED_CHARGING)), true, true, false, true, 15, null)
        // Back off charger at 12% -> fires once again
        assertEquals(1, sm.evaluate(low, true, true, false, true, 15, null).filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)
    }

    @Test
    fun togglingNotificationSettingsUpdatesOrDismissesLiveStatusImmediately() {
        val sm = NotificationStateMachine()
        val connected = PodsUiState(
            connectionState = ConnectionState.CONNECTED,
            deviceName = "AirPods Pro 2",
            listeningMode = ListeningMode.ANC,
            leftBattery = bud(BatteryComponent.LEFT, 80),
            rightBattery = bud(BatteryComponent.RIGHT, 82),
        )

        val withActions = sm.evaluate(connected, true, true, false, true, 15, "JM-1")
            .filterIsInstance<NotificationActionEffect.ShowLiveStatus>().single()
        assertTrue(withActions.showActions)

        // Disabling actions updates card immediately
        val withoutActions = sm.evaluate(connected, true, false, false, true, 15, "JM-1")
            .filterIsInstance<NotificationActionEffect.ShowLiveStatus>().single()
        assertFalse(withoutActions.showActions)

        // Disabling live notification dismisses live card immediately
        val dismissed = sm.evaluate(connected, false, false, true, true, 15, "JM-1")
        assertEquals(listOf(NotificationActionEffect.DismissLiveStatus), dismissed)
    }
}
