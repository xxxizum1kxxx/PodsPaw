package com.podspaw

import com.podspaw.audio.engine.AutoEqController
import com.podspaw.audio.engine.EqBackend
import com.podspaw.audio.engine.EqEngineMode
import com.podspaw.audio.eq.EqCatalogGenerator
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.feature.eq.listeningDrafts
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EqListeningDraftTest {
    private class RecordingBackend : EqBackend {
        override val backendName = "test"
        override val activeBandCount = 32
        override val sampleRateHz = 44100
        override val supportsSmartHeadroom = true
        var applied: GraphicEqProjector.ProjectedEq? = null
        var filtering = false
        var flatGain: Double? = null
        override fun apply(projected: GraphicEqProjector.ProjectedEq, enabled: Boolean) = apply(projected, enabled, null)
        override fun apply(
            projected: GraphicEqProjector.ProjectedEq,
            enabled: Boolean,
            bypassLoudnessMatchDb: Double?,
        ) {
            applied = projected
            filtering = enabled
            flatGain = bypassLoudnessMatchDb
        }
        override fun release() = Unit
    }

    private val backend = RecordingBackend()
    private val controller = AutoEqController(backendFactory = { backend }, workerDispatcher = Dispatchers.Unconfined)

    @Test
    fun everyDebugFilterMatchesTheOfflineExperimentAtBothRates() {
        for ((key, model) in EqCatalogGenerator.models) {
            val candidates = EqCatalogGenerator.pilot(key)
            val trials = listeningDrafts(model, ancOn = true)
            assertEquals(listOf("A", "B", "C", "D"), trials.map { it.profile.name })
            for (trial in trials) {
                val profile = trial.profile
                val reference = candidates.drafts.single { it.id == profile.name }
                assertEquals(reference.bands, profile.bands)
                assertFalse(profile.isBuiltIn)
                for (rate in listOf(44100, 48000)) {
                    val projection = GraphicEqProjector.project(profile, sampleRate = rate.toDouble())
                    assertEquals(reference.project(candidates.model, rate), projection)
                }
            }
        }
        assertTrue(listeningDrafts("airpods_4_anc", false).isEmpty())
        assertTrue(listeningDrafts("airpods_open", true).isEmpty())
        assertTrue(listeningDrafts(null, true).isEmpty())
    }

    @Test
    fun trialOverridesOnlyTheAudibleProjectionAndRestoresPreferencesWithoutAWrite() {
        controller.onAirPodsConnectionChanged(true, "airpods_pro_3")
        controller.onAudioRouteChanged(true)
        controller.setIntensityPercent(145)
        controller.updateTilt { it.copy(bassShelfDb = 4.0f, presenceGainDb = 3.5f, smartHeadroom = true) }
        val before = controller.state.value
        val beforeProjection = checkNotNull(backend.applied)
        val json = controller.exportPersistedJson()
        var writes = 0
        controller.onPersist = { writes++ }
        val trials = listeningDrafts("airpods_pro_3", true)
        controller.setComparison(trials[0])
        assertFalse(backend.filtering)
        assertNull(backend.flatGain)
        assertEquals(0.0, controller.state.value.projectedPreampDb, 0.0)
        for (trial in trials.drop(1)) {
            controller.setComparison(trial)
            val expected = backend.projectionFor(GraphicEqProjector.project(trial.profile, sampleRate = 44100.0))
            assertTrue(backend.filtering)
            assertEquals(trial, controller.state.value.projectedComparison)
            assertFalse(controller.state.value.usingSmartHeadroom)
            assertArrayEquals(expected.bandGainsDb, backend.applied!!.bandGainsDb, 1e-9)
            assertEquals(expected.strictPreampDb, controller.state.value.projectedPreampDb, 1e-9)
            assertEquals(before.activeProfile, controller.state.value.activeProfile)
            controller.setComparison(trial.copy(preampOnly = true))
            assertFalse(backend.filtering)
            assertEquals(expected.strictPreampDb, backend.flatGain!!, 1e-9)
            assertEquals(json, controller.exportPersistedJson())
        }
        controller.setComparison(null)
        assertEquals(0, writes)
        assertEquals(before, controller.state.value)
        assertEquals(beforeProjection, backend.applied)
    }

    @Test
    fun unverifiedRoutesAndOtherModelsCannotAcquireADraftAndSessionsCancelIt() {
        val trial = listeningDrafts("airpods_4_anc", true)[2]
        controller.onAirPodsConnectionChanged(true, "airpods_4_anc")
        controller.setComparison(trial)
        assertNull(controller.state.value.comparison)
        controller.onAudioRouteChanged(true)
        controller.setComparison(listeningDrafts("airpods_pro_3", true)[1])
        assertNull(controller.state.value.comparison)
        controller.setEngineMode(EqEngineMode.SESSION)
        controller.onSessionOpened(42, "player")
        controller.setComparison(trial)
        assertEquals(trial, controller.state.value.comparison)
        controller.onSessionClosed(42)
        assertNull(controller.state.value.comparison)
        controller.onSessionOpened(42, "player")
        assertEquals(null, controller.state.value.projectedComparison)
        controller.setComparison(trial)
        controller.onPlaybackStateChanged(mediaPlaying = true, inCall = true)
        assertFalse(backend.filtering)
        assertNull(controller.state.value.comparison)
        assertNull(backend.flatGain)
    }
}
