package com.podspaw.audio.eq

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class PersistedEqState(
    val customProfiles: List<AutoEqProfile> = emptyList(),
    val modelProfileSelection: Map<String, String> = emptyMap(),
    val tilt: PersonalTiltConfig = PersonalTiltConfig(),
    val bypassedPackages: Set<String> = emptySet(),
)

/**
 * Pure-Kotlin JSON serializer/deserializer for persisted Auto-EQ user state.
 * Survives corrupt/legacy payloads cleanly by returning defaults.
 */
object EqProfileStore {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    fun encode(state: PersistedEqState): String = json.encodeToString(state)

    fun decode(raw: String?): PersistedEqState {
        if (raw.isNullOrBlank()) return PersistedEqState()
        return runCatching {
            json.decodeFromString<PersistedEqState>(raw)
        }.getOrElse {
            // Backward compatibility: older v0.1.0 stored bare list "[]"
            runCatching {
                val list = json.decodeFromString<List<AutoEqProfile>>(raw)
                PersistedEqState(customProfiles = list)
            }.getOrDefault(PersistedEqState())
        }
    }
}
