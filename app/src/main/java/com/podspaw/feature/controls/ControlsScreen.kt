package com.podspaw.feature.controls

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.podspaw.R
import com.podspaw.data.ControlsConfig
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.data.StemPressAction
import com.podspaw.feature.dashboard.SectionLabel
import com.podspaw.protocol.AirPodsModelSpec
import com.podspaw.protocol.Capability
import com.podspaw.protocol.HeadGesture
import com.podspaw.ui.components.AirPodsFormFactor
import com.podspaw.ui.components.WidthClass
import com.podspaw.ui.components.isShortWindow
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.components.rememberToast
import com.podspaw.ui.components.seam.seamGraphic
import com.podspaw.ui.components.seam.seamText
import com.podspaw.ui.components.seam.seamViewport
import com.podspaw.ui.components.widthClass
import com.podspaw.ui.shell.rememberPodsSlice
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.YoinMotion
import com.podspaw.ui.theme.rememberRichHaptics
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
    val lastHeadGesture: HeadGesture?,
    val showHeadTrackingAndGestures: Boolean,
)

@Immutable
internal data class AccessibilitySwitchesSlice(
    val ancWithOneBud: Boolean,
    val volumeSwipe: Boolean,
    val crownRotationReversed: Boolean,
    val headGesturesEnabled: Boolean,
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
    lastHeadGesture = controls.lastHeadGesture,
    showHeadTrackingAndGestures = controlsVisibilityFor(model).showHeadTrackingAndGestures,
)

internal fun PodsUiState.toAccessibilitySwitchesSlice(): AccessibilitySwitchesSlice = AccessibilitySwitchesSlice(
    ancWithOneBud = controls.ancWithOneBud,
    volumeSwipe = controls.volumeSwipe,
    crownRotationReversed = controls.crownRotationReversed,
    headGesturesEnabled = controls.headGesturesEnabled,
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
            SubPageHeader(title = stringResource(R.string.entry_controls), onBack = onBack)
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 24.dp),
            ) {
                LazyColumn(
                    state = leftState,
                    modifier = Modifier.weight(1.05f).fillMaxHeight().seamViewport(leftState),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item { StemsAndCallsSection() }
                    item { RenameSection() }
                }
                LazyColumn(
                    state = rightState,
                    modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(rightState),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item { HeadOrientationSection() }
                    item { AccessibilitySwitchesSection() }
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
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item { SubPageHeader(title = stringResource(R.string.entry_controls), onBack = onBack) }
            item { StemsAndCallsSection() }
            item { RenameSection() }
            item { HeadOrientationSection() }
            item { AccessibilitySwitchesSection() }
        }
    }
}

@Composable
private fun StemsAndCallsSection() {
    val slice = rememberPodsSlice(PodsUiState::toStemsAndCallsSlice)
    val visibility = controlsVisibilityFor(slice.model)
    val stemOptions = listOf(
        stringResource(R.string.stem_nc),
        stringResource(R.string.stem_assistant),
        stringResource(R.string.stem_off),
    )
    val callOptions = listOf(
        stringResource(R.string.controls_press_once),
        stringResource(R.string.controls_press_twice),
    )
    val micOptions = listOf(
        stringResource(R.string.mic_auto),
        stringResource(R.string.mic_right),
        stringResource(R.string.mic_left),
    )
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

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel(stringResource(R.string.controls_press_hold))
        SegmentedSettingCard(
            title = stringResource(R.string.battery_left),
            options = stemOptions,
            selectedIndex = slice.leftPressAndHold.ordinal,
            onSelect = { idx ->
                PodsRepository.updateControls { it.copy(leftPressAndHold = StemPressAction.entries[idx]) }
            },
        )
        SegmentedSettingCard(
            title = stringResource(R.string.battery_right),
            options = stemOptions,
            selectedIndex = slice.rightPressAndHold.ordinal,
            onSelect = { idx ->
                PodsRepository.updateControls { it.copy(rightPressAndHold = StemPressAction.entries[idx]) }
            },
        )
        if (visibility.showCycleMask) {
            CycleMaskCard(
                mask = slice.listeningCycleMask,
                showAdaptive = visibility.showCycleAdaptive,
                onToggleBit = { bit ->
                    PodsRepository.updateControls {
                        val next = it.listeningCycleMask xor (1 shl bit)
                        it.copy(listeningCycleMask = if (next == 0) it.listeningCycleMask else next)
                    }
                },
            )
        }
        SectionLabel(stringResource(R.string.controls_calls))
        SegmentedSettingCard(
            title = stringResource(R.string.controls_call_answer),
            options = callOptions,
            selectedIndex = slice.answerCallAction.coerceIn(0, 1),
            onSelect = { idx -> PodsRepository.updateControls { it.copy(answerCallAction = idx) } },
        )
        SegmentedSettingCard(
            title = stringResource(R.string.controls_call_mute),
            options = callOptions,
            selectedIndex = slice.muteCallAction.coerceIn(0, 1),
            onSelect = { idx -> PodsRepository.updateControls { it.copy(muteCallAction = idx) } },
        )
        SegmentedSettingCard(
            title = stringResource(R.string.controls_call_end),
            options = callOptions,
            selectedIndex = slice.endCallAction.coerceIn(0, 1),
            onSelect = { idx -> PodsRepository.updateControls { it.copy(endCallAction = idx) } },
        )
        SegmentedSettingCard(
            title = stringResource(R.string.controls_mic_mode),
            options = micOptions,
            selectedIndex = slice.micMode.coerceIn(0, 2),
            onSelect = { idx -> PodsRepository.updateControls { it.copy(micMode = idx) } },
        )
        SegmentedSettingCard(
            title = stringResource(R.string.controls_press_speed),
            options = speedOptions,
            selectedIndex = slice.pressSpeed,
            onSelect = { idx -> PodsRepository.updateControls { it.copy(pressSpeed = idx) } },
        )
        SegmentedSettingCard(
            title = stringResource(R.string.controls_hold_duration),
            options = holdOptions,
            selectedIndex = slice.holdDuration,
            onSelect = { idx -> PodsRepository.updateControls { it.copy(holdDuration = idx) } },
        )
        if (visibility.showVolumeSwipe) {
            SegmentedSettingCard(
                title = stringResource(R.string.controls_volume_speed),
                options = speedOptions,
                selectedIndex = slice.volumeSwipeSpeed,
                onSelect = { idx -> PodsRepository.updateControls { it.copy(volumeSwipeSpeed = idx) } },
            )
        }
    }
}

