package com.podspaw.feature.controls

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.podspaw.R
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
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
import com.podspaw.ui.components.GroupedSwitchRow
import com.podspaw.ui.components.SheetButtonLabel
import com.podspaw.ui.components.SheetInsets
import com.podspaw.ui.components.WidthClass
import com.podspaw.ui.components.groupedRowShape
import com.podspaw.ui.components.isShortWindow
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.components.rememberSheetFinisher
import com.podspaw.ui.components.rememberSheetProperties
import com.podspaw.ui.components.seam.seamGraphic
import com.podspaw.ui.components.seam.seamViewport
import com.podspaw.ui.components.sheetBottomPadding
import com.podspaw.ui.components.widthClass
import com.podspaw.ui.shell.rememberPodsSlice
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.YoinMotion
import com.podspaw.ui.theme.withTabularFigures
import java.util.Locale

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
    val cameraControlEnabled: Boolean,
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
    cameraControlEnabled = controls.cameraControlEnabled,
    model = model,
)

@Composable
fun ControlsScreen(onBack: () -> Unit) {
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
                    item(key = "head_dome") { HeadTrackingDomeSection() }
                    item(key = "head_group") { HeadControlsGroup() }
                    item(key = "wear") { WearControlsGroup() }
                    item(key = "rename") { DeviceNameGroup() }
                }
                LazyColumn(
                    state = rightState,
                    modifier = Modifier.weight(1.05f).fillMaxHeight().seamViewport(rightState),
                    contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    item(key = "press_hold") { PressAndHoldGroup() }
                    item(key = "rhythm") { RhythmGroup() }
                    item(key = "calls") { CallsGroup() }
                    item(key = "mic") { MicrophoneGroup() }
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
            item(key = "head_dome") { HeadTrackingDomeSection() }
            item(key = "head_group") { HeadControlsGroup() }
            item(key = "press_hold") { PressAndHoldGroup() }
            item(key = "rhythm") { RhythmGroup() }
            item(key = "calls") { CallsGroup() }
            item(key = "mic") { MicrophoneGroup() }
            item(key = "wear") { WearControlsGroup() }
            item(key = "rename") { DeviceNameGroup() }
        }
    }
}

/** The single signature visual on ControlsScreen: calm concentric head-tracking dome + tabular angles. */
@Composable
private fun HeadTrackingDomeSection() {
    val slice = rememberPodsSlice(PodsUiState::toHeadOrientationSlice)
    if (!slice.showHeadTrackingAndGestures) return
    val scheme = MaterialTheme.colorScheme
    val animPitch by animateFloatAsState(slice.pitchDeg, YoinMotion.fastSpatialSpec(), label = "domePitch")
    val animYaw by animateFloatAsState(slice.yawDeg, YoinMotion.fastSpatialSpec(), label = "domeYaw")

    Surface(
        modifier = Modifier.fillMaxWidth().seamGraphic(),
        shape = ContinuousRoundedCornerShape(28.dp),
        color = scheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp, horizontal = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Canvas(modifier = Modifier.size(164.dp)) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val outerR = size.minDimension * 0.46f
                val innerR = size.minDimension * 0.27f
                val ringColor = scheme.surfaceContainerHighest
                drawCircle(
                    color = ringColor,
                    radius = outerR,
                    center = Offset(cx, cy),
                    style = Stroke(width = 2.dp.toPx()),
                )
                drawCircle(
                    color = ringColor,
                    radius = innerR,
                    center = Offset(cx, cy),
                    style = Stroke(width = 2.dp.toPx()),
                )
                val maxTravel = outerR * 0.72f
                val dx = (animYaw / 45f).coerceIn(-1f, 1f) * maxTravel
                val dy = (-animPitch / 45f).coerceIn(-1f, 1f) * maxTravel
                drawCircle(
                    color = if (slice.trackingEnabled) scheme.primaryContainer else scheme.surfaceContainerHigh,
                    radius = 16.dp.toPx(),
                    center = Offset(cx + dx, cy + dy),
                )
                drawCircle(
                    color = if (slice.trackingEnabled) scheme.primary else scheme.outline,
                    radius = 6.dp.toPx(),
                    center = Offset(cx + dx, cy + dy),
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AngleReadout(label = stringResource(R.string.controls_head_pitch), deg = animPitch)
                AngleReadout(label = stringResource(R.string.controls_head_yaw), deg = animYaw)
                AngleReadout(label = stringResource(R.string.controls_head_roll), deg = slice.rollDeg)
            }
        }
    }
}

