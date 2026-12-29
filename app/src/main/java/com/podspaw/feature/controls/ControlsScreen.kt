package com.podspaw.feature.controls

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.podspaw.R
import com.podspaw.BuildConfig
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.PodsRepository
import com.podspaw.data.HardwareSettings
import com.podspaw.data.PodsUiState
import com.podspaw.data.ListeningIssue
import com.podspaw.ui.components.HardwareSliderScope
import com.podspaw.ui.components.rememberControlTarget
import com.podspaw.protocol.AirPodsFormFactor
import com.podspaw.protocol.AacpPacketCodec
import com.podspaw.protocol.AirPodsModelSpec
import com.podspaw.protocol.Capability
import com.podspaw.protocol.HeadGesture
import com.podspaw.ui.components.CalmSectionLabel
import com.podspaw.ui.components.CalmSubPageHeader
import com.podspaw.ui.components.GroupedActionRow
import com.podspaw.ui.components.GroupedMultiToggleRow
import com.podspaw.ui.components.GroupedRowGap
import com.podspaw.ui.components.GroupedSliderRow
import com.podspaw.ui.components.GroupedSwitchRow
import com.podspaw.ui.components.PodsModalBottomSheet
import com.podspaw.ui.components.SheetButtonLabel
import com.podspaw.ui.components.WidthClass
import com.podspaw.ui.components.groupedRowShape
import com.podspaw.ui.components.isShortWindow
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.components.rememberSheetFinisher
import com.podspaw.ui.components.rememberToast
import com.podspaw.ui.components.seam.seamViewport
import com.podspaw.ui.components.sheetBottomPadding
import com.podspaw.ui.components.topAndSideInsets
import com.podspaw.ui.components.widthClass
import com.podspaw.ui.shell.rememberPodsSlice
import com.podspaw.ui.theme.YoinMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

@Immutable
internal data class StemsAndCallsSlice(
    val listeningCycleMask: Int,
    val answerCallAction: Int,
    val muteCallAction: Int,
    val endCallAction: Int,
    val micMode: Int,
    val pressSpeed: Int,
    val holdDuration: Int,
    val chimeVolume: Int = 80,
    val chimeMinimum: Int = 0,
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
    val ancSubtitle: Int?,
    val crownRotationReversed: Boolean,
    val pauseOnSleep: Boolean,
    val allowOffListeningMode: Boolean,
    val optimizedBatteryCharging: Boolean = true,
    val ppeWorkspaceProtection: Boolean = false,
    val canWritePpe: Boolean,
    val canWriteCrown: Boolean,
    val model: AirPodsModelSpec,
)

internal fun PodsUiState.toStemsAndCallsSlice(): StemsAndCallsSlice = StemsAndCallsSlice(
    listeningCycleMask = controls.listeningCycleMask,
    answerCallAction = controls.answerCallAction,
    muteCallAction = controls.muteCallAction,
    endCallAction = controls.endCallAction,
    micMode = controls.micMode,
    pressSpeed = controls.pressSpeed,
    holdDuration = controls.holdDuration,
    chimeVolume = controls.chimeVolume,
    chimeMinimum = HardwareSettings.chimeMinimum(this),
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
    ancWithOneBud = listeningSync.pendingOneBud ?: controls.ancWithOneBud,
    ancSubtitle = when {
        listeningSync.pendingOneBud != null -> R.string.anc_setting_pending
        listeningSync.oneBudIssue == ListeningIssue.FAILED -> R.string.anc_setting_failed
        !listeningSync.oneBudKnown && !listeningSync.oneBudWritten -> R.string.anc_setting_unconfirmed
        else -> null
    },
    crownRotationReversed = controls.crownRotationReversed,
    pauseOnSleep = controls.pauseOnSleep,
    allowOffListeningMode = controls.allowOffListeningMode,
    optimizedBatteryCharging = controls.optimizedBatteryCharging,
    ppeWorkspaceProtection = controls.ppeWorkspaceProtection,
    canWritePpe = isConnected && HardwareSettings.ppe.supportedBy(this),
    canWriteCrown = isConnected && HardwareSettings.crown.supportedBy(this),
    model = model,
)

// Both lists start with Gestures. The one-bud switch is first in the following group.
internal fun ControlsVisibility.oneBudTargetIndex(requested: Boolean): Int? =
    if (requested && showAncToggles) 1 else null

