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
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationStateMachineTest {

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
    fun connectedShowsSingleLiveStatusWithBatteryAndEqTag() {
        val sm = NotificationStateMachine()
        val state = PodsUiState(
            connectionState = ConnectionState.CONNECTED,
            deviceName = "AirPods Pro 2",
            listeningMode = ListeningMode.ANC,
            leftBattery = BatteryReading(BatteryComponent.LEFT, 90, BatteryStatus.NOT_CHARGING),
            rightBattery = BatteryReading(BatteryComponent.RIGHT, 88, BatteryStatus.NOT_CHARGING),
            caseBattery = BatteryReading(BatteryComponent.CASE, 70, BatteryStatus.NOT_CHARGING),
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
        assertTrue(live.title.contains("AirPods Pro 2"))
        assertTrue(live.body.contains("L 90%"))
        assertTrue(live.body.contains("JM-1"))
        assertTrue(live.showActions)
    }

    @Test
    fun lowBatteryFiresOncePerDischargeCycleWithHysteresis() {
        val sm = NotificationStateMachine()
        val lowState = PodsUiState(
            connectionState = ConnectionState.CONNECTED,
            leftBattery = BatteryReading(BatteryComponent.LEFT, 14, BatteryStatus.NOT_CHARGING),
        )
        val first = sm.evaluate(lowState, true, true, false, true, 15, null)
        assertEquals(1, first.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)

        // Second tick at 12% must NOT spam again
        val second = sm.evaluate(
            lowState.copy(leftBattery = BatteryReading(BatteryComponent.LEFT, 12, BatteryStatus.NOT_CHARGING)),
            true, true, false, true, 15, null,
        )
        assertEquals(0, second.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)

        // Recharge above threshold + 5% (20%) resets the cycle
        sm.evaluate(
            lowState.copy(leftBattery = BatteryReading(BatteryComponent.LEFT, 22, BatteryStatus.CHARGING)),
            true, true, false, true, 15, null,
        )
        val afterRecharge = sm.evaluate(lowState, true, true, false, true, 15, null)
        assertEquals(1, afterRecharge.filterIsInstance<NotificationActionEffect.ShowLowBatteryAlert>().size)
    }
}
