package com.podspaw.audio.engine

import com.podspaw.audio.eq.AutoEqProfile
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.EqProfileStore
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.audio.eq.PeqBand
import com.podspaw.audio.eq.PersistedEqState
import com.podspaw.audio.eq.PersonalTiltConfig
import com.podspaw.audio.eq.TargetCurve
import com.podspaw.data.DiagnosticsLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

sealed interface AutoEqEngineStatus {
    data object Active127Band : AutoEqEngineStatus
    data object DegradedLegacyFallback : AutoEqEngineStatus
    data class Standby(val otherOutput: Boolean = false) : AutoEqEngineStatus
    data object WaitingForPlayer : AutoEqEngineStatus
    data object YieldedForCall : AutoEqEngineStatus
    data object Bypassed : AutoEqEngineStatus
    data object Disabled : AutoEqEngineStatus
    data class EngineFailed(val reason: String? = null) : AutoEqEngineStatus
}

data class AutoEqUiState(
    val enabled: Boolean = true,
    val autoMatch: Boolean = true,
    val bypassed: Boolean = false,
    val inCallBypass: Boolean = false,
    val mediaPlaying: Boolean = false,
    val intensityPercent: Int = 100,
    val engineMode: EqEngineMode = EqEngineMode.GLOBAL,
    val activeProfile: AutoEqProfile = BuiltInEqCatalog.defaultForModel("airpods_pro_2"),
    val customProfiles: List<AutoEqProfile> = emptyList(),
    val modelProfileSelection: Map<String, String> = emptyMap(),
    val tilt: PersonalTiltConfig = PersonalTiltConfig(),
    val bypassedPackages: Set<String> = emptySet(),
    val airPodsConnected: Boolean = false,
    val connectionStateKnown: Boolean = false,
    val routedToAirPods: Boolean = false,
    val audioRouteKnown: Boolean = false,
    val activeSessionsCount: Int = 0,
    val engineStatus: AutoEqEngineStatus = AutoEqEngineStatus.Standby(),
    val projectedPreampDb: Double = -4.8,
) {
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

    /** Whether EQ processing is actively shaping audio output right now. */
    val isEffectivelyActive: Boolean
        get() = shouldAttachBackend && !bypassed && !inCallBypass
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
) {
    private val lock = Any()
    private val _state = MutableStateFlow(AutoEqUiState())
    val state: StateFlow<AutoEqUiState> = _state.asStateFlow()

    private val backends = LinkedHashMap<Int, EqBackend>()
    private val openSessions = LinkedHashSet<Int>()

    fun hydrate(rawJson: String?) {
        val persisted = EqProfileStore.decode(rawJson)
        synchronized(lock) {
            _state.update { current ->
                val activeId = current.activeProfile.id
                val syncedActive = persisted.customProfiles.find { it.id == activeId }
                    ?: persisted.modelProfileSelection[current.activeProfile.modelKey]?.let { selectedId ->
                        persisted.customProfiles.find { it.id == selectedId } ?: BuiltInEqCatalog.byId(selectedId)
                    }
                    ?: current.activeProfile
                current.copy(
                    customProfiles = persisted.customProfiles,
                    modelProfileSelection = persisted.modelProfileSelection,
                    tilt = persisted.tilt,
                    bypassedPackages = persisted.bypassedPackages,
                    activeProfile = syncedActive,
                )
            }
            reapplyLocked(immediateDisable = true)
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

    /** Searches hydrated custom profiles first before falling back to [BuiltInEqCatalog.byId]. */
    fun findProfileById(id: String): AutoEqProfile? {
        if (id.isBlank()) return null
        return _state.value.customProfiles.find { it.id == id } ?: BuiltInEqCatalog.byId(id)
    }

    /** Generates a unique display name for a custom preset that does not collide with existing custom profiles. */
    fun uniqueCustomName(baseName: String, excludeId: String? = null): String {
        val cleanBase = baseName.trim().ifEmpty { "Custom PEQ" }
        val existing = _state.value.customProfiles
            .asSequence()
            .filter { it.id != excludeId }
            .map { it.name.trim().lowercase() }
            .toSet()
        if (cleanBase.lowercase() !in existing) return cleanBase
        var suffix = 2
        while ("$cleanBase $suffix".lowercase() in existing) {
            suffix++
        }
        return "$cleanBase $suffix"
    }

    /**
     * Produces an editable custom profile from [source] with [updatedBands].
     * Built-in profiles are forked into a new custom preset with a unique ID, descriptive default
     * name derived from the source curve, and [TargetCurve.CUSTOM]; existing custom profiles are
     * updated in place with their ID and name preserved.
     */
    fun createEditableCopy(source: AutoEqProfile, updatedBands: List<PeqBand>): AutoEqProfile {
        val safePreamp = GraphicEqProjector.computeSafePreamp(updatedBands)
        if (!source.isBuiltIn) {
            return source.copy(
                bands = updatedBands,
                preampDb = safePreamp,
            )
        }
        val uniqueId = "custom_${source.modelKey}_${UUID.randomUUID().toString().take(8)}"
        val derivedName = uniqueCustomName("${source.targetCurve.shortName} Custom")
        return source.copy(
            id = uniqueId,
            name = derivedName,
            targetCurve = TargetCurve.CUSTOM,
            preampDb = safePreamp,
            bands = updatedBands,
            isBuiltIn = false,
        )
    }

    fun setEnabled(enabled: Boolean) {
        synchronized(lock) {
            _state.update { it.copy(enabled = enabled) }
            reapplyLocked(immediateDisable = !enabled)
        }
    }

    fun setBypassed(bypassed: Boolean) {
        synchronized(lock) {
            _state.update { it.copy(bypassed = bypassed) }
            reapplyLocked(immediateDisable = false)
        }
    }

    fun toggleBypass() {
        synchronized(lock) {
            _state.update { it.copy(bypassed = !it.bypassed) }
            reapplyLocked(immediateDisable = false)
        }
    }

    fun setAutoMatch(autoMatch: Boolean) {
        synchronized(lock) {
            _state.update { it.copy(autoMatch = autoMatch) }
            reapplyLocked(immediateDisable = false)
        }
    }

    fun setIntensityPercent(percent: Int) {
        synchronized(lock) {
            _state.update { it.copy(intensityPercent = percent.coerceIn(0, 150)) }
            reapplyLocked(immediateDisable = false)
        }
    }

    fun updateTilt(
        persistNow: Boolean = true,
        transform: (PersonalTiltConfig) -> PersonalTiltConfig,
    ) {
        synchronized(lock) {
            _state.update { it.copy(tilt = transform(it.tilt).sanitized()) }
            reapplyLocked(immediateDisable = false)
        }
        if (persistNow) persist()
    }

    fun setEngineMode(mode: EqEngineMode) {
        synchronized(lock) {
            if (_state.value.engineMode == mode) return
            releaseAllBackendsLocked()
            _state.update { it.copy(engineMode = mode) }
            reapplyLocked(immediateDisable = true)
        }
    }

    fun selectProfile(profile: AutoEqProfile) {
        synchronized(lock) {
            _state.update { current ->
                val updatedMap = current.modelProfileSelection + (profile.modelKey to profile.id)
                current.copy(activeProfile = profile, modelProfileSelection = updatedMap)
            }
            reapplyLocked(immediateDisable = false)
        }
        persist()
    }

    fun updateActiveProfileBands(profile: AutoEqProfile, persistNow: Boolean = true) {
        synchronized(lock) {
            _state.update { current ->
                val updatedCustom = if (profile.isBuiltIn) {
                    current.customProfiles
                } else if (current.customProfiles.any { it.id == profile.id }) {
                    current.customProfiles.map { if (it.id == profile.id) profile else it }
                } else {
                    current.customProfiles + profile
                }
                val updatedMap = current.modelProfileSelection + (profile.modelKey to profile.id)
                current.copy(
                    activeProfile = profile,
                    customProfiles = updatedCustom,
                    modelProfileSelection = updatedMap,
                )
            }
            reapplyLocked(immediateDisable = false)
        }
        if (persistNow) persist()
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
            reapplyLocked(immediateDisable = false)
        }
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
                    BuiltInEqCatalog.defaultForModel(target.modelKey)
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
            if (deleted) {
                reapplyLocked(immediateDisable = false)
            }
        }
        if (deleted) persist()
    }

    fun onAirPodsConnectionChanged(connected: Boolean, eqModelKey: String?) {
        synchronized(lock) {
            _state.update { current ->
                val matched = if (connected && current.autoMatch && eqModelKey != null) {
                    val rememberedId = current.modelProfileSelection[eqModelKey]
                    val remembered = rememberedId?.let { id ->
                        current.customProfiles.find { it.id == id } ?: BuiltInEqCatalog.byId(id)
                    }
                    remembered ?: BuiltInEqCatalog.defaultForModel(eqModelKey)
                } else {
                    current.activeProfile
                }
                current.copy(
                    airPodsConnected = connected,
                    connectionStateKnown = true,
                    routedToAirPods = if (connected) current.routedToAirPods else false,
                    activeProfile = matched,
                )
            }
            // Immediate bypass on disconnect so audio never carries stale AirPods EQ
            reapplyLocked(immediateDisable = !connected)
        }
    }

    fun onAudioRouteChanged(routedToAirPods: Boolean) {
        synchronized(lock) {
            val prev = _state.value
            val changed = !prev.audioRouteKnown || prev.routedToAirPods != routedToAirPods
            _state.update { it.copy(routedToAirPods = routedToAirPods, audioRouteKnown = true) }
            if (changed) {
                reapplyLocked(immediateDisable = !routedToAirPods)
            }
        }
    }

    fun onPlaybackStateChanged(mediaPlaying: Boolean, inCall: Boolean) {
        synchronized(lock) {
            val prev = _state.value
            val changed = prev.mediaPlaying != mediaPlaying || prev.inCallBypass != inCall
            _state.update { it.copy(mediaPlaying = mediaPlaying, inCallBypass = inCall) }
            // Immediate bypass the millisecond a call/VoIP session activates
            if (changed) reapplyLocked(immediateDisable = inCall)
        }
    }

    fun onSessionOpened(sessionId: Int) {
        if (sessionId <= 0) return
        synchronized(lock) {
            if (openSessions.add(sessionId)) {
                reapplyLocked(immediateDisable = false)
            }
        }
    }

    fun onSessionClosed(sessionId: Int) {
        if (sessionId <= 0) return
        synchronized(lock) {
            val removedSession = openSessions.remove(sessionId)
            val removedBackend = backends.remove(sessionId)
            removedBackend?.let { backend ->
                if (backend.health != EqBackendHealth.FAILED) {
                    val flat = GraphicEqProjector.project(_state.value.activeProfile, 0)
                    backend.applyImmediate(flat, false)
                }
                backend.release()
            }
            if (removedSession || removedBackend != null) {
                reapplyLocked(immediateDisable = false)
            }
        }
    }

    /**
     * Releases existing (including failed) backends and re-attaches/re-applies the active profile.
     */
    fun retryEngine() {
        synchronized(lock) {
            releaseAllBackendsLocked()
            reapplyLocked(immediateDisable = false)
        }
    }

    private fun onBackendHealthChanged() {
        synchronized(lock) {
            val s = _state.value
            val targetSessions = targetSessionsLocked(s)
            val status = computeEngineStatusLocked(s, targetSessions)
            if (s.engineStatus != status) {
                _state.update { it.copy(engineStatus = status) }
                DiagnosticsLog.log("AutoEq", "backend health changed status=$status")
            }
        }
    }

    private fun targetSessionsLocked(s: AutoEqUiState): Set<Int> = when (s.engineMode) {
        EqEngineMode.GLOBAL -> if (s.shouldAttachBackend) setOf(0) else emptySet()
        EqEngineMode.SESSION -> if (s.shouldAttachBackend) openSessions.toSet() else emptySet()
    }

    private fun computeEngineStatusLocked(s: AutoEqUiState, targetSessions: Set<Int>): AutoEqEngineStatus = when {
        !s.enabled -> AutoEqEngineStatus.Disabled
        s.inCallBypass -> AutoEqEngineStatus.YieldedForCall
        s.bypassed -> AutoEqEngineStatus.Bypassed
        s.connectionStateKnown && !s.airPodsConnected -> AutoEqEngineStatus.Standby(otherOutput = false)
        s.audioRouteKnown && !s.routedToAirPods -> AutoEqEngineStatus.Standby(otherOutput = true)
        !s.shouldAttachBackend -> AutoEqEngineStatus.Standby(otherOutput = false)
        s.engineMode == EqEngineMode.SESSION && targetSessions.isEmpty() -> AutoEqEngineStatus.WaitingForPlayer
        else -> {
            val activeBackends = targetSessions.mapNotNull { backends[it] }
            when {
                activeBackends.isEmpty() ->
                    AutoEqEngineStatus.EngineFailed("No audio effect backend attached")
                activeBackends.any { it.health == EqBackendHealth.FAILED || it.health == EqBackendHealth.RELEASED } -> {
                    val reason = activeBackends.firstOrNull {
                        it.health == EqBackendHealth.FAILED || it.health == EqBackendHealth.RELEASED
                    }?.failureReason
                    AutoEqEngineStatus.EngineFailed(reason)
                }
                activeBackends.any { it.health == EqBackendHealth.DEGRADED_LEGACY_FALLBACK } ->
                    AutoEqEngineStatus.DegradedLegacyFallback
                else -> AutoEqEngineStatus.Active127Band
            }
        }
    }

    private fun reapplyLocked(immediateDisable: Boolean) {
        val s = _state.value
        val projected = GraphicEqProjector.project(s.activeProfile, s.intensityPercent, s.tilt)
        val shouldApply = s.isEffectivelyActive
        val targetSessions = targetSessionsLocked(s)

        // Release backends ONLY when detached (disconnect, speaker/other output, disabled, mode change, session close)
        val stale = backends.keys - targetSessions
        for (id in stale) {
            val b = backends.remove(id) ?: continue
            if (b.health != EqBackendHealth.FAILED) {
                b.applyImmediate(projected, false)
            }
            b.release()
        }

        for (id in targetSessions) {
            if (shouldApply) {
                val backend = backends.getOrPut(id) {
                    backendFactory(id).also { created ->
                        created.setOnHealthChanged { onBackendHealthChanged() }
                    }
                }
                backend.apply(projected, true)
            } else {
                // Stay attached during A/B bypass and voice-call yield for click-free, zero-recreation resume
                val backend = backends[id] ?: continue
                if (immediateDisable || s.inCallBypass) {
                    backend.applyImmediate(projected, false)
                } else {
                    backend.apply(projected, false)
                }
            }
        }

        val status = computeEngineStatusLocked(s, targetSessions)

        _state.update {
            it.copy(
                activeSessionsCount = openSessions.size,
                engineStatus = status,
                projectedPreampDb = projected.preampDb,
            )
        }
        DiagnosticsLog.log(
            "AutoEq",
            "mode=${s.engineMode} active=$shouldApply profile=${s.activeProfile.id} " +
                "intensity=${s.intensityPercent}% tilt=${s.tilt.spectralTiltDbPerOct} preamp=${"%.1f".format(projected.preampDb)}dB status=$status",
        )
    }

    fun releaseAllBackends() {
        synchronized(lock) {
            releaseAllBackendsLocked()
        }
    }

    private fun releaseAllBackendsLocked() {
        val flat = GraphicEqProjector.project(_state.value.activeProfile, 0)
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