@Composable
private fun AngleReadout(label: String, deg: Float) {
    val scheme = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
        )
        Text(
            text = String.format(Locale.US, "%.0f°", deg),
            style = MaterialTheme.typography.labelMedium.withTabularFigures(),
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
        )
    }
}

@Composable
private fun HeadControlsGroup() {
    val slice = rememberPodsSlice(PodsUiState::toHeadOrientationSlice)
    if (!slice.showHeadTrackingAndGestures) return
    val gestureNote = slice.lastHeadGesture?.let { gesture ->
        when (gesture) {
            HeadGesture.NOD_YES -> stringResource(R.string.gesture_nod_yes)
            HeadGesture.SHAKE_NO -> stringResource(R.string.gesture_shake_no)
        }
    }
    Column {
        CalmSectionLabel(stringResource(R.string.controls_head_section))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            GroupedSwitchRow(
                title = stringResource(R.string.controls_head_tracking),
                checked = slice.trackingEnabled,
                onCheckedChange = { v -> PodsRepository.updateControls { it.copy(headTrackingEnabled = v) } },
                shape = groupedRowShape(0, 2),
            )
            GroupedSwitchRow(
                title = stringResource(R.string.controls_head_gestures),
                subtitle = gestureNote,
                checked = slice.headGesturesEnabled,
                onCheckedChange = { v -> PodsRepository.updateControls { it.copy(headGesturesEnabled = v) } },
                shape = groupedRowShape(1, 2),
            )
        }
    }
}

@Composable
private fun PressAndHoldGroup() {
    val slice = rememberPodsSlice(PodsUiState::toStemsAndCallsSlice)
    val visibility = controlsVisibilityFor(slice.model)
    val stemOptions = listOf(
        stringResource(R.string.stem_nc),
        stringResource(R.string.stem_assistant),
        stringResource(R.string.stem_off),
    )
    val rowCount = if (visibility.showCycleMask) 3 else 2
    val cycleBits = remember(visibility.showCycleAdaptive) {
        buildList {
            add(0)
            add(1)
            add(2)
            if (visibility.showCycleAdaptive) add(3)
        }
    }
    Column {
        CalmSectionLabel(stringResource(R.string.controls_press_hold))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            GroupedSegmentedRow(
                title = stringResource(R.string.battery_left),
                options = stemOptions,
                selectedIndex = slice.leftPressAndHold.ordinal,
                onSelect = { idx ->
                    PodsRepository.updateControls { it.copy(leftPressAndHold = StemPressAction.entries[idx]) }
                },
                shape = groupedRowShape(0, rowCount),
            )
            GroupedSegmentedRow(
                title = stringResource(R.string.battery_right),
                options = stemOptions,
                selectedIndex = slice.rightPressAndHold.ordinal,
                onSelect = { idx ->
                    PodsRepository.updateControls { it.copy(rightPressAndHold = StemPressAction.entries[idx]) }
                },
                shape = groupedRowShape(1, rowCount),
            )
            if (visibility.showCycleMask) {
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
                            it.copy(listeningCycleMask = if (next == 0) it.listeningCycleMask else next)
                        }
                    },
                    shape = groupedRowShape(2, rowCount),
                )
            }
        }
    }
}

