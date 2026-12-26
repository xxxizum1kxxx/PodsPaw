package com.podspaw.audio.engine

import com.podspaw.audio.eq.AutoEqProfile
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.EqProfileStore
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.audio.eq.PersistedEqState
import com.podspaw.audio.eq.PersonalTiltConfig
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
    workerDispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
) {
    private val lock = Any()
    private val _state = MutableStateFlow(AutoEqUiState())
    val state: StateFlow<AutoEqUiState> = _state.asStateFlow()

    private val workerScope = CoroutineScope(SupervisorJob() + workerDispatcher)
    private val backends = LinkedHashMap<Int, EqBackend>()
    private val openSessions = LinkedHashSet<Int>()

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
            val nextModelProfileSelection = persisted?.modelProfileSelection ?: current.modelProfileSelection
            val nextTilt = persisted?.tilt ?: current.tilt
            val nextBypassedPackages = persisted?.bypassedPackages ?: current.bypassedPackages
            val resolvedProfile = profile
                ?: selectedProfileId?.let { id ->
                    nextCustomProfiles.find { it.id == id } ?: BuiltInEqCatalog.byId(id)
                }
                ?: run {
                    val activeId = current.activeProfile.id
                    nextCustomProfiles.find { it.id == activeId }
                        ?: nextModelProfileSelection[current.activeProfile.modelKey]?.let { selectedId ->
                            nextCustomProfiles.find { it.id == selectedId } ?: BuiltInEqCatalog.byId(selectedId)
                        }
                        ?: current.activeProfile
                }
            val nextBase = current.copy(
                enabled = enabled ?: current.enabled,
                autoMatch = autoMatch ?: current.autoMatch,
                intensityPercent = intensityPercent?.coerceIn(0, 150) ?: current.intensityPercent,
                engineMode = engineMode ?: current.engineMode,
                activeProfile = resolvedProfile,
                customProfiles = nextCustomProfiles,
                modelProfileSelection = nextModelProfileSelection,
                tilt = nextTilt,
                bypassedPackages = nextBypassedPackages,
            )
            val next = if (!nextBase.shouldAttachBackend) {
                nextBase.copy(
                    engineStatus = computeEngineStatus(nextBase, targetSessions = emptySet()),
                    projectedPreampDb = GraphicEqProjector.project(
                        nextBase.activeProfile,
                        nextBase.intensityPercent,
                        nextBase.tilt,
                    ).preampDb,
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
            ),
        )
    }

    private fun persist() {
        onPersist?.invoke(exportPersistedJson())
    }

    fun setEnabled(enabled: Boolean) {
        val changed = synchronized(lock) {
            if (_state.value.enabled == enabled) return
            _state.update { it.copy(enabled = enabled) }
            true
        }
        if (changed) scheduleReconcile(immediateDisable = !enabled)
    }

    fun setBypassed(bypassed: Boolean) {
        val changed = synchronized(lock) {
            if (_state.value.bypassed == bypassed) return
            _state.update { it.copy(bypassed = bypassed) }
            true
        }
        if (changed) scheduleReconcile(immediateDisable = false)
    }

    fun toggleBypass() {
        synchronized(lock) {
            _state.update { it.copy(bypassed = !it.bypassed) }
        }
        scheduleReconcile(immediateDisable = false)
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

    fun updateTilt(transform: (PersonalTiltConfig) -> PersonalTiltConfig) {
        val changed = synchronized(lock) {
            val nextTilt = transform(_state.value.tilt).sanitized()
            if (_state.value.tilt == nextTilt) return
            _state.update { it.copy(tilt = nextTilt) }
            true
        }
        if (changed) {
            scheduleReconcile(immediateDisable = false)
            persist()
        }
    }

    fun setEngineMode(mode: EqEngineMode) {
        val changed = synchronized(lock) {
            if (_state.value.engineMode == mode) return
            _state.update { it.copy(engineMode = mode) }
            true
        }
        if (changed) scheduleReconcile(immediateDisable = true)
    }

    fun selectProfile(profile: AutoEqProfile) {
        var profileChanged = false
        var selectionChanged = false
        synchronized(lock) {
            val current = _state.value
            profileChanged = current.activeProfile != profile
            selectionChanged = current.modelProfileSelection[profile.modelKey] != profile.id
            if (!profileChanged && !selectionChanged) return
            val updatedMap = current.modelProfileSelection + (profile.modelKey to profile.id)
            _state.value = current.copy(activeProfile = profile, modelProfileSelection = updatedMap)
        }
        if (profileChanged) {
            scheduleReconcile(immediateDisable = false)
        }
        if (profileChanged || selectionChanged) {
            persist()
        }
    }

    fun updateActiveProfileBands(profile: AutoEqProfile) {
        synchronized(lock) {
            _state.update { current ->
                val updatedCustom = if (profile.isBuiltIn) {
                    current.customProfiles
                } else {
                    current.customProfiles.filterNot { it.id == profile.id } + profile
                }
                val updatedMap = current.modelProfileSelection + (profile.modelKey to profile.id)
                current.copy(
                    activeProfile = profile,
                    customProfiles = updatedCustom,
                    modelProfileSelection = updatedMap,
                )
            }
        }
        scheduleReconcile(immediateDisable = false)
        persist()
    }

    fun addCustomProfile(profile: AutoEqProfile) {
        synchronized(lock) {
            _state.update { current ->
                val updatedMap = current.modelProfileSelection + (profile.modelKey to profile.id)
                current.copy(
                    customProfiles = current.customProfiles.filterNot { it.id == profile.id } + profile,
                    activeProfile = profile,
                    modelProfileSelection = updatedMap,
                )
            }
        }
        scheduleReconcile(immediateDisable = false)
        persist()
    }

    fun deleteCustomProfile(id: String) {
        synchronized(lock) {
            _state.update { current ->
                val remaining = current.customProfiles.filterNot { it.id == id }
                val nextActive = if (current.activeProfile.id == id) {
                    BuiltInEqCatalog.defaultForModel("airpods_pro_2")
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
        scheduleReconcile(immediateDisable = false)
        persist()
    }

    fun onAirPodsConnectionChanged(connected: Boolean, eqModelKey: String?) {
        val changed = synchronized(lock) {
            val current = _state.value
            val matched = if (connected && current.autoMatch && eqModelKey != null) {
                val rememberedId = current.modelProfileSelection[eqModelKey]
                val remembered = rememberedId?.let { id ->
                    current.customProfiles.find { it.id == id } ?: BuiltInEqCatalog.byId(id)
                }
                remembered ?: BuiltInEqCatalog.defaultForModel(eqModelKey)
            } else {
                current.activeProfile
            }
            val next = current.copy(
                airPodsConnected = connected,
                connectionStateKnown = true,
                routedToAirPods = if (connected) current.routedToAirPods else false,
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
            _state.value = prev.copy(routedToAirPods = routedToAirPods, audioRouteKnown = true)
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
            _state.value = prev.copy(mediaPlaying = mediaPlaying, inCallBypass = inCall)
            true
        }
        // Immediate bypass the millisecond a call/VoIP session activates
        if (changed) scheduleReconcile(immediateDisable = inCall)
    }

    fun onSessionOpened(sessionId: Int) {
        if (sessionId <= 0) return
        val added = synchronized(lock) {
            openSessions.add(sessionId)
        }
        if (added) {
            scheduleReconcile(immediateDisable = false)
        }
    }

    fun onSessionClosed(sessionId: Int) {
        if (sessionId <= 0) return
        val removed = synchronized(lock) {
            openSessions.remove(sessionId)
        }
        if (removed) {
            scheduleReconcile(immediateDisable = true)
        }
    }

    fun releaseAllBackends() {
        scheduleReleaseAll()
    }

    /**
     * Releases existing (including failed) backends and re-attaches/re-applies the active profile.
     */
    fun retryEngine() {
        val shouldLaunch = synchronized(lock) {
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
                        sessionsSnapshot = openSessions.toSet()
                    }
                    pendingHealthCheck -> {
                        pendingHealthCheck = false
                        action = WorkerAction.HEALTH_CHECK
                        immediateDisable = false
                        snapshot = _state.value
                        sessionsSnapshot = openSessions.toSet()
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
        }

        val status = computeEngineStatus(s, targetSessions)
        val nextPreampDb = (projected ?: GraphicEqProjector.project(s.activeProfile, s.intensityPercent, s.tilt)).preampDb

        synchronized(lock) {
            _state.update {
                if (it.activeSessionsCount == openSessionsSnapshot.size &&
                    it.engineStatus == status &&
                    it.projectedPreampDb == nextPreampDb
                ) {
                    it
                } else {
                    it.copy(
                        activeSessionsCount = openSessionsSnapshot.size,
                        engineStatus = status,
                        projectedPreampDb = nextPreampDb,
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
