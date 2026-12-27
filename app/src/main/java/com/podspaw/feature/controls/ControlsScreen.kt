package com.podspaw.feature.controls

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.podspaw.R
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.data.SliderWriteCoalescer
import com.podspaw.data.StemPressAction
import com.podspaw.protocol.AirPodsFormFactor
import com.podspaw.protocol.AirPodsModelSpec
import com.podspaw.protocol.Capability
import com.podspaw.protocol.HeadGesture
import com.podspaw.ui.components.CalmSectionLabel
import com.podspaw.ui.components.CalmSubPageHeader
import com.podspaw.ui.components.GroupedActionRow
import com.podspaw.ui.components.GroupedMultiToggleRow
import com.podspaw.ui.components.GroupedRowGap
import com.podspaw.ui.components.GroupedSegmentedRow
import com.podspaw.ui.components.GroupedSliderRow
import com.podspaw.ui.components.GroupedSwitchRow
import com.podspaw.ui.components.SheetButtonLabel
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
import com.podspaw.ui.shell.LocalPreviewPodsState
import com.podspaw.ui.shell.rememberPodsSlice
import kotlin.math.roundToInt

@Immutable
internal data class StemsAndCallsSlice(
    val leftPressAndHold: StemPressAction,
    val rightPressAndHold: StemPressAction,
    val listeningCycleMask: Int,
    val answerCallAction: Int,
    val muteCallAction: Int,
    val endCallAction: Int,
    val micMode: Int,
    val pressSpeed: Int,
    val holdDuration: Int,
    val chimeVolume: Int = 80,
    val volumeSwipe: Boolean,
    val volumeSwipeSpeed: Int,
    val model: AirPodsModelSpec,
)

@Immutable
internal data class DeviceNameSlice(
    val deviceName: String,
)

@Immutable
internal data class HeadOrientationSlice(
    val pitchDeg: Float,
    val yawDeg: Float,
    val rollDeg: Float,
    val calibrated: Boolean,
    val trackingEnabled: Boolean,
    val headGesturesEnabled: Boolean,
    val lastHeadGesture: HeadGesture?,
    val showHeadTrackingAndGestures: Boolean,
)

@Immutable
internal data class AccessibilitySwitchesSlice(
    val ancWithOneBud: Boolean,
    val crownRotationReversed: Boolean,
    val pauseOnSleep: Boolean,
    val allowOffListeningMode: Boolean,
    val optimizedBatteryCharging: Boolean = true,
    val ppeWorkspaceProtection: Boolean = false,
    val model: AirPodsModelSpec,
)

internal fun PodsUiState.toStemsAndCallsSlice(): StemsAndCallsSlice = StemsAndCallsSlice(
    leftPressAndHold = controls.leftPressAndHold,
    rightPressAndHold = controls.rightPressAndHold,
    listeningCycleMask = controls.listeningCycleMask,
    answerCallAction = controls.answerCallAction,
    muteCallAction = controls.muteCallAction,
    endCallAction = controls.endCallAction,
    micMode = controls.micMode,
    pressSpeed = controls.pressSpeed,
    holdDuration = controls.holdDuration,
    chimeVolume = controls.chimeVolume,
    volumeSwipe = controls.volumeSwipe,
    volumeSwipeSpeed = controls.volumeSwipeSpeed,
    model = model,
)

internal fun PodsUiState.toDeviceNameSlice(): DeviceNameSlice = DeviceNameSlice(deviceName = deviceName)

internal fun PodsUiState.toHeadOrientationSlice(): HeadOrientationSlice = HeadOrientationSlice(
    pitchDeg = controls.headPitchDeg,
    yawDeg = controls.headYawDeg,
    rollDeg = controls.headRollDeg,
    calibrated = controls.headCalibrated,
    trackingEnabled = controls.headTrackingEnabled,
    headGesturesEnabled = controls.headGesturesEnabled,
    lastHeadGesture = controls.lastHeadGesture,
    showHeadTrackingAndGestures = controlsVisibilityFor(model).showHeadTrackingAndGestures,
)

