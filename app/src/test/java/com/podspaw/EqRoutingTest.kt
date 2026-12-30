package com.podspaw

import com.podspaw.audio.engine.AutoEqController
import com.podspaw.audio.engine.EqBackend
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.BuiltInProfileOverride
import com.podspaw.audio.eq.EqProfileStore
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.audio.eq.PeqBand
import com.podspaw.audio.eq.PersistedEqState
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.ModelEvidence
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EqRoutingTest {
    private class RecordingBackend : EqBackend {
        override val backendName = "recording"
        var enabled = false
        var released = false
        override fun apply(projected: GraphicEqProjector.ProjectedEq, enabled: Boolean) {
            check(!released)
            this.enabled = enabled
        }
        override fun release() {
            check(!enabled)
            released = true
        }
    }

    private val backends = mutableListOf<RecordingBackend>()
    private val controller = AutoEqController(
        backendFactory = { RecordingBackend().also(backends::add) },
        workerDispatcher = Dispatchers.Unconfined,
    )

    @Test
    fun guessesConflictsAndUnreviewedAliasesCannotAcquireFactoryBands() {
        val base = PodsUiState(deviceAddress = "00:00:00:00:00:01", modelEvidence = ModelEvidence.DIRECT)
        for (model in listOf(AirPodsModels.AirPods5, AirPodsModels.AirPods5WCC,
            AirPodsModels.AirPodsMaxUSBC, AirPodsModels.AirPodsMax2)
        ) {
            assertNull(base.copy(model = model).automaticEqKey)
        }
        val anc = base.copy(model = AirPodsModels.AirPods4ANC)
        for (evidence in ModelEvidence.entries) {
            val allowed = evidence in setOf(ModelEvidence.PAIRING, ModelEvidence.DIRECT, ModelEvidence.ADVERTISEMENT)
            assertEquals(if (allowed) "airpods_4_anc" else null, anc.copy(modelEvidence = evidence).automaticEqKey)
        }
        assertNull(anc.copy(deviceAddress = null).automaticEqKey)
        assertEquals("airpods_open", base.copy(model = AirPodsModels.AirPods4).automaticEqKey)
        assertEquals("airpods_max", base.copy(model = AirPodsModels.AirPodsMax).automaticEqKey)
        assertTrue(BuiltInEqCatalog.forModel("future").isEmpty())
        assertTrue(BuiltInEqCatalog.defaultForModel("future").bands.isEmpty())
        controller.onAirPodsConnectionChanged(true, "future")
        assertTrue(controller.state.value.autoMatchOnHold)
        assertTrue(backends.isEmpty())
    }

    @Test
    fun manualChoiceOnUnknownRouteIsTemporaryAndReidentificationReleasesStaleEffects() {
        controller.onAirPodsConnectionChanged(true, null, deviceId = "airpods_5")
        assertTrue(backends.isEmpty())
        controller.selectProfile(BuiltInEqCatalog.byId("ap4_smooth_treble")!!)
        assertTrue(backends.single().enabled)
        controller.onAirPodsConnectionChanged(true, null, deviceId = "airpods_5")
        assertTrue(controller.state.value.manualForConnection)
        controller.onAirPodsConnectionChanged(false, null)
        assertTrue(backends.single().released)
        controller.onAirPodsConnectionChanged(true, null, deviceId = "airpods_5")
        assertTrue(controller.state.value.autoMatchOnHold)
        assertEquals(1, backends.size)
        controller.onAirPodsConnectionChanged(true, "airpods_4_anc")
        assertEquals("ap4_jm1_tilt", controller.state.value.activeProfile.id)
        assertFalse("airpods_4_anc" in controller.state.value.modelProfileSelection)
        controller.setComparingOriginal(true)
        controller.onAirPodsConnectionChanged(true, null, deviceId = "airpods_4_anc")
        assertTrue(backends.last().released)
        assertFalse(controller.state.value.comparingOriginal)
        assertTrue(controller.state.value.autoMatchOnHold)
    }

    @Test
    fun replacingAPairWithTheSameModelEndsTransientPlaybackAndReprobesTheRoute() {
        val first = PodsUiState(
            deviceAddress = "00:00:00:00:00:AA", model = AirPodsModels.AirPods4, modelEvidence = ModelEvidence.DIRECT,
        )
        val second = first.copy(deviceAddress = "00:00:00:00:00:BB")
        assertFalse(first.copy(deviceAddress = first.deviceAddress!!.lowercase()).changedEqPair(first))
        assertTrue(second.changedEqPair(first))
        controller.onAirPodsConnectionChanged(true, first.automaticEqKey, deviceId = first.model.id)
        controller.selectProfile(BuiltInEqCatalog.byId("open_smooth_treble")!!)
        controller.selectProfile(BuiltInEqCatalog.byId("ap4_harman_2019")!!)
        controller.setComparingOriginal(true)
        assertTrue(controller.state.value.manualForConnection && controller.state.value.comparingOriginal)
        val old = backends.single()
        controller.onAirPodsConnectionChanged(
            true, second.automaticEqKey, deviceId = second.model.id, pairChanged = second.changedEqPair(first),
        )
        assertTrue(old.released)
        assertEquals(2, backends.size)
        assertTrue(backends.last().enabled)
        assertFalse(controller.state.value.manualForConnection)
        assertFalse(controller.state.value.comparingOriginal)
        assertEquals("open_smooth_treble", controller.state.value.activeProfile.id)
        assertEquals(mapOf("airpods_open" to "open_smooth_treble"), controller.state.value.modelProfileSelection)
        assertFalse(controller.exportPersistedJson().contains("00:00:00"))
    }

    @Test
    fun globalSelectionFallbackAndPerDeviceEditsSurviveAcrossConnections() {
        controller.hydrate(selectedProfileId = "ap4_smooth_treble")
        controller.onAirPodsConnectionChanged(true, "airpods_open")
        assertEquals("open_jm1_tilt", controller.state.value.activeProfile.id)
        controller.onAirPodsConnectionChanged(true, "airpods_4_anc")
        assertEquals("ap4_smooth_treble", controller.state.value.activeProfile.id)
        controller.onAirPodsConnectionChanged(true, "airpods_open")
        controller.selectProfile(BuiltInEqCatalog.byId("ap4_harman_2019")!!)
        assertTrue(controller.state.value.manualForConnection)
        controller.onAirPodsConnectionChanged(false, null)
        controller.onAirPodsConnectionChanged(true, "airpods_4_anc")
        assertEquals("ap4_smooth_treble", controller.state.value.activeProfile.id)
    }

    @Test
    fun legacyAncOverrideStaysOnItsKeyAndManualGlobalChoiceWinsUntilRematching() {
        val custom = listOf(PeqBand(freqHz = 540.0, gainDb = 0.6))
        val saved = PersistedEqState(
            modelProfileSelection = mapOf("airpods_open" to "ap4_jm1_tilt", "airpods_4_anc" to "ap4_jm1_tilt"),
            builtInOverrides = mapOf("ap4_jm1_tilt" to BuiltInProfileOverride(custom, -8.0)),
        )
        controller.hydrate(rawJson = EqProfileStore.encode(saved), selectedProfileId = "ap4_jm1_tilt", autoMatch = false)
        controller.onAirPodsConnectionChanged(true, "airpods_open")
        assertEquals(custom, controller.state.value.activeProfile.bands)
        controller.setAutoMatch(true)
        assertEquals("open_jm1_tilt", controller.state.value.activeProfile.id)
        assertFalse(controller.state.value.isActiveBuiltInModified)
        controller.onAirPodsConnectionChanged(true, "airpods_4_anc")
        assertEquals(custom, controller.state.value.activeProfile.bands)
        controller.onAirPodsConnectionChanged(false, null)
        val original = controller.state.value.activeProfile
        controller.onAirPodsConnectionChanged(false, "airpods_max", preview = true)
        assertEquals("airpods_max", controller.state.value.activeProfile.modelKey)
        assertFalse(controller.state.value.shouldAttachBackend)
        controller.onAirPodsConnectionChanged(false, null)
        assertEquals(original, controller.state.value.activeProfile)
    }
}
