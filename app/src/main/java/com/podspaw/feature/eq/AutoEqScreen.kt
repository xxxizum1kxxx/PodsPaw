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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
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
import com.podspaw.audio.eq.PersonalTiltConfig
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.feature.dashboard.SectionLabel
import com.podspaw.protocol.HardwareCustomEq
import com.podspaw.ui.components.LocalBottomBarInset
import com.podspaw.ui.components.SheetInsets
import com.podspaw.ui.components.WidthClass
import com.podspaw.ui.components.isShortWindow
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.shell.rememberAutoEqSlice
import com.podspaw.ui.shell.rememberPodsSlice
import com.podspaw.ui.components.rememberSheetFinisher
import com.podspaw.ui.components.rememberSheetProperties
import com.podspaw.ui.components.rememberToast
import com.podspaw.ui.components.seam.seamGraphic
import com.podspaw.ui.components.seam.seamText
import com.podspaw.ui.components.seam.seamViewport
import com.podspaw.ui.components.sheetBottomPadding
import com.podspaw.ui.components.widthClass
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.rememberRichHaptics
import com.podspaw.ui.theme.withTabularFigures
import java.util.Locale

private val EQ_FREQ_TICKS = listOf("20 Hz", "100", "500", "2 kHz", "8 kHz", "20 kHz")

@Immutable
internal data class EqHeroSlice(
    val enabled: Boolean,
    val bypassed: Boolean,
    val inCallBypass: Boolean,
    val profileName: String,
    val projectedPreampDb: Double,
    val backendStatus: String,
    val bands: List<PeqBand>,
    val intensityPercent: Int,
    val tilt: PersonalTiltConfig,
    val rawResponsePointsDb: List<Float>,
    val targetResponsePointsDb: List<Float>,
)

@Immutable
internal data class TargetCurveSlice(
    val activeProfileId: String,
    val customProfiles: List<AutoEqProfile>,
)

@Immutable
internal data class PersonalTiltSlice(
    val tilt: PersonalTiltConfig,
)

@Immutable
internal data class IntensityAndEngineSlice(
    val intensityPercent: Int,
    val autoMatch: Boolean,
    val engineMode: EqEngineMode,
)

@Immutable
internal data class ParametricBandsSlice(
    val activeProfile: AutoEqProfile,
)

@Immutable
internal data class HardwareEqSlice(
    val hardwareEq: HardwareCustomEq,
)

internal fun PodsUiState.toEqModelKey(): String = model.eqModelKey

internal fun PodsUiState.toHardwareEqSlice(): HardwareEqSlice =
    HardwareEqSlice(hardwareEq = hardwareEq)

internal fun AutoEqUiState.toEqHeroSlice(): EqHeroSlice = EqHeroSlice(
    enabled = enabled,
    bypassed = bypassed,
    inCallBypass = inCallBypass,
    profileName = activeProfile.name,
    projectedPreampDb = projectedPreampDb,
    backendStatus = backendStatus,
    bands = activeProfile.bands,
    intensityPercent = intensityPercent,
    tilt = tilt,
    rawResponsePointsDb = activeProfile.rawResponsePointsDb,
    targetResponsePointsDb = activeProfile.targetResponsePointsDb,
)

internal fun AutoEqUiState.toTargetCurveSlice(): TargetCurveSlice = TargetCurveSlice(
    activeProfileId = activeProfile.id,
    customProfiles = customProfiles,
)

internal fun AutoEqUiState.toPersonalTiltSlice(): PersonalTiltSlice = PersonalTiltSlice(
    tilt = tilt,
)

internal fun AutoEqUiState.toIntensityAndEngineSlice(): IntensityAndEngineSlice =
    IntensityAndEngineSlice(
        intensityPercent = intensityPercent,
        autoMatch = autoMatch,
        engineMode = engineMode,
    )

internal fun AutoEqUiState.toParametricBandsSlice(): ParametricBandsSlice = ParametricBandsSlice(
    activeProfile = activeProfile,
)

private fun AutoEqProfile.withUpdatedBands(updatedBands: List<PeqBand>): AutoEqProfile = copy(
    id = if (isBuiltIn) "custom_$modelKey" else id,
    bands = updatedBands,
    isBuiltIn = false,
)

