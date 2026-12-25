package com.podspaw.audio.engine

import com.podspaw.audio.eq.AutoEqProfile
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.EqProfileStore
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.audio.eq.PersistedEqState
import com.podspaw.audio.eq.PersonalTiltConfig
import com.podspaw.data.DiagnosticsLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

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
    val routedToAirPods: Boolean = false,
    val activeSessionsCount: Int = 0,
    val backendStatus: String = "Standby",
    val projectedPreampDb: Double = -2.6,
) {
    val isEffectivelyActive: Boolean
        get() = enabled && !bypassed && !inCallBypass && (airPodsConnected || routedToAirPods)
}

/**
 * Coordinates 127-band Auto-EQ profile matching, [PersonalTiltConfig], intensity scaling,
 * A/B bypass, voice-call auto-yield, Global (`sessionId = 0`) vs Per-Session attachment,
 * and persistence via [EqProfileStore].
 */
class AutoEqController(
    private val backendFactory: (Int) -> EqBackend = { DynamicsEqEngine(it) },
    private val onPersist: ((String) -> Unit)? = null,
) {
    private val _state = MutableStateFlow(AutoEqUiState())
    val state: StateFlow<AutoEqUiState> = _state.asStateFlow()

    private val backends = LinkedHashMap<Int, EqBackend>()
    private val openSessions = LinkedHashSet<Int>()

    fun hydrate(rawJson: String?) {
        val persisted = EqProfileStore.decode(rawJson)
        _state.update { current ->
            current.copy(
                customProfiles = persisted.customProfiles,
                modelProfileSelection = persisted.modelProfileSelection,
                tilt = persisted.tilt,
                bypassedPackages = persisted.bypassedPackages,
            )
        }
        reapply()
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
        _state.update { it.copy(enabled = enabled) }
        reapply()
    }

    fun setBypassed(bypassed: Boolean) {
        _state.update { it.copy(bypassed = bypassed) }
        reapply()
    }

    fun toggleBypass() {
        _state.update { it.copy(bypassed = !it.bypassed) }
        reapply()
    }

    fun setAutoMatch(autoMatch: Boolean) {
        _state.update { it.copy(autoMatch = autoMatch) }
        reapply()
    }

    fun setIntensityPercent(percent: Int) {
        _state.update { it.copy(intensityPercent = percent.coerceIn(0, 150)) }
        reapply()
    }

    fun updateTilt(transform: (PersonalTiltConfig) -> PersonalTiltConfig) {
        _state.update { it.copy(tilt = transform(it.tilt)) }
        persist()
        reapply()
    }

    fun setEngineMode(mode: EqEngineMode) {
        if (_state.value.engineMode == mode) return
        releaseAllBackends()
        _state.update { it.copy(engineMode = mode) }
        reapply()
    }

    fun selectProfile(profile: AutoEqProfile) {
        _state.update { current ->
            val updatedMap = current.modelProfileSelection + (profile.modelKey to profile.id)
            current.copy(activeProfile = profile, modelProfileSelection = updatedMap)
        }
        persist()
        reapply()
    }

    fun updateActiveProfileBands(profile: AutoEqProfile) {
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
        persist()
        reapply()
    }

    fun addCustomProfile(profile: AutoEqProfile) {
        _state.update { current ->
            current.copy(
                customProfiles = current.customProfiles.filterNot { it.id == profile.id } + profile,
                activeProfile = profile,
            )
        }
        persist()
        reapply()
    }

    fun deleteCustomProfile(id: String) {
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
        persist()
        reapply()
    }

    fun onAirPodsConnectionChanged(connected: Boolean, eqModelKey: String?) {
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
                routedToAirPods = if (connected) current.routedToAirPods else false,
                activeProfile = matched,
            )
        }
        reapply()
    }

    fun onAudioRouteChanged(routedToAirPods: Boolean) {
        _state.update { it.copy(routedToAirPods = routedToAirPods) }
        reapply()
    }

    fun onPlaybackStateChanged(mediaPlaying: Boolean, inCall: Boolean) {
        val changed = _state.value.mediaPlaying != mediaPlaying || _state.value.inCallBypass != inCall
        _state.update { it.copy(mediaPlaying = mediaPlaying, inCallBypass = inCall) }
        if (changed) reapply()
    }

    fun onSessionOpened(sessionId: Int) {
        if (sessionId <= 0) return
        openSessions.add(sessionId)
        reapply()
    }

    fun onSessionClosed(sessionId: Int) {
        openSessions.remove(sessionId)
        backends.remove(sessionId)?.release()
        _state.update { it.copy(activeSessionsCount = openSessions.size) }
    }

    private fun reapply() {
        val s = _state.value
        val projected = GraphicEqProjector.project(s.activeProfile, s.intensityPercent, s.tilt)
        val shouldApply = s.isEffectivelyActive

        val targetSessions: Set<Int> = when (s.engineMode) {
            EqEngineMode.GLOBAL -> if (shouldApply) setOf(0) else emptySet()
            EqEngineMode.SESSION -> if (shouldApply) openSessions.toSet() else emptySet()
        }

        val stale = backends.keys - targetSessions
        for (id in stale) {
            val b = backends.remove(id)
            b?.apply(projected, false)
            b?.release()
        }

        for (id in targetSessions) {
            val backend = backends.getOrPut(id) { backendFactory(id) }
            backend.apply(projected, true)
        }

        val status = when {
            !s.enabled -> "Disabled"
            s.inCallBypass -> "Yielded (call)"
            s.bypassed -> "Bypassed"
            !s.airPodsConnected && !s.routedToAirPods -> "Standby"
            s.engineMode == EqEngineMode.SESSION && targetSessions.isEmpty() -> "Waiting for player"
            else -> backends.values.firstOrNull()?.backendName ?: "Active"
        }

        _state.update {
            it.copy(
                activeSessionsCount = openSessions.size,
                backendStatus = status,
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
        backends.values.forEach { it.release() }
        backends.clear()
    }
}
