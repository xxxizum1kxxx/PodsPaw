package com.podspaw.protocol

import com.podspaw.data.DiagnosticsLog

/**
 * Optional JNI bridge to LibrePods's L2CAP/FCR hook native library.
 *
 * Signature matches `Java_com_podspaw_protocol_NativeBridge_setSdpHook(JNIEnv*, jobject, jboolean)`
 * returning `void` in `l2c_fcr_hook.cpp` (NO `@JvmStatic` and `Unit` return type).
 *
 * When invoked from [com.podspaw.xposed.PodsXposedModule] inside `com.android.bluetooth`,
 * the native `.so` is loaded via `System.load(apkPath)` instead of `System.loadLibrary`, so pass
 * `alreadyLoaded = true` to [trySetSdpHook].
 */
object NativeBridge {
    @Volatile
    private var loaded: Boolean = false

    val isAvailable: Boolean
        get() {
            if (!loaded) ensureLibraryLoaded()
            return loaded
        }

    fun markLoadedExternally() {
        loaded = true
    }

    @Synchronized
    private fun ensureLibraryLoaded(): Boolean {
        if (loaded) return true
        return try {
            System.loadLibrary("l2c_fcr_hook")
            loaded = true
            true
        } catch (t: Throwable) {
            DiagnosticsLog.log("NativeBridge", "Native hook library not loaded: ${t.message}")
            false
        }
    }

    external fun setSdpHook(enable: Boolean)

    fun trySetSdpHook(enable: Boolean, alreadyLoaded: Boolean = false): Boolean {
        if (alreadyLoaded) {
            loaded = true
        } else if (!ensureLibraryLoaded()) {
            return false
        }
        return try {
            setSdpHook(enable)
            true
        } catch (t: Throwable) {
            DiagnosticsLog.log("NativeBridge", "setSdpHook failed: ${t.message}")
            false
        }
    }
}
