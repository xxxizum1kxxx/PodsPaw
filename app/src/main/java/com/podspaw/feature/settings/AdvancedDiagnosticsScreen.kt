package com.podspaw.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.symbols.YoinSymbols
import com.podspaw.BuildConfig
import com.podspaw.R
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.RootlessCompatibility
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
import com.podspaw.ui.theme.LocalPageBackdrop
import com.podspaw.ui.theme.cardBorderColor
import com.podspaw.ui.theme.cardContainerColor
import com.podspaw.ui.theme.localizedString
import com.podspaw.ui.theme.nestedControlContainerColor
import com.podspaw.ui.theme.podsIsDark
import com.podspaw.ui.theme.rememberRichHaptics
import com.podspaw.ui.theme.withTabularFigures

@Composable
fun AdvancedDiagnosticsScreen(onBack: () -> Unit) {
    val wc = widthClass()
    val shortWindow = isShortWindow()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val leftState = rememberLazyListState()
    val rightState = rememberLazyListState()
    val singleState = rememberLazyListState()

    if (wc == WidthClass.Expanded || shortWindow) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = if (shortWindow) 16.dp else 24.dp),
        ) {
            CalmSubPageHeader(
                title = stringResource(R.string.settings_advanced_diagnostics),
                onBack = onBack,
            )
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 24.dp),
            ) {
                LazyColumn(
                    state = leftState,
                    modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(leftState),
                    contentPadding = PaddingValues(top = 4.dp, bottom = navBottom + 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item { CompatibilityAndPreviewSection(shortWindow = shortWindow) }
                }
                LazyColumn(
                    state = rightState,
                    modifier = Modifier.weight(1.05f).fillMaxHeight().seamViewport(rightState),
                    contentPadding = PaddingValues(top = 4.dp, bottom = navBottom + 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item { DiagnosticsConsoleSection(shortWindow = shortWindow) }
                }
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .readingWidth(max = 760.dp)
                .statusBarsPadding(),
        ) {
            CalmSubPageHeader(
                title = stringResource(R.string.settings_advanced_diagnostics),
                onBack = onBack,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            LazyColumn(
                state = singleState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .seamViewport(singleState),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = navBottom + 28.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                item { CompatibilityAndPreviewSection(shortWindow = shortWindow) }
                item { DiagnosticsConsoleSection(shortWindow = shortWindow) }
            }
        }
    }
}

@Composable
private fun CompatibilityAndPreviewSection(shortWindow: Boolean) {
    val health = rememberPodsSlice(PodsUiState::toConnectionHealthSlice)
    val compat = remember(health.rootlessSupported, health.hiddenApiExempted) {
        RootlessCompatibility.evaluate()
    }
    val activeLabel = stringResource(R.string.health_active)
    val blockedLabel = stringResource(R.string.health_blocked)
    val hiddenOk = health.hiddenApiExempted || compat.hiddenApiExempted

    Column(verticalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 20.dp)) {
        Column {
            CalmSectionLabel(stringResource(R.string.settings_compatibility))
            Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
                GroupedActionRow(
                    title = stringResource(R.string.health_rom),
                    value = compat.reason.localizedString(),
                    shape = groupedRowShape(0, 2),
                )
                GroupedActionRow(
                    title = stringResource(R.string.health_hidden_api),
                    value = if (hiddenOk) activeLabel else blockedLabel,
                    shape = groupedRowShape(1, 2),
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

private val PreviewDiagnosticsLines = listOf(
    "[03:12:01] App: PodsPaw 1.0 (438fa49) rootless=true hiddenApi=true",
    "[03:12:02] BLE: Proximity scanner started",
    "[03:12:03] L2CAP: Created BR/EDR L2CAP socket (psm=0x1001)",
    "[03:12:04] AACP: Connected: AirPods Pro 3 (A3063)",
    "[03:12:04] AACP: Handshake + EQ capability ok",
    "[03:12:05] EqEngine: Verified 32-band DynamicsProcessing (session=0)",
    "[03:12:05] AutoEq: mode=GLOBAL profile=pro3_jm1_tilt active",
    "[03:12:06] MediaTracker: AudioPlaybackCallback registered",
    "[03:12:08] BLE: Battery L=92% R=89% C=68% exact=true",
    "[03:12:11] CA: Conversation awareness status=idle",
)

private val DiagLineRegex = Regex("""^(\[\d{2}:\d{2}:\d{2}])\s+([^:]+):\s*(.*)$""")

private fun formatDiagnosticLine(
    raw: String,
    timestampColor: Color,
    messageColor: Color,
    tagColorFor: (String) -> Color,
): AnnotatedString = buildAnnotatedString {
    val match = DiagLineRegex.matchEntire(raw)
    if (match == null) {
        withStyle(SpanStyle(color = messageColor)) { append(raw) }
        return@buildAnnotatedString
    }
    val (timestamp, tag, message) = match.destructured
    withStyle(SpanStyle(color = timestampColor)) {
        append(timestamp)
        append(' ')
    }
    withStyle(SpanStyle(color = tagColorFor(tag), fontWeight = FontWeight.SemiBold)) {
        append(tag)
        append(':')
    }
    if (message.isNotEmpty()) {
        withStyle(SpanStyle(color = messageColor)) {
            append(' ')
            append(message)
        }
    }
}

private fun Modifier.consoleScrollbar(
    state: LazyListState,
    thumbColor: Color,
): Modifier = drawWithContent {
    drawContent()
    val layoutInfo = state.layoutInfo
    val totalItems = layoutInfo.totalItemsCount
    val visibleItems = layoutInfo.visibleItemsInfo.size
    if (totalItems <= 0 || visibleItems <= 0 || (!state.canScrollForward && !state.canScrollBackward)) {
        return@drawWithContent
    }
    val trackPaddingVertical = 8.dp.toPx()
    val trackHeight = (size.height - trackPaddingVertical * 2f).coerceAtLeast(1f)
    val thumbWidth = 3.dp.toPx()
    val minThumbHeight = 28.dp.toPx()
    val thumbHeight = ((visibleItems.toFloat() / totalItems.toFloat()) * trackHeight)
        .coerceIn(minThumbHeight.coerceAtMost(trackHeight), trackHeight)
    val scrollableItems = (totalItems - visibleItems).coerceAtLeast(1)
    val progress = (state.firstVisibleItemIndex.toFloat() / scrollableItems.toFloat()).coerceIn(0f, 1f)
    val top = trackPaddingVertical + progress * (trackHeight - thumbHeight)
    val left = size.width - thumbWidth - 6.dp.toPx()
    drawRoundRect(
        color = thumbColor,
        topLeft = Offset(left, top),
        size = Size(thumbWidth, thumbHeight),
        cornerRadius = CornerRadius(thumbWidth / 2f, thumbWidth / 2f),
    )
}

@Composable
private fun DiagnosticsConsoleSection(shortWindow: Boolean) {
    val context = LocalContext.current
    val toast = rememberToast()
    val richHaptics = rememberRichHaptics()
    val haptics = LocalHapticFeedback.current
    val isPreview = LocalPreviewPodsState.current != null
    val logLines by DiagnosticsLog.lines.collectAsState()
    val loggingEnabled by AppSettings.diagnosticsLoggingEnabled.state.collectAsState()
    val isConnected = rememberPodsSlice { it.isConnected }
    val copiedLabel = stringResource(R.string.eq_copied)
    val clearedLabel = stringResource(R.string.settings_logs_cleared)
    val activeRecording = if (isPreview) true else loggingEnabled
    val displayLines = if (isPreview) PreviewDiagnosticsLines else logLines
    val consoleListState = rememberLazyListState()
    val consoleShape = remember { ContinuousRoundedCornerShape(16.dp) }

    val scheme = MaterialTheme.colorScheme
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    val timestampColor = scheme.onSurfaceVariant.copy(alpha = 0.68f)
    val messageColor = scheme.onSurface.copy(alpha = 0.90f)
    val errorColor = scheme.error
    val primaryColor = scheme.primary
    val tertiaryColor = scheme.tertiary
    val secondaryColor = scheme.onSurfaceVariant

    LaunchedEffect(displayLines.size) {
        if (displayLines.isEmpty()) return@LaunchedEffect
        val lastVisible = consoleListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        val nearBottom = lastVisible < 0 || lastVisible >= displayLines.lastIndex - 2
        if (nearBottom) {
            consoleListState.scrollToItem(displayLines.lastIndex)
        }
    }

    Column {
        CalmSectionLabel(stringResource(R.string.settings_diagnostics))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            GroupedSwitchRow(
                title = stringResource(R.string.settings_diag_logging_title),
                subtitle = stringResource(R.string.settings_diag_logging_sub),
                checked = activeRecording,
                onCheckedChange = { enabled ->
                    AppSettings.set(AppSettings.diagnosticsLoggingEnabled, enabled)
                    DiagnosticsLog.setEnabled(enabled)
                    if (enabled) {
                        DiagnosticsLog.log("Diagnostics", "Logging enabled")
                    }
                },
                shape = groupedRowShape(0, 2),
            )
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = groupedRowShape(1, 2),
                color = scheme.cardContainerColor(dark),
                border = if (dark) null else BorderStroke(0.75.dp, scheme.cardBorderColor(dark = false).copy(alpha = 0.7f)),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (activeRecording) scheme.primary else scheme.outlineVariant),
                            )
                            Text(
                                text = stringResource(
                                    if (activeRecording) R.string.settings_diag_recording
                                    else R.string.settings_diag_paused,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = if (activeRecording) scheme.onSurface else scheme.onSurfaceVariant,
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = scheme.nestedControlContainerColor(dark),
                        ) {
                            Text(
                                text = stringResource(R.string.settings_diag_line_count, displayLines.size),
                                style = MaterialTheme.typography.labelSmall.withTabularFigures(),
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            )
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (shortWindow) 180.dp else 240.dp),
                        shape = consoleShape,
                        color = if (dark) scheme.surfaceContainerLow else scheme.surfaceContainer,
                        border = BorderStroke(
                            0.75.dp,
                            scheme.cardBorderColor(dark).copy(alpha = if (dark) 0.65f else 0.75f),
                        ),
                    ) {
                        if (displayLines.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(16.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(
                                        if (activeRecording) R.string.settings_logs_empty
                                        else R.string.settings_logs_disabled_hint,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        } else {
                            LazyColumn(
                                state = consoleListState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .consoleScrollbar(
                                        state = consoleListState,
                                        thumbColor = scheme.onSurfaceVariant.copy(alpha = 0.36f),
                                    ),
                                contentPadding = PaddingValues(start = 12.dp, top = 10.dp, end = 16.dp, bottom = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                itemsIndexed(displayLines) { _, rawLine ->
                                    val formatted = remember(rawLine, timestampColor, messageColor, errorColor, primaryColor, tertiaryColor, secondaryColor) {
                                        formatDiagnosticLine(rawLine, timestampColor, messageColor) { tag ->
                                            when (tag) {
                                                "CRASH" -> errorColor
                                                "AACP", "L2CAP", "BLE", "Pods" -> primaryColor
                                                "AutoEq", "EqEngine" -> tertiaryColor
                                                else -> secondaryColor
                                            }
                                        }
                                    }
                                    Text(
                                        text = formatted,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp,
                                    )
                                }
                            }
                        }
                    }

                    val tonalColors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = scheme.primaryContainer,
                        contentColor = scheme.onPrimaryContainer,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val dumpHeader = "PodsPaw ${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_HASH}) Connected=$isConnected"
                        FilledTonalButton(
                            colors = tonalColors,
                            onClick = {
                                val cm = context.getSystemService(ClipboardManager::class.java)
                                cm?.setPrimaryClip(ClipData.newPlainText("PodsPaw Diagnostics", DiagnosticsLog.dumpText(dumpHeader)))
                                richHaptics.liftOff()
                                toast(copiedLabel)
                            },
                        ) {
                            Icon(YoinSymbols.Copy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.settings_copy_diag))
                        }
                        FilledTonalButton(
                            colors = tonalColors,
                            onClick = {
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, DiagnosticsLog.dumpText(dumpHeader))
                                }
                                context.startActivity(Intent.createChooser(share, null))
                            },
                        ) {
                            Icon(YoinSymbols.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.settings_share_diag))
                        }
                        TextButton(
                            enabled = isPreview || logLines.isNotEmpty(),
                            onClick = {
                                DiagnosticsLog.clear()
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                toast(clearedLabel)
                            },
                        ) {
                            Icon(YoinSymbols.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.settings_clear_logs))
                        }
                    }
                }
            }
        }
    }
}
