package com.podspaw.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.podspaw.BuildConfig
import com.podspaw.R
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.ConnectedPeerDevice
import com.podspaw.protocol.RootlessCompatibility
import com.podspaw.ui.components.CalmSectionLabel
import com.podspaw.ui.components.GroupedActionRow
import com.podspaw.ui.components.GroupedRowGap
import com.podspaw.ui.components.LocalBottomBarInset
import com.podspaw.ui.components.SheetButtonLabel
import com.podspaw.ui.components.SheetInsets
import com.podspaw.ui.components.WidthClass
import com.podspaw.ui.components.groupedRowShape
import com.podspaw.ui.components.isShortWindow
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.components.rememberSheetFinisher
import com.podspaw.ui.components.rememberSheetProperties
import com.podspaw.ui.components.rememberToast
import com.podspaw.ui.components.seam.seamText
import com.podspaw.ui.components.seam.seamViewport
import com.podspaw.ui.components.sheetBottomPadding
import com.podspaw.ui.components.widthClass
import com.podspaw.ui.shell.rememberPodsSlice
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
    val isConnected: Boolean = false,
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
    isConnected = isConnected,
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
    onOpenPlayback: () -> Unit,
    onOpenSystem: () -> Unit,
    onOpenAppearance: () -> Unit,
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
                item(key = "preferences") {
                    PreferencesSection(
                        onOpenPlayback = onOpenPlayback,
                        onOpenSystem = onOpenSystem,
                        onOpenAppearance = onOpenAppearance,
                    )
                }
            }
            LazyColumn(
                state = rightState,
                modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(rightState, underStatusBar = true),
                contentPadding = PaddingValues(top = if (shortWindow) 8.dp else 16.dp, bottom = bottomInset + 24.dp),
                verticalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 20.dp),
            ) {
                item(key = "diagnostics_about") {
                    DiagnosticsAndAboutSection(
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
            item(key = "preferences") {
                PreferencesSection(
                    onOpenPlayback = onOpenPlayback,
                    onOpenSystem = onOpenSystem,
                    onOpenAppearance = onOpenAppearance,
                )
            }
            item(key = "diagnostics_about") {
                DiagnosticsAndAboutSection(
                    shortWindow = false,
                    onOpenOnboarding = onOpenOnboarding,
                    onOpenAdvancedDiagnostics = onOpenAdvancedDiagnostics,
                )
            }
        }
    }
}

@Composable
private fun PreferencesSection(
    onOpenPlayback: () -> Unit,
    onOpenSystem: () -> Unit,
    onOpenAppearance: () -> Unit,
) {
    val autoConnect by AppSettings.autoConnectEnabled.state.collectAsState()
    val liveNotif by AppSettings.liveNotificationEnabled.state.collectAsState()
    val themeMode by AppSettings.themeMode.state.collectAsState()

    val playbackValue = stringResource(
        if (autoConnect) R.string.settings_value_auto else R.string.settings_value_manual,
    )
    val systemValue = stringResource(
        if (liveNotif) R.string.status_on else R.string.status_off,
    )
    val appearanceValue = when (themeMode) {
        1 -> stringResource(R.string.settings_theme_light)
        2 -> stringResource(R.string.settings_theme_dark)
        else -> stringResource(R.string.settings_theme_system)
    }

    Column {
        CalmSectionLabel(stringResource(R.string.settings_preferences))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            GroupedActionRow(
                title = stringResource(R.string.settings_playback_title),
                subtitle = stringResource(R.string.settings_playback_sub),
                value = playbackValue,
                onClick = onOpenPlayback,
                shape = groupedRowShape(0, 3),
            )
            GroupedActionRow(
                title = stringResource(R.string.settings_system_title),
                subtitle = stringResource(R.string.settings_system_sub),
                value = systemValue,
                onClick = onOpenSystem,
                shape = groupedRowShape(1, 3),
            )
            GroupedActionRow(
                title = stringResource(R.string.settings_appearance),
                subtitle = stringResource(R.string.settings_appearance_sub),
                value = appearanceValue,
                onClick = onOpenAppearance,
                shape = groupedRowShape(2, 3),
            )
        }
    }
}

@Composable
private fun DiagnosticsAndAboutSection(
    shortWindow: Boolean,
    onOpenOnboarding: () -> Unit,
    onOpenAdvancedDiagnostics: () -> Unit,
) {
    val context = LocalContext.current
    val toast = rememberToast()
    val richHaptics = rememberRichHaptics()
    val info = rememberPodsSlice(PodsUiState::toHardwareInfoSlice)
    val health = rememberPodsSlice(PodsUiState::toConnectionHealthSlice)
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
                    value = if (info.isConnected) info.modelName else null,
                    onClick = { showHardwareInfo = true },
                    shape = groupedRowShape(0, 2),
                )
                GroupedActionRow(
                    title = stringResource(R.string.settings_advanced_diagnostics),
                    subtitle = stringResource(R.string.settings_advanced_diagnostics_sub),
                    value = if (health.previewDemoMode) stringResource(R.string.status_demo) else null,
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
            add(stringResource(R.string.settings_hardware_firmware_v2) to info.version2)
        }
        if (!info.version3.isNullOrBlank()) {
            add(stringResource(R.string.settings_hardware_firmware_v3) to info.version3)
        }
        add(stringResource(R.string.settings_hardware_revision) to (info.hardwareRevision?.takeIf(String::isNotBlank) ?: none))
        add(stringResource(R.string.settings_hardware_serial) to (info.serialNumber?.takeIf(String::isNotBlank) ?: none))
        add(stringResource(R.string.settings_hardware_left_serial) to (info.leftSerialNumber?.takeIf(String::isNotBlank) ?: none))
        add(stringResource(R.string.settings_hardware_right_serial) to (info.rightSerialNumber?.takeIf(String::isNotBlank) ?: none))
        add(stringResource(R.string.settings_hardware_link) to linkText)
        add(stringResource(R.string.settings_hardware_att_channel) to attStatusText)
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
