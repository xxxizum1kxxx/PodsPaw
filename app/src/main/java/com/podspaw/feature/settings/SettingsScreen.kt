package com.podspaw.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import com.gpo.yoin.symbols.YoinSymbols
import com.podspaw.BuildConfig
import com.podspaw.R
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.ConnectedPeerDevice
import com.podspaw.protocol.RootlessCompatibility
import com.podspaw.service.PodsService
import com.podspaw.ui.components.CalmSectionLabel
import com.podspaw.ui.components.GroupedActionRow
import com.podspaw.ui.components.GroupedRowGap
import com.podspaw.ui.components.GroupedSegmentedRow
import com.podspaw.ui.components.GroupedSliderRow
import com.podspaw.ui.components.GroupedSwitchRow
import kotlin.math.roundToInt
import com.podspaw.ui.components.LocalBottomBarInset
import com.podspaw.ui.components.SheetButtonLabel
import com.podspaw.ui.components.SheetInsets
import com.podspaw.ui.components.SideRailRight
import com.podspaw.ui.components.WidthClass
import com.podspaw.ui.components.groupedRowShape
import com.podspaw.ui.components.isShortWindow
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.components.rememberSheetFinisher
import com.podspaw.ui.components.rememberSheetProperties
import com.podspaw.ui.components.rememberToast
import com.podspaw.ui.components.seam.SeamTopPreference
import com.podspaw.ui.components.seam.SeamTopStyle
import com.podspaw.ui.components.seam.currentSeamTopStyle
import com.podspaw.ui.components.seam.seamText
import com.podspaw.ui.components.seam.seamViewport
import com.podspaw.ui.components.sheetBottomPadding
import com.podspaw.ui.components.useSideRail
import com.podspaw.ui.components.widthClass
import com.podspaw.ui.shell.rememberPodsSlice
import com.podspaw.ui.theme.MorphShape
import com.podspaw.ui.theme.ThemeSettings
import com.podspaw.ui.theme.YoinMotion
import com.podspaw.ui.theme.YoinMotionRole
import com.podspaw.ui.theme.localizedString
import com.podspaw.ui.theme.rememberRichHaptics

@Immutable
internal data class ConnectionHealthSlice(
    val rootlessSupported: Boolean,
    val hiddenApiExempted: Boolean,
    val xposedActive: Boolean,
    val vendorIdHookEnabled: Boolean = false,
    val previewDemoMode: Boolean,
)

internal fun PodsUiState.toConnectionHealthSlice(): ConnectionHealthSlice = ConnectionHealthSlice(
    rootlessSupported = rootlessSupported,
    hiddenApiExempted = hiddenApiExempted,
    xposedActive = xposedActive,
    vendorIdHookEnabled = vendorIdHookEnabled,
    previewDemoMode = previewDemoMode,
)

@Immutable
internal data class HardwareInfoSlice(
    val modelName: String,
    val modelNumber: String?,
    val firmwareVersion: String?,
    val version2: String? = null,
    val version3: String? = null,
    val hardwareRevision: String?,
    val serialNumber: String?,
    val leftSerialNumber: String?,
    val rightSerialNumber: String?,
    val aacpConnected: Boolean,
    val attConnected: Boolean,
    val attReadBlocked: Boolean = false,
    val bleLidOpen: Boolean,
    val bleExactPrecision: Boolean,
    val connectedPeers: List<ConnectedPeerDevice>,
)

internal fun PodsUiState.toHardwareInfoSlice(): HardwareInfoSlice = HardwareInfoSlice(
    modelName = model.name,
    modelNumber = modelNumber,
    firmwareVersion = firmwareVersion,
    version2 = version2,
    version3 = version3,
    hardwareRevision = hardwareRevision,
    serialNumber = serialNumber,
    leftSerialNumber = leftSerialNumber,
    rightSerialNumber = rightSerialNumber,
    aacpConnected = aacpConnected,
    attConnected = attConnected,
    attReadBlocked = attReadBlocked,
    bleLidOpen = bleLidOpen,
    bleExactPrecision = bleExactPrecision,
    connectedPeers = connectedPeers,
)

