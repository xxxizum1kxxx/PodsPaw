package com.podspaw.audio.engine

import com.podspaw.audio.eq.AutoEqProfile
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.data.DiagnosticsLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class AutoEqUiState(
    val enabled: Boolean = true,
    val autoMatch: Boolean = true,
    val bypassed: Boolean = false,
    val intensityPercent: Int = 100,
    val engineMode: EqEngineMode = EqEngineMode.GLOBAL,
    val activeProfile: AutoEqProfile = BuiltInEqCatalog.defaultForModel("airpods_pro_2"),
    val customProfiles: List<AutoEqProfile> = emptyList(),
    val airPodsConnected: Boolean = false,
    val routedToAirPods: Boolean = false,
    val activeSessionsCount: Int = 0,
    val backendStatus: String = "Standby",
    val projectedPreampDb: Double = -2.6,
) {
    val isEffectivelyActive: Boolean
        get() = enabled && !bypassed && (airPodsConnected || routedToAirPods)
}

/**
 * Coordinates Auto-EQ profile matching, intensity scaling, A/B bypass,
 * Global (sessionId = 0) vs Per-Session audio effect attachment, and automatic
 * bypass when disconnected or routed to phone speakers.
 *
 * Uses injectable [backendFactory] so lifecycle logic is 100% JVM unit-testable.
 */
class AutoEqController(
    private val backendFactory: (Int) -> EqBackend = { DynamicsEqEngine(it) },
) {
    private val _state = MutableStateFlow(AutoEqUiState())
    val state: StateFlow<AutoEqUiState> = _state.asStateFlow()

    private val backends = LinkedHashMap<Int, EqBackend>()
    private val openSessions = LinkedHashSet<Int>()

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

    fun setEngineMode(mode: EqEngineMode) {
        if (_state.value.engineMode == mode) return
        releaseAllBackends()
        _state.update { it.copy(engineMode = mode) }
        reapply()
    }

    fun selectProfile(profile: AutoEqProfile) {
        _state.update { it.copy(activeProfile = profile) }
        reapply()
    }

    fun updateActiveProfileBands(profile: AutoEqProfile) {
        _state.update { current ->
            val updatedCustom = if (profile.isBuiltIn) {
                current.customProfiles
            } else {
                current.customProfiles.filterNot { it.id == profile.id } + profile
            }
            current.copy(activeProfile = profile, customProfiles = updatedCustom)
        }
        reapply()
    }

    fun addCustomProfile(profile: AutoEqProfile) {
        _state.update { current ->
            current.copy(
                customProfiles = current.customProfiles.filterNot { it.id == profile.id } + profile,
                activeProfile = profile,
            )
        }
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
            current.copy(customProfiles = remaining, activeProfile = nextActive)
        }
        reapply()
    }

    fun onAirPodsConnectionChanged(connected: Boolean, eqModelKey: String?) {
        _state.update { current ->
            val matched = if (connected && current.autoMatch && eqModelKey != null) {
                BuiltInEqCatalog.defaultForModel(eqModelKey)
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
        val projected = GraphicEqProjector.project(s.activeProfile, s.intensityPercent)
        val shouldApply = s.isEffectivelyActive

        val targetSessions: Set<Int> = when (s.engineMode) {
            EqEngineMode.GLOBAL -> if (shouldApply) setOf(0) else emptySet()
            EqEngineMode.SESSION -> if (shouldApply) openSessions.toSet() else emptySet()
        }

        // Release backends no longer needed
        val stale = backends.keys - targetSessions
        for (id in stale) {
            backends.remove(id)?.apply(projected, false)
            backends.remove(id)?.release()
        }

        // Apply to active targets
        for (id in targetSessions) {
            val backend = backends.getOrPut(id) { backendFactory(id) }
            backend.apply(projected, true)
        }

        val status = when {
            !s.enabled -> "Disabled"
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
                "intensity=${s.intensityPercent}% preamp=${"%.1f".format(projected.preampDb)}dB status=$status",
        )
    }

    fun releaseAllBackends() {
        backends.values.forEach { it.release() }
        backends.clear()
    }
}
