package com.podspaw

import com.podspaw.audio.engine.AutoEqController
import com.podspaw.audio.engine.AutoEqEngineStatus
import com.podspaw.audio.engine.EqBackend
import com.podspaw.audio.engine.EqBackendHealth
import com.podspaw.audio.engine.EqEngineMode
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.FilterType
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.audio.eq.PeqBand
import com.podspaw.audio.eq.PersonalTiltConfig
import com.podspaw.audio.eq.TargetCurve
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
    fun forkingMultipleBuiltInPresetsCreatesUniqueCustomIdsAndNames() {
        val controller = AutoEqController(backendFactory = { FakeBackend(it) })
        val jm1 = BuiltInEqCatalog.byId("pro2_jm1_tilt")!!
        val harman = BuiltInEqCatalog.byId("pro2_harman_2019")!!

        val fork1 = controller.createEditableCopy(jm1, jm1.bands + PeqBand(FilterType.PEAKING, 1000.0, 1.5, 1.4))
        controller.updateActiveProfileBands(fork1)

        val fork2 = controller.createEditableCopy(harman, harman.bands + PeqBand(FilterType.PEAKING, 2000.0, -1.0, 1.2))
        controller.updateActiveProfileBands(fork2)

        val fork3 = controller.createEditableCopy(jm1, jm1.bands)
        controller.updateActiveProfileBands(fork3)

        assertNotEquals(fork1.id, fork2.id)
        assertNotEquals(fork1.id, fork3.id)
        assertEquals(TargetCurve.CUSTOM, fork1.targetCurve)
        assertEquals(TargetCurve.CUSTOM, fork2.targetCurve)
        assertFalse(fork1.isBuiltIn)
        assertEquals("JM-1 Custom", fork1.name)
        assertEquals("Harman Custom", fork2.name)
        assertEquals("JM-1 Custom 2", fork3.name)
        assertEquals(3, controller.state.value.customProfiles.size)

        // Editing an existing custom profile updates it in place without creating duplicates
        val editedFork1 = controller.createEditableCopy(fork1, fork1.bands.dropLast(1))
        controller.updateActiveProfileBands(editedFork1)
        assertEquals(fork1.id, editedFork1.id)
        assertEquals(fork1.name, editedFork1.name)
        assertEquals(3, controller.state.value.customProfiles.size)
        assertEquals(fork1.id, controller.state.value.customProfiles.first().id)
    }

    @Test
    fun renameAndDeleteRespectImmutabilityAndModelKeyFallback() {
        var persistCount = 0
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it) },
            onPersist = { persistCount++ },
        )
        val pro3BuiltIn = BuiltInEqCatalog.defaultForModel("airpods_pro_3")
        val forkedPro3 = controller.createEditableCopy(pro3BuiltIn, pro3BuiltIn.bands)
        controller.updateActiveProfileBands(forkedPro3)

        // Built-in presets cannot be renamed or deleted
        val persistBeforeBuiltIn = persistCount
        assertFalse(controller.renameCustomProfile(pro3BuiltIn.id, "Hacked Name"))
        controller.deleteCustomProfile(pro3BuiltIn.id)
        assertEquals(persistBeforeBuiltIn, persistCount)

        // Blank rename rejected
        assertFalse(controller.renameCustomProfile(forkedPro3.id, "   "))

        // Valid rename updates custom list, activeProfile, and persists
        assertTrue(controller.renameCustomProfile(forkedPro3.id, "Late Night Pro 3"))
        assertEquals("Late Night Pro 3", controller.state.value.activeProfile.name)
        assertEquals("Late Night Pro 3", controller.state.value.customProfiles.single().name)

        // Deleting active Pro 3 custom preset falls back to Pro 3 default (not hardcoded Pro 2)
        controller.deleteCustomProfile(forkedPro3.id)
        assertTrue(controller.state.value.customProfiles.isEmpty())
        assertEquals("pro3_jm1_tilt", controller.state.value.activeProfile.id)
        assertEquals("airpods_pro_3", controller.state.value.activeProfile.modelKey)
    }

    @Test
    fun findProfileByIdSearchesCustomProfilesBeforeBuiltInCatalog() {
        var savedJson: String? = null
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it) },
            onPersist = { savedJson = it },
        )
        val custom = BuiltInEqCatalog.defaultForModel("airpods_pro_2").copy(
            id = "custom_cold_start_1",
            name = "Studio Neutral",
            targetCurve = TargetCurve.CUSTOM,
            isBuiltIn = false,
        )
        controller.addCustomProfile(custom)
        controller.updateTilt { PersonalTiltConfig(bassShelfDb = 3.0f, spectralTiltDbPerOct = -0.6f) }

        val coldStart = AutoEqController(backendFactory = { FakeBackend(it) })
        coldStart.hydrate(savedJson)
        val restored = coldStart.findProfileById("custom_cold_start_1")
        assertEquals("custom_cold_start_1", restored?.id)
        assertEquals("Studio Neutral", restored?.name)
        coldStart.selectProfile(restored!!)
        assertEquals("custom_cold_start_1", coldStart.state.value.activeProfile.id)
        assertEquals(3.0f, coldStart.state.value.tilt.bassShelfDb, 0.01f)
        assertEquals(-0.6f, coldStart.state.value.tilt.spectralTiltDbPerOct, 0.01f)

        // Falls back to built-in catalog when ID is not in customProfiles
        assertEquals("pro2_harman_2019", coldStart.findProfileById("pro2_harman_2019")?.id)
    }

    @Test
    fun deferredPersistCoalescesContinuousGesturesUntilFlush() {
        var persistCount = 0
        var lastJson: String? = null
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it) },
            onPersist = {
                persistCount++
                lastJson = it
            },
        )
        repeat(10) { step ->
            controller.updateTilt(persistNow = false) { it.copy(bassShelfDb = step * 0.5f) }
        }
        assertEquals(0, persistCount)
        controller.flushPersist()
        assertEquals(1, persistCount)

        val restored = AutoEqController(backendFactory = { FakeBackend(it) })
        restored.hydrate(lastJson)
        assertEquals(4.5f, restored.state.value.tilt.bassShelfDb, 0.01f)
    }
}
