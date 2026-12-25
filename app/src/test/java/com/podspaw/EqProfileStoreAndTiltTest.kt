package com.podspaw

import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.EqProfileStore
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.audio.eq.PersistedEqState
import com.podspaw.audio.eq.PersonalTiltConfig
import org.junit.Assert.assertEquals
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
    fun personalTiltAppliesBassShelfAnd8kHzGuard() {
        val tilt = PersonalTiltConfig(bassShelfDb = 3.0f, spectralTiltDbPerOct = -0.5f, trebleSmoothAbove8kHz = true)
        assertTrue(tilt.tiltOffsetDb(100.0) > 1.0)
        assertEquals(0.0, tilt.tiltOffsetDb(1000.0), 0.01)
        assertTrue(tilt.tiltOffsetDb(10000.0) < -1.0)

        // 8 kHz guard tames extreme positive boost while preserving cuts
        assertTrue(tilt.applyTrebleGuard(10000.0, 6.0) < 3.0)
        assertEquals(-3.5, tilt.applyTrebleGuard(10000.0, -3.5), 1e-6)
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
    fun pro2AndPro1Real5128PresetsContainCurveData() {
        val pro2 = BuiltInEqCatalog.defaultForModel("airpods_pro_2")
        val pro1 = BuiltInEqCatalog.defaultForModel("airpods_pro_1")
        assertEquals(64, pro2.rawResponsePointsDb.size)
        assertEquals(64, pro2.targetResponsePointsDb.size)
        assertEquals(64, pro1.rawResponsePointsDb.size)
    }
}
