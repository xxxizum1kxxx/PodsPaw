package com.podspaw.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.podspaw.BuildConfig
import com.podspaw.R
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.RootlessCompatibility
import com.podspaw.ui.components.CalmSectionLabel
import com.podspaw.ui.components.GroupedActionRow
import com.podspaw.ui.components.GroupedRowGap
import com.podspaw.ui.components.LocalBottomBarInset
import com.podspaw.ui.components.SheetInsets
import com.podspaw.ui.components.WidthClass
import com.podspaw.ui.components.groupedRowShape
import com.podspaw.ui.components.isShortWindow
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.components.rememberSheetFinisher
import com.podspaw.ui.components.rememberSheetProperties
import com.podspaw.ui.components.rememberToast
import com.podspaw.ui.components.seam.seamViewport
import com.podspaw.ui.components.sheetBottomPadding
import com.podspaw.ui.components.widthClass
import com.podspaw.ui.shell.rememberPodsSlice
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.LocalPageBackdrop
import com.podspaw.ui.theme.cardBorderColor
import com.podspaw.ui.theme.cardContainerColor
import com.podspaw.ui.theme.localizedString
import com.podspaw.ui.theme.nestedControlContainerColor
import com.podspaw.ui.theme.podsIsDark
import com.podspaw.ui.theme.rememberRichHaptics

@Immutable
internal data class ConnectionHealthSlice(
    val rootlessSupported: Boolean,
    val hiddenApiExempted: Boolean,
    val previewDemoMode: Boolean,
)

internal fun PodsUiState.toConnectionHealthSlice(): ConnectionHealthSlice = ConnectionHealthSlice(
    rootlessSupported = rootlessSupported,
    hiddenApiExempted = hiddenApiExempted,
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
    val bleLidOpen: Boolean,
    val bleExactPrecision: Boolean,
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
    bleLidOpen = bleLidOpen,
    bleExactPrecision = bleExactPrecision,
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = if (shortWindow) 16.dp else 24.dp),
        ) {
            SettingsHeader(
                shortWindow = shortWindow,
                modifier = Modifier.padding(
                    top = if (shortWindow) 8.dp else 16.dp,
                    bottom = if (shortWindow) 8.dp else 14.dp,
                ),
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 24.dp),
            ) {
                LazyColumn(
                    state = leftState,
                    modifier = Modifier.weight(1.05f).fillMaxHeight().seamViewport(leftState),
                    contentPadding = PaddingValues(top = 4.dp, bottom = bottomInset + 24.dp),
                    verticalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 20.dp),
                ) {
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
                    modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(rightState),
                    contentPadding = PaddingValues(top = 4.dp, bottom = bottomInset + 24.dp),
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
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .readingWidth(max = 760.dp)
                .statusBarsPadding(),
        ) {
            SettingsHeader(
                shortWindow = false,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 10.dp),
            )
            LazyColumn(
                state = singleState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .seamViewport(singleState),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomInset + 24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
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
}

@Composable
private fun SettingsHeader(
    shortWindow: Boolean,
    modifier: Modifier = Modifier,
) {
    val titleStyle = if (shortWindow) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium
    Text(
        text = stringResource(R.string.tab_settings),
        style = titleStyle,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier,
    )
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
            onDismiss = { showHardwareInfo = false },
        )
    }

    if (showLicenses) {
        LicensesSheetHost(
            onDismiss = { showLicenses = false },
        )
    }
}

private const val PODSPAW_REPO_URL = "https://github.com/xxxizum1kxxx/PodsPaw"
private const val PODSPAW_REPO_LABEL = "github.com/xxxizum1kxxx/PodsPaw"

@Immutable
private data class LicenseProjectItem(
    val name: String,
    val badge: String,
    val summaryRes: Int,
    val repoLabel: String,
    val url: String,
    val icon: ImageVector,
    val accentRole: Int,
)

private val UpstreamLicenseProjects = listOf(
    LicenseProjectItem(
        name = "LibrePods",
        badge = "GPL-3.0",
        summaryRes = R.string.settings_license_librepods_sub,
        repoLabel = "github.com/librepods-org/librepods",
        url = "https://github.com/librepods-org/librepods",
        icon = YoinSymbols.Headphones,
        accentRole = 0,
    ),
    LicenseProjectItem(
        name = "Yoin",
        badge = "p2o51",
        summaryRes = R.string.settings_license_yoin_sub,
        repoLabel = "github.com/p2o51/Yoin",
        url = "https://github.com/p2o51/Yoin",
        icon = YoinSymbols.Sparkle,
        accentRole = 1,
    ),
    LicenseProjectItem(
        name = "PiliPaw",
        badge = "p2o51",
        summaryRes = R.string.settings_license_pilipaw_sub,
        repoLabel = "github.com/p2o51/PiliPaw",
        url = "https://github.com/p2o51/PiliPaw",
        icon = YoinSymbols.Palette,
        accentRole = 2,
    ),
    LicenseProjectItem(
        name = "Yoin Symbols",
        badge = "MIT",
        summaryRes = R.string.settings_license_yoin_symbols_sub,
        repoLabel = "github.com/p2o51/yoin-symbols",
        url = "https://github.com/p2o51/yoin-symbols",
        icon = YoinSymbols.Code,
        accentRole = 0,
    ),
    LicenseProjectItem(
        name = "AutoEq",
        badge = "MIT",
        summaryRes = R.string.settings_license_autoeq_sub,
        repoLabel = "github.com/jaakkopasanen/AutoEq",
        url = "https://github.com/jaakkopasanen/AutoEq",
        icon = YoinSymbols.Equalizer,
        accentRole = 1,
    ),
)

