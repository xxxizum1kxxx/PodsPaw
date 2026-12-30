package com.podspaw.audio.eq

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import kotlin.math.ln

internal enum class EvidenceUse { EXCLUDED, AUDIT_ONLY, EXPLORATORY, COMPARABLE }

@Serializable
internal data class SourceRecord(
    val id: String,
    val model: String,
    val device: String,
    val coupling: AcousticCouplingClass,
    val mode: String,
    val family: String,
    val rig: String,
    val revision: String,
    val url: String,
    val blob: String? = null,
    val rights: String,
    val use: EvidenceUse,
    val reason: String,
    val conditions: Map<String, String> = emptyMap(),
)

@Serializable
internal data class ReferenceRecord(
    val id: String,
    val model: String,
    val coupling: AcousticCouplingClass,
    val rig: String,
    val revision: String,
    val definition: String,
)

@Serializable
internal data class EvidenceManifest(
    val evidenceRevision: String,
    val rawSha256: String,
    val referenceSha256: String,
    val historySha256: String,
    val units: String,
    val normalization: String,
    val unknownUnlessRecorded: List<String>,
    val sources: List<SourceRecord>,
    val references: List<ReferenceRecord>,
)

/** Missing values and large gaps stay missing, even when smoothing follows interpolation. */
internal class EvidenceCurve(private val hz: DoubleArray, private val db: DoubleArray) {
    init {
        require(hz.size == db.size && hz.isNotEmpty())
        require(hz.indices.all { hz[it].isFinite() && hz[it] > 0 && (it == 0 || hz[it] > hz[it - 1]) })
        require(db.all { it.isFinite() })
    }

    fun read(freq: Double): Double {
        val index = hz.binarySearch(freq)
        if (index >= 0) return db[index]
        val hi = -index - 1
        if (hi == 0 || hi == hz.size || hz[hi] / hz[hi - 1] > MAX_RATIO) return Double.NaN
        val lo = hi - 1
        val t = ln(freq / hz[lo]) / ln(hz[hi] / hz[lo])
        return db[lo] + (db[hi] - db[lo]) * t
    }

    private companion object {
        // Allows the frozen design knots (ratio 1.116) but never bridges a quarter octave.
        const val MAX_RATIO = 1.189207115
    }
}

internal object EqEvidence {
    fun input(name: String): ByteArray =
        checkNotNull(javaClass.getResourceAsStream("/eq/$name")).use { it.readBytes() }

    fun digest(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    val manifestText = input("sources.json").decodeToString()
    val manifest = Json.decodeFromString<EvidenceManifest>(manifestText)
    val sources = manifest.sources.associateBy { it.id }
    private val raw = curves("autoeq-5128.tsv", manifest.rawSha256)
    private val reference = curves("references.tsv", manifest.referenceSha256)

    init {
        check(digest(input("catalog-snapshots.tsv")) == manifest.historySha256)
        check(sources.size == manifest.sources.size)
        check(manifest.references.map { it.id }.toSet() == reference.keys)
        check(sources.values.filter { it.use != EvidenceUse.EXCLUDED }.map { it.id }.toSet() == raw.keys)
        for (source in sources.values) {
            check(source.reason.isNotBlank() && source.rights.isNotBlank() && source.family.isNotBlank())
            check(source.coupling == AcousticCouplingClass.fromModelKey(source.model))
            if (source.id in raw) check(source.blob?.length == 40 && source.rig != "unknown")
        }
    }

    private fun curves(file: String, sha256: String): Map<String, EvidenceCurve> {
        val bytes = input(file)
        check(digest(bytes) == sha256) { "Changed evidence input $file" }
        val lines = bytes.decodeToString().trimEnd().lines()
        val header = lines.first().split('\t')
        check(header.first() == "hz" && header.distinct().size == header.size)
        val rows = lines.drop(1).map { line ->
            line.split('\t').also { check(it.size == header.size) }.map(String::toDouble)
        }
        val hz = DoubleArray(rows.size) { rows[it][0] }
        return (1 until header.size).associate { col ->
            header[col] to EvidenceCurve(hz, DoubleArray(rows.size) { rows[it][col] })
        }
    }

    fun auditOnlyRaw(id: String): EvidenceCurve? = raw[id]

    fun scenario(id: String, mode: String, wideAnchor: Boolean = false): EqScenario? {
        val source = sources.getValue(id)
        if (source.use !in setOf(EvidenceUse.EXPLORATORY, EvidenceUse.COMPARABLE) || mode != source.mode) return null
        val target = manifest.references.singleOrNull {
            it.model == source.model && it.coupling == source.coupling && it.rig == source.rig
        } ?: return null
        return EqScenario.align(source, target, raw.getValue(id), reference.getValue(target.id), wideAnchor)
    }
}
