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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.podspaw.R
import com.podspaw.audio.engine.AutoEqEngineStatus
import com.podspaw.audio.engine.AutoEqUiState
import com.podspaw.audio.engine.EqEngineMode
import com.podspaw.audio.engine.EqUndoAction
import com.podspaw.audio.eq.AutoEqParser
import com.podspaw.audio.eq.AutoEqProfile
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.FilterType
import com.podspaw.audio.eq.PeqBand
import com.podspaw.audio.eq.PersonalTiltConfig
import com.podspaw.audio.eq.TargetCurve
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.data.SliderWriteCoalescer
import com.podspaw.feature.dashboard.SectionLabel
import com.podspaw.protocol.HardwareCustomEq
import com.podspaw.ui.components.LocalBottomBarInset
import com.podspaw.ui.components.SheetInsets
import com.podspaw.ui.components.WidthClass
import com.podspaw.ui.components.isShortWindow
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.components.rememberSheetFinisher
import com.podspaw.ui.components.rememberSheetProperties
import com.podspaw.ui.components.rememberToast
import com.podspaw.ui.components.seam.seamGraphic
import com.podspaw.ui.components.seam.seamText
import com.podspaw.ui.components.seam.seamViewport
import com.podspaw.ui.components.sheetBottomPadding
import com.podspaw.ui.components.widthClass
import com.podspaw.ui.shell.LocalPreviewPodsState
import com.podspaw.ui.shell.rememberAutoEqSlice
import com.podspaw.ui.shell.rememberPodsSlice
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.localizedDisplayName
import com.podspaw.ui.theme.localizedLabel
import com.podspaw.ui.theme.rememberRichHaptics
import com.podspaw.ui.theme.withTabularFigures
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

private val EQ_FREQ_TICKS = listOf(
    20.0 to "20 Hz",
    100.0 to "100",
    500.0 to "500",
    2000.0 to "2 kHz",
    8000.0 to "8 kHz",
    20000.0 to "20 kHz",
)

@Immutable
internal data class EqHeroSlice(
    val enabled: Boolean,
    val bypassed: Boolean,
    val isEffectivelyActive: Boolean,
    val engineStatus: AutoEqEngineStatus,
    val engineMode: EqEngineMode,
    val activeProfile: AutoEqProfile,
    val intensityPercent: Int,
    val projectedPreampDb: Double,
    val tilt: PersonalTiltConfig,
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
    val canUndo: Boolean,
    val isModifiedCustomProfile: Boolean,
)

@Immutable
internal data class HardwareEqSlice(
    val hardwareEq: HardwareCustomEq,
)

internal fun PodsUiState.toEqModelKey(): String = model.eqModelKey

internal fun AutoEqUiState.toEqHeroSlice(): EqHeroSlice = EqHeroSlice(
    enabled = enabled,
    bypassed = bypassed,
    isEffectivelyActive = isEffectivelyActive,
    engineStatus = engineStatus,
    engineMode = engineMode,
    activeProfile = activeProfile,
    intensityPercent = intensityPercent,
    projectedPreampDb = projectedPreampDb,
    tilt = tilt,
)

internal fun AutoEqUiState.toTargetCurveSlice(): TargetCurveSlice = TargetCurveSlice(
    activeProfileId = activeProfile.id,
    customProfiles = customProfiles,
)

internal fun AutoEqUiState.toPersonalTiltSlice(): PersonalTiltSlice = PersonalTiltSlice(
    tilt = tilt,
)

internal fun AutoEqUiState.toIntensityAndEngineSlice(): IntensityAndEngineSlice = IntensityAndEngineSlice(
    intensityPercent = intensityPercent,
    autoMatch = autoMatch,
    engineMode = engineMode,
)

internal fun AutoEqUiState.toParametricBandsSlice(): ParametricBandsSlice = ParametricBandsSlice(
    activeProfile = activeProfile,
    canUndo = canUndo,
    isModifiedCustomProfile = isModifiedCustomProfile,
)

internal fun PodsUiState.toHardwareEqSlice(): HardwareEqSlice = HardwareEqSlice(
    hardwareEq = hardwareEq,
)

