package com.podspaw.feature.eq

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gpo.yoin.symbols.YoinSymbols
import com.podspaw.R
import com.podspaw.audio.engine.AutoEqEngineStatus
import com.podspaw.audio.engine.AutoEqUiState
import com.podspaw.audio.engine.EqComparison
import com.podspaw.audio.engine.EqEngineMode
import com.podspaw.audio.engine.EqUndoAction
import com.podspaw.audio.engine.TemporaryEq
import com.podspaw.audio.eq.AutoEqParser
import com.podspaw.audio.eq.AutoEqProfile
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.BuiltInProfileOverride
import com.podspaw.audio.eq.FilterType
import com.podspaw.audio.eq.factoryReference
import com.podspaw.audio.eq.PeqBand
import com.podspaw.audio.eq.PersonalTiltConfig
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.ui.components.HardwareSliderScope
import com.podspaw.protocol.HardwareCustomEq
import com.podspaw.protocol.ListeningMode
import com.podspaw.ui.components.CalmSectionLabel
import com.podspaw.ui.components.GroupedActionRow
import com.podspaw.ui.components.GroupedRowGap
import com.podspaw.ui.components.GroupedSegmentedRow
import com.podspaw.ui.components.GroupedSliderRow
import com.podspaw.ui.components.GroupedSwitchRow
import com.podspaw.ui.components.LocalBottomBarInset
import com.podspaw.ui.components.PodsModalBottomSheet
import com.podspaw.ui.components.WidthClass
import com.podspaw.ui.components.groupedRowShape
import com.podspaw.ui.components.isShortWindow
import com.podspaw.ui.components.readingWidth
import com.podspaw.ui.components.rememberSheetFinisher
import com.podspaw.ui.components.rememberToast
import com.podspaw.ui.components.seam.seamGraphic
import com.podspaw.ui.components.seam.seamText
import com.podspaw.ui.components.seam.seamViewport
import com.podspaw.ui.components.sheetBottomPadding
import com.podspaw.ui.components.widthClass
import com.podspaw.ui.shell.LocalPreviewAutoEqProMode
import com.podspaw.ui.shell.LocalPreviewPodsState
import com.podspaw.ui.shell.rememberAutoEqSlice
import com.podspaw.ui.shell.rememberPodsSlice
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.LocalPageBackdrop
import com.podspaw.ui.theme.YoinMotion
import com.podspaw.ui.theme.cardBorderColor
import com.podspaw.ui.theme.cardContainerColor
import com.podspaw.ui.theme.localizedDisplayName
import com.podspaw.ui.theme.localizedFriendlyName
import com.podspaw.ui.theme.localizedLabel
import com.podspaw.ui.theme.localizedModelLabel
import com.podspaw.ui.theme.localizedSimpleName
import com.podspaw.ui.theme.nestedControlContainerColor
import com.podspaw.ui.theme.podsIsDark
import com.podspaw.ui.theme.rememberRichHaptics
import com.podspaw.ui.theme.withTabularFigures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

private val EQ_FREQ_TICKS = listOf(
    20.0 to "20 Hz",
    100.0 to "100",
    500.0 to "500",
    2000.0 to "2k",
    8000.0 to "8k",
    20000.0 to "20k",
)

private const val EQ_UNDO_BANNER_AUTO_DISMISS_MS = 3_000L

@Immutable
internal data class EqHeroSlice(
    val enabled: Boolean,
    val bypassed: Boolean,
    val isEffectivelyActive: Boolean,
    val autoMatchOnHold: Boolean,
    val manualForConnection: Boolean,
    val referenceMatchesDevice: Boolean,
    val canCompareOriginal: Boolean,
    val comparison: EqComparison?,
    val comparisonPreampDb: Double?,
    val isModified: Boolean,
    val activeBandCount: Int,
    val projectedSampleRateHz: Int,
    val projectedStrictPreampDb: Double,
    val usingSmartHeadroom: Boolean,
    val engineStatus: AutoEqEngineStatus,
    val engineMode: EqEngineMode,
    val activeProfile: AutoEqProfile,
    val intensityPercent: Int,
    val projectedPreampDb: Double,
    val projectedLoudnessDeltaDb: Double,
    val tilt: PersonalTiltConfig,
)

@Immutable
internal data class TargetCurveSlice(
    val activeProfile: AutoEqProfile,
    val autoMatchOnHold: Boolean,
    val builtInOverrides: Map<String, BuiltInProfileOverride>,
    val customProfiles: List<AutoEqProfile>,
)

@Immutable
internal data class PersonalTiltSlice(
    val bassShelfDb: Float,
    val presenceGainDb: Float,
    val spectralTiltDbPerOct: Float,
    val trebleSmoothAbove8kHz: Boolean,
)

@Immutable
internal data class IntensityAndEngineSlice(
    val intensityPercent: Int,
    val autoMatch: Boolean,
    val smartHeadroom: Boolean,
    val loudnessMatchedBypass: Boolean,
    val engineMode: EqEngineMode,
)

@Immutable
internal data class ParametricBandsSlice(
    val activeProfile: AutoEqProfile,
    val canUndo: Boolean,
    val isActiveBuiltInModified: Boolean,
)

@Immutable
internal data class HardwareEqSlice(
    val hardwareEq: HardwareCustomEq,
    val isConnected: Boolean = true,
)

internal fun PodsUiState.toEqModelKey(): String = model.eqModelKey

internal fun PodsUiState.hasReportedEqAnc(): Boolean =
    listeningSync.modeKnown && listeningSync.pendingMode == null && listeningSync.modeIssue == null &&
        listeningMode == ListeningMode.ANC

internal fun AutoEqUiState.toEqHeroSlice(): EqHeroSlice = EqHeroSlice(
    enabled = enabled,
    bypassed = bypassed,
    isEffectivelyActive = isEffectivelyActive,
    autoMatchOnHold = autoMatchOnHold,
    manualForConnection = autoMatch && manualForConnection,
    referenceMatchesDevice = activeProfile.modelKey == matchedModelKey,
    canCompareOriginal = canCompareOriginal,
    comparison = comparison,
    comparisonPreampDb = comparisonPreampDb(),
    isModified = isActiveBuiltInModified,
    activeBandCount = activeBandCount,
    projectedSampleRateHz = projectedSampleRateHz,
    projectedStrictPreampDb = projectedStrictPreampDb,
    usingSmartHeadroom = usingSmartHeadroom,
    engineStatus = engineStatus,
    engineMode = engineMode,
    activeProfile = activeProfile,
    intensityPercent = intensityPercent,
    projectedPreampDb = projectedPreampDb,
    projectedLoudnessDeltaDb = projectedLoudnessDeltaDb,
    tilt = tilt,
)

