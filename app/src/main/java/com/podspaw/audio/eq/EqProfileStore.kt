package com.podspaw.audio.eq

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.io.FileOutputStream

@Serializable
data class BuiltInProfileOverride(
    val bands: List<PeqBand>,
    val preampDb: Double,
)

@Serializable
data class PersistedEqState(
    val customProfiles: List<AutoEqProfile> = emptyList(),
    val modelProfileSelection: Map<String, String> = emptyMap(),
    val tilt: PersonalTiltConfig = PersonalTiltConfig(),
    val bypassedPackages: Set<String> = emptySet(),
    val builtInOverrides: Map<String, BuiltInProfileOverride> = emptyMap(),
    val schemaVersion: Int = EqProfileStore.CURRENT_SCHEMA_VERSION,
)

/**
 * Pure-Kotlin JSON serializer/deserializer & atomic file helper for persisted Auto-EQ user state.
 * Includes schema versioning, bounds sanitization, per-profile partial recovery, and atomic temp-file writes.
 */
object EqProfileStore {
    const val CURRENT_SCHEMA_VERSION = 1

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    fun encode(state: PersistedEqState): String =
        json.encodeToString(sanitize(state).copy(schemaVersion = CURRENT_SCHEMA_VERSION))

    fun decode(raw: String?): PersistedEqState {
        if (raw.isNullOrBlank()) return PersistedEqState()

        // Fast path: full schema decode
        runCatching {
            return sanitize(json.decodeFromString<PersistedEqState>(raw))
        }

        // Partial recovery: salvage valid profiles/tilt/selections even if one entry is corrupt
        runCatching {
            val element = json.parseToJsonElement(raw)
            if (element is JsonObject) {
                val obj = element.jsonObject
                val profiles = (obj["customProfiles"] as? JsonArray)?.mapNotNull { item ->
                    runCatching { json.decodeFromJsonElement<AutoEqProfile>(item) }.getOrNull()
                } ?: emptyList()
                val selections = (obj["modelProfileSelection"] as? JsonObject)?.entries
                    ?.mapNotNull { (key, value) ->
                        (value as? JsonPrimitive)?.takeIf { it.isString }?.let { key to it.content }
                    }?.toMap() ?: emptyMap()
                val tilt = obj["tilt"]?.let {
                    runCatching { json.decodeFromJsonElement<PersonalTiltConfig>(it) }.getOrNull()
                } ?: PersonalTiltConfig()
                val bypassed = (obj["bypassedPackages"] as? JsonArray)?.mapNotNull {
                    (it as? JsonPrimitive)?.takeIf { item -> item.isString }?.content
                }?.toSet() ?: emptySet()
                val overrides = (obj["builtInOverrides"] as? JsonObject)?.entries
                    ?.mapNotNull { (key, value) ->
                        runCatching {
                            key to json.decodeFromJsonElement<BuiltInProfileOverride>(value)
                        }.getOrNull()
                    }?.toMap() ?: emptyMap()
                return sanitize(
                    PersistedEqState(
                        customProfiles = profiles,
                        modelProfileSelection = selections,
                        tilt = tilt,
                        bypassedPackages = bypassed,
                        builtInOverrides = overrides,
                        schemaVersion = CURRENT_SCHEMA_VERSION,
                    ),
                )
            }
        }

        // Backward compatibility: older v0.1.0 stored bare list "[]"
        return runCatching {
            val array = json.parseToJsonElement(raw) as? JsonArray ?: return@runCatching PersistedEqState()
            val list = array.mapNotNull { item ->
                runCatching { json.decodeFromJsonElement<AutoEqProfile>(item) }.getOrNull()
            }
            sanitize(PersistedEqState(customProfiles = list))
        }.getOrDefault(PersistedEqState())
    }

    /** Validates bounds, fixes non-finite values, deduplicates custom profile IDs, and removes blanks. */
    fun sanitize(state: PersistedEqState): PersistedEqState {
        val dedupedProfiles = LinkedHashMap<String, AutoEqProfile>()
        for (profile in state.customProfiles) {
            val cleanId = profile.id.trim()
            if (cleanId.isEmpty()) continue
            val safePreamp = (if (profile.preampDb.isFinite()) profile.preampDb else 0.0).coerceIn(-24.0, 12.0)
            val safeRaw = profile.rawResponsePointsDb.filter { it.isFinite() }
            val safeTarget = profile.targetResponsePointsDb.filter { it.isFinite() }
            dedupedProfiles[cleanId] = profile.copy(
                id = cleanId,
                isBuiltIn = false,
                name = profile.name.trim().ifEmpty { "Custom PEQ" },
                modelKey = profile.modelKey.trim().ifEmpty { "custom" },
                preampDb = safePreamp,
                rawResponsePointsDb = if (safeRaw.size == profile.rawResponsePointsDb.size) safeRaw else emptyList(),
                targetResponsePointsDb = if (safeTarget.size == profile.targetResponsePointsDb.size) safeTarget else emptyList(),
            )
        }
        val cleanSelections = state.modelProfileSelection.entries
            .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
            .associate { (k, v) -> k.trim() to v.trim() }
        val cleanBypassed = state.bypassedPackages
            .mapNotNull { it.trim().takeIf(String::isNotEmpty) }
            .toSet()
        val cleanOverrides = LinkedHashMap<String, BuiltInProfileOverride>()
        for ((id, override) in state.builtInOverrides) {
            val cleanId = id.trim()
            if (cleanId.isEmpty()) continue
            val safePreamp = (if (override.preampDb.isFinite()) override.preampDb else 0.0).coerceIn(-24.0, 12.0)
            cleanOverrides[cleanId] = override.copy(preampDb = safePreamp)
        }

        return PersistedEqState(
            customProfiles = dedupedProfiles.values.toList(),
            modelProfileSelection = cleanSelections,
            tilt = state.tilt.sanitized(),
            bypassedPackages = cleanBypassed,
            builtInOverrides = cleanOverrides,
            schemaVersion = CURRENT_SCHEMA_VERSION,
        )
    }

    /**
     * Atomically writes [state] to [file] via temp file + fsync + rename so crashes or power loss
     * never leave a truncated/corrupt JSON payload on disk.
     */
    fun writeToFileAtomic(file: File, state: PersistedEqState): Boolean {
        val payload = encode(state).toByteArray(Charsets.UTF_8)
        val parent = file.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val tmp = File(parent ?: File("."), "${file.name}.tmp")
        return try {
            FileOutputStream(tmp).use { out ->
                out.write(payload)
                out.flush()
                runCatching { out.fd.sync() }
            }
            if (!tmp.renameTo(file)) {
                // Fallback when filesystem rejects replacing an existing destination via renameTo
                if (file.exists() && !file.delete()) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                } else if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
            }
            true
        } catch (_: Throwable) {
            runCatching { tmp.delete() }
            false
        }
    }

    fun readFromFile(file: File): PersistedEqState {
        if (!file.exists() || !file.isFile) return PersistedEqState()
        return runCatching { decode(file.readText(Charsets.UTF_8)) }.getOrDefault(PersistedEqState())
    }
}