@Composable
private fun RenameSection() {
    val deviceName = rememberPodsSlice(PodsUiState::toDeviceNameSlice).deviceName
    val toast = rememberToast()
    val richHaptics = rememberRichHaptics()
    val savedLabel = stringResource(R.string.controls_saved)
    var renameInput by remember(deviceName) { mutableStateOf(deviceName) }
    RenameCard(
        value = renameInput,
        onValueChange = { renameInput = it },
        onSave = {
            if (renameInput.isNotBlank()) {
                PodsRepository.renameDevice(renameInput)
                richHaptics.liftOff()
                toast(savedLabel)
            }
        },
    )
}

@Composable
private fun HeadOrientationSection() {
    val slice = rememberPodsSlice(PodsUiState::toHeadOrientationSlice)
    if (!slice.showHeadTrackingAndGestures) return
    HeadOrientationCard(
        pitchDeg = slice.pitchDeg,
        yawDeg = slice.yawDeg,
        rollDeg = slice.rollDeg,
        calibrated = slice.calibrated,
        trackingEnabled = slice.trackingEnabled,
        lastGesture = slice.lastHeadGesture?.let { gesture ->
            when (gesture) {
                HeadGesture.NOD_YES -> stringResource(R.string.gesture_nod_yes)
                HeadGesture.SHAKE_NO -> stringResource(R.string.gesture_shake_no)
            }
        },
        onToggleTracking = { v -> PodsRepository.updateControls { it.copy(headTrackingEnabled = v) } },
    )
}

@Composable
private fun AccessibilitySwitchesSection() {
    val slice = rememberPodsSlice(PodsUiState::toAccessibilitySwitchesSlice)
    val visibility = controlsVisibilityFor(slice.model)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (visibility.showAncToggles) {
            SwitchCardRow(
                title = stringResource(R.string.controls_anc_one_bud),
                checked = slice.ancWithOneBud,
                onChange = { v -> PodsRepository.updateControls { it.copy(ancWithOneBud = v) } },
            )
        }
        if (visibility.showVolumeSwipe) {
            SwitchCardRow(
                title = stringResource(R.string.controls_volume_swipe),
                checked = slice.volumeSwipe,
                onChange = { v -> PodsRepository.updateControls { it.copy(volumeSwipe = v) } },
            )
        }
        if (visibility.showCrownReverse) {
            SwitchCardRow(
                title = stringResource(R.string.controls_crown_reverse),
                checked = slice.crownRotationReversed,
                onChange = { v -> PodsRepository.updateControls { it.copy(crownRotationReversed = v) } },
            )
        }
        if (visibility.showHeadTrackingAndGestures) {
            SwitchCardRow(
                title = stringResource(R.string.controls_head_gestures),
                checked = slice.headGesturesEnabled,
                onChange = { v -> PodsRepository.updateControls { it.copy(headGesturesEnabled = v) } },
            )
        }
        if (visibility.showPauseOnSleep) {
            SwitchCardRow(
                title = stringResource(R.string.controls_sleep_pause),
                checked = slice.pauseOnSleep,
                onChange = { v -> PodsRepository.updateControls { it.copy(pauseOnSleep = v) } },
            )
        }
        if (visibility.showAncToggles) {
            SwitchCardRow(
                title = stringResource(R.string.controls_allow_off),
                checked = slice.allowOffListeningMode,
                onChange = { v -> PodsRepository.updateControls { it.copy(allowOffListeningMode = v) } },
            )
        }
        if (visibility.showCameraControl) {
            SwitchCardRow(
                title = stringResource(R.string.controls_camera),
                checked = slice.cameraControlEnabled,
                onChange = { v -> PodsRepository.updateControls { it.copy(cameraControlEnabled = v) } },
            )
        }
    }
}

