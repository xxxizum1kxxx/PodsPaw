package com.podspaw.audio.engine

import androidx.compose.runtime.Immutable
import com.podspaw.audio.eq.AcousticCouplingClass
import com.podspaw.audio.eq.AutoEqProfile
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.BuiltInProfileOverride
import com.podspaw.audio.eq.EqProfileStore
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.audio.eq.PeqBand
import com.podspaw.audio.eq.PersistedEqState
import com.podspaw.audio.eq.PersonalTiltConfig
import com.podspaw.audio.eq.TargetCurve
import com.podspaw.data.DiagnosticsLog
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

enum class EqUndoAction {
    BAND_DELETED,
    BAND_EDITED,
    BAND_ADDED,
    BAND_TOGGLED,
    BAND_DRAGGED,
    PROFILE_RESET,
}

@Immutable
sealed interface AutoEqEngineStatus {
    data class Active(val bandCount: Int = GraphicEqProjector.BAND_COUNT) : AutoEqEngineStatus
    data object DegradedLegacyFallback : AutoEqEngineStatus
    data class Standby(val otherOutput: Boolean = false) : AutoEqEngineStatus
    data object WaitingForPlayer : AutoEqEngineStatus
    data object YieldedForCall : AutoEqEngineStatus
    data object Bypassed : AutoEqEngineStatus
    data object Disabled : AutoEqEngineStatus
    data class EngineFailed(val reason: String? = null) : AutoEqEngineStatus
}

/** Explicit, screen-scoped comparisons. Ordinary off clears every mode. */
sealed interface EqComparison {
    data object ORIGINAL : EqComparison
    data object PREAMP_ONLY : EqComparison
}

/** A temporary profile supplied by a test build. No factory selection or preference is modified. */
internal interface TemporaryEq : EqComparison {
    val profile: AutoEqProfile
    val preampOnly: Boolean
}

@Immutable
data class AutoEqUiState(
    val enabled: Boolean = true,
    val autoMatch: Boolean = true,
    val bypassed: Boolean = false,
    /** Screen-scoped audition. Never saved in EqProfileStore or AppSettings. */
    val comparison: EqComparison? = null,
    /** Comparison that the displayed gain projection belongs to, including during worker handoff. */
    val projectedComparison: EqComparison? = null,
    val inCallBypass: Boolean = false,
    val systemBypassReasons: Set<String> = emptySet(),
    val activeBandCount: Int = GraphicEqProjector.BAND_COUNT,
    val mediaPlaying: Boolean = false,
    val intensityPercent: Int = 100,
    val engineMode: EqEngineMode = EqEngineMode.GLOBAL,
    val activeProfile: AutoEqProfile = BuiltInEqCatalog.defaultForModel("airpods_pro_2"),
    val customProfiles: List<AutoEqProfile> = emptyList(),
    val builtInOverrides: Map<String, BuiltInProfileOverride> = emptyMap(),
    val modelProfileSelection: Map<String, String> = emptyMap(),
    val tilt: PersonalTiltConfig = PersonalTiltConfig(),
    val bypassedPackages: Set<String> = emptySet(),
    val airPodsConnected: Boolean = false,
    val connectionStateKnown: Boolean = false,
    val connectedDeviceId: String? = null,
    val matchedModelKey: String? = null,
    val manualForConnection: Boolean = false,
    val routedToAirPods: Boolean = false,
    val audioRouteKnown: Boolean = false,
    val activeSessionsCount: Int = 0,
    val engineStatus: AutoEqEngineStatus = AutoEqEngineStatus.Standby(),
    val projectedPreampDb: Double = 0.0,
    val projectedStrictPreampDb: Double = projectedPreampDb,
    val projectedSampleRateHz: Int = 48000,
    val usingSmartHeadroom: Boolean = false,
    val projectedLoudnessDeltaDb: Double = 0.0,
    val canUndo: Boolean = false,
    val lastUndoAction: EqUndoAction? = null,
) {
    /** Whether the active built-in profile currently differs from its factory catalog bands. */
    val isActiveBuiltInModified: Boolean
        get() {
            if (!activeProfile.isBuiltIn) return false
            val override = builtInOverrides[activeProfile.id] ?: return false
            val factory = BuiltInEqCatalog.byId(activeProfile.id) ?: return false
            return override.bands != factory.bands
        }

    /** Keep the saved selection visible while waiting for a supported, identified device. */
    val autoMatchOnHold: Boolean
        get() = autoMatch && !manualForConnection && matchedModelKey == null &&
            (airPodsConnected || (!connectionStateKnown && routedToAirPods))

    val shouldAttachBackend: Boolean
        get() {
            if (!enabled || autoMatchOnHold) return false
            if (audioRouteKnown) {
                return routedToAirPods && (!connectionStateKnown || airPodsConnected)
            }
            return airPodsConnected
        }

    private val processingRequested: Boolean
        get() = shouldAttachBackend && !bypassed && !inCallBypass && systemBypassReasons.isEmpty()

    val comparingOriginal: Boolean
        get() = comparison != null

    val canCompareOriginal: Boolean
        get() = processingRequested && engineStatus is AutoEqEngineStatus.Active

    /** Null means the processor should be fully off when auditioning flat. */
    internal fun comparisonPreampDb(
        preampDb: Double = projectedPreampDb,
        estimatedDeltaDb: Double = projectedLoudnessDeltaDb,
    ): Double? = when {
        !canCompareOriginal -> null
        comparison is TemporaryEq -> preampDb.takeIf { comparison.preampOnly && comparison.profile.bands.isNotEmpty() }
        comparison == EqComparison.PREAMP_ONLY -> preampDb
        comparison == EqComparison.ORIGINAL && tilt.loudnessMatchedBypass -> estimatedDeltaDb.coerceIn(-12.0, 0.0)
        else -> null
    }

    val isEffectivelyActive: Boolean
        get() = processingRequested && !comparingOriginal
}

