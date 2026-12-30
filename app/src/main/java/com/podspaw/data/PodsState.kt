package com.podspaw.data

import androidx.compose.runtime.Immutable
import com.podspaw.protocol.AirPodsModelSpec
import com.podspaw.protocol.AirPodsFormFactor
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.HardwareCustomEq
import com.podspaw.protocol.HeadGesture
import com.podspaw.protocol.ListeningMode
import com.podspaw.protocol.ModelEvidence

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

@Immutable
data class ControlsConfig(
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
    val headGesturesEnabled: Boolean = true,
    val headTrackingEnabled: Boolean = false,
    val pauseOnSleep: Boolean = false,
    val allowOffListeningMode: Boolean = true,
    val optimizedBatteryCharging: Boolean = true,
    val ppeWorkspaceProtection: Boolean = false,
    val earDetectionHardwareEnabled: Boolean = true,
    val autoConnectHardwareEnabled: Boolean = true,
    val headPitchDeg: Float = 0f,
    val headYawDeg: Float = 0f,
    val headRollDeg: Float = 0f,
    val headCalibrated: Boolean = false,
    val lastHeadGesture: HeadGesture? = null,
)

/** Independent from the availability of interactive controls. */
enum class BudPosition { UNKNOWN, INSIDE, OUTSIDE }

/** Present-tense evidence. A retained display position can outlive the last complete report. */
internal val EarDetectionState.reportsOutside: Boolean
    get() = leftKnown && !leftInCase || rightKnown && !rightInCase

/** Immutable owner of a gesture that may outlive the current Compose frame. */
internal data class ControlTarget(val address: String?, val session: Long, val demoModel: String? = null)

@Immutable
data class BluetoothLinks(
    val position: BudPosition = BudPosition.UNKNOWN,
    val discovered: Boolean = false,
    val reading: Boolean = false,
    val music: Boolean = false,
    val calls: Boolean = false,
    val requestingMusic: Boolean = false,
    val musicUnavailable: Boolean = false,
    // Android released an established music profile. Offer an explicit action without reporting failure.
    val musicReleased: Boolean = false,
    val routed: Boolean = false,
    val lidKnown: Boolean = false,
    val sessionId: Long = 0,
    // A data reader may outlive interactive use. Never let a stale button revive after a case return.
    internal val controlId: Long? = null,
    // Presentation only. A verified close need not coincide with the Android disconnect.
    val caseDismissed: Boolean = false,
    // Presentation only. Unknown interleaved packets cannot refresh this signal.
    val caseOpenHint: Boolean = false,
)

