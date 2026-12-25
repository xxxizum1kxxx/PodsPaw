package com.podspaw.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import com.podspaw.ui.components.LocalBottomBarInset
import com.podspaw.ui.components.SideRailRight
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.ThemeSettings

@Composable
fun SettingsScreen(
    onOpenOnboarding: () -> Unit,
) {
    val context = LocalContext.current
    val bottomInset = LocalBottomBarInset.current
    val themeMode by AppSettings.themeMode.state.collectAsState()
    val dynamicColor by AppSettings.dynamicColor.state.collectAsState()
    val colorStyle by ThemeSettings.colorStyle.state.collectAsState()
    val ancAuraTint by AppSettings.ancAuraTint.state.collectAsState()
    val railRight by SideRailRight.state.collectAsState()

    val notifLive by AppSettings.liveNotificationEnabled.state.collectAsState()
    val notifActions by AppSettings.liveNotificationActions.state.collectAsState()
    val notifBattery by AppSettings.lowBatteryAlertEnabled.state.collectAsState()
    val notifStandby by AppSettings.silentStandbyMonitor.state.collectAsState()

    val autoConnect by AppSettings.autoConnectEnabled.state.collectAsState()
    val earPlayPause by AppSettings.earDetectionAutoPlayPause.state.collectAsState()
    val logLines by DiagnosticsLog.lines.collectAsState()

    var showLicenses by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .readingWidth(max = 760.dp),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomInset + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            Text(
                text = stringResource(R.string.tab_settings),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }

        // Appearance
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

        // Connection
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.settings_connection))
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

        // Diagnostics (Pawify rule A4)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.settings_diagnostics))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ContinuousRoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val preview = logLines.takeLast(6).joinToString("\n").ifBlank { "No logs yet" }
                        Text(
                            text = preview,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = {
                                    val header = "PodsPaw ${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_HASH}) | " +
                                        "Connected=${PodsRepository.state.value.isConnected}"
                                    val cm = context.getSystemService(ClipboardManager::class.java)
                                    cm?.setPrimaryClip(ClipData.newPlainText("PodsPaw Diagnostics", DiagnosticsLog.dumpText(header)))
                                },
                            ) { Text(stringResource(R.string.settings_copy_diag)) }
                            TextButton(onClick = { DiagnosticsLog.clear() }) {
                                Text(stringResource(R.string.settings_clear_logs))
                            }
                        }
                    }
                }
            }
        }

        // About & Version (Pawify rule A3)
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
                        subtitle = "GPL-3.0  LibrePods  Yoin  PiliPaw",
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
        AlertDialog(
            onDismissRequest = { showLicenses = false },
            title = { Text(stringResource(R.string.settings_licenses)) },
            text = {
                Text(
                    "PodsPaw is licensed under GPL-3.0.\n\n" +
                        "LibrePods (GPL-3.0)\n" +
                        "Yoin / PiliPaw design kit (p2o51)\n" +
                        "Yoin Symbols (MIT License)\n" +
                        "Auto-EQ references: B&K 5128 JM-1 & Harman IE 2019v2",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(onClick = { showLicenses = false }) {
                    Text(stringResource(R.string.close))
                }
            },
        )
    }
}
