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
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.podspaw.R
import com.podspaw.audio.engine.AutoEqEngineStatus
import com.podspaw.audio.engine.AutoEqUiState
import com.podspaw.audio.eq.AutoEqProfile
import com.podspaw.audio.eq.PersonalTiltConfig
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.ConnectionState
import com.podspaw.data.DisconnectReason
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.data.AncRestriction
import com.podspaw.data.ancRestriction
import com.podspaw.data.dashboardMode
import com.podspaw.data.visibleMode
import com.podspaw.ui.theme.explanation
import com.podspaw.ui.components.HardwareSliderScope
import com.podspaw.data.SliderWriteCoalescer
import com.podspaw.feature.eq.FrCurveCanvas
import com.podspaw.protocol.AirPodsFormFactor
import com.podspaw.protocol.AirPodsModelSpec
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.Capability
import com.podspaw.protocol.ListeningMode
import com.podspaw.service.PodsService
import com.podspaw.service.ReconnectTarget
import com.podspaw.ui.components.BreathingModeStage
import com.podspaw.ui.components.CalmSectionLabel
import com.podspaw.ui.components.GroupedRowGap
import com.podspaw.ui.components.LocalBottomBarInset
import com.podspaw.ui.components.WidthClass
import com.podspaw.ui.components.centered
import com.podspaw.ui.components.isShortWindow
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.components.seam.seamGraphic
import com.podspaw.ui.components.seam.seamText
import com.podspaw.ui.components.seam.seamViewport
import com.podspaw.ui.components.topAndSideInsets
import com.podspaw.ui.components.widthClass
import com.podspaw.ui.shell.LocalPreviewPodsState
import com.podspaw.ui.shell.rememberAutoEqSlice
import com.podspaw.ui.shell.rememberPodsSlice
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.LocalPageBackdrop
import com.podspaw.ui.theme.YoinMotion
import com.podspaw.ui.theme.cardBorderColor
import com.podspaw.ui.theme.cardContainerColor
import com.podspaw.ui.theme.localizedFriendlyName
import com.podspaw.ui.theme.modeActivePillColors
import com.podspaw.ui.theme.nestedControlContainerColor
import com.podspaw.ui.theme.podsIsDark
import com.podspaw.ui.theme.rememberRichHaptics
import com.podspaw.ui.theme.withTabularFigures
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class DashboardStatus(val label: Int) {
    CONNECTED(R.string.status_connected),
    DATA_CONNECTED(R.string.status_data_ready),
    DISCONNECTED(R.string.status_disconnected),
}

@Immutable
internal data class HeroStageSlice(
    val status: DashboardStatus,
    val modeFailed: Boolean,
    val retryAudio: Boolean,
    val reconnectEnabled: Boolean,
    val disconnectReason: DisconnectReason,
    val previewDemoMode: Boolean,
    val listeningMode: ListeningMode,
    val restriction: AncRestriction?,
    val hasMode: Boolean,
    val model: AirPodsModelSpec,
    val allowOffListeningMode: Boolean,
    val deviceName: String,
    val reconnectTarget: ReconnectTarget?,
)

@Immutable
internal data class ListeningModeSlice(
    val isConnected: Boolean,
    val listeningMode: ListeningMode,
    val restriction: AncRestriction?,
    val confirmed: Boolean,
    val adaptiveStrength: Int,
    val capabilities: Set<Capability>,
    val allowOffListeningMode: Boolean,
)

@Immutable
internal data class BatteryBentoSlice(
    val formFactor: AirPodsFormFactor,
    val leftBattery: BatteryReading,
    val rightBattery: BatteryReading,
    val caseBattery: BatteryReading,
) {
    // Keep the card at one height when charging moves between components.
    val showChargingRow: Boolean
        get() = leftBattery.showCharging ||
            (formFactor != AirPodsFormFactor.MAX && (rightBattery.showCharging || caseBattery.showCharging))
}

private val BatteryReading.showCharging: Boolean get() = isAvailable && isCharging

@Immutable
internal data class QuickAutoEqSlice(
    val enabled: Boolean,
    val bypassed: Boolean,
    val inCallBypass: Boolean,
    val autoMatchOnHold: Boolean,
    val isProcessing: Boolean,
    val sampleRateHz: Int,
    val activeProfile: AutoEqProfile,
    val intensityPercent: Int,
    val tilt: PersonalTiltConfig,
)

@Immutable
internal data class SmartAudioSlice(
    val isConnected: Boolean,
    val conversationalAwareness: Boolean,
    val personalizedVolume: Boolean,
)

@Immutable
internal data class EntryPortalSlice(
    val isConnected: Boolean,
    val headTrackingEnabled: Boolean,
)

// A scan, a pending read or a cached case level alone must not change the home screen.
private val BatteryReading.live: Boolean get() = isAvailable && !historical