@Composable
fun AutoEqScreen() {
    val isProMode by AppSettings.autoEqProMode.state.collectAsState()
    val wc = widthClass()
    val shortWindow = isShortWindow()
    val bottomInset = LocalBottomBarInset.current
    val context = LocalContext.current
    val previewOverride = LocalPreviewPodsState.current
    val toast = rememberToast()
    val haptic = LocalHapticFeedback.current
    val richHaptics = rememberRichHaptics()

    var selectedBandIndex by remember { mutableStateOf<Int?>(null) }
    var managingCustomProfile by remember { mutableStateOf<AutoEqProfile?>(null) }
    var showImportSheet by remember { mutableStateOf(false) }
    var importName by remember { mutableStateOf("") }
    var importText by remember { mutableStateOf("") }
    var importErrorRes by remember { mutableStateOf<Int?>(null) }
    var undoBannerAction by remember { mutableStateOf<EqUndoAction?>(null) }

    val persistScope = rememberCoroutineScope()
    val persistState = remember { CoalescedPersistHolder() }

    val scheduleCoalescedPersist: () -> Unit = {
        persistState.hasPending = true
        persistState.job?.cancel()
        persistState.job = persistScope.launch {
            delay(200L)
            persistState.hasPending = false
            PodsRepository.autoEq.flushPersist()
        }
    }

    val flushCoalescedPersist: () -> Unit = {
        persistState.job?.cancel()
        persistState.job = null
        if (persistState.hasPending) {
            persistState.hasPending = false
            PodsRepository.autoEq.flushPersist()
        }
    }

    DisposableEffect(Unit) {
        onDispose { flushCoalescedPersist() }
    }

    val copiedLabel = stringResource(R.string.eq_copied)
    val importedLabel = stringResource(R.string.eq_imported)
    val appliedLabel = stringResource(R.string.done)
    val customPeqName = stringResource(R.string.eq_custom_peq_name)
    val undoneLabel = stringResource(R.string.eq_undone)
    val renamedLabel = stringResource(R.string.eq_preset_renamed)
    val deletedLabel = stringResource(R.string.eq_preset_deleted)

    val leftListState = rememberLazyListState()
    val rightListState = rememberLazyListState()
    val singleListState = rememberLazyListState()

    val toggleBypass: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
        val liveEq = PodsRepository.autoEq.state.value
        if (!liveEq.enabled) {
            PodsRepository.autoEq.setEnabled(true)
            PodsRepository.autoEq.setBypassed(false)
        } else {
            PodsRepository.autoEq.toggleBypass()
        }
    }

    val setProMode: (Boolean) -> Unit = { pro ->
        if (isProMode != pro) {
            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
            AppSettings.set(AppSettings.autoEqProMode, pro)
            if (!pro) selectedBandIndex = null
        }
    }

    val performUndo: () -> Unit = {
        if (PodsRepository.autoEq.undo()) {
            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
            undoBannerAction = null
            selectedBandIndex = null
            toast(undoneLabel)
        }
    }

    val performReset: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        val currentModelKey = (previewOverride ?: PodsRepository.state.value).model.eqModelKey
        PodsRepository.autoEq.resetToDefault(currentModelKey)
        selectedBandIndex = null
        undoBannerAction = EqUndoAction.PROFILE_RESET
    }

    val onDragBand: (Int, Double, Double) -> Unit = { idx, newFreq, newGain ->
        val liveActive = PodsRepository.autoEq.state.value.activeProfile
        if (idx in liveActive.bands.indices) {
            val updated = liveActive.bands.mapIndexed { i, b ->
                if (i == idx) b.copy(freqHz = newFreq, gainDb = newGain) else b
            }
            val editable = PodsRepository.autoEq.createEditableCopy(liveActive, updated)
            PodsRepository.autoEq.updateActiveProfileBands(
                profile = editable,
                persistNow = false,
                recordUndo = false,
                action = EqUndoAction.BAND_DRAGGED,
            )
            scheduleCoalescedPersist()
        }
    }

    val onRetryEngine: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        PodsRepository.autoEq.retryEngine()
    }

    val onSwitchToGlobal: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        PodsRepository.autoEq.setEngineMode(EqEngineMode.GLOBAL)
        AppSettings.set(AppSettings.autoEqEngineMode, EqEngineMode.GLOBAL.key)
    }

    val onManageCustom: (AutoEqProfile) -> Unit = { profile ->
        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        managingCustomProfile = profile
    }

    val onExportApo: () -> Unit = {
        val currentEq = PodsRepository.autoEq.state.value
        val text = AutoEqParser.export(
            profile = currentEq.activeProfile,
            preampDb = currentEq.projectedPreampDb,
            tilt = currentEq.tilt,
            intensityPercent = currentEq.intensityPercent,
        )
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText("PodsPaw Auto-EQ", text))
        richHaptics.liftOff()
        toast(copiedLabel)
    }

    if (wc == WidthClass.Expanded || shortWindow) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = if (shortWindow) 16.dp else 24.dp),
        ) {
            AutoEqHeader(
                isProMode = isProMode,
                shortWindow = shortWindow,
                onModeChange = setProMode,
                modifier = Modifier.padding(
                    top = if (shortWindow) 8.dp else 16.dp,
                    bottom = if (shortWindow) 8.dp else 14.dp,
                ),
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(if (shortWindow) 14.dp else 24.dp),
            ) {
                LazyColumn(
                    state = leftListState,
                    modifier = Modifier
                        .weight(1.1f)
                        .fillMaxHeight()
                        .seamViewport(leftListState, underStatusBar = true),
                    contentPadding = PaddingValues(top = 0.dp, bottom = bottomInset + 24.dp),
                    verticalArrangement = Arrangement.spacedBy(if (shortWindow) 12.dp else 18.dp),
                ) {
                    item(key = "hero") {
                        EqHeroCard(
                            isProMode = isProMode,
                            compact = shortWindow,
                            selectedBandIndex = selectedBandIndex,
                            onSelectBand = { selectedBandIndex = it },
                            onDragStart = { PodsRepository.autoEq.beginDragEdit() },
                            onDragEnd = {
                                flushCoalescedPersist()
                                PodsRepository.autoEq.endDragEdit()
                            },
                            onDragBand = onDragBand,
                            onToggleBypass = toggleBypass,
                            onRetryEngine = onRetryEngine,
                            onSwitchToGlobal = onSwitchToGlobal,
                        )
                    }
                    if (isProMode) {
                        item(key = "target_curve") {
                            TargetCurveCarousel(
                                isProMode = true,
                                onManageCustom = onManageCustom,
                            )
                        }
                        item(key = "personal_tilt") {
                            PersonalTiltCard(
                                onCoalescedTiltChange = scheduleCoalescedPersist,
                                onTiltGestureFinished = flushCoalescedPersist,
                            )
                        }
                        item(key = "intensity_engine") {
                            IntensityAndEngineCard(isProMode = true)
                        }
                    }
                }
                LazyColumn(
                    state = rightListState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .seamViewport(rightListState, underStatusBar = true),
                    contentPadding = PaddingValues(top = 0.dp, bottom = bottomInset + 24.dp),
                    verticalArrangement = Arrangement.spacedBy(if (shortWindow) 12.dp else 18.dp),
                ) {
                    if (isProMode) {
                        item(key = "bands") {
                            ParametricBandsSection(
                                selectedBandIndex = selectedBandIndex,
                                undoBannerAction = undoBannerAction,
                                onUndo = performUndo,
                                onDismissUndoBanner = { undoBannerAction = null },
                                onReset = performReset,
                                onSelectBand = { selectedBandIndex = it },
                                onOpenImport = {
                                    importErrorRes = null
                                    showImportSheet = true
                                },
                                onExport = onExportApo,
                                onBandDeleted = {
                                    undoBannerAction = EqUndoAction.BAND_DELETED
                                    selectedBandIndex = null
                                },
                            )
                        }
                        item(key = "hardware_eq") { HardwareEqCard() }
                    } else {
                        item(key = "target_curve") {
                            TargetCurveCarousel(
                                isProMode = false,
                                onManageCustom = onManageCustom,
                            )
                        }
                        item(key = "simple_tone") {
                            SimpleToneCard(
                                onCoalescedTiltChange = scheduleCoalescedPersist,
                                onTiltGestureFinished = flushCoalescedPersist,
                            )
                        }
                        item(key = "intensity_engine") {
                            IntensityAndEngineCard(isProMode = false)
                        }
                    }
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
            item(key = "header") {
                AutoEqHeader(
                    isProMode = isProMode,
                    shortWindow = false,
                    onModeChange = setProMode,
                )
            }
            item(key = "hero") {
                EqHeroCard(
                    isProMode = isProMode,
                    compact = false,
                    selectedBandIndex = selectedBandIndex,
                    onSelectBand = { selectedBandIndex = it },
                    onDragStart = { PodsRepository.autoEq.beginDragEdit() },
                    onDragEnd = {
                        flushCoalescedPersist()
                        PodsRepository.autoEq.endDragEdit()
                    },
                    onDragBand = onDragBand,
                    onToggleBypass = toggleBypass,
                    onRetryEngine = onRetryEngine,
                    onSwitchToGlobal = onSwitchToGlobal,
                )
            }
            item(key = "target_curve") {
                TargetCurveCarousel(
                    isProMode = isProMode,
                    onManageCustom = onManageCustom,
                )
            }
            if (isProMode) {
                item(key = "personal_tilt") {
                    PersonalTiltCard(
                        onCoalescedTiltChange = scheduleCoalescedPersist,
                        onTiltGestureFinished = flushCoalescedPersist,
                    )
                }
                item(key = "intensity_engine") {
                    IntensityAndEngineCard(isProMode = true)
                }
                item(key = "bands") {
                    ParametricBandsSection(
                        selectedBandIndex = selectedBandIndex,
                        undoBannerAction = undoBannerAction,
                        onUndo = performUndo,
                        onDismissUndoBanner = { undoBannerAction = null },
                        onReset = performReset,
                        onSelectBand = { selectedBandIndex = it },
                        onOpenImport = {
                            importErrorRes = null
                            showImportSheet = true
                        },
                        onExport = onExportApo,
                        onBandDeleted = {
                            undoBannerAction = EqUndoAction.BAND_DELETED
                            selectedBandIndex = null
                        },
                    )
                }
                item(key = "hardware_eq") { HardwareEqCard() }
            } else {
                item(key = "simple_tone") {
                    SimpleToneCard(
                        onCoalescedTiltChange = scheduleCoalescedPersist,
                        onTiltGestureFinished = flushCoalescedPersist,
                    )
                }
                item(key = "intensity_engine") {
                    IntensityAndEngineCard(isProMode = false)
                }
            }
        }
    }

    // Animated ModalBottomSheet for Equalizer APO .txt import with 820ms SheetFinisher
    if (showImportSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val finisher = rememberSheetFinisher(sheetState) {
            showImportSheet = false
            importErrorRes = null
        }
        ModalBottomSheet(
            onDismissRequest = {
                showImportSheet = false
                importErrorRes = null
            },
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
                    value = importName,
                    onValueChange = { importName = it.take(48) },
                    label = { Text(stringResource(R.string.eq_import_name_label)) },
                    placeholder = { Text(stringResource(R.string.eq_import_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = importText,
                    onValueChange = {
                        importText = it
                        importErrorRes = null
                    },
                    isError = importErrorRes != null,
                    supportingText = importErrorRes?.let { resId ->
                        { Text(stringResource(resId)) }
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
                            if (importText.isBlank()) {
                                importErrorRes = R.string.eq_import_blank
                                return@FilledTonalButton
                            }
                            val currentModel = (previewOverride ?: PodsRepository.state.value).model
                            val modelKey = currentModel.eqModelKey
                            val resolvedName = importName.trim().ifEmpty {
                                PodsRepository.autoEq.uniqueCustomName(customPeqName)
                            }
                            val parsed = AutoEqParser.parse(
                                text = importText,
                                id = "custom_${modelKey}_${UUID.randomUUID().toString().take(8)}",
                                name = resolvedName,
                                modelKey = modelKey,
                                modelDisplayName = currentModel.shortName,
                            )
                            if (parsed.bands.isNotEmpty()) {
                                PodsRepository.autoEq.addCustomProfile(parsed)
                                importName = ""
                                importText = ""
                                importErrorRes = null
                                finisher.finish("import", importedLabel)
                            } else {
                                importErrorRes = R.string.eq_import_empty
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

    // Animated ModalBottomSheet for renaming or deleting a custom preset.
    // Hold a snapshot of the profile so deleting does not unmount the sheet mid-SheetFinisher animation.
    val managedProfile = managingCustomProfile
    if (managedProfile != null && !managedProfile.isBuiltIn) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        CustomPresetSheet(
            profile = managedProfile,
            renamedLabel = renamedLabel,
            deletedLabel = deletedLabel,
            sheetState = sheetState,
            onDismiss = { managingCustomProfile = null },
            onRename = { newName ->
                PodsRepository.autoEq.renameCustomProfile(managedProfile.id, newName)
            },
            onDelete = {
                selectedBandIndex = null
                PodsRepository.autoEq.deleteCustomProfile(managedProfile.id)
            },
        )
    }

    val editIdx = selectedBandIndex
    if (editIdx != null) {
        BandEditorSheetHost(
            editIdx = editIdx,
            appliedLabel = appliedLabel,
            onDismiss = { selectedBandIndex = null },
        )
    }
}

@Composable
private fun BandEditorSheetHost(
    editIdx: Int,
    appliedLabel: String,
    onDismiss: () -> Unit,
) {
    val bandsSlice = rememberAutoEqSlice(AutoEqUiState::toParametricBandsSlice)
    if (editIdx !in bandsSlice.activeProfile.bands.indices) return
    val band = bandsSlice.activeProfile.bands[editIdx]
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    BandEditorSheet(
        band = band,
        doneLabel = appliedLabel,
        sheetState = sheetState,
        onDismiss = onDismiss,
        onSave = { newBand ->
            val liveProfile = PodsRepository.autoEq.state.value.activeProfile
            if (editIdx in liveProfile.bands.indices) {
                val updated = liveProfile.bands.mapIndexed { i, b -> if (i == editIdx) newBand else b }
                val custom = PodsRepository.autoEq.createEditableCopy(liveProfile, updated)
                PodsRepository.autoEq.updateActiveProfileBands(
                    profile = custom,
                    recordUndo = true,
                    action = EqUndoAction.BAND_EDITED,
                )
            }
        },
    )
}

private class CoalescedPersistHolder(
    var job: Job? = null,
    var hasPending: Boolean = false,
)

@Composable
private fun AutoEqHeader(
    isProMode: Boolean,
    shortWindow: Boolean,
    onModeChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.eq_title),
            style = if (shortWindow) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.seamText(),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToggleButton(
                checked = !isProMode,
                onCheckedChange = { if (it) onModeChange(false) },
                shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                colors = ToggleButtonDefaults.toggleButtonColors(
                    containerColor = scheme.surfaceContainerHigh,
                    checkedContainerColor = scheme.primaryContainer,
                    checkedContentColor = scheme.onPrimaryContainer,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    text = stringResource(R.string.eq_mode_simple),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            ToggleButton(
                checked = isProMode,
                onCheckedChange = { if (it) onModeChange(true) },
                shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                colors = ToggleButtonDefaults.toggleButtonColors(
                    containerColor = scheme.surfaceContainerHigh,
                    checkedContainerColor = scheme.primaryContainer,
                    checkedContentColor = scheme.onPrimaryContainer,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    text = stringResource(R.string.eq_mode_pro),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun localizedSimpleTargetName(curve: TargetCurve): String = when (curve) {
    TargetCurve.JM1_TILT -> stringResource(R.string.eq_preset_balanced)
    TargetCurve.JM1_NEUTRAL -> stringResource(R.string.eq_preset_neutral)
    TargetCurve.HARMAN_2019 -> stringResource(R.string.eq_preset_harman)
    TargetCurve.REFERENCE_FLAT -> stringResource(R.string.eq_preset_flat)
    TargetCurve.WARM_VOCAL -> stringResource(R.string.eq_preset_warm)
    TargetCurve.SMOOTH_TREBLE -> stringResource(R.string.eq_preset_smooth)
    TargetCurve.CUSTOM -> stringResource(R.string.eq_preset_custom)
}

@Composable
private fun EqHeroCard(
    isProMode: Boolean,
    compact: Boolean = false,
    selectedBandIndex: Int?,
    onSelectBand: (Int) -> Unit,
    onDragStart: () -> Unit,
    onDragEnd: () -> Unit,
    onDragBand: (Int, Double, Double) -> Unit,
    onToggleBypass: () -> Unit,
    onRetryEngine: () -> Unit,
    onSwitchToGlobal: () -> Unit,
) {
    val eqSlice = rememberAutoEqSlice(AutoEqUiState::toEqHeroSlice)
    var showRaw by rememberSaveable { mutableStateOf(eqSlice.activeProfile.rawResponsePointsDb.isNotEmpty()) }
    var showTarget by rememberSaveable { mutableStateOf(eqSlice.activeProfile.targetResponsePointsDb.isNotEmpty()) }
    var showDelta by rememberSaveable { mutableStateOf(true) }
    var showResult by rememberSaveable { mutableStateOf(false) }

    val scheme = MaterialTheme.colorScheme
    val status = eqSlice.engineStatus
    val isProcessing = eqSlice.isEffectivelyActive &&
        (status is AutoEqEngineStatus.Active127Band || status is AutoEqEngineStatus.DegradedLegacyFallback)
    val curveColors = rememberFrCurveColors(isProcessing)
    val hasRaw = eqSlice.activeProfile.rawResponsePointsDb.isNotEmpty()
    val effectiveShowRaw = if (isProMode) showRaw else false
    val effectiveShowTarget = if (isProMode) showTarget else false
    val effectiveShowResult = if (isProMode) showResult else hasRaw
    val effectiveShowDelta = if (isProMode) showDelta else !hasRaw
    val headerTitle = if (isProMode || !eqSlice.activeProfile.isBuiltIn) {
        eqSlice.activeProfile.name
    } else {
        "${eqSlice.activeProfile.modelDisplayName} (${localizedSimpleTargetName(eqSlice.activeProfile.targetCurve)})"
    }

    val statusLabel = when (status) {
        AutoEqEngineStatus.Active127Band -> stringResource(R.string.eq_status_active_127)
        AutoEqEngineStatus.DegradedLegacyFallback -> stringResource(R.string.eq_status_degraded_legacy)
        is AutoEqEngineStatus.Standby -> if (status.otherOutput) {
            stringResource(R.string.eq_status_standby_other_output)
        } else {
            stringResource(R.string.eq_standby)
        }
        AutoEqEngineStatus.WaitingForPlayer -> stringResource(R.string.eq_status_waiting_player)
        AutoEqEngineStatus.YieldedForCall -> stringResource(R.string.eq_status_yielded_call)
        AutoEqEngineStatus.Bypassed -> stringResource(R.string.eq_bypassed)
        AutoEqEngineStatus.Disabled -> stringResource(R.string.eq_status_disabled)
        is AutoEqEngineStatus.EngineFailed -> stringResource(R.string.eq_status_failed)
    }

    val statusColor = when (status) {
        AutoEqEngineStatus.Active127Band -> if (eqSlice.isEffectivelyActive) scheme.primary else scheme.onSurfaceVariant
        AutoEqEngineStatus.DegradedLegacyFallback -> scheme.tertiary
        is AutoEqEngineStatus.EngineFailed -> scheme.error
        AutoEqEngineStatus.WaitingForPlayer -> scheme.secondary
        is AutoEqEngineStatus.Standby,
        AutoEqEngineStatus.YieldedForCall,
        AutoEqEngineStatus.Bypassed,
        AutoEqEngineStatus.Disabled,
        -> scheme.onSurfaceVariant
    }

    val badgeLabel = when {
        status is AutoEqEngineStatus.EngineFailed -> stringResource(R.string.eq_badge_error)
        status is AutoEqEngineStatus.DegradedLegacyFallback && eqSlice.isEffectivelyActive ->
            stringResource(R.string.eq_badge_degraded)
        status is AutoEqEngineStatus.Active127Band && eqSlice.isEffectivelyActive ->
            stringResource(R.string.eq_active)
        status is AutoEqEngineStatus.WaitingForPlayer -> stringResource(R.string.eq_badge_waiting)
        status is AutoEqEngineStatus.Standby -> stringResource(R.string.eq_standby)
        status is AutoEqEngineStatus.YieldedForCall -> stringResource(R.string.eq_status_yielded_call)
        status is AutoEqEngineStatus.Disabled -> stringResource(R.string.eq_status_disabled)
        else -> stringResource(R.string.eq_bypassed)
    }

    val badgeContainerColor = when {
        status is AutoEqEngineStatus.EngineFailed -> scheme.errorContainer
        status is AutoEqEngineStatus.DegradedLegacyFallback && eqSlice.isEffectivelyActive -> scheme.tertiaryContainer
        status is AutoEqEngineStatus.Active127Band && eqSlice.isEffectivelyActive -> scheme.primaryContainer
        status is AutoEqEngineStatus.WaitingForPlayer -> scheme.secondaryContainer
        else -> scheme.surfaceContainerHighest
    }

    val badgeContentColor = when {
        status is AutoEqEngineStatus.EngineFailed -> scheme.onErrorContainer
        status is AutoEqEngineStatus.DegradedLegacyFallback && eqSlice.isEffectivelyActive -> scheme.onTertiaryContainer
        status is AutoEqEngineStatus.Active127Band && eqSlice.isEffectivelyActive -> scheme.onPrimaryContainer
        status is AutoEqEngineStatus.WaitingForPlayer -> scheme.onSecondaryContainer
        else -> scheme.onSurfaceVariant
    }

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
                        text = headerTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (isProMode) {
                            Text(
                                text = "${stringResource(R.string.eq_preamp)} ${String.format(Locale.US, "%.1f", eqSlice.projectedPreampDb)} dB",
                                style = MaterialTheme.typography.bodySmall.withTabularFigures(),
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = statusColor,
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = badgeContainerColor,
                    modifier = Modifier.clip(CircleShape).clickable { onToggleBypass() },
                ) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeContentColor,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                }
            }

            EqInlineStatusBanner(
                status = status,
                engineMode = eqSlice.engineMode,
                onRetryEngine = onRetryEngine,
                onSwitchToGlobal = onSwitchToGlobal,
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) 142.dp else 192.dp)
                    .clip(ContinuousRoundedCornerShape(20.dp))
                    .background(scheme.surfaceContainer)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            ) {
                FrCurveCanvas(
                    bands = eqSlice.activeProfile.bands,
                    intensityPercent = eqSlice.intensityPercent,
                    preampDb = eqSlice.projectedPreampDb,
                    tilt = eqSlice.tilt,
                    rawResponsePointsDb = eqSlice.activeProfile.rawResponsePointsDb,
                    targetResponsePointsDb = eqSlice.activeProfile.targetResponsePointsDb,
                    showRaw = effectiveShowRaw,
                    showTarget = effectiveShowTarget,
                    showDelta = effectiveShowDelta,
                    showResult = effectiveShowResult,
                    showNodes = isProMode,
                    compact = compact,
                    selectedBandIndex = if (isProMode) selectedBandIndex else null,
                    onSelectBand = if (isProMode) onSelectBand else null,
                    onDragStart = if (isProMode) onDragStart else null,
                    onDragEnd = if (isProMode) onDragEnd else null,
                    onDragBand = if (isProMode) onDragBand else null,
                    active = isProcessing,
                )
            }

            if (isProMode) {
                // Color-coded curve overlay legend chips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LayerChip(
                        label = stringResource(R.string.eq_layer_raw),
                        swatchColor = curveColors.raw,
                        selected = showRaw,
                        onClick = { showRaw = !showRaw },
                        available = hasRaw,
                    )
                    LayerChip(
                        label = stringResource(R.string.eq_layer_target),
                        swatchColor = curveColors.target,
                        selected = showTarget,
                        onClick = { showTarget = !showTarget },
                        available = eqSlice.activeProfile.targetResponsePointsDb.isNotEmpty(),
                    )
                    LayerChip(
                        label = stringResource(R.string.eq_layer_delta),
                        swatchColor = curveColors.delta,
                        selected = showDelta,
                        onClick = { showDelta = !showDelta },
                        available = true,
                    )
                    LayerChip(
                        label = stringResource(R.string.eq_layer_result),
                        swatchColor = curveColors.result,
                        selected = showResult,
                        onClick = { showResult = !showResult },
                        available = hasRaw,
                    )
                }
            }

            LogFrequencyAxisLabels(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
            )
        }
    }
}

@Composable
private fun LogFrequencyAxisLabels(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Layout(
        modifier = modifier,
        content = {
            EQ_FREQ_TICKS.forEach { (_, label) ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.withTabularFigures(),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        val width = constraints.maxWidth
        val height = placeables.maxOfOrNull { it.height } ?: 0
        layout(width, height) {
            placeables.forEachIndexed { idx, placeable ->
                val freq = EQ_FREQ_TICKS[idx].first
                val x = when (idx) {
                    0 -> 0
                    placeables.lastIndex -> (width - placeable.width).coerceAtLeast(0)
                    else -> {
                        val center = freqToLogFraction(freq) * width
                        (center - placeable.width / 2f)
                            .roundToInt()
                            .coerceIn(0, (width - placeable.width).coerceAtLeast(0))
                    }
                }
                placeable.placeRelative(x = x, y = 0)
            }
        }
    }
}

@Composable
private fun EqInlineStatusBanner(
    status: AutoEqEngineStatus,
    engineMode: EqEngineMode,
    onRetryEngine: () -> Unit,
    onSwitchToGlobal: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    when (status) {
        is AutoEqEngineStatus.EngineFailed -> {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = ContinuousRoundedCornerShape(16.dp),
                color = scheme.errorContainer,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.eq_banner_failed),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onErrorContainer,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalButton(
                            onClick = onRetryEngine,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = scheme.error,
                                contentColor = scheme.onError,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.eq_action_retry_engine),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                        if (engineMode == EqEngineMode.SESSION) {
                            TextButton(
                                onClick = onSwitchToGlobal,
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = scheme.onErrorContainer,
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.eq_action_switch_global),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                    }
                }
            }
        }
        AutoEqEngineStatus.DegradedLegacyFallback -> {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = ContinuousRoundedCornerShape(16.dp),
                color = scheme.tertiaryContainer,
            ) {
                Text(
                    text = stringResource(R.string.eq_banner_degraded_legacy),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onTertiaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }
        AutoEqEngineStatus.WaitingForPlayer -> {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = ContinuousRoundedCornerShape(16.dp),
                color = scheme.secondaryContainer,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.eq_banner_waiting_player),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onSwitchToGlobal,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = scheme.onSecondaryContainer,
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.eq_action_switch_global),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
        else -> Unit
    }
}

@Composable
private fun LayerChip(
    label: String,
    swatchColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
    available: Boolean,
) {
    if (!available) return
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh,
        modifier = Modifier.clip(CircleShape).clickable { onClick() },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (selected) swatchColor else swatchColor.copy(alpha = 0.45f)),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TargetCurveCarousel(
    isProMode: Boolean,
    onManageCustom: (AutoEqProfile) -> Unit,
) {
    val modelKey = rememberPodsSlice(PodsUiState::toEqModelKey)
    val curveSlice = rememberAutoEqSlice(AutoEqUiState::toTargetCurveSlice)
    val profiles = remember(modelKey, curveSlice.customProfiles) {
        BuiltInEqCatalog.forModel(modelKey) + curveSlice.customProfiles
    }
    val haptic = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(stringResource(R.string.eq_target_curve))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 2.dp),
        ) {
            items(profiles, key = { it.id }) { profile ->
                val selected = profile.id == curveSlice.activeProfileId
                val chipLabel = when {
                    !profile.isBuiltIn -> profile.name
                    isProMode -> profile.targetCurve.localizedDisplayName()
                    else -> localizedSimpleTargetName(profile.targetCurve)
                }
                val contentColor = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant
                Surface(
                    shape = CircleShape,
                    color = if (selected) scheme.primaryContainer else scheme.surfaceContainer,
                    modifier = Modifier.clip(CircleShape).clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        PodsRepository.selectProfile(profile)
                    },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(
                            start = 16.dp,
                            end = if (profile.isBuiltIn) 16.dp else 10.dp,
                            top = 10.dp,
                            bottom = 10.dp,
                        ),
                    ) {
                        Text(
                            text = chipLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = contentColor,
                        )
                        if (!profile.isBuiltIn) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .clickable { onManageCustom(profile) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = YoinSymbols.Edit,
                                    contentDescription = stringResource(R.string.eq_edit_preset),
                                    tint = contentColor,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SimpleToneCard(
    onCoalescedTiltChange: () -> Unit,
    onTiltGestureFinished: () -> Unit,
) {
    val tiltSlice = rememberAutoEqSlice(AutoEqUiState::toPersonalTiltSlice)
    val scheme = MaterialTheme.colorScheme
    val tilt = tiltSlice.tilt
    val warmth = if (kotlin.math.abs(tilt.spectralTiltDbPerOct) < 0.005f) 0f else -tilt.spectralTiltDbPerOct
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
                text = stringResource(R.string.eq_tone_section),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.eq_tone_bass), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    Text(
                        String.format(Locale.US, "%+.1f dB", tilt.bassShelfDb),
                        style = MaterialTheme.typography.bodyMedium.withTabularFigures(),
                        fontWeight = FontWeight.Medium,
                        color = scheme.primary,
                    )
                }
                Slider(
                    value = tilt.bassShelfDb,
                    onValueChange = { v ->
                        PodsRepository.autoEq.updateTilt(persistNow = false) { it.copy(bassShelfDb = v) }
                        onCoalescedTiltChange()
                    },
                    onValueChangeFinished = onTiltGestureFinished,
                    valueRange = -6f..6f,
                    colors = SliderDefaults.colors(inactiveTrackColor = scheme.surfaceContainerHighest),
                )
            }
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.eq_tone_warmth), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    Text(
                        String.format(Locale.US, "%+.1f", warmth),
                        style = MaterialTheme.typography.bodyMedium.withTabularFigures(),
                        fontWeight = FontWeight.Medium,
                        color = scheme.primary,
                    )
                }
                Slider(
                    value = warmth,
                    onValueChange = { v ->
                        PodsRepository.autoEq.updateTilt(persistNow = false) { it.copy(spectralTiltDbPerOct = -v) }
                        onCoalescedTiltChange()
                    },
                    onValueChangeFinished = onTiltGestureFinished,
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
private fun PersonalTiltCard(
    onCoalescedTiltChange: () -> Unit,
    onTiltGestureFinished: () -> Unit,
) {
    val tiltSlice = rememberAutoEqSlice(AutoEqUiState::toPersonalTiltSlice)
    val scheme = MaterialTheme.colorScheme
    val tilt = tiltSlice.tilt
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
                    Text(String.format(Locale.US, "%+.1f dB", tilt.bassShelfDb), style = MaterialTheme.typography.bodyMedium.withTabularFigures(), fontWeight = FontWeight.Medium, color = scheme.primary)
                }
                Slider(
                    value = tilt.bassShelfDb,
                    onValueChange = { v ->
                        PodsRepository.autoEq.updateTilt(persistNow = false) { it.copy(bassShelfDb = v) }
                        onCoalescedTiltChange()
                    },
                    onValueChangeFinished = onTiltGestureFinished,
                    valueRange = -6f..6f,
                    colors = SliderDefaults.colors(inactiveTrackColor = scheme.surfaceContainerHighest),
                )
            }
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.eq_spectral_tilt), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    Text(String.format(Locale.US, "%+.2f dB/oct", tilt.spectralTiltDbPerOct), style = MaterialTheme.typography.bodyMedium.withTabularFigures(), fontWeight = FontWeight.Medium, color = scheme.primary)
                }
                Slider(
                    value = tilt.spectralTiltDbPerOct,
                    onValueChange = { v ->
                        PodsRepository.autoEq.updateTilt(persistNow = false) { it.copy(spectralTiltDbPerOct = v) }
                        onCoalescedTiltChange()
                    },
                    onValueChangeFinished = onTiltGestureFinished,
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
private fun IntensityAndEngineCard(
    isProMode: Boolean = true,
) {
    val slice = rememberAutoEqSlice(AutoEqUiState::toIntensityAndEngineSlice)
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
                        text = "${slice.intensityPercent}%",
                        style = MaterialTheme.typography.titleSmall.withTabularFigures(),
                        color = scheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Slider(
                    value = slice.intensityPercent.toFloat(),
                    onValueChange = {
                        val v = it.toInt()
                        if (v != slice.intensityPercent) {
                            PodsRepository.autoEq.setIntensityPercent(v)
                        }
                    },
                    onValueChangeFinished = {
                        AppSettings.set(
                            AppSettings.autoEqIntensityPercent,
                            PodsRepository.autoEq.state.value.intensityPercent,
                        )
                    },
                    valueRange = 0f..150f,
                )
            }

            if (isProMode) {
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
                        checked = slice.autoMatch,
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
                        val checked = slice.engineMode == mode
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
}

@Composable
private fun ParametricBandsSection(
    selectedBandIndex: Int?,
    undoBannerAction: EqUndoAction?,
    onUndo: () -> Unit,
    onDismissUndoBanner: () -> Unit,
    onReset: () -> Unit,
    onSelectBand: (Int) -> Unit,
    onOpenImport: () -> Unit,
    onExport: () -> Unit,
    onBandDeleted: () -> Unit,
) {
    val bandsSlice = rememberAutoEqSlice(AutoEqUiState::toParametricBandsSlice)
    val profile = bandsSlice.activeProfile
    val canUndo = bandsSlice.canUndo
    val canReset = bandsSlice.isModifiedCustomProfile
    val haptic = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionLabel(stringResource(R.string.eq_bands_title))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (canUndo) {
                    IconButton(onClick = onUndo) {
                        Icon(
                            imageVector = YoinSymbols.Undo,
                            contentDescription = stringResource(R.string.eq_undo),
                            tint = scheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                if (canReset) {
                    FilledTonalButton(
                        onClick = onReset,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = scheme.secondaryContainer,
                            contentColor = scheme.onSecondaryContainer,
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(YoinSymbols.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.size(4.dp))
                        Text(stringResource(R.string.eq_reset), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(
                onClick = onOpenImport,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = scheme.primaryContainer,
                    contentColor = scheme.onPrimaryContainer,
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.eq_import_apo), style = MaterialTheme.typography.labelMedium)
            }
            FilledTonalButton(
                onClick = onExport,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = scheme.primaryContainer,
                    contentColor = scheme.onPrimaryContainer,
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.eq_export_apo), style = MaterialTheme.typography.labelMedium)
            }
        }

        if (undoBannerAction != null && canUndo) {
            val bannerText = when (undoBannerAction) {
                EqUndoAction.PROFILE_RESET -> stringResource(R.string.eq_profile_reset)
                else -> stringResource(R.string.eq_band_deleted)
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = ContinuousRoundedCornerShape(16.dp),
                color = scheme.secondaryContainer,
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = bannerText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onUndo) {
                        Icon(YoinSymbols.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text(stringResource(R.string.eq_undo), fontWeight = FontWeight.SemiBold)
                    }
                    IconButton(onClick = onDismissUndoBanner) {
                        Icon(
                            imageVector = YoinSymbols.Close,
                            contentDescription = stringResource(R.string.close),
                            tint = scheme.onSecondaryContainer,
                            modifier = Modifier.size(16.dp),
                        )
                    }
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
                                    style = MaterialTheme.typography.titleSmall.withTabularFigures(),
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    text = String.format(Locale.US, "%+.1f dB", band.gainDb),
                                    style = MaterialTheme.typography.bodySmall.withTabularFigures(),
                                    color = scheme.onSurfaceVariant,
                                )
                                Text(
                                    text = String.format(Locale.US, "Q %.2f", band.q),
                                    style = MaterialTheme.typography.bodySmall.withTabularFigures(),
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
                                val custom = PodsRepository.autoEq.createEditableCopy(profile, updated)
                                PodsRepository.autoEq.updateActiveProfileBands(
                                    profile = custom,
                                    recordUndo = true,
                                    action = EqUndoAction.BAND_TOGGLED,
                                )
                            },
                        )
                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                val updated = profile.bands.filterIndexed { i, _ -> i != idx }
                                val custom = PodsRepository.autoEq.createEditableCopy(profile, updated)
                                PodsRepository.autoEq.updateActiveProfileBands(
                                    profile = custom,
                                    recordUndo = true,
                                    action = EqUndoAction.BAND_DELETED,
                                )
                                onBandDeleted()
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
                val custom = PodsRepository.autoEq.createEditableCopy(profile, newBands)
                PodsRepository.autoEq.updateActiveProfileBands(
                    profile = custom,
                    recordUndo = true,
                    action = EqUndoAction.BAND_ADDED,
                )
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
    val hwSlice = rememberPodsSlice(PodsUiState::toHardwareEqSlice)
    val scope = rememberCoroutineScope()
    var localHw by remember { mutableStateOf(hwSlice.hardwareEq) }
    var isDraggingHw by remember { mutableStateOf(false) }
    LaunchedEffect(hwSlice.hardwareEq) {
        if (!isDraggingHw) {
            localHw = hwSlice.hardwareEq
        }
    }
    val hwCoalescer = remember(scope) {
        SliderWriteCoalescer<HardwareCustomEq>(scope = scope) { eq ->
            PodsRepository.updateHardwareEq(eq)
        }
    }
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
                    checked = localHw.enabled,
                    onCheckedChange = { enabled ->
                        val updated = localHw.copy(enabled = enabled)
                        localHw = updated
                        hwCoalescer.commitNow(updated)
                    },
                )
            }
            LabeledSlider(
                label = stringResource(R.string.eq_hardware_low),
                value = localHw.low,
                onValueChange = { v ->
                    isDraggingHw = true
                    val updated = localHw.copy(low = v)
                    localHw = updated
                    hwCoalescer.onValueChanged(updated)
                },
                onValueChangeFinished = {
                    isDraggingHw = false
                    hwCoalescer.onValueChangeFinished(localHw)
                },
            )
            LabeledSlider(
                label = stringResource(R.string.eq_hardware_mid),
                value = localHw.mid,
                onValueChange = { v ->
                    isDraggingHw = true
                    val updated = localHw.copy(mid = v)
                    localHw = updated
                    hwCoalescer.onValueChanged(updated)
                },
                onValueChangeFinished = {
                    isDraggingHw = false
                    hwCoalescer.onValueChangeFinished(localHw)
                },
            )
            LabeledSlider(
                label = stringResource(R.string.eq_hardware_high),
                value = localHw.high,
                onValueChange = { v ->
                    isDraggingHw = true
                    val updated = localHw.copy(high = v)
                    localHw = updated
                    hwCoalescer.onValueChanged(updated)
                },
                onValueChangeFinished = {
                    isDraggingHw = false
                    hwCoalescer.onValueChangeFinished(localHw)
                },
            )
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Int,
    onValueChange: (Int) -> Unit,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("$value", style = MaterialTheme.typography.bodySmall.withTabularFigures(), fontWeight = FontWeight.Medium)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.toInt()) },
            onValueChangeFinished = onValueChangeFinished,
            valueRange = 0f..100f,
        )
    }
}

