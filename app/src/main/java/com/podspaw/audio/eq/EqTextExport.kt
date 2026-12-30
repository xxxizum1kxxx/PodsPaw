package com.podspaw.audio.eq

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

/** Render a continuous response for Equalizer APO. Operates on user request, outside playback. */
internal object EqTextExport {
    private const val GRID_INTERVALS = 12600
    private const val GRAPHIC_TOLERANCE_DB = 0.005

    private fun decimal(value: Double, precision: Int = 5): String =
        BigDecimal.valueOf(value).setScale(precision, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

    fun render(
        profile: AutoEqProfile,
        requestedPreamp: Double?,
        tilt: PersonalTiltConfig,
        intensityPercent: Int,
        sampleRateHz: Int,
    ): String {
        val rate = sampleRateHz.takeIf { it in 41000..384000 } ?: 48000
        val intensity = intensityPercent.coerceIn(0, 150)
        val response = EqResponse(profile.bands, intensity, tilt, profile.couplingClass, rate.toDouble())
        val tone = response.tone
        val neutral = intensity == 100 && response.extraBands.isEmpty() && abs(tone.spectralTiltDbPerOct) < 0.01f
        // The editor supplies a live projection even for an untouched imported preset.
        // Preserve intentional extra attenuation when exporting that original shape.
        val imported = profile.preampDb.takeIf { neutral && !profile.isBuiltIn && it.isFinite() } ?: 0.0
        val requested = minOf(requestedPreamp?.takeIf { it.isFinite() } ?: 0.0, imported)
        val filters = parametricText(profile, response)
        val output = if (filters == null) graphic(response) else parametric(filters, rate)
        val strict = GraphicEqProjector.computeSafePreamp(doubleArrayOf(output.peakDb))
        val safe = BigDecimal.valueOf(minOf(strict, requested)).setScale(3, RoundingMode.FLOOR)
        val centers = GraphicEqProjector.CenterFrequenciesHz
        val pink = PsychoacousticEqSolver.estimateKWeightedLoudnessDeltaDb(
            centers, DoubleArray(centers.size) { output.read(centers[it]) }, safe.toDouble(),
        )
        val title = if (profile.isBuiltIn && BuiltInEqCatalog.byId(profile.id)?.name == profile.name) {
            "${profile.modelDisplayName} (${profile.targetCurve.simpleName})"
        } else profile.name
        return buildString {
            appendLine("# PodsPaw Auto-EQ: " + title.lineSequence().joinToString(" "))
            appendLine("# Design rate $rate Hz. " + output.description)
            appendLine(
                String.format(
                    Locale.US,
                    "# Intensity: %d%%, Presence (2.6 kHz): %+.1f dB, Spectral tilt: %+.2f dB/oct, Treble guard (>6.5 kHz): %s",
                    intensity,
                    tone.presenceGainDb,
                    tone.spectralTiltDbPerOct,
                    if (tone.trebleSmoothAbove8kHz) "ON" else "OFF",
                ),
            )
            appendLine(String.format(Locale.US, "# K-weighted loudness estimate (pink spectrum): %+.2f LU", pink))
            appendLine("Preamp: ${safe.toPlainString()} dB")
            append(output.text)
        }.trimEnd()
    }

    private class Output(
        val text: String,
        val description: String,
        val peakDb: Double,
        val read: (Double) -> Double,
    )

    /** Tilt, actual guard action and saturation cannot be written as the original PEQ list. */
    private fun parametricText(profile: AutoEqProfile, response: EqResponse): String? {
        if (abs(response.tone.spectralTiltDbPerOct) >= 0.01f) return null
        if (profile.bands.any { abs(it.gainDb * response.scale) > 24.0 || it.freqHz > response.sampleRate * 0.49 }) return null
        val bands = profile.bands.map { it.copy(gainDb = it.gainDb * response.scale) } + response.extraBands
        fun changed(hz: Double): Boolean {
            val raw = response.beforeGuardDb(hz)
            return abs(raw - response.tone.applyTrebleGuard(hz, raw).coerceIn(-18.0, 18.0)) > 1e-6
        }
        if (bands.any { it.enabled && changed(it.freqHz) }) return null
        for (i in 0..GRID_INTERVALS) {
            if (changed(20.0 * 1000.0.pow(i.toDouble() / GRID_INTERVALS))) return null
        }
        return bands.mapIndexed { i, band ->
            val state = if (band.enabled) "ON" else "OFF"
            "Filter ${i + 1}: $state ${band.type.apoCode} Fc ${decimal(band.freqHz)} Hz " +
                "Gain ${decimal(band.gainDb)} dB Q ${decimal(band.q)}"
        }.joinToString("\n")
    }

    private fun parametric(text: String, rate: Int): Output {
        // Reparse the emitted precision, including inactive bands, before computing the bound.
        val bands = AutoEqParser.parse(text, id = "export_check").bands
        val fs = rate.toDouble()
        val coefficients = BiquadFilter.precomputeCoefficients(bands, sampleRate = fs)
        fun read(hz: Double) = BiquadFilter.compositeMagnitudeDb(coefficients, hz, sampleRate = fs)
        var peak = maxOf(read(0.0), read(fs / 2))
        for (band in bands) if (band.enabled) peak = maxOf(peak, read(band.freqHz))
        // Scan the whole digital band including shelf asymptotes. Refine local maxima
        // between grid points so a high-Q peak does not disappear between PostEQ centers.
        var left = 0.0
        var middle = 1.0
        var y0 = read(left)
        var y1 = read(middle)
        for (i in 1..GRID_INTERVALS) {
            val right = (fs / 2).pow(i.toDouble() / GRID_INTERVALS)
            val y2 = read(right)
            peak = maxOf(peak, y1)
            if (y1 > y0 && y1 >= y2 && y1 > 1e-6) {
                var a = left
                var b = right
                repeat(20) {
                    val d = (b - a) / 3.0
                    if (read(a + d) < read(b - d)) a += d else b -= d
                }
                peak = maxOf(peak, read((a + b) / 2))
            }
            left = middle
            middle = right
            y0 = y1
            y1 = y2
        }
        return Output(text, "Parametric EQ.", peak, ::read)
    }

    /** Retain enough knots to bound the error on a dense, uniformly log-spaced grid. */
    private fun graphic(response: EqResponse): Output {
        val hz = DoubleArray(GRID_INTERVALS + 1) { 20.0 * 1000.0.pow(it.toDouble() / GRID_INTERVALS) }
        val db = DoubleArray(hz.size) { response.gainDb(hz[it]) }
        val retain = BooleanArray(hz.size)
        retain[0] = true
        retain[GRID_INTERVALS] = true
        val spans = ArrayDeque<IntRange>()
        spans.add(0..GRID_INTERVALS)
        while (spans.isNotEmpty()) {
            val span = spans.removeLast()
            val left = span.first
            val right = span.last
            var maxError = GRAPHIC_TOLERANCE_DB
            var split = -1
            for (i in left + 1 until right) {
                val t = (i - left).toDouble() / (right - left)
                val error = abs(db[i] - (db[left] + (db[right] - db[left]) * t))
                if (error > maxError) {
                    maxError = error
                    split = i
                }
            }
            if (split >= 0) {
                retain[split] = true
                spans.add(left..split)
                spans.add(split..right)
            }
        }
        val knots = hz.indices.filter { retain[it] }
        val frequencies = DoubleArray(knots.size) { decimal(hz[knots[it]]).toDouble() }
        val levels = DoubleArray(knots.size) { decimal(db[knots[it]], 4).toDouble() }
        val text = knots.indices.joinToString("; ", prefix = "GraphicEQ: ") {
            decimal(frequencies[it]) + " " + decimal(levels[it], 4)
        }
        fun read(freq: Double): Double {
            val index = frequencies.binarySearch(freq)
            if (index >= 0) return levels[index]
            val hi = -index - 1
            if (hi == 0) return levels.first()
            if (hi == levels.size) return levels.last()
            val lo = hi - 1
            val t = ln(freq / frequencies[lo]) / ln(frequencies[hi] / frequencies[lo])
            return levels[lo] + (levels[hi] - levels[lo]) * t
        }
        val error = hz.indices.maxOf { abs(read(hz[it]) - db[it]) }
        val description = "Sampled GraphicEQ. Max log interpolation error ${decimal(error, 6)} dB " +
            "at 12601 points from 20 Hz to 20 kHz. Reimport fits an approximate PEQ."
        return Output(text, description, levels.max(), ::read)
    }
}