/**
 * Coordinates 127-band Auto-EQ profile matching, [PersonalTiltConfig], intensity scaling,
 * A/B bypass, voice-call auto-yield, Global (`sessionId = 0`) vs Per-Session attachment,
 * and persistence via [EqProfileStore].
 *
 * Fully thread-safe across UI, Bluetooth reader, `AudioDeviceCallback`, and `AudioPlaybackCallback` threads.
 */
class AutoEqController(
    private val backendFactory: (Int) -> EqBackend = { DynamicsEqEngine(it) },
    var onPersist: ((String) -> Unit)? = null,
    workerDispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
) {
    private val lock = Any()
    private var profileBeforeDemo: AutoEqProfile? = null
    private val _state = MutableStateFlow(AutoEqUiState())
    val state: StateFlow<AutoEqUiState> = _state.asStateFlow()

    private data class UndoSnapshot(
        val activeProfile: AutoEqProfile,
        val customProfiles: List<AutoEqProfile>,
        val builtInOverrides: Map<String, BuiltInProfileOverride>,
        val modelProfileSelection: Map<String, String>,
        val action: EqUndoAction,
    )

    private val workerScope = CoroutineScope(SupervisorJob() + workerDispatcher)
    private val backends = LinkedHashMap<Int, EqBackend>()
    private val openSessions = LinkedHashSet<Int>()
    private val openSessionPackages = HashMap<Int, String>()
    private val undoStack = ArrayDeque<UndoSnapshot>()
    private var pendingDragSnapshot: UndoSnapshot? = null

    private companion object {
        const val MAX_UNDO_HISTORY = 30
    }

    private fun captureSnapshotLocked(action: EqUndoAction): UndoSnapshot {
        val current = _state.value
        return UndoSnapshot(
            activeProfile = current.activeProfile,
            customProfiles = current.customProfiles,
            builtInOverrides = current.builtInOverrides,
            modelProfileSelection = current.modelProfileSelection,
            action = action,
        )
    }

    private fun pushUndoLocked(snapshot: UndoSnapshot) {
        undoStack.addLast(snapshot)
        while (undoStack.size > MAX_UNDO_HISTORY) {
            undoStack.removeFirst()
        }
    }

    private var workerRunning: Boolean = false
    private var pendingReconcile: Boolean = false
    private var pendingImmediateDisable: Boolean = false
    private var pendingReleaseAll: Boolean = false
    private var pendingRetryRelease: Boolean = false
    private var lastLoggedStatusLine: String? = null

    fun hydrate(
        rawJson: String? = null,
        enabled: Boolean? = null,
        bypassed: Boolean? = null,
        autoMatch: Boolean? = null,
        intensityPercent: Int? = null,
        engineMode: EqEngineMode? = null,
        selectedProfileId: String? = null,
        profile: AutoEqProfile? = null,
    ) {
        val persisted = rawJson?.let { EqProfileStore.decode(it) }
        val changed = synchronized(lock) {
            val current = _state.value
            val nextCustomProfiles = persisted?.customProfiles ?: current.customProfiles
            val nextBuiltInOverrides = persisted?.builtInOverrides ?: current.builtInOverrides
            val nextModelProfileSelection = persisted?.modelProfileSelection ?: current.modelProfileSelection
            val nextTilt = persisted?.tilt ?: current.tilt
            val nextBypassedPackages = persisted?.bypassedPackages ?: current.bypassedPackages
            val resolvedProfile = profile?.let { p ->
                if (p.isBuiltIn) resolveBuiltInProfile(p.id, nextBuiltInOverrides) ?: p else p
            }
                ?: selectedProfileId?.let { id ->
                    nextCustomProfiles.find { it.id == id } ?: resolveBuiltInProfile(id, nextBuiltInOverrides)
                }
                ?: run {
                    val activeId = current.activeProfile.id
                    nextCustomProfiles.find { it.id == activeId }
                        ?: nextModelProfileSelection[current.activeProfile.modelKey]?.let { selectedId ->
                            nextCustomProfiles.find { it.id == selectedId }
                                ?: resolveBuiltInProfile(selectedId, nextBuiltInOverrides)
                        }
                        ?: resolveBuiltInProfile(activeId, nextBuiltInOverrides)
                        ?: current.activeProfile
                }
            // A legacy global selection is a fallback for its own model only.
            val selections = if (resolvedProfile.id == selectedProfileId &&
                resolvedProfile.modelKey !in nextModelProfileSelection
            ) nextModelProfileSelection + (resolvedProfile.modelKey to resolvedProfile.id) else nextModelProfileSelection
            val restored = current.copy(
                enabled = enabled ?: current.enabled,
                bypassed = bypassed ?: current.bypassed,
                comparison = null,
                autoMatch = autoMatch ?: current.autoMatch,
                intensityPercent = intensityPercent?.coerceIn(0, 150) ?: current.intensityPercent,
                engineMode = engineMode ?: current.engineMode,
                activeProfile = resolvedProfile,
                customProfiles = nextCustomProfiles,
                builtInOverrides = nextBuiltInOverrides,
                modelProfileSelection = selections,
                tilt = nextTilt,
                bypassedPackages = nextBypassedPackages,
                canUndo = false,
                lastUndoAction = null,
            )
            val nextBase = if (restored.autoMatch && restored.matchedModelKey != null && !restored.manualForConnection) {
                restored.copy(activeProfile = matchProfile(restored, restored.matchedModelKey))
            } else restored
            undoStack.clear()
            pendingDragSnapshot = null
            val next = if (!nextBase.shouldAttachBackend) {
                val proj = GraphicEqProjector.project(
                    nextBase.activeProfile,
                    nextBase.intensityPercent,
                    nextBase.tilt.copy(smartHeadroom = false),
                )
                nextBase.copy(
                    engineStatus = computeEngineStatus(nextBase, targetSessions = emptySet()),
                    projectedPreampDb = proj.preampDb,
                    projectedStrictPreampDb = proj.strictPreampDb,
                    projectedSampleRateHz = 48000,
                    activeBandCount = GraphicEqProjector.BAND_COUNT,
                    usingSmartHeadroom = false,
                    projectedLoudnessDeltaDb = proj.kWeightedLoudnessDeltaDb,
                )
            } else {
                nextBase
            }
            if (next == current) {
                false
            } else {
                _state.value = next
                true
            }
        }
        if (changed) {
            scheduleReconcile(immediateDisable = true)
        }
    }

    fun exportPersistedJson(): String {
        val s = _state.value
        return EqProfileStore.encode(
            PersistedEqState(
                customProfiles = s.customProfiles,
                modelProfileSelection = s.modelProfileSelection,
                tilt = s.tilt,
                bypassedPackages = s.bypassedPackages,
                builtInOverrides = s.builtInOverrides,
            ),
        )
    }

    private fun persist() {
        onPersist?.invoke(exportPersistedJson())
    }

    /** Flushes pending EQ state to persistence (used after coalesced continuous drag/slider gestures). */
    fun flushPersist() {
        persist()
    }

    private fun resolveBuiltInProfile(
        id: String,
        overrides: Map<String, BuiltInProfileOverride> = _state.value.builtInOverrides,
    ): AutoEqProfile? {
        val factory = BuiltInEqCatalog.byId(id) ?: return null
        val override = overrides[id] ?: return factory
        return withUpdatedBands(factory, override.bands)
    }

    /** Returns the 4 built-in profiles for [modelKey] with any local in-place overrides applied. */
    fun builtInProfilesForModel(modelKey: String): List<AutoEqProfile> {
        val overrides = _state.value.builtInOverrides
        return BuiltInEqCatalog.forModel(modelKey).map { factory ->
            resolveBuiltInProfile(factory.id, overrides) ?: factory
        }
    }

    /** Searches hydrated custom profiles first before falling back to built-in catalog with overrides. */
    fun findProfileById(id: String): AutoEqProfile? {
        if (id.isBlank()) return null
        val current = _state.value
        return current.customProfiles.find { it.id == id }
            ?: resolveBuiltInProfile(id, current.builtInOverrides)
    }

    /** Generates a unique numbered name (`"$cleanBase 1"`, `"$cleanBase 2"`, ...) for a new custom profile. */
    fun uniqueNumberedCustomName(baseName: String): String {
        val cleanBase = baseName.trim().ifEmpty { "Custom" }
        val existing = synchronized(lock) {
            _state.value.customProfiles
                .map { it.name.trim().lowercase(Locale.US) }
                .toSet()
        }
        var index = 1
        while ("$cleanBase $index".lowercase(Locale.US) in existing) {
            index++
        }
        return "$cleanBase $index"
    }

    /** Creates a flat 0-band, 0 dB preamp custom profile inheriting [modelKey]'s raw FR curve. */
    fun createBlankCustomProfile(
        modelKey: String,
        modelDisplayName: String,
        baseName: String,
    ): AutoEqProfile = AutoEqProfile(
        id = "custom_${modelKey}_${UUID.randomUUID().toString().take(8)}",
        name = uniqueNumberedCustomName(baseName),
        modelKey = modelKey,
        modelDisplayName = modelDisplayName,
        targetCurve = TargetCurve.CUSTOM,
        preampDb = 0.0,
        bands = emptyList(),
        sourceNote = "User flat 0 dB custom profile",
        isBuiltIn = false,
        rawResponsePointsDb = BuiltInEqCatalog.defaultForModel(modelKey).rawResponsePointsDb,
        targetResponsePointsDb = emptyList(),
        couplingClass = AcousticCouplingClass.fromModelKey(modelKey),
    )

    /** Returns a copy of [source] with [updatedBands] and safe preamp in place (never forks built-in presets). */
    fun withUpdatedBands(source: AutoEqProfile, updatedBands: List<PeqBand>): AutoEqProfile =
        source.copy(
            bands = updatedBands,
            preampDb = GraphicEqProjector.computeSafePreamp(updatedBands),
        )

    /** Generates a unique display name for a custom preset that does not collide with existing custom profiles. */
    fun uniqueCustomName(baseName: String, excludeId: String? = null): String {
        val cleanBase = baseName.trim().ifEmpty { "Custom PEQ" }
        val existing = synchronized(lock) {
            _state.value.customProfiles
                .asSequence()
                .filter { it.id != excludeId }
                .map { it.name.trim().lowercase(Locale.US) }
                .toSet()
        }
        if (cleanBase.lowercase(Locale.US) !in existing) return cleanBase
        var suffix = 2
        while ("$cleanBase $suffix".lowercase(Locale.US) in existing) {
            suffix++
        }
        return "$cleanBase $suffix"
    }

    fun setEnabled(enabled: Boolean) {
        val changed = synchronized(lock) {
            if (_state.value.enabled == enabled) return
            _state.update { it.copy(enabled = enabled, comparison = null) }
            true
        }
        if (changed) scheduleReconcile(immediateDisable = !enabled)
    }

    fun setBypassed(bypassed: Boolean) {
        val changed = synchronized(lock) {
            if (_state.value.bypassed == bypassed) return
            _state.update { it.copy(bypassed = bypassed, comparison = null) }
            true
        }
        if (changed) scheduleReconcile(immediateDisable = false)
    }

    /** Compare the unshaped signal only while the EQ screen explicitly requests it. */
    fun setComparingOriginal(active: Boolean) =
        setComparison(if (active) EqComparison.ORIGINAL else null)

    fun setComparison(mode: EqComparison?) {
        synchronized(lock) {
            val current = _state.value
            if (current.comparison == mode || (mode != null && !current.canCompareOriginal)) return
            if (mode is TemporaryEq &&
                (!current.airPodsConnected || !current.routedToAirPods || mode.profile.modelKey != current.matchedModelKey)
            ) return
            _state.value = current.copy(comparison = mode)
        }
        scheduleReconcile(immediateDisable = false)
    }

    fun toggleBypass() {
        synchronized(lock) {
            _state.update { it.copy(bypassed = !it.bypassed, comparison = null) }
        }
        scheduleReconcile(immediateDisable = false)
    }

    /**
     * Unified quick-toggle for Dashboard, Quick Settings, and notification actions.
     * Turning on enables and un-bypasses Auto-EQ; turning off sets bypass without tearing down
     * the attached audio backend. No-ops while [AutoEqUiState.inCallBypass] is active.
     */
    fun setQuickEnabled(active: Boolean) {
        val changed = synchronized(lock) {
            val current = _state.value
            if (current.inCallBypass) return
            val next = current.copy(enabled = active || current.enabled, bypassed = !active, comparison = null)
            if (next == current) return
            _state.value = next
            true
        }
        if (changed) scheduleReconcile(immediateDisable = false)
    }

    fun toggleQuick() {
        val changed = synchronized(lock) {
            val current = _state.value
            if (current.inCallBypass) return
            val isOn = current.enabled && !current.bypassed
            val next = current.copy(enabled = true, bypassed = isOn, comparison = null)
            if (next == current) return
            _state.value = next
            true
        }
        if (changed) scheduleReconcile(immediateDisable = false)
    }

    fun setAutoMatch(autoMatch: Boolean) {
        val changed = synchronized(lock) {
            if (_state.value.autoMatch == autoMatch) return
            _state.update { current ->
                val key = current.matchedModelKey
                current.copy(
                    autoMatch = autoMatch,
                    comparison = null,
                    manualForConnection = false,
                    activeProfile = if (autoMatch && key != null) matchProfile(current, key) else current.activeProfile,
                )
            }
            true
        }
        if (changed) {
            scheduleReconcile(immediateDisable = false)
            persist()
        }
    }

    fun setIntensityPercent(percent: Int) {
        val clamped = percent.coerceIn(0, 150)
        val changed = synchronized(lock) {
            if (_state.value.intensityPercent == clamped) return
            _state.update { it.copy(intensityPercent = clamped) }
            true
        }
        if (changed) scheduleReconcile(immediateDisable = false)
    }

    fun updateTilt(
        persistNow: Boolean = true,
        transform: (PersonalTiltConfig) -> PersonalTiltConfig,
    ) {
        val changed = synchronized(lock) {
            val nextTilt = transform(_state.value.tilt).sanitized()
            if (_state.value.tilt == nextTilt) return
            _state.update { it.copy(tilt = nextTilt) }
            true
        }
        if (changed) {
            scheduleReconcile(immediateDisable = false)
            if (persistNow) persist()
        }
    }

    fun setEngineMode(mode: EqEngineMode) {
        val changed = synchronized(lock) {
            if (_state.value.engineMode == mode) return
            _state.update { it.copy(engineMode = mode, comparison = null) }
            true
        }
        if (changed) scheduleReconcile(immediateDisable = true)
    }

    private fun AutoEqUiState.remember(profile: AutoEqProfile): Map<String, String> =
        if (airPodsConnected && matchedModelKey != profile.modelKey) modelProfileSelection
        else modelProfileSelection + (profile.modelKey to profile.id)

    fun selectProfile(profile: AutoEqProfile) {
        var profileChanged = false
        var selectionChanged = false
        synchronized(lock) {
            val current = _state.value
            val resolved = if (profile.isBuiltIn) {
                resolveBuiltInProfile(profile.id, current.builtInOverrides) ?: profile
            } else {
                current.customProfiles.find { it.id == profile.id } ?: profile
            }
            profileChanged = current.activeProfile != resolved || current.autoMatchOnHold
            val updatedMap = current.remember(resolved)
            selectionChanged = updatedMap != current.modelProfileSelection
            if (!profileChanged && !selectionChanged) return
            _state.value = current.copy(
                activeProfile = resolved,
                modelProfileSelection = updatedMap,
                comparison = current.comparison.takeUnless { profileChanged },
                manualForConnection = current.autoMatchOnHold ||
                    (current.airPodsConnected && resolved.modelKey != current.matchedModelKey),
            )
        }
        if (profileChanged) {
            scheduleReconcile(immediateDisable = false)
        }
        if (profileChanged || selectionChanged) {
            persist()
        }
    }

    fun beginDragEdit() {
        synchronized(lock) {
            if (pendingDragSnapshot == null) {
                pendingDragSnapshot = captureSnapshotLocked(EqUndoAction.BAND_DRAGGED)
            }
        }
    }

    fun endDragEdit() {
        var shouldPersist = false
        synchronized(lock) {
            val snapshot = pendingDragSnapshot
            pendingDragSnapshot = null
            if (snapshot != null && snapshot.activeProfile != _state.value.activeProfile) {
                pushUndoLocked(snapshot)
                _state.update {
                    it.copy(
                        canUndo = undoStack.isNotEmpty(),
                        lastUndoAction = undoStack.lastOrNull()?.action,
                    )
                }
                shouldPersist = true
            }
        }
        if (shouldPersist) persist()
    }

    fun updateActiveProfileBands(
        profile: AutoEqProfile,
        persistNow: Boolean = true,
        recordUndo: Boolean = true,
        action: EqUndoAction = EqUndoAction.BAND_EDITED,
    ) {
        synchronized(lock) {
            if (recordUndo) {
                pushUndoLocked(captureSnapshotLocked(action))
            }
            _state.update { current ->
                val updatedCustom: List<AutoEqProfile>
                val updatedOverrides: Map<String, BuiltInProfileOverride>
                if (profile.isBuiltIn) {
                    updatedCustom = current.customProfiles
                    val factory = BuiltInEqCatalog.byId(profile.id)
                    updatedOverrides = if (factory != null && profile.bands == factory.bands) {
                        current.builtInOverrides - profile.id
                    } else {
                        current.builtInOverrides + (
                            profile.id to BuiltInProfileOverride(
                                bands = profile.bands,
                                preampDb = profile.preampDb,
                            )
                            )
                    }
                } else {
                    updatedOverrides = current.builtInOverrides
                    updatedCustom = if (current.customProfiles.any { it.id == profile.id }) {
                        current.customProfiles.map { if (it.id == profile.id) profile else it }
                    } else {
                        current.customProfiles + profile
                    }
                }
                val updatedMap = current.remember(profile)
                current.copy(
                    activeProfile = profile,
                    customProfiles = updatedCustom,
                    builtInOverrides = updatedOverrides,
                    modelProfileSelection = updatedMap,
                    canUndo = undoStack.isNotEmpty(),
                    lastUndoAction = undoStack.lastOrNull()?.action,
                )
            }
        }
        scheduleReconcile(immediateDisable = false)
        if (persistNow && recordUndo) persist()
    }

    fun undo(): Boolean {
        val undone = synchronized(lock) {
            pendingDragSnapshot = null
            val snapshot = if (undoStack.isNotEmpty()) undoStack.removeLast() else return false
            _state.update { current ->
                current.copy(
                    activeProfile = snapshot.activeProfile,
                    comparison = null,
                    customProfiles = snapshot.customProfiles,
                    builtInOverrides = snapshot.builtInOverrides,
                    modelProfileSelection = snapshot.modelProfileSelection,
                    canUndo = undoStack.isNotEmpty(),
                    lastUndoAction = undoStack.lastOrNull()?.action,
                )
            }
            true
        }
        if (undone) {
            scheduleReconcile(immediateDisable = false)
            persist()
        }
        return undone
    }

    /** Restores the currently active built-in profile to its factory catalog bands without switching curves. */
    fun restoreActiveBuiltInToFactory(): Boolean {
        val changed = synchronized(lock) {
            pendingDragSnapshot = null
            val current = _state.value
            if (!current.activeProfile.isBuiltIn) return false
            val factory = BuiltInEqCatalog.byId(current.activeProfile.id) ?: return false
            if (current.activeProfile.id !in current.builtInOverrides &&
                current.activeProfile.bands == factory.bands
            ) {
                return false
            }
            pushUndoLocked(captureSnapshotLocked(EqUndoAction.PROFILE_RESET))
            val updatedOverrides = current.builtInOverrides - factory.id
            _state.update {
                it.copy(
                    activeProfile = factory,
                    comparison = null,
                    builtInOverrides = updatedOverrides,
                    canUndo = undoStack.isNotEmpty(),
                    lastUndoAction = undoStack.lastOrNull()?.action,
                )
            }
            true
        }
        if (changed) {
            scheduleReconcile(immediateDisable = false)
            persist()
        }
        return changed
    }

    fun resetToDefault(modelKey: String? = null) {
        val changed = synchronized(lock) {
            pendingDragSnapshot = null
            val current = _state.value
            val targetModelKey = modelKey ?: current.activeProfile.modelKey
            val builtIn = BuiltInEqCatalog.defaultForModel(targetModelKey)
            if (current.activeProfile == builtIn && builtIn.id !in current.builtInOverrides) return
            pushUndoLocked(captureSnapshotLocked(EqUndoAction.PROFILE_RESET))
            val customModelId = "custom_$targetModelKey"
            val cleanedCustom = if (current.activeProfile.id == customModelId) {
                current.customProfiles.filterNot { it.id == customModelId }
            } else {
                current.customProfiles
            }
            val cleanedOverrides = current.builtInOverrides - builtIn.id
            val updatedMap = current.remember(builtIn)
            _state.update {
                it.copy(
                    activeProfile = builtIn,
                    comparison = null,
                    customProfiles = cleanedCustom,
                    builtInOverrides = cleanedOverrides,
                    modelProfileSelection = updatedMap,
                    canUndo = undoStack.isNotEmpty(),
                    lastUndoAction = undoStack.lastOrNull()?.action,
                )
            }
            true
        }
        if (changed) {
            scheduleReconcile(immediateDisable = false)
            persist()
        }
    }

    fun addCustomProfile(profile: AutoEqProfile) {
        synchronized(lock) {
            val normalized = profile.copy(isBuiltIn = false, targetCurve = TargetCurve.CUSTOM)
            _state.update { current ->
                val updatedCustom = if (current.customProfiles.any { it.id == normalized.id }) {
                    current.customProfiles.map { if (it.id == normalized.id) normalized else it }
                } else {
                    current.customProfiles + normalized
                }
                val updatedMap = current.remember(normalized)
                current.copy(
                    customProfiles = updatedCustom,
                    activeProfile = normalized,
                    comparison = null,
                    manualForConnection = current.autoMatchOnHold ||
                        (current.airPodsConnected && normalized.modelKey != current.matchedModelKey),
                    modelProfileSelection = updatedMap,
                )
            }
        }
        scheduleReconcile(immediateDisable = false)
        persist()
    }

    /** Renames a user custom preset. Built-in presets are immutable and cannot be renamed. */
    fun renameCustomProfile(id: String, newName: String): Boolean {
        val trimmed = newName.trim().take(48)
        if (trimmed.isEmpty()) return false
        var renamed = false
        synchronized(lock) {
            _state.update { current ->
                val target = current.customProfiles.find { it.id == id }
                if (target == null || target.isBuiltIn) return@update current
                val updatedProfile = target.copy(name = trimmed)
                renamed = true
                current.copy(
                    customProfiles = current.customProfiles.map { if (it.id == id) updatedProfile else it },
                    activeProfile = if (current.activeProfile.id == id) updatedProfile else current.activeProfile,
                )
            }
        }
        if (renamed) persist()
        return renamed
    }

    /** Deletes a user custom preset and falls back to its [AutoEqProfile.modelKey] default if active. */
    fun deleteCustomProfile(id: String) {
        var deleted = false
        synchronized(lock) {
            _state.update { current ->
                val target = current.customProfiles.find { it.id == id }
                if (target == null || target.isBuiltIn) return@update current
                deleted = true
                val remaining = current.customProfiles.filterNot { it.id == id }
                val nextActive = if (current.activeProfile.id == id) {
                    val defaultFactory = BuiltInEqCatalog.defaultForModel(target.modelKey)
                    resolveBuiltInProfile(defaultFactory.id, current.builtInOverrides) ?: defaultFactory
                } else {
                    current.activeProfile
                }
                val cleanedMap = current.modelProfileSelection.filterValues { it != id }
                current.copy(
                    customProfiles = remaining,
                    activeProfile = nextActive,
                    comparison = current.comparison.takeUnless { current.activeProfile.id == id },
                    modelProfileSelection = cleanedMap,
                )
            }
        }
        if (deleted) {
            scheduleReconcile(immediateDisable = false)
            persist()
        }
    }

    private fun matchProfile(current: AutoEqUiState, key: String): AutoEqProfile {
        val remembered = current.modelProfileSelection[key]?.let { id ->
            current.customProfiles.find { it.id == id } ?: resolveBuiltInProfile(id, current.builtInOverrides)
        }
        if (remembered?.modelKey == key) return remembered
        val factory = BuiltInEqCatalog.defaultForModel(key)
        return resolveBuiltInProfile(factory.id, current.builtInOverrides) ?: factory
    }

    fun onAirPodsConnectionChanged(
        connected: Boolean,
        eqModelKey: String?,
        preview: Boolean = false,
        deviceId: String? = eqModelKey,
        pairChanged: Boolean = false,
    ) {
        val reattach = synchronized(lock) {
            val current = _state.value
            if (preview && profileBeforeDemo == null) profileBeforeDemo = current.activeProfile
            val live = connected && !preview
            val key = eqModelKey?.takeIf { BuiltInEqCatalog.forModel(it).isNotEmpty() }
            val physicalId = deviceId.takeIf { live }
            val nextKey = key.takeIf { live }
            val changedRoute = pairChanged || physicalId != current.connectedDeviceId || nextKey != current.matchedModelKey ||
                live != current.airPodsConnected || preview
            val manual = current.manualForConnection && !changedRoute
            val matched = if (key != null && (preview || (live && current.autoMatch && !manual))) {
                matchProfile(current, key)
            } else {
                profileBeforeDemo ?: current.activeProfile
            }
            val resetHistory = pairChanged || matched.modelKey != current.activeProfile.modelKey || preview || profileBeforeDemo != null
            if (!preview) profileBeforeDemo = null
            if (resetHistory) {
                pendingDragSnapshot = null
                undoStack.clear()
            }
            val next = current.copy(
                comparison = current.comparison.takeUnless { changedRoute || matched != current.activeProfile },
                airPodsConnected = live,
                connectionStateKnown = true,
                connectedDeviceId = physicalId,
                matchedModelKey = nextKey,
                manualForConnection = manual,
                routedToAirPods = live && current.routedToAirPods,
                activeProfile = matched,
                canUndo = undoStack.isNotEmpty(),
                lastUndoAction = undoStack.lastOrNull()?.action,
            )
            val replaceBackend = pairChanged && current.airPodsConnected && live
            if (next == current && !replaceBackend) return
            _state.value = next
            replaceBackend
        }
        if (reattach) retryEngine()
        else scheduleReconcile(immediateDisable = !connected || _state.value.autoMatchOnHold)
    }

    fun onAudioRouteChanged(routedToAirPods: Boolean) {
        val changed = synchronized(lock) {
            val prev = _state.value
            if (prev.audioRouteKnown && prev.routedToAirPods == routedToAirPods) return
            _state.value = prev.copy(
                routedToAirPods = routedToAirPods,
                audioRouteKnown = true,
                comparison = null,
                manualForConnection = prev.manualForConnection && routedToAirPods,
                activeProfile = if (!routedToAirPods && prev.autoMatch && prev.manualForConnection &&
                    prev.matchedModelKey != null
                ) matchProfile(prev, prev.matchedModelKey) else prev.activeProfile,
            )
            true
        }
        if (changed) {
            scheduleReconcile(immediateDisable = !routedToAirPods)
        }
    }

    fun onPlaybackStateChanged(mediaPlaying: Boolean, inCall: Boolean) {
        val changed = synchronized(lock) {
            val prev = _state.value
            if (prev.mediaPlaying == mediaPlaying && prev.inCallBypass == inCall) return
            _state.value = prev.copy(
                mediaPlaying = mediaPlaying,
                inCallBypass = inCall,
                comparison = prev.comparison.takeUnless { inCall },
            )
            true
        }
        // Immediate bypass the millisecond a call/VoIP session activates
        if (changed) scheduleReconcile(immediateDisable = inCall)
    }

    fun onSessionOpened(sessionId: Int, packageName: String? = null) {
        if (sessionId <= 0) return
        val changed = synchronized(lock) {
            val pkg = packageName?.trim()?.takeIf(String::isNotBlank)
            val differentOwner = pkg != null && openSessionPackages.put(sessionId, pkg) != pkg
            (openSessions.add(sessionId) || differentOwner).also { if (it) cancelSessionComparisonLocked() }
        }
        if (changed) scheduleReconcile(immediateDisable = false)
    }

    fun onSessionClosed(sessionId: Int) {
        if (sessionId <= 0) return
        val removed = synchronized(lock) {
            openSessionPackages.remove(sessionId)
            openSessions.remove(sessionId).also { if (it) cancelSessionComparisonLocked() }
        }
        if (removed) {
            scheduleReconcile(immediateDisable = true)
        }
    }

    private fun eligibleSessionsLocked(state: AutoEqUiState): Set<Int> =
        openSessions.filterTo(mutableSetOf()) { id ->
            val pkg = openSessionPackages[id]
            pkg != "com.podspaw" && pkg !in state.bypassedPackages
        }

    private fun cancelSessionComparisonLocked() {
        if (_state.value.engineMode == EqEngineMode.SESSION && _state.value.comparingOriginal) {
            _state.update { it.copy(comparison = null) }
        }
    }

    fun setSystemBypass(reason: String, active: Boolean) {
        val changed = synchronized(lock) {
            val prev = _state.value.systemBypassReasons
            val next = if (active) prev + reason else prev - reason
            if (prev == next) return
            _state.update { it.copy(systemBypassReasons = next, comparison = null) }
            true
        }
        if (changed) scheduleReconcile(immediateDisable = active)
    }

    fun releaseAllBackends() {
        scheduleReleaseAll()
    }

    /** Retire the live readout before releasing the effects, including during a retry. */
    private fun markDetachedLocked() {
        _state.update {
            val detachedStatus = when (it.engineStatus) {
                is AutoEqEngineStatus.Active, AutoEqEngineStatus.DegradedLegacyFallback,
                is AutoEqEngineStatus.EngineFailed -> AutoEqEngineStatus.Standby()
                else -> it.engineStatus
            }
            it.copy(
                comparison = null,
                projectedComparison = null,
                usingSmartHeadroom = false,
                engineStatus = detachedStatus,
            )
        }
    }

    /**
     * Releases existing (including failed) backends and re-attaches/re-applies the active profile.
     */
    fun retryEngine() {
        DynamicsEqEngine.clearCachedBandCount()
        val shouldLaunch = synchronized(lock) {
            markDetachedLocked()
            pendingReleaseAll = false
            pendingRetryRelease = true
            pendingReconcile = true
            pendingImmediateDisable = false
            if (workerRunning) {
                false
            } else {
                workerRunning = true
                true
            }
        }
        if (shouldLaunch) launchWorker()
    }

    private fun onBackendHealthChanged() {
        val shouldLaunch = synchronized(lock) {
            if (pendingReleaseAll) return
            _state.update { it.copy(comparison = null) }
            // A regained effect can have stale bands. Re-evaluate the negotiated layout too.
            pendingReconcile = true
            if (workerRunning) {
                false
            } else {
                workerRunning = true
                true
            }
        }
        if (shouldLaunch) launchWorker()
    }

    private fun scheduleReconcile(immediateDisable: Boolean) {
        val shouldLaunch = synchronized(lock) {
            pendingReleaseAll = false
            pendingReconcile = true
            if (immediateDisable) pendingImmediateDisable = true
            if (workerRunning) {
                false
            } else {
                workerRunning = true
                true
            }
        }
        if (shouldLaunch) launchWorker()
    }

    private fun scheduleReleaseAll() {
        val shouldLaunch = synchronized(lock) {
            markDetachedLocked()
            pendingRetryRelease = false
            pendingReconcile = false
            pendingImmediateDisable = false
            pendingReleaseAll = true
            if (workerRunning) {
                false
            } else {
                workerRunning = true
                true
            }
        }
        if (shouldLaunch) launchWorker()
    }

    private fun launchWorker() {
        workerScope.launch {
            try {
                drainWorkerLoop()
            } finally {
                val relaunch = synchronized(lock) {
                    if (pendingReconcile || pendingReleaseAll || pendingRetryRelease) {
                        true
                    } else {
                        workerRunning = false
                        false
                    }
                }
                if (relaunch) launchWorker()
            }
        }
    }

    private enum class WorkerAction {
        RELEASE_ALL,
        RECONCILE,
    }

    private fun drainWorkerLoop() {
        while (true) {
            val action: WorkerAction
            val immediateDisable: Boolean
            val snapshot: AutoEqUiState
            val sessionsSnapshot: Set<Int>

            synchronized(lock) {
                when {
                    pendingReleaseAll -> {
                        pendingReleaseAll = false
                        action = WorkerAction.RELEASE_ALL
                        immediateDisable = true
                        snapshot = _state.value
                        sessionsSnapshot = emptySet()
                    }
                    pendingRetryRelease -> {
                        pendingRetryRelease = false
                        action = WorkerAction.RELEASE_ALL
                        immediateDisable = true
                        snapshot = _state.value
                        sessionsSnapshot = emptySet()
                    }
                    pendingReconcile -> {
                        pendingReconcile = false
                        action = WorkerAction.RECONCILE
                        immediateDisable = pendingImmediateDisable
                        pendingImmediateDisable = false
                        snapshot = _state.value
                        sessionsSnapshot = eligibleSessionsLocked(snapshot)
                    }
                    else -> return
                }
            }

            when (action) {
                WorkerAction.RELEASE_ALL -> releaseAllBackendsOnWorker(snapshot)
                WorkerAction.RECONCILE -> reconcileOnWorker(snapshot, sessionsSnapshot, immediateDisable)
            }
        }
    }

    private fun targetSessionsFor(s: AutoEqUiState, openSessionsSnapshot: Set<Int>): Set<Int> = when (s.engineMode) {
        EqEngineMode.GLOBAL -> if (s.shouldAttachBackend) setOf(0) else emptySet()
        EqEngineMode.SESSION -> if (s.shouldAttachBackend) openSessionsSnapshot else emptySet()
    }

    private fun computeEngineStatus(s: AutoEqUiState, targetSessions: Set<Int>): AutoEqEngineStatus = when {
        !s.enabled -> AutoEqEngineStatus.Disabled
        s.inCallBypass -> AutoEqEngineStatus.YieldedForCall
        s.systemBypassReasons.isNotEmpty() -> AutoEqEngineStatus.Bypassed
        s.bypassed || s.autoMatchOnHold -> AutoEqEngineStatus.Bypassed
        s.connectionStateKnown && !s.airPodsConnected -> AutoEqEngineStatus.Standby(otherOutput = false)
        s.audioRouteKnown && !s.routedToAirPods -> AutoEqEngineStatus.Standby(otherOutput = true)
        !s.shouldAttachBackend -> AutoEqEngineStatus.Standby(otherOutput = false)
        s.engineMode == EqEngineMode.SESSION && targetSessions.isEmpty() -> AutoEqEngineStatus.WaitingForPlayer
        else -> {
            val activeBackends = targetSessions.mapNotNull { backends[it] }
            val healthyBackends = activeBackends.filter {
                it.health != EqBackendHealth.FAILED && it.health != EqBackendHealth.RELEASED
            }
            when {
                activeBackends.isEmpty() ->
                    AutoEqEngineStatus.EngineFailed("No audio effect backend attached")
                // In SESSION mode, keep active if at least one session is healthy (stale dead session resilience).
                healthyBackends.isEmpty() -> {
                    val reason = activeBackends.firstOrNull()?.failureReason
                    AutoEqEngineStatus.EngineFailed(reason)
                }
                healthyBackends.any { it.health == EqBackendHealth.DEGRADED_LEGACY_FALLBACK } ->
                    AutoEqEngineStatus.DegradedLegacyFallback
                else -> {
                    val bands = healthyBackends.minOfOrNull { it.activeBandCount }?.takeIf { it > 0 }
                        ?: GraphicEqProjector.BAND_COUNT
                    AutoEqEngineStatus.Active(bands)
                }
            }
        }
    }

    private fun reconcileOnWorker(
        s: AutoEqUiState,
        openSessionsSnapshot: Set<Int>,
        immediateDisable: Boolean,
    ) {
        val temporary = (s.comparison as? TemporaryEq)?.takeIf { s.canCompareOriginal }
        val shouldApply = s.isEffectivelyActive ||
            (temporary != null && !temporary.preampOnly && temporary.profile.bands.isNotEmpty())
        val targetSessions = targetSessionsFor(s, openSessionsSnapshot)
        val profile = temporary?.profile ?: s.activeProfile
        val intensity = if (temporary == null) s.intensityPercent else 100
        val tone = if (temporary == null) s.tilt else PersonalTiltConfig(smartHeadroom = false)

        val sources = mutableMapOf<Int, GraphicEqProjector.ProjectedEq>()
        fun source(rate: Int) = sources.getOrPut(rate) {
            GraphicEqProjector.project(profile, intensity, tone, sampleRate = rate.toDouble())
        }

        for (id in backends.keys - targetSessions) {
            val backend = backends.remove(id) ?: continue
            backend.setOnHealthChanged(null)
            if (backend.health != EqBackendHealth.FAILED) backend.applyImmediate(source(backend.sampleRateHz), false)
            backend.release()
        }

        var displayed: GraphicEqProjector.ProjectedEq? = null
        var displayRate = 48000
        var displayingLegacy = false
        for (id in targetSessions) {
            val backend = if (shouldApply) {
                backends.getOrPut(id) {
                    backendFactory(id).also { it.setOnHealthChanged { onBackendHealthChanged() } }
                }
            } else {
                backends[id] ?: continue
            }
            val health = backend.health
            if (health == EqBackendHealth.FAILED || health == EqBackendHealth.RELEASED) continue
            val legacy = health == EqBackendHealth.DEGRADED_LEGACY_FALLBACK
            val projected = backend.projectionFor(source(backend.sampleRateHz))
            when {
                temporary != null && legacy -> backend.applyImmediate(projected, false)
                shouldApply -> backend.apply(projected, true, null)
                immediateDisable || s.inCallBypass || s.systemBypassReasons.isNotEmpty() ->
                    backend.applyImmediate(projected, false)
                else -> backend.apply(
                    projected, false,
                    if (legacy) null else s.comparisonPreampDb(projected.preampDb, projected.kWeightedLoudnessDeltaDb),
                )
            }
            if (backend.health != health) continue // The callback schedules a fresh projection.
            // Mixed sessions use their own gains. Report the least capable active path.
            if (displayed == null || (legacy && !displayingLegacy) ||
                (legacy == displayingLegacy && projected.bandGainsDb.size < displayed.bandGainsDb.size)
            ) {
                displayed = projected
                displayRate = backend.sampleRateHz
                displayingLegacy = legacy
            }
        }

        val status = computeEngineStatus(s, targetSessions)
        val effective = displayed ?: GraphicEqProjector.resampleToBandCount(
            source(48000), GraphicEqProjector.BAND_COUNT, smartHeadroom = false,
        )
        val nextPreampDb = effective.preampDb
        synchronized(lock) {
            if (pendingReleaseAll || pendingRetryRelease) return
            // A worker can see a changed backend before the asynchronous health callback arrives.
            // A comparison may have left the now-legacy path flat. Reapply the saved profile once.
            if (s.comparison != null && _state.value.comparison == s.comparison &&
                status !is AutoEqEngineStatus.Active
            ) {
                markDetachedLocked()
                pendingReconcile = true
                return
            }
            _state.update {
                if (it.comparison != s.comparison) return@update it
                it.copy(
                    activeSessionsCount = openSessionsSnapshot.size,
                    engineStatus = status,
                    projectedComparison = s.comparison,
                    projectedPreampDb = nextPreampDb,
                    projectedStrictPreampDb = effective.strictPreampDb,
                    projectedLoudnessDeltaDb = effective.kWeightedLoudnessDeltaDb,
                    activeBandCount = effective.bandGainsDb.size,
                    projectedSampleRateHz = displayRate,
                    usingSmartHeadroom = effective.smartHeadroom,
                )
            }
        }

        val logLine = "mode=${s.engineMode} active=$shouldApply profile=${profile.id} " +
            "intensity=$intensity% tilt=${tone.spectralTiltDbPerOct} " +
            "preamp=${String.format(Locale.US, "%.1f", nextPreampDb)}dB status=$status"
        if (logLine != lastLoggedStatusLine) {
            lastLoggedStatusLine = logLine
            DiagnosticsLog.log("AutoEq", logLine)
        }
    }

    private fun releaseAllBackendsOnWorker(snapshot: AutoEqUiState) {
        if (backends.isEmpty()) return
        val flat = GraphicEqProjector.project(snapshot.activeProfile, 0)
        backends.values.forEach { backend ->
            backend.setOnHealthChanged(null)
            if (backend.health != EqBackendHealth.FAILED) {
                backend.applyImmediate(flat, false)
            }
            backend.release()
        }
        backends.clear()
    }
}