@Composable
fun SettingsScreen(
    onOpenOnboarding: () -> Unit,
    onOpenAdvancedDiagnostics: () -> Unit,
) {
    val wc = widthClass()
    val shortWindow = isShortWindow()
    val bottomInset = LocalBottomBarInset.current
    val leftState = rememberLazyListState()
    val rightState = rememberLazyListState()
    val singleState = rememberLazyListState()

    if (wc == WidthClass.Expanded || shortWindow) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = if (shortWindow) 16.dp else 24.dp),
            horizontalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 24.dp),
        ) {
            LazyColumn(
                state = leftState,
                modifier = Modifier.weight(1.05f).fillMaxHeight().seamViewport(leftState, underStatusBar = true),
                contentPadding = PaddingValues(top = if (shortWindow) 8.dp else 16.dp, bottom = bottomInset + 24.dp),
                verticalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 20.dp),
            ) {
                item(key = "header") {
                    Text(
                        text = stringResource(R.string.tab_settings),
                        style = if (shortWindow) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.seamText(),
                    )
                }
                item(key = "connection") { ConnectionSettingsSection() }
                item(key = "notifications") { NotificationSettingsSection() }
            }
            LazyColumn(
                state = rightState,
                modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(rightState, underStatusBar = true),
                contentPadding = PaddingValues(top = if (shortWindow) 8.dp else 16.dp, bottom = bottomInset + 24.dp),
                verticalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 20.dp),
            ) {
                item(key = "appearance") { AppearanceSettingsSection() }
                item(key = "advanced_about") {
                    AdvancedAndAboutSection(
                        shortWindow = shortWindow,
                        onOpenOnboarding = onOpenOnboarding,
                        onOpenAdvancedDiagnostics = onOpenAdvancedDiagnostics,
                    )
                }
            }
        }
    } else {
        LazyColumn(
            state = singleState,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .readingWidth(max = 760.dp)
                .seamViewport(singleState, underStatusBar = true),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomInset + 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item(key = "header") {
                Text(
                    text = stringResource(R.string.tab_settings),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.seamText(),
                )
            }
            item(key = "connection") { ConnectionSettingsSection() }
            item(key = "notifications") { NotificationSettingsSection() }
            item(key = "appearance") { AppearanceSettingsSection() }
            item(key = "advanced_about") {
                AdvancedAndAboutSection(
                    shortWindow = false,
                    onOpenOnboarding = onOpenOnboarding,
                    onOpenAdvancedDiagnostics = onOpenAdvancedDiagnostics,
                )
            }
        }
    }
}