internal fun PodsUiState.toHeroStageSlice(): HeroStageSlice {
    val status = when {
        isConnected -> DashboardStatus.CONNECTED
        caseAtRest -> DashboardStatus.DISCONNECTED
        aacpConnected -> DashboardStatus.DATA_CONNECTED
        links.discovered && (leftBattery.live || rightBattery.live || caseBattery.live) ->
            DashboardStatus.DATA_CONNECTED
        else -> DashboardStatus.DISCONNECTED
    }
    val mode = dashboardMode
    val retryAudio = status == DashboardStatus.DATA_CONNECTED && offerAudioButton &&
        (links.musicUnavailable || dataOnly && (links.musicReleased || isConfirmedMax))
    val reconnect = status == DashboardStatus.DISCONNECTED && !caseAtRest &&
        connectionState != ConnectionState.CONNECTING && !links.requestingMusic
    return HeroStageSlice(
        status = status,
        retryAudio = retryAudio,
        reconnectEnabled = reconnect,
        disconnectReason = when {
            status != DashboardStatus.DISCONNECTED -> DisconnectReason.NONE
            disconnectReason == DisconnectReason.CONNECTION_FAILED -> DisconnectReason.NONE
            else -> disconnectReason
        },
        previewDemoMode = previewDemoMode,
        listeningMode = mode ?: ListeningMode.OFF,
        restriction = if (isConnected) ancRestriction else null,
        hasMode = mode != null,
        modeFailed = isConnected && listeningSync.modeFailed,
        model = model,
        allowOffListeningMode = isConnected && controls.allowOffListeningMode,
        deviceName = deviceName,
        reconnectTarget = if (retryAudio || reconnect) ReconnectTarget(this) else null,
    )
}

internal fun PodsUiState.toListeningModeSlice(): ListeningModeSlice = ListeningModeSlice(
    isConnected = isConnected,
    listeningMode = dashboardMode ?: ListeningMode.OFF,
    restriction = if (isConnected) ancRestriction else null,
    confirmed = isConnected && visibleMode != null,
    adaptiveStrength = adaptiveStrength,
    capabilities = model.capabilities,
    allowOffListeningMode = controls.allowOffListeningMode,
)

internal fun PodsUiState.toBatteryBentoSlice(): BatteryBentoSlice = BatteryBentoSlice(
    formFactor = model.formFactor,
    leftBattery = displayLeftBattery,
    rightBattery = displayRightBattery,
    caseBattery = displayCaseBattery,
)

internal fun AutoEqUiState.toQuickAutoEqSlice(): QuickAutoEqSlice = QuickAutoEqSlice(
    enabled = enabled,
    bypassed = bypassed,
    inCallBypass = inCallBypass,
    autoMatchOnHold = autoMatchOnHold,
    isProcessing = isEffectivelyActive && (engineStatus is AutoEqEngineStatus.Active ||
        engineStatus == AutoEqEngineStatus.DegradedLegacyFallback),
    sampleRateHz = projectedSampleRateHz,
    activeProfile = activeProfile,
    intensityPercent = intensityPercent,
    tilt = tilt,
)

internal fun PodsUiState.toSmartAudioSlice(): SmartAudioSlice = SmartAudioSlice(
    isConnected = isConnected,
    conversationalAwareness = conversationalAwareness,
    personalizedVolume = personalizedVolume,
)

internal fun PodsUiState.toEntryPortalSlice(): EntryPortalSlice = EntryPortalSlice(
    isConnected = isConnected,
    headTrackingEnabled = controls.headTrackingEnabled,
)

