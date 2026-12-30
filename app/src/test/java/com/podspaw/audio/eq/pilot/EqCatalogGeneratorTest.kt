package com.podspaw.audio.eq

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class EqCatalogGeneratorTest {
    @Test
    fun generatePilotReportsTwiceAndKeepUnapprovedDataOutOfProduction() {
        val first = EqCatalogGenerator.files()
        val again = EqCatalogGenerator.files()
        assertEquals(first.keys, again.keys)
        for ((file, content) in first) {
            assertTrue("$file differs between runs", content == again.getValue(file))
            assertFalse("$file contains an invalid number", "NaN" in content || "Infinity" in content)
        }
        val root = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
            .first { File(it, "app/build.gradle.kts").exists() }
        val destination = File(root, "app/build/reports/eq-pilot")
        for ((file, content) in first) {
            val path = File(destination, file)
            path.parentFile.mkdirs()
            path.writeText(content)
        }

        for (key in EqCatalogGenerator.models.keys) {
            val catalog = Json.decodeFromString<PilotCatalog>(first.getValue("$key/catalog.json"))
            assertFalse(catalog.approved)
            assertTrue(catalog.disposition.startsWith("Flat."))
            val controls = catalog.candidates.filter { it.kind == "historical" }
            assertEquals(listOf("main", "first", "latest"), controls.map { it.id })
            val model = BuiltInEqCatalog.defaultForModel(catalog.model)
            val styles = catalog.candidates.filter { it.kind == "balanced" || it.kind == "style" }
            assertEquals(BuiltInEqCatalog.forModel(catalog.model).map { it.id }, styles.map { it.id })
            assertTrue(styles.all { it.base == styles.first().base })
            assertTrue(styles.first().base.isEmpty())
            val expected = if (key == "pro3") {
                mapOf("A" to (0.0 to 0.0), "B" to (0.0 to -0.46), "C" to (-1.29 to -1.59))
            } else {
                mapOf("A" to (0.0 to 0.0), "B" to (-1.10 to -1.00), "C" to (-1.09 to -1.23))
            }
            for (draft in catalog.candidates.filter { it.historic == null }) {
                val profile = model.copy(bands = draft.bands)
                val check = EqDigitalGate.review(profile, balanced = draft.kind != "style")
                assertTrue("$key ${draft.id} ${check.failures}", check.passed)
                val projection = draft.project(model)
                expected[draft.id]?.let { (db, pink) ->
                    assertEquals(db, projection.strictPreampDb, 0.01)
                    assertEquals(pink, projection.kWeightedLoudnessDeltaDb, 0.01)
                }
                if (draft.id in listOf("B", "C", "D")) {
                    val parsed = AutoEqParser.parse(first.getValue("$key/apo/${draft.id}.txt"))
                    assertEquals(draft.bands, parsed.bands)
                    assertTrue(parsed.preampDb <= projection.strictPreampDb + 1e-6)
                }
                for (level in listOf(0, 50, 100, 150)) {
                    for (sign in listOf(-1, 1)) {
                        val tone = PersonalTiltConfig(6f * sign, -1.2f * sign, presenceGainDb = sign * 4.5f)
                        val full = GraphicEqProjector.project(profile, level, tone)
                        for (count in EqDigitalGate.budgets.keys) {
                            val reduced = GraphicEqProjector.resampleToBandCount(full, count)
                            assertTrue(reduced.bandGainsDb.all { abs(it) <= 18.0 })
                            if (reduced.peakDb > 1e-6) assertEquals(-0.5, reduced.preampDb + reduced.peakDb, 1e-8)
                        }
                    }
                }
            }
            val metrics = first.getValue("$key/metrics.tsv").trim().lines()
            if (key == "pro3") assertEquals(1, metrics.size)
            else assertTrue(metrics.any { it.startsWith("ap4anc-resonance") })
        }
    }

    @Test
    fun addingAnOptionalStyleKeepsANonzeroSharedBaseIntact() {
        val model = BuiltInEqCatalog.defaultForModel("airpods_4_anc")
        val base = listOf(PeqBand(freqHz = 600.0, gainDb = 0.6, q = 0.85))
        val styles = EqCatalogGenerator.styles(model, base)
        assertEquals(4, styles.size)
        assertEquals(base, styles.first().bands)
        assertTrue(styles.all { it.bands.take(base.size) == base })
        assertTrue(styles.drop(1).all { it.styleError(model)!! >= 0 })
    }
}