@Composable
private fun RenameCard(
    value: String,
    onValueChange: (String) -> Unit,
    onSave: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(stringResource(R.string.controls_rename))
        Surface(
            shape = ContinuousRoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = value,
                        onValueChange = onValueChange,
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = onSave) {
                        Text(stringResource(R.string.controls_save))
                    }
                }
                Text(
                    text = stringResource(R.string.controls_rename_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.seamText(),
                )
            }
        }
    }
}

@Composable
private fun AccessibilitySwitchesColumn(
    c: ControlsConfig,
    visibility: ControlsVisibility,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (visibility.showAncToggles) {
            SwitchCardRow(
                title = stringResource(R.string.controls_anc_one_bud),
                checked = c.ancWithOneBud,
                onChange = { v -> PodsRepository.updateControls { it.copy(ancWithOneBud = v) } },
            )
        }
        if (visibility.showVolumeSwipe) {
            SwitchCardRow(
                title = stringResource(R.string.controls_volume_swipe),
                checked = c.volumeSwipe,
                onChange = { v -> PodsRepository.updateControls { it.copy(volumeSwipe = v) } },
            )
        }
        if (visibility.showCrownReverse) {
            SwitchCardRow(
                title = stringResource(R.string.controls_crown_reverse),
                checked = c.crownRotationReversed,
                onChange = { v -> PodsRepository.updateControls { it.copy(crownRotationReversed = v) } },
            )
        }
        if (visibility.showHeadTrackingAndGestures) {
            SwitchCardRow(
                title = stringResource(R.string.controls_head_gestures),
                checked = c.headGesturesEnabled,
                onChange = { v -> PodsRepository.updateControls { it.copy(headGesturesEnabled = v) } },
            )
        }
        if (visibility.showPauseOnSleep) {
            SwitchCardRow(
                title = stringResource(R.string.controls_sleep_pause),
                checked = c.pauseOnSleep,
                onChange = { v -> PodsRepository.updateControls { it.copy(pauseOnSleep = v) } },
            )
        }
        if (visibility.showAncToggles) {
            SwitchCardRow(
                title = stringResource(R.string.controls_allow_off),
                checked = c.allowOffListeningMode,
                onChange = { v -> PodsRepository.updateControls { it.copy(allowOffListeningMode = v) } },
            )
        }
        if (visibility.showCameraControl) {
            SwitchCardRow(
                title = stringResource(R.string.controls_camera),
                checked = c.cameraControlEnabled,
                onChange = { v -> PodsRepository.updateControls { it.copy(cameraControlEnabled = v) } },
            )
        }
    }
}

