package com.podspaw.feature.hearing

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.podspaw.R
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.data.SliderWriteCoalescer
import com.podspaw.protocol.HearingAidConfig
import com.podspaw.protocol.TransparencyConfig
import com.podspaw.ui.components.CalmSectionLabel
import com.podspaw.ui.components.CalmSubPageHeader
import com.podspaw.ui.components.GroupedActionRow
import com.podspaw.ui.components.GroupedRowGap
import com.podspaw.ui.components.GroupedSliderRow
import com.podspaw.ui.components.GroupedSwitchRow
import com.podspaw.ui.components.SheetInsets
import com.podspaw.ui.components.WidthClass
import com.podspaw.ui.components.groupedRowShape
import com.podspaw.ui.components.isShortWindow
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.components.rememberSheetProperties
import com.podspaw.ui.components.seam.seamGraphic
import com.podspaw.ui.components.seam.seamViewport
import com.podspaw.ui.components.widthClass
import com.podspaw.ui.shell.rememberPodsSlice
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.YoinMotion
import kotlin.math.roundToInt

@Composable
fun CustomTransparencyScreen(onBack: () -> Unit) {
    val wc = widthClass()
    val shortWindow = isShortWindow()
    CustomTransparencyBody(
        twoPane = wc == WidthClass.Expanded || shortWindow,
        shortWindow = shortWindow,
        onBack = onBack,
    )
}

