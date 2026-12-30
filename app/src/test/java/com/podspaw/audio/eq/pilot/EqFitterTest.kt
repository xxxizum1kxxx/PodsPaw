package com.podspaw.audio.eq

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ln
import kotlin.math.pow

class EqFitterTest {
    private val model = BuiltInEqCatalog.defaultForModel("airpods_4_anc")
    private val observation = checkNotNull(EqEvidence.scenario("ap4anc", "anc-on"))

    /** Deliberately synthetic fixtures exercise the solver and cannot be used as pilot evidence. */
    private fun synthetic(family: String, gain: Double): EqScenario {
        val shape = EvaluationGrid.values { gain / (1.0 + (ln(it / 3000.0) / 0.48).pow(4)) }
        return observation.copy(
            source = observation.source.copy(id = "fixture-$family", family = family, use = EvidenceUse.COMPARABLE),
            residualDb = shape,
            label = "fixture-$family",
        )
    }

    @Test
    fun unapprovedPilotCannotChangeAnyOfTheTwentyFourPublishedPresets() {
        val published = CatalogSnapshot.all.filter { it.revision == CatalogSnapshot.CONTRAST }
        val slots = listOf("jm1_tilt", "jm1_neutral", "harman_2019", "smooth_treble")
        val order = listOf("pro3", "pro2", "pro1", "ap4", "open", "max").flatMap { model ->
            slots.map { slot -> "${model}_$slot" }
        }
        assertEquals(order, BuiltInEqCatalog.all.map { it.id })
        assertEquals(order.sorted(), published.map { it.id })
        for (row in published) assertEquals(row.id, row.bands, BuiltInEqCatalog.byId(row.id)!!.bands)
    }

    @Test
    fun noEvidenceOrNoDeviationReturnsIdentityBeforeAnchoring() {
        val empty = EqFitter.fit(model, emptyList())
        assertTrue(empty.bands.isEmpty())
        assertNull(empty.cost)
        assertTrue(empty.decisions.all { it.reason.contains("missing") })
        val flat = EqFitter.fit(model, listOf(synthetic("one", 0.0)))
        assertTrue(flat.bands.isEmpty())
        assertEquals(0.0, flat.preampDb, 0.0)
        assertEquals(0.0, flat.cost!!.total, 0.0)
        assertTrue(EqFitter.fit(model, listOf(synthetic("one", 0.6))).bands.isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            EqFitter.fit(BuiltInEqCatalog.defaultForModel("airpods_pro_3"), listOf(observation))
        }
    }

    @Test
    fun disagreementDoesNotBecomeACorrectionWhenOneLabHasSixteenLevels() {
        val a = synthetic("one", 3.5)
        val b = synthetic("two", -2.5)
        val fit = EqFitter.fit(model, List(16) { a } + b + a.stress())
        assertTrue(fit.bands.isEmpty())
        assertTrue(fit.decisions.any { it.conflict })
        assertEquals(2, fit.families)
        assertEquals(EqFitter.fit(model, listOf(a, b)).cost!!.total, fit.cost!!.total, 1e-9)
    }

    @Test
    fun wholeFamilyHoldoutRefitsAndRejectsMissingOrHarmfulResults() {
        val a = synthetic("a", 3.5)
        val b = synthetic("b", 3.0)
        val c = synthetic("c", 3.2)
        val training = listOf(a, b, c)
        val fit = EqFitter.fit(model, training)
        assertTrue(fit.bands.isNotEmpty())
        assertTrue(fit.bands.all { it.gainDb < 0.0 })
        assertTrue(EqDigitalGate.review(model.copy(bands = fit.bands)).passed)
        val folds = EqFitter.crossValidate(model, training + a.stress())
        assertEquals(3, folds.size)
        assertTrue(folds.all { it.fit.families == 2 })
        assertEquals(EqFitter.fit(model, listOf(b, c)).bands, folds.first().fit.bands)
        assertTrue(folds.passesHeldOutGate())
        for (baseline in listOf("flat", CatalogSnapshot.FIRST, CatalogSnapshot.CONTRAST)) {
            assertNotNull(folds.first().summary(baseline, 40..6500))
        }
        assertFalse(EqFitter.crossValidate(model, listOf(a, b)).passesHeldOutGate())
        val harmful = folds.first().copy(changes = listOf(FoldChange("flat", 40..6500, 0.251)))
        assertFalse((folds.drop(1) + harmful).passesHeldOutGate())
        assertFalse(EqFitter.crossValidate(model, listOf(observation)).passesHeldOutGate())
    }

    @Test
    fun digitalConstraintsApplyToTailsAndBandsAcrossThresholds() {
        val safe = model.copy(bands = emptyList())
        val flat = EqDigitalGate.review(safe)
        assertTrue(flat.passed)
        assertEquals(6, flat.checks.size)
        assertTrue(flat.checks.all { it.rms == 0.0 && it.worst == 0.0 && it.strictDb == 0.0 })
        val open = model.copy(bands = listOf(PeqBand(freqHz = 120.0, gainDb = 1.0, q = 1.0)))
        assertTrue(EqDigitalGate.review(open).failures.any { it.contains("coupling cap") })
        val neighbor = model.copy(bands = listOf(PeqBand(freqHz = 3000.0, gainDb = -1.0, q = 0.9)))
        val opposed = EqDigitalGate.review(neighbor, conflicts = listOf(1000..1999))
        assertTrue(opposed.failures.any { it.contains("tail crosses") })
        val sealed = BuiltInEqCatalog.defaultForModel("airpods_pro_3")
        val high = sealed.copy(bands = listOf(PeqBand(freqHz = 8000.0, gainDb = 1.0, q = 1.0)))
        assertTrue(EqDigitalGate.review(high).failures.any { it.contains("coupling cap") })
        val max = BuiltInEqCatalog.defaultForModel("airpods_max")
        val narrow = max.copy(bands = listOf(PeqBand(freqHz = 5000.0, gainDb = 1.5, q = 4.0)))
        val violations = EqDigitalGate.review(narrow).failures
        assertTrue(violations.any { it.startsWith("Q") })
        assertTrue(violations.any { it.contains("coupling cap") })
    }
}
