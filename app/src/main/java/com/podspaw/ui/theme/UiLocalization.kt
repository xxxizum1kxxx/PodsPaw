package com.podspaw.ui.theme

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.podspaw.R
import com.podspaw.audio.engine.EqBackendStatus
import com.podspaw.audio.eq.FilterType
import com.podspaw.audio.eq.TargetCurve
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.RomCompatibilityReason

fun formatBatterySummary(
    context: Context,
    left: BatteryReading,
    right: BatteryReading,
    case: BatteryReading,
): String = buildList {
    if (left.isAvailable) add("${context.getString(R.string.battery_left_short)} ${left.level}%")
    if (right.isAvailable) add("${context.getString(R.string.battery_right_short)} ${right.level}%")
    if (case.isAvailable) add("${context.getString(R.string.battery_case_short)} ${case.level}%")
}.joinToString("  ")

fun PodsUiState.localizedBatterySummary(context: Context): String =
    formatBatterySummary(context, leftBattery, rightBattery, caseBattery)

@Composable
fun PodsUiState.localizedBatterySummary(): String =
    formatBatterySummary(
        leftLabel = stringResource(R.string.battery_left_short),
        rightLabel = stringResource(R.string.battery_right_short),
        caseLabel = stringResource(R.string.battery_case_short),
    )

@StringRes
fun RomCompatibilityReason.labelRes(): Int = when (this) {
    RomCompatibilityReason.ANDROID_17_NATIVE -> R.string.rom_compat_android_17
    RomCompatibilityReason.PIXEL_ANDROID_16_QPR3 -> R.string.rom_compat_pixel_16_qpr3
    RomCompatibilityReason.COLOROS_OXYGENOS_16 -> R.string.rom_compat_coloros_16
    RomCompatibilityReason.REQUIRES_XPOSED_HOOK -> R.string.rom_compat_requires_xposed
}

@Composable
fun RomCompatibilityReason.localizedString(): String = stringResource(labelRes())

@StringRes
fun EqBackendStatus.labelRes(): Int = when (this) {
    EqBackendStatus.DISABLED -> R.string.eq_status_disabled
    EqBackendStatus.YIELDED_CALL -> R.string.eq_status_yielded_call
    EqBackendStatus.BYPASSED -> R.string.eq_status_bypassed
    EqBackendStatus.STANDBY -> R.string.eq_status_standby
    EqBackendStatus.STANDBY_OTHER_OUTPUT -> R.string.eq_status_standby_other_output
    EqBackendStatus.WAITING_FOR_PLAYER -> R.string.eq_status_waiting_player
    EqBackendStatus.ACTIVE_DYNAMICS_PROCESSING -> R.string.eq_status_active_dp
    EqBackendStatus.ACTIVE_EQUALIZER_FALLBACK -> R.string.eq_status_active_fallback
    EqBackendStatus.ACTIVE_GENERIC -> R.string.eq_status_active
    EqBackendStatus.READY -> R.string.eq_ready
}

@Composable
fun EqBackendStatus.localizedString(): String = stringResource(labelRes())

@StringRes
fun TargetCurve.displayNameRes(): Int = when (this) {
    TargetCurve.JM1_TILT -> R.string.eq_curve_jm1_tilt
    TargetCurve.JM1_NEUTRAL -> R.string.eq_curve_jm1_neutral
    TargetCurve.HARMAN_2019 -> R.string.eq_curve_harman_2019
    TargetCurve.REFERENCE_FLAT -> R.string.eq_curve_reference_flat
    TargetCurve.WARM_VOCAL -> R.string.eq_curve_warm_vocal
    TargetCurve.SMOOTH_TREBLE -> R.string.eq_curve_smooth_treble
    TargetCurve.CUSTOM -> R.string.eq_curve_custom
}

@StringRes
fun TargetCurve.shortNameRes(): Int = when (this) {
    TargetCurve.JM1_TILT -> R.string.eq_curve_jm1_tilt_short
    TargetCurve.JM1_NEUTRAL -> R.string.eq_curve_jm1_neutral_short
    TargetCurve.HARMAN_2019 -> R.string.eq_curve_harman_2019_short
    TargetCurve.REFERENCE_FLAT -> R.string.eq_curve_reference_flat_short
    TargetCurve.WARM_VOCAL -> R.string.eq_curve_warm_vocal_short
    TargetCurve.SMOOTH_TREBLE -> R.string.eq_curve_smooth_treble_short
    TargetCurve.CUSTOM -> R.string.eq_curve_custom_short
}

@Composable
fun TargetCurve.localizedDisplayName(): String = stringResource(displayNameRes())

fun TargetCurve.localizedShortName(context: Context): String = context.getString(shortNameRes())

@StringRes
fun FilterType.labelRes(): Int = when (this) {
    FilterType.PEAKING -> R.string.eq_filter_peaking
    FilterType.LOW_SHELF -> R.string.eq_filter_low_shelf
    FilterType.HIGH_SHELF -> R.string.eq_filter_high_shelf
}

@Composable
fun FilterType.localizedLabel(): String = stringResource(labelRes())
