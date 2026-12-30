package com.podspaw.feature.eq

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.podspaw.R
import com.podspaw.audio.engine.AutoEqUiState
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.ui.components.GroupedSwitchRow
import com.podspaw.ui.components.PodsModalBottomSheet
import com.podspaw.ui.components.groupedRowShape
import com.podspaw.ui.components.sheetBottomPadding
import com.podspaw.ui.shell.LocalPreviewAutoEqState
import com.podspaw.ui.shell.rememberAutoEqSlice
import com.podspaw.ui.shell.rememberPodsSlice
import com.podspaw.ui.theme.PodsTheme
import com.podspaw.ui.theme.withTabularFigures

private data class TrialReadout(
    val bands: Int,
    val rate: Int,
    val preamp: Double,
    val level: Double,
)

private data class TrialSlice(
    val modelKey: String?,
    val selected: ListeningDraft?,
    val readout: TrialReadout?,
)

private fun AutoEqUiState.trialSlice(): TrialSlice {
    val selected = comparison as? ListeningDraft
    val eligible = canCompareOriginal && airPodsConnected && routedToAirPods &&
        (comparison == null || selected != null)
    return TrialSlice(
        matchedModelKey.takeIf { eligible },
        selected,
        if (selected != null && projectedComparison == selected) {
            TrialReadout(activeBandCount, projectedSampleRateHz, projectedPreampDb, projectedLoudnessDeltaDb)
        } else null,
    )
}

@Composable
internal fun EqPilotEntry() {
    val slice = rememberAutoEqSlice(AutoEqUiState::trialSlice)
    val ancOn = rememberPodsSlice(PodsUiState::hasReportedEqAnc)
    val drafts = remember(slice.modelKey, ancOn) { listeningDrafts(slice.modelKey, ancOn) }
    if (drafts.isEmpty()) {
        if (slice.modelKey == "airpods_4_anc" && !ancOn) EqHint(stringResource(R.string.eq_trial_needs_anc))
        return
    }
    val controller = PodsRepository.autoEq
    val preview = LocalPreviewAutoEqState.current != null
    // Disposal also covers a switch out of confirmed ANC, leaving Pro, and losing the active backend.
    DisposableEffect(slice.modelKey) {
        onDispose {
            if (!preview && controller.state.value.comparison is ListeningDraft) controller.setComparison(null)
        }
    }
    fun select(draft: ListeningDraft) {
        if (draft.profile.modelKey == "airpods_4_anc" && !PodsRepository.state.value.hasReportedEqAnc()) return
        controller.setComparison(draft)
    }
    TextButton(onClick = { select(drafts.first()) }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.eq_trial_launch))
    }
    val selected = slice.selected ?: return
    val finish = { controller.setComparison(null) }
    PodsModalBottomSheet(onDismissRequest = finish) {
        TrialContent(drafts, selected, slice.readout, ::select, finish)
    }
}

@Composable
private fun TrialContent(
    drafts: List<ListeningDraft>,
    selected: ListeningDraft,
    readout: TrialReadout?,
    onSelect: (ListeningDraft) -> Unit,
    onFinish: () -> Unit,
) {
    val profile = selected.profile
    val original = profile.bands.isEmpty()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = sheetBottomPadding(16.dp)),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(R.string.eq_trial_title, profile.modelDisplayName),
            style = MaterialTheme.typography.titleLarge,
        )
        EqHint(stringResource(R.string.eq_trial_controls))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            drafts.forEach { draft ->
                ToggleButton(
                    checked = draft.profile.id == profile.id,
                    onCheckedChange = { if (it) onSelect(draft) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(draft.profile.name)
                }
            }
        }
        val detail = if (original) stringResource(R.string.eq_trial_flat) else {
            val template = stringResource(R.string.eq_trial_filter)
            profile.bands.joinToString("\n") { band ->
                val gain = (if (band.gainDb > 0) "+" else "") + displayGain(band.gainDb)
                template.format(band.freqHz.toInt(), gain, band.q.toString())
            }
        }
        Text(
            text = detail,
            minLines = 2,
            style = MaterialTheme.typography.bodyMedium.withTabularFigures(),
        )
        val label = when {
            readout == null -> stringResource(R.string.eq_trial_loading)
            original -> stringResource(R.string.eq_trial_unprocessed)
            selected.preampOnly -> stringResource(R.string.eq_trial_flat_level, displayGain(readout.preamp))
            else -> stringResource(
                R.string.eq_trial_levels, readout.bands, readout.rate,
                displayGain(readout.preamp), displayGain(readout.level),
            )
        }
        Text(
            label,
            minLines = 2,
            style = MaterialTheme.typography.bodySmall.withTabularFigures(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        GroupedSwitchRow(
            title = stringResource(R.string.eq_preamp_only),
            checked = selected.preampOnly,
            onCheckedChange = { onSelect(selected.copy(preampOnly = it)) },
            shape = groupedRowShape(0, 1),
            enabled = !original && readout != null,
        )
        EqHint(stringResource(R.string.eq_trial_explain))
        FilledTonalButton(onClick = onFinish, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.eq_trial_finish))
        }
    }
}

@Composable
private fun TrialPreviewContent(key: String, index: Int, preampOnly: Boolean, dark: Boolean) {
    val drafts = listeningDrafts(key, ancOn = true)
    val selected = drafts[index].copy(preampOnly = preampOnly)
    val projection = GraphicEqProjector.project(selected.profile)
    PodsTheme(darkOverride = dark) {
        Surface {
            TrialContent(
                drafts, selected,
                TrialReadout(127, 48000, projection.preampDb, projection.kWeightedLoudnessDeltaDb),
                {}, {},
            )
        }
    }
}

@Preview(widthDp = 360, heightDp = 510, locale = "zh-rCN", showBackground = true)
@Composable
private fun TrialPro3Preview() = TrialPreviewContent("airpods_pro_3", 2, preampOnly = false, dark = true)

@Preview(widthDp = 320, heightDp = 610, locale = "en", showBackground = true)
@Composable
private fun TrialLevelsPreview() = TrialPreviewContent("airpods_4_anc", 2, preampOnly = false, dark = true)

@Preview(widthDp = 320, heightDp = 610, locale = "en", showBackground = true)
@Composable
private fun TrialOpenPreview() = TrialPreviewContent("airpods_4_anc", 1, preampOnly = true, dark = false)

@Preview(widthDp = 360, heightDp = 495, locale = "zh-rCN", showBackground = true)
@Composable
private fun TrialOriginalPreview() = TrialPreviewContent("airpods_4_anc", 0, preampOnly = false, dark = false)