@Composable
fun AutoEqScreen() {
    val wc = widthClass()
    val shortWindow = isShortWindow()
    val bottomInset = LocalBottomBarInset.current

    var selectedBandIndex by remember { mutableStateOf<Int?>(null) }
    var showImportSheet by remember { mutableStateOf(false) }

    val leftListState = rememberLazyListState()
    val rightListState = rememberLazyListState()
    val singleListState = rememberLazyListState()

    if (wc == WidthClass.Expanded || shortWindow) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = if (shortWindow) 16.dp else 24.dp),
            horizontalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 24.dp),
        ) {
            LazyColumn(
                state = leftListState,
                modifier = Modifier
                    .weight(1.1f)
                    .fillMaxHeight()
                    .seamViewport(leftListState, underStatusBar = true),
                contentPadding = PaddingValues(top = if (shortWindow) 8.dp else 16.dp, bottom = bottomInset + 24.dp),
                verticalArrangement = Arrangement.spacedBy(if (shortWindow) 12.dp else 20.dp),
            ) {
                item {
                    Text(
                        text = stringResource(R.string.eq_title),
                        style = if (shortWindow) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.seamText(),
                    )
                }
                item {
                    AutoEqCurveAndControlsColumn(
                        compact = shortWindow,
                        selectedBandIndex = selectedBandIndex,
                        onSelectBand = { selectedBandIndex = it },
                    )
                }
            }
            LazyColumn(
                state = rightListState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .seamViewport(rightListState, underStatusBar = true),
                contentPadding = PaddingValues(top = if (shortWindow) 8.dp else 16.dp, bottom = bottomInset + 24.dp),
                verticalArrangement = Arrangement.spacedBy(if (shortWindow) 12.dp else 20.dp),
            ) {
                item {
                    AutoEqBandsAndHardwareColumn(
                        compact = shortWindow,
                        selectedBandIndex = selectedBandIndex,
                        onSelectBand = { selectedBandIndex = it },
                        onOpenImport = { showImportSheet = true },
                    )
                }
            }
        }
    } else {
        LazyColumn(
            state = singleListState,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .readingWidth(max = 720.dp)
                .seamViewport(singleListState, underStatusBar = true),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomInset + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.eq_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.seamText(),
                )
            }
            item {
                AutoEqCurveAndControlsColumn(
                    compact = false,
                    selectedBandIndex = selectedBandIndex,
                    onSelectBand = { selectedBandIndex = it },
                )
            }
            item {
                AutoEqBandsAndHardwareColumn(
                    compact = false,
                    selectedBandIndex = selectedBandIndex,
                    onSelectBand = { selectedBandIndex = it },
                    onOpenImport = { showImportSheet = true },
                )
            }
        }
    }

    if (showImportSheet) {
        ImportApoSheet(onDismiss = { showImportSheet = false })
    }

    val editIdx = selectedBandIndex
    if (editIdx != null) {
        BandEditorSheetHost(
            editIdx = editIdx,
            onDismiss = { selectedBandIndex = null },
        )
    }
}

@Composable
private fun AutoEqCurveAndControlsColumn(
    compact: Boolean,
    selectedBandIndex: Int?,
    onSelectBand: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 18.dp)) {
        EqHeroCard(
            compact = compact,
            selectedBandIndex = selectedBandIndex,
            onSelectBand = onSelectBand,
        )
        TargetCurveCarousel()
        PersonalTiltCard()
        IntensityAndEngineCard()
    }
}

@Composable
private fun AutoEqBandsAndHardwareColumn(
    compact: Boolean,
    selectedBandIndex: Int?,
    onSelectBand: (Int?) -> Unit,
    onOpenImport: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 18.dp)) {
        ParametricBandsSection(
            selectedBandIndex = selectedBandIndex,
            onSelectBand = onSelectBand,
            onImport = onOpenImport,
        )
        HardwareEqCard()
    }
}