internal fun AutoEqUiState.toTargetCurveSlice(): TargetCurveSlice = TargetCurveSlice(
    activeProfile = activeProfile,
    autoMatchOnHold = autoMatchOnHold,
    builtInOverrides = builtInOverrides,
    customProfiles = customProfiles,
)

internal fun AutoEqUiState.toPersonalTiltSlice(): PersonalTiltSlice = PersonalTiltSlice(
    bassShelfDb = tilt.bassShelfDb,
    presenceGainDb = tilt.presenceGainDb,
    spectralTiltDbPerOct = tilt.spectralTiltDbPerOct,
    trebleSmoothAbove8kHz = tilt.trebleSmoothAbove8kHz,
)

internal fun AutoEqUiState.toIntensityAndEngineSlice(): IntensityAndEngineSlice = IntensityAndEngineSlice(
    intensityPercent = intensityPercent,
    autoMatch = autoMatch,
    smartHeadroom = tilt.smartHeadroom,
    loudnessMatchedBypass = tilt.loudnessMatchedBypass,
    engineMode = engineMode,
)

internal fun AutoEqUiState.toParametricBandsSlice(): ParametricBandsSlice = ParametricBandsSlice(
    activeProfile = activeProfile,
    canUndo = canUndo,
    isActiveBuiltInModified = isActiveBuiltInModified,
)

internal fun PodsUiState.toHardwareEqSlice(): HardwareEqSlice = HardwareEqSlice(
    hardwareEq = hardwareEq,
    isConnected = isConnected,
)

