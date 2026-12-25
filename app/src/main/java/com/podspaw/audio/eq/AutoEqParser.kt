package com.podspaw.audio.eq

import java.util.Locale

/**
 * Parser & serializer for standard Equalizer APO / AutoEQ / Squiglink `.txt` parametric EQ files.
 *
 * Example:
 * ```
 * Preamp: -4.2 dB
 * Filter 1: ON LSC Fc 105 Hz Gain -1.8 dB Q 0.70
 * Filter 2: ON PK Fc 240 Hz Gain 1.5 dB Q 1.20
 * ```
 */
object AutoEqParser {
    private val preampRegex = Regex("""^\s*Preamp:\s*([+-]?\d+(?:\.\d+)?)\s*dB""", RegexOption.IGNORE_CASE)
    private val filterRegex = Regex(
        """^\s*Filter\s+\d+:\s*(ON|OFF)\s+(PK|LSC|HSC|LS|HS)\s+Fc\s+(\d+(?:\.\d+)?)\s*Hz\s+Gain\s+([+-]?\d+(?:\.\d+)?)\s*dB(?:\s+Q\s+(\d+(?:\.\d+)?))?""",
        RegexOption.IGNORE_CASE,
    )

    fun parse(
        text: String,
        id: String = "custom_${System.currentTimeMillis()}",
        name: String = "Imported PEQ",
        modelKey: String = "custom",
        modelDisplayName: String = "Custom",
    ): AutoEqProfile {
        var preamp = 0.0
        val bands = mutableListOf<PeqBand>()

        for (line in text.lineSequence()) {
            preampRegex.find(line)?.let { match ->
                preamp = match.groupValues[1].toDoubleOrNull() ?: preamp
                return@let
            }
            filterRegex.find(line)?.let { match ->
                val enabled = match.groupValues[1].equals("ON", ignoreCase = true)
                val type = when (match.groupValues[2].uppercase(Locale.US)) {
                    "LSC", "LS" -> FilterType.LOW_SHELF
                    "HSC", "HS" -> FilterType.HIGH_SHELF
                    else -> FilterType.PEAKING
                }
                val freq = match.groupValues[3].toDoubleOrNull() ?: return@let
                val gain = match.groupValues[4].toDoubleOrNull() ?: return@let
                val q = match.groupValues[5].toDoubleOrNull() ?: 1.0
                if (freq in 10.0..24000.0 && gain in -24.0..24.0 && q in 0.1..20.0) {
                    bands += PeqBand(type = type, freqHz = freq, gainDb = gain, q = q, enabled = enabled)
                }
            }
        }

        val computedPreamp = if (preamp == 0.0 && bands.isNotEmpty()) {
            val peak = bands.filter { it.enabled }.maxOfOrNull { it.gainDb } ?: 0.0
            if (peak > 0.0) -(peak + 0.5) else 0.0
        } else {
            preamp
        }

        return AutoEqProfile(
            id = id,
            name = name,
            modelKey = modelKey,
            modelDisplayName = modelDisplayName,
            targetCurve = TargetCurve.CUSTOM,
            preampDb = computedPreamp,
            bands = bands,
            sourceNote = "Imported AutoEQ / Equalizer APO",
            isBuiltIn = false,
        )
    }

    fun export(profile: AutoEqProfile): String = buildString {
        appendLine("Preamp: ${String.format(Locale.US, "%.1f", profile.preampDb)} dB")
        profile.bands.forEachIndexed { idx, band ->
            val state = if (band.enabled) "ON" else "OFF"
            appendLine(
                String.format(
                    Locale.US,
                    "Filter %d: %s %s Fc %.0f Hz Gain %.1f dB Q %.2f",
                    idx + 1,
                    state,
                    band.type.apoCode,
                    band.freqHz,
                    band.gainDb,
                    band.q,
                ),
            )
        }
    }.trimEnd()
}