@Composable
private fun ImportApoSheet(onDismiss: () -> Unit) {
    var importText by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf(false) }
    val importedLabel = stringResource(R.string.eq_imported)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val finisher = rememberSheetFinisher(sheetState) {
        importError = false
        onDismiss()
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = SheetInsets,
        properties = rememberSheetProperties(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.eq_import_apo),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            OutlinedTextField(
                value = importText,
                onValueChange = {
                    importText = it
                    importError = false
                },
                isError = importError,
                supportingText = if (importError) {
                    { Text(stringResource(R.string.eq_import_empty)) }
                } else {
                    null
                },
                placeholder = { Text(stringResource(R.string.eq_import_hint)) },
                minLines = 5,
                maxLines = 10,
                modifier = Modifier.fillMaxWidth(),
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
                    enabled = !finisher.finishing,
                    onClick = {
                        val parsed = AutoEqParser.parse(importText, name = "Custom PEQ")
                        if (parsed.bands.isNotEmpty()) {
                            PodsRepository.autoEq.addCustomProfile(parsed)
                            importText = ""
                            finisher.finish("import", importedLabel)
                        } else {
                            importError = true
                        }
                    },
                ) {
                    com.podspaw.ui.components.SheetButtonLabel(
                        text = stringResource(R.string.eq_apply),
                        done = finisher.doneLabel("import"),
                    )
                }
            }
        }
    }
}

@Composable
private fun BandEditorSheetHost(
    editIdx: Int,
    onDismiss: () -> Unit,
) {
    val profile = rememberAutoEqSlice(AutoEqUiState::toParametricBandsSlice).activeProfile
    if (editIdx !in profile.bands.indices) return
    val band = profile.bands[editIdx]
    val appliedLabel = stringResource(R.string.done)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    BandEditorSheet(
        band = band,
        doneLabel = appliedLabel,
        sheetState = sheetState,
        onDismiss = onDismiss,
        onSave = { newBand ->
            val current = PodsRepository.autoEq.state.value.activeProfile
            val updated = current.bands.mapIndexed { i, b -> if (i == editIdx) newBand else b }
            PodsRepository.autoEq.updateActiveProfileBands(current.withUpdatedBands(updated))
        },
    )
}

