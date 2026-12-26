package com.podspaw.notification

import com.podspaw.data.ConnectionState
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.ListeningMode

sealed interface NotificationActionEffect {
    data class ShowLiveStatus(
        val deviceName: String,
        val listeningMode: ListeningMode,
        val batterySummary: String,
        val eqTag: String?,
        val showActions: Boolean,
    ) : NotificationActionEffect

    data object ShowStandbyStatus : NotificationActionEffect

    data object DismissLiveStatus : NotificationActionEffect

    data class ShowLowBatteryAlert(
        val componentLabel: String,
        val level: Int,
        val deviceName: String,
        val component: BatteryComponent = BatteryComponent.LEFT,
    ) : NotificationActionEffect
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
    private val alertedComponents = mutableSetOf<BatteryComponent>()
    private var wasConnected = false
    private var lastLiveEffect: NotificationActionEffect? = null

    fun evaluate(
        state: PodsUiState,
        liveStatusEnabled: Boolean,
        liveActionsEnabled: Boolean,
        silentStandbyEnabled: Boolean,
        lowBatteryAlertEnabled: Boolean,
        lowBatteryThreshold: Int,
        activeEqTag: String?,
    ): List<NotificationActionEffect> {
        val effects = mutableListOf<NotificationActionEffect>()
        val threshold = lowBatteryThreshold.coerceIn(5, 50)
        val isConnected = state.connectionState == ConnectionState.CONNECTED

        // Track clean disconnect to reset the per-discharge-cycle low-battery latch.
        if (wasConnected && !isConnected && state.connectionState == ConnectionState.DISCONNECTED) {
            alertedComponents.clear()
        }
        wasConnected = isConnected

        // 1. Live Status channel (strictly silent; zero error/connecting spam; deduplicated)
        val desiredLiveEffect: NotificationActionEffect = if (!liveStatusEnabled) {
            NotificationActionEffect.DismissLiveStatus
        } else if (isConnected) {
            NotificationActionEffect.ShowLiveStatus(
                deviceName = state.deviceName,
                listeningMode = state.listeningMode,
                batterySummary = state.batterySummary,
                eqTag = activeEqTag,
                showActions = liveActionsEnabled,
            )
        } else if (silentStandbyEnabled) {
            NotificationActionEffect.ShowStandbyStatus
        } else {
            NotificationActionEffect.DismissLiveStatus
        }

        if (desiredLiveEffect != lastLiveEffect) {
            effects += desiredLiveEffect
            lastLiveEffect = desiredLiveEffect
        }

        // 2. Low-battery alert channel (connected only; once-per-discharge-cycle hysteresis)
        if (!isConnected) {
            return effects
        }

        val resetLevel = (threshold + HYSTERESIS_PERCENT).coerceAtMost(95)
        val buds = listOf(
            "Left" to state.leftBattery,
            "Right" to state.rightBattery,
        )
        for ((label, reading) in buds) {
            if (!reading.isAvailable) continue
            if (reading.isCharging || reading.level >= resetLevel) {
                alertedComponents.remove(reading.component)
                continue
            }
            if (lowBatteryAlertEnabled &&
                reading.level <= threshold &&
                reading.component !in alertedComponents
            ) {
                alertedComponents.add(reading.component)
                effects += NotificationActionEffect.ShowLowBatteryAlert(
                    componentLabel = label,
                    level = reading.level,
                    deviceName = state.deviceName,
                    component = reading.component,
                )
            }
        }

        return effects
    }

    /** Clears only the live-status deduplication latch while preserving low-battery alert hysteresis. */
    fun invalidateLiveStatus() {
        lastLiveEffect = null
    }

    fun resetCycle() {
        alertedComponents.clear()
        wasConnected = false
        lastLiveEffect = null
    }

    companion object {
        const val HYSTERESIS_PERCENT = 5
    }
}