internal fun PodsUiState.toAccessibilitySwitchesSlice(): AccessibilitySwitchesSlice = AccessibilitySwitchesSlice(
    ancWithOneBud = controls.ancWithOneBud,
    crownRotationReversed = controls.crownRotationReversed,
    pauseOnSleep = controls.pauseOnSleep,
    allowOffListeningMode = controls.allowOffListeningMode,
    optimizedBatteryCharging = controls.optimizedBatteryCharging,
    ppeWorkspaceProtection = controls.ppeWorkspaceProtection,
    model = model,
)

@Composable
fun ControlsScreen(
    onBack: () -> Unit,
    onOpenHeadTracking: () -> Unit,
    onOpenStemTiming: () -> Unit,
    onOpenCallsAndMic: () -> Unit,
) {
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
            CalmSubPageHeader(title = stringResource(R.string.entry_controls), onBack = onBack)
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 24.dp),
            ) {
                LazyColumn(
                    state = leftState,
                    modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(leftState),
                    contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    item(key = "press_hold") { PressAndHoldGroup() }
                    item(key = "gestures") {
                        GesturesAndInteractionGroup(
                            onOpenHeadTracking = onOpenHeadTracking,
                            onOpenStemTiming = onOpenStemTiming,
                        )
                    }
                }
                LazyColumn(
                    state = rightState,
                    modifier = Modifier.weight(1.05f).fillMaxHeight().seamViewport(rightState),
                    contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    item(key = "calls_audio") {
                        CallsAndAudioGroup(onOpenCallsAndMic = onOpenCallsAndMic)
                    }
                    item(key = "device") { DeviceAndBatteryGroup() }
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
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            item(key = "header") {
                CalmSubPageHeader(title = stringResource(R.string.entry_controls), onBack = onBack)
            }
            item(key = "press_hold") { PressAndHoldGroup() }
            item(key = "gestures") {
                GesturesAndInteractionGroup(
                    onOpenHeadTracking = onOpenHeadTracking,
                    onOpenStemTiming = onOpenStemTiming,
                )
            }
            item(key = "calls_audio") {
                CallsAndAudioGroup(onOpenCallsAndMic = onOpenCallsAndMic)
            }
            item(key = "device") { DeviceAndBatteryGroup() }
        }
    }
}