@Composable
private fun ConnectionSettingsSection() {
    val context = LocalContext.current
    val autoConnect by AppSettings.autoConnectEnabled.state.collectAsState()
    val earPlayPause by AppSettings.earDetectionAutoPlayPause.state.collectAsState()
    val caPauseMusic by AppSettings.caPauseMusic.state.collectAsState()
    val caRelativeVolume by AppSettings.caRelativeVolume.state.collectAsState()
    val caTargetVolume by AppSettings.caTargetVolumePercent.state.collectAsState()
    val qsClickBehavior by AppSettings.qsClickBehavior.state.collectAsState()
    val yieldForHearingAssist by AppSettings.autoEqYieldForHearingAssist.state.collectAsState()
    val widgetMobileBattery by AppSettings.widgetMobileBatteryEnabled.state.collectAsState()
    val health = rememberPodsSlice(PodsUiState::toConnectionHealthSlice)
    val totalRows = if (caPauseMusic) 8 else 10
    Column {
        CalmSectionLabel(stringResource(R.string.settings_connection))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            GroupedSwitchRow(
                title = stringResource(R.string.settings_auto_connect),
                checked = autoConnect,
                onCheckedChange = { enabled ->
                    AppSettings.set(AppSettings.autoConnectEnabled, enabled)
                    PodsRepository.updateControls { it.copy(autoConnectHardwareEnabled = enabled) }
                    DiagnosticsLog.log("Settings", "Auto-connect → $enabled")
                    if (enabled) PodsService.startIfNeeded(context)
                },
                shape = groupedRowShape(0, totalRows),
            )
            GroupedSwitchRow(
                title = stringResource(R.string.settings_ear_play_pause),
                checked = earPlayPause,
                onCheckedChange = { enabled ->
                    AppSettings.set(AppSettings.earDetectionAutoPlayPause, enabled)
                    PodsRepository.updateControls { it.copy(earDetectionHardwareEnabled = enabled) }
                    DiagnosticsLog.log("Settings", "Ear detection auto play/pause → $enabled")
                },
                shape = groupedRowShape(1, totalRows),
            )
            GroupedSwitchRow(
                title = stringResource(R.string.settings_ca_pause_music),
                checked = caPauseMusic,
                onCheckedChange = { enabled ->
                    AppSettings.set(AppSettings.caPauseMusic, enabled)
                    DiagnosticsLog.log("Settings", "CA pause music → $enabled")
                },
                shape = groupedRowShape(2, totalRows),
            )
            if (!caPauseMusic) {
                GroupedSwitchRow(
                    title = stringResource(R.string.settings_ca_relative_volume),
                    checked = caRelativeVolume,
                    onCheckedChange = { enabled ->
                        AppSettings.set(AppSettings.caRelativeVolume, enabled)
                    },
                    shape = groupedRowShape(3, totalRows),
                )
                GroupedSliderRow(
                    title = stringResource(R.string.settings_ca_target_volume),
                    valueLabel = "$caTargetVolume%",
                    value = caTargetVolume.toFloat(),
                    valueRange = 10f..85f,
                    onValueChange = { v ->
                        AppSettings.set(AppSettings.caTargetVolumePercent, v.roundToInt())
                    },
                    shape = groupedRowShape(4, totalRows),
                )
            }
            val nextIdx = if (caPauseMusic) 3 else 5
            GroupedSegmentedRow(
                title = stringResource(R.string.settings_qs_click),
                options = listOf(
                    stringResource(R.string.settings_qs_cycle),
                    stringResource(R.string.settings_qs_sheet),
                ),
                selectedIndex = if (qsClickBehavior == "sheet") 1 else 0,
                onSelect = { idx ->
                    AppSettings.set(AppSettings.qsClickBehavior, if (idx == 1) "sheet" else "cycle")
                },
                shape = groupedRowShape(nextIdx, totalRows),
            )
            GroupedSwitchRow(
                title = stringResource(R.string.settings_yield_hearing_assist),
                checked = yieldForHearingAssist,
                onCheckedChange = { enabled ->
                    AppSettings.set(AppSettings.autoEqYieldForHearingAssist, enabled)
                    PodsRepository.autoEq.setYieldForHearingAssist(enabled)
                },
                shape = groupedRowShape(nextIdx + 1, totalRows),
            )
            GroupedSwitchRow(
                title = stringResource(R.string.settings_widget_phone_battery),
                checked = widgetMobileBattery,
                onCheckedChange = { enabled ->
                    AppSettings.set(AppSettings.widgetMobileBatteryEnabled, enabled)
                    PodsRepository.notifySettingsChanged()
                },
                shape = groupedRowShape(nextIdx + 2, totalRows),
            )
            GroupedSwitchRow(
                title = stringResource(R.string.action_preview_demo),
                subtitle = stringResource(R.string.settings_preview_mode_sub),
                checked = health.previewDemoMode,
                onCheckedChange = { enabled ->
                    if (enabled != health.previewDemoMode) {
                        PodsRepository.toggleDemoPreview()
                    }
                },
                shape = groupedRowShape(nextIdx + 3, totalRows),
            )
        }
    }
}

