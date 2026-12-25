package com.podspaw.data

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

enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
}

enum class StemPressAction {
    NOISE_CONTROL,
    DIGITAL_ASSISTANT,
    OFF,
}

data class ControlsConfig(
    val leftPressAndHold: StemPressAction = StemPressAction.NOISE_CONTROL,
    val rightPressAndHold: StemPressAction = StemPressAction.NOISE_CONTROL,
    val pressSpeed: Int = 1, // 0 default, 1 slower, 2 slowest
    val holdDuration: Int = 0, // 0 default, 1 shorter, 2 shortest
    val ancWithOneBud: Boolean = false,
    val volumeSwipe: Boolean = true,
    val volumeSwipeSpeed: Int = 0,
    val micMode: Int = 0, // 0 auto, 1 always left, 2 always right
    val answerCallAction: Int = 0, // 0 press once, 1 press twice
    val muteCallAction: Int = 0,
    val endCallAction: Int = 1,
    val cameraControlEnabled: Boolean = false,
    val headGesturesEnabled: Boolean = true,
    val headTrackingEnabled: Boolean = false,
    val pauseOnSleep: Boolean = false,
    val allowOffListeningMode: Boolean = true,
    val headPitchDeg: Float = 0f,
    val headYawDeg: Float = 0f,
    val headRollDeg: Float = 0f,
)

data class PodsUiState(
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val deviceName: String = "AirPods Pro",
    val deviceAddress: String? = null,
    val model: AirPodsModelSpec = AirPodsModels.AirPodsPro2USBC,
    val firmwareVersion: String? = null,
    val serialNumber: String? = null,
    val leftBattery: BatteryReading = BatteryReading(BatteryComponent.LEFT, 0, BatteryStatus.DISCONNECTED),
    val rightBattery: BatteryReading = BatteryReading(BatteryComponent.RIGHT, 0, BatteryStatus.DISCONNECTED),
    val caseBattery: BatteryReading = BatteryReading(BatteryComponent.CASE, 0, BatteryStatus.DISCONNECTED),
    val earDetection: EarDetectionState = EarDetectionState(),
    val listeningMode: ListeningMode = ListeningMode.ANC,
    val adaptiveStrength: Int = 50,
    val conversationalAwareness: Boolean = false,
    val personalizedVolume: Boolean = false,
    val loudSoundReduction: Boolean = false,
    val hardwareEq: HardwareCustomEq = HardwareCustomEq(),
    val transparencyConfig: TransparencyConfig = TransparencyConfig(),
    val hearingAidConfig: HearingAidConfig = HearingAidConfig(),
    val controls: ControlsConfig = ControlsConfig(),
    val rootAvailable: Boolean = false,
    val xposedActive: Boolean = false,
    val previewDemoMode: Boolean = false,
) {
    val isConnected: Boolean get() = connectionState == ConnectionState.CONNECTED

    val batterySummary: String
        get() = buildList {
            if (leftBattery.isAvailable) add("L ${leftBattery.level}%")
            if (rightBattery.isAvailable) add("R ${rightBattery.level}%")
            if (caseBattery.isAvailable) add("Case ${caseBattery.level}%")
        }.joinToString("  ")
}
