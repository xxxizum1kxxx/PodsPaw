package com.podspaw.feature.eq

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.podspaw.R
import com.podspaw.audio.engine.AutoEqUiState
import com.podspaw.audio.engine.EqEngineMode
import com.podspaw.audio.eq.AutoEqParser
import com.podspaw.audio.eq.AutoEqProfile
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.FilterType
import com.podspaw.audio.eq.PeqBand
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.PodsRepository
import com.podspaw.feature.dashboard.SectionLabel
import com.podspaw.ui.components.LocalBottomBarInset
import com.podspaw.ui.components.WidthClass
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.components.widthClass
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import java.util.Locale

@Composable
fun AutoEqScreen() {
    val eqState by PodsRepository.autoEq.state.collectAsState()
    val podsState by PodsRepository.state.collectAsState()
    val wc = widthClass()
    val bottomInset = LocalBottomBarInset.current
    val context = LocalContext.current

    var selectedBandIndex by remember { mutableStateOf<Int?>(null) }
    var showImportDialog by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    val copiedLabel = stringResource(R.string.eq_copied)
    val importedLabel = stringResource(R.string.eq_imported)

    val availableProfiles = remember(podsState.model.eqModelKey, eqState.customProfiles) {
        BuiltInEqCatalog.forModel(podsState.model.eqModelKey) + eqState.customProfiles
    }

    val curveAndControls: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            EqHeroCard(
                eqState = eqState,
                selectedBandIndex = selectedBandIndex,
                onSelectBand = { selectedBandIndex = it },
                onToggleBypass = { PodsRepository.autoEq.toggleBypass() },
            )
            TargetCurveCarousel(
                profiles = availableProfiles,
                activeId = eqState.activeProfile.id,
                onSelect = { PodsRepository.selectProfile(it) },
            )
            IntensityAndEngineCard(eqState = eqState)
        }
    }

    val bandsAndHardware: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            ParametricBandsSection(
                profile = eqState.activeProfile,
                selectedBandIndex = selectedBandIndex,
                onSelectBand = { selectedBandIndex = it },
                onAddBand = {
                    val newBands = eqState.activeProfile.bands + PeqBand(FilterType.PEAKING, 1000.0, 0.0, 1.4)
                    val custom = eqState.activeProfile.copy(
                        id = if (eqState.activeProfile.isBuiltIn) "custom_edit_${System.currentTimeMillis()}" else eqState.activeProfile.id,
                        bands = newBands,
                        isBuiltIn = false,
                    )
                    PodsRepository.autoEq.updateActiveProfileBands(custom)
                    selectedBandIndex = newBands.lastIndex
                },
                onImport = { showImportDialog = true },
                onExport = {
                    val text = AutoEqParser.export(eqState.activeProfile)
                    val cm = context.getSystemService(ClipboardManager::class.java)
                    cm?.setPrimaryClip(ClipData.newPlainText("PodsPaw Auto-EQ", text))
                    feedbackMessage = copiedLabel
                },
                onToggleBand = { idx ->
                    val updated = eqState.activeProfile.bands.mapIndexed { i, b ->
                        if (i == idx) b.copy(enabled = !b.enabled) else b
                    }
                    PodsRepository.autoEq.updateActiveProfileBands(
                        eqState.activeProfile.copy(
                            id = if (eqState.activeProfile.isBuiltIn) "custom_edit_${System.currentTimeMillis()}" else eqState.activeProfile.id,
                            bands = updated,
                            isBuiltIn = false,
                        ),
                    )
                },
                onDeleteBand = { idx ->
                    val updated = eqState.activeProfile.bands.filterIndexed { i, _ -> i != idx }
                    PodsRepository.autoEq.updateActiveProfileBands(
                        eqState.activeProfile.copy(
                            id = if (eqState.activeProfile.isBuiltIn) "custom_edit_${System.currentTimeMillis()}" else eqState.activeProfile.id,
                            bands = updated,
                            isBuiltIn = false,
                        ),
                    )
                    selectedBandIndex = null
                },
            )
            HardwareEqCard()
        }
    }

    if (wc == WidthClass.Expanded) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            LazyColumn(
                modifier = Modifier.weight(1.1f).fillMaxHeight(),
                contentPadding = PaddingValues(top = 16.dp, bottom = bottomInset + 24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                item {
                    Text(
                        text = stringResource(R.string.eq_title),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                item { curveAndControls() }
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                contentPadding = PaddingValues(top = 16.dp, bottom = bottomInset + 24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                item { bandsAndHardware() }
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .readingWidth(max = 720.dp),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomInset + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.eq_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    feedbackMessage?.let { msg ->
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.tertiaryContainer) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
            item { curveAndControls() }
            item { bandsAndHardware() }
        }
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text(stringResource(R.string.eq_import_apo)) },
            text = {
                OutlinedTextField(
                    value = importText,
                    onValueChange = { importText = it },
                    placeholder = { Text(stringResource(R.string.eq_import_hint)) },
                    minLines = 5,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (importText.isNotBlank()) {
                            val parsed = AutoEqParser.parse(importText, name = "Custom PEQ")
                            if (parsed.bands.isNotEmpty()) {
                                PodsRepository.autoEq.addCustomProfile(parsed)
                                feedbackMessage = importedLabel
                            }
                        }
                        importText = ""
                        showImportDialog = false
                    },
                ) { Text(stringResource(R.string.eq_apply)) }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text(stringResource(R.string.eq_cancel))
                }
            },
        )
    }

    val editIdx = selectedBandIndex
    if (editIdx != null && editIdx in eqState.activeProfile.bands.indices) {
        val band = eqState.activeProfile.bands[editIdx]
        BandEditorDialog(
            band = band,
            onDismiss = { selectedBandIndex = null },
            onSave = { newBand ->
                val updated = eqState.activeProfile.bands.mapIndexed { i, b -> if (i == editIdx) newBand else b }
                PodsRepository.autoEq.updateActiveProfileBands(
                    eqState.activeProfile.copy(
                        id = if (eqState.activeProfile.isBuiltIn) "custom_edit_${System.currentTimeMillis()}" else eqState.activeProfile.id,
                        bands = updated,
                        isBuiltIn = false,
                    ),
                )
                selectedBandIndex = null
            },
        )
    }
}