@Composable
private fun CustomTransparencyBody(
    twoPane: Boolean,
    shortWindow: Boolean,
    onBack: () -> Unit,
) {
    val t = rememberPodsSlice(PodsUiState::toTransparencySlice).config
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var local by remember { mutableStateOf(t) }
    var isDragging by remember { mutableStateOf(false) }
    LaunchedEffect(t) {
        if (!isDragging) {
            local = t
        }
    }
    val coalescer = remember(scope) {
        SliderWriteCoalescer<TransparencyConfig>(scope = scope) { cfg ->
            PodsRepository.updateTransparency(cfg)
        }
    }

    val balanceCenterLabel = stringResource(R.string.hearing_balance_center)
    val balanceLeftTemplate = stringResource(R.string.hearing_balance_left, 0)
    val balanceRightTemplate = stringResource(R.string.hearing_balance_right, 0)
    val toneNeutralLabel = stringResource(R.string.hearing_tone_neutral)
    val toneDarkerTemplate = stringResource(R.string.hearing_tone_darker, 0)
    val toneBrighterTemplate = stringResource(R.string.hearing_tone_brighter, 0)

    val formatSignedPct: (Float) -> String = { v ->
        val pct = (v.coerceIn(-1f, 1f) * 100f).roundToInt()
        if (pct > 0) "+$pct%" else "$pct%"
    }
    val formatPct: (Float) -> String = { v ->
        "${(v.coerceIn(0f, 1f) * 100f).roundToInt()}%"
    }
    val formatBalance: (Float) -> String = { value ->
        val (dir, pct) = classifySignedDirection(value)
        when (dir) {
            -1 -> balanceLeftTemplate.replace("0%", "$pct%")
            1 -> balanceRightTemplate.replace("0%", "$pct%")
            else -> balanceCenterLabel
        }
    }
    val formatTone: (Float) -> String = { value ->
        val (dir, pct) = classifySignedDirection(value)
        when (dir) {
            -1 -> toneDarkerTemplate.replace("0%", "$pct%")
            1 -> toneBrighterTemplate.replace("0%", "$pct%")
            else -> toneNeutralLabel
        }
    }

    val enableBlock: @Composable () -> Unit = {
        GroupedSwitchRow(
            title = stringResource(R.string.hearing_transparency_enable),
            checked = local.enabled,
            onCheckedChange = { enabled ->
                val updated = local.copy(enabled = enabled)
                local = updated
                coalescer.commitNow(updated)
            },
            shape = groupedRowShape(0, 1),
        )
    }

    val soundTuningBlock: @Composable () -> Unit = {
        Column {
            CalmSectionLabel(stringResource(R.string.hearing_sound_tuning))
            Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
                GroupedSliderRow(
                    title = stringResource(R.string.hearing_amplification),
                    valueLabel = formatSignedPct(local.amplification),
                    value = local.amplification,
                    valueRange = -1f..1f,
                    onValueChange = { v ->
                        isDragging = true
                        val updated = local.copy(amplification = v)
                        local = updated
                        coalescer.onValueChanged(updated)
                    },
                    onValueChangeFinished = {
                        isDragging = false
                        coalescer.onValueChangeFinished(local)
                    },
                    shape = groupedRowShape(0, 4),
                )
                GroupedSliderRow(
                    title = stringResource(R.string.hearing_balance),
                    valueLabel = formatBalance(local.balance),
                    value = local.balance,
                    valueRange = -1f..1f,
                    onValueChange = { v ->
                        isDragging = true
                        val updated = local.copy(balance = v)
                        local = updated
                        coalescer.onValueChanged(updated)
                    },
                    onValueChangeFinished = {
                        isDragging = false
                        coalescer.onValueChangeFinished(local)
                    },
                    shape = groupedRowShape(1, 4),
                )
                GroupedSliderRow(
                    title = stringResource(R.string.hearing_tone),
                    valueLabel = formatTone(local.tone),
                    value = local.tone,
                    valueRange = -1f..1f,
                    onValueChange = { v ->
                        isDragging = true
                        val updated = local.copy(tone = v)
                        local = updated
                        coalescer.onValueChanged(updated)
                    },
                    onValueChangeFinished = {
                        isDragging = false
                        coalescer.onValueChangeFinished(local)
                    },
                    shape = groupedRowShape(2, 4),
                )
                GroupedSliderRow(
                    title = stringResource(R.string.hearing_ambient_nr),
                    valueLabel = formatPct(local.ambientNoiseReduction),
                    value = local.ambientNoiseReduction,
                    valueRange = 0f..1f,
                    onValueChange = { v ->
                        isDragging = true
                        val updated = local.copy(ambientNoiseReduction = v)
                        local = updated
                        coalescer.onValueChanged(updated)
                    },
                    onValueChangeFinished = {
                        isDragging = false
                        coalescer.onValueChangeFinished(local)
                    },
                    shape = groupedRowShape(3, 4),
                )
            }
        }
    }

    val speechAndResetBlock: @Composable () -> Unit = {
        Column {
            CalmSectionLabel(stringResource(R.string.hearing_speech_reset))
            Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
                GroupedSwitchRow(
                    title = stringResource(R.string.hearing_conv_boost),
                    checked = local.conversationBoost,
                    onCheckedChange = { enabled ->
                        val updated = local.copy(conversationBoost = enabled)
                        local = updated
                        coalescer.commitNow(updated)
                    },
                    shape = groupedRowShape(0, 2),
                )
                GroupedActionRow(
                    title = stringResource(R.string.hearing_reset),
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        val reset = TransparencyConfig(enabled = local.enabled)
                        local = reset
                        isDragging = false
                        coalescer.commitNow(reset)
                    },
                    shape = groupedRowShape(1, 2),
                )
            }
        }
    }

    if (twoPane) {
        val leftState = rememberLazyListState()
        val rightState = rememberLazyListState()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = if (shortWindow) 16.dp else 24.dp),
        ) {
            CalmSubPageHeader(
                title = stringResource(R.string.hearing_transparency_custom),
                onBack = onBack,
            )
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 24.dp),
            ) {
                LazyColumn(
                    state = leftState,
                    modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(leftState),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item(key = "att_status") { AttStatusBanner() }
                    item(key = "enable") { enableBlock() }
                    item(key = "speech_reset") {
                        AnimatedVisibility(
                            visible = local.enabled,
                            enter = expandVertically(YoinMotion.defaultSpatialSpec()) + fadeIn(YoinMotion.fastEffectsSpec()),
                            exit = shrinkVertically(YoinMotion.defaultSpatialSpec()) + fadeOut(YoinMotion.fastEffectsSpec()),
                        ) {
                            speechAndResetBlock()
                        }
                    }
                }
                LazyColumn(
                    state = rightState,
                    modifier = Modifier.weight(1.05f).fillMaxHeight().seamViewport(rightState),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item(key = "tuning") {
                        AnimatedVisibility(
                            visible = local.enabled,
                            enter = expandVertically(YoinMotion.defaultSpatialSpec()) + fadeIn(YoinMotion.fastEffectsSpec()),
                            exit = shrinkVertically(YoinMotion.defaultSpatialSpec()) + fadeOut(YoinMotion.fastEffectsSpec()),
                        ) {
                            soundTuningBlock()
                        }
                    }
                }
            }
        }
    } else {
        val singleState = rememberLazyListState()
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
            item(key = "header") {
                CalmSubPageHeader(
                    title = stringResource(R.string.hearing_transparency_custom),
                    onBack = onBack,
                )
            }
            item(key = "att_status") { AttStatusBanner() }
            item(key = "enable") { enableBlock() }
            item(key = "tuning_and_speech") {
                AnimatedVisibility(
                    visible = local.enabled,
                    enter = expandVertically(YoinMotion.defaultSpatialSpec()) + fadeIn(YoinMotion.fastEffectsSpec()),
                    exit = shrinkVertically(YoinMotion.defaultSpatialSpec()) + fadeOut(YoinMotion.fastEffectsSpec()),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        soundTuningBlock()
                        speechAndResetBlock()
                    }
                }
            }
        }
    }
}

