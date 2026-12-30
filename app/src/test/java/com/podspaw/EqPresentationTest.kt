package com.podspaw

import com.podspaw.audio.engine.AutoEqEngineStatus
import com.podspaw.audio.engine.AutoEqUiState
import com.podspaw.audio.engine.EqComparison
import com.podspaw.audio.eq.BuiltInEqCatalog
import com.podspaw.audio.eq.BuiltInProfileOverride
import com.podspaw.data.ListeningIssue
import com.podspaw.data.ListeningSync
import com.podspaw.data.PodsUiState
import com.podspaw.feature.dashboard.toQuickAutoEqSlice
import com.podspaw.feature.eq.displayGain
import com.podspaw.feature.eq.hasReportedEqAnc
import com.podspaw.feature.eq.selectableProfiles
import com.podspaw.feature.eq.toEqHeroSlice
import com.podspaw.feature.eq.toTargetCurveSlice
import com.podspaw.protocol.ListeningMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EqPresentationTest {
    private val state = AutoEqUiState(
        activeProfile = BuiltInEqCatalog.defaultForModel("airpods_4_anc"),
        airPodsConnected = true,
        matchedModelKey = "airpods_4_anc",
        activeBandCount = 32,
        projectedSampleRateHz = 44100,
        projectedPreampDb = -1.2,
        projectedStrictPreampDb = -1.9,
        projectedLoudnessDeltaDb = -2.7,
        engineStatus = AutoEqEngineStatus.Active(32),
    )

    @Test
    fun quickAndDetailedReadoutsShareTheTransportAndAuditionState() {
        val quick = state.toQuickAutoEqSlice()
        val hero = state.toEqHeroSlice()
        assertEquals(44100, quick.sampleRateHz)
        assertEquals(hero.projectedSampleRateHz, quick.sampleRateHz)
        assertEquals(32, hero.activeBandCount)
        assertTrue(quick.isProcessing && hero.canCompareOriginal)
        assertEquals(-1.9, hero.projectedStrictPreampDb, 1e-6)
        assertNull(hero.comparisonPreampDb)
        val comparison = state.copy(comparison = EqComparison.ORIGINAL)
        assertFalse(comparison.toQuickAutoEqSlice().isProcessing)
        assertEquals(-2.7, comparison.toEqHeroSlice().comparisonPreampDb!!, 1e-6)
        val preamp = state.copy(comparison = EqComparison.PREAMP_ONLY)
        assertEquals(-1.2, preamp.toEqHeroSlice().comparisonPreampDb!!, 1e-6)
        assertNull(preamp.copy(bypassed = true).toEqHeroSlice().comparisonPreampDb)
        assertEquals("0.0", displayGain(-0.004))
        val hold = state.copy(matchedModelKey = null)
        assertTrue(hold.toTargetCurveSlice().autoMatchOnHold && hold.toQuickAutoEqSlice().autoMatchOnHold)
        assertFalse(hold.toEqHeroSlice().referenceMatchesDevice)
        assertFalse(state.copy(matchedModelKey = "airpods_open").toEqHeroSlice().referenceMatchesDevice)
    }

    @Test
    fun ancLayersRequireAConfirmedCurrentMode() {
        val sync = ListeningSync(modeKnown = true)
        val known = PodsUiState(listeningSync = sync, listeningMode = ListeningMode.ANC)
        assertTrue(known.hasReportedEqAnc())
        assertFalse(PodsUiState().hasReportedEqAnc())
        assertFalse(known.copy(listeningMode = ListeningMode.ADAPTIVE).hasReportedEqAnc())
        assertFalse(known.copy(listeningSync = sync.copy(pendingMode = ListeningMode.OFF)).hasReportedEqAnc())
        assertFalse(known.copy(listeningSync = sync.copy(modeIssue = ListeningIssue.UNCONFIRMED)).hasReportedEqAnc())
    }

    @Test
    fun passiveProMenuOffersOnlyExplicitLegacyEditsAndLeavesCustomProfilesAvailable() {
        val saved = state.activeProfile.copy(id = "personal", isBuiltIn = false)
        val overrides = mapOf("ap4_jm1_tilt" to BuiltInProfileOverride(emptyList(), 0.0))
        val menu = state.copy(builtInOverrides = overrides, customProfiles = listOf(saved)).toTargetCurveSlice()
        val basic = menu.selectableProfiles("airpods_open", pro = false)
        val pro = menu.selectableProfiles("airpods_open", pro = true)
        assertEquals(BuiltInEqCatalog.forModel("airpods_open") + saved, basic)
        assertEquals(listOf("ap4_jm1_tilt"), (pro - basic.toSet()).map { it.id })
        assertEquals(listOf(saved), menu.selectableProfiles("unknown", pro = true))
        assertEquals(5, menu.selectableProfiles("airpods_4_anc", pro = true).size)
    }
}
