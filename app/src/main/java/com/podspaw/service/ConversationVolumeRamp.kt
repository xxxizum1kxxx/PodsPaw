package com.podspaw.service

import com.podspaw.data.BudPosition
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.EarDetectionState

internal fun EarDetectionState.wornCount(): Int? {
    if (!leftKnown || !rightKnown || leftInCase && leftInEar || rightInCase && rightInEar) return null
    return (if (leftInEar) 1 else 0) + (if (rightInEar) 1 else 0)
}

/** One use of a routed reader. A quick case return can end use without closing that reader. */
internal data class MediaTarget(val address: String, val session: Long, private val activation: Long = session) {
    fun sameReader(other: MediaTarget?) = other != null && address == other.address && session == other.session

    /** A later report may correct the primary side without changing the wear transition. */
    fun accepts(current: PodsUiState, ear: EarDetectionState? = null): Boolean {
        if (ear == null) return from(current) == this
        val count = ear.wornCount() ?: return false
        return from(current, finalPause = count == 0) == this && current.earDetection.wornCount() == count
    }

    companion object {
        fun from(state: PodsUiState, finalPause: Boolean = false): MediaTarget? {
            // Returning the last bud to its case can trigger one final pause before route teardown.
            val links = state.links
            if (state.previewDemoMode || !state.aacpConnected || !links.music || !links.routed ||
                (!state.isConnected && !(finalPause && links.position == BudPosition.INSIDE)) || links.sessionId == 0L
            ) return null
            val address = state.deviceAddress?.takeIf { it.isNotBlank() } ?: return null
            return MediaTarget(address, links.sessionId, state.controlSession)
        }
    }
}

/** Each step is conditional on the volume still being the one we set on the original route. */
internal class ConversationVolumeRamp(
    val owner: MediaTarget,
    private val original: Int,
    private val reduced: Int,
) {
    private var expected = original
    val changed: Boolean get() = expected != original

    fun matches(target: MediaTarget?, volume: Int): Boolean = owner == target && expected == volume

    fun next(target: MediaTarget?, volume: Int, restoring: Boolean): Int? {
        if (!matches(target, volume)) return null
        val goal = if (restoring) original else reduced
        if (volume == goal) return null
        expected += goal.compareTo(volume)
        return expected
    }

    fun restoreOnReset(volume: Int, originalOutputSelected: Boolean): Int? =
        original.takeIf { originalOutputSelected && volume == expected && volume != original }
}
