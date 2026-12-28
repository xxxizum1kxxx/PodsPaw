package com.podspaw.service

/** How Android starts the service and whether the user opened a screen are independent facts. */
internal data class ServiceStart(val fromBackground: Boolean, val promote: Boolean) {
    fun fallback(): ServiceStart = copy(promote = false)

    fun mayProbeOnReturn(visible: Boolean): Boolean = !fromBackground && !promote && visible

    fun mayInitialize(foreground: Boolean, widget: Boolean, demo: Boolean, automatic: Boolean, button: Boolean) =
        (!promote || foreground) && !widget && !demo && (automatic || button)

    companion object {
        fun forCheck(background: Boolean, visible: Boolean): ServiceStart =
            ServiceStart(fromBackground = background || !visible, promote = !visible)
    }
}
