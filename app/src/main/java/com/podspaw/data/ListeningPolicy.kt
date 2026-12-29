package com.podspaw.data

import androidx.compose.runtime.Immutable
import com.podspaw.protocol.AirPodsFormFactor
import com.podspaw.protocol.AirPodsModelSpec
import com.podspaw.protocol.Capability
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.ListeningMode

@Immutable
data class ListeningSync(
    val oneBudKnown: Boolean = false,
    val modeKnown: Boolean = false,
    val pendingMode: ListeningMode? = null,
    val pendingOneBud: Boolean? = null,
    // A completed write is a display preference until the accessory reports the flag.
    val oneBudWritten: Boolean = false,
    val modeIssue: ListeningIssue? = null,
    val oneBudIssue: ListeningIssue? = null,
    val previousStereoMode: ListeningMode? = null,
    // A single-ear accessory reply can change the display without granting new controls.
    val singleEarOffReported: Boolean = false,
) {
    // An unanswered request leaves the last reported mode in place on every surface.
    internal val modeFailed: Boolean get() = modeIssue == ListeningIssue.FAILED
}

enum class ListeningIssue { FAILED, UNCONFIRMED }

/** Feedback belongs to one use of the controls. Keep the device's reported values
 * and pending operations separate from the outcome of an earlier tap. */
internal fun PodsUiState.withCurrentListeningFeedback(previous: PodsUiState): PodsUiState {
    val sync = listeningSync
    if (sync.modeIssue == null && sync.oneBudIssue == null && !sync.singleEarOffReported) return this
    val ended = !isConnected || previous.controlSession != controlSession || previous.model != model
    val wearChanged = previous.earDetection != earDetection || previous.ancRestriction != ancRestriction
    val keepOff = sync.singleEarOffReported && !ended && sameSingleListener(previous)
    if (!ended && (!wearChanged || sync.modeIssue == null) && keepOff == sync.singleEarOffReported) return this
    return copy(listeningSync = sync.copy(
        modeIssue = sync.modeIssue.takeUnless { ended || wearChanged },
        oneBudIssue = sync.oneBudIssue.takeUnless { ended },
        singleEarOffReported = keepOff,
    ))
}

enum class AncRestriction {
    WEAR_REQUIRED, CHECKING, ONE_BUD_DISABLED;

    fun blocks(mode: ListeningMode): Boolean = when (this) {
        WEAR_REQUIRED -> true
        CHECKING, ONE_BUD_DISABLED -> mode != ListeningMode.TRANSPARENCY
    }
}

/** An earbud outside its case may still be lying on a table. Only direct wear reports count. */
private val EarDetectionState.wearingLeft get() = leftKnown && leftInEar && !leftInCase
private val EarDetectionState.wearingRight get() = rightKnown && rightInEar && !rightInCase
internal val PodsUiState.wearingBoth get() = earDetection.wearingLeft && earDetection.wearingRight
internal val PodsUiState.singleListener: Boolean
    get() = isConnected && earDetection.sidesAssigned && (earDetection.wearingLeft xor earDetection.wearingRight)

internal fun PodsUiState.sameSingleListener(previous: PodsUiState): Boolean =
    singleListener && previous.singleListener && earDetection.wearingLeft == previous.earDetection.wearingLeft &&
        deviceAddress == previous.deviceAddress && controlSession == previous.controlSession && model == previous.model
internal val PodsUiState.supportsOneBudSetting: Boolean
    get() = Capability.LISTENING_MODE in model.capabilities && model.formFactor != AirPodsFormFactor.MAX

val PodsUiState.ancRestriction: AncRestriction?
    get() {
        if (isConfirmedMax) return null
        val ear = earDetection
        return when {
            wearingBoth -> null
            // A lost side can leave OUTSIDE latched. Do not treat a primary swap or an invalid
            // report as confirmed zero wear and unlock a stale stereo mode.
            !ear.wearingLeft && !ear.wearingRight &&
                (!ear.leftKnown || !ear.rightKnown || ear.leftInEar || ear.rightInEar) -> AncRestriction.CHECKING
            !ear.wearingLeft && !ear.wearingRight -> AncRestriction.WEAR_REQUIRED
            listeningSync.oneBudWritten && !controls.ancWithOneBud -> AncRestriction.ONE_BUD_DISABLED
            listeningSync.pendingOneBud != null || !listeningSync.oneBudKnown -> AncRestriction.CHECKING
            controls.ancWithOneBud -> null
            else -> AncRestriction.ONE_BUD_DISABLED
        }
    }

