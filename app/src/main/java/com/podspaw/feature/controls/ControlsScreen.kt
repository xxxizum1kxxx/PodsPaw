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
import com.podspaw.ui.shell.rememberPodsSlice
import com.podspaw.ui.components.rememberToast
import com.podspaw.ui.components.seam.seamGraphic
import com.podspaw.ui.components.seam.seamText
import com.podspaw.ui.components.seam.seamViewport
import com.podspaw.ui.components.widthClass
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.YoinMotion
import com.podspaw.ui.theme.rememberRichHaptics
import com.podspaw.ui.theme.withTabularFigures
import java.util.Locale

@Immutable
internal data class HeadOrientationSlice(
    val headPitchDeg: Float,
    val headYawDeg: Float,
    val headRollDeg: Float,
    val headCalibrated: Boolean,
    val headTrackingEnabled: Boolean,
    val lastHeadGesture: HeadGesture?,
)

@Immutable
internal data class DeviceNameSlice(
    val deviceName: String,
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
)

@Immutable
internal data class StemsAndCallsSlice(
    val leftPressAndHold: StemPressAction,
    val rightPressAndHold: StemPressAction,
    val listeningCycleMask: Int,
    val micMode: Int,
    val pressSpeed: Int,
    val holdDuration: Int,
    val volumeSwipeSpeed: Int,
    val answerCallAction: Int,
    val muteCallAction: Int,
    val endCallAction: Int,
)

internal fun PodsUiState.toHeadOrientationSlice(): HeadOrientationSlice = HeadOrientationSlice(
    headPitchDeg = controls.headPitchDeg,
    headYawDeg = controls.headYawDeg,
    headRollDeg = controls.headRollDeg,
    headCalibrated = controls.headCalibrated,
    headTrackingEnabled = controls.headTrackingEnabled,
    lastHeadGesture = controls.lastHeadGesture,
)

internal fun PodsUiState.toDeviceNameSlice(): DeviceNameSlice = DeviceNameSlice(
    deviceName = deviceName,
)

internal fun PodsUiState.toAccessibilitySwitchesSlice(): AccessibilitySwitchesSlice =
    AccessibilitySwitchesSlice(
        ancWithOneBud = controls.ancWithOneBud,
        volumeSwipe = controls.volumeSwipe,
        crownRotationReversed = controls.crownRotationReversed,
        headGesturesEnabled = controls.headGesturesEnabled,
        pauseOnSleep = controls.pauseOnSleep,
        allowOffListeningMode = controls.allowOffListeningMode,
        cameraControlEnabled = controls.cameraControlEnabled,
    )

internal fun PodsUiState.toStemsAndCallsSlice(): StemsAndCallsSlice = StemsAndCallsSlice(
    leftPressAndHold = controls.leftPressAndHold,
    rightPressAndHold = controls.rightPressAndHold,
    listeningCycleMask = controls.listeningCycleMask,
    micMode = controls.micMode,
    pressSpeed = controls.pressSpeed,
    holdDuration = controls.holdDuration,
    volumeSwipeSpeed = controls.volumeSwipeSpeed,
    answerCallAction = controls.answerCallAction,
    muteCallAction = controls.muteCallAction,
    endCallAction = controls.endCallAction,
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
                    item { PrimaryControlsColumn() }
                }
                LazyColumn(
                    state = rightState,
                    modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(rightState),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item { SecondaryControlsColumn() }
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
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item { SubPageHeader(title = stringResource(R.string.entry_controls), onBack = onBack) }
            item { PrimaryControlsColumn() }
            item { SecondaryControlsColumn() }
        }
    }
}

@Composable
private fun PrimaryControlsColumn() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        StemsAndCallsSection()
        RenameSection()
    }
}

@Composable
private fun SecondaryControlsColumn() {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        HeadOrientationSection()
        AccessibilitySwitchesSection()
    }
}

