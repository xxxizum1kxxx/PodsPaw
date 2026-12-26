package com.podspaw.feature.dashboard

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gpo.yoin.symbols.YoinSymbols
import com.podspaw.R
import com.podspaw.audio.engine.AutoEqUiState
import com.podspaw.audio.eq.PeqBand
import com.podspaw.audio.eq.PersonalTiltConfig
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.ConnectionState
import com.podspaw.data.DisconnectReason
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.data.SliderWriteCoalescer
import com.podspaw.feature.eq.FrCurveCanvas
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.Capability
import com.podspaw.protocol.ListeningMode
import com.podspaw.service.PodsService
import com.podspaw.ui.components.AirPodsFormFactor
import com.podspaw.ui.components.AirPodsHeroArtwork
import com.podspaw.ui.components.ListeningAuraMode
import com.podspaw.ui.components.LocalBottomBarInset
import com.podspaw.ui.components.WidthClass
import com.podspaw.ui.components.centered
import com.podspaw.ui.components.isShortWindow
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.shell.LocalPreviewPodsState
import com.podspaw.ui.shell.rememberAutoEqSlice
import com.podspaw.ui.shell.rememberPodsSlice
import com.podspaw.ui.components.seam.seamGraphic
import com.podspaw.ui.components.seam.seamText
import com.podspaw.ui.components.seam.seamViewport
import com.podspaw.ui.components.widthClass
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.YoinMotion
import com.podspaw.ui.theme.rememberRichHaptics
import com.podspaw.ui.theme.withTabularFigures

@Immutable
internal data class HeroStageSlice(
    val previewDemoMode: Boolean,
    val isConnected: Boolean,
    val connectionState: ConnectionState,
    val disconnectReason: DisconnectReason,
    val listeningMode: ListeningMode,
    val formFactor: AirPodsFormFactor,
    val modelShortName: String,
    val deviceAddress: String?,
    val leftInEar: Boolean,
    val rightInEar: Boolean,
    val chargingCaseOpen: Boolean,
    val deviceName: String,
    val firmwareVersion: String?,
)

@Immutable
internal data class ListeningModeSlice(
    val isConnected: Boolean,
    val listeningMode: ListeningMode,
    val supportedModes: List<ListeningMode>,
    val supportsAdaptiveSlider: Boolean,
    val adaptiveStrength: Int,
)

@Immutable
internal data class BatteryBentoSlice(
    val leftBattery: BatteryReading,
    val rightBattery: BatteryReading,
    val caseBattery: BatteryReading,
    val leftInEar: Boolean,
    val rightInEar: Boolean,
)

@Immutable
internal data class QuickAutoEqSlice(
    val enabled: Boolean,
    val bypassed: Boolean,
    val inCallBypass: Boolean,
    val targetCurveDisplayName: String,
    val modelDisplayName: String,
    val intensityPercent: Int,
    val bands: List<PeqBand>,
    val projectedPreampDb: Double,
    val tilt: PersonalTiltConfig,
)

@Immutable
internal data class SmartAudioSlice(
    val isConnected: Boolean,
    val supportedCapabilities: List<Capability>,
    val conversationalAwareness: Boolean,
    val personalizedVolume: Boolean,
    val loudSoundReduction: Boolean,
)

internal fun PodsUiState.toHeroStageSlice(): HeroStageSlice = HeroStageSlice(
    previewDemoMode = previewDemoMode,
    isConnected = isConnected,
    connectionState = connectionState,
    disconnectReason = disconnectReason,
    listeningMode = listeningMode,
    formFactor = model.formFactor,
    modelShortName = model.shortName,
    deviceAddress = deviceAddress,
    leftInEar = earDetection.leftInEar,
    rightInEar = earDetection.rightInEar,
    chargingCaseOpen = isConnected && (bleLidOpen || caseBattery.isCharging),
    deviceName = deviceName,
    firmwareVersion = firmwareVersion,
)

