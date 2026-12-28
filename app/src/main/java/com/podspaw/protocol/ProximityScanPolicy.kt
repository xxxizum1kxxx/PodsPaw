package com.podspaw.protocol

import android.os.Build

/**
 * Listen for the advertisement itself. The complete proximity payload already fits there.
 * Active scanning can hold it while waiting for a scan response that never arrives.
 */
internal object ProximityScanType {
    // Public ScanSettings.SCAN_TYPE_PASSIVE and Builder.setScanType(int) arrived in 36.1.
    // compileSdk is 36.0, so resolve the public setter only on platforms that provide it.
    private const val PASSIVE = 1

    fun requestPassive(builder: Any, sdkFull: Int): Boolean {
        if (sdkFull <= Build.VERSION_CODES_FULL.BAKLAVA) return false
        return try {
            builder.javaClass.getMethod("setScanType", Integer.TYPE).invoke(builder, PASSIVE)
            true
        } catch (_: ReflectiveOperationException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}

/** One bounded high-duty window per foreground visit. Visibility churn must not restart scans. */
internal class ProximityScanWindow {
    private var visible = false
    private var nextAllowedMs = 0L
    private var untilMs = 0L

    fun visibilityChanged(foreground: Boolean, now: Long) {
        if (visible == foreground) return
        visible = foreground
        if (!visible) {
            untilMs = 0L
        } else if (now >= nextAllowedMs) {
            untilMs = now + BURST_MS
            nextAllowedMs = now + COOLDOWN_MS
        }
    }

    fun remainingMs(now: Long): Long = (untilMs - now).coerceAtLeast(0L)

    private companion object {
        const val BURST_MS = 60_000L
        const val COOLDOWN_MS = 35_000L
    }
}
