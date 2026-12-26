package com.podspaw

import com.podspaw.audio.engine.AutoEqController
import com.podspaw.audio.engine.AutoEqEngineStatus
import com.podspaw.audio.engine.EqBackend
import com.podspaw.audio.engine.EqBackendHealth
import com.podspaw.audio.engine.EqEngineMode
import com.podspaw.audio.engine.EqUndoAction
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.FilterType
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.audio.eq.PersonalTiltConfig
import com.podspaw.audio.eq.TargetCurve
import com.podspaw.feature.eq.freqToLogFraction
import com.podspaw.feature.eq.freqToLogSlider
import com.podspaw.feature.eq.logSliderToFreq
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
    fun undoRestoresDeletedBandAndExactOrder() {
        val controller = AutoEqController(backendFactory = { FakeBackend(it) })
        val initialProfile = controller.state.value.activeProfile
        val initialBands = initialProfile.bands
        assertTrue(initialBands.size >= 4)

        val deleteIdx = 2
        val afterDelete = initialBands.filterIndexed { i, _ -> i != deleteIdx }
        controller.updateActiveProfileBands(
            profile = initialProfile.copy(
                id = "custom_${initialProfile.modelKey}",
                bands = afterDelete,
                isBuiltIn = false,
            ),
            recordUndo = true,
            action = EqUndoAction.BAND_DELETED,
        )

        assertEquals(initialBands.size - 1, controller.state.value.activeProfile.bands.size)
        assertTrue(controller.state.value.canUndo)
        assertEquals(EqUndoAction.BAND_DELETED, controller.state.value.lastUndoAction)

        assertTrue(controller.undo())
        assertEquals(initialBands, controller.state.value.activeProfile.bands)
        assertEquals(initialProfile.id, controller.state.value.activeProfile.id)
        assertFalse(controller.state.value.canUndo)
    }

    @Test
    fun dragGestureBatchesIntoSingleUndoEntry() {
        var persistCount = 0
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it) },
            onPersist = { persistCount++ },
        )
        val initialProfile = controller.state.value.activeProfile
        val originalBand = initialProfile.bands[1]

        controller.beginDragEdit()
        for (step in 1..5) {
            val current = controller.state.value.activeProfile
            val updatedBands = current.bands.mapIndexed { i, b ->
                if (i == 1) b.copy(freqHz = 200.0 + step * 50.0, gainDb = step * 0.5) else b
            }
            controller.updateActiveProfileBands(
                profile = current.copy(
                    id = "custom_${current.modelKey}",
                    bands = updatedBands,
                    isBuiltIn = false,
                ),
                recordUndo = false,
                action = EqUndoAction.BAND_DRAGGED,
            )
        }

        // Mid-drag: no per-frame undo entries or disk writes
        assertFalse(controller.state.value.canUndo)
        assertEquals(0, persistCount)

        controller.endDragEdit()
        assertTrue(controller.state.value.canUndo)
        assertEquals(EqUndoAction.BAND_DRAGGED, controller.state.value.lastUndoAction)
        assertEquals(1, persistCount)
        assertEquals(450.0, controller.state.value.activeProfile.bands[1].freqHz, 0.01)

        // Single undo reverses the entire drag gesture
        assertTrue(controller.undo())
        assertEquals(originalBand, controller.state.value.activeProfile.bands[1])
        assertFalse(controller.state.value.canUndo)
        assertFalse(controller.undo())
    }

    @Test
    fun resetToDefaultRestoresBuiltInProfileAndIsUndoable() {
        val controller = AutoEqController(backendFactory = { FakeBackend(it) })
        val builtIn = BuiltInEqCatalog.defaultForModel("airpods_pro_2")
        val modified = builtIn.copy(
            id = "custom_${builtIn.modelKey}",
            bands = builtIn.bands.drop(1),
            isBuiltIn = false,
        )
        controller.updateActiveProfileBands(modified, recordUndo = true, action = EqUndoAction.BAND_DELETED)
        assertTrue(controller.state.value.isModifiedCustomProfile)

        controller.resetToDefault("airpods_pro_2")
        assertEquals(builtIn, controller.state.value.activeProfile)
        assertFalse(controller.state.value.isModifiedCustomProfile)
        assertEquals(EqUndoAction.PROFILE_RESET, controller.state.value.lastUndoAction)

        // Undo restores the modified profile
        assertTrue(controller.undo())
        assertEquals(modified, controller.state.value.activeProfile)
        assertTrue(controller.state.value.isModifiedCustomProfile)
    }

    @Test
    fun plainLanguageLabelsPreserveTechnicalLabels() {
        assertEquals("JM-1 (5128 Tilt)", TargetCurve.JM1_TILT.displayName)
        assertEquals("Balanced", TargetCurve.JM1_TILT.simpleName)
        assertEquals("Neutral", TargetCurve.JM1_NEUTRAL.simpleName)
        assertEquals("Harman", TargetCurve.HARMAN_2019.simpleName)
        assertEquals("Warm", TargetCurve.WARM_VOCAL.simpleName)

        assertEquals("PK", FilterType.PEAKING.apoCode)
        assertEquals("LSC", FilterType.LOW_SHELF.apoCode)
        assertEquals("HSC", FilterType.HIGH_SHELF.apoCode)
        assertEquals("Bell", FilterType.PEAKING.simpleLabel)
        assertEquals("Bass Shelf", FilterType.LOW_SHELF.simpleLabel)
        assertEquals("Treble Shelf", FilterType.HIGH_SHELF.simpleLabel)
    }

    @Test
    fun logFrequencySliderMapsMidpointToApprox565Hz() {
        assertEquals(20.0, logSliderToFreq(0f), 0.01)
        assertEquals(16000.0, logSliderToFreq(1f), 0.01)
        // 20 * sqrt(16000 / 20) = 20 * sqrt(800) ≈ 565.69 Hz
        assertEquals(565.69, logSliderToFreq(0.5f), 0.5)

        listOf(20.0, 100.0, 565.69, 1000.0, 4000.0, 16000.0).forEach { hz ->
            val roundTripped = logSliderToFreq(freqToLogSlider(hz))
            assertEquals(hz, roundTripped, 0.5)
        }

        assertEquals(0f, freqToLogFraction(20.0), 0.001f)
        assertEquals(1f, freqToLogFraction(20000.0), 0.001f)
        assertEquals(0.5f, freqToLogFraction(632.4555), 0.01f)
    }
}
