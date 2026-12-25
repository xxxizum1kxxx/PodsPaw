package com.podspaw.feature.hearing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.podspaw.R
import com.podspaw.data.PodsRepository
import com.podspaw.feature.controls.SubPageHeader
import com.podspaw.feature.controls.SwitchCardRow
import com.podspaw.feature.dashboard.SectionLabel
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.theme.ContinuousRoundedCornerShape

@Composable
fun HearingScreen(onBack: () -> Unit) {
    val state by PodsRepository.state.collectAsState()
    val t = state.transparencyConfig
    val h = state.hearingAidConfig

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .readingWidth(max = 760.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            SubPageHeader(title = stringResource(R.string.entry_hearing), onBack = onBack)
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.hearing_transparency_custom))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ContinuousRoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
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
                                onCheckedChange = { PodsRepository.updateTransparency(t.copy(enabled = it)) },
                            )
                        }
                        PercentSlider(
                            label = stringResource(R.string.hearing_amplification),
                            value = t.amplification,
                            onChange = { PodsRepository.updateTransparency(t.copy(amplification = it)) },
                        )
                        PercentSlider(
                            label = stringResource(R.string.hearing_balance),
                            value = t.balance,
                            onChange = { PodsRepository.updateTransparency(t.copy(balance = it)) },
                        )
                        PercentSlider(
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
                                onCheckedChange = { PodsRepository.updateTransparency(t.copy(conversationBoost = it)) },
                            )
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.hearing_aid))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ContinuousRoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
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
                                onCheckedChange = { PodsRepository.updateHearingAid(h.copy(enabled = it)) },
                            )
                        }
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
                                onCheckedChange = { PodsRepository.updateHearingAid(h.copy(mediaAssist = it)) },
                            )
                        }
                    }
                }
            }
        }

        item {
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
}

@Composable
private fun PercentSlider(
    label: String,
    value: Float,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("${(value * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }
        Slider(value = value, onValueChange = onChange, valueRange = 0f..1f)
    }
}
