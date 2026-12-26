package com.podspaw.feature.hearing

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.podspaw.R
import com.podspaw.data.PodsRepository
import com.podspaw.feature.controls.SubPageHeader
import com.podspaw.feature.controls.SwitchCardRow
import com.podspaw.feature.dashboard.SectionLabel
import com.podspaw.protocol.HearingAidConfig
import com.podspaw.protocol.TransparencyConfig
import com.podspaw.ui.components.SheetInsets
import com.podspaw.ui.components.WidthClass
import com.podspaw.ui.components.isShortWindow
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.components.rememberSheetProperties
import com.podspaw.ui.components.seam.seamGraphic
import com.podspaw.ui.components.seam.seamViewport
import com.podspaw.ui.components.widthClass
import com.podspaw.ui.shell.LocalPreviewPodsState
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.YoinMotion
import com.podspaw.ui.theme.withTabularFigures
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class AudiogramEarMode {
    LEFT,
    RIGHT,
    BOTH,
}

internal val AUDIOGRAM_FREQUENCIES_HZ = listOf(125, 250, 500, 1000, 2000, 4000, 6000, 8000)
internal val AUDIOGRAM_LABELS = listOf("125", "250", "500", "1k", "2k", "4k", "6k", "8k")
internal const val AUDIOGRAM_MIN_DB = 0f
internal const val AUDIOGRAM_MAX_DB = 60f
internal const val AUDIOGRAM_STEP_DB = 5f

internal fun formatAudiogramFrequency(hz: Int): String =
    if (hz >= 1000) "${hz / 1000} kHz" else "$hz Hz"

internal fun snapAudiogramDb(rawDb: Float): Float {
    val clamped = rawDb.coerceIn(AUDIOGRAM_MIN_DB, AUDIOGRAM_MAX_DB)
    return ((clamped / AUDIOGRAM_STEP_DB).roundToInt() * AUDIOGRAM_STEP_DB)
        .coerceIn(AUDIOGRAM_MIN_DB, AUDIOGRAM_MAX_DB)
}

internal fun yToAudiogramDb(y: Float, height: Float, verticalPaddingPx: Float): Float {
    val usable = (height - verticalPaddingPx * 2f).coerceAtLeast(1f)
    val norm = ((y - verticalPaddingPx) / usable).coerceIn(0f, 1f)
    return snapAudiogramDb(norm * AUDIOGRAM_MAX_DB)
}

internal fun xToAudiogramBand(x: Float, width: Float, horizontalPaddingPx: Float): Int {
    val usable = (width - horizontalPaddingPx * 2f).coerceAtLeast(1f)
    val norm = ((x - horizontalPaddingPx) / usable).coerceIn(0f, 1f)
    return (norm * (AUDIOGRAM_FREQUENCIES_HZ.lastIndex)).roundToInt()
        .coerceIn(0, AUDIOGRAM_FREQUENCIES_HZ.lastIndex)
}

internal fun normalizeAudiogramBands(values: List<Float>): List<Float> =
    List(AUDIOGRAM_FREQUENCIES_HZ.size) { idx ->
        values.getOrElse(idx) { 0f }.coerceIn(AUDIOGRAM_MIN_DB, AUDIOGRAM_MAX_DB)
    }

internal fun applyAudiogramBandEdit(
    left: List<Float>,
    right: List<Float>,
    bandIndex: Int,
    db: Float,
    mode: AudiogramEarMode,
): Pair<List<Float>, List<Float>> {
    val idx = bandIndex.coerceIn(0, AUDIOGRAM_FREQUENCIES_HZ.lastIndex)
    val snapped = snapAudiogramDb(db)
    val nextLeft = normalizeAudiogramBands(left).toMutableList()
    val nextRight = normalizeAudiogramBands(right).toMutableList()
    when (mode) {
        AudiogramEarMode.LEFT -> nextLeft[idx] = snapped
        AudiogramEarMode.RIGHT -> nextRight[idx] = snapped
        AudiogramEarMode.BOTH -> {
            nextLeft[idx] = snapped
            nextRight[idx] = snapped
        }
    }
    return nextLeft to nextRight
}

