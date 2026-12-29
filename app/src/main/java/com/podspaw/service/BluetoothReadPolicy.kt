package com.podspaw.service

import android.bluetooth.BluetoothProfile
import com.podspaw.data.BluetoothLinks
import com.podspaw.data.DisconnectReason
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.BleProximityStatus
import com.podspaw.protocol.BluetoothSession
import com.podspaw.protocol.atDelivery

internal enum class ReadIntent { SILENT, OPEN }

/** Android may have stalled while checking the paired device. Only consume the
 * opening after that check. A report that aged out of the live window can still
 * supply a foreground battery sample, subject to the ordinary late-read limit. */
internal fun BluetoothSession.afterPairingLookup(
    scan: BleProximityStatus, ticket: Long, now: Long, state: PodsUiState, visible: Boolean,
): BleProximityStatus? {
    val sample = scan.sampleMs ?: return null
    if (state.previewDemoMode || !isCurrentSample(ticket, sample) || target != null && target != scan.address) return null
    val status = scan.atDelivery(now) ?: return null
    if (status.delayed) {
        if (state.caseClosedFor(status.address) ||
            !acceptHint(status.address, ticket, sample, visible, state.aacpConnected)
        ) return null
    } else if (suppressed) {
        if (!observeWhileSuppressed(status) || !observeLid(status.lidOpen)) return null
        invalidate()
    }
    return status
}

/** Compare a passive query with the links from before its result was applied. A newly
 * observed system connection can still recover a reader, even after scans went unanswered. */
internal fun BluetoothSession.mayRefreshRead(
    address: String, previous: BluetoothLinks, now: Long, profile: Int? = null,
): Boolean {
    if (suppressed || target != null && target != address) return false
    return profile == BluetoothProfile.A2DP && !previous.music ||
        profile == BluetoothProfile.HEADSET && !previous.calls || reads.allowsRefresh(now)
}

internal fun BluetoothSession.dropClassicLink(address: String, now: Long, automatic: Boolean) {
    markDisconnected(now)
    val state = PodsRepository.state.value
    val links = state.links
    val sameBurst = automatic && address == state.deviceAddress && !state.previewDemoMode &&
        !state.aacpConnected && !links.music && !links.calls && !links.caseDismissed &&
        keepFailedProbe(address, now)
    if (!sameBurst && !suppressed) invalidate()
    // A failed classic connection cannot invalidate a separate, still live scan.
    // A longer gap keeps only the retry limit until the next burst or idle release.
    if (sameBurst && links.discovered && reads.hasRecentSignal(now)) {
        PodsRepository.finishReading(address, failed = state.disconnectReason == DisconnectReason.CONNECTION_FAILED)
        PodsRepository.updateLinks {
            BluetoothLinks(
                sessionId = System.nanoTime(), discovered = true,
                lidKnown = it.lidKnown, caseOpenHint = it.caseOpenHint, musicReleased = musicReleased,
            )
        }
    } else {
        // Manual stop already cleared the readings. The scanner may have confirmed
        // a new closure while Android was still releasing this same device.
        val closedAfterStop = automatic && target == address && state.idleCaseAddress == address
        PodsRepository.onDisconnected(keepCaseHistory = !suppressed || closedAfterStop)
        if (sameBurst) PodsRepository.updateLinks { it.copy(sessionId = System.nanoTime()) }
    }
}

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
        state.previewDemoMode || state.caseClosed || state.aacpConnected
    ) return null
    if (!reads.consume(now)) return null
    return if (state.links.lidKnown && state.bleLidOpen) ReadIntent.OPEN else ReadIntent.SILENT
}