@Composable
private fun NotificationSettingsSection() {
    val notifLive by AppSettings.liveNotificationEnabled.state.collectAsState()
    val notifActions by AppSettings.liveNotificationActions.state.collectAsState()
    val notifBattery by AppSettings.lowBatteryAlertEnabled.state.collectAsState()
    val notifStandby by AppSettings.silentStandbyMonitor.state.collectAsState()
    Column {
        CalmSectionLabel(stringResource(R.string.settings_notifications))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            GroupedSwitchRow(
                title = stringResource(R.string.settings_notif_live),
                checked = notifLive,
                onCheckedChange = {
                    AppSettings.set(AppSettings.liveNotificationEnabled, it)
                    PodsRepository.notifySettingsChanged()
                },
                shape = groupedRowShape(0, 4),
            )
            GroupedSwitchRow(
                title = stringResource(R.string.settings_notif_actions),
                checked = notifActions,
                onCheckedChange = {
                    AppSettings.set(AppSettings.liveNotificationActions, it)
                    PodsRepository.notifySettingsChanged()
                },
                shape = groupedRowShape(1, 4),
            )
            GroupedSwitchRow(
                title = stringResource(R.string.settings_notif_low_battery),
                checked = notifBattery,
                onCheckedChange = {
                    AppSettings.set(AppSettings.lowBatteryAlertEnabled, it)
                    PodsRepository.notifySettingsChanged()
                },
                shape = groupedRowShape(2, 4),
            )
            GroupedSwitchRow(
                title = stringResource(R.string.settings_notif_standby),
                checked = notifStandby,
                onCheckedChange = {
                    AppSettings.set(AppSettings.silentStandbyMonitor, it)
                    PodsRepository.notifySettingsChanged()
                },
                shape = groupedRowShape(3, 4),
            )
        }
    }
}

@Composable
private fun AppearanceSettingsSection() {
    val haptics = LocalHapticFeedback.current
    val showSideRail = useSideRail()
    val themeMode by AppSettings.themeMode.state.collectAsState()
    val dynamicColor by AppSettings.dynamicColor.state.collectAsState()
    val seedColor by AppSettings.seedColor.state.collectAsState()
    val colorStyle by ThemeSettings.colorStyle.state.collectAsState()
    val ancAuraTint by AppSettings.ancAuraTint.state.collectAsState()
    val railRight by SideRailRight.state.collectAsState()
    val seamStyle = currentSeamTopStyle()
    val totalRows = if (showSideRail) 7 else 6

    Column {
        CalmSectionLabel(stringResource(R.string.settings_appearance))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            GroupedSegmentedRow(
                title = stringResource(R.string.settings_theme_mode),
                options = listOf(
                    stringResource(R.string.settings_theme_system),
                    stringResource(R.string.settings_theme_light),
                    stringResource(R.string.settings_theme_dark),
                ),
                selectedIndex = themeMode,
                onSelect = { AppSettings.set(AppSettings.themeMode, it) },
                shape = groupedRowShape(0, totalRows),
            )
            GroupedSegmentedRow(
                title = stringResource(R.string.settings_color_style),
                options = listOf(
                    stringResource(R.string.settings_style_expressive),
                    stringResource(R.string.settings_style_system),
                ),
                selectedIndex = colorStyle,
                onSelect = { AppSettings.set(ThemeSettings.colorStyle, it) },
                shape = groupedRowShape(1, totalRows),
            )
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = groupedRowShape(2, totalRows),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.settings_seed_palette),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (dynamicColor) {
                            Text(
                                text = stringResource(R.string.settings_seed_overridden),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(ThemeSettings.presetSeeds) { colorInt ->
                            val selected = seedColor == colorInt && !dynamicColor
                            MorphSeedSwatch(
                                color = Color(colorInt),
                                selected = selected,
                                muted = dynamicColor,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    AppSettings.set(AppSettings.dynamicColor, false)
                                    AppSettings.set(AppSettings.seedColor, colorInt)
                                },
                            )
                        }
                    }
                }
            }
            GroupedSegmentedRow(
                title = stringResource(R.string.settings_seam_style),
                options = listOf(
                    stringResource(R.string.seam_tide),
                    stringResource(R.string.seam_dots),
                    stringResource(R.string.seam_cookie),
                ),
                selectedIndex = SeamTopStyle.entries.indexOf(seamStyle).coerceAtLeast(0),
                onSelect = { idx -> SeamTopPreference.select(SeamTopStyle.entries[idx]) },
                shape = groupedRowShape(3, totalRows),
            )
            GroupedSwitchRow(
                title = stringResource(R.string.settings_dynamic_color),
                checked = dynamicColor,
                onCheckedChange = { AppSettings.set(AppSettings.dynamicColor, it) },
                shape = groupedRowShape(4, totalRows),
            )
            GroupedSwitchRow(
                title = stringResource(R.string.settings_anc_aura),
                checked = ancAuraTint,
                onCheckedChange = { AppSettings.set(AppSettings.ancAuraTint, it) },
                shape = groupedRowShape(5, totalRows),
            )
            if (showSideRail) {
                GroupedSwitchRow(
                    title = stringResource(R.string.settings_rail_right),
                    checked = railRight,
                    onCheckedChange = { AppSettings.set(SideRailRight, it) },
                    shape = groupedRowShape(6, totalRows),
                )
            }
        }
    }
}