@Composable
private fun PressAndHoldGroup() {
    val slice = rememberPodsSlice(PodsUiState::toStemsAndCallsSlice)
    val visibility = controlsVisibilityFor(slice.model)
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isPreview = LocalPreviewPodsState.current != null
    var canOverlay by remember(context, isPreview) {
        mutableStateOf(
            isPreview || runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false),
        )
    }
    DisposableEffect(lifecycleOwner, context, isPreview) {
        if (isPreview) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canOverlay = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val needsAssistantOverlay = !canOverlay && (
        slice.leftPressAndHold == StemPressAction.DIGITAL_ASSISTANT ||
            slice.rightPressAndHold == StemPressAction.DIGITAL_ASSISTANT
        )
    val stemOptions = listOf(
        stringResource(R.string.stem_nc),
        stringResource(R.string.stem_assistant),
    )
    val cycleBits = remember(visibility.showCycleAdaptive) {
        buildList {
            add(0)
            add(1)
            add(2)
            if (visibility.showCycleAdaptive) add(3)
        }
    }
    val rows = buildList<@Composable (Int, Int) -> Unit> {
        add { idx, count ->
            GroupedSegmentedRow(
                title = stringResource(R.string.battery_left),
                options = stemOptions,
                selectedIndex = slice.leftPressAndHold.ordinal,
                onSelect = { optIdx ->
                    PodsRepository.updateControls { it.copy(leftPressAndHold = StemPressAction.entries[optIdx]) }
                },
                shape = groupedRowShape(idx, count),
            )
        }
        add { idx, count ->
            GroupedSegmentedRow(
                title = stringResource(R.string.battery_right),
                options = stemOptions,
                selectedIndex = slice.rightPressAndHold.ordinal,
                onSelect = { optIdx ->
                    PodsRepository.updateControls { it.copy(rightPressAndHold = StemPressAction.entries[optIdx]) }
                },
                shape = groupedRowShape(idx, count),
            )
        }
        if (needsAssistantOverlay) {
            add { idx, count ->
                GroupedActionRow(
                    title = stringResource(R.string.controls_assistant_bg_perm_title),
                    subtitle = stringResource(R.string.controls_assistant_bg_perm_sub),
                    actionText = stringResource(R.string.controls_assistant_bg_perm_action),
                    onClick = {
                        val pkgUri = Uri.fromParts("package", context.packageName, null)
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }.onFailure {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        }
                    },
                    shape = groupedRowShape(idx, count),
                )
            }
        }
        if (visibility.showCycleMask) {
            add { idx, count ->
                val items = cycleBits.map { bit ->
                    val label = when (bit) {
                        0 -> stringResource(R.string.mode_off)
                        1 -> stringResource(R.string.mode_anc_short)
                        2 -> stringResource(R.string.mode_transparency_short)
                        else -> stringResource(R.string.mode_adaptive)
                    }
                    label to ((slice.listeningCycleMask and (1 shl bit)) != 0)
                }
                GroupedMultiToggleRow(
                    title = stringResource(R.string.controls_cycle_modes),
                    items = items,
                    onToggle = { listIdx ->
                        val bit = cycleBits[listIdx]
                        PodsRepository.updateControls {
                            val next = it.listeningCycleMask xor (1 shl bit)
                            it.copy(listeningCycleMask = if (Integer.bitCount(next and 0x0F) < 2) it.listeningCycleMask else next)
                        }
                    },
                    shape = groupedRowShape(idx, count),
                )
            }
        }
    }
    Column {
        CalmSectionLabel(stringResource(R.string.controls_press_hold))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            rows.forEachIndexed { idx, row -> row(idx, rows.size) }
        }
    }
}

@Composable
private fun GesturesAndInteractionGroup(
    onOpenHeadTracking: () -> Unit,
    onOpenStemTiming: () -> Unit,
) {
    val head = rememberPodsSlice(PodsUiState::toHeadOrientationSlice)
    val stems = rememberPodsSlice(PodsUiState::toStemsAndCallsSlice)
    val switches = rememberPodsSlice(PodsUiState::toAccessibilitySwitchesSlice)
    val visibility = controlsVisibilityFor(switches.model)

    val headValue = when {
        head.trackingEnabled -> stringResource(R.string.status_tracking)
        head.headGesturesEnabled -> stringResource(R.string.status_on)
        else -> stringResource(R.string.status_off)
    }
    val timingCustom = stems.pressSpeed != 0 ||
        stems.holdDuration != 0 ||
        (visibility.showVolumeSwipe && (!stems.volumeSwipe || stems.volumeSwipeSpeed != 0))
    val timingSub = stringResource(
        if (visibility.showVolumeSwipe) R.string.controls_timing_entry_sub_swipe
        else R.string.controls_timing_entry_sub,
    )
    val timingValue = stringResource(
        if (timingCustom) R.string.status_custom else R.string.speed_default,
    )

    val rows = buildList<@Composable (Int, Int) -> Unit> {
        if (visibility.showHeadTrackingAndGestures) {
            add { idx, count ->
                GroupedActionRow(
                    title = stringResource(R.string.controls_head_entry),
                    subtitle = stringResource(R.string.controls_head_entry_sub),
                    value = headValue,
                    onClick = onOpenHeadTracking,
                    shape = groupedRowShape(idx, count),
                )
            }
        }
        add { idx, count ->
            GroupedActionRow(
                title = stringResource(R.string.controls_timing_entry),
                subtitle = timingSub,
                value = timingValue,
                onClick = onOpenStemTiming,
                shape = groupedRowShape(idx, count),
            )
        }
        if (visibility.showCrownReverse) {
            add { idx, count ->
                GroupedSwitchRow(
                    title = stringResource(R.string.controls_crown_reverse),
                    checked = switches.crownRotationReversed,
                    onCheckedChange = { v -> PodsRepository.updateControls { it.copy(crownRotationReversed = v) } },
                    shape = groupedRowShape(idx, count),
                )
            }
        }
    }

    Column {
        CalmSectionLabel(stringResource(R.string.controls_gestures_section))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            rows.forEachIndexed { idx, row -> row(idx, rows.size) }
        }
    }
}