private suspend fun LazyListState.scrollToHearingGroup(target: Int) {
    if (!canScrollForward) return
    val layout = layoutInfo
    val items = layout.visibleItemsInfo
    val last = items.lastOrNull() ?: return
    // In short windows only the preceding gestures group may have been laid out.
    val offset = items.firstOrNull { it.index == target }?.offset
        ?: items.firstOrNull { it.index == target - 1 }?.let { it.offset + it.size + layout.mainAxisItemSpacing }
        ?: return
    // Decelerate into the real end of a short list rather than hitting it at full speed.
    val distance = if (last.index == layout.totalItemsCount - 1) {
        minOf(offset, last.offset + last.size + layout.afterContentPadding - layout.viewportEndOffset)
    } else offset
    if (distance > 0) {
        val pixels = distance.toFloat()
        animateScrollBy(pixels, YoinMotion.settingsScrollSpring(pixels))
    }
}

/** Let the destination arrive before moving its list. A user drag owns the scroll from then on. */
internal suspend fun revealOneBudSetting(
    ready: () -> Boolean,
    userScrolled: () -> Boolean,
    scrollToGroup: suspend () -> Unit,
    showHighlight: suspend (Boolean) -> Unit,
) {
    snapshotFlow { ready() || userScrolled() }.first { it }
    if (userScrolled()) return
    repeat(2) { withFrameNanos { } }
    if (!ready() || userScrolled()) return
    scrollToGroup()
    if (!ready()) return
    showHighlight(true)
    delay(900L)
    showHighlight(false)
}

@Composable
fun ControlsScreen(
    onBack: () -> Unit,
    onOpenHeadTracking: () -> Unit,
    onOpenStemTiming: () -> Unit,
    onOpenCallsAndMic: () -> Unit,
    focusOneBud: Boolean = false,
    pageSettled: Boolean = true,
) {
    val wc = widthClass()
    val shortWindow = isShortWindow()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val twoColumns = wc == WidthClass.Expanded || shortWindow
    val visibility = controlsVisibilityFor(rememberPodsSlice { it.model })
    val showNoiseAndHearing = visibility.showNoiseAndHearingSection
    val target = visibility.oneBudTargetIndex(focusOneBud)
    // The static preview shows the landing frame. Real entries always start at the top.
    val preview = LocalInspectionMode.current
    val previewIndex = if (preview) target ?: 0 else 0
    val leftState = rememberLazyListState(if (twoColumns) previewIndex else 0)
    val rightState = rememberLazyListState()
    val singleState = rememberLazyListState(if (twoColumns) 0 else previewIndex)
    val highlight = if (target != null) remember { Animatable(if (preview) 1f else 0f) } else null
    if (target != null && highlight != null && !preview) {
        val settled by rememberUpdatedState(pageSettled)
        val list = if (twoColumns) leftState else singleState
        val enter = YoinMotion.defaultEffectsSpec<Float>()
        val fade = YoinMotion.slowEffectsSpec<Float>()
        // Phase changes, including a cancelled back gesture, must not replay this entry action.
        LaunchedEffect(highlight) {
            revealOneBudSetting(
                ready = { settled && list.layoutInfo.totalItemsCount > target },
                userScrolled = { list.isScrollInProgress || list.canScrollBackward },
                scrollToGroup = { list.scrollToHearingGroup(target) },
                showHighlight = { visible ->
                    highlight.animateTo(if (visible) 1f else 0f, if (visible) enter else fade)
                },
            )
        }
    }

    if (twoColumns) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .topAndSideInsets()
                .padding(horizontal = if (shortWindow) 16.dp else 24.dp),
        ) {
            CalmSubPageHeader(title = stringResource(R.string.entry_controls), onBack = onBack)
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
                    item(key = "gestures") {
                        ControlsAndGesturesGroup(
                            onOpenHeadTracking = onOpenHeadTracking,
                            onOpenStemTiming = onOpenStemTiming,
                        )
                    }
                    if (showNoiseAndHearing) {
                        item(key = "noise_hearing") { NoiseControlAndHearingGroup(highlight?.asState()) }
                    }
                }
                LazyColumn(
                    state = rightState,
                    modifier = Modifier.weight(1.05f).fillMaxHeight().seamViewport(rightState),
                    contentPadding = PaddingValues(top = 4.dp, bottom = navBottom + 28.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    item(key = "calls_tones") {
                        CallsAndTonesGroup(onOpenCallsAndMic = onOpenCallsAndMic)
                    }
                    item(key = "device") { DeviceAndBatteryGroup() }
                }
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .readingWidth(max = 760.dp)
                .topAndSideInsets(),
        ) {
            CalmSubPageHeader(
                title = stringResource(R.string.entry_controls),
                onBack = onBack,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            LazyColumn(
                state = singleState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .seamViewport(singleState),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 4.dp,
                    bottom = navBottom + 32.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                item(key = "gestures") {
                    ControlsAndGesturesGroup(
                        onOpenHeadTracking = onOpenHeadTracking,
                        onOpenStemTiming = onOpenStemTiming,
                    )
                }
                if (showNoiseAndHearing) {
                    item(key = "noise_hearing") { NoiseControlAndHearingGroup(highlight?.asState()) }
                }
                item(key = "calls_tones") {
                    CallsAndTonesGroup(onOpenCallsAndMic = onOpenCallsAndMic)
                }
                item(key = "device") { DeviceAndBatteryGroup() }
            }
        }
    }
}

