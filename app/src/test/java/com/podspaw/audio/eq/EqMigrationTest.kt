package com.podspaw.audio.eq

import com.podspaw.audio.engine.AutoEqController
import com.podspaw.audio.engine.EqEngineMode
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EqMigrationTest {
    private val open = """
        {"id":"user-4","name":"Personal","modelKey":"airpods_4_anc","modelDisplayName":"AirPods 4",
         "targetCurve":"CUSTOM","preampDb":-15.0,"isBuiltIn":false,
         "bands":[{"freqHz":600.0,"gainDb":0.6,"q":0.85}]}
    """.trimIndent()
    private val max = open.replace("airpods_4_anc", "airpods_max").replace("user-4", "user-max")
    private val override = """{"bands":[{"freqHz":780.0,"gainDb":1.0,"q":0.95}],"preampDb":-17}"""
    private val mainObject = """
        {"schemaVersion":1, "customProfiles":[$open,$max],
         "modelProfileSelection":{"airpods_4_anc":"user-4","airpods_max":"user-max"},
         "tilt":{"bassShelfDb":-1.0}, "bypassedPackages":["player.one","player.two"],
         "builtInOverrides":{"ap4_jm1_tilt":$override}}
    """.trimIndent()

    @Test
    fun bareListAndSchemaOneInferOnlyMissingCouplingAndRetainExplicitChoices() {
        for (text in listOf("[$open,$max]", mainObject)) {
            val state = EqProfileStore.decode(text)
            assertEquals(AcousticCouplingClass.SEMI_OPEN_CONCHA, state.customProfiles[0].couplingClass)
            assertEquals(AcousticCouplingClass.OVER_EAR_CIRCUMAURAL, state.customProfiles[1].couplingClass)
            assertEquals(state, EqProfileStore.decode(EqProfileStore.encode(state)))
        }
        val explicit = open.replace("\"bands\"", "\"couplingClass\":\"IN_EAR_OCCLUDED\",\"bands\"")
        assertEquals(AcousticCouplingClass.IN_EAR_OCCLUDED, EqProfileStore.decode("[$explicit]").customProfiles.single().couplingClass)
        val branch = mainObject.replace("\"bassShelfDb\":-1.0", """
            "presenceGainDb":4.3,"smartHeadroom":true,"loudnessMatchedBypass":false
        """.trimIndent())
        val restored = EqProfileStore.decode(branch)
        assertEquals(4.3f, restored.tilt.presenceGainDb, 0f)
        assertTrue(restored.tilt.smartHeadroom)
        assertFalse(restored.tilt.loudnessMatchedBypass)
        assertEquals(restored, EqProfileStore.decode(EqProfileStore.encode(restored)))
    }

    @Test
    fun partialRecoverySalvagesUnrelatedSelectionsAndExclusionsIdempotently() {
        val damaged = mainObject.replace("[$open,$max]", "[$open,{},$max,$open]")
            .replace("\"player.one\"", "{},\"player.one\"")
            .replace("\"airpods_max\":\"user-max\"", "\"invalid\":{},\"airpods_max\":\"user-max\"")
        val state = EqProfileStore.decode(damaged)
        assertEquals(listOf("user-4", "user-max"), state.customProfiles.map { it.id })
        assertEquals("user-max", state.modelProfileSelection["airpods_max"])
        assertEquals(setOf("player.one", "player.two"), state.bypassedPackages)
        assertEquals(state, EqProfileStore.decode(EqProfileStore.encode(state)))
        for (text in listOf(null, "", "{}", "[]", "broken")) assertEquals(PersistedEqState(), EqProfileStore.decode(text))
    }

    @Test
    fun restoredOverrideReplacesAllFactoryBandsAndRecomputesLevelsOnBothLoads() {
        val controller = AutoEqController(
            backendFactory = { error("Disconnected restore must not attach") },
            workerDispatcher = Dispatchers.Unconfined,
        )
        fun load(text: String) = controller.hydrate(
            rawJson = text, bypassed = true, enabled = true, engineMode = EqEngineMode.SESSION,
            intensityPercent = 85, autoMatch = false, selectedProfileId = "ap4_jm1_tilt",
        )
        load(mainObject)
        val first = controller.state.value
        assertFalse(first.autoMatch)
        assertEquals(85, first.intensityPercent)
        assertEquals(EqEngineMode.SESSION, first.engineMode)
        assertTrue(first.bypassed && first.enabled && !first.comparingOriginal)
        assertEquals(listOf(PeqBand(freqHz = 780.0, gainDb = 1.0, q = 0.95)), first.activeProfile.bands)
        assertEquals(GraphicEqProjector.computeSafePreamp(first.activeProfile.bands), first.activeProfile.preampDb, 1e-8)
        assertEquals(GraphicEqProjector.project(first.activeProfile, 85, first.tilt).preampDb, first.projectedPreampDb, 1e-8)
        load(controller.exportPersistedJson())
        assertEquals(first, controller.state.value)
        assertTrue(controller.restoreActiveBuiltInToFactory())
        assertTrue(controller.undo())
        assertEquals(first.activeProfile, controller.state.value.activeProfile)
    }
}
