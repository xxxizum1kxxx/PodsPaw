package com.podspaw.data

import com.podspaw.audio.engine.AutoEqController
import com.podspaw.audio.eq.AutoEqProfile
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.core.settings.AppSettings
import com.podspaw.protocol.AirPodsModelSpec
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.HardwareCustomEq
import com.podspaw.protocol.HearingAidConfig
import com.podspaw.protocol.ListeningMode
import com.podspaw.protocol.TransparencyConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Single source of truth for PodsPaw UI state, uniting AirPods protocol updates,
 * Auto-EQ controller lifecycle, and clean notifications.
 */
object PodsRepository {
    val autoEq = AutoEqController()

    private val _state = MutableStateFlow(PodsUiState())
    val state: StateFlow<PodsUiState> = _state.asStateFlow()

    var onListeningModeCommand: ((ListeningMode) -> Unit)? = null
    var onConversationalAwarenessCommand: ((Boolean) -> Unit)? = null
    var onAdaptiveStrengthCommand: ((Int) -> Unit)? = null
    var onHardwareEqCommand: ((HardwareCustomEq) -> Unit)? = null
    var onRenameCommand: ((String) -> Unit)? = null
    var onStateUpdatedForNotification: ((PodsUiState) -> Unit)? = null

    fun setListeningMode(mode: ListeningMode) {
        _state.update { it.copy(listeningMode = mode) }
        onListeningModeCommand?.invoke(mode)
        DiagnosticsLog.log("Pods", "Listening mode → $mode")
        notifyObserver()
    }

    fun cycleListeningMode() {
        val current = _state.value
        val next = current.listeningMode.next(allowOff = current.controls.allowOffListeningMode)
        setListeningMode(next)
    }

    fun setAdaptiveStrength(strength: Int) {
        val clamped = strength.coerceIn(0, 100)
        _state.update { it.copy(adaptiveStrength = clamped) }
        onAdaptiveStrengthCommand?.invoke(clamped)
    }

    fun setConversationalAwareness(enabled: Boolean) {
        _state.update { it.copy(conversationalAwareness = enabled) }
        onConversationalAwarenessCommand?.invoke(enabled)
        DiagnosticsLog.log("Pods", "Conversational awareness → $enabled")
    }

    fun setPersonalizedVolume(enabled: Boolean) {
        _state.update { it.copy(personalizedVolume = enabled) }
    }

    fun setLoudSoundReduction(enabled: Boolean) {
        _state.update { it.copy(loudSoundReduction = enabled) }
    }

    fun updateHardwareEq(eq: HardwareCustomEq) {
        _state.update { it.copy(hardwareEq = eq) }
        onHardwareEqCommand?.invoke(eq)
    }

    fun updateTransparency(config: TransparencyConfig) {
        _state.update { it.copy(transparencyConfig = config) }
    }

    fun updateHearingAid(config: HearingAidConfig) {
        _state.update { it.copy(hearingAidConfig = config) }
    }

    fun updateControls(transform: (ControlsConfig) -> ControlsConfig) {
        _state.update { it.copy(controls = transform(it.controls)) }
    }

    fun renameDevice(newName: String) {
        val trimmed = newName.trim().take(32)
        if (trimmed.isEmpty()) return
        _state.update { it.copy(deviceName = trimmed) }
        AppSettings.set(AppSettings.lastDeviceName, trimmed)
        onRenameCommand?.invoke(trimmed)
    }

    fun onConnected(name: String, address: String?, model: AirPodsModelSpec) {
        _state.update {
            it.copy(
                connectionState = ConnectionState.CONNECTED,
                deviceName = name.ifBlank { model.shortName },
                deviceAddress = address,
                model = model,
                previewDemoMode = false,
            )
        }
        AppSettings.set(AppSettings.lastDeviceName, name)
        if (address != null) AppSettings.set(AppSettings.lastDeviceAddress, address)
        AppSettings.set(AppSettings.lastDeviceModel, model.id)
        autoEq.onAirPodsConnectionChanged(connected = true, eqModelKey = model.eqModelKey)
        DiagnosticsLog.log("Pods", "Connected: $name (${model.name})")
        notifyObserver()
    }

    fun onDisconnected() {
        _state.update {
            it.copy(
                connectionState = ConnectionState.DISCONNECTED,
                earDetection = EarDetectionState(),
            )
        }
        autoEq.onAirPodsConnectionChanged(connected = false, eqModelKey = null)
        DiagnosticsLog.log("Pods", "Disconnected")
        notifyObserver()
    }

    fun updateBatteries(readings: List<BatteryReading>) {
        _state.update { current ->
            var left = current.leftBattery
            var right = current.rightBattery
            var case = current.caseBattery
            readings.forEach { r ->
                when (r.component) {
                    BatteryComponent.LEFT -> left = r
                    BatteryComponent.RIGHT -> right = r
                    BatteryComponent.CASE -> case = r
                }
            }
            current.copy(leftBattery = left, rightBattery = right, caseBattery = case)
        }
        notifyObserver()
    }

    fun updateEarDetection(ear: EarDetectionState) {
        _state.update { it.copy(earDetection = ear) }
    }

    /** Load a realistic preview state for testing UI without paired physical AirPods. */
    fun toggleDemoPreview(model: AirPodsModelSpec = AirPodsModels.AirPodsPro2USBC) {
        val next = !_state.value.previewDemoMode
        if (next) {
            _state.update {
                it.copy(
                    connectionState = ConnectionState.CONNECTED,
                    deviceName = model.shortName,
                    model = model,
                    firmwareVersion = "7E93",
                    serialNumber = "H3Q9X2PAW",
                    leftBattery = BatteryReading(BatteryComponent.LEFT, 92, BatteryStatus.NOT_CHARGING),
                    rightBattery = BatteryReading(BatteryComponent.RIGHT, 89, BatteryStatus.NOT_CHARGING),
                    caseBattery = BatteryReading(BatteryComponent.CASE, 68, BatteryStatus.CHARGING),
                    earDetection = EarDetectionState(leftInEar = true, rightInEar = true),
                    listeningMode = ListeningMode.ANC,
                    conversationalAwareness = true,
                    personalizedVolume = true,
                    previewDemoMode = true,
                )
            }
            autoEq.onAirPodsConnectionChanged(connected = true, eqModelKey = model.eqModelKey)
        } else {
            onDisconnected()
            _state.update { it.copy(previewDemoMode = false) }
        }
        notifyObserver()
    }

    fun selectProfile(profile: AutoEqProfile) {
        autoEq.selectProfile(profile)
        AppSettings.set(AppSettings.autoEqSelectedProfileId, profile.id)
        notifyObserver()
    }

    fun activeEqTag(): String? {
        val eq = autoEq.state.value
        if (!eq.enabled || eq.bypassed) return null
        return eq.activeProfile.targetCurve.shortName
    }

    private fun notifyObserver() {
        onStateUpdatedForNotification?.invoke(_state.value)
    }
}