@Composable
fun AutoEqScreen() {
    val persistedProMode by AppSettings.autoEqProMode.state.collectAsState()
    val isProMode = LocalPreviewAutoEqProMode.current ?: persistedProMode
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
    var undoBannerToken by remember { mutableIntStateOf(0) }
    val activeProfileId = rememberAutoEqSlice { it.activeProfile.id }

    LaunchedEffect(undoBannerAction, undoBannerToken) {
        if (undoBannerAction != null) {
            delay(EQ_UNDO_BANNER_AUTO_DISMISS_MS)
            undoBannerAction = null
        }
    }

    LaunchedEffect(activeProfileId) {
        undoBannerAction = null
    }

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

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, previewOverride != null) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) PodsRepository.autoEq.setComparison(null)
        }
        if (previewOverride == null) lifecycle.addObserver(observer)
        onDispose {
            if (previewOverride == null) {
                lifecycle.removeObserver(observer)
                PodsRepository.autoEq.setComparison(null)
            }
            flushCoalescedPersist()
        }
    }
    LaunchedEffect(isProMode) {
        if (previewOverride == null && !isProMode &&
            PodsRepository.autoEq.state.value.comparison == EqComparison.PREAMP_ONLY
        ) PodsRepository.autoEq.setComparison(null)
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
            AppSettings.set(AppSettings.autoEqEnabled, true)
            AppSettings.set(AppSettings.autoEqBypassed, false)
        } else {
            PodsRepository.autoEq.toggleBypass()
            AppSettings.set(AppSettings.autoEqBypassed, PodsRepository.autoEq.state.value.bypassed)
        }
    }

    val setProMode: (Boolean) -> Unit = { pro ->
        if (isProMode != pro) {
            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
            AppSettings.set(AppSettings.autoEqProMode, pro)
            if (!pro) {
                selectedBandIndex = null
                undoBannerAction = null
            }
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
        if (PodsRepository.autoEq.restoreActiveBuiltInToFactory()) {
            selectedBandIndex = null
            undoBannerAction = EqUndoAction.PROFILE_RESET
            undoBannerToken++
            PodsRepository.notifySettingsChanged()
        }
    }

    val onDragBand: (Int, Double, Double) -> Unit = { idx, newFreq, newGain ->
        val liveActive = PodsRepository.autoEq.state.value.activeProfile
        if (idx in liveActive.bands.indices) {
            val updated = liveActive.bands.mapIndexed { i, b ->
                if (i == idx) b.copy(freqHz = newFreq, gainDb = newGain) else b
            }
            val editable = PodsRepository.autoEq.withUpdatedBands(liveActive, updated)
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

    val customProfilePrefix = stringResource(R.string.eq_custom_profile_prefix)

    val onAddBlankProfile: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        val currentModel = (previewOverride ?: PodsRepository.state.value).model
        val blank = PodsRepository.autoEq.createBlankCustomProfile(
            modelKey = currentModel.eqModelKey,
            modelDisplayName = currentModel.shortName,
            baseName = customProfilePrefix,
        )
        selectedBandIndex = null
        undoBannerAction = null
        PodsRepository.autoEq.addCustomProfile(blank)
        PodsRepository.notifySettingsChanged()
    }

    val onManageCustom: (AutoEqProfile) -> Unit = { profile ->
        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        managingCustomProfile = profile
    }

    val onExportApo: () -> Unit = {
        val currentEq = PodsRepository.autoEq.state.value
        persistScope.launch {
            val text = withContext(Dispatchers.Default) {
                AutoEqParser.export(
                    profile = currentEq.activeProfile,
                    preampDb = currentEq.projectedPreampDb,
                    tilt = currentEq.tilt,
                    intensityPercent = currentEq.intensityPercent,
                    sampleRateHz = currentEq.projectedSampleRateHz,
                )
            }
            val cm = context.getSystemService(ClipboardManager::class.java) ?: return@launch
            cm.setPrimaryClip(ClipData.newPlainText("PodsPaw Auto-EQ", text))
            richHaptics.liftOff()
            toast(copiedLabel)
        }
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
                        .seamViewport(leftListState),
                    contentPadding = PaddingValues(top = 0.dp, bottom = bottomInset + 24.dp),
                    verticalArrangement = Arrangement.spacedBy(if (shortWindow) 12.dp else 18.dp),
                ) {
                    item(
                        key = "hero",
                    ) {
                        EqHeroCard(
                            isProMode = isProMode,
                            compact = shortWindow,
                            selectedBandIndex = selectedBandIndex,
                            onSelectBand = { selectedBandIndex = it },
                            onDragStart = {
                                undoBannerAction = null
                                PodsRepository.autoEq.beginDragEdit()
                            },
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
                                onAddProfile = onAddBlankProfile,
                                onManageCustom = onManageCustom,
                                modifier = Modifier.animateItem(
                                    fadeInSpec = YoinMotion.fastEffectsSpec(),
                                    placementSpec = YoinMotion.defaultSpatialSpec(),
                                    fadeOutSpec = YoinMotion.fastEffectsSpec(),
                                ),
                            )
                        }
                        item(key = "personal_tilt") {
                            PersonalTiltCard(
                                isProMode = true,
                                onCoalescedTiltChange = scheduleCoalescedPersist,
                                onTiltGestureFinished = flushCoalescedPersist,
                                modifier = Modifier.animateItem(
                                    fadeInSpec = YoinMotion.fastEffectsSpec(),
                                    placementSpec = YoinMotion.defaultSpatialSpec(),
                                    fadeOutSpec = YoinMotion.fastEffectsSpec(),
                                ),
                            )
                        }
                        item(key = "intensity_engine") {
                            IntensityAndEngineCard(
                                isProMode = true,
                                modifier = Modifier.animateItem(
                                    fadeInSpec = YoinMotion.fastEffectsSpec(),
                                    placementSpec = YoinMotion.defaultSpatialSpec(),
                                    fadeOutSpec = YoinMotion.fastEffectsSpec(),
                                ),
                            )
                        }
                    }
                }
                LazyColumn(
                    state = rightListState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .seamViewport(rightListState),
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
                                onClearUndoBanner = { undoBannerAction = null },
                                onReset = performReset,
                                onSelectBand = { selectedBandIndex = it },
                                onOpenImport = {
                                    importErrorRes = null
                                    showImportSheet = true
                                },
                                onExport = onExportApo,
                                onBandDeleted = {
                                    undoBannerAction = EqUndoAction.BAND_DELETED
                                    undoBannerToken++
                                    selectedBandIndex = null
                                },
                                modifier = Modifier.animateItem(
                                    fadeInSpec = YoinMotion.fastEffectsSpec(),
                                    placementSpec = YoinMotion.defaultSpatialSpec(),
                                    fadeOutSpec = YoinMotion.fastEffectsSpec(),
                                ),
                            )
                        }
                        item(key = "hardware_eq") {
                            HardwareEqCard(
                                modifier = Modifier.animateItem(
                                    fadeInSpec = YoinMotion.fastEffectsSpec(),
                                    placementSpec = YoinMotion.defaultSpatialSpec(),
                                    fadeOutSpec = YoinMotion.fastEffectsSpec(),
                                ),
                            )
                        }
                    } else {
                        item(key = "target_curve") {
                            TargetCurveCarousel(
                                isProMode = false,
                                onAddProfile = onAddBlankProfile,
                                onManageCustom = onManageCustom,
                                modifier = Modifier.animateItem(
                                    fadeInSpec = YoinMotion.fastEffectsSpec(),
                                    placementSpec = YoinMotion.defaultSpatialSpec(),
                                    fadeOutSpec = YoinMotion.fastEffectsSpec(),
                                ),
                            )
                        }
                        item(key = "personal_tilt") {
                            PersonalTiltCard(
                                isProMode = false,
                                onCoalescedTiltChange = scheduleCoalescedPersist,
                                onTiltGestureFinished = flushCoalescedPersist,
                                modifier = Modifier.animateItem(
                                    fadeInSpec = YoinMotion.fastEffectsSpec(),
                                    placementSpec = YoinMotion.defaultSpatialSpec(),
                                    fadeOutSpec = YoinMotion.fastEffectsSpec(),
                                ),
                            )
                        }
                        item(key = "intensity_engine") {
                            IntensityAndEngineCard(
                                isProMode = false,
                                modifier = Modifier.animateItem(
                                    fadeInSpec = YoinMotion.fastEffectsSpec(),
                                    placementSpec = YoinMotion.defaultSpatialSpec(),
                                    fadeOutSpec = YoinMotion.fastEffectsSpec(),
                                ),
                            )
                        }
                    }
                }
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .readingWidth(max = 720.dp)
                .statusBarsPadding(),
        ) {
            AutoEqHeader(
                isProMode = isProMode,
                shortWindow = false,
                onModeChange = setProMode,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp),
            )
            LazyColumn(
                state = singleListState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .seamViewport(singleListState),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomInset + 4.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                item(key = "hero") {
                    EqHeroCard(
                        isProMode = isProMode,
                        compact = false,
                        selectedBandIndex = selectedBandIndex,
                        onSelectBand = { selectedBandIndex = it },
                        onDragStart = {
                            undoBannerAction = null
                            PodsRepository.autoEq.beginDragEdit()
                        },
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
                        onAddProfile = onAddBlankProfile,
                        onManageCustom = onManageCustom,
                    )
                }
                item(key = "personal_tilt") {
                    PersonalTiltCard(
                        isProMode = isProMode,
                        onCoalescedTiltChange = scheduleCoalescedPersist,
                        onTiltGestureFinished = flushCoalescedPersist,
                    )
                }
                item(key = "intensity_engine") {
                    IntensityAndEngineCard(
                        isProMode = isProMode,
                    )
                }
                item(key = "pro_extra") {
                    AnimatedVisibility(
                        visible = isProMode,
                        enter = expandVertically(
                            animationSpec = YoinMotion.smoothSpatialNoBounceSpec(),
                            expandFrom = Alignment.Top,
                        ) + fadeIn(YoinMotion.defaultEffectsSpec()),
                        exit = shrinkVertically(
                            animationSpec = YoinMotion.smoothSpatialNoBounceSpec(),
                            shrinkTowards = Alignment.Top,
                        ) + fadeOut(YoinMotion.fastEffectsSpec()),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            ParametricBandsSection(
                                selectedBandIndex = selectedBandIndex,
                                undoBannerAction = undoBannerAction,
                                onUndo = performUndo,
                                onDismissUndoBanner = { undoBannerAction = null },
                                onClearUndoBanner = { undoBannerAction = null },
                                onReset = performReset,
                                onSelectBand = { selectedBandIndex = it },
                                onOpenImport = {
                                    importErrorRes = null
                                    showImportSheet = true
                                },
                                onExport = onExportApo,
                                onBandDeleted = {
                                    undoBannerAction = EqUndoAction.BAND_DELETED
                                    undoBannerToken++
                                    selectedBandIndex = null
                                },
                            )
                            HardwareEqCard()
                        }
                    }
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
        PodsModalBottomSheet(
            onDismissRequest = {
                showImportSheet = false
                importErrorRes = null
            },
            sheetState = sheetState,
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
                                PodsRepository.notifySettingsChanged()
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
                PodsRepository.autoEq.renameCustomProfile(managedProfile.id, newName).also { renamed ->
                    if (renamed) PodsRepository.notifySettingsChanged()
                }
            },
            onDelete = {
                selectedBandIndex = null
                PodsRepository.autoEq.deleteCustomProfile(managedProfile.id)
                PodsRepository.notifySettingsChanged()
            },
        )
    }

    val editIdx = selectedBandIndex
    if (editIdx != null) {
        BandEditorSheetHost(
            editIdx = editIdx,
            appliedLabel = appliedLabel,
            onDismiss = { selectedBandIndex = null },
            onBandEdited = { undoBannerAction = null },
        )
    }
}

