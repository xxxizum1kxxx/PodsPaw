package com.podspaw.service

import com.podspaw.data.BudPosition
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.BluetoothSession

/** Bind the button to what was actually rendered. Even a failed probe can leave a named pair on screen. */
internal data class ReconnectTarget(val address: String?, val sessionId: Long) {
    constructor(displayed: PodsUiState) : this(displayed.deviceAddress, displayed.links.sessionId)

    fun matches(state: PodsUiState, selected: String? = null): Boolean =
        address == state.deviceAddress && sessionId == state.links.sessionId &&
            (if (address == null) sessionId == 0L else address.isNotBlank()) &&
            (selected == null || selected == address) && !state.previewDemoMode && !state.isConnected &&
            !state.links.requestingMusic && !state.links.caseDismissed && state.links.position != BudPosition.INSIDE

    /** No fallback to a different preferred device when the displayed pair is no longer available. */
    fun <T> resolve(byAddress: (String) -> T?, unbound: () -> T?): T? =
        if (address != null) byAddress(address) else unbound()
}

internal data class ReconnectRequest(val target: ReconnectTarget, val pressedAt: Long) {
    fun current(session: BluetoothSession, state: PodsUiState, now: Long): Boolean =
        target.matches(state, session.target) && session.acceptsButton(pressedAt, now)
}

/** A button can retry audio over an existing reader. That reader need not repeat its position. */
internal fun BluetoothSession.beginFromButton(
    address: String, activeReader: String?, state: PodsUiState, pressedAt: Long,
) {
    val alreadyOutside = !suppressed && target == address && activeReader == address &&
        state.deviceAddress == address && state.aacpConnected && !state.previewDemoMode &&
        state.links.position == BudPosition.OUTSIDE && !state.links.caseDismissed
    begin(address, pressedAt)
    if (alreadyOutside) onPosition(out = true, bothInside = false)
}