@Composable
private fun ControlsAndGesturesGroup(
    onOpenHeadTracking: () -> Unit,
    onOpenStemTiming: () -> Unit,
) {
    val head = rememberPodsSlice(PodsUiState::toHeadOrientationSlice)
    val stems = rememberPodsSlice(PodsUiState::toStemsAndCallsSlice)
    val switches = rememberPodsSlice(PodsUiState::toAccessibilitySwitchesSlice)
    val visibility = controlsVisibilityFor(switches.model)

    val target = rememberControlTarget()
    val cycleBits = remember(visibility.showCycleAdaptive, switches.allowOffListeningMode) {
        buildList {
            if (switches.allowOffListeningMode) add(0)
            add(1)
            add(2)
            if (visibility.showCycleAdaptive) add(3)
        }
    }
    val cycleItems = cycleBits.map { bit ->
        val label = when (bit) {
            0 -> stringResource(R.string.mode_off)
            1 -> stringResource(R.string.mode_anc_short)
            2 -> stringResource(R.string.mode_transparency_short)
            else -> stringResource(R.string.mode_adaptive)
        }
        label to ((stems.listeningCycleMask and (1 shl bit)) != 0)
    }

    val headValue = when {
        head.trackingEnabled && !head.calibrated -> stringResource(R.string.status_calibrating)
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
        if (visibility.showCycleMask) {
            add { idx, count ->
                GroupedMultiToggleRow(
                    title = stringResource(R.string.controls_cycle_modes),
                    items = cycleItems,
                    onToggle = { listIdx ->
                        val bit = cycleBits[listIdx]
                        PodsRepository.editIfCurrent(target) {
                            PodsRepository.updateControls {
                                it.copy(listeningCycleMask = it.listeningCycleMask xor (1 shl bit))
                            }
                        }
                    },
                    shape = groupedRowShape(idx, count),
                )
            }
        }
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
                    enabled = switches.canWriteCrown,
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
private fun NoiseControlAndHearingGroup(highlight: State<Float>?) {
    val switches = rememberPodsSlice(PodsUiState::toAccessibilitySwitchesSlice)
    val visibility = controlsVisibilityFor(switches.model)
    val rows = buildList<@Composable (Int, Int) -> Unit> {
        if (visibility.showAncToggles && switches.model.formFactor != AirPodsFormFactor.MAX) {
            add { idx, count ->
                GroupedSwitchRow(
                    title = stringResource(R.string.controls_anc_one_bud),
                    highlight = highlight,
                    checked = switches.ancWithOneBud,
                    subtitle = switches.ancSubtitle?.let { stringResource(it) },
                    enabled = switches.ancSubtitle != R.string.anc_setting_pending,
                    onCheckedChange = { v -> PodsRepository.updateControls { it.copy(ancWithOneBud = v) } },
                    shape = groupedRowShape(idx, count),
                )
            }
        }
        if (visibility.showAncToggles) {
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
                    enabled = switches.canWritePpe,
                    onCheckedChange = { v -> PodsRepository.setPpeWorkspaceProtection(v) },
                    shape = groupedRowShape(idx, count),
                )
            }
        }
    }
    if (rows.isEmpty()) return

    Column {
        CalmSectionLabel(stringResource(R.string.controls_noise_hearing_section))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            rows.forEachIndexed { idx, row -> row(idx, rows.size) }
        }
    }
}