/** Presentation only. A previous mode never confirms a command or enables a control. */
internal val PodsUiState.dashboardMode: ListeningMode?
    get() {
        if (Capability.LISTENING_MODE !in model.capabilities) return null
        val awaitingAudio = aacpConnected && links.position == BudPosition.OUTSIDE && wearingBoth && !caseAtRest
        if (!isConnected && !awaitingAudio) return null
        visibleMode?.let { return it }
        if (ancRestriction == AncRestriction.WEAR_REQUIRED) {
            if (listeningSync.modeKnown && modelSupportsMode(listeningMode)) return listeningMode
            listeningSync.previousStereoMode?.takeIf { supportsMode(it) }?.let { return it }
        }
        if (wearingBoth || model.formFactor == AirPodsFormFactor.MAX) {
            listeningSync.previousStereoMode?.takeIf { supportsMode(it) }?.let { return it }
        }
        return ListeningMode.TRANSPARENCY
    }

internal fun PodsUiState.modelSupportsMode(mode: ListeningMode): Boolean =
    Capability.LISTENING_MODE in model.capabilities &&
        (mode != ListeningMode.ADAPTIVE || Capability.ADAPTIVE_AUDIO in model.capabilities)

private fun PodsUiState.supportsMode(mode: ListeningMode): Boolean =
    modelSupportsMode(mode) && (mode != ListeningMode.OFF || controls.allowOffListeningMode)

/** Persistent stem choices depend on the product and Off setting, independently of current wear. */
internal fun AirPodsModelSpec.cycleOptions(allowOff: Boolean): Int {
    if (Capability.LISTENING_MODE !in capabilities) return 0
    var options = 0b0110 // ANC and Transparency
    if (allowOff) options = options or 0b0001
    if (Capability.ADAPTIVE_AUDIO in capabilities) options = options or 0b1000
    return options
}

internal fun PodsUiState.validCycleEdit(proposed: Int): Int? =
    (proposed and model.cycleOptions(controls.allowOffListeningMode)).takeIf { Integer.bitCount(it) >= 2 }

/** The device can echo its two-ear mode for seconds after removal. Keep that report intact. */
internal val PodsUiState.visibleMode: ListeningMode?
    get() {
        if (!listeningSync.modeKnown || Capability.LISTENING_MODE !in model.capabilities) return null
        val restriction = ancRestriction
        if (restriction == AncRestriction.ONE_BUD_DISABLED) {
            return if (listeningMode == ListeningMode.OFF && singleListener && listeningSync.singleEarOffReported) {
                ListeningMode.OFF
            } else ListeningMode.TRANSPARENCY
        }
        // A real Off report remains displayable even when new Off requests are disabled.
        return listeningMode.takeIf { modelSupportsMode(it) && restriction?.blocks(it) != true }
    }

internal fun PodsUiState.canRequestMode(mode: ListeningMode): Boolean =
    isConnected && ancRestriction?.blocks(mode) != true && supportsMode(mode)

/** Use the original mask order, even when the current mode has just become unavailable. */
internal fun PodsUiState.nextListeningMode(): ListeningMode? = when (ancRestriction) {
    AncRestriction.CHECKING, AncRestriction.ONE_BUD_DISABLED -> null
    else -> nextListeningMode(listeningSync.pendingMode ?: visibleMode ?: listeningMode)
}

internal fun PodsUiState.nextListeningMode(from: ListeningMode): ListeningMode? {
    val modes = ListeningMode.entries
    val index = modes.indexOf(from)
    for (step in 1 until modes.size) {
        val candidate = modes[(index + step) % modes.size]
        val bit = 1 shl (candidate.code.toInt() - 1)
        if ((controls.listeningCycleMask and bit) != 0 && canRequestMode(candidate)) return candidate
    }
    return null
}
