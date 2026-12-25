package com.podspaw.feature.hearing

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.podspaw.R
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.feature.controls.SubPageHeader
import com.podspaw.feature.controls.SwitchCardRow
import com.podspaw.feature.dashboard.SectionLabel
import com.podspaw.protocol.HearingAidConfig
import com.podspaw.protocol.TransparencyConfig
import com.podspaw.ui.components.WidthClass
import com.podspaw.ui.components.isShortWindow
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.shell.rememberPodsSlice
import com.podspaw.ui.components.seam.seamGraphic
import com.podspaw.ui.components.seam.seamViewport
import com.podspaw.ui.components.widthClass
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.withTabularFigures

private val AUDIOGRAM_LABELS = listOf("125", "250", "500", "1k", "2k", "4k", "6k", "8k")

@Immutable
internal data class TransparencySlice(
    val config: TransparencyConfig,
)

@Immutable
internal data class HearingAidSlice(
    val config: HearingAidConfig,
)

@Immutable
internal data class LoudSoundProtectionSlice(
    val loudSoundReduction: Boolean,
)

internal fun PodsUiState.toTransparencySlice(): TransparencySlice =
    TransparencySlice(config = transparencyConfig)

internal fun PodsUiState.toHearingAidSlice(): HearingAidSlice =
    HearingAidSlice(config = hearingAidConfig)

internal fun PodsUiState.toLoudSoundProtectionSlice(): LoudSoundProtectionSlice =
    LoudSoundProtectionSlice(loudSoundReduction = loudSoundReduction)

@Composable
fun HearingScreen(onBack: () -> Unit) {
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
                    item { TransparencySection() }
                }
                LazyColumn(
                    state = rightState,
                    modifier = Modifier.weight(1.05f).fillMaxHeight().seamViewport(rightState),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    item { HearingAidAndProtectionColumn() }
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
            item { SubPageHeader(title = stringResource(R.string.entry_hearing), onBack = onBack) }
            item { TransparencySection() }
            item { HearingAidAndProtectionColumn() }
        }
    }
}