@Composable
private fun CallsAndTonesGroup(
    onOpenCallsAndMic: () -> Unit,
) = HardwareSliderScope<Int>(PodsRepository::setChimeVolume) { chimeCoalescer ->
    val stems = rememberPodsSlice(PodsUiState::toStemsAndCallsSlice)
    // Keep sub-percent movement and ignore incoming values for the life of this gesture.
    // HardwareSliderScope discards the draft if the reader or target changes.
    var draft by remember(stems.chimeMinimum) { mutableStateOf<Float?>(null) }
    val localChime = draft ?: stems.chimeVolume.toFloat()
    val label = "${localChime.roundToInt()}%"
    val micLabel = when (stems.micMode.coerceIn(0, 2)) {
        1 -> stringResource(R.string.mic_right)
        2 -> stringResource(R.string.mic_left)
        else -> stringResource(R.string.mic_auto)
    }

    Column {
        CalmSectionLabel(stringResource(R.string.controls_calls_tones_section))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            GroupedActionRow(
                title = stringResource(R.string.controls_calls_entry),
                subtitle = stringResource(R.string.controls_calls_entry_sub),
                value = micLabel,
                onClick = onOpenCallsAndMic,
                shape = groupedRowShape(0, 2),
            )
            GroupedSliderRow(
                title = stringResource(R.string.controls_tone_volume),
                valueLabel = label,
                value = localChime,
                valueRange = stems.chimeMinimum.toFloat()..100f,
                sliderModifier = Modifier
                    .toneVolumeTrack(stems.chimeMinimum, localChime)
                    .semantics { stateDescription = label },
                onValueChange = { v ->
                    if (BuildConfig.DEBUG && draft == null) DiagnosticsLog.log("Settings", "Tone start=${stems.chimeVolume}")
                    draft = v
                },
                onValueChangeFinished = {
                    draft?.let { value ->
                        val level = value.roundToInt()
                        if (BuildConfig.DEBUG) DiagnosticsLog.log("Settings", "Tone release=$level")
                        if (level != stems.chimeVolume) chimeCoalescer.commitNow(level)
                        draft = null
                    }
                },
                shape = groupedRowShape(1, 2),
            )
        }
    }
}

@Composable
private fun DeviceAndBatteryGroup() {
    val switches = rememberPodsSlice(PodsUiState::toAccessibilitySwitchesSlice)
    val deviceName = rememberPodsSlice(PodsUiState::toDeviceNameSlice).deviceName
    val visibility = controlsVisibilityFor(switches.model)
    val scheme = MaterialTheme.colorScheme
    val target = rememberControlTarget()
    var showRenameSheet by remember(target) { mutableStateOf(false) }
    var showDisconnectSheet by remember(target) { mutableStateOf(false) }
    val toast = rememberToast()
    val submittedLabel = stringResource(R.string.controls_rename_submitted)
    val disconnectedToast = stringResource(R.string.controls_disconnected_toast)

    val rows = buildList<@Composable (Int, Int) -> Unit> {
        add { idx, count ->
            GroupedActionRow(
                title = stringResource(R.string.controls_device_name),
                value = deviceName,
                actionText = stringResource(R.string.controls_rename),
                minHeight = 76.dp,
                onClick = { showRenameSheet = true },
                shape = groupedRowShape(idx, count),
            )
        }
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
                title = stringResource(R.string.controls_disconnect),
                containerColor = scheme.errorContainer,
                titleColor = scheme.onErrorContainer,
                titleFontWeight = FontWeight.Medium,
                onClick = { showDisconnectSheet = true },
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

    if (showRenameSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val finisher = rememberSheetFinisher(sheetState) { showRenameSheet = false }
        var draft by remember(deviceName) { mutableStateOf(deviceName) }
        val validName = draft.isNotBlank() && draft.trim() == AacpPacketCodec.deviceName(draft)
        PodsModalBottomSheet(
            onDismissRequest = { showRenameSheet = false },
            sheetState = sheetState,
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
                    onValueChange = { draft = it },
                    isError = draft.isNotBlank() && !validName,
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
                        enabled = !finisher.finishing && validName && draft.trim() != deviceName,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                        onClick = {
                            PodsRepository.editIfCurrent(target) {
                                if (PodsRepository.renameDevice(draft)) finisher.finish("rename", submittedLabel)
                            }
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

    if (showDisconnectSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val finisher = rememberSheetFinisher(sheetState) { showDisconnectSheet = false }
        PodsModalBottomSheet(
            onDismissRequest = { showDisconnectSheet = false },
            sheetState = sheetState,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = sheetBottomPadding(16.dp)),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.controls_disconnect_confirm_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.controls_disconnect_confirm_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        enabled = !finisher.finishing,
                        onClick = { finisher.close() },
                    ) { Text(stringResource(R.string.eq_cancel)) }
                    FilledTonalButton(
                        enabled = !finisher.finishing,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = scheme.errorContainer,
                            contentColor = scheme.onErrorContainer,
                        ),
                        onClick = {
                            if (target != null && target == PodsRepository.state.value.controlTarget) {
                                PodsRepository.requestDisconnect()
                                toast(disconnectedToast)
                            }
                            finisher.close()
                        },
                    ) {
                        Text(stringResource(R.string.controls_disconnect_confirm_action))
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
) {
    val showNoiseAndHearingSection: Boolean
        get() = showAncToggles || showPpeProtection
}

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
