package com.podspaw.notification

import com.podspaw.audio.eq.TargetCurve
import com.podspaw.data.ConnectionState
import com.podspaw.data.PodsUiState
import com.podspaw.data.nextListeningMode
import com.podspaw.ui.theme.modeStatusLabel
import com.podspaw.data.visibleMode
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.ListeningMode

sealed interface NotificationActionEffect {
    data class ShowLiveStatus(
        val deviceName: String,
        val listeningMode: ListeningMode,
        val leftBattery: BatteryReading,
        val rightBattery: BatteryReading,
        val caseBattery: BatteryReading,
        val eqCurve: TargetCurve?,
        val showActions: Boolean,
        val eqCustomName: String? = null,
        val modeStatus: Int? = null,
        val session: Long? = null,
        val canCycle: Boolean = false,
    ) : NotificationActionEffect

    data object ShowStandbyStatus : NotificationActionEffect

    data object DismissLiveStatus : NotificationActionEffect

    data class DismissLowBatteryAlert(val component: BatteryComponent) : NotificationActionEffect

    data class ShowLowBatteryAlert(
        val component: BatteryComponent,
        val level: Int,
        val deviceName: String,
    ) : NotificationActionEffect
}

/** Use one snapshot for the text, the available actions and their immutable intent identities. */
internal fun PodsUiState.liveStatus(
    curve: TargetCurve?,
    actions: Boolean,
    customName: String?,
): NotificationActionEffect.ShowLiveStatus {
    val session = if (actions && !previewDemoMode) controlTarget?.session else null
    return NotificationActionEffect.ShowLiveStatus(
        deviceName = deviceName,
        listeningMode = visibleMode ?: listeningMode,
        modeStatus = modeStatusLabel,
        leftBattery = displayLeftBattery,
        rightBattery = displayRightBattery,
        caseBattery = displayCaseBattery,
        eqCurve = curve,
        showActions = actions,
        eqCustomName = customName,
        session = session,
        canCycle = session != null && nextListeningMode() != null,
    )
}

/**
 * Pure-Kotlin state machine governing PodsPaw's minimal, elegant 2-channel notification lifecycle.
 *
 * Design guarantees:
 * 1. Live status notification is shown ONLY while AirPods are connected (or silent standby opt-in)
 *    and dismissed cleanly on disconnect.
 * 2. Zero connection-error, retry, or socket-failure notification spam.
 * 3. Low-battery alert fires AT MOST ONCE per discharge cycle per bud, resetting only when
 *    charging, recovering above `threshold + 5%` hysteresis, or cleanly disconnecting.
 */
class NotificationStateMachine {
    // A headset and the left slot already share one Android notification ID. Use the same
    // discharge latch even if the product is identified after the first alert.
    private val BatteryComponent.slot: BatteryComponent
        get() = if (this == BatteryComponent.HEADSET) BatteryComponent.LEFT else this

    private val alertedComponents = mutableSetOf<BatteryComponent>()
    private val posted = mutableSetOf<BatteryComponent>()
    private var alertDevice: String? = null
    private var lastLiveEffect: NotificationActionEffect? = null

    fun evaluate(
        state: PodsUiState,
        liveStatusEnabled: Boolean,
        liveActionsEnabled: Boolean,
        silentStandbyEnabled: Boolean,
        lowBatteryAlertEnabled: Boolean,
        lowBatteryThreshold: Int,
        activeEqCurve: TargetCurve?,
        activeEqCustomName: String? = null,
    ): List<NotificationActionEffect> {
        val effects = mutableListOf<NotificationActionEffect>()
        val threshold = lowBatteryThreshold.coerceIn(5, 50)
        val isConnected = state.connectionState == ConnectionState.CONNECTED

        // A fast handoff can skip the intermediate disconnected snapshot entirely.
        val changedDevice = !alertDevice.equals(state.deviceAddress, ignoreCase = true)
        if (changedDevice || !state.dataOnly && state.connectionState == ConnectionState.DISCONNECTED) {
            alertedComponents.clear()
        }
        alertDevice = state.deviceAddress

        // 1. Live Status channel (strictly silent; zero error/connecting spam; deduplicated)
        val desiredLiveEffect: NotificationActionEffect = if (!liveStatusEnabled) {
            NotificationActionEffect.DismissLiveStatus
        } else if (isConnected) {
            state.liveStatus(activeEqCurve, liveActionsEnabled, activeEqCustomName)
        } else if (silentStandbyEnabled) {
            NotificationActionEffect.ShowStandbyStatus
        } else {
            NotificationActionEffect.DismissLiveStatus
        }

        if (desiredLiveEffect != lastLiveEffect) {
            effects += desiredLiveEffect
            lastLiveEffect = desiredLiveEffect
        }

        // Charging while in the case can end a discharge cycle without authorizing alerts.
        val resetLevel = (threshold + HYSTERESIS_PERCENT).coerceAtMost(95)
        val buds = if (state.isConfirmedMax) listOf(state.primaryBattery) else listOf(state.leftBattery, state.rightBattery)
        val retained = mutableSetOf<BatteryComponent>()
        for (reading in buds) {
            if (!reading.isAvailable || reading.historical || reading.fallback) continue
            if (reading.isCharging || reading.level >= resetLevel) {
                alertedComponents.remove(reading.component.slot)
                continue
            }
            if (!isConnected || !lowBatteryAlertEnabled) continue
            if (!changedDevice) retained.add(reading.component.slot)
            if (reading.level <= threshold && alertedComponents.add(reading.component.slot)) {
                effects += NotificationActionEffect.ShowLowBatteryAlert(
                    component = reading.component,
                    level = reading.level,
                    deviceName = state.deviceName,
                )
            }
        }
        for (component in posted - retained) {
            effects += NotificationActionEffect.DismissLowBatteryAlert(component)
            posted.remove(component)
        }

        return effects
    }

    /** A denied notification must not consume this bud's one alert for the entire cycle. */
    internal fun alertDelivery(component: BatteryComponent, succeeded: Boolean) {
        if (succeeded) posted.add(component.slot) else alertedComponents.remove(component.slot)
    }

    /** Clears only the live-status deduplication latch while preserving low-battery alert hysteresis. */
    fun invalidateLiveStatus() {
        lastLiveEffect = null
    }

    fun resetCycle() {
        alertedComponents.clear()
        posted.clear()
        alertDevice = null
        lastLiveEffect = null
    }

    companion object {
        const val HYSTERESIS_PERCENT = 5
    }
}
