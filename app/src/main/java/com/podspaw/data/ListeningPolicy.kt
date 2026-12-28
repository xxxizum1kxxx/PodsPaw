package com.podspaw.data

import androidx.compose.runtime.Immutable
import com.podspaw.protocol.AirPodsFormFactor
import com.podspaw.protocol.Capability
import com.podspaw.protocol.ListeningMode

@Immutable
data class ListeningSync(
    val oneBudKnown: Boolean = false,
    val modeKnown: Boolean = false,
    val pendingMode: ListeningMode? = null,
    val pendingOneBud: Boolean? = null,
    val modeIssue: ListeningIssue? = null,
    val oneBudIssue: ListeningIssue? = null,
)

enum class ListeningIssue { FAILED, UNCONFIRMED, CHECKING }

enum class AncRestriction { WEAR_REQUIRED, CHECKING, ONE_BUD_DISABLED }

/** An earbud outside its case may still be lying on a table. Only direct wear reports count. */
val PodsUiState.ancRestriction: AncRestriction?
    get() {
        if (model.formFactor == AirPodsFormFactor.MAX) return null
        val ear = earDetection
        val left = ear.leftKnown && ear.leftInEar && !ear.leftInCase
        val right = ear.rightKnown && ear.rightInEar && !ear.rightInCase
        return when {
            left && right -> null
            !left && !right -> if (ear.leftKnown && ear.rightKnown) AncRestriction.WEAR_REQUIRED else AncRestriction.CHECKING
            listeningSync.pendingOneBud != null || !listeningSync.oneBudKnown -> AncRestriction.CHECKING
            controls.ancWithOneBud -> null
            else -> AncRestriction.ONE_BUD_DISABLED
        }
    }

/** Never present an initial default, or incompatible ANC, as an established mode. */
internal val PodsUiState.visibleMode: ListeningMode?
    get() = listeningMode.takeIf {
        listeningSync.modeKnown && (it != ListeningMode.ANC || ancRestriction == null)
    }

internal fun PodsUiState.canRequestMode(mode: ListeningMode): Boolean =
    isConnected && Capability.LISTENING_MODE in model.capabilities && when (mode) {
        ListeningMode.ANC -> ancRestriction == null
        ListeningMode.ADAPTIVE -> Capability.ADAPTIVE_AUDIO in model.capabilities
        ListeningMode.OFF -> controls.allowOffListeningMode
        ListeningMode.TRANSPARENCY -> true
    }

/** Use the original mask order, even when the current mode has just become unavailable. */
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