@Immutable
data class PodsUiState(
    val links: BluetoothLinks = BluetoothLinks(),
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val disconnectReason: DisconnectReason = DisconnectReason.NONE,
    val aacpConnected: Boolean = false,
    val bleLidOpen: Boolean = false,
    val bleExactPrecision: Boolean = false,
    val deviceName: String = "",
    val deviceAddress: String? = null,
    val model: AirPodsModelSpec = AirPodsModels.AirPodsPro2USBC,
    val modelEvidence: ModelEvidence = ModelEvidence.DISPLAY,
    val modelNumber: String? = null,
    val firmwareVersion: String? = null,
    val version2: String? = null,
    val version3: String? = null,
    val hardwareRevision: String? = null,
    val serialNumber: String? = null,
    val leftSerialNumber: String? = null,
    val rightSerialNumber: String? = null,
    val leftBattery: BatteryReading = BatteryReading(BatteryComponent.LEFT, 0, BatteryStatus.DISCONNECTED),
    val rightBattery: BatteryReading = BatteryReading(BatteryComponent.RIGHT, 0, BatteryStatus.DISCONNECTED),
    val caseBattery: BatteryReading = BatteryReading(BatteryComponent.CASE, 0, BatteryStatus.DISCONNECTED),
    val phoneBatteryLevel: Int? = null,
    val phoneBatteryCharging: Boolean = false,
    val earDetection: EarDetectionState = EarDetectionState(),
    val listeningMode: ListeningMode = ListeningMode.ANC,
    val listeningSync: ListeningSync = ListeningSync(),
    val adaptiveStrength: Int = 50,
    val conversationalAwareness: Boolean = false,
    val personalizedVolume: Boolean = false,
    val hardwareEq: HardwareCustomEq = HardwareCustomEq(),
    val controls: ControlsConfig = ControlsConfig(),
    val rootlessSupported: Boolean = false,
    val hiddenApiExempted: Boolean = false,
    val previewDemoMode: Boolean = false,
    // A short, reversible visual hint. Only a fresh lid report may set links.caseDismissed.
    val caseStandbyUntil: Long? = null,
    // An idle scanner can still see a closed case after Android releases its links.
    // Keep this separate from a reader's persistent dismissal and from visual standby.
    internal val idleCaseAddress: String? = null,
) {
    /** Only the change flag leaves the repository. Addresses are never used as EQ preference keys. */
    internal fun changedEqPair(previous: PodsUiState): Boolean =
        !deviceAddress.equals(previous.deviceAddress, ignoreCase = true)

    /** A display guess alone must never attach an automatic device correction. */
    internal val automaticEqKey: String?
        get() = when (modelEvidence) {
            ModelEvidence.DIRECT, ModelEvidence.PAIRING, ModelEvidence.ADVERTISEMENT ->
                model.eqModelKey.takeIf { model.supportsAutomaticEq && !deviceAddress.isNullOrBlank() }
            ModelEvidence.DISPLAY, ModelEvidence.UNRECOGNIZED, ModelEvidence.CONFLICT -> null
        }

    internal val timingModel: AirPodsModelSpec?
        get() = model.takeIf { !previewDemoMode && !deviceAddress.isNullOrBlank() && modelEvidence.allowsTiming }

    internal val reportedModel: AirPodsModelSpec?
        get() = timingModel?.takeIf { aacpConnected && modelEvidence == ModelEvidence.DIRECT }

    internal val isConfirmedMax: Boolean
        get() = (if (previewDemoMode) model else timingModel)?.formFactor == AirPodsFormFactor.MAX

    /** A simulated connection must never take ownership of an actual playback or call session. */
    internal val canToggleDemo: Boolean
        get() = previewDemoMode || (!aacpConnected && !isConnected && !links.music && !links.calls && !links.requestingMusic)

    /** Android surfaces must agree with the dashboard, without changing the live observations. */
    internal fun forSystemSurface(): PodsUiState = when {
        previewDemoMode -> PodsUiState(
            phoneBatteryLevel = phoneBatteryLevel, phoneBatteryCharging = phoneBatteryCharging,
        )
        caseAtRest || isConfirmedMax -> copy(
            leftBattery = displayLeftBattery, rightBattery = displayRightBattery, caseBattery = displayCaseBattery,
        )
        else -> this
    }

    internal val caseClosed: Boolean
        get() = links.caseDismissed || idleCaseAddress != null && !isConfirmedMax &&
            (deviceAddress == null || deviceAddress == idleCaseAddress) && links.position != BudPosition.OUTSIDE

    internal fun caseClosedFor(address: String): Boolean =
        caseClosed && address == (deviceAddress ?: idleCaseAddress)

    val caseAtRest: Boolean get() = !isConnected && !previewDemoMode && (caseClosed || caseStandbyUntil != null)

    // The scanner uses the left slot for a single headset. Preserve the source in leftBattery.
    internal val primaryBattery: BatteryReading
        get() = if (isConfirmedMax && leftBattery.component != BatteryComponent.HEADSET) {
            leftBattery.copy(component = BatteryComponent.HEADSET)
        } else leftBattery
    /** A direct removal can arrive well before the next battery packet. Only the badge
     * depends on position. Keep the measured charge for merging and low-battery alerts. */
    private fun displayBud(reading: BatteryReading, outside: Boolean): BatteryReading {
        if (caseAtRest) return reading.copy(status = BatteryStatus.DISCONNECTED)
        if (!reading.isCharging || !aacpConnected || links.position != BudPosition.OUTSIDE ||
            previewDemoMode || reading.component == BatteryComponent.HEADSET
        ) return reading
        val ear = earDetection
        // Hide mutually impossible badges together without guessing which bud changed sides.
        val conflict = ear.unresolvedOutsideCount == 2 ||
            ear.unresolvedOutsideCount == 1 && leftBattery.isCharging && rightBattery.isCharging
        val bothOutside = ear.leftKnown && ear.rightKnown && !ear.leftInCase && !ear.rightInCase
        if (!conflict && !(outside && (ear.sidesAssigned || bothOutside))) return reading
        return reading.copy(status = BatteryStatus.NOT_CHARGING)
    }

    val displayLeftBattery: BatteryReading
        get() = displayBud(primaryBattery, earDetection.leftKnown && !earDetection.leftInCase)
    val displayRightBattery: BatteryReading
        get() = if (isConfirmedMax) absentRight else
            displayBud(rightBattery, earDetection.rightKnown && !earDetection.rightInCase)
    val displayCaseBattery: BatteryReading
        get() = when {
            isConfirmedMax -> absentCase
            caseAtRest && caseBattery.isAvailable -> caseBattery.copy(historical = true)
            else -> caseBattery
        }

    val isConnected: Boolean get() = connectionState == ConnectionState.CONNECTED

    val dataOnly: Boolean get() = aacpConnected && !isConnected

    /** Only a visible button can turn this into intent. Headphones have no bud removal event. */
    internal val offerAudioButton: Boolean
        get() = !isConnected && !previewDemoMode && !caseAtRest && !links.music && !links.requestingMusic &&
            when (links.position) {
                BudPosition.INSIDE -> false
                BudPosition.OUTSIDE -> true
                BudPosition.UNKNOWN -> (dataOnly && isConfirmedMax) ||
                    (links.musicUnavailable && model.formFactor == AirPodsFormFactor.MAX)
            }

    /** Show nearby readings while a direct connection is still unconfirmed. */
    val proximityOnly: Boolean
        get() = !previewDemoMode && !isConnected && !aacpConnected && !caseAtRest &&
            !links.requestingMusic && links.position != BudPosition.OUTSIDE &&
            (links.caseOpenHint || (!links.music && !links.calls && !links.musicUnavailable &&
                (links.reading || links.discovered && disconnectReason != DisconnectReason.CONNECTION_FAILED)))

    val mediaAvailable: Boolean
        get() = isConnected && aacpConnected && links.music && links.routed && !previewDemoMode

    internal fun withLinkState(next: BluetoothLinks): PodsUiState {
        val usable = next.position == BudPosition.OUTSIDE || isConfirmedMax
        val connection = when {
            !aacpConnected -> connectionState
            usable && next.music -> ConnectionState.CONNECTED
            else -> ConnectionState.DISCONNECTED
        }
        val links = if (usable && next.caseDismissed) next.copy(caseDismissed = false) else next
        return copy(
            links = links, connectionState = connection,
            caseStandbyUntil = caseStandbyUntil.takeUnless { usable || next.sessionId != this.links.sessionId },
            idleCaseAddress = idleCaseAddress.takeUnless { usable },
        )
    }

    internal val controlSession: Long get() = links.controlId ?: links.sessionId

    fun acceptsControl(session: Long): Boolean =
        isConnected && aacpConnected && !previewDemoMode && links.sessionId != 0L && controlSession == session

    internal val controlTarget: ControlTarget?
        get() = when {
            previewDemoMode -> ControlTarget(null, 0L, model.id)
            acceptsControl(controlSession) && !deviceAddress.isNullOrBlank() -> ControlTarget(deviceAddress, controlSession)
            else -> null
        }

    fun formatBatterySummary(
        leftLabel: String,
        rightLabel: String,
        caseLabel: String,
    ): String = buildList {
        val left = displayLeftBattery
        val right = displayRightBattery
        val box = displayCaseBattery
        if (left.isAvailable) add(left.primaryPercentage(leftLabel))
        if (right.isAvailable) add("$rightLabel ${right.percentage}")
        if (box.isAvailable && !box.historical) add("$caseLabel ${box.percentage}")
    }.joinToString("  ")
}

private val absentRight = BatteryReading(BatteryComponent.RIGHT, 0, BatteryStatus.DISCONNECTED)
private val absentCase = BatteryReading(BatteryComponent.CASE, 0, BatteryStatus.DISCONNECTED)

internal fun BatteryReading.primaryPercentage(leftLabel: String): String =
    if (component == BatteryComponent.HEADSET) percentage else "$leftLabel $percentage"
