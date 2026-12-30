package com.podspaw

import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.BuiltInProfileOverride
import com.podspaw.audio.eq.EqProfileStore
import com.podspaw.audio.eq.FilterType
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.audio.eq.PeqBand
import com.podspaw.audio.eq.PersistedEqState
import com.podspaw.audio.eq.PersonalTiltConfig
import com.podspaw.audio.eq.TargetCurve
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EqProfileStoreAndTiltTest {

    @Test
    fun upperCutoffsAreStrictlyMonotonicEndingAt24kHz() {
        val cutoffs = GraphicEqProjector.UpperCutoffFrequenciesHz
        assertEquals(127, cutoffs.size)
        for (i in 0 until cutoffs.lastIndex) {
            assertTrue("Cutoff[$i]=${cutoffs[i]} must be < Cutoff[${i + 1}]=${cutoffs[i + 1]}", cutoffs[i] < cutoffs[i + 1])
            assertTrue("Cutoff[$i] must exceed Center[$i]", cutoffs[i] > GraphicEqProjector.CenterFrequenciesHz[i])
        }
        assertEquals(24000f, cutoffs.last(), 1f)
    }

    @Test
    fun personalTiltAppliesBassShelfPresenceAndSoftKneeTrebleGuard() {
        val tilt = PersonalTiltConfig(
            bassShelfDb = 3.0f,
            presenceGainDb = 1.5f,
            spectralTiltDbPerOct = -0.5f,
            trebleSmoothAbove8kHz = true,
        )
        assertTrue(tilt.tiltOffsetDb(100.0) > 1.0)
        assertEquals(0.0, tilt.tiltOffsetDb(1000.0), 0.01)
        assertTrue(tilt.tiltOffsetDb(10000.0) < -1.0)

        // Soft-knee guard untouched below 6.5 kHz, smooth partial knee at 7.5 kHz, tames extreme boosts at 10 kHz, preserves cuts
        assertEquals(4.0, tilt.applyTrebleGuard(6000.0, 4.0), 1e-6)
        val at7500 = tilt.applyTrebleGuard(7500.0, 4.0)
        assertTrue("Expected smooth partial attenuation at 7.5 kHz, got $at7500", at7500 in 2.2..3.9)
        assertTrue(tilt.applyTrebleGuard(10000.0, 6.0) < 3.0)
        assertEquals(-3.5, tilt.applyTrebleGuard(10000.0, -3.5), 1e-6)

        // Sanitized clamps presenceGainDb to [-4.5, +4.5] and generates wide 2.6 kHz (Q = 0.75) bell
        assertEquals(4.5f, PersonalTiltConfig(presenceGainDb = 9.0f).sanitized().presenceGainDb, 1e-6f)
        assertEquals(-4.5f, PersonalTiltConfig(presenceGainDb = -9.0f).sanitized().presenceGainDb, 1e-6f)
        val presenceBand = PersonalTiltConfig(presenceGainDb = 4.5f).toExtraBands().single()
        assertEquals(FilterType.PEAKING, presenceBand.type)
        assertEquals(2600.0, presenceBand.freqHz, 1e-6)
        assertEquals(4.5, presenceBand.gainDb, 1e-6)
        assertEquals(0.75, presenceBand.q, 1e-6)
    }

    @Test
    fun profileStoreRoundTripsAndRecoversFromCorruption() {
        val custom = BuiltInEqCatalog.defaultForModel("airpods_pro_2").copy(
            id = "user_custom_1",
            name = "My JM-1",
            isBuiltIn = false,
        )
        val state = PersistedEqState(
            customProfiles = listOf(custom),
            modelProfileSelection = mapOf("airpods_pro_2" to "user_custom_1"),
            tilt = PersonalTiltConfig(bassShelfDb = 2.0f, spectralTiltDbPerOct = -0.3f),
        )
        val json = EqProfileStore.encode(state)
        val restored = EqProfileStore.decode(json)
        assertEquals(1, restored.customProfiles.size)
        assertEquals("user_custom_1", restored.modelProfileSelection["airpods_pro_2"])
        assertEquals(2.0f, restored.tilt.bassShelfDb, 0.01f)

        // Corrupt JSON gracefully returns defaults
        val recovered = EqProfileStore.decode("{not-valid-json")
        assertTrue(recovered.customProfiles.isEmpty())
    }

    @Test
    fun profileStorePartialRecoveryAndAtomicFileRoundTrip() {
        val valid = BuiltInEqCatalog.defaultForModel("airpods_pro_2").copy(
            id = "valid_1",
            name = "Valid Profile",
            isBuiltIn = false,
        )
        val validJson = EqProfileStore.encode(PersistedEqState(customProfiles = listOf(valid)))
        val withCorruptEntry = validJson.replace(
            "\"customProfiles\":[",
            "\"customProfiles\":[{\"id\":123,\"bands\":\"bad\"},",
        )
        val salvaged = EqProfileStore.decode(withCorruptEntry)
        assertEquals(1, salvaged.customProfiles.size)
        assertEquals("valid_1", salvaged.customProfiles[0].id)

        val tmpFile = kotlin.io.path.createTempFile("podspaw_eq_", ".json").toFile()
        try {
            val state = PersistedEqState(
                customProfiles = listOf(valid),
                modelProfileSelection = mapOf("airpods_pro_2" to "valid_1"),
                tilt = PersonalTiltConfig(bassShelfDb = 1.5f),
                bypassedPackages = setOf("com.example.voip"),
            )
            EqProfileStore.writeToFileAtomic(tmpFile, state)
            val loaded = EqProfileStore.readFromFile(tmpFile)
            assertEquals(1, loaded.customProfiles.size)
            assertEquals("valid_1", loaded.modelProfileSelection["airpods_pro_2"])
            assertEquals(1.5f, loaded.tilt.bassShelfDb, 0.01f)
            assertTrue("com.example.voip" in loaded.bypassedPackages)
        } finally {
            tmpFile.delete()
        }
    }

    @Test
    fun pro2AndPro1Real5128PresetsContainCurveData() {
        val pro2 = BuiltInEqCatalog.defaultForModel("airpods_pro_2")
        val pro1 = BuiltInEqCatalog.defaultForModel("airpods_pro_1")
        assertEquals(64, pro2.rawResponsePointsDb.size)
        assertEquals(64, pro2.targetResponsePointsDb.size)
        assertEquals(64, pro1.rawResponsePointsDb.size)
    }

    @Test
    fun allSixModelsExposeFourCanonicalBuiltInCurvesWith64PointFrData() {
        val expectedOrder = listOf(
            TargetCurve.JM1_TILT,
            TargetCurve.JM1_NEUTRAL,
            TargetCurve.HARMAN_2019,
            TargetCurve.SMOOTH_TREBLE,
        )
        val modelKeys = listOf(
            "airpods_pro_3",
            "airpods_pro_2",
            "airpods_pro_1",
            "airpods_4_anc",
            "airpods_open",
            "airpods_max",
        )
        assertEquals(24, BuiltInEqCatalog.all.size)
        for (modelKey in modelKeys) {
            val profiles = BuiltInEqCatalog.forModel(modelKey)
            assertEquals("Expected 4 curves for $modelKey", 4, profiles.size)
            assertEquals("Unexpected curve order for $modelKey", expectedOrder, profiles.map { it.targetCurve })
            for (profile in profiles) {
                assertTrue("${profile.id} must be built-in", profile.isBuiltIn)
                assertEquals("${profile.id} raw FR length", 64, profile.rawResponsePointsDb.size)
                assertEquals("${profile.id} target FR length", 64, profile.targetResponsePointsDb.size)
                assertTrue("${profile.id} raw FR finite", profile.rawResponsePointsDb.all { it.isFinite() })
                assertTrue("${profile.id} target FR finite", profile.targetResponsePointsDb.all { it.isFinite() })
            }
        }
    }

    @Test
    fun builtInOverridesRoundTripRecoverPartiallyAndStayBackwardCompatible() {
        val overrideBands = listOf(
            PeqBand(FilterType.LOW_SHELF, 105.0, 2.5, 0.71),
            PeqBand(FilterType.PEAKING, 1000.0, -1.5, 1.4),
        )
        val state = PersistedEqState(
            builtInOverrides = mapOf(
                "pro3_harman_2019" to BuiltInProfileOverride(bands = overrideBands, preampDb = -3.0),
            ),
        )
        val encoded = EqProfileStore.encode(state)
        val decoded = EqProfileStore.decode(encoded)
        assertEquals(1, decoded.builtInOverrides.size)
        assertEquals(overrideBands, decoded.builtInOverrides["pro3_harman_2019"]?.bands)
        assertEquals(-3.0, decoded.builtInOverrides["pro3_harman_2019"]!!.preampDb, 1e-6)

        // Partial recovery keeps valid override when customProfiles contains a corrupt entry
        val withCorruptProfile = encoded.replace(
            "\"customProfiles\":[]",
            "\"customProfiles\":[{\"id\":999,\"bands\":\"bad\"}]",
        )
        val salvaged = EqProfileStore.decode(withCorruptProfile)
        assertEquals(overrideBands, salvaged.builtInOverrides["pro3_harman_2019"]?.bands)

        // Backward compatibility: older JSON lacking builtInOverrides and new tilt fields decodes cleanly
        val legacyJson = """{"customProfiles":[],"modelProfileSelection":{},"tilt":{"bassShelfDb":2.0,"spectralTiltDbPerOct":-0.3,"trebleSmoothAbove8kHz":true},"bypassedPackages":[],"schemaVersion":1}"""
        val legacy = EqProfileStore.decode(legacyJson)
        assertTrue(legacy.builtInOverrides.isEmpty())
        assertEquals(2.0f, legacy.tilt.bassShelfDb, 1e-5f)
        assertEquals(0.0f, legacy.tilt.presenceGainDb, 1e-5f)
        assertFalse(legacy.tilt.smartHeadroom)
        for (explicit in listOf(false, true)) {
            val configured = legacy.copy(tilt = legacy.tilt.copy(smartHeadroom = explicit))
            assertEquals(explicit, EqProfileStore.decode(EqProfileStore.encode(configured)).tilt.smartHeadroom)
        }
        assertEquals(true, legacy.tilt.loudnessMatchedBypass)
    }
}
