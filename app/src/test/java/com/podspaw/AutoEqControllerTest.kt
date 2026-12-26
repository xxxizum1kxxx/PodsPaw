package com.podspaw

import com.podspaw.audio.engine.AutoEqController
import com.podspaw.audio.engine.AutoEqEngineStatus
import com.podspaw.audio.engine.EqBackend
import com.podspaw.audio.engine.EqBackendHealth
import com.podspaw.audio.engine.EqEngineMode
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.audio.eq.PersonalTiltConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoEqControllerTest {

    private class FakeBackend(
        val sessionId: Int,
        initialHealth: EqBackendHealth = EqBackendHealth.ACTIVE_127_BAND,
        initialFailureReason: String? = null,
    ) : EqBackend {
        var lastEnabled: Boolean = false
        var lastProjected: GraphicEqProjector.ProjectedEq? = null
        var applyCount: Int = 0
        var released: Boolean = false
        private var currentHealth: EqBackendHealth = initialHealth
        private var currentFailureReason: String? = initialFailureReason
        private var healthListener: (() -> Unit)? = null

        override val backendName: String = "Fake($sessionId)"
        override val health: EqBackendHealth
            get() = if (released) EqBackendHealth.RELEASED else currentHealth
        override val failureReason: String?
            get() = currentFailureReason

        override fun setOnHealthChanged(listener: (() -> Unit)?) {
            healthListener = listener
        }

        fun simulateHealthChange(newHealth: EqBackendHealth, reason: String? = null) {
            currentHealth = newHealth
            currentFailureReason = reason
            healthListener?.invoke()
        }

        override fun apply(projected: GraphicEqProjector.ProjectedEq, enabled: Boolean) {
            lastProjected = projected
            lastEnabled = enabled
            applyCount++
        }

        override fun release() {
            released = true
        }
    }

    @Test
    fun autoMatchesModelOnConnectAndBypassesOnDisconnect() {
        val created = mutableListOf<FakeBackend>()
        val controller = AutoEqController(backendFactory = { FakeBackend(it).also(created::add) })

        assertEquals(AutoEqEngineStatus.Standby(otherOutput = false), controller.state.value.engineStatus)

        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_3")
        assertEquals("pro3_jm1_tilt", controller.state.value.activeProfile.id)
        assertTrue(controller.state.value.isEffectivelyActive)
        assertEquals(AutoEqEngineStatus.Active127Band, controller.state.value.engineStatus)
        assertEquals(1, created.size)
        assertTrue(created.first().lastEnabled)

        controller.onAirPodsConnectionChanged(connected = false, eqModelKey = null)
        assertFalse(controller.state.value.isEffectivelyActive)
        assertEquals(AutoEqEngineStatus.Standby(otherOutput = false), controller.state.value.engineStatus)
        assertFalse(created.first().lastEnabled)
        assertTrue(created.first().released)
    }

    @Test
    fun speakerRouteAndCallAutoBypassImmediately() {
        val created = mutableListOf<FakeBackend>()
        val controller = AutoEqController(backendFactory = { FakeBackend(it).also(created::add) })

        controller.onAudioRouteChanged(routedToAirPods = true)
        assertTrue(controller.state.value.isEffectivelyActive)
        assertEquals(AutoEqEngineStatus.Active127Band, controller.state.value.engineStatus)
        assertEquals(1, created.size)

        // Switching to phone speaker bypasses & releases session 0 backend
        controller.onAudioRouteChanged(routedToAirPods = false)
        assertFalse(controller.state.value.isEffectivelyActive)
        assertEquals(AutoEqEngineStatus.Standby(otherOutput = true), controller.state.value.engineStatus)
        assertTrue(created.last().released)

        // Back on AirPods, then VoIP/voice call arrives -> auto-yields immediately without tearing down HAL
        controller.onAudioRouteChanged(routedToAirPods = true)
        assertTrue(controller.state.value.isEffectivelyActive)
        val duringCallBackend = created.last()
        controller.onPlaybackStateChanged(mediaPlaying = true, inCall = true)
        assertFalse(controller.state.value.isEffectivelyActive)
        assertEquals(AutoEqEngineStatus.YieldedForCall, controller.state.value.engineStatus)
        assertFalse(duringCallBackend.lastEnabled)
        assertFalse("Bypass/in-call should keep backend alive for click-free resume", duringCallBackend.released)

        // Call ends -> resumes cleanly on the same backend
        controller.onPlaybackStateChanged(mediaPlaying = true, inCall = false)
        assertTrue(controller.state.value.isEffectivelyActive)
        assertEquals(AutoEqEngineStatus.Active127Band, controller.state.value.engineStatus)
        assertTrue(duringCallBackend.lastEnabled)
    }

    @Test
    fun switchingGlobalToSessionModeReleasesOldBackendsCleanlyAndUpdatesStatusOnClose() {
        val created = mutableMapOf<Int, FakeBackend>()
        val controller = AutoEqController(backendFactory = { FakeBackend(it).also { b -> created[it] = b } })

        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_2")
        assertTrue(created.containsKey(0))
        assertEquals(AutoEqEngineStatus.Active127Band, controller.state.value.engineStatus)

        controller.setEngineMode(EqEngineMode.SESSION)
        assertTrue("Global session 0 backend must be released", created[0]?.released == true)
        assertEquals(AutoEqEngineStatus.WaitingForPlayer, controller.state.value.engineStatus)

        controller.onSessionOpened(42)
        assertTrue(created[42]?.lastEnabled == true)
        assertEquals(1, controller.state.value.activeSessionsCount)
        assertEquals(AutoEqEngineStatus.Active127Band, controller.state.value.engineStatus)

        controller.onSessionOpened(43)
        assertEquals(2, controller.state.value.activeSessionsCount)
        assertEquals(AutoEqEngineStatus.Active127Band, controller.state.value.engineStatus)

        // Closing one of two sessions stays active
        controller.onSessionClosed(42)
        assertTrue(created[42]?.released == true)
        assertEquals(1, controller.state.value.activeSessionsCount)
        assertEquals(AutoEqEngineStatus.Active127Band, controller.state.value.engineStatus)

        // Closing the last session returns to WaitingForPlayer
        controller.onSessionClosed(43)
        assertTrue(created[43]?.released == true)
        assertEquals(0, controller.state.value.activeSessionsCount)
        assertEquals(AutoEqEngineStatus.WaitingForPlayer, controller.state.value.engineStatus)
    }

    @Test
    fun degradedFallbackAndEngineFailureStatusesAndRetryRecovery() {
        val created = mutableListOf<FakeBackend>()
        var nextHealth = EqBackendHealth.DEGRADED_LEGACY_FALLBACK
        var nextReason: String? = null
        val controller = AutoEqController(
            backendFactory = { id ->
                FakeBackend(id, initialHealth = nextHealth, initialFailureReason = nextReason).also(created::add)
            },
        )

        // Legacy 5-band fallback emits DegradedLegacyFallback
        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_2")
        assertEquals(AutoEqEngineStatus.DegradedLegacyFallback, controller.state.value.engineStatus)

        // Runtime write failure transitions to EngineFailed via health callback
        created.last().simulateHealthChange(EqBackendHealth.FAILED, "HAL rejected write")
        assertEquals(AutoEqEngineStatus.EngineFailed("HAL rejected write"), controller.state.value.engineStatus)

        // retryEngine() releases broken backend and recovers when new backend is healthy
        val failedBackend = created.last()
        nextHealth = EqBackendHealth.ACTIVE_127_BAND
        nextReason = null
        controller.retryEngine()
        assertTrue("Broken backend must be released on retryEngine()", failedBackend.released)
        assertEquals(2, created.size)
        assertEquals(AutoEqEngineStatus.Active127Band, controller.state.value.engineStatus)
        assertTrue(created.last().lastEnabled)
    }

    @Test
    fun initFailureEmitsEngineFailedAndNeverActive() {
        val controller = AutoEqController(
            backendFactory = { id ->
                FakeBackend(
                    sessionId = id,
                    initialHealth = EqBackendHealth.FAILED,
                    initialFailureReason = "AudioEffect init failed",
                )
            },
        )

        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_2")
        assertEquals(
            AutoEqEngineStatus.EngineFailed("AudioEffect init failed"),
            controller.state.value.engineStatus,
        )
    }

    @Test
    fun persistenceRoundTripsCustomProfileAndTilt() {
        var savedJson: String? = null
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it) },
            onPersist = { savedJson = it },
        )
        val custom = BuiltInEqCatalog.defaultForModel("airpods_pro_2").copy(
            id = "custom_warm",
            name = "Warm Pro 2",
            isBuiltIn = false,
        )
        controller.addCustomProfile(custom)
        controller.selectProfile(custom)
        controller.updateTilt { PersonalTiltConfig(bassShelfDb = 2.5f, spectralTiltDbPerOct = -0.4f) }

        val restored = AutoEqController(backendFactory = { FakeBackend(it) })
        restored.hydrate(savedJson)
        assertEquals(1, restored.state.value.customProfiles.size)
        assertEquals("custom_warm", restored.state.value.modelProfileSelection["airpods_pro_2"])
        assertEquals(2.5f, restored.state.value.tilt.bassShelfDb, 0.01f)

        controller.deleteCustomProfile("custom_warm")
        assertTrue(controller.state.value.customProfiles.isEmpty())
    }

    @Test
    fun bypassDisabledAndIntensityScaleSafely() {
        val controller = AutoEqController(backendFactory = { FakeBackend(it) })
        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_2")
        assertTrue(controller.state.value.isEffectivelyActive)
        assertEquals(AutoEqEngineStatus.Active127Band, controller.state.value.engineStatus)

        controller.toggleBypass()
        assertFalse(controller.state.value.isEffectivelyActive)
        assertEquals(AutoEqEngineStatus.Bypassed, controller.state.value.engineStatus)

        controller.toggleBypass()
        assertTrue(controller.state.value.isEffectivelyActive)
        assertEquals(AutoEqEngineStatus.Active127Band, controller.state.value.engineStatus)

        controller.setEnabled(false)
        assertFalse(controller.state.value.isEffectivelyActive)
        assertEquals(AutoEqEngineStatus.Disabled, controller.state.value.engineStatus)

        controller.setEnabled(true)
        assertEquals(AutoEqEngineStatus.Active127Band, controller.state.value.engineStatus)

        controller.setIntensityPercent(200) // clamped to 150
        assertEquals(150, controller.state.value.intensityPercent)
        controller.setIntensityPercent(-50) // clamped to 0
        assertEquals(0, controller.state.value.intensityPercent)
    }

    @Test
    fun quickToggleEnablesFromDisabledAndGuardsInCallBypass() {
        val controller = AutoEqController(backendFactory = { FakeBackend(it) })
        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_2")

        // Start fully disabled and bypassed
        controller.setEnabled(false)
        controller.setBypassed(true)
        assertFalse(controller.state.value.isEffectivelyActive)

        // Turning on via quick toggle enables and un-bypasses cleanly
        controller.setQuickEnabled(true)
        assertTrue(controller.state.value.enabled)
        assertFalse(controller.state.value.bypassed)
        assertTrue(controller.state.value.isEffectivelyActive)

        // Turning off via quick toggle sets bypassed = true while keeping enabled = true
        controller.setQuickEnabled(false)
        assertTrue(controller.state.value.enabled)
        assertTrue(controller.state.value.bypassed)
        assertFalse(controller.state.value.isEffectivelyActive)

        // toggleQuick turns back on from disabled state as well
        controller.setEnabled(false)
        controller.toggleQuick()
        assertTrue(controller.state.value.enabled)
        assertFalse(controller.state.value.bypassed)
        assertTrue(controller.state.value.isEffectivelyActive)

        // During a call (inCallBypass = true), quick toggles are no-ops and do not silently flip bypass
        controller.onPlaybackStateChanged(mediaPlaying = false, inCall = true)
        assertFalse(controller.state.value.isEffectivelyActive)
        controller.setQuickEnabled(true)
        controller.toggleQuick()
        assertTrue(controller.state.value.enabled)
        assertFalse(controller.state.value.bypassed)

        // Call ends -> resumes cleanly
        controller.onPlaybackStateChanged(mediaPlaying = true, inCall = false)
        assertTrue(controller.state.value.isEffectivelyActive)
    }
}
