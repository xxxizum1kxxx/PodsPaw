package com.podspaw.audio.eq

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class EqEvidenceTest {
    @Test
    fun onlyTheRecordedConditionCanEnterExploratoryScoring() {
        val scenario = checkNotNull(EqEvidence.scenario("ap4anc", "anc-on"))
        assertEquals(EvidenceUse.EXPLORATORY, scenario.source.use)
        assertNull(EqEvidence.scenario("ap4anc", "unknown"))
        assertNull(EqEvidence.scenario("ap4anc", "off"))
        for (id in listOf("pro3", "pro3-circular", "open-estimate", "ap3", "ap4", "pro1", "pro2", "max")) {
            assertNull(EqEvidence.scenario(id, EqEvidence.sources.getValue(id).mode))
        }
        assertThrows(IllegalArgumentException::class.java) {
            scenario.copy(source = scenario.source.copy(rig = "711"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            scenario.copy(source = scenario.source.copy(model = "airpods_open"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            scenario.copy(source = scenario.source.copy(coupling = AcousticCouplingClass.IN_EAR_OCCLUDED))
        }
    }

    @Test
    fun sourcedDisplayCurvesAgreeAfterOneConstantOffsetInsideCommonSupport() {
        val grid = GraphicEqProjector.centerFrequencies(64)
        for (id in listOf("ap4anc", "pro1", "pro2", "max")) {
            val source = EqEvidence.sources.getValue(id)
            val curve = checkNotNull(EqEvidence.auditOnlyRaw(id))
            val display = BuiltInEqCatalog.defaultForModel(source.model).rawResponsePointsDb
            // The old Pro 1 display intentionally clamps unusable readings above 16 kHz.
            val offsets = grid.indices.filter { grid[it] <= 16000 }.map { display[it] - curve.read(grid[it]) }
            assertTrue("$id shape differs after offset", offsets.max() - offsets.min() < 0.0101)
            assertTrue(curve.read(20000.0).isNaN())
        }
        val ap3 = checkNotNull(EqEvidence.auditOnlyRaw("ap3"))
        val ap4 = checkNotNull(EqEvidence.auditOnlyRaw("ap4"))
        assertTrue(abs(ap3.read(20.0) - ap4.read(20.0)) > 1.0)
    }

    @Test
    fun alignmentChangesOffsetButCannotChangeCenteredShapeOrAddEvidence() {
        val scenario = checkNotNull(EqEvidence.scenario("ap4anc", "anc-on"))
        val other = checkNotNull(EqEvidence.scenario("ap4anc", "anc-on", wideAnchor = true))
        assertEquals(0.0, EvaluationGrid.indices(500..1000).map { scenario.residualDb[it] }.average(), 1e-12)
        val flat = DoubleArray(EvaluationGrid.hz.size)
        val a = EqResidual(scenario, flat).score(40..6500)
        val b = EqResidual(other, flat).score(40..6500)
        assertTrue(a.complete && b.complete)
        assertTrue(abs(a.meanDb!! - b.meanDb!!) > 0.001)
        assertEquals(a.centeredRms!!, b.centeredRms!!, 1e-10)
        assertEquals(6, scenario.stress().size)
        assertTrue(scenario.stress().all { it.simulation && it.source == scenario.source })
    }

    @Test
    fun missingSupportCannotAcquireAnErrorOfZeroOrBleedAcrossGaps() {
        val curve = EvidenceCurve(doubleArrayOf(80.0, 88.0, 800.0, 880.0), doubleArrayOf(0.0, 0.0, 3.0, 3.0))
        assertTrue(curve.read(70.0).isNaN())
        assertTrue(curve.read(100.0).isNaN())
        assertTrue(curve.read(900.0).isNaN())
        val base = checkNotNull(EqEvidence.scenario("ap4anc", "anc-on"))
        assertNull(EqScenario.align(base.source, base.target, curve, curve))
        val holes = EvaluationGrid.values { if (it in 600.0..900.0) Double.NaN else if (it < 600.0) -6.0 else 6.0 }
        val result = EqResidual(base.copy(residualDb = holes), DoubleArray(holes.size))
        assertNull(result.score(620..800).centeredRms)
        assertFalse(result.score(100..6000).complete)
        for (i in holes.indices) {
            if (holes[i].isFinite()) assertEquals(holes[i], result.smooth[i], 1e-9)
            else assertTrue(result.smooth[i].isNaN())
        }
    }
}
