package com.podspaw.audio.eq

import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EqFactoryReferenceTest {
    @Test
    fun eachFactoryRecordsTheManifestConditionAndOnlyPlotsSupportedMeasurements() {
        for (factory in BuiltInEqCatalog.all) {
            val reference = checkNotNull(factory.factoryReference)
            val source = EqEvidence.sources.getValue(reference.manifestId)
            assertEquals("d3fdc85", reference.catalogRevision)
            assertEquals(factory.modelKey, source.model)
            assertEquals(factory.couplingClass, source.coupling)
            assertEquals(source.mode, reference.condition.name.lowercase().replace('_', '-'))
            if (reference.source == EqBaselineSource.ESTIMATE) {
                assertEquals(EvidenceUse.EXCLUDED, source.use)
                assertFalse(reference.supportsLayers(ancOn = true))
                assertEquals(0, reference.supportedPointCount)
                continue
            }
            assertEquals("BK5128", source.rig)
            assertEquals(source.family, reference.source.name.substringBefore('_').lowercase())
            assertTrue(reference.supportsLayers(ancOn = true))
            assertEquals(source.mode != "anc-on", reference.supportsLayers(ancOn = false))
            assertEquals(64, factory.rawResponsePointsDb.size)
            assertEquals(64, factory.targetResponsePointsDb.size)
            val raw = checkNotNull(EqEvidence.auditOnlyRaw(reference.manifestId))
            val offsets = factory.rawResponsePointsDb.take(reference.supportedPointCount).mapIndexed { i, db ->
                val hz = 20.0 * 1000.0.pow(i / 63.0)
                assertTrue(hz <= reference.lastSupportedHz)
                db - raw.read(hz)
            }
            // One normalization offset plus nearest 0.01 dB rounding on the original grid.
            assertTrue(factory.id, offsets.max() - offsets.min() < 0.0101)
            assertTrue(reference.lastSupportedHz in 16000.0..19955.54)
        }
    }

    @Test
    fun customAndBorrowedMetadataCannotImpersonateFactoryBaselines() {
        val factory = BuiltInEqCatalog.defaultForModel("airpods_4_anc")
        assertEquals(factory.factoryReference, factory.copy(bands = emptyList()).factoryReference)
        assertNull(factory.copy(isBuiltIn = false).factoryReference)
        assertNull(factory.copy(modelKey = "airpods_open").factoryReference)
        assertNull(factory.copy(id = "legacy").factoryReference)
        assertNull(factory.copy(rawResponsePointsDb = List(64) { 0f }).factoryReference)
        assertNull(factory.copy(targetResponsePointsDb = emptyList()).factoryReference)
    }
}
