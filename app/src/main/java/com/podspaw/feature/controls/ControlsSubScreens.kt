package com.podspaw.feature.controls

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.podspaw.R
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.HeadGesture
import com.podspaw.service.HeadGestureCallController
import com.podspaw.ui.components.CalmSectionLabel
import com.podspaw.ui.components.CalmSubPageHeader
import com.podspaw.ui.components.GroupedActionRow
import com.podspaw.ui.components.GroupedRowGap
import com.podspaw.ui.components.GroupedSegmentedRow
import com.podspaw.ui.components.GroupedSwitchRow
import com.podspaw.ui.components.WidthClass
import com.podspaw.ui.components.groupedRowShape
import com.podspaw.ui.components.isShortWindow
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.components.seam.seamGraphic
import com.podspaw.ui.components.seam.seamViewport
import com.podspaw.ui.components.widthClass
import com.podspaw.ui.shell.LocalPreviewPodsState
import com.podspaw.ui.shell.rememberPodsSlice
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.LocalPageBackdrop
import com.podspaw.ui.theme.YoinMotion
import com.podspaw.ui.theme.YoinMotionRole
import com.podspaw.ui.theme.YoinMotionSpeed
import com.podspaw.ui.theme.cardContainerColor
import com.podspaw.ui.theme.nestedControlContainerColor
import com.podspaw.ui.theme.podsIsDark
import com.podspaw.ui.theme.withTabularFigures
import java.util.Locale