@Composable
private fun BandEditorSheetHost(
    editIdx: Int,
    appliedLabel: String,
    onDismiss: () -> Unit,
    onBandEdited: () -> Unit,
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
                val edited = PodsRepository.autoEq.withUpdatedBands(liveProfile, updated)
                onBandEdited()
                PodsRepository.autoEq.updateActiveProfileBands(
                    profile = edited,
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
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    val inactiveBg = scheme.cardContainerColor(dark)
    val inactiveBorder = BorderStroke(1.dp, scheme.cardBorderColor(dark))
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val titleStyle = if (shortWindow) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium
        Text(
            text = stringResource(R.string.eq_title),
            style = titleStyle,
            fontWeight = FontWeight.SemiBold,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToggleButton(
                checked = !isProMode,
                onCheckedChange = { if (it) onModeChange(false) },
                shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                border = if (!isProMode) null else inactiveBorder,
                colors = ToggleButtonDefaults.toggleButtonColors(
                    containerColor = inactiveBg,
                    contentColor = scheme.onSurfaceVariant,
                    checkedContainerColor = scheme.primary,
                    checkedContentColor = scheme.onPrimary,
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
                border = if (isProMode) null else inactiveBorder,
                colors = ToggleButtonDefaults.toggleButtonColors(
                    containerColor = inactiveBg,
                    contentColor = scheme.onSurfaceVariant,
                    checkedContainerColor = scheme.primary,
                    checkedContentColor = scheme.onPrimary,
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
    var showRaw by rememberSaveable { mutableStateOf(true) }
    var showTarget by rememberSaveable { mutableStateOf(false) }
    var showResult by rememberSaveable { mutableStateOf(false) }
    val ancOn = rememberPodsSlice(PodsUiState::hasReportedEqAnc)

    val scheme = MaterialTheme.colorScheme
    val status = eqSlice.engineStatus
    val isProcessing = eqSlice.isEffectivelyActive &&
        (status is AutoEqEngineStatus.Active || status is AutoEqEngineStatus.DegradedLegacyFallback)
    val curveColors = rememberFrCurveColors(isProcessing)
    val reference = eqSlice.activeProfile.factoryReference
    val canPlotReference = isProMode && eqSlice.referenceMatchesDevice && reference?.supportsLayers(ancOn) == true
    val headerTitle = if (eqSlice.activeProfile.isBuiltIn) {
        "${eqSlice.activeProfile.modelDisplayName} (${eqSlice.activeProfile.localizedFriendlyName()})"
    } else {
        eqSlice.activeProfile.name
    }

    val statusLabel = when (status) {
        is AutoEqEngineStatus.Active -> eqSlice.activeProfile.couplingClass.localizedModelLabel()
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
        is AutoEqEngineStatus.Active -> if (eqSlice.isEffectivelyActive) scheme.primary else scheme.onSurfaceVariant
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
        eqSlice.comparison != null -> stringResource(R.string.eq_comparing)
        eqSlice.enabled && !eqSlice.bypassed && eqSlice.autoMatchOnHold -> stringResource(R.string.eq_hold_short)
        status is AutoEqEngineStatus.EngineFailed -> stringResource(R.string.eq_badge_error)
        status is AutoEqEngineStatus.DegradedLegacyFallback && eqSlice.isEffectivelyActive ->
            stringResource(R.string.eq_badge_degraded)
        status is AutoEqEngineStatus.Active && eqSlice.isEffectivelyActive ->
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
        status is AutoEqEngineStatus.Active && eqSlice.isEffectivelyActive -> scheme.primaryContainer
        status is AutoEqEngineStatus.WaitingForPlayer -> scheme.secondaryContainer
        else -> scheme.surfaceContainerHighest
    }

    val badgeContentColor = when {
        status is AutoEqEngineStatus.EngineFailed -> scheme.onErrorContainer
        status is AutoEqEngineStatus.DegradedLegacyFallback && eqSlice.isEffectivelyActive -> scheme.onTertiaryContainer
        status is AutoEqEngineStatus.Active && eqSlice.isEffectivelyActive -> scheme.onPrimaryContainer
        status is AutoEqEngineStatus.WaitingForPlayer -> scheme.onSecondaryContainer
        else -> scheme.onSurfaceVariant
    }

    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    val heroGap = if (compact) 8.dp else 12.dp
    val axisWidth = rememberTextMeasurer().measure("0 dB", MaterialTheme.typography.labelSmall).size.width
    val axisInset = with(LocalDensity.current) { axisWidth.toDp() + 8.dp }
    Surface(
        modifier = Modifier.fillMaxWidth().seamGraphic(),
        shape = ContinuousRoundedCornerShape(if (compact) 24.dp else 28.dp),
        color = scheme.cardContainerColor(dark),
        border = BorderStroke(1.dp, scheme.cardBorderColor(dark)),
    ) {
        Column(
            modifier = Modifier.padding(if (compact) 14.dp else 18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f).seamText(),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = headerTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = statusColor,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                    AnimatedVisibility(
                        visible = isProMode,
                        enter = expandVertically(
                            animationSpec = YoinMotion.fastEffectsSpec(),
                            expandFrom = Alignment.Top,
                        ) + fadeIn(YoinMotion.fastEffectsSpec()),
                        exit = shrinkVertically(
                            animationSpec = YoinMotion.fastEffectsSpec(),
                            shrinkTowards = Alignment.Top,
                        ) + fadeOut(YoinMotion.fastEffectsSpec()),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.eq_projection_level,
                                stringResource(R.string.eq_preamp),
                                displayGain(eqSlice.projectedPreampDb),
                                stringResource(R.string.eq_loudness),
                                displayGain(eqSlice.projectedLoudnessDeltaDb),
                            ),
                            style = MaterialTheme.typography.bodySmall.withTabularFigures(),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = badgeContainerColor,
                    modifier = Modifier.clip(CircleShape).clickable(onClickLabel = stringResource(R.string.eq_toggle_bypass)) { onToggleBypass() },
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

            if (eqSlice.enabled && !eqSlice.bypassed && eqSlice.autoMatchOnHold) {
                EqHint(stringResource(R.string.eq_hold_message))
            } else if (eqSlice.manualForConnection) {
                EqHint(stringResource(R.string.eq_manual_connection))
            }
            EqInlineStatusBanner(
                status = status,
                engineMode = eqSlice.engineMode,
                onRetryEngine = onRetryEngine,
                onSwitchToGlobal = onSwitchToGlobal,
                modifier = Modifier.padding(top = heroGap),
            )

            Spacer(Modifier.height(heroGap))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) 142.dp else 192.dp)
                    .clip(ContinuousRoundedCornerShape(20.dp))
                    .background(if (dark) scheme.surfaceContainerLow else scheme.surfaceContainer)
                    .padding(8.dp)
                    .padding(start = axisInset),
            ) {
                FrCurveCanvas(
                    bands = eqSlice.activeProfile.bands,
                    intensityPercent = eqSlice.intensityPercent,
                    tilt = eqSlice.tilt,
                    couplingClass = eqSlice.activeProfile.couplingClass,
                    sampleRateHz = eqSlice.projectedSampleRateHz,
                    referenceMaxHz = reference?.lastSupportedHz ?: 0.0,
                    rawResponsePointsDb = if (canPlotReference) eqSlice.activeProfile.rawResponsePointsDb else emptyList(),
                    targetResponsePointsDb = if (canPlotReference) eqSlice.activeProfile.targetResponsePointsDb else emptyList(),
                    showRaw = canPlotReference && showRaw,
                    showTarget = canPlotReference && showTarget,
                    showResult = canPlotReference && showResult,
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

            Spacer(Modifier.height(if (compact) 6.dp else 8.dp))

            LogFrequencyAxisLabels(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .padding(start = axisInset),
            )

            AnimatedVisibility(
                visible = canPlotReference,
                enter = expandVertically(
                    animationSpec = YoinMotion.smoothSpatialNoBounceSpec(),
                    expandFrom = Alignment.Top,
                ) + fadeIn(YoinMotion.defaultEffectsSpec()),
                exit = shrinkVertically(
                    animationSpec = YoinMotion.smoothSpatialNoBounceSpec(),
                    shrinkTowards = Alignment.Top,
                ) + fadeOut(YoinMotion.fastEffectsSpec()),
            ) {
                // Toggleable Raw & Target overlays sit below the X-axis so chart & ticks stay anchored
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (compact) 8.dp else 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LayerChip(
                        label = stringResource(R.string.eq_layer_raw_curve),
                        swatchColor = curveColors.raw,
                        selected = showRaw,
                        onClick = { showRaw = !showRaw },
                        available = canPlotReference,
                    )
                    LayerChip(
                        label = stringResource(R.string.eq_layer_target_curve),
                        swatchColor = curveColors.target,
                        selected = showTarget,
                        onClick = { showTarget = !showTarget },
                        available = canPlotReference,
                    )
                    LayerChip(
                        label = stringResource(R.string.eq_layer_estimate),
                        swatchColor = curveColors.result,
                        selected = showResult,
                        onClick = { showResult = !showResult },
                        available = canPlotReference,
                    )
                }
            }
            if (eqSlice.canCompareOriginal && eqSlice.comparison !is TemporaryEq) {
                EqComparisonControls(eqSlice, isProMode)
            }
            if (isProMode) {
                EqProjectionDetails(eqSlice, canPlotReference)
                EqPilotEntry()
            }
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
            val gap = 5.dp.roundToPx()
            val lastStart = width - placeables.last().width
            var end = -gap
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
                if (idx != 0 && idx != placeables.lastIndex &&
                    (x < end + gap || x + placeable.width + gap > lastStart)
                ) return@forEachIndexed
                placeable.placeRelative(x = x, y = 0)
                end = x + placeable.width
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
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    when (status) {
        is AutoEqEngineStatus.EngineFailed -> {
            Surface(
                modifier = modifier.fillMaxWidth(),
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
                modifier = modifier.fillMaxWidth(),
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
                modifier = modifier.fillMaxWidth(),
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
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    Surface(
        shape = CircleShape,
        color = if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh,
        modifier = Modifier.clip(CircleShape).clickable { onClick() },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(
                        if (selected) {
                            if (dark) scheme.surfaceContainerLow else scheme.surfaceContainerHighest
                        } else {
                            Color.Transparent
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (selected) swatchColor else swatchColor.copy(alpha = 0.45f)),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
            )
        }
    }
}

internal fun TargetCurveSlice.selectableProfiles(modelKey: String, pro: Boolean): List<AutoEqProfile> {
    // Resolve the latest override and recompute gain in the controller at click time.
    val legacy = if (modelKey == "airpods_open" && pro) {
        BuiltInEqCatalog.forModel("airpods_4_anc").filter { it.id in builtInOverrides }
    } else emptyList()
    return BuiltInEqCatalog.forModel(modelKey) + legacy + customProfiles
}

@Composable
private fun TargetCurveCarousel(
    isProMode: Boolean,
    onAddProfile: () -> Unit,
    onManageCustom: (AutoEqProfile) -> Unit,
    modifier: Modifier = Modifier,
) {
    val modelKey = rememberPodsSlice(PodsUiState::toEqModelKey)
    val curveSlice = rememberAutoEqSlice(AutoEqUiState::toTargetCurveSlice)
    val profiles = remember(modelKey, curveSlice.builtInOverrides, curveSlice.customProfiles, isProMode) {
        curveSlice.selectableProfiles(modelKey, isProMode)
    }
    val haptic = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp).heightIn(min = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.eq_target_curve),
                style = MaterialTheme.typography.labelLarge,
                color = scheme.primary,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 8.dp),
            )
            AnimatedVisibility(
                visible = isProMode && !curveSlice.autoMatchOnHold && curveSlice.activeProfile.isBuiltIn,
                enter = fadeIn(YoinMotion.fastEffectsSpec()) + expandHorizontally(YoinMotion.fastEffectsSpec()),
                exit = fadeOut(YoinMotion.fastEffectsSpec()) + shrinkHorizontally(YoinMotion.fastEffectsSpec()),
            ) {
                Surface(
                    shape = CircleShape,
                    color = scheme.primaryContainer.copy(alpha = 0.72f),
                ) {
                    val fadeSpec = YoinMotion.fastEffectsSpec<Float>()
                    AnimatedContent(
                        targetState = curveSlice.activeProfile.targetCurve to curveSlice.activeProfile.couplingClass,
                        transitionSpec = {
                            fadeIn(fadeSpec) togetherWith fadeOut(fadeSpec)
                        },
                        label = "eq_target_tech_label",
                    ) { (curve, couplingClass) ->
                        Text(
                            text = curve.localizedDisplayName(couplingClass),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = scheme.onPrimaryContainer,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
        LazyRow(
            modifier = Modifier.heightIn(min = 42.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            contentPadding = PaddingValues(horizontal = 2.dp),
        ) {
            items(profiles, key = { it.id }) { profile ->
                val selected = !curveSlice.autoMatchOnHold && profile.id == curveSlice.activeProfile.id
                val chipLabel = when {
                    !profile.isBuiltIn -> profile.name
                    profile.modelKey != modelKey ->
                        stringResource(R.string.eq_legacy_anc_edit, profile.targetCurve.localizedSimpleName())
                    else -> profile.targetCurve.localizedSimpleName()
                }
                val contentColor = if (selected) scheme.onPrimary else scheme.onSurfaceVariant
                Surface(
                    shape = CircleShape,
                    color = if (selected) scheme.primary else scheme.cardContainerColor(dark),
                    border = if (selected) null else BorderStroke(1.dp, scheme.cardBorderColor(dark)),
                    modifier = Modifier
                        .animateItem(
                            fadeInSpec = YoinMotion.fastEffectsSpec(),
                            placementSpec = YoinMotion.defaultSpatialSpec(),
                            fadeOutSpec = YoinMotion.fastEffectsSpec(),
                        )
                        .clip(CircleShape)
                        .clickable {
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
            if (isProMode) {
                item(key = "add_custom_profile") {
                    Surface(
                        shape = CircleShape,
                        color = scheme.cardContainerColor(dark),
                        border = BorderStroke(1.dp, scheme.cardBorderColor(dark)),
                        modifier = Modifier
                            .animateItem(
                                fadeInSpec = YoinMotion.fastEffectsSpec(),
                                placementSpec = YoinMotion.defaultSpatialSpec(),
                                fadeOutSpec = YoinMotion.fastEffectsSpec(),
                            )
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onAddProfile),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = YoinSymbols.Add,
                                contentDescription = stringResource(R.string.eq_add_profile),
                                tint = scheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonalTiltCard(
    isProMode: Boolean,
    onCoalescedTiltChange: () -> Unit,
    onTiltGestureFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tilt = rememberAutoEqSlice(AutoEqUiState::toPersonalTiltSlice)
    // Preserve an older out-of-range setting and never change the range during a drag.
    val presenceRange = remember(isProMode) {
        if (isProMode || kotlin.math.abs(tilt.presenceGainDb) > 3f) -4.5f..4.5f else -3f..3f
    }
    val warmth = if (kotlin.math.abs(tilt.spectralTiltDbPerOct) < 0.005f) 0f else -tilt.spectralTiltDbPerOct
    Column(modifier = modifier) {
        CalmSectionLabel(stringResource(R.string.eq_tilt_section))
        Column(verticalArrangement = Arrangement.spacedBy(GroupedRowGap)) {
            GroupedSliderRow(
                title = stringResource(if (isProMode) R.string.eq_bass_shelf else R.string.eq_tone_bass),
                valueLabel = String.format(Locale.US, "%+.1f dB", tilt.bassShelfDb),
                value = tilt.bassShelfDb,
                valueRange = -6f..6f,
                onValueChange = { v ->
                    val snapped = if (kotlin.math.abs(v) < 0.25f) 0f else v
                    PodsRepository.autoEq.updateTilt(persistNow = false) { it.copy(bassShelfDb = snapped) }
                    onCoalescedTiltChange()
                },
                onValueChangeFinished = onTiltGestureFinished,
                shape = groupedRowShape(0, 4),
            )
            GroupedSliderRow(
                title = stringResource(if (isProMode) R.string.eq_ear_gain_presence else R.string.eq_tone_presence),
                subtitle = stringResource(
                    if (isProMode) R.string.eq_ear_gain_presence_sub else R.string.eq_tone_presence_sub,
                ),
                valueLabel = String.format(Locale.US, "%+.1f dB", tilt.presenceGainDb),
                value = tilt.presenceGainDb,
                valueRange = presenceRange,
                onValueChange = { v ->
                    val snapped = if (kotlin.math.abs(v) < 0.2f) 0f else v
                    PodsRepository.autoEq.updateTilt(persistNow = false) { it.copy(presenceGainDb = snapped) }
                    onCoalescedTiltChange()
                },
                onValueChangeFinished = onTiltGestureFinished,
                shape = groupedRowShape(1, 4),
            )
            GroupedSliderRow(
                title = stringResource(if (isProMode) R.string.eq_spectral_tilt else R.string.eq_tone_warmth),
                subtitle = stringResource(if (isProMode) R.string.eq_spectral_tilt_sub else R.string.eq_tone_warmth_sub),
                valueLabel = if (isProMode) {
                    String.format(Locale.US, "%+.2f dB/oct", tilt.spectralTiltDbPerOct)
                } else {
                    String.format(Locale.US, "%+.1f", warmth)
                },
                value = if (isProMode) tilt.spectralTiltDbPerOct else warmth,
                valueRange = -1.2f..1.2f,
                onValueChange = { v ->
                    val snapped = if (kotlin.math.abs(v) < 0.06f) 0f else v
                    PodsRepository.autoEq.updateTilt(persistNow = false) {
                        it.copy(spectralTiltDbPerOct = if (isProMode) snapped else -snapped)
                    }
                    onCoalescedTiltChange()
                },
                onValueChangeFinished = onTiltGestureFinished,
                shape = groupedRowShape(2, 4),
            )
            GroupedSwitchRow(
                title = stringResource(if (isProMode) R.string.eq_treble_guard_pro else R.string.eq_treble_guard),
                subtitle = stringResource(R.string.eq_treble_guard_sub),
                checked = tilt.trebleSmoothAbove8kHz,
                onCheckedChange = { v -> PodsRepository.autoEq.updateTilt { it.copy(trebleSmoothAbove8kHz = v) } },
                shape = groupedRowShape(3, 4),
            )
        }
    }
}

@Composable
private fun IntensityAndEngineCard(
    isProMode: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val slice = rememberAutoEqSlice(AutoEqUiState::toIntensityAndEngineSlice)
    DisposableEffect(Unit) {
        onDispose {
            AppSettings.set(
                AppSettings.autoEqIntensityPercent,
                PodsRepository.autoEq.state.value.intensityPercent,
            )
        }
    }
    val totalRows = if (isProMode) 5 else 1
    Column(modifier = modifier) {
        val labelFadeSpec = YoinMotion.fastEffectsSpec<Float>()
        AnimatedContent(
            targetState = isProMode,
            transitionSpec = {
                fadeIn(labelFadeSpec) togetherWith fadeOut(labelFadeSpec)
            },
            label = "eq_intensity_section_label",
        ) { pro ->
            CalmSectionLabel(
                stringResource(if (pro) R.string.eq_intensity_engine else R.string.eq_intensity),
            )
        }
        GroupedSliderRow(
            title = stringResource(R.string.eq_intensity),
            subtitle = stringResource(R.string.eq_intensity_sub),
            valueLabel = "${slice.intensityPercent}%",
            value = slice.intensityPercent.toFloat(),
            valueRange = 0f..150f,
            onValueChange = {
                val v = it.roundToInt()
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
            shape = groupedRowShape(0, totalRows),
        )
        AnimatedVisibility(
            visible = isProMode,
            enter = expandVertically(
                animationSpec = YoinMotion.smoothSpatialNoBounceSpec(),
                expandFrom = Alignment.Top,
            ) + fadeIn(YoinMotion.defaultEffectsSpec()),
            exit = shrinkVertically(
                animationSpec = YoinMotion.smoothSpatialNoBounceSpec(),
                shrinkTowards = Alignment.Top,
            ) + fadeOut(YoinMotion.fastEffectsSpec()),
        ) {
            Column(
                modifier = Modifier.padding(top = GroupedRowGap),
                verticalArrangement = Arrangement.spacedBy(GroupedRowGap),
            ) {
                GroupedSwitchRow(
                    title = stringResource(R.string.eq_smart_headroom),
                    subtitle = stringResource(R.string.eq_smart_headroom_sub),
                    checked = slice.smartHeadroom,
                    onCheckedChange = { v ->
                        PodsRepository.autoEq.updateTilt { it.copy(smartHeadroom = v) }
                    },
                    shape = groupedRowShape(1, 5),
                )
                GroupedSwitchRow(
                    title = stringResource(R.string.eq_loudness_matched_bypass),
                    subtitle = stringResource(R.string.eq_loudness_matched_bypass_sub),
                    checked = slice.loudnessMatchedBypass,
                    onCheckedChange = { v ->
                        PodsRepository.autoEq.updateTilt { it.copy(loudnessMatchedBypass = v) }
                    },
                    shape = groupedRowShape(2, 5),
                )
                GroupedSegmentedRow(
                    title = stringResource(R.string.eq_engine_mode),
                    subtitle = stringResource(R.string.eq_engine_mode_sub),
                    options = listOf(
                        stringResource(R.string.eq_engine_global),
                        stringResource(R.string.eq_engine_session),
                    ),
                    selectedIndex = EqEngineMode.entries.indexOf(slice.engineMode).coerceAtLeast(0),
                    onSelect = { idx ->
                        val mode = EqEngineMode.entries[idx]
                        PodsRepository.autoEq.setEngineMode(mode)
                        AppSettings.set(AppSettings.autoEqEngineMode, mode.key)
                    },
                    shape = groupedRowShape(3, 5),
                )
                GroupedSwitchRow(
                    title = stringResource(R.string.eq_auto_match),
                    subtitle = stringResource(R.string.eq_auto_match_sub),
                    checked = slice.autoMatch,
                    onCheckedChange = { value ->
                        PodsRepository.autoEq.setAutoMatch(value)
                        PodsRepository.notifySettingsChanged()
                    },
                    shape = groupedRowShape(4, 5),
                )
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
    onClearUndoBanner: () -> Unit,
    onReset: () -> Unit,
    onSelectBand: (Int) -> Unit,
    onOpenImport: () -> Unit,
    onExport: () -> Unit,
    onBandDeleted: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bandsSlice = rememberAutoEqSlice(AutoEqUiState::toParametricBandsSlice)
    val profile = bandsSlice.activeProfile
    val canUndo = bandsSlice.canUndo
    val canRestore = bandsSlice.isActiveBuiltInModified
    val haptic = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    var lastBannerAction by remember { mutableStateOf(EqUndoAction.PROFILE_RESET) }
    if (undoBannerAction != null) {
        lastBannerAction = undoBannerAction
    }
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.eq_bands_title),
                style = MaterialTheme.typography.labelLarge,
                color = scheme.primary,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 8.dp),
            )
            AnimatedVisibility(
                visible = canRestore,
                enter = fadeIn(YoinMotion.fastEffectsSpec()) + scaleIn(
                    animationSpec = YoinMotion.fastEffectsSpec(),
                    initialScale = 0.92f,
                ),
                exit = fadeOut(YoinMotion.fastEffectsSpec()) + scaleOut(
                    animationSpec = YoinMotion.fastEffectsSpec(),
                    targetScale = 0.92f,
                ),
            ) {
                Surface(
                    shape = CircleShape,
                    color = scheme.secondaryContainer,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onReset),
                ) {
                    Text(
                        text = stringResource(R.string.eq_restore),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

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

        AnimatedVisibility(
            visible = undoBannerAction != null && canUndo,
            enter = expandVertically(YoinMotion.smoothSpatialNoBounceSpec()) + fadeIn(YoinMotion.defaultEffectsSpec()),
            exit = shrinkVertically(YoinMotion.smoothSpatialNoBounceSpec()) + fadeOut(YoinMotion.fastEffectsSpec()),
        ) {
            val bannerText = when (lastBannerAction) {
                EqUndoAction.PROFILE_RESET -> stringResource(R.string.eq_profile_restored)
                else -> stringResource(R.string.eq_band_deleted)
            }
            Box(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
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
        }

        val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
        AnimatedVisibility(
            visible = profile.bands.isEmpty(),
            enter = expandVertically(YoinMotion.smoothSpatialNoBounceSpec()) + fadeIn(YoinMotion.defaultEffectsSpec()),
            exit = shrinkVertically(YoinMotion.smoothSpatialNoBounceSpec()) + fadeOut(YoinMotion.fastEffectsSpec()),
        ) {
            Box(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ContinuousRoundedCornerShape(20.dp),
                    color = scheme.cardContainerColor(dark),
                    border = BorderStroke(1.dp, scheme.cardBorderColor(dark)),
                ) {
                    Text(
                        text = stringResource(R.string.eq_bands_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    )
                }
            }
        }
        Column(
            modifier = if (profile.bands.isNotEmpty()) Modifier.padding(top = 8.dp) else Modifier,
            verticalArrangement = Arrangement.spacedBy(GroupedRowGap),
        ) {
            profile.bands.forEachIndexed { idx, band ->
                val isSelected = idx == selectedBandIndex
                val rowShape = groupedRowShape(idx, profile.bands.size)
                val primaryInk = if (isSelected) scheme.onPrimaryContainer else scheme.onSurface
                val accentInk = if (isSelected) scheme.onPrimaryContainer else scheme.primary
                val secondaryInk = if (isSelected) scheme.onPrimaryContainer.copy(alpha = 0.80f) else scheme.onSurfaceVariant
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(rowShape)
                        .clickable { onSelectBand(idx) },
                    shape = rowShape,
                    color = if (isSelected) scheme.primaryContainer else scheme.cardContainerColor(dark),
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
                                    color = accentInk,
                                )
                                Text(
                                    text = "${band.freqHz.toInt()} Hz",
                                    style = MaterialTheme.typography.titleSmall.withTabularFigures(),
                                    fontWeight = FontWeight.SemiBold,
                                    color = primaryInk,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    text = String.format(Locale.US, "%+.1f dB", band.gainDb),
                                    style = MaterialTheme.typography.bodySmall.withTabularFigures(),
                                    color = secondaryInk,
                                )
                                Text(
                                    text = String.format(Locale.US, "Q %.2f", band.q),
                                    style = MaterialTheme.typography.bodySmall.withTabularFigures(),
                                    color = secondaryInk,
                                )
                            }
                        }
                        Switch(
                            checked = band.enabled,
                            onCheckedChange = {
                                haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
                                onClearUndoBanner()
                                val updated = profile.bands.mapIndexed { i, b ->
                                    if (i == idx) b.copy(enabled = !b.enabled) else b
                                }
                                val edited = PodsRepository.autoEq.withUpdatedBands(profile, updated)
                                PodsRepository.autoEq.updateActiveProfileBands(
                                    profile = edited,
                                    recordUndo = true,
                                    action = EqUndoAction.BAND_TOGGLED,
                                )
                            },
                        )
                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                val updated = profile.bands.filterIndexed { i, _ -> i != idx }
                                val edited = PodsRepository.autoEq.withUpdatedBands(profile, updated)
                                PodsRepository.autoEq.updateActiveProfileBands(
                                    profile = edited,
                                    recordUndo = true,
                                    action = EqUndoAction.BAND_DELETED,
                                )
                                onBandDeleted()
                            },
                        ) {
                            Icon(
                                imageVector = YoinSymbols.Delete,
                                contentDescription = stringResource(R.string.eq_delete),
                                tint = secondaryInk,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        FilledTonalButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                onClearUndoBanner()
                val newBands = profile.bands + PeqBand(FilterType.PEAKING, 1000.0, 0.0, 1.4)
                val edited = PodsRepository.autoEq.withUpdatedBands(profile, newBands)
                PodsRepository.autoEq.updateActiveProfileBands(
                    profile = edited,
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
            Text(stringResource(R.string.eq_add_band))
        }
    }
}

@Composable
private fun HardwareEqCard(
    modifier: Modifier = Modifier,
) = HardwareSliderScope<HardwareCustomEq>({ PodsRepository.updateHardwareEq(it) }) { hwCoalescer ->
    val hwSlice = rememberPodsSlice(PodsUiState::toHardwareEqSlice)
    val eqActive = rememberAutoEqSlice { it.isEffectivelyActive }
    val connected = hwSlice.isConnected
    var localHw by remember { mutableStateOf(hwSlice.hardwareEq) }
    var isDraggingHw by remember { mutableStateOf(false) }
    LaunchedEffect(hwSlice.hardwareEq, isDraggingHw) {
        if (!isDraggingHw) {
            localHw = hwSlice.hardwareEq
        }
    }
    val isStackedWarning = eqActive && connected && localHw.enabled &&
        (localHw.low != 50 || localHw.mid != 50 || localHw.high != 50)
    Column(modifier = modifier) {
        CalmSectionLabel(stringResource(R.string.eq_hardware_title))
        if (isStackedWarning) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                shape = ContinuousRoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.eq_hardware_stack_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            val flat = HardwareCustomEq(enabled = false, low = 50, mid = 50, high = 50)
                            localHw = flat
                            hwCoalescer.commitNow(flat)
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.eq_hardware_flatten),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
        GroupedSwitchRow(
            title = stringResource(R.string.eq_hardware_enable),
            subtitle = stringResource(R.string.eq_hardware_enable_sub),
            checked = localHw.enabled,
            enabled = connected,
            onCheckedChange = { enabled ->
                val updated = localHw.copy(enabled = enabled)
                localHw = updated
                hwCoalescer.commitNow(updated)
            },
            shape = groupedRowShape(0, if (localHw.enabled) 5 else 1),
        )
        AnimatedVisibility(
            visible = localHw.enabled,
            enter = expandVertically(YoinMotion.defaultSpatialSpec()) + fadeIn(YoinMotion.fastEffectsSpec()),
            exit = shrinkVertically(YoinMotion.defaultSpatialSpec()) + fadeOut(YoinMotion.fastEffectsSpec()),
        ) {
            Column(
                modifier = Modifier.padding(top = GroupedRowGap),
                verticalArrangement = Arrangement.spacedBy(GroupedRowGap),
            ) {
                GroupedSliderRow(
                    title = stringResource(R.string.eq_hardware_low),
                    valueLabel = "${localHw.low}",
                    value = localHw.low.toFloat(),
                    valueRange = 0f..100f,
                    enabled = connected,
                    onValueChange = { v ->
                        isDraggingHw = true
                        val updated = localHw.copy(low = v.roundToInt())
                        localHw = updated
                        hwCoalescer.onValueChanged(updated)
                    },
                    onValueChangeFinished = {
                        isDraggingHw = false
                        hwCoalescer.onValueChangeFinished(localHw)
                    },
                    shape = groupedRowShape(1, 5),
                )
                GroupedSliderRow(
                    title = stringResource(R.string.eq_hardware_mid),
                    valueLabel = "${localHw.mid}",
                    value = localHw.mid.toFloat(),
                    valueRange = 0f..100f,
                    enabled = connected,
                    onValueChange = { v ->
                        isDraggingHw = true
                        val updated = localHw.copy(mid = v.roundToInt())
                        localHw = updated
                        hwCoalescer.onValueChanged(updated)
                    },
                    onValueChangeFinished = {
                        isDraggingHw = false
                        hwCoalescer.onValueChangeFinished(localHw)
                    },
                    shape = groupedRowShape(2, 5),
                )
                GroupedSliderRow(
                    title = stringResource(R.string.eq_hardware_high),
                    valueLabel = "${localHw.high}",
                    value = localHw.high.toFloat(),
                    valueRange = 0f..100f,
                    enabled = connected,
                    onValueChange = { v ->
                        isDraggingHw = true
                        val updated = localHw.copy(high = v.roundToInt())
                        localHw = updated
                        hwCoalescer.onValueChanged(updated)
                    },
                    onValueChangeFinished = {
                        isDraggingHw = false
                        hwCoalescer.onValueChangeFinished(localHw)
                    },
                    shape = groupedRowShape(3, 5),
                )
                GroupedActionRow(
                    title = stringResource(R.string.eq_reset),
                    enabled = connected,
                    onClick = {
                        val flat = HardwareCustomEq(enabled = localHw.enabled, low = 50, mid = 50, high = 50)
                        localHw = flat
                        hwCoalescer.commitNow(flat)
                    },
                    shape = groupedRowShape(4, 5),
                )
            }
        }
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

    PodsModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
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

    PodsModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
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
            val scheme = MaterialTheme.colorScheme
            val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterType.entries.forEachIndexed { i, ft ->
                    val selected = typeIdx == i
                    Surface(
                        shape = CircleShape,
                        color = if (selected) scheme.primary else scheme.nestedControlContainerColor(dark),
                        modifier = Modifier.clip(CircleShape).clickable { typeIdx = i },
                    ) {
                        Text(
                            text = ft.localizedLabel(),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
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