@Composable
private fun TransparencySection() {
    val t = rememberPodsSlice(PodsUiState::toTransparencySlice).config
    val haptics = LocalHapticFeedback.current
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
                        text = stringResource(R.string.hearing_transparency_custom),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Switch(
                        checked = t.enabled,
                        onCheckedChange = {
                            haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
                            PodsRepository.updateTransparency(t.copy(enabled = it))
                        },
                    )
                }
                SignedPercentSlider(
                    label = stringResource(R.string.hearing_amplification),
                    value = t.amplification,
                    onChange = { PodsRepository.updateTransparency(t.copy(amplification = it)) },
                )
                SignedPercentSlider(
                    label = stringResource(R.string.hearing_balance),
                    value = t.balance,
                    onChange = { PodsRepository.updateTransparency(t.copy(balance = it)) },
                )
                SignedPercentSlider(
                    label = stringResource(R.string.hearing_tone),
                    value = t.tone,
                    onChange = { PodsRepository.updateTransparency(t.copy(tone = it)) },
                )
                PercentSlider(
                    label = stringResource(R.string.hearing_ambient_nr),
                    value = t.ambientNoiseReduction,
                    onChange = { PodsRepository.updateTransparency(t.copy(ambientNoiseReduction = it)) },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.hearing_conv_boost), style = MaterialTheme.typography.bodyLarge)
                    Switch(
                        checked = t.conversationBoost,
                        onCheckedChange = {
                            haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
                            PodsRepository.updateTransparency(t.copy(conversationBoost = it))
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun HearingAidAndProtectionColumn() {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        HearingAidSection()
        HearingProtectionSection()
    }
}

@Composable
private fun HearingAidSection() {
    val h = rememberPodsSlice(PodsUiState::toHearingAidSlice).config
    val haptics = LocalHapticFeedback.current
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
                        text = stringResource(R.string.hearing_aid),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Switch(
                        checked = h.enabled,
                        onCheckedChange = {
                            haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
                            PodsRepository.updateHearingAid(h.copy(enabled = it))
                        },
                    )
                }

                AudiogramChart(
                    left = h.leftAudiogram,
                    right = h.rightAudiogram,
                )

                PercentSlider(
                    label = stringResource(R.string.hearing_own_voice),
                    value = h.ownVoiceAmplification,
                    onChange = { PodsRepository.updateHearingAid(h.copy(ownVoiceAmplification = it)) },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.hearing_media_assist), style = MaterialTheme.typography.bodyLarge)
                    Switch(
                        checked = h.mediaAssist,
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
                    Text(stringResource(R.string.hearing_phone_assist), style = MaterialTheme.typography.bodyLarge)
                    Switch(
                        checked = h.phoneAssist,
                        onCheckedChange = {
                            haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
                            PodsRepository.updateHearingAid(h.copy(phoneAssist = it))
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun HearingProtectionSection() {
    val slice = rememberPodsSlice(PodsUiState::toLoudSoundProtectionSlice)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(stringResource(R.string.hearing_protection))
        SwitchCardRow(
            title = stringResource(R.string.toggle_loud_sound),
            checked = slice.loudSoundReduction,
            onChange = { PodsRepository.setLoudSoundReduction(it) },
        )
    }
}

@Composable
private fun AudiogramChart(left: List<Float>, right: List<Float>) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LegendDot(color = scheme.primary, label = stringResource(R.string.hearing_ear_left))
            LegendDot(color = scheme.tertiary, label = stringResource(R.string.hearing_ear_right))
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
                .clip(ContinuousRoundedCornerShape(16.dp))
                .background(scheme.surfaceContainerHigh)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.height(90.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text("0", style = MaterialTheme.typography.labelSmall.withTabularFigures(), color = scheme.onSurfaceVariant.copy(alpha = 0.7f))
                Text("30", style = MaterialTheme.typography.labelSmall.withTabularFigures(), color = scheme.onSurfaceVariant.copy(alpha = 0.7f))
                Text("60", style = MaterialTheme.typography.labelSmall.withTabularFigures(), color = scheme.onSurfaceVariant.copy(alpha = 0.7f))
            }
            Canvas(modifier = Modifier.weight(1f).fillMaxSize()) {
                val w = size.width
                val h = size.height
                val grid = scheme.outlineVariant.copy(alpha = 0.4f)
                for (i in 0..7) {
                    val x = w * i / 7f
                    drawLine(grid, Offset(x, 0f), Offset(x, h), 1.dp.toPx())
                }
                for (j in 0..2) {
                    val y = h * j / 2f
                    drawLine(grid, Offset(0f, y), Offset(w, y), 1.dp.toPx())
                }
                fun drawSeries(values: List<Float>, color: Color) {
                    if (values.size < 2) return
                    val path = Path()
                    values.take(8).forEachIndexed { i, v ->
                        val x = w * i / 7f
                        // Map 0..60 dB HL downward
                        val y = (v.coerceIn(0f, 60f) / 60f) * h
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        drawCircle(color, radius = 3.5.dp.toPx(), center = Offset(x, y))
                    }
                    drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                drawSeries(left, scheme.primary)
                drawSeries(right, scheme.tertiary)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 24.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            AUDIOGRAM_LABELS.forEach { label ->
                Text(label, style = MaterialTheme.typography.labelSmall.withTabularFigures(), color = scheme.onSurfaceVariant)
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
private fun SignedPercentSlider(label: String, value: Float, onChange: (Float) -> Unit) {
    val pct = (value * 100).toInt()
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = if (pct > 0) "+$pct%" else "$pct%",
                style = MaterialTheme.typography.bodyMedium.withTabularFigures(),
                fontWeight = FontWeight.Medium,
            )
        }
        Slider(
            value = value.coerceIn(-1f, 1f),
            onValueChange = onChange,
            valueRange = -1f..1f,
            colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        )
    }
}

@Composable
private fun PercentSlider(label: String, value: Float, onChange: (Float) -> Unit) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = "${(value * 100).toInt()}%",
                style = MaterialTheme.typography.bodyMedium.withTabularFigures(),
                fontWeight = FontWeight.Medium,
            )
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        )
    }
}
