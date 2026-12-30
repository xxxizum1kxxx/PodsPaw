package com.podspaw.audio.eq

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sqrt

@Serializable
internal data class Draft(
    val id: String,
    val kind: String,
    val base: List<PeqBand>,
    val style: List<PeqBand> = emptyList(),
    val historic: String? = null,
    val styleScale: Double? = null,
    val requestedStyle: List<PeqBand> = emptyList(),
) {
    val bands get() = base + style

    fun project(model: AutoEqProfile, rate: Int = 48000): GraphicEqProjector.ProjectedEq {
        if (historic == null) return GraphicEqProjector.project(model.copy(bands = bands), sampleRate = rate.toDouble())
        val snapshot = CatalogSnapshot.all.single { it.id == model.id && it.revision == historic }
        return GraphicEqProjector.fromBands(
            GraphicEqProjector.CenterFrequenciesHz,
            GraphicEqProjector.safeUpperCutoffsForSampleRate(rate),
            snapshot.gains(rate),
            smartHeadroom = false,
        )
    }

    fun styleError(model: AutoEqProfile): Double? {
        if (requestedStyle.isEmpty()) return null
        val desired = GraphicEqProjector.project(model.copy(bands = requestedStyle)).bandGainsDb
        val combined = project(model).bandGainsDb
        val balanced = GraphicEqProjector.project(model.copy(bands = base)).bandGainsDb
        return sqrt(desired.indices.sumOf { (combined[it] - balanced[it] - desired[it]).pow(2) } / desired.size)
    }
}

internal data class Pilot(
    val key: String,
    val model: AutoEqProfile,
    val scenario: EqScenario?,
    val fit: Fit,
    val folds: List<Fold>,
    val drafts: List<Draft>,
    val reviews: Map<String, DigitalReview>,
) {
    val commonGatesPass = folds.passesHeldOutGate() && fit.eligibleForHoldout &&
        reviews.getValue("fit").passed && fit.bands.isNotEmpty()
    val recommendation = when {
        scenario == null -> "Flat. No eligible measurement and reference pair."
        !commonGatesPass -> "Flat. Insufficient independent validation for an automatic correction."
        else -> "Await blinded listening and device review."
    }
}

@Serializable
internal data class PilotCatalog(
    val strategy: String,
    val evidence: String,
    val model: String,
    val mode: String,
    val sources: List<String>,
    val reference: String?,
    val disposition: String,
    val approved: Boolean,
    val candidates: List<Draft>,
)

/** Offline only. Every preset candidate is an editable set of filters, never a fitted display array. */
internal object EqCatalogGenerator {
    val json = Json { prettyPrint = true; encodeDefaults = true }
    val models = linkedMapOf("pro3" to "airpods_pro_3", "ap4anc" to "airpods_4_anc")
    val history = linkedMapOf("main" to CatalogSnapshot.MAIN, "first" to CatalogSnapshot.FIRST, "latest" to CatalogSnapshot.CONTRAST)

    private fun listening(key: String): List<Draft> {
        val b = when (key) {
            "pro3" -> PeqBand(freqHz = 7500.0, gainDb = -2.0, q = 1.0)
            else -> PeqBand(freqHz = 600.0, gainDb = 0.6, q = 0.85)
        }
        val second = when (key) {
            "pro3" -> PeqBand(freqHz = 650.0, gainDb = 0.8, q = 0.8)
            else -> PeqBand(freqHz = 7500.0, gainDb = -1.0, q = 1.0)
        }
        return listOf(
            Draft("A", "stock", emptyList()),
            Draft("B", "listening", listOf(b)),
            Draft("C", "listening", listOf(b, second)),
            Draft("D", "second-change-only", listOf(second)),
        )
    }

    /** Scale the style before touching the chosen base. Record the loss against the requested offset. */
    fun styles(model: AutoEqProfile, base: List<PeqBand>): List<Draft> {
        val open = model.couplingClass == AcousticCouplingClass.SEMI_OPEN_CONCHA
        val slots = BuiltInEqCatalog.forModel(model.modelKey)
        return slots.map { slot ->
            val style = when (slot.targetCurve) {
                TargetCurve.JM1_TILT -> return@map Draft(slot.id, "balanced", base)
                TargetCurve.JM1_NEUTRAL -> PeqBand(FilterType.LOW_SHELF, 115.0, -1.2, 0.71)
                TargetCurve.HARMAN_2019 -> if (open) PeqBand(FilterType.PEAKING, 240.0, 1.2, 1.1)
                    else PeqBand(FilterType.PEAKING, 115.0, 1.2, 0.8)
                TargetCurve.SMOOTH_TREBLE -> PeqBand(FilterType.PEAKING, 6000.0, -1.5, 0.9)
                else -> error("Unregistered style")
            }
            (10 downTo 0).firstNotNullOf { step ->
                val gain = round(style.gainDb * step) / 10.0
                val offsets = if (gain == 0.0) emptyList() else listOf(style.copy(gainDb = gain))
                val draft = Draft(slot.id, "style", base, offsets, styleScale = gain / style.gainDb, requestedStyle = listOf(style))
                draft.takeIf { EqDigitalGate.review(model.copy(bands = it.bands), balanced = false).passed }
            }
        }
    }

