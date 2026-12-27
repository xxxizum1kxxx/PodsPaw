package com.podspaw.protocol

import android.os.Build

enum class RomCompatibilityReason {
    ANDROID_17_NATIVE,
    PIXEL_ANDROID_16_QPR3,
    COLOROS_OXYGENOS_16,
    UNSUPPORTED_ROM,
}

data class DeviceCompatibilityReport(
    val rootlessSupported: Boolean,
    val reason: RomCompatibilityReason,
    val hiddenApiExempted: Boolean,
)

/**
 * Checks whether the current Android ROM includes Google's/OEM's Fluoride L2CAP fix
 * (ColorOS/OxygenOS/realme UI 16+, Pixel Android 16 QPR3 CP1A*, Android 17+).
 */
object RootlessCompatibility {
    fun evaluate(
        hiddenApiExempted: Boolean = ClassicL2capSocketFactory.hiddenApiExempted,
        manufacturer: String = Build.MANUFACTURER,
        sdkInt: Int = Build.VERSION.SDK_INT,
        buildId: String = Build.ID,
    ): DeviceCompatibilityReport {
        val m = manufacturer.lowercase()
        val (supported, reason) = when {
            sdkInt >= 37 -> true to RomCompatibilityReason.ANDROID_17_NATIVE
            m == "google" && sdkInt == 36 && buildId.startsWith("CP1A") -> true to RomCompatibilityReason.PIXEL_ANDROID_16_QPR3
            m in setOf("oneplus", "oppo", "realme") && sdkInt >= 36 -> true to RomCompatibilityReason.COLOROS_OXYGENOS_16
            else -> false to RomCompatibilityReason.UNSUPPORTED_ROM
        }
        return DeviceCompatibilityReport(
            rootlessSupported = supported,
            reason = reason,
            hiddenApiExempted = hiddenApiExempted,
        )
    }
}
