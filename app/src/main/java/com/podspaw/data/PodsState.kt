package com.podspaw.data

import androidx.compose.runtime.Immutable
import com.podspaw.protocol.AirPodsModelSpec
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.ConnectedPeerDevice
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.HardwareCustomEq
import com.podspaw.protocol.HeadGesture
import com.podspaw.protocol.HearingAidConfig
import com.podspaw.protocol.ListeningMode
import com.podspaw.protocol.TransparencyConfig

enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
}

enum class DisconnectReason {
    NONE,
    MISSING_PERMISSION,
    BLUETOOTH_OFF,
    NO_PAIRED_DEVICE,
    CONNECTION_FAILED,
}

enum class StemPressAction {
    NOISE_CONTROL,
    DIGITAL_ASSISTANT,
    OFF,
}

@Immutable
data class ControlsConfig(
    val leftPressAndHold: StemPressAction = StemPressAction.NOISE_CONTROL,
    val rightPressAndHold: StemPressAction = StemPressAction.NOISE_CONTROL,
    val listeningCycleMask: Int = 0b1110, // bit 0=Off, 1=ANC, 2=Transparency, 3=Adaptive
    val pressSpeed: Int = 0, // 0 default, 1 slower, 2 slowest
    val holdDuration: Int = 0, // 0 default, 1 shorter, 2 shortest
    val chimeVolume: Int = 80, // 0..100
    val ancWithOneBud: Boolean = false,
    val volumeSwipe: Boolean = true,
    val volumeSwipeSpeed: Int = 0,
    val crownRotationReversed: Boolean = false,
    val micMode: Int = 0, // 0 auto, 1 always right, 2 always left
    val answerCallAction: Int = 0, // 0 press once (fixed on AirPods)
    val muteCallAction: Int = 0,
    val endCallAction: Int = 1,
    val cameraControlEnabled: Boolean = false,
    val headGesturesEnabled: Boolean = true,
    val headTrackingEnabled: Boolean = false,
    val pauseOnSleep: Boolean = false,
    val allowOffListeningMode: Boolean = true,
    val optimizedBatteryCharging: Boolean = true,
    val ppeWorkspaceProtection: Boolean = false,
    val hpsGainSwipe: Boolean = false,
    val earDetectionHardwareEnabled: Boolean = true,
    val autoConnectHardwareEnabled: Boolean = true,
    val headPitchDeg: Float = 0f,
    val headYawDeg: Float = 0f,
    val headRollDeg: Float = 0f,
    val headCalibrated: Boolean = false,
    val lastHeadGesture: HeadGesture? = null,
)

@Immutable
data class PodsUiState(
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val disconnectReason: DisconnectReason = DisconnectReason.NONE,
    val aacpConnected: Boolean = false,
    val attConnected: Boolean = false,
    val attReadBlocked: Boolean = false,
    val bleLidOpen: Boolean = false,
    val bleExactPrecision: Boolean = false,
    val deviceName: String = "",
    val deviceAddress: String? = null,
    val model: AirPodsModelSpec = AirPodsModels.AirPodsPro2USBC,
    val modelNumber: String? = null,
    val firmwareVersion: String? = null,
    val version2: String? = null,
    val version3: String? = null,
    val hardwareRevision: String? = null,
    val serialNumber: String? = null,
    val leftSerialNumber: String? = null,
    val rightSerialNumber: String? = null,
    val connectedPeers: List<ConnectedPeerDevice> = emptyList(),
    val leftBattery: BatteryReading = BatteryReading(BatteryComponent.LEFT, 0, BatteryStatus.DISCONNECTED),
    val rightBattery: BatteryReading = BatteryReading(BatteryComponent.RIGHT, 0, BatteryStatus.DISCONNECTED),
    val caseBattery: BatteryReading = BatteryReading(BatteryComponent.CASE, 0, BatteryStatus.DISCONNECTED),
    val phoneBatteryLevel: Int? = null,
    val phoneBatteryCharging: Boolean = false,
    val earDetection: EarDetectionState = EarDetectionState(),
    val listeningMode: ListeningMode = ListeningMode.ANC,
    val adaptiveStrength: Int = 50,
    val conversationalAwareness: Boolean = false,
    val personalizedVolume: Boolean = false,
    val loudSoundReduction: Boolean = false,
    val hardwareEq: HardwareCustomEq = HardwareCustomEq(),
    val transparencyConfig: TransparencyConfig = TransparencyConfig(),
    val headphoneAccommodation: com.podspaw.protocol.HeadphoneAccommodationState? = null,
    val hearingAidConfig: HearingAidConfig = HearingAidConfig(),
    val hearingAidEnrolled: Boolean = false,
    val hearingAssistEnabled: Boolean = false,
    val controls: ControlsConfig = ControlsConfig(),
    val rootlessSupported: Boolean = false,
    val hiddenApiExempted: Boolean = false,
    val xposedActive: Boolean = false,
    val vendorIdHookEnabled: Boolean = false,
    val previewDemoMode: Boolean = false,
) {
    val isConnected: Boolean get() = connectionState == ConnectionState.CONNECTED

    fun formatBatterySummary(
        leftLabel: String,
        rightLabel: String,
        caseLabel: String,
    ): String = buildList {
        if (leftBattery.isAvailable) add("$leftLabel ${leftBattery.level}%")
        if (rightBattery.isAvailable) add("$rightLabel ${rightBattery.level}%")
        if (caseBattery.isAvailable) add("$caseLabel ${caseBattery.level}%")
    }.joinToString("  ")
}