@Composable
private fun CallsAndAudioGroup(
    onOpenCallsAndMic: () -> Unit,
) {
    val stems = rememberPodsSlice(PodsUiState::toStemsAndCallsSlice)
    val switches = rememberPodsSlice(PodsUiState::toAccessibilitySwitchesSlice)
    val visibility = controlsVisibilityFor(switches.model)
    val scope = rememberCoroutineScope()
    var localChime by remember { mutableIntStateOf(stems.chimeVolume) }
    var isDraggingChime by remember { mutableStateOf(false) }
    LaunchedEffect(stems.chimeVolume) {
        if (!isDraggingChime) localChime = stems.chimeVolume
    }
    val chimeCoalescer = remember(scope) {
        SliderWriteCoalescer<Int>(scope = scope) { level -> PodsRepository.setChimeVolume(level) }
    }
    val micLabel = when (stems.micMode.coerceIn(0, 2)) {
        1 -> stringResource(R.string.mic_right)
        2 -> stringResource(R.string.mic_left)
        else -> stringResource(R.string.mic_auto)
    }
    val rows = buildList<@Composable (Int, Int) -> Unit> {
        add { idx, count ->
            GroupedActionRow(
                title = stringResource(R.string.controls_calls_entry),
                subtitle = stringResource(R.string.controls_calls_entry_sub),
                value = micLabel,
                onClick = onOpenCallsAndMic,
                shape = groupedRowShape(idx, count),
            )
        }
        add { idx, count ->
            GroupedSliderRow(
                title = stringResource(R.string.controls_tone_volume),
                valueLabel = "$localChime%",
                value = localChime.toFloat(),
                valueRange = 0f..100f,
                onValueChange = { v ->
                    isDraggingChime = true
                    val level = v.roundToInt()
                    localChime = level
                    chimeCoalescer.onValueChanged(level)
                },
                onValueChangeFinished = {
                    isDraggingChime = false
                    chimeCoalescer.onValueChangeFinished(localChime)
                },
                shape = groupedRowShape(idx, count),
            )
        }
        if (visibility.showAncToggles) {
            add { idx, count ->
                GroupedSwitchRow(
                    title = stringResource(R.string.controls_anc_one_bud),
                    checked = switches.ancWithOneBud,
                    onCheckedChange = { v -> PodsRepository.updateControls { it.copy(ancWithOneBud = v) } },
                    shape = groupedRowShape(idx, count),
                )
            }
            add { idx, count ->
                GroupedSwitchRow(
                    title = stringResource(R.string.controls_allow_off),
                    checked = switches.allowOffListeningMode,
                    onCheckedChange = { v -> PodsRepository.updateControls { it.copy(allowOffListeningMode = v) } },
                    shape = groupedRowShape(idx, count),
                )
            }
        }
        if (visibility.showPpeProtection) {
            add { idx, count ->
                GroupedSwitchRow(
                    title = stringResource(R.string.hearing_ppe_protection),
                    subtitle = stringResource(R.string.hearing_ppe_protection_sub),
                    checked = switches.ppeWorkspaceProtection,
                    onCheckedChange = { v -> PodsRepository.setPpeWorkspaceProtection(v) },
                    shape = groupedRowShape(idx, count),
                )
            }
        }
    }

    Column {
        CalmSectionLabel(stringResource(R.string.controls_calls_audio_section))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            rows.forEachIndexed { idx, row -> row(idx, rows.size) }
        }
    }
}