internal fun PodsUiState.toListeningModeSlice(): ListeningModeSlice = ListeningModeSlice(
    isConnected = isConnected,
    listeningMode = listeningMode,
    supportedModes = supportedListeningModes(
        capabilities = model.capabilities,
        allowOff = controls.allowOffListeningMode,
        currentMode = listeningMode,
    ),
    supportsAdaptiveSlider = supportsAdaptiveStrengthSlider(model.capabilities, listeningMode),
    adaptiveStrength = adaptiveStrength,
)

internal fun PodsUiState.toBatteryBentoSlice(): BatteryBentoSlice = BatteryBentoSlice(
    leftBattery = leftBattery,
    rightBattery = rightBattery,
    caseBattery = caseBattery,
    leftInEar = earDetection.leftInEar,
    rightInEar = earDetection.rightInEar,
)

internal fun AutoEqUiState.toQuickAutoEqSlice(): QuickAutoEqSlice = QuickAutoEqSlice(
    enabled = enabled,
    bypassed = bypassed,
    inCallBypass = inCallBypass,
    targetCurveDisplayName = activeProfile.targetCurve.displayName,
    modelDisplayName = activeProfile.modelDisplayName,
    intensityPercent = intensityPercent,
    bands = activeProfile.bands,
    projectedPreampDb = projectedPreampDb,
    tilt = tilt,
)

internal fun PodsUiState.toSmartAudioSlice(): SmartAudioSlice = SmartAudioSlice(
    isConnected = isConnected,
    supportedCapabilities = supportedSmartAudioCapabilities(model.capabilities),
    conversationalAwareness = conversationalAwareness,
    personalizedVolume = personalizedVolume,
    loudSoundReduction = loudSoundReduction,
)