@Composable
private fun AdvancedAndAboutSection(
    shortWindow: Boolean,
    onOpenOnboarding: () -> Unit,
    onOpenAdvancedDiagnostics: () -> Unit,
) {
    val context = LocalContext.current
    val toast = rememberToast()
    val richHaptics = rememberRichHaptics()
    var showLicenses by remember { mutableStateOf(false) }
    var showHardwareInfo by remember { mutableStateOf(false) }
    val copiedLabel = stringResource(R.string.eq_copied)
    val doneLabel = stringResource(R.string.done)

    Column(verticalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 20.dp)) {
        Column {
            CalmSectionLabel(stringResource(R.string.settings_diagnostics))
            Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
                GroupedActionRow(
                    title = stringResource(R.string.settings_hardware_info),
                    subtitle = stringResource(R.string.settings_hardware_info_sub),
                    onClick = { showHardwareInfo = true },
                    shape = groupedRowShape(0, 2),
                )
                GroupedActionRow(
                    title = stringResource(R.string.settings_advanced_diagnostics),
                    subtitle = stringResource(R.string.settings_advanced_diagnostics_sub),
                    onClick = onOpenAdvancedDiagnostics,
                    shape = groupedRowShape(1, 2),
                )
            }
        }

        Column {
            CalmSectionLabel(stringResource(R.string.settings_about))
            val versionLine = "${BuildConfig.VERSION_NAME}  ${BuildConfig.GIT_HASH}"
            Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
                GroupedActionRow(
                    title = stringResource(R.string.settings_version),
                    value = versionLine,
                    onClick = {
                        val cm = context.getSystemService(ClipboardManager::class.java)
                        cm?.setPrimaryClip(ClipData.newPlainText("PodsPaw Version", "PodsPaw $versionLine"))
                        richHaptics.liftOff()
                        toast(copiedLabel)
                    },
                    shape = groupedRowShape(0, 3),
                )
                GroupedActionRow(
                    title = stringResource(R.string.settings_licenses),
                    subtitle = "GPL-3.0  LibrePods  Yoin  PiliPaw  AutoEq",
                    onClick = { showLicenses = true },
                    shape = groupedRowShape(1, 3),
                )
                GroupedActionRow(
                    title = stringResource(R.string.settings_onboarding),
                    subtitle = stringResource(R.string.onboarding_bt),
                    onClick = onOpenOnboarding,
                    shape = groupedRowShape(2, 3),
                )
            }
        }
    }

    if (showHardwareInfo) {
        HardwareInfoSheetHost(
            doneLabel = doneLabel,
            onDismiss = { showHardwareInfo = false },
        )
    }

    if (showLicenses) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val finisher = rememberSheetFinisher(sheetState) { showLicenses = false }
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
                    text = stringResource(R.string.settings_licenses_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(
                    enabled = !finisher.finishing,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                    onClick = { finisher.finish("licenses", doneLabel) },
                    modifier = Modifier.align(Alignment.End),
                ) {
                    SheetButtonLabel(
                        text = stringResource(R.string.close),
                        done = finisher.doneLabel("licenses"),
                    )
                }
            }
        }
    }
}

