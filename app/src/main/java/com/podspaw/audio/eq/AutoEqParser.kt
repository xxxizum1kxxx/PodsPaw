package com.podspaw.audio.eq

import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

/**
 * Parser & serializer for standard Equalizer APO / AutoEQ / Squiglink ParametricEQ `.txt` files
 * **and** AutoEQ / Wavelet `GraphicEQ:` files.
 *
 * ParametricEQ example:
 * ```
 * Preamp: -4.2 dB
 * Filter 1: ON LSC Fc 105 Hz Gain -1.8 dB Q 0.70
 * Filter 2: ON PK Fc 240 Hz Gain 1.5 dB Q 1.20
 * ```
 *
 * GraphicEQ example:
 * ```
 * GraphicEQ: 20 -2.1; 21 -2.0; ...; 20000 -1.5
 * ```
 */
object AutoEqParser {
    private val preampRegex = Regex(
        """^\s*Preamp:\s*([+\-−]?\d+(?:\.\d+)?)\s*dB""",
        RegexOption.IGNORE_CASE,
    )
    private val filterRegex = Regex(
        """^\s*Filter\s+\d+:\s*(ON|OFF)\s+(PK|PEQ|LSC|HSC|LS|HS)\s+Fc\s+([\d,]+(?:\.\d+)?)\s*Hz\s+Gain\s+([+\-−]?\d+(?:\.\d+)?)\s*dB(?:\s+Q\s+(\d+(?:\.\d+)?))?""",
        RegexOption.IGNORE_CASE,
    )
    private val graphicEqPrefixRegex = Regex("""^\s*GraphicEQ:\s*(.+)$""", RegexOption.IGNORE_CASE)

    fun parse(
        text: String,
        id: String = "custom_${UUID.randomUUID().toString().take(8)}",
        name: String = "Imported PEQ",
        modelKey: String = "custom",
        modelDisplayName: String = "Custom",
        couplingClass: AcousticCouplingClass = AcousticCouplingClass.fromModelKey(modelKey),
    ): AutoEqProfile {
        var explicitPreamp: Double? = null
        val bands = mutableListOf<PeqBand>()
        var graphicPoints: List<Pair<Double, Double>>? = null

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue

            preampRegex.find(line)?.let { match ->
                explicitPreamp = match.groupValues[1].replace('−', '-').toDoubleOrNull()
                return@let
            }
            filterRegex.find(line)?.let { match ->
                val enabled = match.groupValues[1].equals("ON", ignoreCase = true)
                val type = when (match.groupValues[2].uppercase(Locale.US)) {
                    "LSC", "LS" -> FilterType.LOW_SHELF
                    "HSC", "HS" -> FilterType.HIGH_SHELF
                    else -> FilterType.PEAKING
                }
                val freq = match.groupValues[3].replace(",", "").toDoubleOrNull() ?: return@let
                val gain = match.groupValues[4].replace('−', '-').toDoubleOrNull() ?: return@let
                val defaultQ = if (type == FilterType.PEAKING) 1.0 else 0.707
                val q = match.groupValues[5].toDoubleOrNull() ?: defaultQ
                if (freq in 10.0..24000.0 && gain in -24.0..24.0 && q in 0.1..20.0) {
                    bands += PeqBand(type = type, freqHz = freq, gainDb = gain, q = q, enabled = enabled)
                }
                return@let
            }
            if (bands.isEmpty()) {
                graphicEqPrefixRegex.find(line)?.let { match ->
                    graphicPoints = parseGraphicEqPairs(match.groupValues[1])
                }
            }
        }

        val resolvedBands: List<PeqBand>
        val sourceNote: String
        val pts = graphicPoints
        if (bands.isNotEmpty()) {
            resolvedBands = bands
            sourceNote = "Imported AutoEQ / Equalizer APO"
        } else if (!pts.isNullOrEmpty()) {
            resolvedBands = fitGraphicEqToPeq(pts, couplingClass, enforceCouplingCaps = modelKey != "custom")
            sourceNote = "Imported AutoEQ GraphicEQ (regularized 12-band PEQ fit)"
        } else {
            resolvedBands = emptyList()
            sourceNote = "Imported AutoEQ / Equalizer APO"
        }