@Composable
private fun EqHeroCard(
    compact: Boolean = false,
    selectedBandIndex: Int?,
    onSelectBand: (Int) -> Unit,
) {
    val eqState = rememberAutoEqSlice(AutoEqUiState::toEqHeroSlice)
    val haptic = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    val active = eqState.enabled && !eqState.bypassed && !eqState.inCallBypass
    var showRaw by remember { mutableStateOf(eqState.rawResponsePointsDb.isNotEmpty()) }
    var showTarget by remember { mutableStateOf(eqState.targetResponsePointsDb.isNotEmpty()) }
    var showDelta by remember { mutableStateOf(true) }
    var showResult by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth().seamGraphic(),
        shape = ContinuousRoundedCornerShape(if (compact) 24.dp else 28.dp),
        color = scheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(if (compact) 14.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).seamText()) {
                    Text(
                        text = eqState.profileName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "${stringResource(R.string.eq_preamp)} ${String.format(Locale.US, "%.1f", eqState.projectedPreampDb)} dB",
                            style = MaterialTheme.typography.bodySmall.withTabularFigures(),
                            color = scheme.onSurfaceVariant,
                        )
                        val statusLabel = if (active && eqState.backendStatus.equals("Inactive", ignoreCase = true)) {
                            stringResource(R.string.eq_ready)
                        } else {
                            eqState.backendStatus
                        }
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (active) scheme.primary else scheme.onSurfaceVariant,
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = if (active) scheme.primaryContainer else scheme.surfaceContainerHighest,
                    modifier = Modifier.clip(CircleShape).clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
                        if (!eqState.enabled) {
                            PodsRepository.autoEq.setEnabled(true)
                            PodsRepository.autoEq.setBypassed(false)
                        } else {
                            PodsRepository.autoEq.toggleBypass()
                        }
                    },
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
                    .height(if (compact) 142.dp else 192.dp)
                    .clip(ContinuousRoundedCornerShape(20.dp))
                    .background(scheme.surfaceContainer)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            ) {
                FrCurveCanvas(
                    bands = eqState.bands,
                    intensityPercent = eqState.intensityPercent,
                    preampDb = eqState.projectedPreampDb,
                    tilt = eqState.tilt,
                    rawResponsePointsDb = eqState.rawResponsePointsDb,
                    targetResponsePointsDb = eqState.targetResponsePointsDb,
                    showRaw = showRaw,
                    showTarget = showTarget,
                    showDelta = showDelta,
                    showResult = showResult,
                    selectedBandIndex = selectedBandIndex,
                    onSelectBand = onSelectBand,
                    onDragBand = { idx, newFreq, newGain ->
                        val current = PodsRepository.autoEq.state.value.activeProfile
                        val updated = current.bands.mapIndexed { i, b ->
                            if (i == idx) b.copy(freqHz = newFreq, gainDb = newGain) else b
                        }
                        PodsRepository.autoEq.updateActiveProfileBands(current.withUpdatedBands(updated))
                    },
                    active = active,
                )
            }

            // Curve overlay layer chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LayerChip(stringResource(R.string.eq_layer_raw), showRaw, { showRaw = !showRaw }, eqState.rawResponsePointsDb.isNotEmpty())
                LayerChip(stringResource(R.string.eq_layer_target), showTarget, { showTarget = !showTarget }, eqState.targetResponsePointsDb.isNotEmpty())
                LayerChip(stringResource(R.string.eq_layer_delta), showDelta, { showDelta = !showDelta }, true)
                LayerChip(stringResource(R.string.eq_layer_result), showResult, { showResult = !showResult }, eqState.rawResponsePointsDb.isNotEmpty())
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                EQ_FREQ_TICKS.forEach { tick ->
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
private fun LayerChip(label: String, selected: Boolean, onClick: () -> Unit, available: Boolean) {
    if (!available) return
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh,
        modifier = Modifier.clip(CircleShape).clickable { onClick() },
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun TargetCurveCarousel() {
    val eqModelKey = rememberPodsSlice(PodsUiState::toEqModelKey)
    val slice = rememberAutoEqSlice(AutoEqUiState::toTargetCurveSlice)
    val haptic = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    val profiles = remember(eqModelKey, slice.customProfiles) {
        BuiltInEqCatalog.forModel(eqModelKey) + slice.customProfiles
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(stringResource(R.string.eq_target_curve))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 2.dp),
        ) {
            items(profiles, key = { it.id }) { profile ->
                val selected = profile.id == slice.activeProfileId
                Surface(
                    shape = CircleShape,
                    color = if (selected) scheme.primaryContainer else scheme.surfaceContainer,
                    modifier = Modifier.clip(CircleShape).clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        PodsRepository.selectProfile(profile)
                    },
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
private fun PersonalTiltCard() {
    val tilt = rememberAutoEqSlice(AutoEqUiState::toPersonalTiltSlice).tilt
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
            Text(
                text = stringResource(R.string.eq_tilt_section),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.eq_bass_shelf), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    Text(String.format(Locale.US, "%+.1f dB", tilt.bassShelfDb), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = scheme.primary)
                }
                Slider(
                    value = tilt.bassShelfDb,
                    onValueChange = { v -> PodsRepository.autoEq.updateTilt { it.copy(bassShelfDb = v) } },
                    valueRange = -6f..6f,
                    colors = SliderDefaults.colors(inactiveTrackColor = scheme.surfaceContainerHighest),
                )
            }
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.eq_spectral_tilt), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    Text(String.format(Locale.US, "%+.2f dB/oct", tilt.spectralTiltDbPerOct), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = scheme.primary)
                }
                Slider(
                    value = tilt.spectralTiltDbPerOct,
                    onValueChange = { v -> PodsRepository.autoEq.updateTilt { it.copy(spectralTiltDbPerOct = v) } },
                    valueRange = -1.2f..1.2f,
                    colors = SliderDefaults.colors(inactiveTrackColor = scheme.surfaceContainerHighest),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.eq_treble_guard), style = MaterialTheme.typography.bodyLarge)
                Switch(
                    checked = tilt.trebleSmoothAbove8kHz,
                    onCheckedChange = { v -> PodsRepository.autoEq.updateTilt { it.copy(trebleSmoothAbove8kHz = v) } },
                )
            }
        }
    }
}

