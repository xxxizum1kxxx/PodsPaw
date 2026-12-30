package com.podspaw.feature.eq

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.podspaw.R
import com.podspaw.audio.engine.AutoEqEngineStatus
import com.podspaw.audio.engine.EqComparison
import com.podspaw.audio.eq.EqBaselineSource
import com.podspaw.audio.eq.EqRecordingCondition
import com.podspaw.audio.eq.factoryReference
import com.podspaw.data.PodsRepository
import com.podspaw.ui.theme.withTabularFigures
import java.util.Locale
import kotlin.math.abs

internal fun displayGain(db: Double): String =
    String.format(Locale.US, "%.1f", if (abs(db) < 0.05) 0.0 else db)

@Composable
internal fun EqHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall.withTabularFigures(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
internal fun EqComparisonControls(slice: EqHeroSlice, pro: Boolean) {
    val originalLabel = if (slice.tilt.loudnessMatchedBypass) R.string.eq_match_original else R.string.eq_original
    val options = buildList {
        add(null to R.string.eq_listen_eq)
        add(EqComparison.ORIGINAL to originalLabel)
        if (pro) add(EqComparison.PREAMP_ONLY to R.string.eq_preamp_only)
    }
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        options.forEach { (mode, label) ->
            ToggleButton(
                checked = slice.comparison == mode,
                onCheckedChange = { if (it) PodsRepository.autoEq.setComparison(mode) },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    if (slice.comparison != null) {
        EqHint(stringResource(R.string.eq_comparison_note, displayGain(slice.comparisonPreampDb ?: 0.0)))
    }
}

@Composable
internal fun EqProjectionDetails(slice: EqHeroSlice, canPlotReference: Boolean) {
    val reference = slice.activeProfile.factoryReference
    val source = when (reference?.source) {
        EqBaselineSource.RTINGS_5128 -> if (reference.condition == EqRecordingCondition.ANC_ON) {
            R.string.eq_source_rtings_anc
        } else R.string.eq_source_rtings
        EqBaselineSource.HYPETHESONICS_5128 -> R.string.eq_source_hts
        EqBaselineSource.ESTIMATE -> R.string.eq_source_estimate
        null -> R.string.eq_source_custom
    }
    val backend = slice.engineStatus is AutoEqEngineStatus.Active ||
        slice.engineStatus == AutoEqEngineStatus.DegradedLegacyFallback
    val policy = when {
        !backend -> R.string.eq_offline_projection
        slice.usingSmartHeadroom -> R.string.eq_policy_smart
        slice.tilt.smartHeadroom -> R.string.eq_policy_fallback
        else -> R.string.eq_policy_strict
    }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        EqHint(
            pluralStringResource(
                R.plurals.eq_backend_projection,
                slice.activeBandCount,
                stringResource(policy),
                slice.activeBandCount,
                slice.projectedSampleRateHz,
                displayGain(slice.projectedStrictPreampDb),
            ),
        )
        if (reference == null) {
            EqHint(stringResource(source))
        } else {
            EqHint(
                stringResource(
                    if (slice.isModified) R.string.eq_reference_edited else R.string.eq_reference_factory,
                    stringResource(source), reference.catalogRevision,
                ),
            )
        }
        val note = when {
            canPlotReference -> R.string.eq_plot_note
            reference?.condition == EqRecordingCondition.ANC_ON && slice.referenceMatchesDevice ->
                R.string.eq_plot_needs_anc
            else -> R.string.eq_plot_no_data
        }
        EqHint(stringResource(note))
    }
}
