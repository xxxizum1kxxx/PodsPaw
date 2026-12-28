package com.podspaw.service

import com.podspaw.data.BudPosition
import com.podspaw.data.PodsUiState

/** Identity of one routed playback session. A reconnect to the same device is a new session. */
internal data class MediaTarget(val address: String, val session: Long) {
    companion object {
        fun from(state: PodsUiState, finalPause: Boolean = false): MediaTarget? {
            // Returning the last bud to its case can trigger one final pause before route teardown.
            val links = state.links
            if (state.previewDemoMode || !state.aacpConnected || !links.music || !links.routed ||
                (!state.isConnected && !(finalPause && links.position == BudPosition.INSIDE)) || links.sessionId == 0L
            ) return null
            val address = state.deviceAddress?.takeIf { it.isNotBlank() } ?: return null
            return MediaTarget(address, links.sessionId)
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