@Composable
private fun IntensityAndEngineCard() {
    val eqState = rememberAutoEqSlice(AutoEqUiState::toIntensityAndEngineSlice)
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
    selectedBandIndex: Int?,
    onSelectBand: (Int?) -> Unit,
    onImport: () -> Unit,
) {
    val profile = rememberAutoEqSlice(AutoEqUiState::toParametricBandsSlice).activeProfile
    val context = LocalContext.current
    val toast = rememberToast()
    val haptic = LocalHapticFeedback.current
    val richHaptics = rememberRichHaptics()
    val copiedLabel = stringResource(R.string.eq_copied)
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
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = scheme.primaryContainer,
                        contentColor = scheme.onPrimaryContainer,
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(stringResource(R.string.eq_import_apo), style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(
                    onClick = {
                        val text = AutoEqParser.export(profile)
                        val cm = context.getSystemService(ClipboardManager::class.java)
                        cm?.setPrimaryClip(ClipData.newPlainText("PodsPaw Auto-EQ", text))
                        richHaptics.liftOff()
                        toast(copiedLabel)
                    },
                    colors = ButtonDefaults.filledTonalButtonColors(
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
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = band.type.apoCode,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.primary,
                                )
                                Text(
                                    text = "${band.freqHz.toInt()} Hz",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    text = String.format(Locale.US, "%+.1f dB", band.gainDb),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                )
                                Text(
                                    text = String.format(Locale.US, "Q %.2f", band.q),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }
                        Switch(
                            checked = band.enabled,
                            onCheckedChange = {
                                haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
                                val updated = profile.bands.mapIndexed { i, b ->
                                    if (i == idx) b.copy(enabled = !b.enabled) else b
                                }
                                PodsRepository.autoEq.updateActiveProfileBands(profile.withUpdatedBands(updated))
                            },
                        )
                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                val updated = profile.bands.filterIndexed { i, _ -> i != idx }
                                PodsRepository.autoEq.updateActiveProfileBands(profile.withUpdatedBands(updated))
                                onSelectBand(null)
                            },
                        ) {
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
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                val newBands = profile.bands + PeqBand(FilterType.PEAKING, 1000.0, 0.0, 1.4)
                PodsRepository.autoEq.updateActiveProfileBands(profile.withUpdatedBands(newBands))
                onSelectBand(newBands.lastIndex)
            },
            colors = ButtonDefaults.filledTonalButtonColors(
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
    val hw = rememberPodsSlice(PodsUiState::toHardwareEqSlice).hardwareEq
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
            Text("$value", style = MaterialTheme.typography.bodySmall.withTabularFigures(), fontWeight = FontWeight.Medium)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.toInt()) },
            valueRange = 0f..100f,
        )
    }
}

@Composable
private fun BandEditorSheet(
    band: PeqBand,
    doneLabel: String,
    sheetState: androidx.compose.material3.SheetState,
    onDismiss: () -> Unit,
    onSave: (PeqBand) -> Unit,
) {
    var freq by remember { mutableFloatStateOf(band.freqHz.toFloat()) }
    var gain by remember { mutableFloatStateOf(band.gainDb.toFloat()) }
    var q by remember { mutableFloatStateOf(band.q.toFloat()) }
    var typeIdx by remember { mutableIntStateOf(FilterType.entries.indexOf(band.type).coerceAtLeast(0)) }
    val finisher = rememberSheetFinisher(sheetState, onDismiss)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = SheetInsets,
        properties = rememberSheetProperties(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = sheetBottomPadding(16.dp)),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "${freq.toInt()} Hz",
                style = MaterialTheme.typography.titleLarge.withTabularFigures(),
                fontWeight = FontWeight.SemiBold,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                            text = ft.label,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            Text(
                text = "${stringResource(R.string.eq_band_freq)} ${freq.toInt()} Hz",
                style = MaterialTheme.typography.labelMedium.withTabularFigures(),
            )
            Slider(value = freq, onValueChange = { freq = it }, valueRange = 20f..16000f)
            Text(
                text = "${stringResource(R.string.eq_band_gain)} ${String.format(Locale.US, "%+.1f dB", gain)}",
                style = MaterialTheme.typography.labelMedium.withTabularFigures(),
            )
            Slider(value = gain, onValueChange = { gain = it }, valueRange = -12f..12f)
            Text(
                text = "${stringResource(R.string.eq_band_q)} ${String.format(Locale.US, "%.2f", q)}",
                style = MaterialTheme.typography.labelMedium.withTabularFigures(),
            )
            Slider(value = q, onValueChange = { q = it }, valueRange = 0.3f..6.0f)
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
                    enabled = !finisher.finishing,
                    onClick = {
                        onSave(
                            band.copy(
                                type = FilterType.entries[typeIdx],
                                freqHz = freq.toDouble(),
                                gainDb = gain.toDouble(),
                                q = q.toDouble(),
                            ),
                        )
                        finisher.finish("band", doneLabel)
                    },
                ) {
                    com.podspaw.ui.components.SheetButtonLabel(
                        text = stringResource(R.string.eq_apply),
                        done = finisher.doneLabel("band"),
                    )
                }
            }
        }
    }
}
