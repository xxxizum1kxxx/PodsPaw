package com.podspaw

import com.podspaw.audio.engine.AutoEqController
import com.podspaw.audio.engine.EqBackend
import com.podspaw.audio.engine.EqEngineMode
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.FilterType
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.audio.eq.PeqBand
import com.podspaw.audio.eq.PersonalTiltConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoEqControllerTest {

    private class FakeBackend(val sessionId: Int) : EqBackend {
        var lastEnabled: Boolean = false
        var lastProjected: GraphicEqProjector.ProjectedEq? = null
        var applyCount: Int = 0
        var released: Boolean = false
        override val backendName: String = "Fake($sessionId)"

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

        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_3")
        assertEquals("pro3_jm1_tilt", controller.state.value.activeProfile.id)
        assertTrue(controller.state.value.isEffectivelyActive)
        assertEquals(1, created.size)
        assertTrue(created.first().lastEnabled)

        controller.onAirPodsConnectionChanged(connected = false, eqModelKey = null)
        assertFalse(controller.state.value.isEffectivelyActive)
        assertFalse(created.first().lastEnabled)
        assertTrue(created.first().released)
    }

    @Test
    fun speakerRouteAndCallAutoBypassImmediately() {
        val created = mutableListOf<FakeBackend>()
        val controller = AutoEqController(backendFactory = { FakeBackend(it).also(created::add) })

        controller.onAudioRouteChanged(routedToAirPods = true)
        assertTrue(controller.state.value.isEffectivelyActive)
        assertEquals(1, created.size)

        // Switching to phone speaker bypasses & releases session 0 backend
        controller.onAudioRouteChanged(routedToAirPods = false)
        assertFalse(controller.state.value.isEffectivelyActive)
        assertTrue(created.last().released)

        // Back on AirPods, then VoIP/voice call arrives -> auto-yields immediately without tearing down HAL
        controller.onAudioRouteChanged(routedToAirPods = true)
        assertTrue(controller.state.value.isEffectivelyActive)
        val duringCallBackend = created.last()
        controller.onPlaybackStateChanged(mediaPlaying = true, inCall = true)
        assertFalse(controller.state.value.isEffectivelyActive)
        assertEquals("Yielded (call)", controller.state.value.backendStatus)
        assertFalse(duringCallBackend.lastEnabled)
        assertFalse("Bypass/in-call should keep backend alive for click-free resume", duringCallBackend.released)

        // Call ends -> resumes cleanly on the same backend
        controller.onPlaybackStateChanged(mediaPlaying = true, inCall = false)
        assertTrue(controller.state.value.isEffectivelyActive)
        assertTrue(duringCallBackend.lastEnabled)
    }

    @Test
    fun switchingGlobalToSessionModeReleasesOldBackendsCleanly() {
        val created = mutableMapOf<Int, FakeBackend>()
        val controller = AutoEqController(backendFactory = { FakeBackend(it).also { b -> created[it] = b } })

        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_2")
        assertTrue(created.containsKey(0))

        controller.setEngineMode(EqEngineMode.SESSION)
        assertTrue("Global session 0 backend must be released", created[0]?.released == true)
        assertEquals("Waiting for player", controller.state.value.backendStatus)

        controller.onSessionOpened(42)
        assertTrue(created[42]?.lastEnabled == true)
        assertEquals(1, controller.state.value.activeSessionsCount)

        controller.onSessionClosed(42)
        assertTrue(created[42]?.released == true)
        assertEquals(0, controller.state.value.activeSessionsCount)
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
    fun bypassAndIntensityScaleSafely() {
        val controller = AutoEqController(backendFactory = { FakeBackend(it) })
        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_2")
        assertTrue(controller.state.value.isEffectivelyActive)

        controller.toggleBypass()
        assertFalse(controller.state.value.isEffectivelyActive)

        controller.toggleBypass()
        assertTrue(controller.state.value.isEffectivelyActive)

        controller.setIntensityPercent(200) // clamped to 150
        assertEquals(150, controller.state.value.intensityPercent)
        controller.setIntensityPercent(-50) // clamped to 0
        assertEquals(0, controller.state.value.intensityPercent)
    }

    @Test
    fun updateActiveProfileBandsForksBuiltInProfileAndPersists() {
        var persistCount = 0
        var lastPersistedJson: String? = null
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it) },
            onPersist = {
                persistCount++
                lastPersistedJson = it
            },
        )
        controller.onAirPodsConnectionChanged(connected = true, eqModelKey = "airpods_pro_2")
        val original = controller.state.value.activeProfile
        assertTrue(original.isBuiltIn)

        val editedBands = original.bands + PeqBand(FilterType.PEAKING, 1000.0, 2.5, 1.4)
        controller.updateActiveProfileBands(editedBands)

        val state = controller.state.value
        val forked = state.activeProfile
        val expectedId = "custom_${original.modelKey}"
        assertEquals(expectedId, forked.id)
        assertFalse(forked.isBuiltIn)
        assertEquals(editedBands, forked.bands)
        assertEquals(original.name, forked.name)
        assertEquals(original.modelKey, forked.modelKey)
        assertEquals(original.modelDisplayName, forked.modelDisplayName)
        assertEquals(original.targetCurve, forked.targetCurve)
        assertEquals(original.preampDb, forked.preampDb, 0.0)
        assertEquals(original.sourceNote, forked.sourceNote)
        assertEquals(original.rawResponsePointsDb, forked.rawResponsePointsDb)
        assertEquals(original.targetResponsePointsDb, forked.targetResponsePointsDb)

        assertEquals(1, state.customProfiles.size)
        assertEquals(forked, state.customProfiles.single())
        assertEquals(expectedId, state.modelProfileSelection[original.modelKey])
        assertEquals(1, persistCount)
        assertTrue(lastPersistedJson != null && lastPersistedJson!!.contains(expectedId))
    }

    @Test
    fun updateActiveProfileBandsOnCustomProfilePreservesIdAndHandlesEmptyBands() {
        var persistCount = 0
        val controller = AutoEqController(
            backendFactory = { FakeBackend(it) },
            onPersist = { persistCount++ },
        )
        val custom = BuiltInEqCatalog.defaultForModel("airpods_pro_2").copy(
            id = "custom_imported_pro2",
            name = "Imported Pro 2",
            isBuiltIn = false,
        )
        controller.addCustomProfile(custom)
        assertEquals(1, persistCount)

        val updatedBands = listOf(PeqBand(FilterType.LOW_SHELF, 80.0, 3.0, 0.7))
        controller.updateActiveProfileBands(updatedBands)

        val afterFirstEdit = controller.state.value
        assertEquals("custom_imported_pro2", afterFirstEdit.activeProfile.id)
        assertFalse(afterFirstEdit.activeProfile.isBuiltIn)
        assertEquals(updatedBands, afterFirstEdit.activeProfile.bands)
        assertEquals(1, afterFirstEdit.customProfiles.size)
        assertEquals(updatedBands, afterFirstEdit.customProfiles.single().bands)
        assertEquals("custom_imported_pro2", afterFirstEdit.modelProfileSelection["airpods_pro_2"])
        assertEquals(2, persistCount)

        // Deleting the last band passes an empty list cleanly without crashing projection or persistence
        controller.updateActiveProfileBands(emptyList())
        val afterClear = controller.state.value
        assertEquals("custom_imported_pro2", afterClear.activeProfile.id)
        assertTrue(afterClear.activeProfile.bands.isEmpty())
        assertEquals(1, afterClear.customProfiles.size)
        assertTrue(afterClear.customProfiles.single().bands.isEmpty())
        assertEquals(0.0, afterClear.projectedPreampDb, 0.0)
        assertEquals(3, persistCount)
    }
}