internal fun stepAudiogramBand(
    left: List<Float>,
    right: List<Float>,
    bandIndex: Int,
    deltaDb: Float,
    mode: AudiogramEarMode,
): Pair<List<Float>, List<Float>> {
    val idx = bandIndex.coerceIn(0, AUDIOGRAM_FREQUENCIES_HZ.lastIndex)
    val normLeft = normalizeAudiogramBands(left)
    val normRight = normalizeAudiogramBands(right)
    val nextLeft = normLeft.toMutableList()
    val nextRight = normRight.toMutableList()
    when (mode) {
        AudiogramEarMode.LEFT -> nextLeft[idx] = snapAudiogramDb(normLeft[idx] + deltaDb)
        AudiogramEarMode.RIGHT -> nextRight[idx] = snapAudiogramDb(normRight[idx] + deltaDb)
        AudiogramEarMode.BOTH -> {
            nextLeft[idx] = snapAudiogramDb(normLeft[idx] + deltaDb)
            nextRight[idx] = snapAudiogramDb(normRight[idx] + deltaDb)
        }
    }
    return nextLeft to nextRight
}

internal fun hasNonZeroAudiogram(config: HearingAidConfig): Boolean =
    config.leftAudiogram.any { it > 0.01f } || config.rightAudiogram.any { it > 0.01f }

/**
 * Classifies a signed [-1f, 1f] slider value around 0f into a direction (-1, 0, +1)
 * and unsigned magnitude percentage (0..100).
 */