@Composable
private fun EqHeroCard(
    eqState: AutoEqUiState,
    selectedBandIndex: Int?,
    onSelectBand: (Int) -> Unit,
    onToggleBypass: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val active = eqState.enabled && !eqState.bypassed
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ContinuousRoundedCornerShape(28.dp),
        color = scheme.surfaceContainerLow,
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = eqState.activeProfile.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                    )
                    Text(
                        text = "${stringResource(R.string.eq_preamp)} ${String.format(Locale.US, "%.1f", eqState.projectedPreampDb)} dB  ${eqState.backendStatus}",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = if (active) scheme.primaryContainer else scheme.surfaceContainerHighest,
                    modifier = Modifier.clip(CircleShape).clickable { onToggleBypass() },
                ) {
                    Text(
                        text = if (active) stringResource(R.string.eq_active) else stringResource(R.string.eq_bypassed),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (active) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
                    .clip(ContinuousRoundedCornerShape(20.dp))
                    .background(scheme.surfaceContainer)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            ) {
                FrCurveCanvas(
                    bands = eqState.activeProfile.bands,
                    intensityPercent = eqState.intensityPercent,
                    preampDb = eqState.projectedPreampDb,
                    selectedBandIndex = selectedBandIndex,
                    onSelectBand = onSelectBand,
                    active = active,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                listOf("20 Hz", "100", "500", "2 kHz", "8 kHz", "20 kHz").forEach { tick ->
                    Text(
                        text = tick,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun TargetCurveCarousel(
    profiles: List<AutoEqProfile>,
    activeId: String,
    onSelect: (AutoEqProfile) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(stringResource(R.string.eq_target_curve))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 2.dp),
        ) {
            items(profiles, key = { it.id }) { profile ->
                val selected = profile.id == activeId
                Surface(
                    shape = CircleShape,
                    color = if (selected) scheme.primaryContainer else scheme.surfaceContainer,
                    modifier = Modifier.clip(CircleShape).clickable { onSelect(profile) },
                ) {
                    Text(
                        text = profile.targetCurve.displayName,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun IntensityAndEngineCard(eqState: AutoEqUiState) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ContinuousRoundedCornerShape(24.dp),
        color = scheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.eq_intensity),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${eqState.intensityPercent}%",
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Slider(
                    value = eqState.intensityPercent.toFloat(),
                    onValueChange = {
                        val v = it.toInt()
                        PodsRepository.autoEq.setIntensityPercent(v)
                        AppSettings.set(AppSettings.autoEqIntensityPercent, v)
                    },
                    valueRange = 0f..150f,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.eq_auto_match),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Switch(
                    checked = eqState.autoMatch,
                    onCheckedChange = {
                        PodsRepository.autoEq.setAutoMatch(it)
                        AppSettings.set(AppSettings.autoEqAutoMatch, it)
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                EqEngineMode.entries.forEachIndexed { idx, mode ->
                    val checked = eqState.engineMode == mode
                    ToggleButton(
                        checked = checked,
                        onCheckedChange = {
                            PodsRepository.autoEq.setEngineMode(mode)
                            AppSettings.set(AppSettings.autoEqEngineMode, mode.key)
                        },
                        shapes = if (idx == 0) {
                            ButtonGroupDefaults.connectedLeadingButtonShapes()
                        } else {
                            ButtonGroupDefaults.connectedTrailingButtonShapes()
                        },
                        colors = ToggleButtonDefaults.toggleButtonColors(
                            containerColor = scheme.surfaceContainerHigh,
                            checkedContainerColor = scheme.primaryContainer,
                            checkedContentColor = scheme.onPrimaryContainer,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = if (mode == EqEngineMode.GLOBAL) {
                                stringResource(R.string.eq_engine_global)
                            } else {
                                stringResource(R.string.eq_engine_session)
                            },
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ParametricBandsSection(
    profile: AutoEqProfile,
    selectedBandIndex: Int?,
    onSelectBand: (Int) -> Unit,
    onAddBand: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
    onToggleBand: (Int) -> Unit,
    onDeleteBand: (Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionLabel(stringResource(R.string.eq_bands_title))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilledTonalButton(
                    onClick = onImport,
                    colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                        containerColor = scheme.primaryContainer,
                        contentColor = scheme.onPrimaryContainer,
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(stringResource(R.string.eq_import_apo), style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(
                    onClick = onExport,
                    colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                        containerColor = scheme.primaryContainer,
                        contentColor = scheme.onPrimaryContainer,
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(stringResource(R.string.eq_export_apo), style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            profile.bands.forEachIndexed { idx, band ->
                val isSelected = idx == selectedBandIndex
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ContinuousRoundedCornerShape(18.dp))
                        .clickable { onSelectBand(idx) },
                    shape = ContinuousRoundedCornerShape(18.dp),
                    color = if (isSelected) scheme.primaryContainer else scheme.surfaceContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${band.type.apoCode}  ${band.freqHz.toInt()} Hz",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = String.format(Locale.US, "%+.1f dB   Q %.2f", band.gainDb, band.q),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = band.enabled, onCheckedChange = { onToggleBand(idx) })
                        IconButton(onClick = { onDeleteBand(idx) }) {
                            Icon(
                                imageVector = YoinSymbols.Delete,
                                contentDescription = stringResource(R.string.eq_delete),
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }

        FilledTonalButton(
            onClick = onAddBand,
            colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                containerColor = scheme.primaryContainer,
                contentColor = scheme.onPrimaryContainer,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(YoinSymbols.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.eq_add_band))
        }
    }
}

@Composable
private fun HardwareEqCard() {
    val state by PodsRepository.state.collectAsState()
    val hw = state.hardwareEq
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ContinuousRoundedCornerShape(24.dp),
        color = scheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.eq_hardware_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Switch(
                    checked = hw.enabled,
                    onCheckedChange = { PodsRepository.updateHardwareEq(hw.copy(enabled = it)) },
                )
            }
            LabeledSlider(
                label = stringResource(R.string.eq_hardware_low),
                value = hw.low,
                onValueChange = { PodsRepository.updateHardwareEq(hw.copy(low = it)) },
            )
            LabeledSlider(
                label = stringResource(R.string.eq_hardware_mid),
                value = hw.mid,
                onValueChange = { PodsRepository.updateHardwareEq(hw.copy(mid = it)) },
            )
            LabeledSlider(
                label = stringResource(R.string.eq_hardware_high),
                value = hw.high,
                onValueChange = { PodsRepository.updateHardwareEq(hw.copy(high = it)) },
            )
        }
    }
}

@Composable
private fun LabeledSlider(label: String, value: Int, onValueChange: (Int) -> Unit) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("$value", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.toInt()) },
            valueRange = 0f..100f,
        )
    }
}

@Composable
private fun BandEditorDialog(
    band: PeqBand,
    onDismiss: () -> Unit,
    onSave: (PeqBand) -> Unit,
) {
    var freq by remember { mutableStateOf(band.freqHz.toFloat()) }
    var gain by remember { mutableStateOf(band.gainDb.toFloat()) }
    var q by remember { mutableStateOf(band.q.toFloat()) }
    var typeIdx by remember { mutableIntStateOf(FilterType.entries.indexOf(band.type).coerceAtLeast(0)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${freq.toInt()} Hz") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterType.entries.forEachIndexed { i, ft ->
                        Surface(
                            shape = CircleShape,
                            color = if (typeIdx == i) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                            modifier = Modifier.clip(CircleShape).clickable { typeIdx = i },
                        ) {
                            Text(
                                text = ft.apoCode,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
                Text("Freq ${freq.toInt()} Hz", style = MaterialTheme.typography.labelMedium)
                Slider(value = freq, onValueChange = { freq = it }, valueRange = 20f..16000f)
                Text(String.format(Locale.US, "Gain %+.1f dB", gain), style = MaterialTheme.typography.labelMedium)
                Slider(value = gain, onValueChange = { gain = it }, valueRange = -12f..12f)
                Text(String.format(Locale.US, "Q %.2f", q), style = MaterialTheme.typography.labelMedium)
                Slider(value = q, onValueChange = { q = it }, valueRange = 0.3f..6.0f)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        band.copy(
                            type = FilterType.entries[typeIdx],
                            freqHz = freq.toDouble(),
                            gainDb = gain.toDouble(),
                            q = q.toDouble(),
                        ),
                    )
                },
            ) { Text(stringResource(R.string.eq_apply)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.eq_cancel)) }
        },
    )
}