@Composable
private fun RhythmGroup() {
    val slice = rememberPodsSlice(PodsUiState::toStemsAndCallsSlice)
    val visibility = controlsVisibilityFor(slice.model)
    val speedOptions = listOf(
        stringResource(R.string.speed_default),
        stringResource(R.string.speed_slower),
        stringResource(R.string.speed_slowest),
    )
    val holdOptions = listOf(
        stringResource(R.string.speed_default),
        stringResource(R.string.duration_shorter),
        stringResource(R.string.duration_shortest),
    )
    val total = if (visibility.showVolumeSwipe) 4 else 2
    Column {
        CalmSectionLabel(stringResource(R.string.controls_rhythm_section))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            GroupedSegmentedRow(
                title = stringResource(R.string.controls_press_speed),
                options = speedOptions,
                selectedIndex = slice.pressSpeed,
                onSelect = { idx -> PodsRepository.updateControls { it.copy(pressSpeed = idx) } },
                shape = groupedRowShape(0, total),
            )
            GroupedSegmentedRow(
                title = stringResource(R.string.controls_hold_duration),
                options = holdOptions,
                selectedIndex = slice.holdDuration,
                onSelect = { idx -> PodsRepository.updateControls { it.copy(holdDuration = idx) } },
                shape = groupedRowShape(1, total),
            )
            if (visibility.showVolumeSwipe) {
                GroupedSwitchRow(
                    title = stringResource(R.string.controls_volume_swipe),
                    checked = slice.volumeSwipe,
                    onCheckedChange = { v -> PodsRepository.updateControls { it.copy(volumeSwipe = v) } },
                    shape = groupedRowShape(2, total),
                )
                GroupedSegmentedRow(
                    title = stringResource(R.string.controls_volume_speed),
                    options = speedOptions,
                    selectedIndex = slice.volumeSwipeSpeed,
                    onSelect = { idx -> PodsRepository.updateControls { it.copy(volumeSwipeSpeed = idx) } },
                    shape = groupedRowShape(3, total),
                )
            }
        }
    }
}

@Composable
private fun CallsGroup() {
    val slice = rememberPodsSlice(PodsUiState::toStemsAndCallsSlice)
    val callOptions = listOf(
        stringResource(R.string.controls_press_once),
        stringResource(R.string.controls_press_twice),
    )
    Column {
        CalmSectionLabel(stringResource(R.string.controls_calls))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            GroupedSegmentedRow(
                title = stringResource(R.string.controls_call_answer),
                options = callOptions,
                selectedIndex = slice.answerCallAction.coerceIn(0, 1),
                onSelect = { idx -> PodsRepository.updateControls { it.copy(answerCallAction = idx) } },
                shape = groupedRowShape(0, 3),
            )
            GroupedSegmentedRow(
                title = stringResource(R.string.controls_call_mute),
                options = callOptions,
                selectedIndex = slice.muteCallAction.coerceIn(0, 1),
                onSelect = { idx -> PodsRepository.updateControls { it.copy(muteCallAction = idx) } },
                shape = groupedRowShape(1, 3),
            )
            GroupedSegmentedRow(
                title = stringResource(R.string.controls_call_end),
                options = callOptions,
                selectedIndex = slice.endCallAction.coerceIn(0, 1),
                onSelect = { idx -> PodsRepository.updateControls { it.copy(endCallAction = idx) } },
                shape = groupedRowShape(2, 3),
            )
        }
    }
}

@Composable
private fun MicrophoneGroup() {
    val slice = rememberPodsSlice(PodsUiState::toStemsAndCallsSlice)
    val micOptions = listOf(
        stringResource(R.string.mic_auto),
        stringResource(R.string.mic_right),
        stringResource(R.string.mic_left),
    )
    Column {
        CalmSectionLabel(stringResource(R.string.controls_mic_mode))
        GroupedSegmentedRow(
            title = stringResource(R.string.controls_mic_mode),
            options = micOptions,
            selectedIndex = slice.micMode.coerceIn(0, 2),
            onSelect = { idx -> PodsRepository.updateControls { it.copy(micMode = idx) } },
            shape = groupedRowShape(0, 1),
        )
    }
}

