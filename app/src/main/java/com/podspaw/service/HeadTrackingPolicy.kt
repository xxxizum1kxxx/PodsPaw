package com.podspaw.service

import com.podspaw.data.PodsUiState
import com.podspaw.protocol.Capability
import com.podspaw.protocol.HeadGesture
import com.podspaw.protocol.HeadGestureWindow

/** Single owner of the tracking stream shared by the orientation screen, calls and gesture tests. */
internal class HeadTrackingPolicy(private val onGesture: (GestureWindow, HeadGesture) -> Unit = { _, _ -> }) {
    enum class Event { REFRESH, RINGING, CALL_ENDED, START_TEST, END_TEST, STOP }
    enum class Change { START, STOP, NONE }

    // Identity distinguishes a queued gesture from one captured in a later call on the same device.
    class GestureWindow(
        val forCall: Boolean,
        private val handler: (GestureWindow, HeadGesture) -> Unit,
    ) : HeadGestureWindow {
        override fun detected(gesture: HeadGesture) = handler(this, gesture)
    }

    @Volatile var window: GestureWindow? = null
        private set

    private var session = 0L
    private var address: String? = null
    private var running = false

    /** Called on the main thread. The reader may only capture the current [window]. */
    fun update(state: PodsUiState, event: Event, callPermission: Boolean): Change {
        val active = !state.previewDemoMode && state.aacpConnected &&
            state.links.sessionId != 0L && !state.deviceAddress.isNullOrBlank()
        if (!active || session != state.links.sessionId || address != state.deviceAddress) {
            // The old transport closes its own stream. Do not send its stop packet to a replacement.
            window = null
            running = false
            session = state.links.sessionId
            address = state.deviceAddress
            if (!active) return Change.NONE
        }

        val supported = Capability.HEAD_GESTURES in state.model.capabilities
        val ear = state.earDetection
        val worn = (ear.leftKnown && ear.leftInEar && !ear.leftInCase) ||
            (ear.rightKnown && ear.rightInEar && !ear.rightInCase)
        val eligible = supported && state.controls.headGesturesEnabled && worn && state.links.calls
        if (!eligible || (window?.forCall == true && !callPermission)) window = null

        when (event) {
            Event.RINGING -> if (eligible && callPermission && window == null) window = GestureWindow(true, onGesture)
            Event.CALL_ENDED -> if (window?.forCall == true) window = null
            Event.START_TEST -> if (eligible && window?.forCall != false) window = GestureWindow(false, onGesture)
            Event.END_TEST -> if (window?.forCall == false) window = null
            Event.STOP -> window = null
            Event.REFRESH -> Unit
        }

        val manual = supported && state.isConnected && state.controls.headTrackingEnabled
        val needed = event != Event.STOP && (manual || window != null)
        if (needed == running) return Change.NONE
        running = needed
        return if (running) Change.START else Change.STOP
    }
}
