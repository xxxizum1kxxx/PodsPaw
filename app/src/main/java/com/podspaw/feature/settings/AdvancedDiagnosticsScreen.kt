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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.podspaw.BuildConfig
import com.podspaw.R
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.feature.controls.SubPageHeader
import com.podspaw.feature.controls.SwitchCardRow
import com.podspaw.feature.dashboard.SectionLabel
import com.podspaw.protocol.RootlessCompatibility
import com.podspaw.ui.components.WidthClass
import com.podspaw.ui.components.isShortWindow
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.components.rememberToast
import com.podspaw.ui.components.seam.seamText
import com.podspaw.ui.components.seam.seamViewport
import com.podspaw.ui.components.widthClass
import com.podspaw.ui.shell.LocalPreviewPodsState
import com.podspaw.ui.shell.rememberPodsSlice
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.rememberRichHaptics

@Immutable
internal data class ConnectionHealthSlice(
    val rootlessSupported: Boolean,
    val hiddenApiExempted: Boolean,
    val xposedActive: Boolean,
)

internal fun PodsUiState.toConnectionHealthSlice(): ConnectionHealthSlice = ConnectionHealthSlice(
    rootlessSupported = rootlessSupported,
    hiddenApiExempted = hiddenApiExempted,
    xposedActive = xposedActive,
)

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
            SubPageHeader(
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
                SubPageHeader(
                    title = stringResource(R.string.settings_advanced_diagnostics),
                    onBack = onBack,
                )
            }
            item { CompatibilityAndPreviewSection(shortWindow = false) }
            item { DiagnosticsConsoleSection() }
        }
    }
}

@Composable
private fun CompatibilityAndPreviewSection(shortWindow: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 20.dp)) {
        CompatibilityHealthCard()
        PreviewDemoToggleRow()
    }
}

@Composable
private fun CompatibilityHealthCard() {
    val health = rememberPodsSlice(PodsUiState::toConnectionHealthSlice)
    val compat = remember(health.rootlessSupported, health.hiddenApiExempted, health.xposedActive) {
        RootlessCompatibility.evaluate()
    }
    val activeLabel = stringResource(R.string.health_active)
    val blockedLabel = stringResource(R.string.health_blocked)
    val standbyLabel = stringResource(R.string.health_standby)
    val hiddenOk = health.hiddenApiExempted || compat.hiddenApiExempted
    val xposedOk = health.xposedActive || compat.xposedActive

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(stringResource(R.string.settings_connection))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = ContinuousRoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(modifier = Modifier.padding(16.dp).seamText(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HealthRow(
                    label = stringResource(R.string.health_rom),
                    value = compat.reason,
                    ok = health.rootlessSupported || compat.rootlessSupported,
                )
                HealthRow(
                    label = stringResource(R.string.health_hidden_api),
                    value = if (hiddenOk) activeLabel else blockedLabel,
                    ok = hiddenOk,
                )
                HealthRow(
                    label = stringResource(R.string.health_xposed),
                    value = if (xposedOk) activeLabel else standbyLabel,
                    ok = xposedOk,
                )
            }
        }
    }
}

@Composable
private fun PreviewDemoToggleRow() {
    val previewDemoMode = rememberPodsSlice { it.previewDemoMode }
    SwitchCardRow(
        title = stringResource(R.string.action_preview_demo),
        subtitle = stringResource(R.string.settings_preview_mode_sub),
        checked = previewDemoMode,
        onChange = { enabled ->
            if (enabled != previewDemoMode) {
                PodsRepository.toggleDemoPreview()
            }
        },
    )
}

@Composable
private fun DiagnosticsConsoleSection() {
    val context = LocalContext.current
    val toast = rememberToast()
    val richHaptics = rememberRichHaptics()
    val haptics = LocalHapticFeedback.current
    val copiedLabel = stringResource(R.string.eq_copied)
    val clearedLabel = stringResource(R.string.settings_logs_cleared)
    val previewState = LocalPreviewPodsState.current
    val logLines by DiagnosticsLog.lines.collectAsState()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(stringResource(R.string.settings_diagnostics))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = ContinuousRoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val preview = if (previewState != null) {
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
                    FilledTonalButton(
                        colors = tonalColors,
                        onClick = {
                            val isConnected = (previewState ?: PodsRepository.state.value).isConnected
                            val dumpHeader = "PodsPaw ${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_HASH}) Connected=$isConnected"
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            cm?.setPrimaryClip(ClipData.newPlainText("PodsPaw Diagnostics", DiagnosticsLog.dumpText(dumpHeader)))
                            richHaptics.liftOff()
                            toast(copiedLabel)
                        },
                    ) { Text(stringResource(R.string.settings_copy_diag)) }
                    FilledTonalButton(
                        colors = tonalColors,
                        onClick = {
                            val isConnected = (previewState ?: PodsRepository.state.value).isConnected
                            val dumpHeader = "PodsPaw ${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_HASH}) Connected=$isConnected"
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

@Composable
private fun HealthRow(label: String, value: String, ok: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        Surface(
            shape = CircleShape,
            color = if (ok) scheme.primaryContainer else scheme.surfaceContainerHighest,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = if (ok) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}
