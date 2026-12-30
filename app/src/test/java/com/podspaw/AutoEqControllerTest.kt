package com.podspaw

import android.content.SharedPreferences
import com.podspaw.audio.engine.AutoEqController
import com.podspaw.audio.engine.AutoEqEngineStatus
import com.podspaw.audio.engine.AutoEqUiState
import com.podspaw.audio.engine.EqBackend
import com.podspaw.audio.engine.EqBackendHealth
import com.podspaw.audio.engine.EqComparison
import com.podspaw.audio.engine.EqEngineMode
import com.podspaw.audio.engine.EqUndoAction
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.FilterType
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.audio.eq.PeqBand
import com.podspaw.audio.eq.PersonalTiltConfig
import com.podspaw.audio.eq.TargetCurve
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DiagnosticsLog
import com.podspaw.feature.eq.freqToLogFraction
import com.podspaw.feature.eq.freqToLogSlider
import com.podspaw.feature.eq.logSliderToFreq
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class AutoEqControllerTest {

    private class FakeBackend(
        val sessionId: Int,
        initialHealth: EqBackendHealth = EqBackendHealth.ACTIVE_DYNAMICS,
        initialFailureReason: String? = null,
        private val onApply: ((Thread) -> Unit)? = null,
        private val onRelease: ((Thread) -> Unit)? = null,
        override val activeBandCount: Int = 127,
        override val sampleRateHz: Int = 48000,
        override val supportsSmartHeadroom: Boolean = false,
    ) : EqBackend {
        var lastEnabled: Boolean = false
        var lastProjected: GraphicEqProjector.ProjectedEq? = null
        var lastBypassLoudnessMatchDb: Double? = null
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

        fun simulateHealthChange(newHealth: EqBackendHealth, reason: String? = null, notify: Boolean = true) {
            currentHealth = newHealth
            currentFailureReason = reason
            if (notify) healthListener?.invoke()
        }

        override fun apply(projected: GraphicEqProjector.ProjectedEq, enabled: Boolean) {
            apply(projected, enabled, bypassLoudnessMatchDb = null)
        }

        override fun apply(
            projected: GraphicEqProjector.ProjectedEq,
            enabled: Boolean,
            bypassLoudnessMatchDb: Double?,
        ) {
            lastProjected = projected
            lastEnabled = enabled
            lastBypassLoudnessMatchDb = bypassLoudnessMatchDb
            applyCount++
            onApply?.invoke(Thread.currentThread())
        }

        override fun release() {
            released = true
            onRelease?.invoke(Thread.currentThread())
        }
    }

    @Test
    fun autoMatchesModelOnConnectAndBypassesOnDisconnect() {
        val created = mutableListOf<FakeBackend>()
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it).also(created::add) },
            workerDispatcher = Dispatchers.Unconfined,
        )

        assertEquals(AutoEqEngineStatus.Standby(otherOutput = false), controller.state.value.engineStatus)

        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_3")
        assertEquals("pro3_jm1_tilt", controller.state.value.activeProfile.id)
        assertTrue(controller.state.value.isEffectivelyActive)
        assertEquals(AutoEqEngineStatus.Active(127), controller.state.value.engineStatus)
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
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it).also(created::add) },
            workerDispatcher = Dispatchers.Unconfined,
        )

        controller.onAudioRouteChanged(routedToAirPods = true)
        assertTrue(controller.state.value.autoMatchOnHold)
        assertTrue(created.isEmpty())
        controller.onAirPodsConnectionChanged(true, "airpods_pro_3")
        assertTrue(controller.state.value.isEffectivelyActive)
        assertEquals(AutoEqEngineStatus.Active(127), controller.state.value.engineStatus)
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
        assertEquals(AutoEqEngineStatus.Active(127), controller.state.value.engineStatus)
        assertTrue(duringCallBackend.lastEnabled)
    }

    @Test
    fun switchingGlobalToSessionModeReleasesOldBackendsCleanlyAndUpdatesStatusOnClose() {
        val created = mutableMapOf<Int, FakeBackend>()
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it).also { b -> created[it] = b } },
            workerDispatcher = Dispatchers.Unconfined,
        )

        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_2")
        assertTrue(created.containsKey(0))
        assertEquals(AutoEqEngineStatus.Active(127), controller.state.value.engineStatus)

        controller.setEngineMode(EqEngineMode.SESSION)
        assertTrue("Global session 0 backend must be released", created[0]?.released == true)
        assertEquals(AutoEqEngineStatus.WaitingForPlayer, controller.state.value.engineStatus)

        controller.onSessionOpened(42)
        assertTrue(created[42]?.lastEnabled == true)
        assertEquals(1, controller.state.value.activeSessionsCount)
        assertEquals(AutoEqEngineStatus.Active(127), controller.state.value.engineStatus)

        controller.onSessionOpened(43)
        assertEquals(2, controller.state.value.activeSessionsCount)
        assertEquals(AutoEqEngineStatus.Active(127), controller.state.value.engineStatus)

        // Closing one of two sessions stays active
        controller.onSessionClosed(42)
        assertTrue(created[42]?.released == true)
        assertEquals(1, controller.state.value.activeSessionsCount)
        assertEquals(AutoEqEngineStatus.Active(127), controller.state.value.engineStatus)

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
            workerDispatcher = Dispatchers.Unconfined,
        )

        // Legacy 5-band fallback emits DegradedLegacyFallback
        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_2")
        assertEquals(AutoEqEngineStatus.DegradedLegacyFallback, controller.state.value.engineStatus)

        // Runtime write failure transitions to EngineFailed via health callback
        created.last().simulateHealthChange(EqBackendHealth.FAILED, "HAL rejected write")
        assertEquals(AutoEqEngineStatus.EngineFailed("HAL rejected write"), controller.state.value.engineStatus)

        // retryEngine() releases broken backend and recovers when new backend is healthy
        val failedBackend = created.last()
        nextHealth = EqBackendHealth.ACTIVE_DYNAMICS
        nextReason = null
        controller.retryEngine()
        assertTrue("Broken backend must be released on retryEngine()", failedBackend.released)
        assertEquals(2, created.size)
        assertEquals(AutoEqEngineStatus.Active(127), controller.state.value.engineStatus)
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
            workerDispatcher = Dispatchers.Unconfined,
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
            workerDispatcher = Dispatchers.Unconfined,
        )
        val custom = BuiltInEqCatalog.defaultForModel("airpods_pro_2").copy(
            id = "custom_warm",
            name = "Warm Pro 2",
            isBuiltIn = false,
        )
        controller.addCustomProfile(custom)
        controller.selectProfile(custom)
        controller.updateTilt { PersonalTiltConfig(bassShelfDb = 2.5f, spectralTiltDbPerOct = -0.4f) }

        val restored = AutoEqController(
            backendFactory = { FakeBackend(it) },
            workerDispatcher = Dispatchers.Unconfined,
        )
        restored.hydrate(savedJson)
        assertEquals(1, restored.state.value.customProfiles.size)
        assertEquals("custom_warm", restored.state.value.modelProfileSelection["airpods_pro_2"])
        assertEquals(2.5f, restored.state.value.tilt.bassShelfDb, 0.01f)

        controller.deleteCustomProfile("custom_warm")
        assertTrue(controller.state.value.customProfiles.isEmpty())
    }

    @Test
    fun bypassDisabledAndIntensityScaleSafely() {
        val created = mutableListOf<FakeBackend>()
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it).also(created::add) },
            workerDispatcher = Dispatchers.Unconfined,
        )
        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_2")
        assertTrue(controller.state.value.isEffectivelyActive)
        assertEquals(AutoEqEngineStatus.Active(127), controller.state.value.engineStatus)

        controller.toggleBypass()
        assertFalse(controller.state.value.isEffectivelyActive)
        assertFalse(created.first().lastEnabled)
        assertEquals(AutoEqEngineStatus.Bypassed, controller.state.value.engineStatus)

        controller.toggleBypass()
        assertTrue(controller.state.value.isEffectivelyActive)
        assertTrue(created.first().lastEnabled)
        assertEquals(AutoEqEngineStatus.Active(127), controller.state.value.engineStatus)

        controller.setEnabled(false)
        assertFalse(controller.state.value.isEffectivelyActive)
        assertEquals(AutoEqEngineStatus.Disabled, controller.state.value.engineStatus)
        assertTrue(created.first().released)

        controller.setEnabled(true)
        assertEquals(AutoEqEngineStatus.Active(127), controller.state.value.engineStatus)

        controller.setIntensityPercent(200) // clamped to 150
        assertEquals(150, controller.state.value.intensityPercent)
        controller.setIntensityPercent(-50) // clamped to 0
        assertEquals(0, controller.state.value.intensityPercent)

        // Disabling EQ detaches and releases the active backend
        controller.setEnabled(false)
        assertTrue(created.last().released)
    }

    @Test
    fun reportsNegotiatedBandCountAndResistsStaleFailedSession() {
        var sessionCounter = 0
        val created = mutableMapOf<Int, FakeBackend>()
        val controller = AutoEqController(
            backendFactory = { id ->
                val health = if (id == 99) EqBackendHealth.FAILED else EqBackendHealth.ACTIVE_DYNAMICS
                object : EqBackend {
                    override val backendName = "Fake32($id)"
                    override val health = health
                    override val activeBandCount = 32
                    override val failureReason = if (id == 99) "stale" else null
                    override fun apply(projected: GraphicEqProjector.ProjectedEq, enabled: Boolean) = Unit
                    override fun release() { sessionCounter++ }
                }
            },
            workerDispatcher = Dispatchers.Unconfined,
        )

        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_3")
        assertEquals(AutoEqEngineStatus.Active(32), controller.state.value.engineStatus)
        assertEquals(32, controller.state.value.activeBandCount)

        // Reference-counted system bypass (e.g. Find My chime)
        controller.setSystemBypass("find_my", true)
        assertFalse(controller.state.value.isEffectivelyActive)
        controller.setSystemBypass("find_my", false)
        assertTrue(controller.state.value.isEffectivelyActive)

        // SESSION mode: one failed stale session (99) does NOT fail healthy session (42)
        controller.setEngineMode(EqEngineMode.SESSION)
        controller.onSessionOpened(42, "com.spotify.music")
        controller.onSessionOpened(99, "com.dead.player")
        assertEquals(AutoEqEngineStatus.Active(32), controller.state.value.engineStatus)

        // Own package is always ignored in SESSION mode
        controller.onSessionOpened(77, "com.podspaw")
        assertEquals(2, controller.state.value.activeSessionsCount)
        assertTrue(created.isEmpty() && sessionCounter >= 1)
    }

    @Test
    fun negotiatedPerSessionProjectionDrivesBothTelemetryAndComparison() {
        val first = FakeBackend(1, activeBandCount = 32, sampleRateHz = 44100, supportsSmartHeadroom = true)
        val second = FakeBackend(2, activeBandCount = 16, supportsSmartHeadroom = false)
        val controller = AutoEqController(
            backendFactory = { if (it == 1) first else second },
            workerDispatcher = Dispatchers.Unconfined,
        )
        controller.setEngineMode(EqEngineMode.SESSION)
        controller.updateTilt { it.copy(smartHeadroom = true, presenceGainDb = 4.5f) }
        controller.onAirPodsConnectionChanged(true, "airpods_pro_3")
        assertFalse(controller.state.value.usingSmartHeadroom)
        controller.onSessionOpened(1)
        assertTrue(controller.state.value.usingSmartHeadroom)
        assertEquals(44100, controller.state.value.projectedSampleRateHz)
        val firstProjection = first.lastProjected!!
        assertEquals(32, firstProjection.bandGainsDb.size)
        assertEquals(22050f, firstProjection.upperCutoffFrequenciesHz.last(), 0f)
        assertTrue(firstProjection.preampDb > firstProjection.strictPreampDb)
        assertEquals(firstProjection.strictPreampDb, controller.state.value.projectedStrictPreampDb, 1e-9)
        controller.onSessionOpened(2)
        val secondProjection = second.lastProjected!!
        val state = controller.state.value
        assertFalse(state.usingSmartHeadroom)
        assertTrue(state.tilt.smartHeadroom)
        assertEquals(16, state.activeBandCount)
        assertEquals(48000, state.projectedSampleRateHz)
        assertEquals(secondProjection.strictPreampDb, state.projectedPreampDb, 1e-9)
        assertEquals(secondProjection.kWeightedLoudnessDeltaDb, state.projectedLoudnessDeltaDb, 1e-9)
        controller.setComparingOriginal(true)
        for (backend in listOf(first, second)) {
            val match = backend.lastProjected!!.kWeightedLoudnessDeltaDb.coerceIn(-12.0, 0.0)
            assertEquals(match, backend.lastBypassLoudnessMatchDb!!, 1e-9)
        }
        second.simulateHealthChange(EqBackendHealth.FAILED, "preempted")
        assertTrue(first.lastEnabled)
        assertEquals(32, controller.state.value.activeBandCount)
        assertFalse(controller.state.value.comparingOriginal)
        second.simulateHealthChange(EqBackendHealth.ACTIVE_DYNAMICS)
        assertTrue(second.lastEnabled)
        assertEquals(16, controller.state.value.activeBandCount)
        assertEquals(null, second.lastBypassLoudnessMatchDb)
    }

    @Test
    fun comparisonEndsWhenReconciliationDetectsDegradationBeforeTheCallback() {
        val backend = FakeBackend(0, supportsSmartHeadroom = true)
        val controller = AutoEqController(backendFactory = { backend }, workerDispatcher = Dispatchers.Unconfined)
        controller.updateTilt { it.copy(smartHeadroom = true, presenceGainDb = 3f) }
        controller.onAirPodsConnectionChanged(true, "airpods_pro_3")
        controller.setComparison(EqComparison.PREAMP_ONLY)
        assertEquals(EqComparison.PREAMP_ONLY, controller.state.value.projectedComparison)
        assertFalse(backend.lastEnabled)

        // Backend callbacks can be asynchronous or missing. The next reconciliation sees the new health.
        backend.simulateHealthChange(EqBackendHealth.DEGRADED_LEGACY_FALLBACK, notify = false)
        controller.onPlaybackStateChanged(mediaPlaying = true, inCall = false)
        val state = controller.state.value
        assertEquals(AutoEqEngineStatus.DegradedLegacyFallback, state.engineStatus)
        assertEquals(null, state.comparison)
        assertEquals(null, state.projectedComparison)
        assertTrue(backend.lastEnabled)
        assertFalse(state.usingSmartHeadroom)
        assertEquals(state.projectedStrictPreampDb, backend.lastProjected!!.preampDb, 0.00001)
        assertEquals(null, backend.lastBypassLoudnessMatchDb)
    }

    @Test
    fun releaseAllBackendsDisablesAndReleasesEveryActiveBackend() {
        val created = mutableMapOf<Int, FakeBackend>()
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it).also { b -> created[it] = b } },
            workerDispatcher = Dispatchers.Unconfined,
        )
        controller.setEngineMode(EqEngineMode.SESSION)
        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_2")
        controller.onSessionOpened(10)
        controller.onSessionOpened(20)
        assertEquals(2, created.size)
        assertTrue(created[10]?.lastEnabled == true)
        assertTrue(created[20]?.lastEnabled == true)

        controller.setComparison(EqComparison.PREAMP_ONLY)
        controller.releaseAllBackends()
        assertEquals(AutoEqEngineStatus.Standby(), controller.state.value.engineStatus)
        assertEquals(null, controller.state.value.projectedComparison)
        controller.setComparingOriginal(true)
        assertFalse(controller.state.value.comparingOriginal)
        assertTrue(created[10]?.released == true)
        assertTrue(created[20]?.released == true)
        assertFalse(created[10]?.lastEnabled == true)
        assertFalse(created[20]?.lastEnabled == true)
    }

    @Test
    fun atomicHydrateTriggersAtMostOneStateUpdateAndZeroAppliesWhenDisconnected() = runTest {
        val created = mutableListOf<FakeBackend>()
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it).also(created::add) },
            workerDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        val emissions = mutableListOf<AutoEqUiState>()
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            controller.state.collect { emissions.add(it) }
        }
        assertEquals(1, emissions.size) // initial StateFlow value

        controller.hydrate(
            rawJson = "[]",
            enabled = true,
            autoMatch = false,
            intensityPercent = 85,
            engineMode = EqEngineMode.SESSION,
            selectedProfileId = "pro3_jm1_tilt",
        )
        advanceUntilIdle()

        val updatesAfterInitial = emissions.size - 1
        assertTrue("Expected at most 1 state update on hydrate, got $updatesAfterInitial", updatesAfterInitial <= 1)
        assertEquals(0, created.size)
        assertEquals(false, controller.state.value.autoMatch)
        assertEquals(85, controller.state.value.intensityPercent)
        assertEquals(EqEngineMode.SESSION, controller.state.value.engineMode)
        assertEquals("pro3_jm1_tilt", controller.state.value.activeProfile.id)
        collector.cancel()
    }

    @Test
    fun unchangedSettersTriggerZeroAppliesAndZeroDiagnosticsLogs() {
        val created = mutableListOf<FakeBackend>()
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it).also(created::add) },
            workerDispatcher = Dispatchers.Unconfined,
        )
        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_2")
        controller.onAudioRouteChanged(routedToAirPods = true)
        controller.onSessionOpened(7)
        val backend = created.single()
        val currentProfile = controller.state.value.activeProfile

        DiagnosticsLog.clear()
        val baselineApplies = backend.applyCount

        controller.setEnabled(true)
        controller.setBypassed(false)
        controller.setAutoMatch(true)
        controller.setIntensityPercent(100)
        controller.setEngineMode(EqEngineMode.GLOBAL)
        controller.selectProfile(currentProfile)
        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_2")
        controller.onAudioRouteChanged(routedToAirPods = true)
        controller.onPlaybackStateChanged(mediaPlaying = false, inCall = false)
        controller.onSessionOpened(7)

        assertEquals(baselineApplies, backend.applyCount)
        assertEquals(0, DiagnosticsLog.lines.value.size)
    }

    @Test
    fun rapidIntensityBurstCoalescesToLatestOnBackgroundDispatcher() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val created = mutableListOf<FakeBackend>()
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it).also(created::add) },
            workerDispatcher = dispatcher,
        )

        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_2")
        advanceUntilIdle()
        val backend = created.single()
        backend.applyCount = 0

        for (pct in listOf(40, 55, 70, 90, 125, 135)) {
            controller.setIntensityPercent(pct)
        }
        // Nothing executed synchronously on the caller thread before the worker dispatcher runs
        assertEquals(0, backend.applyCount)

        advanceUntilIdle()
        assertEquals(1, backend.applyCount)
        val expected = GraphicEqProjector.project(controller.state.value.activeProfile, 135)
        assertEquals(expected, backend.lastProjected)
    }

    @Test
    fun backendApplyAndReleaseExecuteOffCallerThread() {
        val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "test-autoeq-worker") }
        val dispatcher = executor.asCoroutineDispatcher()
        try {
            val callerThread = Thread.currentThread()
            val applyLatch = CountDownLatch(1)
            val releaseLatch = CountDownLatch(1)
            var applyThread: Thread? = null
            var releaseThread: Thread? = null

            val controller = AutoEqController(
                backendFactory = { id ->
                    FakeBackend(
                        sessionId = id,
                        onApply = { t ->
                            applyThread = t
                            applyLatch.countDown()
                        },
                        onRelease = { t ->
                            releaseThread = t
                            releaseLatch.countDown()
                        },
                    )
                },
                workerDispatcher = dispatcher,
            )

            controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_2")
            assertTrue("Expected backend.apply to run on worker thread", applyLatch.await(3, TimeUnit.SECONDS))
            assertNotEquals(callerThread, applyThread)

            controller.onAirPodsConnectionChanged(connected = false, eqModelKey = null)
            assertTrue("Expected backend.release to run on worker thread", releaseLatch.await(3, TimeUnit.SECONDS))
            assertNotEquals(callerThread, releaseThread)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun appSettingsSetSkipsSharedPreferencesEditWhenUnchanged() {
        val editCalls = AtomicInteger(0)
        val applyCalls = AtomicInteger(0)

        val editorProxy = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java),
        ) { proxy, method, _ ->
            when (method.name) {
                "apply" -> {
                    applyCalls.incrementAndGet()
                    null
                }
                "commit" -> true
                else -> proxy
            }
        } as SharedPreferences.Editor

        val prefsProxy = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "edit" -> {
                    editCalls.incrementAndGet()
                    editorProxy
                }
                "contains" -> false
                else -> null
            }
        } as SharedPreferences

        val key = AppSettings.register("test_equality_guard_intensity", 100)
        AppSettings.setPreferencesForTest(prefsProxy)
        try {
            AppSettings.set(key, 100)
            assertEquals(0, editCalls.get())
            assertEquals(0, applyCalls.get())

            AppSettings.set(key, 80)
            assertEquals(1, editCalls.get())
            assertEquals(1, applyCalls.get())

            AppSettings.set(key, 80)
            assertEquals(1, editCalls.get())
            assertEquals(1, applyCalls.get())
        } finally {
            AppSettings.setPreferencesForTest(null)
            AppSettings.set(key, 100)
        }
    }

    @Test
    fun disconnectedTiltAndBandEditsComputeExactProjectedPreamp() {
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it) },
            workerDispatcher = Dispatchers.Unconfined,
        )
        val basePreamp = controller.state.value.projectedPreampDb
        controller.updateTilt { PersonalTiltConfig(bassShelfDb = 5.0f, spectralTiltDbPerOct = 0.0f) }
        val expected = GraphicEqProjector.project(
            controller.state.value.activeProfile,
            controller.state.value.intensityPercent,
            controller.state.value.tilt,
        ).preampDb
        assertEquals(expected, controller.state.value.projectedPreampDb, 1e-6)
        assertNotEquals(basePreamp, controller.state.value.projectedPreampDb, 1e-6)
    }

    @Test
    fun editingMultipleProfilesInPlaceUpdatesOverridesAndCustomProfilesWithoutForking() {
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it) },
            workerDispatcher = Dispatchers.Unconfined,
        )
        val jm1 = BuiltInEqCatalog.byId("pro2_jm1_tilt")!!
        val harman = BuiltInEqCatalog.byId("pro2_harman_2019")!!

        val editedJm1 = controller.withUpdatedBands(jm1, jm1.bands + PeqBand(FilterType.PEAKING, 1000.0, 1.5, 1.4))
        controller.updateActiveProfileBands(editedJm1)

        val editedHarman = controller.withUpdatedBands(harman, harman.bands + PeqBand(FilterType.PEAKING, 2000.0, -1.0, 1.2))
        controller.updateActiveProfileBands(editedHarman)

        assertTrue(editedJm1.isBuiltIn)
        assertTrue(editedHarman.isBuiltIn)
        assertEquals(TargetCurve.JM1_TILT, editedJm1.targetCurve)
        assertEquals(TargetCurve.HARMAN_2019, editedHarman.targetCurve)
        assertTrue(controller.state.value.customProfiles.isEmpty())
        assertEquals(2, controller.state.value.builtInOverrides.size)

        // Editing an existing custom profile updates it in place without creating duplicates
        val custom = controller.createBlankCustomProfile("airpods_pro_2", "AirPods Pro 2", "Custom")
        controller.addCustomProfile(custom)
        val editedCustom = controller.withUpdatedBands(custom, listOf(PeqBand(FilterType.PEAKING, 500.0, 2.0, 1.2)))
        controller.updateActiveProfileBands(editedCustom)
        assertEquals(custom.id, editedCustom.id)
        assertEquals(custom.name, editedCustom.name)
        assertEquals(1, controller.state.value.customProfiles.size)
        assertEquals(custom.id, controller.state.value.customProfiles.first().id)
    }

    @Test
    fun renameAndDeleteRespectImmutabilityAndModelKeyFallback() {
        var persistCount = 0
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it) },
            onPersist = { persistCount++ },
            workerDispatcher = Dispatchers.Unconfined,
        )
        val pro3BuiltIn = BuiltInEqCatalog.defaultForModel("airpods_pro_3")
        val customPro3 = controller.createBlankCustomProfile("airpods_pro_3", "AirPods Pro 3", "Custom")
        controller.addCustomProfile(customPro3)

        // Built-in presets cannot be renamed or deleted
        val persistBeforeBuiltIn = persistCount
        assertFalse(controller.renameCustomProfile(pro3BuiltIn.id, "Hacked Name"))
        controller.deleteCustomProfile(pro3BuiltIn.id)
        assertEquals(persistBeforeBuiltIn, persistCount)

        // Blank rename rejected
        assertFalse(controller.renameCustomProfile(customPro3.id, "   "))

        // Valid rename updates custom list, activeProfile, and persists
        assertTrue(controller.renameCustomProfile(customPro3.id, "Late Night Pro 3"))
        assertEquals("Late Night Pro 3", controller.state.value.activeProfile.name)
        assertEquals("Late Night Pro 3", controller.state.value.customProfiles.single().name)

        // Deleting active Pro 3 custom preset falls back to Pro 3 default (not hardcoded Pro 2)
        controller.deleteCustomProfile(customPro3.id)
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
            workerDispatcher = Dispatchers.Unconfined,
        )
        val custom = BuiltInEqCatalog.defaultForModel("airpods_pro_2").copy(
            id = "custom_cold_start_1",
            name = "Studio Neutral",
            targetCurve = TargetCurve.CUSTOM,
            isBuiltIn = false,
        )
        controller.addCustomProfile(custom)
        controller.updateTilt { PersonalTiltConfig(bassShelfDb = 3.0f, spectralTiltDbPerOct = -0.6f) }

        val coldStart = AutoEqController(
            backendFactory = { FakeBackend(it) },
            workerDispatcher = Dispatchers.Unconfined,
        )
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
            workerDispatcher = Dispatchers.Unconfined,
        )
        repeat(10) { step ->
            controller.updateTilt(persistNow = false) { it.copy(bassShelfDb = step * 0.5f) }
        }
        assertEquals(0, persistCount)
        controller.flushPersist()
        assertEquals(1, persistCount)

        val restored = AutoEqController(
            backendFactory = { FakeBackend(it) },
            workerDispatcher = Dispatchers.Unconfined,
        )
        restored.hydrate(lastJson)
        assertEquals(4.5f, restored.state.value.tilt.bassShelfDb, 0.01f)
    }

    @Test
    fun undoRestoresDeletedBandAndPreservesUnrelatedTilt() {
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it) },
            workerDispatcher = Dispatchers.Unconfined,
        )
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
        controller.updateTilt { it.copy(bassShelfDb = 3.5f) }

        assertEquals(initialBands.size - 1, controller.state.value.activeProfile.bands.size)
        assertTrue(controller.state.value.canUndo)
        assertEquals(EqUndoAction.BAND_DELETED, controller.state.value.lastUndoAction)

        assertTrue(controller.undo())
        assertEquals(initialBands, controller.state.value.activeProfile.bands)
        assertEquals(initialProfile.id, controller.state.value.activeProfile.id)
        assertEquals(3.5f, controller.state.value.tilt.bassShelfDb, 0.01f)
        assertFalse(controller.state.value.canUndo)
    }

    @Test
    fun dragGestureBatchesIntoSingleUndoEntry() {
        var persistCount = 0
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it) },
            onPersist = { persistCount++ },
            workerDispatcher = Dispatchers.Unconfined,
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
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it) },
            workerDispatcher = Dispatchers.Unconfined,
        )
        val builtIn = BuiltInEqCatalog.defaultForModel("airpods_pro_2")
        val modified = builtIn.copy(
            id = "custom_${builtIn.modelKey}",
            bands = builtIn.bands.drop(1),
            isBuiltIn = false,
        )
        controller.updateActiveProfileBands(modified, recordUndo = true, action = EqUndoAction.BAND_DELETED)
        assertFalse(controller.state.value.activeProfile.isBuiltIn)

        controller.resetToDefault("airpods_pro_2")
        assertEquals(builtIn, controller.state.value.activeProfile)
        assertTrue(controller.state.value.activeProfile.isBuiltIn)
        assertEquals(EqUndoAction.PROFILE_RESET, controller.state.value.lastUndoAction)

        // Undo restores the modified profile
        assertTrue(controller.undo())
        assertEquals(modified, controller.state.value.activeProfile)
        assertFalse(controller.state.value.activeProfile.isBuiltIn)
    }

    @Test
    fun plainLanguageLabelsPreserveTechnicalLabels() {
        assertEquals("JM-1 (5128 Tilt)", TargetCurve.JM1_TILT.displayName)
        assertEquals("Balanced", TargetCurve.JM1_TILT.simpleName)
        assertEquals("Neutral", TargetCurve.JM1_NEUTRAL.simpleName)
        assertEquals("Dynamic", TargetCurve.HARMAN_2019.simpleName)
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

    @Test
    fun inPlaceBuiltInEditOverridesWithoutForkingAndSurvivesSwitchAndHydrate() {
        var savedJson: String? = null
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it) },
            onPersist = { savedJson = it },
            workerDispatcher = Dispatchers.Unconfined,
        )
        val harmanFactory = BuiltInEqCatalog.byId("pro3_harman_2019")!!
        val balancedFactory = BuiltInEqCatalog.byId("pro3_jm1_tilt")!!
        controller.selectProfile(harmanFactory)
        assertFalse(controller.state.value.isActiveBuiltInModified)

        val editedBands = harmanFactory.bands.mapIndexed { idx, band ->
            if (idx == 0) band.copy(gainDb = 3.5) else band
        }
        val edited = controller.withUpdatedBands(harmanFactory, editedBands)
        assertTrue(edited.isBuiltIn)
        assertEquals("pro3_harman_2019", edited.id)
        controller.updateActiveProfileBands(edited, recordUndo = true, action = EqUndoAction.BAND_EDITED)

        assertTrue("Built-in edit must not fork into customProfiles", controller.state.value.customProfiles.isEmpty())
        assertTrue(controller.state.value.isActiveBuiltInModified)
        assertEquals(3.5, controller.state.value.activeProfile.bands[0].gainDb, 1e-6)

        // Switching to another built-in curve keeps Harman override intact and reports Balanced as unmodified
        controller.selectProfile(balancedFactory)
        assertFalse(controller.state.value.isActiveBuiltInModified)
        controller.selectProfile(harmanFactory)
        assertTrue(controller.state.value.isActiveBuiltInModified)
        assertEquals(3.5, controller.state.value.activeProfile.bands[0].gainDb, 1e-6)

        // Cold-start hydrate restores override cleanly
        val restored = AutoEqController(
            backendFactory = { FakeBackend(it) },
            workerDispatcher = Dispatchers.Unconfined,
        )
        restored.hydrate(savedJson, selectedProfileId = "pro3_harman_2019")
        assertTrue(restored.state.value.isActiveBuiltInModified)
        assertEquals(3.5, restored.state.value.activeProfile.bands[0].gainDb, 1e-6)
        assertEquals(3.5, restored.builtInProfilesForModel("airpods_pro_3")[2].bands[0].gainDb, 1e-6)
    }

    @Test
    fun restoreActiveBuiltInToFactoryStaysOnCurrentCurveAndIsUndoable() {
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it) },
            workerDispatcher = Dispatchers.Unconfined,
        )
        val harmanFactory = BuiltInEqCatalog.byId("pro3_harman_2019")!!
        controller.selectProfile(harmanFactory)

        val edited = controller.withUpdatedBands(
            harmanFactory,
            harmanFactory.bands + PeqBand(FilterType.PEAKING, 1000.0, 2.0, 1.4),
        )
        controller.updateActiveProfileBands(edited, recordUndo = true, action = EqUndoAction.BAND_ADDED)
        assertTrue(controller.state.value.isActiveBuiltInModified)

        assertTrue(controller.restoreActiveBuiltInToFactory())
        assertEquals("pro3_harman_2019", controller.state.value.activeProfile.id)
        assertEquals(harmanFactory.bands, controller.state.value.activeProfile.bands)
        assertFalse(controller.state.value.isActiveBuiltInModified)
        assertEquals(EqUndoAction.PROFILE_RESET, controller.state.value.lastUndoAction)

        // Undo brings back the modified Harman bands
        assertTrue(controller.undo())
        assertEquals("pro3_harman_2019", controller.state.value.activeProfile.id)
        assertEquals(edited.bands, controller.state.value.activeProfile.bands)
        assertTrue(controller.state.value.isActiveBuiltInModified)
    }

    @Test
    fun createBlankCustomProfileUsesZeroBandsNumberedNamesAndRawFr() {
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it) },
            workerDispatcher = Dispatchers.Unconfined,
        )
        val first = controller.createBlankCustomProfile(
            modelKey = "airpods_pro_3",
            modelDisplayName = "AirPods Pro 3",
            baseName = "Custom",
        )
        controller.addCustomProfile(first)

        val second = controller.createBlankCustomProfile(
            modelKey = "airpods_pro_3",
            modelDisplayName = "AirPods Pro 3",
            baseName = "Custom",
        )
        controller.addCustomProfile(second)

        assertEquals("Custom 1", first.name)
        assertEquals("Custom 2", second.name)
        assertTrue(first.bands.isEmpty())
        assertEquals(0.0, first.preampDb, 1e-6)
        assertEquals(TargetCurve.CUSTOM, first.targetCurve)
        assertFalse(first.isBuiltIn)
        assertEquals(64, first.rawResponsePointsDb.size)
        assertTrue(first.targetResponsePointsDb.isEmpty())
    }

    @Test
    fun preampOnlyUsesTheSameProjectedGainOnEachSessionWithoutLevelMatching() {
        val backends = mutableMapOf<Int, FakeBackend>()
        val controller = AutoEqController(
            backendFactory = { id ->
                FakeBackend(id, activeBandCount = if (id == 1) 16 else 127).also { backends[id] = it }
            },
            workerDispatcher = Dispatchers.Unconfined,
        )
        controller.setEngineMode(EqEngineMode.SESSION)
        controller.updateTilt { it.copy(loudnessMatchedBypass = false) }
        controller.onAirPodsConnectionChanged(true, "airpods_4_anc")
        controller.onSessionOpened(1, "one")
        controller.onSessionOpened(2, "two")
        val original = backends.mapValues { it.value.lastProjected!!.preampDb }
        assertEquals(2, original.size)
        assertNotEquals(original[1]!!, original[2]!!, 1e-5)
        controller.setComparison(EqComparison.PREAMP_ONLY)
        assertEquals(EqComparison.PREAMP_ONLY, controller.state.value.comparison)
        backends.forEach { (id, backend) ->
            assertFalse(backend.lastEnabled)
            assertEquals(original.getValue(id), backend.lastBypassLoudnessMatchDb!!, 1e-6)
        }
        controller.setComparison(EqComparison.ORIGINAL)
        assertTrue(backends.values.all { !it.lastEnabled && it.lastBypassLoudnessMatchDb == null })
        controller.setComparison(null)
        assertTrue(backends.values.all { it.lastEnabled && it.lastBypassLoudnessMatchDb == null })
        controller.setComparison(EqComparison.PREAMP_ONLY)
        controller.setBypassed(true)
        assertEquals(null, controller.state.value.comparison)
        assertTrue(backends.values.all { !it.lastEnabled && it.lastBypassLoudnessMatchDb == null })
    }

    @Test
    fun preampOnlyCancelsAtProfileChangeAndCannotAttachToLegacy() {
        val backend = FakeBackend(0)
        val controller = AutoEqController(backendFactory = { backend }, workerDispatcher = Dispatchers.Unconfined)
        controller.onAirPodsConnectionChanged(true, "airpods_pro_3")
        controller.setComparison(EqComparison.PREAMP_ONLY)
        assertNotEquals(backend.lastProjected!!.kWeightedLoudnessDeltaDb, backend.lastBypassLoudnessMatchDb!!, 1e-5)
        controller.addCustomProfile(controller.createBlankCustomProfile("airpods_pro_3", "Pro", "My PEQ"))
        assertEquals(null, controller.state.value.comparison)
        assertTrue(backend.lastEnabled)
        backend.simulateHealthChange(EqBackendHealth.DEGRADED_LEGACY_FALLBACK)
        controller.setComparison(EqComparison.PREAMP_ONLY)
        assertEquals(null, controller.state.value.comparison)
        assertEquals(null, backend.lastBypassLoudnessMatchDb)
    }

    @Test
    fun matchingIsTransientAndInterruptedComparisonsNeverRelatch() {
        val backend = FakeBackend(0)
        val controller = AutoEqController(backendFactory = { backend }, workerDispatcher = Dispatchers.Unconfined)
        controller.onAirPodsConnectionChanged(true, "airpods_4_anc")
        assertTrue(backend.lastEnabled)
        assertEquals(null, backend.lastBypassLoudnessMatchDb)
        val expected = controller.state.value.projectedLoudnessDeltaDb.coerceIn(-12.0, 0.0)
        assertTrue(expected < 0.0)
        controller.setComparingOriginal(true)
        assertFalse(controller.state.value.bypassed)
        assertFalse(controller.state.value.isEffectivelyActive)
        assertFalse(backend.lastEnabled)
        assertEquals(expected, backend.lastBypassLoudnessMatchDb!!, 1e-6)
        controller.updateTilt { it.copy(loudnessMatchedBypass = false) }
        assertFalse(backend.lastEnabled)
        assertEquals(null, backend.lastBypassLoudnessMatchDb)
        controller.updateTilt { it.copy(loudnessMatchedBypass = true) }
        assertEquals(expected, backend.lastBypassLoudnessMatchDb!!, 1e-6)

        controller.onPlaybackStateChanged(mediaPlaying = true, inCall = true)
        assertFalse(controller.state.value.comparingOriginal)
        assertEquals(null, backend.lastBypassLoudnessMatchDb)
        controller.onPlaybackStateChanged(mediaPlaying = true, inCall = false)
        assertTrue(backend.lastEnabled)
        controller.setComparingOriginal(true)
        controller.setSystemBypass("find_my", true)
        assertEquals(null, backend.lastBypassLoudnessMatchDb)
        controller.setSystemBypass("find_my", false)
        assertTrue(backend.lastEnabled)
        controller.setComparingOriginal(true)
        controller.setEnabled(false)
        assertTrue(backend.released)
        assertFalse(controller.state.value.comparingOriginal)
        assertEquals(null, backend.lastBypassLoudnessMatchDb)
    }

    @Test
    fun everyNormalOffPathClearsComparisonAndRestoresWithoutGain() {
        val backend = FakeBackend(0)
        val controller = AutoEqController(backendFactory = { backend }, workerDispatcher = Dispatchers.Unconfined)
        controller.onAirPodsConnectionChanged(true, "airpods_pro_3")
        val actions = listOf<() -> Unit>(
            { controller.toggleBypass() },
            { controller.setBypassed(true) },
            { controller.setQuickEnabled(false) },
            { controller.toggleQuick() },
            { controller.hydrate(bypassed = true) },
        )
        actions.forEach { off ->
            controller.setComparingOriginal(true)
            assertTrue(backend.lastBypassLoudnessMatchDb!! < 0.0)
            off()
            controller.setComparingOriginal(true)
            assertTrue(controller.state.value.bypassed)
            assertFalse(controller.state.value.comparingOriginal)
            assertFalse(backend.lastEnabled)
            assertEquals(null, backend.lastBypassLoudnessMatchDb)
            controller.setQuickEnabled(true)
            assertTrue(backend.lastEnabled)
        }
        controller.setComparingOriginal(true)
        controller.hydrate()
        assertTrue(backend.lastEnabled)
        assertFalse(controller.state.value.comparingOriginal)
    }

    @Test
    fun routeLossDisconnectAndBackendDegradationEndComparison() {
        val created = mutableListOf<FakeBackend>()
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it).also(created::add) },
            workerDispatcher = Dispatchers.Unconfined,
        )
        controller.onAirPodsConnectionChanged(true, "airpods_pro_3")
        controller.setComparingOriginal(true)
        controller.onAudioRouteChanged(false)
        assertTrue(created.last().released)
        assertEquals(null, created.last().lastBypassLoudnessMatchDb)
        controller.onAudioRouteChanged(true)
        assertTrue(created.last().lastEnabled)
        controller.setComparingOriginal(true)
        controller.onAirPodsConnectionChanged(false, null)
        assertFalse(controller.state.value.comparingOriginal)
        assertTrue(created.last().released)
        controller.onAirPodsConnectionChanged(true, "airpods_pro_3")
        controller.onAudioRouteChanged(true)
        controller.setComparingOriginal(true)
        created.last().simulateHealthChange(EqBackendHealth.DEGRADED_LEGACY_FALLBACK)
        controller.setComparingOriginal(true)
        assertFalse(controller.state.value.comparingOriginal)
        assertTrue(created.last().lastEnabled)
        assertEquals(null, created.last().lastBypassLoudnessMatchDb)
    }

    @Test
    fun sessionOwnerChangesAndLiveExclusionsReleaseTheAffectedEngine() {
        val created = mutableListOf<FakeBackend>()
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it).also(created::add) },
            workerDispatcher = Dispatchers.Unconfined,
        )
        controller.setEngineMode(EqEngineMode.SESSION)
        controller.onAirPodsConnectionChanged(true, "airpods_4_anc")
        controller.onSessionOpened(42, "music.one")
        controller.setComparingOriginal(true)
        assertTrue(created.single().lastBypassLoudnessMatchDb!! < 0.0)
        controller.onSessionOpened(43, "music.two")
        assertFalse(controller.state.value.comparingOriginal)
        assertTrue(created.all { it.lastEnabled })
        controller.setComparingOriginal(true)
        controller.hydrate(rawJson = """{"bypassedPackages":["music.one"]}""")
        assertTrue(created.first().released)
        assertEquals(null, created.first().lastBypassLoudnessMatchDb)
        assertTrue(created.last().lastEnabled)
        controller.setComparingOriginal(true)
        controller.onSessionOpened(43, "music.one")
        assertTrue(created.last().released)
        assertEquals(AutoEqEngineStatus.WaitingForPlayer, controller.state.value.engineStatus)
        controller.setComparingOriginal(true)
        assertFalse(controller.state.value.comparingOriginal)
    }
}
