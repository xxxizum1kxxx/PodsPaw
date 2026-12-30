package com.podspaw.audio.eq

import org.junit.Assert.assertEquals
import org.junit.Test

/** Immutable, test-only inputs. Never derive a measurement or target from these corrections. */
internal data class CatalogSnapshot(
    val revision: String,
    val id: String,
    val defaultDb: Double,
    val strictDb: Double,
    val pinkLu: Double,
    val bands: List<PeqBand>,
) {
    fun gains(rate: Int = 48000): DoubleArray {
        val coefficients = BiquadFilter.precomputeCoefficients(bands, sampleRate = rate.toDouble())
        val guard = PersonalTiltConfig()
        return GraphicEqProjector.CenterFrequenciesHz.map { hz ->
            val db = BiquadFilter.compositeMagnitudeDb(coefficients, hz, sampleRate = rate.toDouble())
            // The original release had a hard knee and no class-specific settings.
            when {
                revision != MAIN -> guard.applyTrebleGuard(hz, db)
                hz >= 8000.0 && db > 1.5 -> 1.5 + (db - 1.5) * 0.25
                else -> db
            }
        }.toDoubleArray()
    }

    companion object {
        const val MAIN = "fb5b394"
        const val FIRST = "d3aa6d2"
        const val CONTRAST = "d3fdc85"

        val all by lazy {
            val stream = checkNotNull(CatalogSnapshot::class.java.getResourceAsStream("/eq/catalog-snapshots.tsv"))
            stream.bufferedReader().useLines { lines ->
                lines.filterNot { it.startsWith('#') }.drop(1).map { line ->
                    val fields = line.split('\t')
                    require(fields.size == 6)
                    val peq = fields.last().split(' ').map { band ->
                        val (code, hz, db, q) = band.split(',')
                        PeqBand(FilterType.entries.single { it.apoCode == code }, hz.toDouble(), db.toDouble(), q.toDouble())
                    }
                    CatalogSnapshot(fields[0], fields[1], fields[2].toDouble(), fields[3].toDouble(), fields[4].toDouble(), peq)
                }.toList()
            }
        }
    }
}

class CatalogSnapshotTest {
    @Test
    fun reproduceHistoricalPeakAndPinkLevelForEveryFactoryProfile() {
        val snapshots = CatalogSnapshot.all
        assertEquals(
            mapOf(CatalogSnapshot.MAIN to 20, CatalogSnapshot.FIRST to 24, CatalogSnapshot.CONTRAST to 24),
            snapshots.groupBy { it.revision }.mapValues { (_, rows) -> rows.map { it.id }.distinct().size },
        )
        assertEquals(68, snapshots.size)
        val freqs = GraphicEqProjector.CenterFrequenciesHz
        for (row in snapshots) {
            val label = "${row.revision} ${row.id}"
            val gains = row.gains()
            val strict = GraphicEqProjector.computeSafePreamp(gains)
            val preamp = if (row.revision == CatalogSnapshot.MAIN) strict
                else GraphicEqProjector.computeProgramPreamp(freqs, gains)
            val pink = PsychoacousticEqSolver.estimateKWeightedLoudnessDeltaDb(freqs, gains, preamp)
            assertEquals(label, row.strictDb, strict, 1e-5)
            assertEquals(label, row.defaultDb, preamp, 1e-5)
            assertEquals(label, row.pinkLu, pink, 1e-5)
        }
    }
}
