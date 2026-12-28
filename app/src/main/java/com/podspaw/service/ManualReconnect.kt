package com.podspaw.service

import com.podspaw.data.BudPosition
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.BluetoothSession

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
