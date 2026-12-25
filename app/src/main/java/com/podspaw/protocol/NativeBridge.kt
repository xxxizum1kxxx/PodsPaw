package com.podspaw.protocol

import com.podspaw.data.DiagnosticsLog

/**
 * Optional JNI bridge to LibrePods's L2CAP/FCR hook native library.
 * Fails gracefully on devices without root/Xposed or when native lib isn't loaded.
 */
object NativeBridge {
    private val loaded: Boolean = try {
        System.loadLibrary("l2c_fcr_hook")
        true
    } catch (t: Throwable) {
        DiagnosticsLog.log("NativeBridge", "Native hook library not loaded: ${t.message}")
        false
    }

    val isAvailable: Boolean get() = loaded

    @JvmStatic
    external fun setSdpHook(enable: Boolean): Int

    fun trySetSdpHook(enable: Boolean): Boolean {
        if (!loaded) return false
        return try {
            setSdpHook(enable) == 0
        } catch (t: Throwable) {
            DiagnosticsLog.log("NativeBridge", "setSdpHook failed: ${t.message}")
            false
        }
    }
}