@Composable
private fun HardwareInfoSheetHost(
    doneLabel: String,
    onDismiss: () -> Unit,
) {
    val info = rememberPodsSlice(PodsUiState::toHardwareInfoSlice)
    val health = rememberPodsSlice(PodsUiState::toConnectionHealthSlice)
    val compat = remember(health.rootlessSupported, health.hiddenApiExempted, health.xposedActive) {
        RootlessCompatibility.evaluate()
    }
    val none = stringResource(R.string.settings_hardware_none)
    val activeLabel = stringResource(R.string.health_active)
    val blockedLabel = stringResource(R.string.health_blocked)
    val standbyLabel = stringResource(R.string.health_standby)
    val linkParts = buildList {
        if (info.aacpConnected) add("AACP")
        if (info.attConnected) add("ATT")
        if (info.bleExactPrecision) add("BLE 1%")
        else if (info.bleLidOpen) add("BLE")
    }
    val linkText = linkParts.joinToString("  ").ifBlank { none }
    val peersText = info.connectedPeers
        .joinToString(", ") { it.type?.takeIf(String::isNotBlank) ?: it.mac }
        .ifBlank { none }
    val attStatusText = when {
        info.attReadBlocked -> blockedLabel
        info.attConnected -> activeLabel
        else -> standbyLabel
    }
    val rows = buildList {
        add(stringResource(R.string.settings_hardware_model) to info.modelName)
        add(stringResource(R.string.settings_hardware_model_number) to (info.modelNumber?.takeIf(String::isNotBlank) ?: none))
        add(stringResource(R.string.settings_hardware_firmware) to (info.firmwareVersion?.takeIf(String::isNotBlank) ?: none))
        if (!info.version2.isNullOrBlank()) {
            add("Firmware v2" to info.version2)
        }
        if (!info.version3.isNullOrBlank()) {
            add("Firmware v3" to info.version3)
        }
        add(stringResource(R.string.settings_hardware_revision) to (info.hardwareRevision?.takeIf(String::isNotBlank) ?: none))
        add(stringResource(R.string.settings_hardware_serial) to (info.serialNumber?.takeIf(String::isNotBlank) ?: none))
        add(stringResource(R.string.settings_hardware_left_serial) to (info.leftSerialNumber?.takeIf(String::isNotBlank) ?: none))
        add(stringResource(R.string.settings_hardware_right_serial) to (info.rightSerialNumber?.takeIf(String::isNotBlank) ?: none))
        add(stringResource(R.string.settings_hardware_link) to linkText)
        add("ATT (PSM 0x001F)" to attStatusText)
        add(stringResource(R.string.settings_hardware_peers) to peersText)
        add(stringResource(R.string.health_rom) to compat.reason.localizedString())
        add(stringResource(R.string.health_hidden_api) to (if (health.hiddenApiExempted || compat.hiddenApiExempted) activeLabel else blockedLabel))
        add(stringResource(R.string.health_xposed) to (if (health.xposedActive || compat.xposedActive) activeLabel else standbyLabel))
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val finisher = rememberSheetFinisher(sheetState, onDismiss)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = SheetInsets,
        properties = rememberSheetProperties(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = sheetBottomPadding(16.dp)),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_hardware_info),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
                rows.forEachIndexed { idx, (label, value) ->
                    GroupedActionRow(
                        title = label,
                        value = value,
                        shape = groupedRowShape(idx, rows.size),
                    )
                }
            }
            FilledTonalButton(
                enabled = !finisher.finishing,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
                onClick = { finisher.finish("hw", doneLabel) },
                modifier = Modifier.align(Alignment.End),
            ) {
                SheetButtonLabel(
                    text = stringResource(R.string.close),
                    done = finisher.doneLabel("hw"),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MorphSeedSwatch(
    color: Color,
    selected: Boolean,
    muted: Boolean,
    onClick: () -> Unit,
) {
    val progress by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive),
        label = "seedMorph",
    )
    val swatchAlpha by animateFloatAsState(
        targetValue = if (muted) 0.42f else 1f,
        animationSpec = YoinMotion.fastEffectsSpec(),
        label = "seedMutedAlpha",
    )
    val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided) }
    val shape = remember(morph, progress) { MorphShape(morph, progress.coerceIn(0f, 1f)) }
    Box(
        modifier = Modifier
            .size(40.dp)
            .graphicsLayer {
                rotationZ = progress * 40f
                alpha = swatchAlpha
            }
            .clip(shape)
            .background(color)
            .clickable(onClick = onClick)
            .semantics {
                role = Role.RadioButton
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = YoinSymbols.Check,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = -progress * 40f },
            )
        }
    }
}