@Composable
private fun DeviceAndBatteryGroup() {
    val switches = rememberPodsSlice(PodsUiState::toAccessibilitySwitchesSlice)
    val deviceName = rememberPodsSlice(PodsUiState::toDeviceNameSlice).deviceName
    val visibility = controlsVisibilityFor(switches.model)
    var showSheet by remember { mutableStateOf(false) }
    val toast = rememberToast()
    val savedLabel = stringResource(R.string.controls_saved)
    val disconnectedToast = stringResource(R.string.controls_disconnected_toast)

    val rows = buildList<@Composable (Int, Int) -> Unit> {
        if (visibility.showPauseOnSleep) {
            add { idx, count ->
                GroupedSwitchRow(
                    title = stringResource(R.string.controls_sleep_pause),
                    checked = switches.pauseOnSleep,
                    onCheckedChange = { v -> PodsRepository.updateControls { it.copy(pauseOnSleep = v) } },
                    shape = groupedRowShape(idx, count),
                )
            }
        }
        add { idx, count ->
            GroupedSwitchRow(
                title = stringResource(R.string.controls_optimized_charging),
                checked = switches.optimizedBatteryCharging,
                onCheckedChange = { v -> PodsRepository.updateControls { it.copy(optimizedBatteryCharging = v) } },
                shape = groupedRowShape(idx, count),
            )
        }
        add { idx, count ->
            GroupedActionRow(
                title = stringResource(R.string.controls_device_name),
                value = deviceName,
                actionText = stringResource(R.string.controls_rename),
                onClick = { showSheet = true },
                shape = groupedRowShape(idx, count),
            )
        }
        add { idx, count ->
            GroupedActionRow(
                title = stringResource(R.string.controls_disconnect),
                onClick = {
                    PodsRepository.requestDisconnect()
                    toast(disconnectedToast)
                },
                shape = groupedRowShape(idx, count),
            )
        }
    }

    Column {
        CalmSectionLabel(stringResource(R.string.controls_device_section))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            rows.forEachIndexed { idx, row -> row(idx, rows.size) }
        }
    }

    if (showSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val finisher = rememberSheetFinisher(sheetState) { showSheet = false }
        var draft by remember(deviceName) { mutableStateOf(deviceName) }
        ModalBottomSheet(
            onDismissRequest = { showSheet = false },
            sheetState = sheetState,
            contentWindowInsets = SheetInsets,
            properties = rememberSheetProperties(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = sheetBottomPadding(16.dp)),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.controls_rename),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.take(32) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = stringResource(R.string.controls_rename_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        enabled = !finisher.finishing,
                        onClick = { finisher.close() },
                    ) { Text(stringResource(R.string.eq_cancel)) }
                    FilledTonalButton(
                        enabled = !finisher.finishing && draft.isNotBlank(),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                        onClick = {
                            PodsRepository.renameDevice(draft)
                            finisher.finish("rename", savedLabel)
                        },
                    ) {
                        SheetButtonLabel(
                            text = stringResource(R.string.controls_save),
                            done = finisher.doneLabel("rename"),
                        )
                    }
                }
            }
        }
    }
}

internal data class ControlsVisibility(
    val showCycleMask: Boolean,
    val showCycleAdaptive: Boolean,
    val showVolumeSwipe: Boolean,
    val showHeadTrackingAndGestures: Boolean,
    val showPauseOnSleep: Boolean,
    val showAncToggles: Boolean,
    val showCrownReverse: Boolean,
    val showPpeProtection: Boolean,
)

internal fun controlsVisibilityFor(model: AirPodsModelSpec): ControlsVisibility {
    val caps = model.capabilities
    return ControlsVisibility(
        showCycleMask = Capability.LISTENING_MODE in caps,
        showCycleAdaptive = Capability.ADAPTIVE_AUDIO in caps,
        showVolumeSwipe = Capability.SWIPE_FOR_VOLUME in caps,
        showHeadTrackingAndGestures = Capability.HEAD_GESTURES in caps,
        showPauseOnSleep = Capability.SLEEP_DETECTION in caps,
        showAncToggles = Capability.LISTENING_MODE in caps,
        showCrownReverse = model.formFactor == AirPodsFormFactor.MAX,
        showPpeProtection = Capability.PPE in caps,
    )
}
