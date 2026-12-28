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
        leftBattery = leftBattery,
        rightBattery = rightBattery,
        caseBattery = caseBattery,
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
        activeEqCurve: TargetCurve?,
        activeEqCustomName: String? = null,
    ): List<NotificationActionEffect> {
        val effects = mutableListOf<NotificationActionEffect>()
        val threshold = lowBatteryThreshold.coerceIn(5, 50)
        val isConnected = state.connectionState == ConnectionState.CONNECTED

        // Track clean disconnect to reset the per-discharge-cycle low-battery latch.
        if (wasConnected && !state.dataOnly && state.connectionState == ConnectionState.DISCONNECTED) {
            alertedComponents.clear()
        }
        wasConnected = isConnected || state.dataOnly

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

        // 2. Low-battery alert channel (connected only; once-per-discharge-cycle hysteresis)
        if (!isConnected) {
            return effects
        }

        val resetLevel = (threshold + HYSTERESIS_PERCENT).coerceAtMost(95)
        val buds = listOf(state.leftBattery, state.rightBattery)
        for (reading in buds) {
            if (!reading.isAvailable || reading.historical) continue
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
                    component = reading.component,
                    level = reading.level,
                    deviceName = state.deviceName,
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
