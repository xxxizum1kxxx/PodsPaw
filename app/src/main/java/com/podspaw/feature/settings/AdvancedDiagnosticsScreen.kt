package com.podspaw.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.podspaw.BuildConfig
import com.podspaw.R
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.RootlessCompatibility
import com.podspaw.protocol.XposedState
import com.podspaw.ui.components.CalmSectionLabel
import com.podspaw.ui.components.CalmSubPageHeader
import com.podspaw.ui.components.GroupedActionRow
import com.podspaw.ui.components.GroupedRowGap
import com.podspaw.ui.components.GroupedSwitchRow
import com.podspaw.ui.components.WidthClass
import com.podspaw.ui.components.groupedRowShape
import com.podspaw.ui.components.isShortWindow
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.components.rememberToast
import com.podspaw.ui.components.seam.seamViewport
import com.podspaw.ui.components.widthClass
import com.podspaw.ui.shell.LocalPreviewPodsState
import com.podspaw.ui.shell.rememberPodsSlice
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.localizedString
import com.podspaw.ui.theme.rememberRichHaptics

@Composable
fun AdvancedDiagnosticsScreen(onBack: () -> Unit) {
    val wc = widthClass()
    val shortWindow = isShortWindow()
    val leftState = rememberLazyListState()
    val rightState = rememberLazyListState()
    val singleState = rememberLazyListState()

    if (wc == WidthClass.Expanded || shortWindow) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = if (shortWindow) 16.dp else 24.dp),
        ) {
            CalmSubPageHeader(
                title = stringResource(R.string.settings_advanced_diagnostics),
                onBack = onBack,
            )
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 24.dp),
            ) {
                LazyColumn(
                    state = leftState,
                    modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(leftState),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item { CompatibilityAndPreviewSection(shortWindow = shortWindow) }
                }
                LazyColumn(
                    state = rightState,
                    modifier = Modifier.weight(1.05f).fillMaxHeight().seamViewport(rightState),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item { DiagnosticsConsoleSection() }
                }
            }
        }
    } else {
        LazyColumn(
            state = singleState,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .readingWidth(max = 760.dp)
                .seamViewport(singleState, underStatusBar = true),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item {
                CalmSubPageHeader(
                    title = stringResource(R.string.settings_advanced_diagnostics),
                    onBack = onBack,
                )
            }
            item { CompatibilityAndPreviewSection(shortWindow = shortWindow) }
            item { DiagnosticsConsoleSection() }
        }
    }
}

@Composable
private fun CompatibilityAndPreviewSection(shortWindow: Boolean) {
    val health = rememberPodsSlice(PodsUiState::toConnectionHealthSlice)
    val compat = remember(health.rootlessSupported, health.hiddenApiExempted, health.xposedActive) {
        RootlessCompatibility.evaluate()
    }
    val activeLabel = stringResource(R.string.health_active)
    val blockedLabel = stringResource(R.string.health_blocked)
    val standbyLabel = stringResource(R.string.health_standby)
    val hiddenOk = health.hiddenApiExempted || compat.hiddenApiExempted
    val xposedOk = health.xposedActive || compat.xposedActive

    Column(verticalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 20.dp)) {
        Column {
            CalmSectionLabel(stringResource(R.string.settings_compatibility))
            Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
                GroupedActionRow(
                    title = stringResource(R.string.health_rom),
                    value = compat.reason.localizedString(),
                    shape = groupedRowShape(0, 4),
                )
                GroupedActionRow(
                    title = stringResource(R.string.health_hidden_api),
                    value = if (hiddenOk) activeLabel else blockedLabel,
                    shape = groupedRowShape(1, 4),
                )
                GroupedActionRow(
                    title = stringResource(R.string.health_xposed),
                    value = if (xposedOk) activeLabel else standbyLabel,
                    shape = groupedRowShape(2, 4),
                )
                GroupedSwitchRow(
                    title = stringResource(R.string.settings_vendor_id_hook),
                    subtitle = stringResource(
                        if (xposedOk) R.string.settings_vendor_id_hook_sub else R.string.settings_vendor_id_hook_needs_xposed,
                    ),
                    checked = health.vendorIdHookEnabled,
                    enabled = xposedOk,
                    onCheckedChange = { enabled -> XposedState.setVendorIdHook(enabled) },
                    shape = groupedRowShape(3, 4),
                )
            }
        }

        Column {
            CalmSectionLabel(stringResource(R.string.settings_testing))
            GroupedSwitchRow(
                title = stringResource(R.string.action_preview_demo),
                subtitle = stringResource(R.string.settings_preview_mode_sub),
                checked = health.previewDemoMode,
                onCheckedChange = { enabled ->
                    if (enabled != health.previewDemoMode) {
                        PodsRepository.toggleDemoPreview()
                    }
                },
                shape = groupedRowShape(0, 1),
            )
        }
    }
}

@Composable
private fun DiagnosticsConsoleSection() {
    val context = LocalContext.current
    val toast = rememberToast()
    val richHaptics = rememberRichHaptics()
    val haptics = LocalHapticFeedback.current
    val logLines by DiagnosticsLog.lines.collectAsState()
    val isConnected = rememberPodsSlice { it.isConnected }
    val copiedLabel = stringResource(R.string.eq_copied)
    val clearedLabel = stringResource(R.string.settings_logs_cleared)

    Column {
        CalmSectionLabel(stringResource(R.string.settings_diagnostics))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = ContinuousRoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val preview = if (LocalPreviewPodsState.current != null) {
                    listOf(
                        "03:12:04 [Pods] Connected: AirPods Pro 2 (A3047)",
                        "03:12:05 [AACP] Handshake + EQ capability ok",
                        "03:12:05 [ATT] Transparency 104B read ok",
                        "03:12:06 [AutoEq] mode=GLOBAL profile=pro2_jm1_tilt active",
                    ).joinToString("\n")
                } else {
                    logLines.takeLast(6).joinToString("\n")
                        .ifBlank { stringResource(R.string.settings_logs_empty) }
                }
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val tonalColors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val dumpHeader = "PodsPaw ${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_HASH}) Connected=$isConnected"
                    FilledTonalButton(
                        colors = tonalColors,
                        onClick = {
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            cm?.setPrimaryClip(ClipData.newPlainText("PodsPaw Diagnostics", DiagnosticsLog.dumpText(dumpHeader)))
                            richHaptics.liftOff()
                            toast(copiedLabel)
                        },
                    ) { Text(stringResource(R.string.settings_copy_diag)) }
                    FilledTonalButton(
                        colors = tonalColors,
                        onClick = {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, DiagnosticsLog.dumpText(dumpHeader))
                            }
                            context.startActivity(Intent.createChooser(share, null))
                        },
                    ) { Text(stringResource(R.string.settings_share_diag)) }
                    TextButton(onClick = {
                        DiagnosticsLog.clear()
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        toast(clearedLabel)
                    }) {
                        Text(stringResource(R.string.settings_clear_logs))
                    }
                }
            }
        }
    }
}
