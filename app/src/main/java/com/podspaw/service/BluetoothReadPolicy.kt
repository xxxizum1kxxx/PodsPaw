package com.podspaw.service

import com.podspaw.data.PodsUiState
import com.podspaw.protocol.BluetoothSession

internal enum class ReadIntent { SILENT, OPEN }

/** One foreground check deferred to a registered scanner, never an additional retry. */
internal class ForegroundScanWait {
    private data class Wait(val address: String, val generation: Long, val reader: Long)
    private var waiting: Wait? = null

    fun clear() {
        waiting = null
    }

    fun defer(address: String, session: BluetoothSession, reader: Long) {
        waiting = Wait(address, session.generation, reader)
    }

    fun takeFallback(
        address: String,
        session: BluetoothSession,
        reader: Long,
        state: PodsUiState,
        visible: Boolean,
        busy: Boolean,
        scannerAvailable: Boolean,
    ): Boolean {
        val expected = waiting ?: return false
        if (expected.address != address) return false
        clear()
        return visible && !busy && !scannerAvailable && !state.aacpConnected &&
            expected.generation == session.generation && expected.reader == reader &&
            session.mayProbeOnReturn(address, state, timingModelId = null, canRecognize = false)
    }
}

/** A five-second visual standby never retires a retry. Only a verified case closure can do so. */
internal fun BluetoothSession.closeReadIfDismissed(state: PodsUiState): Boolean {
    if (target == null || target != state.deviceAddress || !state.links.caseDismissed) return false
    reads.close()
    return true
}

/** Validate the current target before spending a signal. Display hints cannot authorize publication. */
internal fun BluetoothSession.takeReadyRead(
    address: String,
    state: PodsUiState,
    now: Long,
    eligible: Boolean,
    busy: Boolean,
): ReadIntent? {
    if (!eligible || suppressed || busy || target != address || state.deviceAddress != address ||
        state.previewDemoMode || state.links.caseDismissed || state.aacpConnected
    ) return null
    if (!reads.consume(now)) return null
    return if (state.links.lidKnown && state.bleLidOpen) ReadIntent.OPEN else ReadIntent.SILENT
}