    fun pilot(key: String): Pilot {
        val model = BuiltInEqCatalog.defaultForModel(models.getValue(key))
        val scenario = EqEvidence.scenario(key, EqEvidence.sources.getValue(key).mode)
        val scenarios = listOfNotNull(scenario)
        val fit = EqFitter.fit(model, scenarios)
        val folds = EqFitter.crossValidate(model, scenarios)
        val baseline = history.map { (name, revision) ->
            val row = CatalogSnapshot.all.single { it.id == model.id && it.revision == revision }
            Draft(name, "historical", row.bands, historic = revision)
        }
        // None of the present pilots has passed listening. The proposed style stack starts from identity.
        val drafts = listening(key) + baseline + Draft("fit", "exploratory-fit", fit.bands) + styles(model, emptyList())
        val reviews = drafts.filter { it.historic == null }.associate { draft ->
            draft.id to EqDigitalGate.review(model.copy(bands = draft.bands), balanced = draft.kind != "style")
        }
        return Pilot(key, model, scenario, fit, folds, drafts, reviews)
    }

    fun files(): Map<String, String> {
        val output = linkedMapOf("sources.json" to EqEvidence.manifestText)
        val pilots = models.keys.map(::pilot)
        for (pilot in pilots) {
            val key = pilot.key
            val catalog = PilotCatalog(
                EqFitter.VERSION, EqEvidence.manifest.evidenceRevision, pilot.model.modelKey,
                pilot.scenario?.source?.mode ?: "unknown",
                if (key == "pro3") listOf("pro3", "pro3-circular") else listOf(key),
                pilot.scenario?.target?.id, pilot.recommendation, approved = false, pilot.drafts,
            )
            output["$key/catalog.json"] = json.encodeToString(catalog) + "\n"
            output["$key/projections.tsv"] = projections(pilot)
            output["$key/digital.tsv"] = digital(pilot)
            output["$key/presence.tsv"] = presence(pilot)
            output["$key/metrics.tsv"] = metrics(pilot)
            output["$key/decisions.tsv"] = decisions(pilot)
            output["$key/folds.tsv"] = folds(pilot)
            for (draft in pilot.drafts.filter { it.id in listOf("B", "C", "D") }) {
                val profile = pilot.model.copy(name = "${pilot.model.modelDisplayName} pilot ${draft.id}", bands = draft.bands)
                output["$key/apo/${draft.id}.txt"] = AutoEqParser.export(profile) + "\n"
            }
        }
        output["parameters.txt"] = parameters()
        output["index.html"] = EqPilotReport.render(pilots)
        return output
    }

    private fun StringBuilder.row(vararg cells: Any?) {
        appendLine(cells.joinToString("\t") {
            when (it) {
                is Double -> if (it.isFinite()) String.format(Locale.US, "%.8f", it) else "NA"
                null -> "NA"
                else -> it.toString()
            }
        })
    }

    private fun projections(pilot: Pilot) = buildString {
        row("candidate", "rate", "hz", "gain_db", "strict_db", "pink_lu")
        for (draft in pilot.drafts) for (rate in EqDigitalGate.rates) {
            val projection = draft.project(pilot.model, rate)
            for (i in projection.bandGainsDb.indices) {
                row(draft.id, rate, projection.centerFrequenciesHz[i], projection.bandGainsDb[i],
                    projection.strictPreampDb, projection.kWeightedLoudnessDeltaDb)
            }
        }
    }

    private fun presence(pilot: Pilot) = buildString {
        row("revision", "requested_db", "applied_db", "center_hz", "q", "strict_db", "pink_lu", "mean_3200_4500_db")
        val controls = pilot.drafts.single { it.id == "latest" }.bands
        for ((revision, center, q) in listOf(Triple("13e446c", 2800.0, 0.90), Triple("d3fdc85", 2600.0, 0.75))) {
            val limit = if (revision == "13e446c") 3.0 else 4.5
            for (requested in listOf(-4.5, -3.0, 0.0, 3.0, 4.5)) {
                val gain = requested.coerceIn(-limit, limit)
                val bell = PeqBand(freqHz = center, gainDb = gain, q = q)
                val p = GraphicEqProjector.project(pilot.model.copy(bands = controls + bell))
                val mean = p.centerFrequenciesHz.indices.filter { p.centerFrequenciesHz[it] in 3200.0..4500.0 }
                    .map { p.bandGainsDb[it] }.average()
                row(revision, requested, gain, center, q, p.strictPreampDb, p.kWeightedLoudnessDeltaDb, mean)
            }
        }
    }

