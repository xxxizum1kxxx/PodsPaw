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
import androidx.compose.foundation.shape.CircleShape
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
import com.podspaw.data.PodsRepository
import com.podspaw.feature.controls.SegmentedSettingCard
import com.podspaw.feature.controls.SwitchCardRow
import com.podspaw.feature.dashboard.EntryRow
import com.podspaw.feature.dashboard.SectionLabel
import com.podspaw.service.PodsService
import com.podspaw.ui.components.LocalBottomBarInset
import com.podspaw.ui.components.SheetButtonLabel
import com.podspaw.ui.components.SheetInsets
import com.podspaw.ui.components.SideRailRight
import com.podspaw.ui.components.WidthClass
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
import com.podspaw.ui.shell.LocalPreviewPodsState
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.MorphShape
import com.podspaw.ui.theme.ThemeSettings
import com.podspaw.ui.theme.YoinMotion
import com.podspaw.ui.theme.YoinMotionRole
import com.podspaw.ui.theme.localizedString
import com.podspaw.ui.theme.rememberRichHaptics

@Composable
fun SettingsScreen(
    onOpenOnboarding: () -> Unit,
    onOpenAdvancedDiagnostics: () -> Unit,
) {
    val context = LocalContext.current
    val toast = rememberToast()
    val richHaptics = rememberRichHaptics()
    val haptics = LocalHapticFeedback.current
    val wc = widthClass()
    val shortWindow = isShortWindow()
    val showSideRail = useSideRail()
    val bottomInset = LocalBottomBarInset.current
    val leftState = rememberLazyListState()
    val rightState = rememberLazyListState()
    val singleState = rememberLazyListState()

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
    val livePodsState by PodsRepository.state.collectAsState()
    val podsState = LocalPreviewPodsState.current ?: livePodsState

    var showLicenses by remember { mutableStateOf(false) }
    val copiedLabel = stringResource(R.string.eq_copied)
    val doneLabel = stringResource(R.string.done)

    val connectionAndNotif: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 20.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.settings_connection))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SwitchCardRow(
                        title = stringResource(R.string.settings_auto_connect),
                        checked = autoConnect,
                        onChange = {
                            AppSettings.set(AppSettings.autoConnectEnabled, it)
                            if (it) PodsService.startIfNeeded(context)
                        },
                    )
                    SwitchCardRow(
                        title = stringResource(R.string.settings_ear_play_pause),
                        checked = earPlayPause,
                        onChange = { AppSettings.set(AppSettings.earDetectionAutoPlayPause, it) },
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.settings_notifications))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SwitchCardRow(
                        title = stringResource(R.string.settings_notif_live),
                        checked = notifLive,
                        onChange = {
                            AppSettings.set(AppSettings.liveNotificationEnabled, it)
                            PodsRepository.onStateUpdatedForNotification?.invoke(podsState)
                        },
                    )
                    SwitchCardRow(
                        title = stringResource(R.string.settings_notif_actions),
                        checked = notifActions,
                        onChange = {
                            AppSettings.set(AppSettings.liveNotificationActions, it)
                            PodsRepository.onStateUpdatedForNotification?.invoke(podsState)
                        },
                    )
                    SwitchCardRow(
                        title = stringResource(R.string.settings_notif_low_battery),
                        checked = notifBattery,
                        onChange = {
                            AppSettings.set(AppSettings.lowBatteryAlertEnabled, it)
                            PodsRepository.onStateUpdatedForNotification?.invoke(podsState)
                        },
                    )
                    SwitchCardRow(
                        title = stringResource(R.string.settings_notif_standby),
                        checked = notifStandby,
                        onChange = {
                            AppSettings.set(AppSettings.silentStandbyMonitor, it)
                            PodsRepository.onStateUpdatedForNotification?.invoke(podsState)
                        },
                    )
                }
            }
        }
    }

    val appearanceAdvancedAbout: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 20.dp)) {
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.settings_seed_palette),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (dynamicColor) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_seed_overridden),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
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
                    if (showSideRail) {
                        SwitchCardRow(
                            title = stringResource(R.string.settings_rail_right),
                            checked = railRight,
                            onChange = { AppSettings.set(SideRailRight, it) },
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.settings_diagnostics))
                EntryRow(
                    icon = YoinSymbols.Memory,
                    title = stringResource(R.string.settings_advanced_diagnostics),
                    subtitle = stringResource(R.string.settings_advanced_diagnostics_sub),
                    topRounded = true,
                    bottomRounded = true,
                    onClick = onOpenAdvancedDiagnostics,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.settings_about))
                val versionLine = "${BuildConfig.VERSION_NAME}  ${BuildConfig.GIT_HASH}"
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    EntryRow(
                        icon = YoinSymbols.Info,
                        title = stringResource(R.string.settings_version),
                        subtitle = versionLine,
                        topRounded = true,
                        bottomRounded = false,
                        onClick = {
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            cm?.setPrimaryClip(ClipData.newPlainText("PodsPaw Version", "PodsPaw $versionLine"))
                            richHaptics.liftOff()
                            toast(copiedLabel)
                        },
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
                verticalArrangement = Arrangement.spacedBy(if (shortWindow) 12.dp else 20.dp),
            ) {
                item {
                    Text(
                        text = stringResource(R.string.tab_settings),
                        style = if (shortWindow) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.seamText(),
                    )
                }
                item { connectionAndNotif() }
            }
            LazyColumn(
                state = rightState,
                modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(rightState, underStatusBar = true),
                contentPadding = PaddingValues(top = if (shortWindow) 8.dp else 16.dp, bottom = bottomInset + 24.dp),
                verticalArrangement = Arrangement.spacedBy(if (shortWindow) 12.dp else 20.dp),
            ) {
                item { appearanceAdvancedAbout() }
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
            item {
                Text(
                    text = stringResource(R.string.tab_settings),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.seamText(),
                )
            }
            item { connectionAndNotif() }
            item { appearanceAdvancedAbout() }
        }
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
