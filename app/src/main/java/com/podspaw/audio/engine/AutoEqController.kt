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

@Immutable
data class AutoEqUiState(
    val enabled: Boolean = true,
    val autoMatch: Boolean = true,
    val bypassed: Boolean = false,
    /** Screen-scoped audition. Never saved in EqProfileStore or AppSettings. */
    val comparingOriginal: Boolean = false,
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
    val routedToAirPods: Boolean = false,
    val audioRouteKnown: Boolean = false,
    val activeSessionsCount: Int = 0,
    val engineStatus: AutoEqEngineStatus = AutoEqEngineStatus.Standby(),
    val projectedPreampDb: Double = -1.6,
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
    /**
     * Whether a backend should remain attached to the audio HAL right now (stays `true` during
     * A/B bypass and voice-call yield so mute/unmute is click-free and instantaneous without
     * tearing down and re-creating `DynamicsProcessing`).
     */
    val shouldAttachBackend: Boolean
        get() {
            if (!enabled) return false
            if (audioRouteKnown) {
                return routedToAirPods && (!connectionStateKnown || airPodsConnected)
            }
            return airPodsConnected
        }

    private val processingRequested: Boolean
        get() = shouldAttachBackend && !bypassed && !inCallBypass && systemBypassReasons.isEmpty()

    val canCompareOriginal: Boolean
        get() = processingRequested && engineStatus is AutoEqEngineStatus.Active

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
    private var pendingHealthCheck: Boolean = false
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
            val nextBase = current.copy(
                enabled = enabled ?: current.enabled,
                bypassed = bypassed ?: current.bypassed,
                comparingOriginal = false,
                autoMatch = autoMatch ?: current.autoMatch,
                intensityPercent = intensityPercent?.coerceIn(0, 150) ?: current.intensityPercent,
                engineMode = engineMode ?: current.engineMode,
                activeProfile = resolvedProfile,
                customProfiles = nextCustomProfiles,
                builtInOverrides = nextBuiltInOverrides,
                modelProfileSelection = nextModelProfileSelection,
                tilt = nextTilt,
                bypassedPackages = nextBypassedPackages,
                canUndo = false,
                lastUndoAction = null,
            )
            undoStack.clear()
            pendingDragSnapshot = null
            val next = if (!nextBase.shouldAttachBackend) {
                val proj = GraphicEqProjector.project(
                    nextBase.activeProfile,
                    nextBase.intensityPercent,
                    nextBase.tilt,
                )
                nextBase.copy(
                    engineStatus = computeEngineStatus(nextBase, targetSessions = emptySet()),
                    projectedPreampDb = proj.preampDb,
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
        return factory.copy(
            bands = override.bands,
            preampDb = override.preampDb,
        )
    }

    /** Returns the 4 built-in profiles for [modelKey] with any local in-place overrides applied. */
    fun builtInProfilesForModel(modelKey: String): List<AutoEqProfile> {
        val overrides = _state.value.builtInOverrides
        return BuiltInEqCatalog.forModel(modelKey).map { factory ->
            val override = overrides[factory.id]
            if (override != null) {
                factory.copy(bands = override.bands, preampDb = override.preampDb)
            } else {
                factory
            }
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
            _state.update { it.copy(enabled = enabled, comparingOriginal = false) }
            true
        }
        if (changed) scheduleReconcile(immediateDisable = !enabled)
    }

    fun setBypassed(bypassed: Boolean) {
        val changed = synchronized(lock) {
            if (_state.value.bypassed == bypassed) return
            _state.update { it.copy(bypassed = bypassed, comparingOriginal = false) }
            true
        }
        if (changed) scheduleReconcile(immediateDisable = false)
    }

    /** Compare the unshaped signal only while the EQ screen explicitly requests it. */
    fun setComparingOriginal(active: Boolean) {
        synchronized(lock) {
            val current = _state.value
            if (current.comparingOriginal == active || (active && !current.canCompareOriginal)) return
            _state.value = current.copy(comparingOriginal = active)
        }
        scheduleReconcile(immediateDisable = false)
    }

    fun toggleBypass() {
        synchronized(lock) {
            _state.update { it.copy(bypassed = !it.bypassed, comparingOriginal = false) }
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
            val next = current.copy(enabled = active || current.enabled, bypassed = !active, comparingOriginal = false)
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
            val next = current.copy(enabled = true, bypassed = isOn, comparingOriginal = false)
            if (next == current) return
            _state.value = next
            true
        }
        if (changed) scheduleReconcile(immediateDisable = false)
    }

    fun setAutoMatch(autoMatch: Boolean) {
        val changed = synchronized(lock) {
            if (_state.value.autoMatch == autoMatch) return
            _state.update { it.copy(autoMatch = autoMatch) }
            true
        }
        if (changed) scheduleReconcile(immediateDisable = false)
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
            _state.update { it.copy(engineMode = mode, comparingOriginal = false) }
            true
        }
        if (changed) scheduleReconcile(immediateDisable = true)
    }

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
            profileChanged = current.activeProfile != resolved
            selectionChanged = current.modelProfileSelection[resolved.modelKey] != resolved.id
            if (!profileChanged && !selectionChanged) return
            val updatedMap = current.modelProfileSelection + (resolved.modelKey to resolved.id)
            _state.value = current.copy(
                activeProfile = resolved,
                modelProfileSelection = updatedMap,
                comparingOriginal = current.comparingOriginal && !profileChanged,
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
                val updatedMap = current.modelProfileSelection + (profile.modelKey to profile.id)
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
            val updatedMap = current.modelProfileSelection + (builtIn.modelKey to builtIn.id)
            _state.update {
                it.copy(
                    activeProfile = builtIn,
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
                val updatedMap = current.modelProfileSelection + (normalized.modelKey to normalized.id)
                current.copy(
                    customProfiles = updatedCustom,
                    activeProfile = normalized,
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
                    modelProfileSelection = cleanedMap,
                )
            }
        }
        if (deleted) {
            scheduleReconcile(immediateDisable = false)
            persist()
        }
    }

    fun onAirPodsConnectionChanged(connected: Boolean, eqModelKey: String?, preview: Boolean = false) {
        val changed = synchronized(lock) {
            val current = _state.value
            if (preview && profileBeforeDemo == null) profileBeforeDemo = current.activeProfile
            val matched = if ((connected || preview) && current.autoMatch && eqModelKey != null) {
                val rememberedId = current.modelProfileSelection[eqModelKey]
                val remembered = rememberedId?.let { id ->
                    current.customProfiles.find { it.id == id }
                        ?: resolveBuiltInProfile(id, current.builtInOverrides)
                }
                val defaultFactory = BuiltInEqCatalog.defaultForModel(eqModelKey)
                remembered ?: resolveBuiltInProfile(defaultFactory.id, current.builtInOverrides) ?: defaultFactory
            } else {
                profileBeforeDemo ?: current.activeProfile
            }
            if (!preview) profileBeforeDemo = null
            val next = current.copy(
                comparingOriginal = current.comparingOriginal && connected && !preview && matched == current.activeProfile,
                airPodsConnected = connected && !preview,
                connectionStateKnown = true,
                routedToAirPods = if (connected && !preview) current.routedToAirPods else false,
                activeProfile = matched,
            )
            if (next == current) return
            _state.value = next
            true
        }
        if (changed) {
            // Immediate bypass on disconnect so audio never carries stale AirPods EQ
            scheduleReconcile(immediateDisable = !connected)
        }
    }

    fun onAudioRouteChanged(routedToAirPods: Boolean) {
        val changed = synchronized(lock) {
            val prev = _state.value
            if (prev.audioRouteKnown && prev.routedToAirPods == routedToAirPods) return
            _state.value = prev.copy(routedToAirPods = routedToAirPods, audioRouteKnown = true, comparingOriginal = false)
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
                comparingOriginal = prev.comparingOriginal && !inCall,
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
            _state.update { it.copy(comparingOriginal = false) }
        }
    }

    fun setSystemBypass(reason: String, active: Boolean) {
        val changed = synchronized(lock) {
            val prev = _state.value.systemBypassReasons
            val next = if (active) prev + reason else prev - reason
            if (prev == next) return
            _state.update { it.copy(systemBypassReasons = next, comparingOriginal = false) }
            true
        }
        if (changed) scheduleReconcile(immediateDisable = active)
    }

    fun releaseAllBackends() {
        scheduleReleaseAll()
    }

    /**
     * Releases existing (including failed) backends and re-attaches/re-applies the active profile.
     */
    fun retryEngine() {
        DynamicsEqEngine.clearCachedBandCount()
        val shouldLaunch = synchronized(lock) {
            _state.update { it.copy(comparingOriginal = false) }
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
            if (_state.value.comparingOriginal) {
                _state.update { it.copy(comparingOriginal = false) }
                pendingReconcile = true
            }
            pendingHealthCheck = true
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
            _state.update { it.copy(comparingOriginal = false) }
            pendingRetryRelease = false
            pendingReconcile = false
            pendingImmediateDisable = false
            pendingHealthCheck = false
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
                    if (pendingReconcile || pendingReleaseAll || pendingRetryRelease || pendingHealthCheck) {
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
        HEALTH_CHECK,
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
                        pendingHealthCheck = false
                        action = WorkerAction.RECONCILE
                        immediateDisable = pendingImmediateDisable
                        pendingImmediateDisable = false
                        snapshot = _state.value
                        sessionsSnapshot = eligibleSessionsLocked(snapshot)
                    }
                    pendingHealthCheck -> {
                        pendingHealthCheck = false
                        action = WorkerAction.HEALTH_CHECK
                        immediateDisable = false
                        snapshot = _state.value
                        sessionsSnapshot = eligibleSessionsLocked(snapshot)
                    }
                    else -> return
                }
            }

            when (action) {
                WorkerAction.RELEASE_ALL -> releaseAllBackendsOnWorker(snapshot)
                WorkerAction.RECONCILE -> reconcileOnWorker(snapshot, sessionsSnapshot, immediateDisable)
                WorkerAction.HEALTH_CHECK -> refreshBackendHealthOnWorker(snapshot, sessionsSnapshot)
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
        s.bypassed -> AutoEqEngineStatus.Bypassed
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

    private fun refreshBackendHealthOnWorker(
        s: AutoEqUiState,
        openSessionsSnapshot: Set<Int>,
    ) {
        val targetSessions = targetSessionsFor(s, openSessionsSnapshot)
        val status = computeEngineStatus(s, targetSessions)
        val changed = synchronized(lock) {
            val current = _state.value
            if (current.engineStatus == status) {
                false
            } else {
                _state.value = current.copy(engineStatus = status)
                true
            }
        }
        if (changed) {
            DiagnosticsLog.log("AutoEq", "backend health changed status=$status")
        }
    }

    private fun reconcileOnWorker(
        s: AutoEqUiState,
        openSessionsSnapshot: Set<Int>,
        immediateDisable: Boolean,
    ) {
        val shouldApply = s.isEffectivelyActive
        val targetSessions = targetSessionsFor(s, openSessionsSnapshot)

        val stale = backends.keys - targetSessions
        val projected: GraphicEqProjector.ProjectedEq? = if (targetSessions.isNotEmpty() || stale.isNotEmpty()) {
            GraphicEqProjector.project(s.activeProfile, s.intensityPercent, s.tilt)
        } else {
            null
        }

        // Release backends ONLY when detached (disconnect, speaker/other output, disabled, mode change, session close)
        for (id in stale) {
            val backend = backends.remove(id) ?: continue
            backend.setOnHealthChanged(null)
            if (backend.health != EqBackendHealth.FAILED && projected != null) {
                backend.applyImmediate(projected, false)
            }
            backend.release()
        }

        if (projected != null) {
            val matchPreview = s.comparingOriginal && s.canCompareOriginal && s.tilt.loudnessMatchedBypass
            for (id in targetSessions) {
                if (shouldApply) {
                    val backend = backends.getOrPut(id) {
                        backendFactory(id).also { created ->
                            created.setOnHealthChanged { onBackendHealthChanged() }
                        }
                    }
                    backend.apply(projected, true, null)
                } else {
                    // Stay attached during A/B bypass and voice-call yield for click-free, zero-recreation resume
                    val backend = backends[id] ?: continue
                    if (immediateDisable || s.inCallBypass || s.systemBypassReasons.isNotEmpty()) {
                        backend.applyImmediate(projected, false)
                    } else if (matchPreview && backend.health == EqBackendHealth.ACTIVE_127_BAND) {
                        val matchedDb = projected.kWeightedLoudnessDeltaDb.coerceIn(-12.0, 0.0)
                        backend.apply(projected, false, matchedDb)
                    } else {
                        backend.apply(projected, false, null)
                    }
                }
            }
        }

        val status = computeEngineStatus(s, targetSessions)
        val effectiveProjected = projected ?: GraphicEqProjector.project(s.activeProfile, s.intensityPercent, s.tilt)
        val nextPreampDb = effectiveProjected.preampDb
        val nextLoudnessDeltaDb = effectiveProjected.kWeightedLoudnessDeltaDb
        val nextBandCount = (status as? AutoEqEngineStatus.Active)?.bandCount ?: s.activeBandCount

        synchronized(lock) {
            _state.update {
                if (it.activeSessionsCount == openSessionsSnapshot.size &&
                    it.engineStatus == status &&
                    it.projectedPreampDb == nextPreampDb &&
                    it.projectedLoudnessDeltaDb == nextLoudnessDeltaDb &&
                    it.activeBandCount == nextBandCount
                ) {
                    it
                } else {
                    it.copy(
                        activeSessionsCount = openSessionsSnapshot.size,
                        engineStatus = status,
                        projectedPreampDb = nextPreampDb,
                        projectedLoudnessDeltaDb = nextLoudnessDeltaDb,
                        activeBandCount = nextBandCount,
                    )
                }
            }
        }

        val logLine = "mode=${s.engineMode} active=$shouldApply profile=${s.activeProfile.id} " +
            "intensity=${s.intensityPercent}% tilt=${s.tilt.spectralTiltDbPerOct} " +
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