@Composable
private fun HeadOrientationCard(
    pitchDeg: Float,
    yawDeg: Float,
    rollDeg: Float,
    calibrated: Boolean,
    trackingEnabled: Boolean,
    lastGesture: String?,
    onToggleTracking: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val animPitch by animateFloatAsState(pitchDeg, YoinMotion.fastSpatialSpec(), label = "pitch")
    val animYaw by animateFloatAsState(yawDeg, YoinMotion.fastSpatialSpec(), label = "yaw")

    Surface(
        modifier = Modifier.fillMaxWidth().seamGraphic(),
        shape = ContinuousRoundedCornerShape(26.dp),
        color = scheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).seamText()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.controls_head_tracking),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (calibrated) {
                            Surface(shape = CircleShape, color = scheme.primaryContainer) {
                                Text(
                                    text = stringResource(R.string.controls_head_calibrated),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "${stringResource(R.string.controls_head_pitch)} ${String.format(Locale.US, "%+.0f°", animPitch)}",
                            style = MaterialTheme.typography.bodySmall.withTabularFigures(),
                            color = scheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${stringResource(R.string.controls_head_yaw)} ${String.format(Locale.US, "%+.0f°", animYaw)}",
                            style = MaterialTheme.typography.bodySmall.withTabularFigures(),
                            color = scheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${stringResource(R.string.controls_head_roll)} ${String.format(Locale.US, "%+.0f°", rollDeg)}",
                            style = MaterialTheme.typography.bodySmall.withTabularFigures(),
                            color = scheme.onSurfaceVariant,
                        )
                        if (lastGesture != null) {
                            Text(lastGesture, style = MaterialTheme.typography.bodySmall, color = scheme.primary)
                        }
                    }
                }
                Switch(checked = trackingEnabled, onCheckedChange = onToggleTracking)
            }
            AnimatedVisibility(
                visible = trackingEnabled,
                enter = expandVertically(YoinMotion.defaultSpatialSpec()) + fadeIn(YoinMotion.fastEffectsSpec()),
                exit = shrinkVertically(YoinMotion.defaultSpatialSpec()) + fadeOut(YoinMotion.fastEffectsSpec()),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(104.dp)
                        .clip(ContinuousRoundedCornerShape(18.dp))
                        .background(scheme.surfaceContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val r = minOf(size.width, size.height) * 0.36f
                        drawCircle(scheme.outlineVariant.copy(alpha = 0.45f), radius = r, center = Offset(cx, cy), style = Stroke(2.dp.toPx()))
                        drawLine(scheme.outlineVariant.copy(alpha = 0.3f), Offset(cx - r * 1.6f, cy), Offset(cx + r * 1.6f, cy), 1.dp.toPx())
                        drawLine(scheme.outlineVariant.copy(alpha = 0.3f), Offset(cx, cy - r * 1.1f), Offset(cx, cy + r * 1.1f), 1.dp.toPx())
                        val dx = (animYaw / 90f).coerceIn(-1f, 1f) * r * 1.1f
                        val dy = (-animPitch / 90f).coerceIn(-1f, 1f) * r * 0.85f
                        drawCircle(
                            color = scheme.primary,
                            radius = 10.dp.toPx(),
                            center = Offset(cx + dx, cy + dy),
                        )
                        drawCircle(
                            color = scheme.surfaceContainerLowest,
                            radius = 4.dp.toPx(),
                            center = Offset(cx + dx, cy + dy),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CycleMaskCard(
    mask: Int,
    showAdaptive: Boolean,
    onToggleBit: (Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val items = buildList {
        add(0 to stringResource(R.string.mode_off))
        add(1 to stringResource(R.string.mode_anc_short))
        add(2 to stringResource(R.string.mode_transparency_short))
        if (showAdaptive) {
            add(3 to stringResource(R.string.mode_adaptive))
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ContinuousRoundedCornerShape(22.dp),
        color = scheme.surfaceContainer,
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = stringResource(R.string.controls_cycle_modes),
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurfaceVariant,
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items.forEach { (bit, label) ->
                    val on = (mask and (1 shl bit)) != 0
                    val pillWeight = if (label.length >= 10) 1.45f else 1f
                    Surface(
                        modifier = Modifier.weight(pillWeight).clip(CircleShape).clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onToggleBit(bit)
                        },
                        shape = CircleShape,
                        color = if (on) scheme.primaryContainer else scheme.surfaceContainerHigh,
                    ) {
                        Box(modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (on) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SubPageHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer),
        ) {
            Icon(
                imageVector = YoinSymbols.Back,
                contentDescription = stringResource(R.string.back),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun SwitchCardRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    val haptics = LocalHapticFeedback.current
    Surface(
        modifier = Modifier.fillMaxWidth().clip(ContinuousRoundedCornerShape(20.dp)).clickable {
            haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
            onChange(!checked)
        },
        shape = ContinuousRoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).seamText()) {
                Text(text = title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                if (subtitle != null) {
                    Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Switch(
                checked = checked,
                onCheckedChange = {
                    haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
                    onChange(it)
                },
            )
        }
    }
}

@Composable
internal fun SegmentedSettingCard(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ContinuousRoundedCornerShape(22.dp),
        color = scheme.surfaceContainer,
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text = title, style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                options.forEachIndexed { idx, label ->
                    val checked = idx == selectedIndex
                    val shapes = when (idx) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    }
                    ToggleButton(
                        checked = checked,
                        onCheckedChange = {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelect(idx)
                        },
                        shapes = shapes,
                        colors = ToggleButtonDefaults.toggleButtonColors(
                            containerColor = scheme.surfaceContainerHigh,
                            checkedContainerColor = scheme.primaryContainer,
                            checkedContentColor = scheme.onPrimaryContainer,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