        val computedPreamp = explicitPreamp?.takeIf { it.isFinite() }?.coerceIn(-24.0, 12.0)
            ?: if (resolvedBands.isNotEmpty()) GraphicEqProjector.computeSafePreamp(resolvedBands) else 0.0

        return AutoEqProfile(
            id = id,
            name = name,
            modelKey = modelKey,
            modelDisplayName = modelDisplayName,
            targetCurve = TargetCurve.CUSTOM,
            preampDb = computedPreamp,
            bands = resolvedBands,
            sourceNote = sourceNote,
            isBuiltIn = false,
            couplingClass = couplingClass,
        )
    }

    private fun parseGraphicEqPairs(body: String): List<Pair<Double, Double>> {
        val pts = mutableListOf<Pair<Double, Double>>()
        for (entry in body.split(';')) {
            val parts = entry.trim().split(Regex("""\s+"""))
            if (parts.size < 2) continue
            val freq = parts[0].toDoubleOrNull() ?: continue
            val gain = parts[1].replace('−', '-').toDoubleOrNull() ?: continue
            if (freq in 10.0..24000.0 && gain.isFinite()) {
                pts += freq to gain.coerceIn(-24.0, 24.0)
            }
        }
        return pts.sortedBy { it.first }
    }

    /**
     * Fits a log-spaced GraphicEQ curve onto 12 well-behaved PEQ bands (LSC + 10 PK + HSC)
     * via [PsychoacousticEqSolver.fitRegularizedPeq] using exact RBJ biquad basis functions
     * and asymmetric ridge regularization.
     */
    private fun fitGraphicEqToPeq(
        points: List<Pair<Double, Double>>,
        couplingClass: AcousticCouplingClass = AcousticCouplingClass.IN_EAR_OCCLUDED,
        enforceCouplingCaps: Boolean = false,
    ): List<PeqBand> {
        val template = listOf(
            PsychoacousticEqSolver.BandTemplate(FilterType.LOW_SHELF, 105.0, 0.707),
            PsychoacousticEqSolver.BandTemplate(FilterType.PEAKING, 160.0, 1.4),
            PsychoacousticEqSolver.BandTemplate(FilterType.PEAKING, 250.0, 1.4),
            PsychoacousticEqSolver.BandTemplate(FilterType.PEAKING, 400.0, 1.4),
            PsychoacousticEqSolver.BandTemplate(FilterType.PEAKING, 630.0, 1.4),
            PsychoacousticEqSolver.BandTemplate(FilterType.PEAKING, 1000.0, 1.4),
            PsychoacousticEqSolver.BandTemplate(FilterType.PEAKING, 1600.0, 1.4),
            PsychoacousticEqSolver.BandTemplate(FilterType.PEAKING, 2500.0, 1.4),
            PsychoacousticEqSolver.BandTemplate(FilterType.PEAKING, 4000.0, 1.4),
            PsychoacousticEqSolver.BandTemplate(FilterType.PEAKING, 6300.0, 1.4),
            PsychoacousticEqSolver.BandTemplate(FilterType.PEAKING, 9000.0, 1.6),
            PsychoacousticEqSolver.BandTemplate(FilterType.HIGH_SHELF, 12000.0, 0.707),
        )
        val freqs = GraphicEqProjector.CenterFrequenciesHz
        val targets = DoubleArray(freqs.size) { i -> interpolateLog(points, freqs[i]) }
        return PsychoacousticEqSolver.fitRegularizedPeq(
            freqsHz = freqs,
            targetDeltaDb = targets,
            couplingClass = couplingClass,
            template = template,
            ridgeLambda = 0.05,
            positivePenaltyRatio = if (enforceCouplingCaps) 1.65 else 1.25,
            iterations = 5,
            maxCutDb = -18.0,
            enforceCouplingCaps = enforceCouplingCaps,
        )
    }

    private fun interpolateLog(points: List<Pair<Double, Double>>, freqHz: Double): Double {
        if (points.size == 1) return points[0].second
        if (freqHz <= points.first().first) return points.first().second
        if (freqHz >= points.last().first) return points.last().second
        val targetLog = ln(freqHz)
        for (i in 0 until points.lastIndex) {
            val (f0, g0) = points[i]
            val (f1, g1) = points[i + 1]
            if (freqHz in f0..f1) {
                val span = ln(f1) - ln(f0)
                if (span < 1e-9) return g0
                val t = (targetLog - ln(f0)) / span
                return g0 + (g1 - g0) * t
            }
        }
        return points.last().second
    }

    fun export(
        profile: AutoEqProfile,
        preampDb: Double? = null,
        tilt: PersonalTiltConfig = PersonalTiltConfig(),
        intensityPercent: Int = 100,
    ): String = buildString {
        val safeTilt = tilt.sanitized()
        val safeIntensity = intensityPercent.coerceIn(0, 150)
        val projected = GraphicEqProjector.project(profile, safeIntensity, safeTilt)
        val strictPreamp = projected.strictPreampDb
        val isNeutralOverlay = safeIntensity == 100 &&
            abs(safeTilt.bassShelfDb) < 0.05f &&
            abs(safeTilt.presenceGainDb) < 0.05f &&
            abs(safeTilt.spectralTiltDbPerOct) < 0.01f
        // Desktop Equalizer APO lacks Android's -0.5 dBFS lookahead limiter: always enforce <= strictPreampDb.
        val safePreamp = when {
            preampDb != null && preampDb.isFinite() -> minOf(preampDb, strictPreamp)
            isNeutralOverlay && profile.preampDb.isFinite() -> minOf(profile.preampDb, strictPreamp)
            else -> strictPreamp
        }
        val kLoudnessStrict = PsychoacousticEqSolver.estimateKWeightedLoudnessDeltaDb(
            centerFreqsHz = projected.centerFrequenciesHz,
            bandGainsDb = projected.bandGainsDb,
            preampDb = safePreamp,
        )
        appendLine("# PodsPaw Auto-EQ: ${profile.name}")
        appendLine(
            String.format(
                Locale.US,
                "# Intensity: %d%%, Presence (2.6 kHz): %+.1f dB, Spectral tilt: %+.2f dB/oct, Treble guard (>6.5 kHz): %s",
                safeIntensity,
                safeTilt.presenceGainDb,
                safeTilt.spectralTiltDbPerOct,
                if (safeTilt.trebleSmoothAbove8kHz) "ON" else "OFF",
            ),
        )
        appendLine(
            String.format(
                Locale.US,
                "# K-weighted loudness (strict preamp): %+.2f LU",
                kLoudnessStrict,
            ),
        )
        appendLine("Preamp: ${String.format(Locale.US, "%.1f", safePreamp)} dB")
        val intensityScale = safeIntensity / 100.0
        val scaledBands = profile.bands.map { band ->
            band.copy(gainDb = (band.gainDb * intensityScale).coerceIn(-24.0, 24.0))
        }
        val exportedBands = scaledBands + safeTilt.toExtraBands(profile.couplingClass)
        exportedBands.forEachIndexed { idx, band ->
            val state = if (band.enabled) "ON" else "OFF"
            val freqStr = if (abs(band.freqHz - kotlin.math.round(band.freqHz)) < 0.05) {
                String.format(Locale.US, "%.0f", band.freqHz)
            } else {
                String.format(Locale.US, "%.1f", band.freqHz)
            }
            appendLine(
                String.format(
                    Locale.US,
                    "Filter %d: %s %s Fc %s Hz Gain %.1f dB Q %.2f",
                    idx + 1,
                    state,
                    band.type.apoCode,
                    freqStr,
                    band.gainDb,
                    band.q,
                ),
            )
        }
    }.trimEnd()
}