@Composable
private fun WearControlsGroup() {
    val slice = rememberPodsSlice(PodsUiState::toAccessibilitySwitchesSlice)
    val visibility = controlsVisibilityFor(slice.model)
    val rows = buildList<Triple<String, Boolean, (Boolean) -> Unit>> {
        if (visibility.showAncToggles) {
            add(Triple(stringResource(R.string.controls_anc_one_bud), slice.ancWithOneBud) { v ->
                PodsRepository.updateControls { it.copy(ancWithOneBud = v) }
            })
        }
        if (visibility.showCrownReverse) {
            add(Triple(stringResource(R.string.controls_crown_reverse), slice.crownRotationReversed) { v ->
                PodsRepository.updateControls { it.copy(crownRotationReversed = v) }
            })
        }
        if (visibility.showPauseOnSleep) {
            add(Triple(stringResource(R.string.controls_sleep_pause), slice.pauseOnSleep) { v ->
                PodsRepository.updateControls { it.copy(pauseOnSleep = v) }
            })
        }
        if (visibility.showAncToggles) {
            add(Triple(stringResource(R.string.controls_allow_off), slice.allowOffListeningMode) { v ->
                PodsRepository.updateControls { it.copy(allowOffListeningMode = v) }
            })
        }
        if (visibility.showCameraControl) {
            add(Triple(stringResource(R.string.controls_camera), slice.cameraControlEnabled) { v ->
                PodsRepository.updateControls { it.copy(cameraControlEnabled = v) }
            })
        }
    }
    if (rows.isEmpty()) return
    Column {
        CalmSectionLabel(stringResource(R.string.controls_wear_section))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            rows.forEachIndexed { idx, (label, checked, onChange) ->
                GroupedSwitchRow(
                    title = label,
                    checked = checked,
                    onCheckedChange = onChange,
                    shape = groupedRowShape(idx, rows.size),
                )
            }
        }
    }
}

@Composable
private fun DeviceNameGroup() {
    val deviceName = rememberPodsSlice(PodsUiState::toDeviceNameSlice).deviceName
    var showSheet by remember { mutableStateOf(false) }
    val savedLabel = stringResource(R.string.controls_saved)

    Column {
        CalmSectionLabel(stringResource(R.string.controls_rename))
        GroupedActionRow(
            title = deviceName,
            actionText = stringResource(R.string.controls_rename),
            onClick = { showSheet = true },
            shape = groupedRowShape(0, 1),
        )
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

// Temporary delegates while HearingScreen and SettingsScreen finish migrating in Commits 6-8.
@Composable
internal fun SubPageHeader(title: String, onBack: () -> Unit) {
    CalmSubPageHeader(title = title, onBack = onBack)
}

@Composable
internal fun SwitchCardRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    GroupedSwitchRow(
        title = title,
        subtitle = subtitle,
        checked = checked,
        onCheckedChange = onChange,
        shape = groupedRowShape(0, 1),
    )
}

@Composable
internal fun SegmentedSettingCard(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    GroupedSegmentedRow(
        title = title,
        options = options,
        selectedIndex = selectedIndex,
        onSelect = onSelect,
        shape = groupedRowShape(0, 1),
    )
}

internal data class ControlsVisibility(
    val showCycleMask: Boolean,
    val showCycleAdaptive: Boolean,
    val showVolumeSwipe: Boolean,
    val showHeadTrackingAndGestures: Boolean,
    val showPauseOnSleep: Boolean,
    val showAncToggles: Boolean,
    val showCrownReverse: Boolean,
    val showCameraControl: Boolean,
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
        showCameraControl = Capability.STEM_CONFIG in caps,
    )
}