@Composable
fun DashboardScreen(
    onOpenEq: () -> Unit,
    onOpenControls: () -> Unit,
    onOpenHearing: () -> Unit,
) {
    val wc = widthClass()
    val shortWindow = isShortWindow()
    val bottomInset = LocalBottomBarInset.current
    val leftState = rememberLazyListState()
    val rightState = rememberLazyListState()
    val singleState = rememberLazyListState()
    val showListeningModes = rememberPodsSlice { Capability.LISTENING_MODE in it.model.capabilities }
    val hasSmartAudio = rememberPodsSlice { supportedSmartAudioCapabilities(it.model.capabilities).isNotEmpty() }

    if (wc == WidthClass.Expanded || shortWindow) {
        val outerPadH = if (shortWindow) 16.dp else 24.dp
        val topPad = if (shortWindow) 8.dp else 16.dp
        val gap = if (shortWindow) 14.dp else 20.dp
        Row(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = outerPadH),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            LazyColumn(
                state = leftState,
                modifier = Modifier.weight(1.05f).fillMaxHeight().seamViewport(leftState, underStatusBar = true),
                contentPadding = PaddingValues(top = topPad, bottom = bottomInset + 24.dp),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                item { HeroStageCard(compact = shortWindow) }
                if (showListeningModes) {
                    item { ListeningModeSection() }
                }
                item { BatteryBentoSection() }
            }
            LazyColumn(
                state = rightState,
                modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(rightState, underStatusBar = true),
                contentPadding = PaddingValues(top = topPad, bottom = bottomInset + 24.dp),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                item { QuickAutoEqCard(onOpenEq = onOpenEq) }
                if (hasSmartAudio) {
                    item { SmartAudioSection() }
                }
                item {
                    FeatureBentoSection(
                        onOpenControls = onOpenControls,
                        onOpenHearing = onOpenHearing,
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
                .readingWidth(max = 720.dp)
                .seamViewport(singleState, underStatusBar = true),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomInset + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item { HeroStageCard(compact = false) }
            if (showListeningModes) {
                item { ListeningModeSection() }
            }
            item { BatteryBentoSection() }
            item { QuickAutoEqCard(onOpenEq = onOpenEq) }
            if (hasSmartAudio) {
                item { SmartAudioSection() }
            }
            item {
                FeatureBentoSection(
                    onOpenControls = onOpenControls,
                    onOpenHearing = onOpenHearing,
                )
            }
        }
    }
}

private fun openDashboardAppSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

private fun openDashboardBluetoothSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

@Composable
private fun HeroStageCard(
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isPreview = LocalPreviewPodsState.current != null
    val state = rememberPodsSlice(PodsUiState::toHeroStageSlice)
    val auraTintEnabled by AppSettings.ancAuraTint.state.collectAsState()
    val scheme = MaterialTheme.colorScheme
    val richHaptics = rememberRichHaptics()

    var btGranted by remember {
        mutableStateOf(isPreview || PodsService.hasBluetoothPermissions(context))
    }
    var btDenied by remember { mutableStateOf(false) }

    val btLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val connectOk = result[Manifest.permission.BLUETOOTH_CONNECT] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
        val scanOk = result[Manifest.permission.BLUETOOTH_SCAN] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
            PackageManager.PERMISSION_GRANTED
        val granted = connectOk && scanOk
        btGranted = granted
        btDenied = !granted
        if (granted) {
            PodsService.requestReconnect(context)
        }
    }

    if (!isPreview) {
        DisposableEffect(lifecycleOwner, context) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    val nowGranted = PodsService.hasBluetoothPermissions(context)
                    val wasMissing = !btGranted ||
                        PodsRepository.state.value.disconnectReason == DisconnectReason.MISSING_PERMISSION
                    btGranted = nowGranted
                    if (nowGranted) {
                        btDenied = false
                        if (wasMissing && AppSettings.onboardingCompleted.value) {
                            PodsService.requestReconnect(context)
                        }
                    }
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
    }

    val isConnecting = state.connectionState == ConnectionState.CONNECTING
    val disconnectReason = when {
        state.isConnected || isConnecting -> DisconnectReason.NONE
        !isPreview && !btGranted -> DisconnectReason.MISSING_PERMISSION
        else -> state.disconnectReason
    }
    val onRequestBtPermission: () -> Unit = {
        btLauncher.launch(
            arrayOf(
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN,
            ),
        )
    }
    val onOpenAppSettings: () -> Unit = { openDashboardAppSettings(context) }
    val onOpenBluetoothSettings: () -> Unit = { openDashboardBluetoothSettings(context) }
    val onReconnect: () -> Unit = { PodsService.requestReconnect(context) }
    val auraMode = when (state.listeningMode) {
        ListeningMode.OFF -> ListeningAuraMode.OFF
        ListeningMode.TRANSPARENCY -> ListeningAuraMode.TRANSPARENCY
        ListeningMode.ADAPTIVE -> ListeningAuraMode.ADAPTIVE
        ListeningMode.ANC -> ListeningAuraMode.ANC
    }
    val artworkAlpha by animateFloatAsState(
        targetValue = when (state.connectionState) {
            ConnectionState.CONNECTED -> 1f
            ConnectionState.CONNECTING -> 0.72f
            ConnectionState.DISCONNECTED -> 0.42f
        },
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "heroArtworkAlpha",
    )
    Surface(
        modifier = modifier.fillMaxWidth().seamGraphic(),
        shape = ContinuousRoundedCornerShape(if (compact) 26.dp else 32.dp),
        color = scheme.surfaceContainerLow,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (compact) 16.dp else 24.dp, vertical = if (compact) 14.dp else 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusPill(
                    text = when {
                        state.previewDemoMode -> stringResource(R.string.status_demo)
                        state.isConnected -> stringResource(R.string.status_connected)
                        isConnecting -> stringResource(R.string.status_connecting)
                        else -> stringResource(R.string.status_disconnected)
                    },
                    active = state.isConnected,
                    connecting = isConnecting,
                )
                if (state.previewDemoMode) {
                    Surface(
                        shape = CircleShape,
                        color = scheme.surfaceContainerHighest,
                        modifier = Modifier.clip(CircleShape).clickable {
                            richHaptics.liftOff()
                            PodsRepository.toggleDemoPreview()
                        },
                    ) {
                        Text(
                            text = stringResource(R.string.action_exit_demo),
                            style = MaterialTheme.typography.labelMedium.centered(),
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(if (compact) 6.dp else 10.dp))
            AirPodsHeroArtwork(
                formFactor = state.formFactor,
                auraMode = if (state.isConnected) auraMode else ListeningAuraMode.OFF,
                leftInEar = state.isConnected && state.leftInEar,
                rightInEar = state.isConnected && state.rightInEar,
                chargingCaseOpen = state.chargingCaseOpen,
                auraTintEnabled = auraTintEnabled && state.isConnected,
                modifier = Modifier.alpha(artworkAlpha),
                size = if (compact) 132.dp else 192.dp,
            )
            Spacer(Modifier.height(if (compact) 6.dp else 10.dp))

            val heroTitle = when {
                state.deviceName.isNotBlank() -> state.deviceName
                isConnecting -> stringResource(R.string.status_connecting)
                else -> stringResource(R.string.hero_not_connected_title)
            }
            val showModelSubtitle = (state.isConnected || isConnecting || state.deviceAddress != null) &&
                !heroTitle.equals(state.modelShortName, ignoreCase = true)

            Column(
                modifier = Modifier.seamText(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = heroTitle,
                    style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showModelSubtitle || state.firmwareVersion != null || state.isConnected) {
                    Spacer(Modifier.height(4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (showModelSubtitle) {
                            Text(
                                text = state.modelShortName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        if (state.firmwareVersion != null) {
                            Surface(shape = CircleShape, color = scheme.surfaceContainerHighest) {
                                Text(
                                    text = state.firmwareVersion,
                                    style = MaterialTheme.typography.labelSmall.centered(),
                                    color = scheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                        if (state.isConnected) {
                            val wearing = state.leftInEar || state.rightInEar
                            Text(
                                text = if (wearing) stringResource(R.string.status_in_ear) else stringResource(R.string.status_out_of_ear),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (wearing) scheme.primary else scheme.onSurfaceVariant,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }

                if (!state.isConnected) {
                    Spacer(Modifier.height(8.dp))
                    val guidanceText = when {
                        isConnecting -> stringResource(R.string.connecting_desc)
                        disconnectReason == DisconnectReason.MISSING_PERMISSION ->
                            stringResource(R.string.disconnect_missing_permission_desc)
                        disconnectReason == DisconnectReason.BLUETOOTH_OFF ->
                            stringResource(R.string.disconnect_bluetooth_off_desc)
                        disconnectReason == DisconnectReason.NO_PAIRED_DEVICE ->
                            stringResource(R.string.disconnect_no_paired_desc)
                        disconnectReason == DisconnectReason.CONNECTION_FAILED ->
                            stringResource(R.string.disconnect_connection_failed_desc)
                        else -> stringResource(R.string.disconnect_ready_desc)
                    }
                    Text(
                        text = guidanceText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    if (!isConnecting) {
                        Spacer(Modifier.height(12.dp))
                        val (ctaLabel, ctaAction) = when (disconnectReason) {
                            DisconnectReason.MISSING_PERMISSION -> if (btDenied) {
                                stringResource(R.string.action_open_app_settings) to onOpenAppSettings
                            } else {
                                stringResource(R.string.action_grant_permission) to onRequestBtPermission
                            }
                            DisconnectReason.BLUETOOTH_OFF,
                            DisconnectReason.NO_PAIRED_DEVICE,
                            -> stringResource(R.string.action_open_bt_settings) to onOpenBluetoothSettings
                            DisconnectReason.CONNECTION_FAILED,
                            DisconnectReason.NONE,
                            -> stringResource(R.string.action_reconnect) to onReconnect
                        }
                        Button(
                            onClick = {
                                richHaptics.liftOff()
                                ctaAction()
                            },
                        ) {
                            Text(ctaLabel)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(text: String, active: Boolean, connecting: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        targetValue = when {
            active -> scheme.primaryContainer
            connecting -> scheme.secondaryContainer
            else -> scheme.surfaceContainerHighest
        },
        animationSpec = YoinMotion.fastEffectsSpec(),
        label = "statusBg",
    )
    val dot by animateColorAsState(
        targetValue = when {
            active -> scheme.onPrimaryContainer
            connecting -> scheme.onSecondaryContainer
            else -> scheme.outline
        },
        animationSpec = YoinMotion.fastEffectsSpec(),
        label = "statusDot",
    )
    val fg by animateColorAsState(
        targetValue = when {
            active -> scheme.onPrimaryContainer
            connecting -> scheme.onSecondaryContainer
            else -> scheme.onSurfaceVariant
        },
        animationSpec = YoinMotion.fastEffectsSpec(),
        label = "statusFg",
    )
    Row(
        modifier = Modifier.clip(CircleShape).background(bg).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(dot))
        Text(text = text, style = MaterialTheme.typography.labelMedium.centered(), fontWeight = FontWeight.Medium, color = fg)
    }
}

@Composable
private fun ListeningModeSection() {
    val state = rememberPodsSlice(PodsUiState::toListeningModeSlice)
    val haptic = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    val enabled = state.isConnected
    if (state.supportedModes.isEmpty()) return
    val offLabel = stringResource(R.string.mode_off)
    val transparencyLabel = stringResource(R.string.mode_transparency_short)
    val adaptiveLabel = stringResource(R.string.mode_adaptive)
    val ancLabel = stringResource(R.string.mode_anc_short)
    val modes = remember(state.supportedModes, offLabel, transparencyLabel, adaptiveLabel, ancLabel) {
        state.supportedModes.map { mode ->
            val label = when (mode) {
                ListeningMode.OFF -> offLabel
                ListeningMode.TRANSPARENCY -> transparencyLabel
                ListeningMode.ADAPTIVE -> adaptiveLabel
                ListeningMode.ANC -> ancLabel
            }
            mode to label
        }
    }
    Column(
        modifier = Modifier.alpha(if (enabled) 1f else 0.45f),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SectionLabel(stringResource(R.string.section_listening))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            modes.forEachIndexed { index, (mode, label) ->
                val checked = state.listeningMode == mode
                val shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    modes.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                }
                ToggleButton(
                    checked = checked,
                    enabled = enabled,
                    onCheckedChange = {
                        if (!enabled) return@ToggleButton
                        haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
                        PodsRepository.setListeningMode(mode)
                    },
                    shapes = shapes,
                    colors = ToggleButtonDefaults.toggleButtonColors(
                        containerColor = scheme.surfaceContainer,
                        contentColor = scheme.onSurfaceVariant,
                        checkedContainerColor = scheme.primaryContainer,
                        checkedContentColor = scheme.onPrimaryContainer,
                    ),
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    modifier = Modifier.weight(1f).height(52.dp),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = state.supportsAdaptiveSlider,
            enter = expandVertically(YoinMotion.defaultSpatialSpec()) + fadeIn(YoinMotion.fastEffectsSpec()),
            exit = shrinkVertically(YoinMotion.defaultSpatialSpec()) + fadeOut(YoinMotion.fastEffectsSpec()),
        ) {
            val scope = rememberCoroutineScope()
            var localAdaptiveStrength by remember { mutableIntStateOf(state.adaptiveStrength) }
            var isDraggingAdaptive by remember { mutableStateOf(false) }
            LaunchedEffect(state.adaptiveStrength) {
                if (!isDraggingAdaptive) {
                    localAdaptiveStrength = state.adaptiveStrength
                }
            }
            val adaptiveCoalescer = remember(scope) {
                SliderWriteCoalescer<Int>(scope = scope) { strength ->
                    PodsRepository.setAdaptiveStrength(strength)
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                shape = ContinuousRoundedCornerShape(22.dp),
                color = scheme.surfaceContainer,
            ) {
                Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.adaptive_strength), style = MaterialTheme.typography.labelLarge)
                        Text(
                            text = "$localAdaptiveStrength%",
                            style = MaterialTheme.typography.labelLarge.withTabularFigures(),
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.primary,
                        )
                    }
                    Slider(
                        value = localAdaptiveStrength.toFloat(),
                        enabled = enabled,
                        onValueChange = { raw ->
                            if (!enabled) return@Slider
                            val next = raw.toInt()
                            isDraggingAdaptive = true
                            localAdaptiveStrength = next
                            adaptiveCoalescer.onValueChanged(next)
                        },
                        onValueChangeFinished = {
                            if (!enabled) return@Slider
                            isDraggingAdaptive = false
                            adaptiveCoalescer.onValueChangeFinished(localAdaptiveStrength)
                        },
                        valueRange = 0f..100f,
                    )
                }
            }
        }
    }
}

@Composable
private fun BatteryBentoSection() {
    val state = rememberPodsSlice(PodsUiState::toBatteryBentoSlice)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(stringResource(R.string.section_battery))
        // Asymmetric bento: Buds paired together (wider), Case distinct on the right
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                modifier = Modifier.weight(1.45f),
                shape = ContinuousRoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    InlineBatteryMeter(
                        label = stringResource(R.string.battery_left),
                        reading = state.leftBattery,
                        inEar = state.leftInEar,
                        modifier = Modifier.weight(1f),
                    )
                    InlineBatteryMeter(
                        label = stringResource(R.string.battery_right),
                        reading = state.rightBattery,
                        inEar = state.rightInEar,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Surface(
                modifier = Modifier.weight(1f),
                shape = ContinuousRoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Box(modifier = Modifier.padding(14.dp)) {
                    InlineBatteryMeter(
                        label = stringResource(R.string.battery_case),
                        reading = state.caseBattery,
                        inEar = false,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun InlineBatteryMeter(
    label: String,
    reading: BatteryReading,
    inEar: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val level = if (reading.isAvailable) reading.level else 0
    val progress by animateFloatAsState(
        targetValue = (level / 100f).coerceIn(0f, 1f),
        animationSpec = YoinMotion.defaultSpatialSpec(),
        label = "batteryLevel",
    )
    val fillColor = when {
        !reading.isAvailable -> scheme.surfaceContainerHighest
        reading.isCharging -> scheme.tertiary
        level <= 15 -> scheme.error
        else -> scheme.primary
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                if (inEar) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(scheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = YoinSymbols.Headphones,
                            contentDescription = stringResource(R.string.status_in_ear),
                            tint = scheme.onPrimaryContainer,
                            modifier = Modifier.size(11.dp),
                        )
                    }
                }
            }
            if (reading.isCharging) {
                Icon(
                    imageVector = ChargingBoltIcon,
                    contentDescription = stringResource(R.string.status_charging),
                    tint = scheme.tertiary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        Text(
            text = if (reading.isAvailable) "$level%" else "—",
            style = MaterialTheme.typography.headlineSmall.withTabularFigures(),
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
        )
        Box(
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(scheme.surfaceContainerHighest),
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(progress).fillMaxHeight().clip(CircleShape).background(fillColor),
            )
        }
    }
}

@Composable
private fun QuickAutoEqCard(
    onOpenEq: () -> Unit,
) {
    val eqState = rememberAutoEqSlice(AutoEqUiState::toQuickAutoEqSlice)
    val scheme = MaterialTheme.colorScheme
    val isOn = eqState.enabled && !eqState.bypassed && !eqState.inCallBypass
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ContinuousRoundedCornerShape(26.dp))
            .clickable { onOpenEq() },
        shape = ContinuousRoundedCornerShape(26.dp),
        color = if (isOn) scheme.primaryContainer.copy(alpha = 0.55f) else scheme.surfaceContainer,
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(ContinuousRoundedCornerShape(12.dp))
                            .background(if (isOn) scheme.primary else scheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = YoinSymbols.Equalizer,
                            contentDescription = null,
                            tint = if (isOn) scheme.onPrimary else scheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Column {
                        Text(
                            text = eqState.targetCurveDisplayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = eqState.modelDisplayName,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                            Text(
                                text = "${eqState.intensityPercent}%",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.primary,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
                Switch(
                    checked = isOn,
                    onCheckedChange = {
                        if (!eqState.enabled) {
                            PodsRepository.autoEq.setEnabled(true)
                            PodsRepository.autoEq.setBypassed(false)
                        } else {
                            PodsRepository.autoEq.toggleBypass()
                        }
                    },
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clip(ContinuousRoundedCornerShape(16.dp))
                    .background(scheme.surface.copy(alpha = 0.65f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                FrCurveCanvas(
                    bands = eqState.bands,
                    intensityPercent = eqState.intensityPercent,
                    preampDb = eqState.projectedPreampDb,
                    tilt = eqState.tilt,
                    compact = true,
                    active = isOn,
                )
            }
        }
    }
}

@Composable
private fun SmartAudioSection() {
    val state = rememberPodsSlice(PodsUiState::toSmartAudioSlice)
    val supportedCapabilities = state.supportedCapabilities
    if (supportedCapabilities.isEmpty()) return
    val haptic = LocalHapticFeedback.current
    val enabled = state.isConnected
    Column(
        modifier = Modifier.alpha(if (enabled) 1f else 0.45f),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SectionLabel(stringResource(R.string.section_smart_audio))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            supportedCapabilities.forEach { capability ->
                when (capability) {
                    Capability.CONVERSATION_AWARENESS -> SmartChipTile(
                        icon = YoinSymbols.Mic,
                        label = stringResource(R.string.toggle_conversation_awareness),
                        checked = state.conversationalAwareness,
                        enabled = enabled,
                        onClick = {
                            if (!enabled) return@SmartChipTile
                            haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
                            PodsRepository.setConversationalAwareness(!state.conversationalAwareness)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    Capability.ADAPTIVE_VOLUME -> SmartChipTile(
                        icon = YoinSymbols.VolumeUp,
                        label = stringResource(R.string.toggle_personalized_volume),
                        checked = state.personalizedVolume,
                        enabled = enabled,
                        onClick = {
                            if (!enabled) return@SmartChipTile
                            haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
                            PodsRepository.setPersonalizedVolume(!state.personalizedVolume)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    Capability.LOUD_SOUND_REDUCTION -> SmartChipTile(
                        icon = YoinSymbols.Waves,
                        label = stringResource(R.string.toggle_loud_sound),
                        checked = state.loudSoundReduction,
                        enabled = enabled,
                        onClick = {
                            if (!enabled) return@SmartChipTile
                            haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
                            PodsRepository.setLoudSoundReduction(!state.loudSoundReduction)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun SmartChipTile(
    icon: ImageVector,
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        targetValue = if (enabled && checked) scheme.primaryContainer else scheme.surfaceContainer,
        animationSpec = YoinMotion.fastEffectsSpec(),
        label = "smartBg",
    )
    val fg by animateColorAsState(
        targetValue = if (enabled && checked) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
        animationSpec = YoinMotion.fastEffectsSpec(),
        label = "smartFg",
    )
    Surface(
        modifier = modifier
            .height(78.dp)
            .clip(ContinuousRoundedCornerShape(22.dp))
            .clickable(enabled = enabled) { onClick() },
        shape = ContinuousRoundedCornerShape(22.dp),
        color = bg,
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun FeatureBentoSection(
    onOpenControls: () -> Unit,
    onOpenHearing: () -> Unit,
) {
    val enabled = rememberPodsSlice { it.isConnected }
    Column(
        modifier = Modifier.alpha(if (enabled) 1f else 0.45f),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SectionLabel(stringResource(R.string.section_more))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BentoSquareCard(
                icon = YoinSymbols.Headphones,
                title = stringResource(R.string.entry_controls),
                subtitle = stringResource(R.string.entry_controls_sub),
                enabled = enabled,
                onClick = onOpenControls,
                modifier = Modifier.weight(1f),
            )
            BentoSquareCard(
                icon = YoinSymbols.Sparkle,
                title = stringResource(R.string.entry_hearing),
                subtitle = stringResource(R.string.entry_hearing_sub),
                enabled = enabled,
                onClick = onOpenHearing,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun BentoSquareCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .height(124.dp)
            .clip(ContinuousRoundedCornerShape(24.dp))
            .clickable(enabled = enabled) { onClick() },
        shape = ContinuousRoundedCornerShape(24.dp),
        color = scheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(ContinuousRoundedCornerShape(13.dp))
                        .background(scheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(imageVector = icon, contentDescription = null, tint = scheme.onSurface, modifier = Modifier.size(20.dp))
                }
                Icon(imageVector = YoinSymbols.ChevronRight, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun EntryRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    topRounded: Boolean,
    bottomRounded: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = when {
        topRounded && bottomRounded -> ContinuousRoundedCornerShape(22.dp)
        topRounded -> androidx.compose.foundation.shape.RoundedCornerShape(
            topStart = 22.dp, topEnd = 22.dp, bottomStart = 6.dp, bottomEnd = 6.dp,
        )
        bottomRounded -> androidx.compose.foundation.shape.RoundedCornerShape(
            topStart = 6.dp, topEnd = 6.dp, bottomStart = 22.dp, bottomEnd = 22.dp,
        )
        else -> ContinuousRoundedCornerShape(6.dp)
    }
    Surface(
        modifier = Modifier.fillMaxWidth().clip(shape).clickable { onClick() },
        shape = shape,
        color = scheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier.size(40.dp).clip(ContinuousRoundedCornerShape(14.dp)).background(scheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = scheme.onSurface, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(imageVector = YoinSymbols.ChevronRight, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(horizontal = 6.dp),
    )
}

internal fun supportedListeningModes(
    capabilities: Set<Capability>,
    allowOff: Boolean,
    currentMode: ListeningMode,
): List<ListeningMode> {
    if (Capability.LISTENING_MODE !in capabilities) return emptyList()
    return buildList {
        if (allowOff || currentMode == ListeningMode.OFF) {
            add(ListeningMode.OFF)
        }
        add(ListeningMode.TRANSPARENCY)
        if (Capability.ADAPTIVE_AUDIO in capabilities) {
            add(ListeningMode.ADAPTIVE)
        }
        add(ListeningMode.ANC)
    }
}

internal fun supportsAdaptiveStrengthSlider(
    capabilities: Set<Capability>,
    currentMode: ListeningMode,
): Boolean = Capability.ADAPTIVE_AUDIO in capabilities && currentMode == ListeningMode.ADAPTIVE

internal fun supportedSmartAudioCapabilities(capabilities: Set<Capability>): List<Capability> =
    listOf(
        Capability.CONVERSATION_AWARENESS,
        Capability.ADAPTIVE_VOLUME,
        Capability.LOUD_SOUND_REDUCTION,
    ).filter { it in capabilities }

private val ChargingBoltIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ChargingBolt",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(13.2f, 2.5f)
            lineTo(5.6f, 13.0f)
            horizontalLineTo(11.4f)
            lineTo(10.4f, 21.5f)
            lineTo(18.4f, 10.6f)
            horizontalLineTo(12.5f)
            close()
        }
    }.build()
}
