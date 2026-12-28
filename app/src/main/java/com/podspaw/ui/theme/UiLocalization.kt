package com.podspaw.ui.theme

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.podspaw.R
import com.podspaw.audio.eq.AutoEqProfile
import com.podspaw.audio.eq.FilterType
import com.podspaw.audio.eq.TargetCurve
import com.podspaw.data.AncRestriction
import com.podspaw.data.ListeningIssue
import com.podspaw.data.PodsUiState
import com.podspaw.data.visibleMode
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.RomCompatibilityReason

@get:StringRes
internal val PodsUiState.modeStatusLabel: Int?
    get() = when {
        listeningSync.pendingMode != null -> R.string.listening_switching
        listeningSync.modeIssue == ListeningIssue.CHECKING -> R.string.listening_syncing
        listeningSync.modeIssue == ListeningIssue.FAILED -> R.string.listening_failed
        listeningSync.modeIssue == ListeningIssue.UNCONFIRMED || visibleMode == null -> R.string.listening_no_reply
        else -> null
    }

@get:StringRes
internal val AncRestriction.explanation: Int
    get() = when (this) {
        AncRestriction.WEAR_REQUIRED -> R.string.anc_wear_required
        AncRestriction.ONE_BUD_DISABLED -> R.string.anc_one_bud_disabled
        AncRestriction.CHECKING -> R.string.anc_checking
    }

@get:StringRes
val PodsUiState.connectionLabel: Int
    get() = when {
        previewDemoMode -> R.string.status_demo
        isConnected -> R.string.status_connected
        links.caseDismissed -> R.string.status_case_closed
        caseStandbyUntil != null -> R.string.status_case_standby
        proximityOnly -> if (links.caseOpenHint) R.string.status_case_open else R.string.status_nearby
        dataOnly && links.position != com.podspaw.data.BudPosition.OUTSIDE -> R.string.status_data_ready
        links.music -> R.string.status_audio_ready
        links.requestingMusic -> R.string.status_connecting
        links.musicUnavailable -> R.string.status_audio_failed
        aacpConnected -> R.string.status_data_ready
        links.calls -> R.string.status_calls_ready
        connectionState == com.podspaw.data.ConnectionState.CONNECTING -> R.string.status_connecting
        else -> R.string.status_disconnected
    }

@get:StringRes
val PodsUiState.audioControlHint: Int?
    get() = when {
        links.caseDismissed -> R.string.open_case_for_battery
        caseStandbyUntil != null || proximityOnly -> R.string.take_out_for_audio
        !dataOnly -> null
        !links.music -> R.string.controls_after_audio
        else -> R.string.take_out_for_audio
    }

fun formatBatterySummary(
    context: Context,
    left: BatteryReading,
    right: BatteryReading,
    case: BatteryReading,
): String = buildList {
    if (left.isAvailable) add("${context.getString(R.string.battery_left_short)} ${left.percentage}")
    if (right.isAvailable) add("${context.getString(R.string.battery_right_short)} ${right.percentage}")
    if (case.isAvailable && !case.historical) add("${context.getString(R.string.battery_case_short)} ${case.percentage}")
}.joinToString("  ")

fun PodsUiState.localizedBatterySummary(context: Context): String =
    formatBatterySummary(context, displayLeftBattery, displayRightBattery, displayCaseBattery)

@Composable
fun PodsUiState.localizedBatterySummary(): androidx.compose.ui.text.AnnotatedString {
    val leftBattery = displayLeftBattery
    val rightBattery = displayRightBattery
    val caseBattery = displayCaseBattery
    val left = stringResource(R.string.battery_left_short)
    val right = stringResource(R.string.battery_right_short)
    val box = stringResource(R.string.battery_case_short)
    val muted = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.68f)
    return androidx.compose.ui.text.buildAnnotatedString {
        if (leftBattery.isAvailable) append("$left ${leftBattery.percentage}")
        if (rightBattery.isAvailable) {
            if (length > 0) append("  ")
            append("$right ${rightBattery.percentage}")
        }
        if (length > 0 || caseBattery.isAvailable) {
            if (length > 0) append("  ")
            if (caseBattery.historical) pushStyle(androidx.compose.ui.text.SpanStyle(color = muted))
            append("$box ${caseBattery.percentage}")
            if (caseBattery.historical) pop()
        }
    }
}

@StringRes
fun RomCompatibilityReason.labelRes(): Int = when (this) {
    RomCompatibilityReason.ANDROID_17_NATIVE -> R.string.rom_compat_android_17
    RomCompatibilityReason.PIXEL_ANDROID_16_QPR3 -> R.string.rom_compat_pixel_16_qpr3
    RomCompatibilityReason.COLOROS_OXYGENOS_16 -> R.string.rom_compat_coloros_16
    RomCompatibilityReason.UNSUPPORTED_ROM -> R.string.rom_compat_unsupported
}

@Composable
fun RomCompatibilityReason.localizedString(): String = stringResource(labelRes())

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

@StringRes
fun TargetCurve.simpleNameRes(): Int = when (this) {
    TargetCurve.JM1_TILT -> R.string.eq_preset_balanced
    TargetCurve.JM1_NEUTRAL -> R.string.eq_preset_neutral
    TargetCurve.HARMAN_2019 -> R.string.eq_preset_harman
    TargetCurve.REFERENCE_FLAT -> R.string.eq_preset_flat
    TargetCurve.WARM_VOCAL -> R.string.eq_preset_warm
    TargetCurve.SMOOTH_TREBLE -> R.string.eq_preset_smooth
    TargetCurve.CUSTOM -> R.string.eq_preset_custom
}

@Composable
fun TargetCurve.localizedDisplayName(): String = stringResource(displayNameRes())

@Composable
fun TargetCurve.localizedSimpleName(): String = stringResource(simpleNameRes())

fun TargetCurve.localizedSimpleName(context: Context): String = context.getString(simpleNameRes())

fun TargetCurve.localizedShortName(context: Context): String = context.getString(shortNameRes())

@Composable
fun AutoEqProfile.localizedFriendlyName(): String =
    if (isBuiltIn) {
        targetCurve.localizedSimpleName()
    } else {
        name.ifBlank { targetCurve.localizedSimpleName() }
    }

fun AutoEqProfile.localizedFriendlyName(context: Context): String =
    if (isBuiltIn) {
        targetCurve.localizedSimpleName(context)
    } else {
        name.ifBlank { targetCurve.localizedSimpleName(context) }
    }

@StringRes
fun FilterType.labelRes(): Int = when (this) {
    FilterType.PEAKING -> R.string.eq_filter_peaking
    FilterType.LOW_SHELF -> R.string.eq_filter_low_shelf
    FilterType.HIGH_SHELF -> R.string.eq_filter_high_shelf
}

@Composable
fun FilterType.localizedLabel(): String = stringResource(labelRes())
