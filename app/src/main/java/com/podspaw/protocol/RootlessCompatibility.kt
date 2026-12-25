package com.podspaw.protocol

import android.os.Build

data class DeviceCompatibilityReport(
    val rootlessSupported: Boolean,
    val reason: String,
    val hiddenApiExempted: Boolean,
    val xposedActive: Boolean,
    val vendorIdHookActive: Boolean,
)

/**
 * Checks whether the current Android ROM includes Google's/OEM's Fluoride L2CAP fix
 * (ColorOS/OxygenOS/realme UI 16+, Pixel Android 16 QPR3 CP1A*, Android 17+).
 */
object RootlessCompatibility {
    fun evaluate(
        hiddenApiExempted: Boolean = ClassicL2capSocketFactory.hiddenApiExempted,
        xposedActive: Boolean = XposedState.active,
        vendorIdHookActive: Boolean = XposedState.vendorIdHookEnabled,
        manufacturer: String = Build.MANUFACTURER,
        sdkInt: Int = Build.VERSION.SDK_INT,
        buildId: String = Build.ID,
    ): DeviceCompatibilityReport {
        val m = manufacturer.lowercase()
        val (supported, reason) = when {
            sdkInt >= 37 -> true to "Android 17+ native L2CAP"
            m == "google" && sdkInt == 36 && buildId.startsWith("CP1A") -> true to "Pixel Android 16 QPR3"
            m in setOf("oneplus", "oppo", "realme") && sdkInt >= 36 -> true to "ColorOS / OxygenOS 16+"
            else -> false to "Requires LSPosed / Vector hook"
        }
        return DeviceCompatibilityReport(
            rootlessSupported = supported,
            reason = reason,
            hiddenApiExempted = hiddenApiExempted,
            xposedActive = xposedActive,
            vendorIdHookActive = vendorIdHookActive,
        )
    }
}

object XposedState {
    @Volatile var active: Boolean = false
    @Volatile var vendorIdHookEnabled: Boolean = false
}
