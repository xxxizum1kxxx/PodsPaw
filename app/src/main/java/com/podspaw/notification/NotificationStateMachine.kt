package com.podspaw.notification

import com.podspaw.data.PodsUiState
import com.podspaw.protocol.BatteryComponent

sealed interface NotificationActionEffect {
    data class ShowLiveStatus(
        val title: String,
        val body: String,
        val showActions: Boolean,
        val eqTag: String?,
    ) : NotificationActionEffect

    data object DismissLiveStatus : NotificationActionEffect

    data class ShowLowBatteryAlert(
        val componentLabel: String,
        val level: Int,
        val deviceName: String,
    ) : NotificationActionEffect
}

/**
 * Pure-Kotlin state machine governing PodsPaw's minimal, elegant notification lifecycle.
 *
 * Design guarantees:
 * 1. Zero "Useless notification" placeholder when disconnected (unless user opts into silent standby).
 * 2. Zero socket-failure heads-up spam.
 * 3. Low-battery alert fires AT MOST ONCE per discharge cycle (hysteresis reset at threshold + 5%).
 */
class NotificationStateMachine {
    private val alertedComponents = mutableSetOf<BatteryComponent>()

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

        // 1. Live Status channel
        if (!liveStatusEnabled) {
            effects += NotificationActionEffect.DismissLiveStatus
        } else if (state.isConnected) {
            val modeLabel = when (state.listeningMode) {
                com.podspaw.protocol.ListeningMode.OFF -> "Off"
                com.podspaw.protocol.ListeningMode.TRANSPARENCY -> "Transparency"
                com.podspaw.protocol.ListeningMode.ADAPTIVE -> "Adaptive"
                com.podspaw.protocol.ListeningMode.ANC -> "Noise Cancellation"
            }
            val bodyParts = buildList {
                if (state.batterySummary.isNotBlank()) add(state.batterySummary)
                if (!activeEqTag.isNullOrBlank()) add(activeEqTag)
            }
            effects += NotificationActionEffect.ShowLiveStatus(
                title = "${state.deviceName}  $modeLabel",
                body = bodyParts.joinToString("   ").ifBlank { "Connected" },
                showActions = liveActionsEnabled,
                eqTag = activeEqTag,
            )
        } else if (silentStandbyEnabled) {
            effects += NotificationActionEffect.ShowLiveStatus(
                title = "PodsPaw",
                body = "Waiting for AirPods",
                showActions = false,
                eqTag = null,
            )
        } else {
            effects += NotificationActionEffect.DismissLiveStatus
        }

        // 2. Low-battery alert channel (with once-per-discharge-cycle hysteresis)
        val resetLevel = (lowBatteryThreshold + 5).coerceAtMost(95)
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
            if (lowBatteryAlertEnabled && reading.level <= lowBatteryThreshold && reading.component !in alertedComponents) {
                alertedComponents.add(reading.component)
                effects += NotificationActionEffect.ShowLowBatteryAlert(
                    componentLabel = label,
                    level = reading.level,
                    deviceName = state.deviceName,
                )
            }
        }

        return effects
    }

    fun resetCycle() {
        alertedComponents.clear()
    }
}