@Composable
fun DashboardScreen(
    onOpenEq: () -> Unit,
    onOpenControls: () -> Unit,
    onOpenOneBudSettings: () -> Unit = onOpenControls,
    stageVisible: Boolean = true,
) {
    val wc = widthClass()
    val shortWindow = isShortWindow()
    val bottomInset = LocalBottomBarInset.current
    val leftState = rememberLazyListState()
    val rightState = rememberLazyListState()
    val phoneScrollState = rememberScrollState()
    val hintScope = rememberCoroutineScope()
    val modeHint = remember(hintScope) { ModeHintState(hintScope) }
    // The pinned header and the stage can enter composition on different frames.
    val hero = rememberPodsSlice(PodsUiState::toHeroStageSlice)
    val caps = hero.model.capabilities
    val smartAudioCaps = remember(caps) { supportedSmartAudioCapabilities(caps) }

    val setQuickEqEnabled: (Boolean) -> Unit = toggle@{ enabled ->
        if (!PodsRepository.state.value.mediaAvailable) return@toggle
        PodsRepository.autoEq.setQuickEnabled(enabled)
        AppSettings.set(AppSettings.autoEqBypassed, !enabled)
        if (enabled && PodsRepository.autoEq.state.value.enabled) {
            AppSettings.set(AppSettings.autoEqEnabled, true)
        }
        PodsRepository.notifySettingsChanged()
    }

    if (wc == WidthClass.Expanded || shortWindow) {
        val outerPadH = if (shortWindow) 16.dp else 28.dp
        val gap = if (shortWindow) 14.dp else 24.dp
        val contentPadding = PaddingValues(top = if (shortWindow) 6.dp else 22.dp, bottom = bottomInset + 20.dp)
        val spacing = Arrangement.spacedBy(if (shortWindow) 8.dp else 18.dp)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .observeModeHintActivity(modeHint)
                .topAndSideInsets()
                .padding(horizontal = outerPadH),
        ) {
            CalmHomeHeader(
                slice = hero,
                compact = shortWindow,
                modifier = Modifier.padding(
                    top = if (shortWindow) 2.dp else 6.dp,
                    bottom = if (shortWindow) 2.dp else 4.dp,
                ),
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                LazyColumn(
                    state = leftState,
                    modifier = Modifier.weight(1.05f).fillMaxHeight().seamViewport(leftState),
                    contentPadding = contentPadding,
                    verticalArrangement = spacing,
                ) {
                    item(key = "stage") {
                        CalmModeStageSection(
                            hero, compact = shortWindow, stageVisible = stageVisible,
                            hint = modeHint, onOpenControls = onOpenOneBudSettings,
                        )
                    }
                    if (shortWindow) {
                        item(key = "features") { FeatureEntrySection(onOpenControls = onOpenControls) }
                    } else {
                        item(key = "battery") { QuietBatterySection() }
                    }
                }
                LazyColumn(
                    state = rightState,
                    modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(rightState),
                    contentPadding = contentPadding,
                    verticalArrangement = spacing,
                ) {
                    // In phone landscape the dock covers the bottom of the mode column.
                    // Keep the whole battery row visible even with an adaptive slider or hint.
                    if (shortWindow) item(key = "battery") { QuietBatterySection(compact = true) }
                    item(key = "quick_eq") {
                        QuickAutoEqRow(
                            onOpenEq = onOpenEq,
                            onSetQuickEnabled = setQuickEqEnabled,
                            compact = shortWindow,
                        )
                    }
                    if (smartAudioCaps.isNotEmpty()) {
                        item(key = "smart_audio") { SmartAudioSection(smartAudioCaps, compact = shortWindow) }
                    }
                    if (!shortWindow) item(key = "features") { FeatureEntrySection(onOpenControls = onOpenControls) }
                }
            }
        }
    } else {
        // Fixed non-scrolling phone layout when content fits the viewport (standard phones),
        // automatically unlocking vertical scroll with a pinned header + seam when content overflows
        // (e.g. Adaptive strength slider open, split-screen, or larger font scales).
        val config = LocalConfiguration.current
        val tightPhone = config.screenHeightDp < 840 || config.screenWidthDp < 380
        Column(
            modifier = Modifier
                .fillMaxSize()
                .observeModeHintActivity(modeHint)
                .readingWidth(max = 720.dp)
                .topAndSideInsets(),
        ) {
            CalmHomeHeader(
                slice = hero,
                compact = false,
                modifier = Modifier.padding(
                    start = 16.dp,
                    end = 16.dp,
                    top = if (tightPhone) 4.dp else 6.dp,
                    bottom = if (tightPhone) 2.dp else 4.dp,
                ),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .seamViewport(phoneScrollState)
                    .verticalScroll(phoneScrollState, enabled = phoneScrollState.maxValue > 0)
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        top = if (tightPhone) 18.dp else 22.dp,
                        bottom = bottomInset + if (tightPhone) 12.dp else 14.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(if (tightPhone) 14.dp else 16.dp),
            ) {
                CalmModeStageSection(
                    hero, compact = false, stageVisible = stageVisible,
                    hint = modeHint, onOpenControls = onOpenOneBudSettings,
                )
                QuietBatterySection()
                QuickAutoEqRow(
                    onOpenEq = onOpenEq,
                    onSetQuickEnabled = setQuickEqEnabled,
                )
                if (smartAudioCaps.isNotEmpty()) {
                    SmartAudioSection(supportedCapabilities = smartAudioCaps)
                }
                FeatureEntrySection(onOpenControls = onOpenControls)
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

/** H1 calm two-line header: one tiny connection dot + status text, then the device name. */
@Composable
private fun CalmHomeHeader(
    slice: HeroStageSlice,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val richHaptics = rememberRichHaptics()
    val dotColor by animateColorAsState(
        targetValue = when (slice.status) {
            DashboardStatus.CONNECTED, DashboardStatus.DATA_CONNECTED ->
                if (slice.previewDemoMode) scheme.tertiary else Color(0xFF4CC38A)
            DashboardStatus.DISCONNECTED -> scheme.outline
        },
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "headerDotColor",
    )
    val statusText = stringResource(slice.status.label)
    val title = slice.deviceName.ifBlank { stringResource(R.string.dashboard_device_name) }

    val titleStyle = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                )
            }
            Text(
                text = title,
                style = titleStyle,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (slice.previewDemoMode) {
            TextButton(
                onClick = {
                    richHaptics.liftOff()
                    PodsRepository.toggleDemoPreview()
                },
            ) {
                Text(
                    text = stringResource(R.string.action_exit_demo),
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.primary,
                )
            }
        }
    }
}

/** S1 breathing mode stage floating directly on the page wash, plus mode controls / disconnected CTA. */
@Composable
private fun CalmModeStageSection(
    slice: HeroStageSlice,
    compact: Boolean,
    stageVisible: Boolean,
    hint: ModeHintState,
    onOpenControls: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isPreview = LocalPreviewPodsState.current != null
    if (!isPreview) {
        val status = stringResource(slice.status.label)
        LaunchedEffect(status) {
            if (com.podspaw.data.DiagnosticsLog.isEnabled) {
                com.podspaw.data.DiagnosticsLog.log("Dashboard", "Composed $status")
            }
        }
    }
    val auraTintEnabled by AppSettings.ancAuraTint.state.collectAsState()
    val scheme = MaterialTheme.colorScheme
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    val haptic = LocalHapticFeedback.current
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
        val newlyGranted = granted && !btGranted
        btGranted = granted
        btDenied = !granted
        if (newlyGranted) PodsService.startIfNeeded(context)
    }

    if (!isPreview) {
        DisposableEffect(lifecycleOwner, context) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    val nowGranted = PodsService.hasBluetoothPermissions(context)
                    val wasMissing = !btGranted
                    btGranted = nowGranted
                    if (nowGranted) {
                        btDenied = false
                        if (wasMissing && AppSettings.onboardingCompleted.value) {
                            PodsService.startIfNeeded(context)
                        }
                    }
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
    }

    val connected = slice.status == DashboardStatus.CONNECTED
    val disconnectReason = if (!isPreview && !btGranted) {
        DisconnectReason.MISSING_PERMISSION
    } else {
        slice.disconnectReason
    }
    val supportedModes = supportedListeningModes(
        capabilities = slice.model.capabilities,
        allowOff = slice.allowOffListeningMode,
        currentMode = slice.listeningMode,
    )
    LaunchedEffect(slice.restriction) { hint.onRestrictionChanged(slice.restriction) }
    val stageLabel = when {
        !slice.hasMode || supportedModes.isEmpty() -> stringResource(slice.status.label)
        else -> when (slice.listeningMode) {
            ListeningMode.OFF -> stringResource(R.string.mode_off)
            ListeningMode.TRANSPARENCY -> stringResource(R.string.mode_transparency_short)
            ListeningMode.ADAPTIVE -> stringResource(R.string.mode_adaptive)
            ListeningMode.ANC -> stringResource(R.string.mode_anc_short)
        }
    }

    val config = LocalConfiguration.current
    val tightHero = compact || config.screenWidthDp < 380 || config.screenHeightDp < 840
    val stageSize = when {
        compact -> 148.dp
        tightHero -> 176.dp
        else -> 208.dp
    }
    val maxModeLabelLength = listOf(
        stringResource(R.string.mode_off),
        stringResource(R.string.mode_transparency_short),
        stringResource(R.string.mode_adaptive),
        stringResource(R.string.mode_anc_short),
    ).maxOf { it.length }
    val modeColWidth = verticalModeColumnWidth(maxLabelLength = maxModeLabelLength, compact = tightHero)

    val guidanceText = when (disconnectReason) {
        DisconnectReason.MISSING_PERMISSION ->
            stringResource(R.string.disconnect_missing_permission_desc)
        DisconnectReason.BLUETOOTH_OFF ->
            stringResource(R.string.disconnect_bluetooth_off_desc)
        DisconnectReason.NO_PAIRED_DEVICE ->
            stringResource(R.string.disconnect_no_paired_desc)
        DisconnectReason.CONNECTION_FAILED, DisconnectReason.NONE -> null
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(if (tightHero) 12.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = stageSize),
                contentAlignment = Alignment.Center,
            ) {
                BreathingModeStage(
                    mode = slice.listeningMode,
                    visible = stageVisible,
                    modeLabel = stageLabel,
                    swipeFrom = slice.listeningMode,
                    connected = connected,
                    auraTintEnabled = auraTintEnabled,
                    availableModes = supportedModes,
                    disabledModes = supportedModes.filter { slice.restriction?.blocks(it) == true }.toSet(),
                    onSelectMode = { PodsRepository.setListeningMode(it) },
                    size = stageSize,
                    modifier = Modifier.seamGraphic(),
                )
            }

            Box(
                modifier = Modifier
                    .width(modeColWidth)
                    .heightIn(min = stageSize),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    connected -> ModeControlStack(compact = tightHero, onExplain = hint::show)
                    slice.status == DashboardStatus.DATA_CONNECTED && !slice.retryAudio -> Text(
                        text = stringResource(R.string.battery_auto_update),
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    else -> {
                        val (ctaLabel, ctaAction) = when (disconnectReason) {
                            DisconnectReason.MISSING_PERMISSION -> if (btDenied) {
                                stringResource(R.string.action_open_app_settings) to { openDashboardAppSettings(context) }
                            } else {
                                stringResource(R.string.action_grant_permission) to {
                                    btLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.BLUETOOTH_CONNECT,
                                            Manifest.permission.BLUETOOTH_SCAN,
                                        ),
                                    )
                                }
                            }
                            DisconnectReason.BLUETOOTH_OFF,
                            DisconnectReason.NO_PAIRED_DEVICE,
                            -> stringResource(R.string.action_open_bt_settings) to { openDashboardBluetoothSettings(context) }
                            DisconnectReason.CONNECTION_FAILED,
                            DisconnectReason.NONE,
                            -> stringResource(
                                if (slice.retryAudio) R.string.action_connect_audio else R.string.action_reconnect,
                            ) to {
                                val target = slice.reconnectTarget
                                if (target != null) PodsService.requestReconnect(context, target)
                            }
                        }
                        FilledTonalButton(
                            onClick = {
                                richHaptics.liftOff()
                                ctaAction()
                            },
                            enabled = slice.retryAudio || slice.reconnectEnabled || disconnectReason != DisconnectReason.NONE,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = ctaLabel,
                                style = MaterialTheme.typography.labelMedium.centered(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        ModeHintBanner(visible = hint.visible, reason = hint.reason) {
            hint.dismiss()
            if (isPreview || PodsRepository.state.value.isConnected) onOpenControls()
        }
        if (connected) {
            if (slice.modeFailed && !hint.visible) {
                Text(
                    text = stringResource(R.string.listening_failure_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
            AdaptiveStrengthSliderStrip(compact = tightHero)
        } else if (slice.status == DashboardStatus.DISCONNECTED && guidanceText != null) {
            Text(
                text = guidanceText,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp, start = 8.dp, end = 8.dp),
            )
        }
    }
}

/** Vertical connected listening-mode button stack aligned beside the BreathingModeStage. */
@Composable
private fun ModeControlStack(compact: Boolean, onExplain: (AncRestriction) -> Unit) {
    val slice = rememberPodsSlice(PodsUiState::toListeningModeSlice)
    val auraTintEnabled by AppSettings.ancAuraTint.state.collectAsState()
    val scheme = MaterialTheme.colorScheme
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    val haptic = LocalHapticFeedback.current
    val supportedModes = supportedListeningModes(
        capabilities = slice.capabilities,
        allowOff = slice.allowOffListeningMode,
        currentMode = slice.listeningMode,
    )
    if (supportedModes.isEmpty()) return
    val (activeBg, activeFg) = modeActivePillColors(
        mode = slice.listeningMode,
        connected = slice.isConnected,
        ancAuraTint = auraTintEnabled,
        scheme = scheme,
        dark = dark,
    )
    val inactiveBg = scheme.cardContainerColor(dark)
    val inactiveBorder = BorderStroke(1.dp, scheme.cardBorderColor(dark))
    val buttonHeight = when {
        compact && supportedModes.size >= 4 -> 40.dp
        supportedModes.size >= 4 -> 44.dp
        compact -> 42.dp
        else -> 46.dp
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(GroupedRowGap, Alignment.CenterVertically),
    ) {
        supportedModes.forEachIndexed { index, mode ->
            val checked = slice.isConnected && slice.listeningMode == mode
            val label = when (mode) {
                ListeningMode.OFF -> stringResource(R.string.mode_off)
                ListeningMode.TRANSPARENCY -> stringResource(R.string.mode_transparency_short)
                ListeningMode.ADAPTIVE -> stringResource(R.string.mode_adaptive)
                ListeningMode.ANC -> stringResource(R.string.mode_anc_short)
            }
            if (slice.restriction?.blocks(mode) == true) {
                val reason = stringResource(slice.restriction.explanation)
                Surface(
                    onClick = { onExplain(slice.restriction) },
                    shape = verticalModeButtonShapes(index, supportedModes.size).shape,
                    color = if (checked) lerp(inactiveBg, activeBg, 0.27f) else inactiveBg,
                    border = if (checked) null else inactiveBorder,
                    modifier = Modifier.fillMaxWidth().height(buttonHeight).semantics {
                        selected = checked
                        stateDescription = reason
                    },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(label, style = MaterialTheme.typography.labelLarge.centered(),
                            color = scheme.onSurfaceVariant.copy(alpha = if (checked) 0.90f else 0.46f))
                    }
                }
                return@forEachIndexed
            }
            ToggleButton(
                checked = checked,
                onCheckedChange = {
                    haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
                    PodsRepository.setListeningMode(mode)
                },
                shapes = verticalModeButtonShapes(index, supportedModes.size),
                border = if (checked) null else inactiveBorder,
                colors = ToggleButtonDefaults.toggleButtonColors(
                    containerColor = inactiveBg,
                    contentColor = scheme.onSurfaceVariant,
                    checkedContainerColor = activeBg,
                    checkedContentColor = activeFg,
                ),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.fillMaxWidth().height(buttonHeight),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.centered(),
                    fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Inline borderless Adaptive strength slider isolated in its own slice below the mode hero. */
@Composable
private fun AdaptiveStrengthSliderStrip(compact: Boolean) =
    HardwareSliderScope<Int>({ strength ->
        val current = PodsRepository.state.value.toListeningModeSlice()
        if (current.confirmed && current.listeningMode == ListeningMode.ADAPTIVE) {
            PodsRepository.setAdaptiveStrength(strength)
        }
    }) { coalescer ->
        AdaptiveStrengthContent(compact, coalescer)
    }

@Composable
private fun AdaptiveStrengthContent(compact: Boolean, coalescer: SliderWriteCoalescer<Int>) {
    val slice = rememberPodsSlice(PodsUiState::toListeningModeSlice)
    val scheme = MaterialTheme.colorScheme
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    // Critically damped effects spring + symmetric top padding keeps spacing optically balanced
    // between the floating mode stage above and the battery card below without any outer box border.
    AnimatedVisibility(
        visible = slice.confirmed && supportsAdaptiveStrengthSlider(slice.capabilities, slice.listeningMode),
        enter = expandVertically(
            animationSpec = YoinMotion.smoothSpatialNoBounceSpec(),
            expandFrom = Alignment.Top,
        ) + fadeIn(YoinMotion.defaultEffectsSpec()),
        exit = shrinkVertically(
            animationSpec = YoinMotion.smoothSpatialNoBounceSpec(),
            shrinkTowards = Alignment.Top,
        ) + fadeOut(YoinMotion.fastEffectsSpec()),
    ) {
        val haptic = LocalHapticFeedback.current
        var localStrength by remember { mutableIntStateOf(slice.adaptiveStrength) }
        var isDragging by remember { mutableStateOf(false) }
        LaunchedEffect(slice.adaptiveStrength, isDragging) {
            if (!isDragging) localStrength = slice.adaptiveStrength
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 6.dp,
                    end = 6.dp,
                    top = if (compact) 8.dp else 12.dp,
                )
                .graphicsLayer(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.adaptive_strength),
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
            )
            Slider(
                value = localStrength.toFloat(),
                onValueChange = { raw ->
                    val next = snapAdaptiveStrength(raw)
                    val enteredDetent = next == ADAPTIVE_STRENGTH_DEFAULT && localStrength != ADAPTIVE_STRENGTH_DEFAULT
                    isDragging = true
                    if (next != localStrength) {
                        localStrength = next
                        coalescer.onValueChanged(next)
                        if (enteredDetent) {
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        }
                    }
                },
                onValueChangeFinished = {
                    isDragging = false
                    coalescer.onValueChangeFinished(localStrength)
                },
                valueRange = 0f..100f,
                colors = SliderDefaults.colors(inactiveTrackColor = scheme.nestedControlContainerColor(dark)),
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "$localStrength",
                style = MaterialTheme.typography.labelLarge.withTabularFigures(),
                color = scheme.onSurface,
            )
        }
    }
}

/** Sleek column width for the vertical listening-mode buttons beside the large mode emblem. */
internal fun verticalModeColumnWidth(maxLabelLength: Int, compact: Boolean): Dp = when {
    maxLabelLength <= 4 -> if (compact) 98.dp else 108.dp
    else -> if (compact) 122.dp else 132.dp
}

/** Vertical connected button shapes matching Yoin/PodsPaw tonal groups; checked morphs into a pill. */
internal fun verticalModeButtonShapes(index: Int, count: Int): ToggleButtonShapes {
    val restShape = when {
        count <= 1 -> RoundedCornerShape(20.dp)
        index == 0 -> RoundedCornerShape(
            topStart = 20.dp,
            topEnd = 20.dp,
            bottomStart = 6.dp,
            bottomEnd = 6.dp,
        )
        index == count - 1 -> RoundedCornerShape(
            topStart = 6.dp,
            topEnd = 6.dp,
            bottomStart = 20.dp,
            bottomEnd = 20.dp,
        )
        else -> RoundedCornerShape(6.dp)
    }
    return ToggleButtonShapes(
        shape = restShape,
        pressedShape = RoundedCornerShape(12.dp),
        checkedShape = CircleShape,
    )
}

/** Calm tonal battery readout card (no decorative icons or emoji). */
@Composable
private fun QuietBatterySection(compact: Boolean = false) {
    val slice = rememberPodsSlice(PodsUiState::toBatteryBentoSlice)
    val content = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = if (compact) 9.dp else 15.dp)
    val gap = if (compact) 2.dp else 5.dp
    val scheme = MaterialTheme.colorScheme
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ContinuousRoundedCornerShape(24.dp),
        color = scheme.cardContainerColor(dark),
        border = BorderStroke(1.dp, scheme.cardBorderColor(dark)),
    ) {
        if (slice.formFactor == AirPodsFormFactor.MAX) {
            QuietBatteryColumn(
                label = stringResource(R.string.section_battery),
                reading = slice.leftBattery,
                gap = gap,
                dark = dark,
                showChargingRow = slice.showChargingRow,
                modifier = content,
            )
        } else {
            Row(
                modifier = content,
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.Top,
            ) {
                QuietBatteryColumn(
                    label = stringResource(R.string.battery_left),
                    reading = slice.leftBattery,
                    gap = gap,
                    dark = dark,
                    showChargingRow = slice.showChargingRow,
                    modifier = Modifier.weight(1f),
                )
                QuietBatteryColumn(
                    label = stringResource(R.string.battery_right),
                    reading = slice.rightBattery,
                    gap = gap,
                    dark = dark,
                    showChargingRow = slice.showChargingRow,
                    modifier = Modifier.weight(1f),
                )
                QuietBatteryColumn(
                    label = stringResource(R.string.battery_case),
                    reading = slice.caseBattery,
                    gap = gap,
                    dark = dark,
                    showChargingRow = slice.showChargingRow,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun QuietBatteryColumn(
    label: String,
    reading: BatteryReading,
    gap: Dp,
    dark: Boolean,
    showChargingRow: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val level = if (reading.isAvailable) reading.level else 0
    val progress by animateFloatAsState(
        targetValue = (level / 100f).coerceIn(0f, 1f),
        animationSpec = YoinMotion.defaultSpatialSpec(),
        label = "quietBatteryLevel",
    )
    val fillColor = when {
        reading.historical -> scheme.onSurfaceVariant.copy(alpha = 0.44f)
        !reading.isAvailable -> scheme.nestedControlContainerColor(dark)
        level <= 15 -> scheme.error
        else -> scheme.primary
    }
    val history = stringResource(R.string.last_case_level)
    Column(modifier = if (reading.historical) modifier.semantics { stateDescription = history } else modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
        )
        Spacer(Modifier.height(gap))
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = reading.percentage.removeSuffix("%"),
                style = MaterialTheme.typography.headlineSmall.withTabularFigures(),
                fontWeight = FontWeight.SemiBold,
                color = if (reading.historical) scheme.onSurfaceVariant.copy(alpha = 0.68f) else scheme.onSurface,
            )
            if (reading.isAvailable) {
                Text(
                    text = "%",
                    style = MaterialTheme.typography.labelSmall.withTabularFigures(),
                    color = scheme.onSurfaceVariant.copy(alpha = if (reading.historical) 0.68f else 1f),
                    modifier = Modifier.padding(bottom = 3.dp),
                )
            }
        }
        Spacer(Modifier.height(gap))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(scheme.nestedControlContainerColor(dark)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(fillColor),
            )
        }
        AnimatedVisibility(
            visible = showChargingRow,
            enter = expandVertically(
                animationSpec = YoinMotion.smoothSpatialNoBounceSpec(),
                expandFrom = Alignment.Top,
            ) + fadeIn(YoinMotion.defaultEffectsSpec()),
            exit = shrinkVertically(
                animationSpec = YoinMotion.smoothSpatialNoBounceSpec(),
                shrinkTowards = Alignment.Top,
            ),
        ) {
            // Only the text changes while another component keeps this row open.
            Crossfade(
                targetState = reading.showCharging,
                animationSpec = YoinMotion.fastEffectsSpec(),
                label = "chargingLabel",
            ) { charging ->
                Text(
                    text = if (charging) stringResource(R.string.status_charging) else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.primary,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    modifier = Modifier.padding(top = gap),
                )
            }
        }
    }
}

/** Calm Auto-EQ row: overline, target name, tiny curve preview, and Switch (zero decorative icon). */
@Composable
private fun QuickAutoEqRow(
    onOpenEq: () -> Unit,
    onSetQuickEnabled: (Boolean) -> Unit,
    compact: Boolean = false,
) {
    val eqSlice = rememberAutoEqSlice(AutoEqUiState::toQuickAutoEqSlice)
    val scheme = MaterialTheme.colorScheme
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    val readOnly = !rememberPodsSlice(PodsUiState::mediaAvailable)
    val isOn = !readOnly && eqSlice.enabled && !eqSlice.bypassed && !eqSlice.inCallBypass
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ContinuousRoundedCornerShape(24.dp))
            .clickable(enabled = !readOnly) { onOpenEq() }
            .alpha(if (readOnly) 0.45f else 1f),
        shape = ContinuousRoundedCornerShape(24.dp),
        color = scheme.cardContainerColor(dark),
        border = BorderStroke(1.dp, scheme.cardBorderColor(dark)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = if (compact) 5.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f).seamText()) {
                Text(
                    text = stringResource(R.string.tab_eq),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
                Text(
                    text = if (isOn && eqSlice.autoMatchOnHold) stringResource(R.string.eq_hold_short)
                        else eqSlice.activeProfile.localizedFriendlyName(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .width(68.dp)
                    .height(28.dp),
            ) {
                FrCurveCanvas(
                    bands = eqSlice.activeProfile.bands,
                    intensityPercent = eqSlice.intensityPercent,
                    tilt = eqSlice.tilt,
                    couplingClass = eqSlice.activeProfile.couplingClass,
                    compact = true,
                    sampleRateHz = eqSlice.sampleRateHz,
                    active = isOn && eqSlice.isProcessing,
                )
            }
            Switch(
                checked = isOn,
                enabled = !readOnly && !eqSlice.inCallBypass,
                onCheckedChange = onSetQuickEnabled,
            )
        }
    }
}

/** Smart audio as one calm connected text-only toggle group (zero icons, zero dots). */
@Composable
private fun SmartAudioSection(
    supportedCapabilities: List<Capability>,
    compact: Boolean = false,
) {
    if (supportedCapabilities.isEmpty()) return
    val slice = rememberPodsSlice(PodsUiState::toSmartAudioSlice)
    val haptic = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    val enabled = slice.isConnected
    val inactiveBg = scheme.cardContainerColor(dark)
    val inactiveBorder = BorderStroke(1.dp, scheme.cardBorderColor(dark))
    val section = stringResource(R.string.section_smart_audio)
    Column(
        modifier = Modifier.alpha(if (enabled) 1f else 0.45f),
    ) {
        if (!compact) CalmSectionLabel(section)
        Row(
            modifier = Modifier.fillMaxWidth().then(if (compact) Modifier.semantics { contentDescription = section } else Modifier),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            supportedCapabilities.forEachIndexed { index, capability ->
                val (label, checked, setChecked) = when (capability) {
                    Capability.CONVERSATION_AWARENESS -> Triple<String, Boolean, (Boolean) -> Unit>(
                        stringResource(R.string.toggle_conversation_awareness),
                        slice.conversationalAwareness,
                        { next -> PodsRepository.setConversationalAwareness(next) },
                    )
                    Capability.ADAPTIVE_VOLUME -> Triple<String, Boolean, (Boolean) -> Unit>(
                        stringResource(R.string.toggle_personalized_volume),
                        slice.personalizedVolume,
                        { next -> PodsRepository.setPersonalizedVolume(next) },
                    )
                    else -> return@forEachIndexed
                }
                val shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    supportedCapabilities.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                }
                ToggleButton(
                    checked = checked,
                    enabled = enabled,
                    onCheckedChange = { next ->
                        if (!enabled) return@ToggleButton
                        haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
                        setChecked(next)
                    },
                    shapes = shapes,
                    border = if (checked) null else inactiveBorder,
                    colors = ToggleButtonDefaults.toggleButtonColors(
                        containerColor = inactiveBg,
                        contentColor = scheme.onSurfaceVariant,
                        checkedContainerColor = scheme.primary,
                        checkedContentColor = scheme.onPrimary,
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f).height(46.dp),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.centered(),
                        fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Quiet full-width text-only entry block (zero icons, zero arrows/chevrons). */
@Composable
private fun FeatureEntrySection(
    onOpenControls: () -> Unit,
) {
    val slice = rememberPodsSlice(PodsUiState::toEntryPortalSlice)
    val enabled = slice.isConnected
    val controlsSub = if (slice.headTrackingEnabled) {
        stringResource(R.string.controls_head_tracking)
    } else {
        stringResource(R.string.entry_controls_sub)
    }
    QuietEntryBlock(
        title = stringResource(R.string.entry_controls),
        subtitle = controlsSub,
        enabled = enabled,
        onClick = onOpenControls,
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f),
    )
}

@Composable
private fun QuietEntryBlock(
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    Surface(
        modifier = modifier
            .clip(ContinuousRoundedCornerShape(24.dp))
            .clickable(enabled = enabled) { onClick() },
        shape = ContinuousRoundedCornerShape(24.dp),
        color = scheme.cardContainerColor(dark),
        border = BorderStroke(1.dp, scheme.cardBorderColor(dark)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp)
                .seamText(),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Balanced button weight for listening mode segments:
 * short CJK/Latin labels (<= 4 chars, e.g. "关闭", "通透", "自适应", "降噪", "Off", "ANC")
 * get equal width (1f), while longer English labels like "Transparency" expand smoothly to avoid clipping.
 */
internal fun listeningModeButtonWeight(label: String): Float =
    if (label.length <= 4) 1f else (0.72f + label.length * 0.06f).coerceIn(1f, 1.50f)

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

internal const val ADAPTIVE_STRENGTH_DEFAULT = 50
internal const val ADAPTIVE_STRENGTH_SNAP_RADIUS = 2.5f

/**
 * Quantizes raw Adaptive strength slider input (`0f..100f`) into `0..100` with a 50% center
 * magnetic detent matching the ~2.5% half-width snap zone of the Auto-EQ personal-tilt sliders.
 */
internal fun snapAdaptiveStrength(raw: Float): Int {
    val clamped = raw.coerceIn(0f, 100f)
    return if (abs(clamped - ADAPTIVE_STRENGTH_DEFAULT) <= ADAPTIVE_STRENGTH_SNAP_RADIUS) {
        ADAPTIVE_STRENGTH_DEFAULT
    } else {
        clamped.roundToInt()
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
    ).filter { it in capabilities }