@Composable
private fun LicensesSheetHost(
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val finisher = rememberSheetFinisher(sheetState, onDismiss)
    val uriHandler = LocalUriHandler.current
    val toast = rememberToast()
    val openFailedLabel = stringResource(R.string.settings_open_link_failed)
    val openUrl: (String) -> Unit = { url ->
        runCatching { uriHandler.openUri(url) }.onFailure { toast(openFailedLabel) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = SheetInsets,
        properties = rememberSheetProperties(),
    ) {
        LicensesSheetContent(
            onOpenUrl = openUrl,
            onClose = { finisher.close() },
        )
    }
}

@Composable
internal fun LicensesSheetContent(
    onOpenUrl: (String) -> Unit,
    onClose: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    val heroShape = remember { ContinuousRoundedCornerShape(24.dp) }
    val heroIconShape = remember { ContinuousRoundedCornerShape(14.dp) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = sheetBottomPadding(16.dp)),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = stringResource(R.string.settings_licenses),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(heroShape)
                .clickable(role = Role.Button) { onOpenUrl(PODSPAW_REPO_URL) },
            shape = heroShape,
            color = scheme.primaryContainer,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 15.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = heroIconShape,
                    color = scheme.primary,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = YoinSymbols.PawFilled,
                            contentDescription = null,
                            tint = scheme.onPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "PodsPaw",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onPrimaryContainer,
                        )
                        Surface(
                            shape = CircleShape,
                            color = scheme.primary.copy(alpha = 0.16f),
                        ) {
                            Text(
                                text = "GPL-3.0",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.settings_licenses_podspaw_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onPrimaryContainer.copy(alpha = 0.85f),
                    )
                    Text(
                        text = PODSPAW_REPO_LABEL,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onPrimaryContainer.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = YoinSymbols.Launch,
                    contentDescription = stringResource(R.string.settings_open_link),
                    tint = scheme.onPrimaryContainer.copy(alpha = 0.82f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Column {
            CalmSectionLabel(stringResource(R.string.settings_licenses_upstream))
            Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
                UpstreamLicenseProjects.forEachIndexed { idx, item ->
                    LicenseProjectRow(
                        item = item,
                        shape = groupedRowShape(idx, UpstreamLicenseProjects.size),
                        dark = dark,
                        onOpenUrl = onOpenUrl,
                    )
                }
            }
        }

        FilledTonalButton(
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = scheme.primaryContainer,
                contentColor = scheme.onPrimaryContainer,
            ),
            onClick = onClose,
            modifier = Modifier.align(Alignment.End),
        ) {
            Text(text = stringResource(R.string.close))
        }
    }
}

@Composable
private fun LicenseProjectRow(
    item: LicenseProjectItem,
    shape: androidx.compose.ui.graphics.Shape,
    dark: Boolean,
    onOpenUrl: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val iconShape = remember { ContinuousRoundedCornerShape(12.dp) }
    val (badgeContainer, badgeContent) = when (item.accentRole) {
        1 -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        2 -> scheme.nestedControlContainerColor(dark) to scheme.primary
        else -> scheme.primaryContainer to scheme.onPrimaryContainer
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(role = Role.Button) { onOpenUrl(item.url) },
        shape = shape,
        color = scheme.cardContainerColor(dark),
        border = if (dark) null else BorderStroke(0.75.dp, scheme.cardBorderColor(dark = false).copy(alpha = 0.7f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = iconShape,
                color = badgeContainer,
                modifier = Modifier.size(38.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = null,
                        tint = badgeContent,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Surface(
                        shape = CircleShape,
                        color = scheme.nestedControlContainerColor(dark),
                    ) {
                        Text(
                            text = item.badge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    text = stringResource(item.summaryRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
                Text(
                    text = item.repoLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = YoinSymbols.Launch,
                contentDescription = stringResource(R.string.settings_open_link),
                tint = scheme.onSurfaceVariant.copy(alpha = 0.75f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun HardwareInfoSheetHost(
    onDismiss: () -> Unit,
) {
    val info = rememberPodsSlice(PodsUiState::toHardwareInfoSlice)
    val health = rememberPodsSlice(PodsUiState::toConnectionHealthSlice)
    val compat = remember(health.rootlessSupported, health.hiddenApiExempted) {
        RootlessCompatibility.evaluate()
    }
    val none = stringResource(R.string.settings_hardware_none)
    val activeLabel = stringResource(R.string.health_active)
    val blockedLabel = stringResource(R.string.health_blocked)
    val linkParts = buildList {
        if (info.aacpConnected) add("AACP")
        if (info.bleExactPrecision) add("BLE 1%")
        else if (info.bleLidOpen) add("BLE")
    }
    val linkText = linkParts.joinToString("  ").ifBlank { none }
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
        add(stringResource(R.string.health_rom) to compat.reason.localizedString())
        add(stringResource(R.string.health_hidden_api) to (if (health.hiddenApiExempted || compat.hiddenApiExempted) activeLabel else blockedLabel))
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
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
                onClick = { finisher.close() },
                modifier = Modifier.align(Alignment.End),
            ) {
                Text(text = stringResource(R.string.close))
            }
        }
    }
}