    private fun digital(pilot: Pilot) = buildString {
        row("candidate", "rate", "bands", "rms_db", "max_error_db", "at_hz", "minimum_db", "peak_db",
            "preamp_db", "pink_lu", "cap_excess_db", "style_rms_db", "gate", "failures", "warnings")
        for (draft in pilot.drafts) {
            val review = pilot.reviews[draft.id] ?: continue // Historical controls have their own guard policy.
            val error = draft.styleError(pilot.model)
            for (check in review.checks) {
                row(draft.id, check.rate, check.count, check.rms, check.worst, check.worstHz, check.minDb,
                    check.peakDb, check.strictDb, check.pinkLu, check.capExcessDb, error, review.passed,
                    review.failures.joinToString(", "), review.warnings.joinToString(", "))
            }
        }
    }

    fun scenarios(pilot: Pilot): List<EqScenario> {
        val scenario = pilot.scenario ?: return emptyList()
        val wide = EqEvidence.scenario(pilot.key, scenario.source.mode, wideAnchor = true)
        return listOfNotNull(scenario, wide?.copy(simulation = true)) + scenario.stress()
    }

    private fun metrics(pilot: Pilot) = buildString {
        row("scenario", "sensitivity_only", "offset_db", "candidate", "window_hz", "overlap", "total",
            "centered_rms_db", "mean_db", "max_abs_unsmoothed_db", "vs_stock_db", "vs_first_db", "vs_latest_db")
        for (scenario in scenarios(pilot)) {
            val residuals = pilot.drafts.associate { draft ->
                draft.id to EqResidual(scenario, EvaluationGrid.sample(draft.project(pilot.model)))
            }
            for (window in EvaluationGrid.windows + EvaluationGrid.regions) {
                val scores = residuals.mapValues { it.value.score(window) }
                for ((id, score) in scores) {
                    fun change(control: String): Double? {
                        val other = scores.getValue(control)
                        return if (score.complete && other.complete) score.centeredRms!! - other.centeredRms!! else null
                    }
                    row(scenario.label, scenario.simulation, scenario.alignmentDb, id, window, score.overlap, score.total,
                        score.centeredRms, score.meanDb, score.worstUnsmoothedDb, change("A"), change("first"), change("latest"))
                }
            }
        }
    }

    private fun decisions(pilot: Pilot) = buildString {
        row("window_hz", "request_db", "reason", "decision")
        for (decision in pilot.fit.decisions) {
            row(decision.window, decision.requestDb, decision.reason, pilot.recommendation)
        }
    }

    private fun folds(pilot: Pilot) = buildString {
        row("family", "training_families", "control", "window_hz", "median_change_db", "worst_change_db", "complete")
        for (fold in pilot.folds) {
            for (control in listOf("flat", CatalogSnapshot.FIRST, CatalogSnapshot.CONTRAST)) {
                for (window in EvaluationGrid.windows) {
                    val pair = fold.summary(control, window)
                    row(fold.heldOut, fold.fit.families, control, window, pair?.first, pair?.second, fold.complete)
                }
            }
        }
    }

    private fun parameters() = """
        Strategy ${EqFitter.VERSION}. Source eligibility ${EqEvidence.manifest.evidenceRevision}.
        Controls at 100%, neutral user tone, historical guard, strict preamp. Original policies in snapshots.
        Matched shape scoring on a 253-point log grid. 48 kHz and 127 log-interpolated band centers.
        Primary ${EvaluationGrid.windows.first()} Hz. Other windows ${EvaluationGrid.windows.drop(1)} Hz.
        Align 500-1000 Hz. Sensitivity 300-1500 Hz. At least 80% anchor support. No quarter-octave gaps.
        ERB sigma from AcousticCouplingClass. Envelope 1.5 / 0.75 / 1.5 / 2 dB at 20 / 100 / 4000 / 6500 Hz.
        Smallest common excess times 0.5 (one family) or 0.8. Limit requested change to [-2.5, 1.25] dB.
        PK centers 80, 175, 350, 720, 1500, 3000, 5200, 7500 Hz. Q 0.95. At most three filters.
        Regularized initialization lambda 0.05, positive penalty ratio 1.65, six iterations, 0.1 dB rounding.
        Subsets at 25/50/75/100%. Outside RMS + 0.04 RMS gain + 0.025 positive peak + 0.02 total curvature
        + 0.5 worst positive RMS change under seal (+/-3 dB), mode (+/-1.5 dB) and resonance (+/-4 grid steps).
        Ties within ${EqFitter.TIE_DB} prefer less attenuation, then fewer and smaller filters.
        Conflict tolerance ${EqFitter.TAIL_DB} dB. No correction above 10 kHz. Open below 65 Hz cap +0.05 dB.
        Composite caps and Q from AcousticCouplingClass. Balanced [-3,1.5] dB and preamp >= -2 dB.
        Gates at ${EqDigitalGate.rates} Hz over 12601 frequencies plus centers, edges, transitions and adjacent values.
        Piecewise constant nominal band RMS limits ${EqDigitalGate.budgets} dB. Flag estimated loss > 2 LU.
        Leave one source family out. At least two comparable training families for each complete fold.
        Require median held-out improvement versus stock, worst change <= ${EqFitter.MAX_HARM_DB} dB and listening review.
        Pro 3 estimates, unnamed conditions, other devices and synthetic stress cannot establish independent support.
    """.trimIndent() + "\n"
}