@Composable
private fun CustomPresetSheet(
    profile: AutoEqProfile,
    renamedLabel: String,
    deletedLabel: String,
    sheetState: androidx.compose.material3.SheetState,
    onDismiss: () -> Unit,
    onRename: (String) -> Boolean,
    onDelete: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var presetName by remember(profile.id) { mutableStateOf(profile.name) }
    var nameError by remember(profile.id) { mutableStateOf(false) }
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
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.eq_manage_preset),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            OutlinedTextField(
                value = presetName,
                onValueChange = {
                    presetName = it.take(48)
                    nameError = false
                },
                label = { Text(stringResource(R.string.eq_preset_name_label)) },
                isError = nameError,
                supportingText = if (nameError) {
                    { Text(stringResource(R.string.eq_preset_name_empty)) }
                } else {
                    null
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    enabled = !finisher.finishing,
                    colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
                    onClick = {
                        onDelete()
                        finisher.finish("delete", deletedLabel)
                    },
                ) {
                    Icon(
                        imageVector = YoinSymbols.Delete,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.size(6.dp))
                    com.podspaw.ui.components.SheetButtonLabel(
                        text = stringResource(R.string.eq_delete),
                        done = finisher.doneLabel("delete"),
                    )
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    enabled = !finisher.finishing,
                    onClick = { finisher.close() },
                ) { Text(stringResource(R.string.eq_cancel)) }
                FilledTonalButton(
                    enabled = !finisher.finishing,
                    onClick = {
                        if (presetName.isBlank()) {
                            nameError = true
                            return@FilledTonalButton
                        }
                        if (onRename(presetName)) {
                            finisher.finish("rename", renamedLabel)
                        } else {
                            nameError = true
                        }
                    },
                ) {
                    com.podspaw.ui.components.SheetButtonLabel(
                        text = stringResource(R.string.controls_save),
                        done = finisher.doneLabel("rename"),
                    )
                }
            }
        }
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
    var freqNorm by remember(band) { mutableFloatStateOf(freqToLogSlider(band.freqHz)) }
    val freqHz = logSliderToFreq(freqNorm)
    var gain by remember(band) { mutableFloatStateOf(band.gainDb.toFloat()) }
    var q by remember(band) { mutableFloatStateOf(band.q.toFloat()) }
    var typeIdx by remember(band) { mutableIntStateOf(FilterType.entries.indexOf(band.type).coerceAtLeast(0)) }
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
                text = "${freqHz.roundToInt()} Hz",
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
                            text = ft.localizedLabel(),
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            Text(
                text = "${stringResource(R.string.eq_band_freq)} ${freqHz.roundToInt()} Hz",
                style = MaterialTheme.typography.labelMedium.withTabularFigures(),
            )
            Slider(value = freqNorm, onValueChange = { freqNorm = it }, valueRange = 0f..1f)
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
                                freqHz = freqHz,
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