@Composable
private fun HeadOrientationSection() {
    val showHeadTracking = rememberPodsSlice { controlsVisibilityFor(it.model).showHeadTrackingAndGestures }
    if (!showHeadTracking) return
    val slice = rememberPodsSlice(PodsUiState::toHeadOrientationSlice)
    HeadOrientationCard(
        pitchDeg = slice.headPitchDeg,
        yawDeg = slice.headYawDeg,
        rollDeg = slice.headRollDeg,
        calibrated = slice.headCalibrated,
        trackingEnabled = slice.headTrackingEnabled,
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
private fun RenameSection() {
    val slice = rememberPodsSlice(PodsUiState::toDeviceNameSlice)
    val toast = rememberToast()
    val richHaptics = rememberRichHaptics()
    val savedLabel = stringResource(R.string.controls_saved)
    var renameInput by remember(slice.deviceName) { mutableStateOf(slice.deviceName) }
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
private fun StemsAndCallsSection() {
    val c = rememberPodsSlice(PodsUiState::toStemsAndCallsSlice)
    val visibility = rememberPodsSlice { controlsVisibilityFor(it.model) }
    val stemNc = stringResource(R.string.stem_nc)
    val stemAssistant = stringResource(R.string.stem_assistant)
    val stemOff = stringResource(R.string.stem_off)
    val stemOptions = remember(stemNc, stemAssistant, stemOff) {
        listOf(stemNc, stemAssistant, stemOff)
    }

    val micAuto = stringResource(R.string.mic_auto)
    val micRight = stringResource(R.string.mic_right)
    val micLeft = stringResource(R.string.mic_left)
    val micModeOptions = remember(micAuto, micRight, micLeft) {
        listOf(micAuto, micRight, micLeft)
    }

    val speedDefault = stringResource(R.string.speed_default)
    val speedSlower = stringResource(R.string.speed_slower)
    val speedSlowest = stringResource(R.string.speed_slowest)
    val speedOptions = remember(speedDefault, speedSlower, speedSlowest) {
        listOf(speedDefault, speedSlower, speedSlowest)
    }

    val durationShorter = stringResource(R.string.duration_shorter)
    val durationShortest = stringResource(R.string.duration_shortest)
    val holdDurationOptions = remember(speedDefault, durationShorter, durationShortest) {
        listOf(speedDefault, durationShorter, durationShortest)
    }

    val pressOnce = stringResource(R.string.controls_press_once)
    val pressTwice = stringResource(R.string.controls_press_twice)
    val callActionOptions = remember(pressOnce, pressTwice) {
        listOf(pressOnce, pressTwice)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel(stringResource(R.string.controls_press_hold))
        SegmentedSettingCard(
            title = stringResource(R.string.battery_left),
            options = stemOptions,
            selectedIndex = c.leftPressAndHold.ordinal,
            onSelect = { idx ->
                PodsRepository.updateControls { it.copy(leftPressAndHold = StemPressAction.entries[idx]) }
            },
        )
        SegmentedSettingCard(
            title = stringResource(R.string.battery_right),
            options = stemOptions,
            selectedIndex = c.rightPressAndHold.ordinal,
            onSelect = { idx ->
                PodsRepository.updateControls { it.copy(rightPressAndHold = StemPressAction.entries[idx]) }
            },
        )
        if (visibility.showCycleMask) {
            CycleMaskCard(
                mask = c.listeningCycleMask,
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
            options = callActionOptions,
            selectedIndex = c.answerCallAction.coerceIn(0, 1),
            onSelect = { idx -> PodsRepository.updateControls { it.copy(answerCallAction = idx) } },
        )
        SegmentedSettingCard(
            title = stringResource(R.string.controls_call_mute),
            options = callActionOptions,
            selectedIndex = c.muteCallAction.coerceIn(0, 1),
            onSelect = { idx -> PodsRepository.updateControls { it.copy(muteCallAction = idx) } },
        )
        SegmentedSettingCard(
            title = stringResource(R.string.controls_call_end),
            options = callActionOptions,
            selectedIndex = c.endCallAction.coerceIn(0, 1),
            onSelect = { idx -> PodsRepository.updateControls { it.copy(endCallAction = idx) } },
        )
        SegmentedSettingCard(
            title = stringResource(R.string.controls_mic_mode),
            options = micModeOptions,
            selectedIndex = c.micMode.coerceIn(0, 2),
            onSelect = { idx -> PodsRepository.updateControls { it.copy(micMode = idx) } },
        )
        SegmentedSettingCard(
            title = stringResource(R.string.controls_press_speed),
            options = speedOptions,
            selectedIndex = c.pressSpeed,
            onSelect = { idx -> PodsRepository.updateControls { it.copy(pressSpeed = idx) } },
        )
        SegmentedSettingCard(
            title = stringResource(R.string.controls_hold_duration),
            options = holdDurationOptions,
            selectedIndex = c.holdDuration,
            onSelect = { idx -> PodsRepository.updateControls { it.copy(holdDuration = idx) } },
        )
        if (visibility.showVolumeSwipe) {
            SegmentedSettingCard(
                title = stringResource(R.string.controls_volume_speed),
                options = speedOptions,
                selectedIndex = c.volumeSwipeSpeed,
                onSelect = { idx -> PodsRepository.updateControls { it.copy(volumeSwipeSpeed = idx) } },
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
private fun AccessibilitySwitchesSection() {
    val c = rememberPodsSlice(PodsUiState::toAccessibilitySwitchesSlice)
    val visibility = rememberPodsSlice { controlsVisibilityFor(it.model) }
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
    val modeOff = stringResource(R.string.mode_off)
    val modeAnc = stringResource(R.string.mode_anc_short)
    val modeTransparency = stringResource(R.string.mode_transparency_short)
    val modeAdaptive = stringResource(R.string.mode_adaptive)
    val items = remember(showAdaptive, modeOff, modeAnc, modeTransparency, modeAdaptive) {
        buildList {
            add(0 to modeOff)
            add(1 to modeAnc)
            add(2 to modeTransparency)
            if (showAdaptive) {
                add(3 to modeAdaptive)
            }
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

@Immutable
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
