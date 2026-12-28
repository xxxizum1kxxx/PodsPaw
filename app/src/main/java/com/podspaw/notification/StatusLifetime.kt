package com.podspaw.notification

import com.podspaw.data.PodsUiState

/** One decision for the service and notification. A reader can stay open long after its first reply. */
internal enum class StatusLifetime {
    IDLE, STARTING, STANDBY, LIVE;

    companion object {
        fun resolve(
            state: PodsUiState,
            live: Boolean,
            standby: Boolean,
            auto: Boolean,
            temporaryForeground: Boolean,
            awaitingReply: Boolean,
        ): StatusLifetime = when {
            state.previewDemoMode -> IDLE
            live && state.isConnected -> LIVE
            live && standby && auto -> STANDBY
            temporaryForeground && awaitingReply && !state.aacpConnected && !state.caseAtRest && !state.isConnected ->
                STARTING
            else -> IDLE
        }
    }
}
