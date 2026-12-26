package com.podspaw

import android.content.SharedPreferences
import com.podspaw.audio.engine.AutoEqController
import com.podspaw.audio.engine.AutoEqEngineStatus
import com.podspaw.audio.engine.AutoEqUiState
import com.podspaw.audio.engine.EqBackend
import com.podspaw.audio.engine.EqBackendHealth
import com.podspaw.audio.engine.EqEngineMode
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.audio.eq.PersonalTiltConfig
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DiagnosticsLog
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
        initialHealth: EqBackendHealth = EqBackendHealth.ACTIVE_127_BAND,
        initialFailureReason: String? = null,
        private val onApply: ((Thread) -> Unit)? = null,
        private val onRelease: ((Thread) -> Unit)? = null,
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
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it).also(created::add) },
            workerDispatcher = Dispatchers.Unconfined,
        )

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
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it).also { b -> created[it] = b } },
            workerDispatcher = Dispatchers.Unconfined,
        )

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
        assertEquals(AutoEqEngineStatus.Active127Band, controller.state.value.engineStatus)

        controller.toggleBypass()
        assertFalse(controller.state.value.isEffectivelyActive)
        assertFalse(created.first().lastEnabled)
        assertEquals(AutoEqEngineStatus.Bypassed, controller.state.value.engineStatus)

        controller.toggleBypass()
        assertTrue(controller.state.value.isEffectivelyActive)
        assertTrue(created.first().lastEnabled)
        assertEquals(AutoEqEngineStatus.Active127Band, controller.state.value.engineStatus)

        controller.setEnabled(false)
        assertFalse(controller.state.value.isEffectivelyActive)
        assertEquals(AutoEqEngineStatus.Disabled, controller.state.value.engineStatus)
        assertTrue(created.first().released)

        controller.setEnabled(true)
        assertEquals(AutoEqEngineStatus.Active127Band, controller.state.value.engineStatus)

        controller.setIntensityPercent(200) // clamped to 150
        assertEquals(150, controller.state.value.intensityPercent)
        controller.setIntensityPercent(-50) // clamped to 0
        assertEquals(0, controller.state.value.intensityPercent)

        // Disabling EQ detaches and releases the active backend
        controller.setEnabled(false)
        assertTrue(created.last().released)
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

        controller.releaseAllBackends()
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
}