internal fun classifySignedDirection(value: Float, deadzone: Float = 0.02f): Pair<Int, Int> {
    val clamped = value.coerceIn(-1f, 1f)
    if (abs(clamped) < deadzone) return 0 to 0
    val pct = (abs(clamped) * 100f).roundToInt().coerceIn(1, 100)
    return (if (clamped < 0f) -1 else 1) to pct
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HearingScreen(onBack: () -> Unit) {
    val liveState by PodsRepository.state.collectAsState()
    val state = LocalPreviewPodsState.current ?: liveState
    val t = state.transparencyConfig
    val h = state.hearingAidConfig
    val wc = widthClass()
    val shortWindow = isShortWindow()
    val haptics = LocalHapticFeedback.current
    val leftState = rememberLazyListState()
    val rightState = rememberLazyListState()
    val singleState = rememberLazyListState()

    var earMode by remember { mutableStateOf(AudiogramEarMode.BOTH) }
    var selectedBand by remember { mutableIntStateOf(3) } // 1 kHz default
    var showResetHearingAidSheet by remember { mutableStateOf(false) }

    LaunchedEffect(h.enabled) {
        if (!h.enabled) showResetHearingAidSheet = false
    }

    val balanceCenterLabel = stringResource(R.string.hearing_balance_center)
    val balanceLeftTemplate = stringResource(R.string.hearing_balance_left, 0)
    val balanceRightTemplate = stringResource(R.string.hearing_balance_right, 0)
    val toneNeutralLabel = stringResource(R.string.hearing_tone_neutral)
    val toneDarkerTemplate = stringResource(R.string.hearing_tone_darker, 0)
    val toneBrighterTemplate = stringResource(R.string.hearing_tone_brighter, 0)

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

    val transparencySection: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel(stringResource(R.string.hearing_transparency_custom))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = ContinuousRoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.hearing_transparency_enable),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = t.enabled,
                            onCheckedChange = {
                                haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
                                PodsRepository.updateTransparency(t.copy(enabled = it))
                            },
                        )
                    }
                    AnimatedVisibility(
                        visible = t.enabled,
                        enter = expandVertically(YoinMotion.defaultSpatialSpec()) + fadeIn(YoinMotion.fastEffectsSpec()),
                        exit = shrinkVertically(YoinMotion.defaultSpatialSpec()) + fadeOut(YoinMotion.fastEffectsSpec()),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            SignedPercentSlider(
                                label = stringResource(R.string.hearing_amplification),
                                value = t.amplification,
                                enabled = t.enabled,
                                onChange = { PodsRepository.updateTransparency(t.copy(amplification = it)) },
                            )
                            SignedPercentSlider(
                                label = stringResource(R.string.hearing_balance),
                                value = t.balance,
                                enabled = t.enabled,
                                valueFormatter = formatBalance,
                                onChange = { PodsRepository.updateTransparency(t.copy(balance = it)) },
                            )
                            SignedPercentSlider(
                                label = stringResource(R.string.hearing_tone),
                                value = t.tone,
                                enabled = t.enabled,
                                valueFormatter = formatTone,
                                onChange = { PodsRepository.updateTransparency(t.copy(tone = it)) },
                            )
                            PercentSlider(
                                label = stringResource(R.string.hearing_ambient_nr),
                                value = t.ambientNoiseReduction,
                                enabled = t.enabled,
                                onChange = { PodsRepository.updateTransparency(t.copy(ambientNoiseReduction = it)) },
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.hearing_conv_boost),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (t.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Switch(
                                    checked = t.conversationBoost,
                                    enabled = t.enabled,
                                    onCheckedChange = {
                                        haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
                                        PodsRepository.updateTransparency(t.copy(conversationBoost = it))
                                    },
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                TextButton(
                                    enabled = t.enabled,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        PodsRepository.updateTransparency(TransparencyConfig(enabled = t.enabled))
                                    },
                                ) {
                                    Icon(
                                        imageVector = YoinSymbols.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.hearing_reset))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val hearingAidSection: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.hearing_aid))
                Surface(
                    modifier = Modifier.fillMaxWidth().seamGraphic(),
                    shape = ContinuousRoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.hearing_aid_enable),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = h.enabled,
                                onCheckedChange = {
                                    haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
                                    PodsRepository.updateHearingAid(h.copy(enabled = it))
                                },
                            )
                        }

                        AnimatedVisibility(
                            visible = h.enabled,
                            enter = expandVertically(YoinMotion.defaultSpatialSpec()) + fadeIn(YoinMotion.fastEffectsSpec()),
                            exit = shrinkVertically(YoinMotion.defaultSpatialSpec()) + fadeOut(YoinMotion.fastEffectsSpec()),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                AudiogramEditor(
                                    left = h.leftAudiogram,
                                    right = h.rightAudiogram,
                                    enabled = h.enabled,
                                    earMode = earMode,
                                    selectedBand = selectedBand,
                                    onEarModeChange = { earMode = it },
                                    onSelectBand = { selectedBand = it },
                                    onAudiogramChange = { nextLeft, nextRight ->
                                        PodsRepository.updateHearingAid(
                                            h.copy(leftAudiogram = nextLeft, rightAudiogram = nextRight),
                                        )
                                    },
                                )

                                PercentSlider(
                                    label = stringResource(R.string.hearing_own_voice),
                                    value = h.ownVoiceAmplification,
                                    enabled = h.enabled,
                                    onChange = { PodsRepository.updateHearingAid(h.copy(ownVoiceAmplification = it)) },
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stringResource(R.string.hearing_media_assist),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (h.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Switch(
                                        checked = h.mediaAssist,
                                        enabled = h.enabled,
                                        onCheckedChange = {
                                            haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
                                            PodsRepository.updateHearingAid(h.copy(mediaAssist = it))
                                        },
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stringResource(R.string.hearing_phone_assist),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (h.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Switch(
                                        checked = h.phoneAssist,
                                        enabled = h.enabled,
                                        onCheckedChange = {
                                            haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
                                            PodsRepository.updateHearingAid(h.copy(phoneAssist = it))
                                        },
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                ) {
                                    TextButton(
                                        enabled = h.enabled,
                                        onClick = {
                                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                            if (hasNonZeroAudiogram(h)) {
                                                showResetHearingAidSheet = true
                                            } else {
                                                PodsRepository.updateHearingAid(HearingAidConfig(enabled = h.enabled))
                                            }
                                        },
                                    ) {
                                        Icon(
                                            imageVector = YoinSymbols.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.hearing_reset))
                                    }
                                }
                            }
                        }

                        HearingSafetyNotice()
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.hearing_protection))
                SwitchCardRow(
                    title = stringResource(R.string.toggle_loud_sound),
                    checked = state.loudSoundReduction,
                    onChange = { PodsRepository.setLoudSoundReduction(it) },
                )
            }
        }
    }

    if (wc == WidthClass.Expanded || shortWindow) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = if (shortWindow) 16.dp else 24.dp),
        ) {
            SubPageHeader(title = stringResource(R.string.entry_hearing), onBack = onBack)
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
                    item { transparencySection() }
                }
                LazyColumn(
                    state = rightState,
                    modifier = Modifier.weight(1.05f).fillMaxHeight().seamViewport(rightState),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item { hearingAidSection() }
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
            item { SubPageHeader(title = stringResource(R.string.entry_hearing), onBack = onBack) }
            item { transparencySection() }
            item { hearingAidSection() }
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
                            PodsRepository.updateHearingAid(HearingAidConfig(enabled = h.enabled))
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

@Composable
private fun HearingSafetyNotice() {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ContinuousRoundedCornerShape(14.dp),
        color = scheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = YoinSymbols.Info,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 1.dp).size(16.dp),
            )
            Text(
                text = stringResource(R.string.hearing_safety_notice),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AudiogramEditor(
    left: List<Float>,
    right: List<Float>,
    enabled: Boolean,
    earMode: AudiogramEarMode,
    selectedBand: Int,
    onEarModeChange: (AudiogramEarMode) -> Unit,
    onSelectBand: (Int) -> Unit,
    onAudiogramChange: (List<Float>, List<Float>) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current

    var isDragging by remember { mutableStateOf(false) }
    var draftLeft by remember { mutableStateOf(normalizeAudiogramBands(left)) }
    var draftRight by remember { mutableStateOf(normalizeAudiogramBands(right)) }

    LaunchedEffect(left, right, isDragging) {
        if (!isDragging) {
            draftLeft = normalizeAudiogramBands(left)
            draftRight = normalizeAudiogramBands(right)
        }
    }

    LaunchedEffect(enabled) {
        if (!enabled) isDragging = false
    }

    val activeLeft = if (isDragging) draftLeft else normalizeAudiogramBands(left)
    val activeRight = if (isDragging) draftRight else normalizeAudiogramBands(right)

    val currentEarMode by rememberUpdatedState(earMode)
    val currentLeft by rememberUpdatedState(activeLeft)
    val currentRight by rememberUpdatedState(activeRight)
    val currentOnSelectBand by rememberUpdatedState(onSelectBand)
    val currentOnAudiogramChange by rememberUpdatedState(onAudiogramChange)

    val earOptions = listOf(
        AudiogramEarMode.LEFT to stringResource(R.string.hearing_ear_left_full),
        AudiogramEarMode.RIGHT to stringResource(R.string.hearing_ear_right_full),
        AudiogramEarMode.BOTH to stringResource(R.string.hearing_ear_both),
    )

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Connected Material 3 Expressive ear selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            earOptions.forEachIndexed { idx, (mode, label) ->
                val shapes = when (idx) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    earOptions.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                }
                ToggleButton(
                    checked = earMode == mode,
                    enabled = enabled,
                    onCheckedChange = {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onEarModeChange(mode)
                    },
                    shapes = shapes,
                    colors = ToggleButtonDefaults.toggleButtonColors(
                        containerColor = scheme.surfaceContainerHigh,
                        checkedContainerColor = scheme.primaryContainer,
                        checkedContentColor = scheme.onPrimaryContainer,
                    ),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Legend & Y-axis unit header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LegendDot(color = scheme.primary, label = stringResource(R.string.hearing_ear_left_full))
                LegendDot(color = scheme.tertiary, label = stringResource(R.string.hearing_ear_right_full))
            }
            Text(
                text = stringResource(R.string.hearing_unit_db_hl),
                style = MaterialTheme.typography.labelSmall.withTabularFigures(),
                color = scheme.onSurfaceVariant,
            )
        }

        // Interactive 8-band chart with vertical padding >= 6.dp and grid-aligned X-axis
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = ContinuousRoundedCornerShape(16.dp),
            color = scheme.surfaceContainerHigh,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.height(128.dp).padding(vertical = 2.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End,
                ) {
                    Text(
                        text = "0",
                        style = MaterialTheme.typography.labelSmall.withTabularFigures(),
                        color = scheme.onSurfaceVariant.copy(alpha = 0.75f),
                    )
                    Text(
                        text = "30",
                        style = MaterialTheme.typography.labelSmall.withTabularFigures(),
                        color = scheme.onSurfaceVariant.copy(alpha = 0.75f),
                    )
                    Text(
                        text = "60",
                        style = MaterialTheme.typography.labelSmall.withTabularFigures(),
                        color = scheme.onSurfaceVariant.copy(alpha = 0.75f),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    val vPadDp = 8.dp
                    val hPadDp = 8.dp
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(128.dp)
                            .pointerInput(enabled) {
                                if (!enabled) return@pointerInput
                                detectTapGestures { pos ->
                                    val hPad = hPadDp.toPx()
                                    val vPad = vPadDp.toPx()
                                    val band = xToAudiogramBand(pos.x, size.width.toFloat(), hPad)
                                    val db = yToAudiogramDb(pos.y, size.height.toFloat(), vPad)
                                    currentOnSelectBand(band)
                                    val (nextL, nextR) = applyAudiogramBandEdit(
                                        left = currentLeft,
                                        right = currentRight,
                                        bandIndex = band,
                                        db = db,
                                        mode = currentEarMode,
                                    )
                                    draftLeft = nextL
                                    draftRight = nextR
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    currentOnAudiogramChange(nextL, nextR)
                                }
                            }
                            .pointerInput(enabled) {
                                if (!enabled) return@pointerInput
                                var dragBand = -1
                                var lastSnappedDb = Float.NaN
                                detectDragGestures(
                                    onDragStart = { start ->
                                        val hPad = hPadDp.toPx()
                                        val vPad = vPadDp.toPx()
                                        dragBand = xToAudiogramBand(start.x, size.width.toFloat(), hPad)
                                        val db = yToAudiogramDb(start.y, size.height.toFloat(), vPad)
                                        lastSnappedDb = db
                                        isDragging = true
                                        currentOnSelectBand(dragBand)
                                        val (nextL, nextR) = applyAudiogramBandEdit(
                                            left = currentLeft,
                                            right = currentRight,
                                            bandIndex = dragBand,
                                            db = db,
                                            mode = currentEarMode,
                                        )
                                        draftLeft = nextL
                                        draftRight = nextR
                                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        currentOnAudiogramChange(nextL, nextR)
                                    },
                                    onDragEnd = {
                                        if (isDragging) {
                                            currentOnAudiogramChange(draftLeft, draftRight)
                                        }
                                        isDragging = false
                                        dragBand = -1
                                        lastSnappedDb = Float.NaN
                                    },
                                    onDragCancel = {
                                        isDragging = false
                                        dragBand = -1
                                        lastSnappedDb = Float.NaN
                                    },
                                    onDrag = { change, _ ->
                                        if (dragBand in AUDIOGRAM_FREQUENCIES_HZ.indices) {
                                            change.consume()
                                            val vPad = vPadDp.toPx()
                                            val db = yToAudiogramDb(change.position.y, size.height.toFloat(), vPad)
                                            if (db != lastSnappedDb) {
                                                lastSnappedDb = db
                                                val (nextL, nextR) = applyAudiogramBandEdit(
                                                    left = draftLeft,
                                                    right = draftRight,
                                                    bandIndex = dragBand,
                                                    db = db,
                                                    mode = currentEarMode,
                                                )
                                                draftLeft = nextL
                                                draftRight = nextR
                                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                                currentOnAudiogramChange(nextL, nextR)
                                            }
                                        }
                                    },
                                )
                            },
                    ) {
                        val vPad = vPadDp.toPx()
                        val hPad = hPadDp.toPx()
                        val usableW = (size.width - hPad * 2f).coerceAtLeast(1f)
                        val usableH = (size.height - vPad * 2f).coerceAtLeast(1f)
                        val grid = scheme.outlineVariant.copy(alpha = 0.42f)
                        val bandHighlight = scheme.primary.copy(alpha = 0.22f)

                        for (i in AUDIOGRAM_FREQUENCIES_HZ.indices) {
                            val x = hPad + usableW * i / AUDIOGRAM_FREQUENCIES_HZ.lastIndex.toFloat()
                            val isSelected = i == selectedBand
                            drawLine(
                                color = if (isSelected) bandHighlight else grid,
                                start = Offset(x, vPad),
                                end = Offset(x, size.height - vPad),
                                strokeWidth = if (isSelected) 3.dp.toPx() else 1.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                        for (j in 0..2) {
                            val y = vPad + usableH * j / 2f
                            drawLine(grid, Offset(hPad, y), Offset(size.width - hPad, y), 1.dp.toPx())
                        }

                        fun drawSeries(values: List<Float>, color: Color, emphasized: Boolean) {
                            if (values.size < 2) return
                            val alpha = if (!enabled) 0.4f else if (emphasized) 1f else 0.45f
                            val seriesColor = color.copy(alpha = alpha)
                            val path = Path()
                            values.take(AUDIOGRAM_FREQUENCIES_HZ.size).forEachIndexed { i, v ->
                                val x = hPad + usableW * i / AUDIOGRAM_FREQUENCIES_HZ.lastIndex.toFloat()
                                val y = vPad + (v.coerceIn(AUDIOGRAM_MIN_DB, AUDIOGRAM_MAX_DB) / AUDIOGRAM_MAX_DB) * usableH
                                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            drawPath(
                                path = path,
                                color = seriesColor,
                                style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                            )
                            values.take(AUDIOGRAM_FREQUENCIES_HZ.size).forEachIndexed { i, v ->
                                val x = hPad + usableW * i / AUDIOGRAM_FREQUENCIES_HZ.lastIndex.toFloat()
                                val y = vPad + (v.coerceIn(AUDIOGRAM_MIN_DB, AUDIOGRAM_MAX_DB) / AUDIOGRAM_MAX_DB) * usableH
                                val isSelected = i == selectedBand && emphasized
                                if (isSelected) {
                                    drawCircle(
                                        color = seriesColor.copy(alpha = 0.25f),
                                        radius = 7.dp.toPx(),
                                        center = Offset(x, y),
                                    )
                                }
                                drawCircle(
                                    color = seriesColor,
                                    radius = if (isSelected) 4.5.dp.toPx() else 3.5.dp.toPx(),
                                    center = Offset(x, y),
                                )
                            }
                        }

                        val leftEmphasized = earMode == AudiogramEarMode.LEFT || earMode == AudiogramEarMode.BOTH
                        val rightEmphasized = earMode == AudiogramEarMode.RIGHT || earMode == AudiogramEarMode.BOTH
                        if (earMode == AudiogramEarMode.LEFT) {
                            drawSeries(activeRight, scheme.tertiary, emphasized = false)
                            drawSeries(activeLeft, scheme.primary, emphasized = true)
                        } else {
                            drawSeries(activeLeft, scheme.primary, emphasized = leftEmphasized)
                            drawSeries(activeRight, scheme.tertiary, emphasized = rightEmphasized)
                        }
                    }

                    // Grid-aligned X-axis frequency labels directly beneath the Canvas
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AUDIOGRAM_LABELS.forEachIndexed { idx, label ->
                            val isSelected = idx == selectedBand
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.withTabularFigures(),
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSelected) scheme.primary else scheme.onSurfaceVariant,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(enabled = enabled) {
                                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        onSelectBand(idx)
                                    }
                                    .padding(horizontal = 2.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Text(
                            text = stringResource(R.string.hearing_unit_hz),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant.copy(alpha = 0.75f),
                        )
                    }
                }
            }
        }

        // Accessible selected-band fine-adjustment bar (-5 / +5 dB HL and band stepping)
        val bandHz = AUDIOGRAM_FREQUENCIES_HZ[selectedBand.coerceIn(0, AUDIOGRAM_FREQUENCIES_HZ.lastIndex)]
        val leftDb = activeLeft[selectedBand.coerceIn(0, activeLeft.lastIndex)].roundToInt()
        val rightDb = activeRight[selectedBand.coerceIn(0, activeRight.lastIndex)].roundToInt()
        val unitDbHl = stringResource(R.string.hearing_unit_db_hl)
        val leftShort = stringResource(R.string.hearing_ear_left)
        val rightShort = stringResource(R.string.hearing_ear_right)
        val readoutText = when (earMode) {
            AudiogramEarMode.LEFT -> "$leftShort $leftDb $unitDbHl"
            AudiogramEarMode.RIGHT -> "$rightShort $rightDb $unitDbHl"
            AudiogramEarMode.BOTH -> if (leftDb == rightDb) {
                "$leftDb $unitDbHl"
            } else {
                "$leftShort $leftDb / $rightShort $rightDb $unitDbHl"
            }
        }
        val canDecrease = enabled && when (earMode) {
            AudiogramEarMode.LEFT -> leftDb > AUDIOGRAM_MIN_DB.toInt()
            AudiogramEarMode.RIGHT -> rightDb > AUDIOGRAM_MIN_DB.toInt()
            AudiogramEarMode.BOTH -> leftDb > AUDIOGRAM_MIN_DB.toInt() || rightDb > AUDIOGRAM_MIN_DB.toInt()
        }
        val canIncrease = enabled && when (earMode) {
            AudiogramEarMode.LEFT -> leftDb < AUDIOGRAM_MAX_DB.toInt()
            AudiogramEarMode.RIGHT -> rightDb < AUDIOGRAM_MAX_DB.toInt()
            AudiogramEarMode.BOTH -> leftDb < AUDIOGRAM_MAX_DB.toInt() || rightDb < AUDIOGRAM_MAX_DB.toInt()
        }

        val prevBandDesc = stringResource(R.string.hearing_band_prev)
        val nextBandDesc = stringResource(R.string.hearing_band_next)
        val decDesc = stringResource(R.string.hearing_band_decrease)
        val incDesc = stringResource(R.string.hearing_band_increase)

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = ContinuousRoundedCornerShape(14.dp),
            color = scheme.surfaceContainerHigh,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    IconButton(
                        enabled = enabled && selectedBand > 0,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelectBand((selectedBand - 1).coerceAtLeast(0))
                        },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = YoinSymbols.ChevronLeft,
                            contentDescription = prevBandDesc,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = formatAudiogramFrequency(bandHz),
                            style = MaterialTheme.typography.labelLarge.withTabularFigures(),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = readoutText,
                            style = MaterialTheme.typography.labelSmall.withTabularFigures(),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        enabled = enabled && selectedBand < AUDIOGRAM_FREQUENCIES_HZ.lastIndex,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelectBand((selectedBand + 1).coerceAtMost(AUDIOGRAM_FREQUENCIES_HZ.lastIndex))
                        },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = YoinSymbols.ChevronRight,
                            contentDescription = nextBandDesc,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalIconButton(
                        enabled = canDecrease,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            val (nextL, nextR) = stepAudiogramBand(
                                left = activeLeft,
                                right = activeRight,
                                bandIndex = selectedBand,
                                deltaDb = -AUDIOGRAM_STEP_DB,
                                mode = earMode,
                            )
                            onAudiogramChange(nextL, nextR)
                        },
                        modifier = Modifier.size(34.dp).semantics { contentDescription = decDesc },
                    ) {
                        Text(
                            text = "-5",
                            style = MaterialTheme.typography.labelMedium.withTabularFigures(),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    FilledTonalIconButton(
                        enabled = canIncrease,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            val (nextL, nextR) = stepAudiogramBand(
                                left = activeLeft,
                                right = activeRight,
                                bandIndex = selectedBand,
                                deltaDb = AUDIOGRAM_STEP_DB,
                                mode = earMode,
                            )
                            onAudiogramChange(nextL, nextR)
                        },
                        modifier = Modifier.size(34.dp).semantics { contentDescription = incDesc },
                    ) {
                        Text(
                            text = "+5",
                            style = MaterialTheme.typography.labelMedium.withTabularFigures(),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SignedPercentSlider(
    label: String,
    value: Float,
    enabled: Boolean = true,
    valueFormatter: (Float) -> String = { v ->
        val pct = (v.coerceIn(-1f, 1f) * 100f).roundToInt()
        if (pct > 0) "+$pct%" else "$pct%"
    },
    onChange: (Float) -> Unit,
) {
    var dragging by remember { mutableStateOf(false) }
    var localValue by remember { mutableFloatStateOf(value.coerceIn(-1f, 1f)) }
    LaunchedEffect(value, dragging) {
        if (!dragging) localValue = value.coerceIn(-1f, 1f)
    }
    val displayValue = if (dragging) localValue else value.coerceIn(-1f, 1f)
    val contentAlpha = if (enabled) 1f else 0.45f

    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
            )
            Text(
                text = valueFormatter(displayValue),
                style = MaterialTheme.typography.bodyMedium.withTabularFigures(),
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
            )
        }
        Slider(
            value = displayValue,
            enabled = enabled,
            onValueChange = {
                dragging = true
                localValue = it
                onChange(it)
            },
            onValueChangeFinished = {
                dragging = false
                onChange(localValue)
            },
            valueRange = -1f..1f,
            colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        )
    }
}

@Composable
private fun PercentSlider(
    label: String,
    value: Float,
    enabled: Boolean = true,
    valueFormatter: (Float) -> String = { v -> "${(v.coerceIn(0f, 1f) * 100f).roundToInt()}%" },
    onChange: (Float) -> Unit,
) {
    var dragging by remember { mutableStateOf(false) }
    var localValue by remember { mutableFloatStateOf(value.coerceIn(0f, 1f)) }
    LaunchedEffect(value, dragging) {
        if (!dragging) localValue = value.coerceIn(0f, 1f)
    }
    val displayValue = if (dragging) localValue else value.coerceIn(0f, 1f)
    val contentAlpha = if (enabled) 1f else 0.45f

    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
            )
            Text(
                text = valueFormatter(displayValue),
                style = MaterialTheme.typography.bodyMedium.withTabularFigures(),
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
            )
        }
        Slider(
            value = displayValue,
            enabled = enabled,
            onValueChange = {
                dragging = true
                localValue = it
                onChange(it)
            },
            onValueChangeFinished = {
                dragging = false
                onChange(localValue)
            },
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        )
    }
}
