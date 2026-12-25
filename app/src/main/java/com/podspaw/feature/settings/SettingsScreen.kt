package com.podspaw.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.podspaw.BuildConfig
import com.podspaw.R
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.PodsRepository
import com.podspaw.feature.controls.SegmentedSettingCard
import com.podspaw.feature.controls.SwitchCardRow
import com.podspaw.feature.dashboard.EntryRow
import com.podspaw.feature.dashboard.SectionLabel
import com.podspaw.protocol.RootlessCompatibility
import com.podspaw.ui.components.LocalBottomBarInset
import com.podspaw.ui.components.SheetInsets
import com.podspaw.ui.components.SideRailRight
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.components.rememberSheetProperties
import com.podspaw.ui.components.rememberToast
import com.podspaw.ui.components.seam.SeamTopPreference
import com.podspaw.ui.components.seam.SeamTopStyle
import com.podspaw.ui.components.seam.currentSeamTopStyle
import com.podspaw.ui.components.seam.seamViewport
import com.podspaw.ui.components.sheetBottomPadding
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.ThemeSettings
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onOpenOnboarding: () -> Unit) {
    val context = LocalContext.current
    val toast = rememberToast()
    val scope = rememberCoroutineScope()
    val bottomInset = LocalBottomBarInset.current
    val listState = rememberLazyListState()

    val themeMode by AppSettings.themeMode.state.collectAsState()
    val dynamicColor by AppSettings.dynamicColor.state.collectAsState()
    val seedColor by AppSettings.seedColor.state.collectAsState()
    val colorStyle by ThemeSettings.colorStyle.state.collectAsState()
    val ancAuraTint by AppSettings.ancAuraTint.state.collectAsState()
    val railRight by SideRailRight.state.collectAsState()
    val seamStyle = currentSeamTopStyle()

    val notifLive by AppSettings.liveNotificationEnabled.state.collectAsState()
    val notifActions by AppSettings.liveNotificationActions.state.collectAsState()
    val notifBattery by AppSettings.lowBatteryAlertEnabled.state.collectAsState()
    val notifStandby by AppSettings.silentStandbyMonitor.state.collectAsState()

    val autoConnect by AppSettings.autoConnectEnabled.state.collectAsState()
    val earPlayPause by AppSettings.earDetectionAutoPlayPause.state.collectAsState()
    val logLines by DiagnosticsLog.lines.collectAsState()
    val podsState by PodsRepository.state.collectAsState()

    var showLicenses by remember { mutableStateOf(false) }
    val copiedLabel = stringResource(R.string.eq_copied)

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .readingWidth(max = 760.dp)
            .seamViewport(listState, underStatusBar = true),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomInset + 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            Text(
                text = stringResource(R.string.tab_settings),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }

        // Appearance + Dual-Seed Swatches + Seam Style Picker
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.settings_appearance))
                SegmentedSettingCard(
                    title = stringResource(R.string.settings_theme_mode),
                    options = listOf(
                        stringResource(R.string.settings_theme_system),
                        stringResource(R.string.settings_theme_light),
                        stringResource(R.string.settings_theme_dark),
                    ),
                    selectedIndex = themeMode,
                    onSelect = { AppSettings.set(AppSettings.themeMode, it) },
                )
                SegmentedSettingCard(
                    title = stringResource(R.string.settings_color_style),
                    options = listOf(
                        stringResource(R.string.settings_style_expressive),
                        stringResource(R.string.settings_style_system),
                    ),
                    selectedIndex = colorStyle,
                    onSelect = { AppSettings.set(ThemeSettings.colorStyle, it) },
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ContinuousRoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = stringResource(R.string.settings_seed_palette),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(ThemeSettings.presetSeeds) { colorInt ->
                                val selected = seedColor == colorInt && !dynamicColor
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(Color(colorInt))
                                        .clickable {
                                            AppSettings.set(AppSettings.dynamicColor, false)
                                            AppSettings.set(AppSettings.seedColor, colorInt)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) {
                                        Icon(
                                            imageVector = YoinSymbols.Check,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                SegmentedSettingCard(
                    title = stringResource(R.string.settings_seam_style),
                    options = listOf(
                        stringResource(R.string.seam_tide),
                        stringResource(R.string.seam_dots),
                        stringResource(R.string.seam_cookie),
                    ),
                    selectedIndex = SeamTopStyle.entries.indexOf(seamStyle).coerceAtLeast(0),
                    onSelect = { idx -> SeamTopPreference.select(SeamTopStyle.entries[idx]) },
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SwitchCardRow(
                        title = stringResource(R.string.settings_dynamic_color),
                        checked = dynamicColor,
                        onChange = { AppSettings.set(AppSettings.dynamicColor, it) },
                    )
                    SwitchCardRow(
                        title = stringResource(R.string.settings_anc_aura),
                        checked = ancAuraTint,
                        onChange = { AppSettings.set(AppSettings.ancAuraTint, it) },
                    )
                    SwitchCardRow(
                        title = stringResource(R.string.settings_rail_right),
                        checked = railRight,
                        onChange = { AppSettings.set(SideRailRight, it) },
                    )
                }
            }
        }

        // Notifications
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.settings_notifications))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SwitchCardRow(
                        title = stringResource(R.string.settings_notif_live),
                        checked = notifLive,
                        onChange = { AppSettings.set(AppSettings.liveNotificationEnabled, it) },
                    )
                    SwitchCardRow(
                        title = stringResource(R.string.settings_notif_actions),
                        checked = notifActions,
                        onChange = { AppSettings.set(AppSettings.liveNotificationActions, it) },
                    )
                    SwitchCardRow(
                        title = stringResource(R.string.settings_notif_low_battery),
                        checked = notifBattery,
                        onChange = { AppSettings.set(AppSettings.lowBatteryAlertEnabled, it) },
                    )
                    SwitchCardRow(
                        title = stringResource(R.string.settings_notif_standby),
                        checked = notifStandby,
                        onChange = { AppSettings.set(AppSettings.silentStandbyMonitor, it) },
                    )
                }
            }
        }

        // Connection & Xposed Health
        item {
            val compat = remember { RootlessCompatibility.evaluate() }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.settings_connection))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ContinuousRoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HealthRow(stringResource(R.string.health_rom), compat.reason, compat.rootlessSupported)
                        HealthRow(stringResource(R.string.health_hidden_api), if (compat.hiddenApiExempted) "Active" else "Blocked", compat.hiddenApiExempted)
                        HealthRow(stringResource(R.string.health_xposed), if (compat.xposedActive) "Active" else "Standby", compat.xposedActive)
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SwitchCardRow(
                        title = stringResource(R.string.settings_auto_connect),
                        checked = autoConnect,
                        onChange = { AppSettings.set(AppSettings.autoConnectEnabled, it) },
                    )
                    SwitchCardRow(
                        title = stringResource(R.string.settings_ear_play_pause),
                        checked = earPlayPause,
                        onChange = { AppSettings.set(AppSettings.earDetectionAutoPlayPause, it) },
                    )
                }
            }
        }

        // Diagnostics + Share Sheet
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.settings_diagnostics))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ContinuousRoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val preview = logLines.takeLast(6).joinToString("\n").ifBlank { "No logs yet" }
                        Text(preview, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val dumpHeader = "PodsPaw ${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_HASH}) Connected=${podsState.isConnected}"
                            FilledTonalButton(onClick = {
                                val cm = context.getSystemService(ClipboardManager::class.java)
                                cm?.setPrimaryClip(ClipData.newPlainText("PodsPaw Diagnostics", DiagnosticsLog.dumpText(dumpHeader)))
                                toast(copiedLabel)
                            }) { Text(stringResource(R.string.settings_copy_diag)) }
                            FilledTonalButton(onClick = {
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, DiagnosticsLog.dumpText(dumpHeader))
                                }
                                context.startActivity(Intent.createChooser(share, null))
                            }) { Text(stringResource(R.string.settings_share_diag)) }
                            TextButton(onClick = { DiagnosticsLog.clear() }) {
                                Text(stringResource(R.string.settings_clear_logs))
                            }
                        }
                    }
                }
            }
        }

        // About & Version
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.settings_about))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    EntryRow(
                        icon = YoinSymbols.Info,
                        title = stringResource(R.string.settings_version),
                        subtitle = "${BuildConfig.VERSION_NAME}  ${BuildConfig.GIT_HASH}",
                        topRounded = true,
                        bottomRounded = false,
                        onClick = {},
                    )
                    EntryRow(
                        icon = YoinSymbols.Code,
                        title = stringResource(R.string.settings_licenses),
                        subtitle = "GPL-3.0  LibrePods  Yoin  PiliPaw  AutoEq",
                        topRounded = false,
                        bottomRounded = false,
                        onClick = { showLicenses = true },
                    )
                    EntryRow(
                        icon = YoinSymbols.Paw,
                        title = stringResource(R.string.settings_onboarding),
                        subtitle = stringResource(R.string.onboarding_bt),
                        topRounded = false,
                        bottomRounded = true,
                        onClick = onOpenOnboarding,
                    )
                }
            }
        }
    }

    if (showLicenses) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showLicenses = false },
            sheetState = sheetState,
            contentWindowInsets = SheetInsets,
            properties = rememberSheetProperties(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = sheetBottomPadding(16.dp)),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_licenses),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "PodsPaw is licensed under GPL-3.0.\n\n" +
                        "LibrePods (GPL-3.0) — Bluetooth AACP/ATT/BLE protocol & native hook\n" +
                        "Yoin / PiliPaw (p2o51) — Material 3 Expressive design kit\n" +
                        "Yoin Symbols (MIT) — Unified Compose icon set\n" +
                        "AutoEq (MIT) — B&K 5128 measurements & JM-1 / Harman targets",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(
                    onClick = {
                        scope.launch {
                            sheetState.hide()
                            showLicenses = false
                        }
                    },
                    modifier = Modifier.align(Alignment.End),
                ) { Text(stringResource(R.string.close)) }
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