@Composable
fun HeadTrackingScreen(onBack: () -> Unit) {
    val isPreview = LocalPreviewPodsState.current != null
    // Auto-stop IMU head-tracking stream when leaving this page so battery is not drained.
    DisposableEffect(isPreview) {
        onDispose {
            if (!isPreview && PodsRepository.state.value.controls.headTrackingEnabled) {
                PodsRepository.updateControls { it.copy(headTrackingEnabled = false) }
            }
        }
    }
    val wc = widthClass()
    val shortWindow = isShortWindow()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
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
            CalmSubPageHeader(
                title = stringResource(R.string.controls_head_entry),
                onBack = onBack,
            )
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 24.dp),
            ) {
                LazyColumn(
                    state = leftState,
                    modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(leftState),
                    contentPadding = PaddingValues(top = 4.dp, bottom = navBottom + 28.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    item(key = "head_dome") { HeadTrackingDomeSection() }
                }
                LazyColumn(
                    state = rightState,
                    modifier = Modifier.weight(1.05f).fillMaxHeight().seamViewport(rightState),
                    contentPadding = PaddingValues(top = 4.dp, bottom = navBottom + 28.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    item(key = "head_tracking") { HeadTrackingToggleGroup() }
                    item(key = "head_gestures") { HeadGesturesGroup() }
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
            CalmSubPageHeader(
                title = stringResource(R.string.controls_head_entry),
                onBack = onBack,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            LazyColumn(
                state = singleState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .seamViewport(singleState),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = navBottom + 32.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                item(key = "head_dome") { HeadTrackingDomeSection() }
                item(key = "head_tracking") { HeadTrackingToggleGroup() }
                item(key = "head_gestures") { HeadGesturesGroup() }
            }
        }
    }
}

private enum class HeadTrackingStatus {
    IDLE,
    CALIBRATING,
    CALIBRATED,
}

/** Concentric head-tracking dome reticle with tabular Pitch, Yaw, and Roll readouts. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HeadTrackingDomeSection() {
    val slice = rememberPodsSlice(PodsUiState::toHeadOrientationSlice)
    val scheme = MaterialTheme.colorScheme
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    val animPitch by animateFloatAsState(slice.pitchDeg, YoinMotion.fastSpatialSpec(), label = "domePitch")
    val animYaw by animateFloatAsState(slice.yawDeg, YoinMotion.fastSpatialSpec(), label = "domeYaw")
    val trackingStatus = when {
        slice.calibrated -> HeadTrackingStatus.CALIBRATED
        slice.trackingEnabled -> HeadTrackingStatus.CALIBRATING
        else -> HeadTrackingStatus.IDLE
    }

    Surface(
        modifier = Modifier.fillMaxWidth().seamGraphic(),
        shape = ContinuousRoundedCornerShape(28.dp),
        color = scheme.cardContainerColor(dark),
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
                val ringColor = scheme.outlineVariant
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
                val haloColor = when (trackingStatus) {
                    HeadTrackingStatus.CALIBRATED -> scheme.primaryContainer
                    HeadTrackingStatus.CALIBRATING -> scheme.tertiary.copy(alpha = 0.24f)
                    HeadTrackingStatus.IDLE -> scheme.surfaceContainerHigh
                }
                val dotColor = when (trackingStatus) {
                    HeadTrackingStatus.CALIBRATED -> scheme.primary
                    HeadTrackingStatus.CALIBRATING -> scheme.tertiary
                    HeadTrackingStatus.IDLE -> scheme.outline
                }
                drawCircle(
                    color = haloColor,
                    radius = 16.dp.toPx(),
                    center = Offset(cx + dx, cy + dy),
                )
                drawCircle(
                    color = dotColor,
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
            AnimatedContent(
                targetState = trackingStatus,
                transitionSpec = {
                    YoinMotion.fadeIn(YoinMotionRole.Expressive, YoinMotionSpeed.Fast)
                        .togetherWith(YoinMotion.fadeOut(YoinMotionRole.Expressive, YoinMotionSpeed.Fast))
                },
                label = "headTrackingCalibrationStatus",
            ) { status ->
                when (status) {
                    HeadTrackingStatus.CALIBRATING -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            LinearWavyProgressIndicator(
                                modifier = Modifier.width(128.dp),
                                color = scheme.tertiary,
                                trackColor = scheme.nestedControlContainerColor(dark),
                            )
                            Text(
                                text = stringResource(R.string.controls_head_calibrating),
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.tertiary,
                            )
                        }
                    }
                    HeadTrackingStatus.CALIBRATED -> {
                        Text(
                            text = stringResource(R.string.controls_head_calibrated),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.primary,
                        )
                    }
                    HeadTrackingStatus.IDLE -> Unit
                }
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
private fun HeadTrackingToggleGroup() {
    val slice = rememberPodsSlice(PodsUiState::toHeadOrientationSlice)
    val subtitle = if (slice.trackingEnabled && !slice.calibrated) {
        stringResource(R.string.status_calibrating)
    } else {
        stringResource(R.string.controls_head_tracking_sub)
    }
    Column {
        CalmSectionLabel(stringResource(R.string.controls_head_tracking))
        GroupedSwitchRow(
            title = stringResource(R.string.controls_head_tracking),
            subtitle = subtitle,
            checked = slice.trackingEnabled,
            onCheckedChange = { v -> PodsRepository.updateControls { it.copy(headTrackingEnabled = v) } },
            shape = groupedRowShape(0, 1),
        )
    }
}

@Composable
private fun HeadGesturesGroup() {
    val context = LocalContext.current
    val slice = rememberPodsSlice(PodsUiState::toHeadOrientationSlice)
    val soundFeedback by AppSettings.headGestureSoundFeedback.state.collectAsState()
    val callPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ ->
        PodsRepository.onCallPermissionsChanged?.invoke()
    }
    val gestureNote = slice.lastHeadGesture?.let { gesture ->
        when (gesture) {
            HeadGesture.NOD_YES -> stringResource(R.string.gesture_nod_yes)
            HeadGesture.SHAKE_NO -> stringResource(R.string.gesture_shake_no)
        }
    } ?: stringResource(R.string.controls_head_gestures_sub)
    val expanded = slice.headGesturesEnabled

    Column {
        CalmSectionLabel(stringResource(R.string.controls_head_gestures))
        GroupedSwitchRow(
            title = stringResource(R.string.controls_head_gestures),
            subtitle = gestureNote,
            checked = expanded,
            onCheckedChange = { v ->
                PodsRepository.updateControls { it.copy(headGesturesEnabled = v) }
                if (v && !PodsRepository.state.value.previewDemoMode &&
                    (!HeadGestureCallController.hasReadPhoneStatePermission(context) ||
                        !HeadGestureCallController.hasAnswerCallsPermission(context))
                ) {
                    callPermLauncher.launch(
                        arrayOf(
                            Manifest.permission.READ_PHONE_STATE,
                            Manifest.permission.ANSWER_PHONE_CALLS,
                        ),
                    )
                }
            },
            shape = groupedRowShape(0, if (expanded) 2 else 1),
        )
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(YoinMotion.defaultSpatialSpec()) + fadeIn(YoinMotion.fastEffectsSpec()),
            exit = shrinkVertically(YoinMotion.defaultSpatialSpec()) + fadeOut(YoinMotion.fastEffectsSpec()),
        ) {
            Column(modifier = Modifier.padding(top = GroupedRowGap)) {
                GroupedSwitchRow(
                    title = stringResource(R.string.controls_head_sound_feedback),
                    checked = soundFeedback,
                    onCheckedChange = { AppSettings.set(AppSettings.headGestureSoundFeedback, it) },
                    shape = groupedRowShape(1, 2),
                )
            }
        }
    }
}

@Composable
fun StemTimingScreen(onBack: () -> Unit) {
    val wc = widthClass()
    val shortWindow = isShortWindow()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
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
            CalmSubPageHeader(
                title = stringResource(R.string.controls_timing_entry),
                onBack = onBack,
            )
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 24.dp),
            ) {
                LazyColumn(
                    state = leftState,
                    modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(leftState),
                    contentPadding = PaddingValues(top = 4.dp, bottom = navBottom + 28.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    item(key = "stem_press") { StemPressTimingGroup() }
                }
                LazyColumn(
                    state = rightState,
                    modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(rightState),
                    contentPadding = PaddingValues(top = 4.dp, bottom = navBottom + 28.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    item(key = "volume_control") { VolumeSwipeGroup() }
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
            CalmSubPageHeader(
                title = stringResource(R.string.controls_timing_entry),
                onBack = onBack,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            LazyColumn(
                state = singleState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .seamViewport(singleState),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = navBottom + 32.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                item(key = "stem_press") { StemPressTimingGroup() }
                item(key = "volume_control") { VolumeSwipeGroup() }
            }
        }
    }
}

@Composable
private fun StemPressTimingGroup() {
    val slice = rememberPodsSlice(PodsUiState::toStemsAndCallsSlice)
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
    Column {
        CalmSectionLabel(stringResource(R.string.controls_stem_press_section))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            GroupedSegmentedRow(
                title = stringResource(R.string.controls_press_speed),
                options = speedOptions,
                selectedIndex = slice.pressSpeed,
                onSelect = { idx -> PodsRepository.updateControls { it.copy(pressSpeed = idx) } },
                shape = groupedRowShape(0, 2),
            )
            GroupedSegmentedRow(
                title = stringResource(R.string.controls_hold_duration),
                options = holdOptions,
                selectedIndex = slice.holdDuration,
                onSelect = { idx -> PodsRepository.updateControls { it.copy(holdDuration = idx) } },
                shape = groupedRowShape(1, 2),
            )
        }
    }
}

@Composable
private fun VolumeSwipeGroup() {
    val slice = rememberPodsSlice(PodsUiState::toStemsAndCallsSlice)
    if (!controlsVisibilityFor(slice.model).showVolumeSwipe) return
    val speedOptions = listOf(
        stringResource(R.string.speed_default),
        stringResource(R.string.speed_slower),
        stringResource(R.string.speed_slowest),
    )
    val expanded = slice.volumeSwipe
    Column {
        CalmSectionLabel(stringResource(R.string.controls_volume_section))
        GroupedSwitchRow(
            title = stringResource(R.string.controls_volume_swipe),
            checked = expanded,
            onCheckedChange = { v -> PodsRepository.updateControls { it.copy(volumeSwipe = v) } },
            shape = groupedRowShape(0, if (expanded) 2 else 1),
        )
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(YoinMotion.defaultSpatialSpec()) + fadeIn(YoinMotion.fastEffectsSpec()),
            exit = shrinkVertically(YoinMotion.defaultSpatialSpec()) + fadeOut(YoinMotion.fastEffectsSpec()),
        ) {
            Column(modifier = Modifier.padding(top = GroupedRowGap)) {
                GroupedSegmentedRow(
                    title = stringResource(R.string.controls_volume_speed),
                    options = speedOptions,
                    selectedIndex = slice.volumeSwipeSpeed,
                    onSelect = { idx -> PodsRepository.updateControls { it.copy(volumeSwipeSpeed = idx) } },
                    shape = groupedRowShape(1, 2),
                )
            }
        }
    }
}

@Composable
fun CallsAndMicScreen(onBack: () -> Unit) {
    val wc = widthClass()
    val shortWindow = isShortWindow()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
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
            CalmSubPageHeader(
                title = stringResource(R.string.controls_calls_entry),
                onBack = onBack,
            )
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 24.dp),
            ) {
                LazyColumn(
                    state = leftState,
                    modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(leftState),
                    contentPadding = PaddingValues(top = 4.dp, bottom = navBottom + 28.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    item(key = "calls") { CallsGroup() }
                }
                LazyColumn(
                    state = rightState,
                    modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(rightState),
                    contentPadding = PaddingValues(top = 4.dp, bottom = navBottom + 28.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    item(key = "mic") { MicrophoneGroup() }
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
            CalmSubPageHeader(
                title = stringResource(R.string.controls_calls_entry),
                onBack = onBack,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            LazyColumn(
                state = singleState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .seamViewport(singleState),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = navBottom + 32.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                item(key = "calls") { CallsGroup() }
                item(key = "mic") { MicrophoneGroup() }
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
            GroupedActionRow(
                title = stringResource(R.string.controls_call_answer),
                value = stringResource(R.string.controls_press_once),
                onClick = null,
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