@Composable
fun HearingAidScreen(onBack: () -> Unit) {
    val wc = widthClass()
    val shortWindow = isShortWindow()
    HearingAidBody(
        twoPane = wc == WidthClass.Expanded || shortWindow,
        shortWindow = shortWindow,
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HearingAidBody(
    twoPane: Boolean,
    shortWindow: Boolean,
    onBack: () -> Unit,
) {
    val haSlice = rememberPodsSlice(PodsUiState::toHearingAidSlice)
    val h = haSlice.config
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var local by remember { mutableStateOf(h) }
    var isDragging by remember { mutableStateOf(false) }
    LaunchedEffect(h) {
        if (!isDragging) {
            local = h
        }
    }
    val coalescer = remember(scope) {
        SliderWriteCoalescer<HearingAidConfig>(scope = scope) { cfg ->
            PodsRepository.updateHearingAid(cfg)
        }
    }
    var earMode by remember { mutableStateOf(AudiogramEarMode.BOTH) }
    var selectedBand by remember { mutableIntStateOf(2) } // 1 kHz default
    var showResetHearingAidSheet by remember { mutableStateOf(false) }

    LaunchedEffect(local.enabled) {
        if (!local.enabled) showResetHearingAidSheet = false
    }

    val balanceCenterLabel = stringResource(R.string.hearing_balance_center)
    val balanceLeftTemplate = stringResource(R.string.hearing_balance_left, 0)
    val balanceRightTemplate = stringResource(R.string.hearing_balance_right, 0)
    val toneNeutralLabel = stringResource(R.string.hearing_tone_neutral)
    val toneDarkerTemplate = stringResource(R.string.hearing_tone_darker, 0)
    val toneBrighterTemplate = stringResource(R.string.hearing_tone_brighter, 0)
    val formatSignedPct: (Float) -> String = { v ->
        val pct = (v.coerceIn(-1f, 1f) * 100f).roundToInt()
        if (pct > 0) "+$pct%" else "$pct%"
    }
    val formatPct: (Float) -> String = { v ->
        "${(v.coerceIn(0f, 1f) * 100f).roundToInt()}%"
    }
    val formatBalance: (Float) -> String = { value ->
        val (dir, pct) = classifySignedDirection(value)
        when (dir) {
            -1 -> balanceLeftTemplate.replace("0%", "$pct%")
            1 -> balanceRightTemplate.replace("0%", "$pct%")
            else -> balanceCenterLabel
        }
    }
    val formatTone: (Float) -> String = { value ->
        val (dir, pct) = classifySignedDirection(value)
        when (dir) {
            -1 -> toneDarkerTemplate.replace("0%", "$pct%")
            1 -> toneBrighterTemplate.replace("0%", "$pct%")
            else -> toneNeutralLabel
        }
    }

    val enableBlock: @Composable () -> Unit = {
        GroupedSwitchRow(
            title = stringResource(R.string.hearing_aid_enable),
            checked = local.enabled,
            onCheckedChange = { enabled ->
                val updated = local.copy(enabled = enabled)
                local = updated
                coalescer.commitNow(updated)
            },
            shape = groupedRowShape(0, 1),
        )
    }

    val audiogramBlock: @Composable () -> Unit = {
        Column {
            CalmSectionLabel(stringResource(R.string.hearing_audiogram_section))
            Surface(
                modifier = Modifier.fillMaxWidth().seamGraphic(),
                shape = ContinuousRoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    AudiogramEditor(
                        left = local.leftAudiogram,
                        right = local.rightAudiogram,
                        enabled = local.enabled,
                        earMode = earMode,
                        selectedBand = selectedBand,
                        onEarModeChange = { earMode = it },
                        onSelectBand = { selectedBand = it },
                        onAudiogramDrag = { nextLeft, nextRight ->
                            isDragging = true
                            val updated = local.copy(leftAudiogram = nextLeft, rightAudiogram = nextRight)
                            local = updated
                            coalescer.onValueChanged(updated)
                        },
                        onAudiogramDragEnd = { nextLeft, nextRight ->
                            isDragging = false
                            val updated = local.copy(leftAudiogram = nextLeft, rightAudiogram = nextRight)
                            local = updated
                            coalescer.onValueChangeFinished(updated)
                        },
                        onAudiogramDragCancel = {
                            isDragging = false
                            local = h
                            coalescer.cancel()
                        },
                        onAudiogramChange = { nextLeft, nextRight ->
                            val updated = local.copy(leftAudiogram = nextLeft, rightAudiogram = nextRight)
                            local = updated
                            coalescer.commitNow(updated)
                        },
                    )
                }
            }
        }
    }

    val soundTuningBlock: @Composable () -> Unit = {
        Column {
            CalmSectionLabel(stringResource(R.string.hearing_sound_tuning))
            Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
                GroupedSliderRow(
                    title = stringResource(R.string.hearing_amplification),
                    valueLabel = formatSignedPct(local.amplification),
                    value = local.amplification,
                    valueRange = -1f..1f,
                    onValueChange = { v ->
                        isDragging = true
                        val updated = local.copy(amplification = v)
                        local = updated
                        coalescer.onValueChanged(updated)
                    },
                    onValueChangeFinished = {
                        isDragging = false
                        coalescer.onValueChangeFinished(local)
                    },
                    shape = groupedRowShape(0, 5),
                )
                GroupedSliderRow(
                    title = stringResource(R.string.hearing_balance),
                    valueLabel = formatBalance(local.balance),
                    value = local.balance,
                    valueRange = -1f..1f,
                    onValueChange = { v ->
                        isDragging = true
                        val updated = local.copy(balance = v)
                        local = updated
                        coalescer.onValueChanged(updated)
                    },
                    onValueChangeFinished = {
                        isDragging = false
                        coalescer.onValueChangeFinished(local)
                    },
                    shape = groupedRowShape(1, 5),
                )
                GroupedSliderRow(
                    title = stringResource(R.string.hearing_tone),
                    valueLabel = formatTone(local.tone),
                    value = local.tone,
                    valueRange = -1f..1f,
                    onValueChange = { v ->
                        isDragging = true
                        val updated = local.copy(tone = v)
                        local = updated
                        coalescer.onValueChanged(updated)
                    },
                    onValueChangeFinished = {
                        isDragging = false
                        coalescer.onValueChangeFinished(local)
                    },
                    shape = groupedRowShape(2, 5),
                )
                GroupedSliderRow(
                    title = stringResource(R.string.hearing_ambient_nr),
                    valueLabel = formatPct(local.ambientNoiseReduction),
                    value = local.ambientNoiseReduction,
                    valueRange = 0f..1f,
                    onValueChange = { v ->
                        isDragging = true
                        val updated = local.copy(ambientNoiseReduction = v)
                        local = updated
                        coalescer.onValueChanged(updated)
                    },
                    onValueChangeFinished = {
                        isDragging = false
                        coalescer.onValueChangeFinished(local)
                    },
                    shape = groupedRowShape(3, 5),
                )
                GroupedSliderRow(
                    title = stringResource(R.string.hearing_own_voice),
                    valueLabel = formatPct(local.ownVoiceAmplification),
                    value = local.ownVoiceAmplification,
                    valueRange = 0f..1f,
                    onValueChange = { v ->
                        isDragging = true
                        val updated = local.copy(ownVoiceAmplification = v)
                        local = updated
                        coalescer.onValueChanged(updated)
                    },
                    onValueChangeFinished = {
                        isDragging = false
                        coalescer.onValueChangeFinished(local)
                    },
                    shape = groupedRowShape(4, 5),
                )
            }
        }
    }

    val assistControlsBlock: @Composable () -> Unit = {
        Column {
            CalmSectionLabel(stringResource(R.string.hearing_assist_controls))
            Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
                GroupedSwitchRow(
                    title = stringResource(R.string.hearing_conv_boost),
                    checked = local.conversationBoost,
                    onCheckedChange = { enabled ->
                        val updated = local.copy(conversationBoost = enabled)
                        local = updated
                        coalescer.commitNow(updated)
                    },
                    shape = groupedRowShape(0, 5),
                )
                GroupedSwitchRow(
                    title = stringResource(R.string.hearing_hps_gain_swipe),
                    checked = haSlice.hpsGainSwipe,
                    onCheckedChange = { enabled ->
                        PodsRepository.updateControls { it.copy(hpsGainSwipe = enabled) }
                    },
                    shape = groupedRowShape(1, 5),
                )
                GroupedSwitchRow(
                    title = stringResource(R.string.hearing_media_assist),
                    checked = local.mediaAssist,
                    onCheckedChange = { enabled ->
                        val updated = local.copy(mediaAssist = enabled)
                        local = updated
                        coalescer.commitNow(updated)
                    },
                    shape = groupedRowShape(2, 5),
                )
                GroupedSwitchRow(
                    title = stringResource(R.string.hearing_phone_assist),
                    checked = local.phoneAssist,
                    onCheckedChange = { enabled ->
                        val updated = local.copy(phoneAssist = enabled)
                        local = updated
                        coalescer.commitNow(updated)
                    },
                    shape = groupedRowShape(3, 5),
                )
                GroupedActionRow(
                    title = stringResource(R.string.hearing_reset),
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        if (hasNonZeroAudiogram(local)) {
                            showResetHearingAidSheet = true
                        } else {
                            val reset = HearingAidConfig(enabled = local.enabled)
                            local = reset
                            isDragging = false
                            coalescer.commitNow(reset)
                        }
                    },
                    shape = groupedRowShape(4, 5),
                )
            }
        }
    }

    if (twoPane) {
        val leftState = rememberLazyListState()
        val rightState = rememberLazyListState()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = if (shortWindow) 16.dp else 24.dp),
        ) {
            CalmSubPageHeader(
                title = stringResource(R.string.hearing_aid),
                onBack = onBack,
            )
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
                    item(key = "att_status") { AttStatusBanner() }
                    item(key = "enable") { enableBlock() }
                    item(key = "audiogram") {
                        AnimatedVisibility(
                            visible = local.enabled,
                            enter = expandVertically(YoinMotion.defaultSpatialSpec()) + fadeIn(YoinMotion.fastEffectsSpec()),
                            exit = shrinkVertically(YoinMotion.defaultSpatialSpec()) + fadeOut(YoinMotion.fastEffectsSpec()),
                        ) {
                            audiogramBlock()
                        }
                    }
                    item(key = "safety") { HearingSafetyNotice() }
                }
                LazyColumn(
                    state = rightState,
                    modifier = Modifier.weight(1f).fillMaxHeight().seamViewport(rightState),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item(key = "tuning_and_assist") {
                        AnimatedVisibility(
                            visible = local.enabled,
                            enter = expandVertically(YoinMotion.defaultSpatialSpec()) + fadeIn(YoinMotion.fastEffectsSpec()),
                            exit = shrinkVertically(YoinMotion.defaultSpatialSpec()) + fadeOut(YoinMotion.fastEffectsSpec()),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                                soundTuningBlock()
                                assistControlsBlock()
                            }
                        }
                    }
                }
            }
        }
    } else {
        val singleState = rememberLazyListState()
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
            item(key = "header") {
                CalmSubPageHeader(
                    title = stringResource(R.string.hearing_aid),
                    onBack = onBack,
                )
            }
            item(key = "att_status") { AttStatusBanner() }
            item(key = "enable") { enableBlock() }
            item(key = "hearing_aid_details") {
                AnimatedVisibility(
                    visible = local.enabled,
                    enter = expandVertically(YoinMotion.defaultSpatialSpec()) + fadeIn(YoinMotion.fastEffectsSpec()),
                    exit = shrinkVertically(YoinMotion.defaultSpatialSpec()) + fadeOut(YoinMotion.fastEffectsSpec()),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        audiogramBlock()
                        soundTuningBlock()
                        assistControlsBlock()
                    }
                }
            }
            item(key = "safety") { HearingSafetyNotice() }
        }
    }

    if (showResetHearingAidSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showResetHearingAidSheet = false },
            sheetState = sheetState,
            contentWindowInsets = SheetInsets,
            properties = rememberSheetProperties(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.hearing_reset_confirm_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.hearing_reset_confirm_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { showResetHearingAidSheet = false }) {
                        Text(stringResource(R.string.hearing_cancel))
                    }
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            val reset = HearingAidConfig(enabled = local.enabled)
                            local = reset
                            isDragging = false
                            coalescer.commitNow(reset)
                            showResetHearingAidSheet = false
                        },
                    ) {
                        Text(stringResource(R.string.hearing_reset_confirm_action))
                    }
                }
            }
        }
    }
}
