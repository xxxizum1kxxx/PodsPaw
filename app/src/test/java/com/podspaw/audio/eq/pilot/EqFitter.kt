package com.podspaw.audio.eq

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sign
import kotlin.math.sqrt

internal data class RegionDecision(
    val window: IntRange,
    val requestDb: Double,
    val reason: String,
    val conflict: Boolean = false,
)

internal data class Cost(
    val outside: Double,
    val magnitude: Double,
    val positivePeak: Double,
    val curvature: Double,
    val worstDegradation: Double,
) {
    val total get() = outside + magnitude + positivePeak + curvature + worstDegradation
}

internal data class Fit(
    val bands: List<PeqBand>,
    val decisions: List<RegionDecision>,
    val families: Int,
    val cost: Cost?,
    val preampDb: Double,
    val eligibleForHoldout: Boolean,
)

/** Search policy frozen before scoring holdouts. Direction is required across all real conditions. */
internal object EqFitter {
    const val VERSION = "broad-1"
    const val TIE_DB = 0.01
    const val MAX_HARM_DB = 0.25
    const val TAIL_DB = 0.05
    private val main = EvaluationGrid.windows.first()
    private val regions = EvaluationGrid.regions.associateWith(EvaluationGrid::indices)
    private val centers = listOf(80, 175, 350, 720, 1500, 3000, 5200, 7500)

    /** Provisional dead zones in dB, fixed per frequency and unrelated to audibility thresholds. */
    fun envelope(hz: Double): Double = when {
        hz < 100.0 -> 1.5
        hz < 4000.0 -> 0.75
        hz < 6500.0 -> 1.5
        else -> 2.0
    }

    private fun request(
        range: IntRange,
        observations: List<EqScenario>,
        familyCount: Int,
    ): RegionDecision {
        fun zero(reason: String, conflict: Boolean = false) = RegionDecision(range, 0.0, reason, conflict)
        if (observations.isEmpty()) return zero("missing comparable raw or reference")
        if (range.first >= 10000) return zero("upper tail outside correction support")
        if (range.first < 65 && observations.first().source.coupling == AcousticCouplingClass.SEMI_OPEN_CONCHA) {
            return zero("open fit low-frequency uncertainty")
        }
        val indices = regions.getValue(range)
        val deviations = observations.map { s ->
            if (indices.any { !s.smoothDb[it].isFinite() }) return zero("incomplete support")
            -indices.sumOf { s.smoothDb[it] } / indices.size
        }
        if (deviations.min() < 0.0 && deviations.max() > 0.0) return zero("direction conflict", true)
        val smallest = deviations.minOf { abs(it) } - envelope(range.first.toDouble())
        if (smallest <= 0.0) return zero("inside envelope in at least one condition")
        val shrink = if (familyCount == 1) 0.5 else 0.8
        val db = (shrink * sign(deviations.first()) * smallest).coerceIn(-2.5, 1.25)
        return RegionDecision(range, db, if (familyCount == 1) "one family, exploratory" else "common direction")
    }

    private fun training(model: AutoEqProfile, scenarios: List<EqScenario>): List<EqScenario> {
        val observations = scenarios.filterNot { it.simulation }
        require(observations.all { it.source.model == model.modelKey && it.source.coupling == model.couplingClass })
        require(observations.map { it.source.device }.distinct().size <= 1)
        require(observations.map { it.source.rig }.distinct().size <= 1)
        require(observations.map { it.target }.distinct().size <= 1)
        return observations
    }

    /** Average within each family first. Repeated levels do not count as additional laboratories. */
    private fun cost(
        applied: DoubleArray,
        observations: List<EqScenario>,
        stress: List<Pair<EqScenario, Double>>,
    ): Cost {
        val indices = EvaluationGrid.indices(main)
        val outside = observations.groupBy { it.source.family }.values.map { family ->
            family.map { observation ->
                val residual = EqResidual(observation, applied).smooth
                val valid = indices.filter { residual[it].isFinite() }
                val terms = valid.map { i ->
                    val tolerance = envelope(EvaluationGrid.hz[i])
                    max(0.0, abs(residual[i]) - tolerance).pow(2)
                }
                sqrt(terms.average())
            }.average()
        }.average()
        val worst = stress.maxOfOrNull { (scenario, flat) ->
            val rms = EqResidual(scenario, applied).score(main).centeredRms
            if (rms == null) 0.0 else max(0.0, rms - flat)
        } ?: 0.0
        val bend = (1..applied.lastIndex - 1).sumOf { abs(applied[it - 1] - 2 * applied[it] + applied[it + 1]) }
        return Cost(
            outside,
            0.04 * sqrt(applied.sumOf { it * it } / applied.size),
            0.025 * max(0.0, applied.max()),
            0.02 * bend,
            0.5 * worst,
        )
    }

    private fun candidates(
        model: AutoEqProfile,
        decisions: List<RegionDecision>,
    ): List<List<PeqBand>> {
        val desired = DoubleArray(EvaluationGrid.hz.size)
        val template = mutableListOf<PsychoacousticEqSolver.BandTemplate>()
        for (decision in decisions.filter { it.requestDb != 0.0 }) {
            regions.getValue(decision.window).forEach { desired[it] = decision.requestDb }
            val frequency = centers.firstOrNull { it in decision.window } ?: continue
            template += PsychoacousticEqSolver.BandTemplate(FilterType.PEAKING, frequency.toDouble(), 0.95)
        }
        if (template.isEmpty()) return emptyList()
        val initial = PsychoacousticEqSolver.fitRegularizedPeq(
            EvaluationGrid.hz, desired, model.couplingClass, template, maxCutDb = -2.5,
        ).filter { band ->
            band.enabled && decisions.any {
                band.freqHz.toInt() in it.window && sign(it.requestDb) == sign(band.gainDb)
            }
        }.sortedByDescending { abs(it.gainDb) }.take(3)
        val candidates = mutableListOf<List<PeqBand>>()
        for (mask in 1 until (1 shl initial.size)) {
            val subset = initial.filterIndexed { index, _ -> mask and (1 shl index) != 0 }
            for (factor in listOf(0.25, 0.5, 0.75, 1.0)) {
                val bands = subset.map { band ->
                    band.copy(gainDb = round(band.gainDb * factor * 10) / 10)
                }.filter { it.gainDb != 0.0 }.sortedBy { it.freqHz }
                if (bands.isNotEmpty()) candidates += bands
            }
        }
        return candidates.distinct()
    }

    fun fit(model: AutoEqProfile, scenarios: List<EqScenario>): Fit {
        val observations = training(model, scenarios)
        val families = observations.map { it.source.family }.distinct().size
        val decisions = EvaluationGrid.regions.map { request(it, observations, families) }
        val eligible = families >= 2 && observations.all { it.source.use == EvidenceUse.COMPARABLE }
        val identity = Fit(emptyList(), decisions, families, null, 0.0, eligibleForHoldout = false)
        if (observations.isEmpty()) return identity
        val zero = DoubleArray(EvaluationGrid.hz.size)
        if (observations.any { !EqResidual(it, zero).score(main).complete }) return identity
        val stress = (observations + observations.flatMap { it.stress() }).mapNotNull { scenario ->
            EqResidual(scenario, zero).score(main).centeredRms?.let { scenario to it }
        }
        val flat = identity.copy(cost = cost(zero, observations, stress), eligibleForHoldout = eligible)
        if (decisions.none { it.requestDb != 0.0 }) return flat
        val conflicts = decisions.filter { it.conflict }.map { it.window }
        val options = mutableListOf(flat)
        for (bands in candidates(model, decisions)) {
            val draft = model.copy(bands = bands)
            if (!EqDigitalGate.review(draft, conflicts = conflicts).passed) continue
            val projection = GraphicEqProjector.project(draft)
            val applied = EvaluationGrid.sample(projection)
            val cost = cost(applied, observations, stress)
            options += Fit(bands, decisions, families, cost, projection.strictPreampDb, eligible)
        }
        val best = options.minOf { checkNotNull(it.cost).total }
        return options.filter { checkNotNull(it.cost).total <= best + TIE_DB }.minWith(
            compareBy<Fit> { abs(it.preampDb) }.thenBy { it.bands.size }.thenBy { it.bands.sumOf { band -> abs(band.gainDb) } },
        )
    }

    /** Refit from scratch without the held-out source family, including the envelope decisions. */
    fun crossValidate(model: AutoEqProfile, scenarios: List<EqScenario>): List<Fold> {
        val real = training(model, scenarios)
        return real.groupBy { it.source.family }.map { (family, heldOut) ->
            val trained = fit(model, real.filter { it.source.family != family })
            val eligible = trained.eligibleForHoldout && heldOut.all { it.source.use == EvidenceUse.COMPARABLE }
            val fitted = EvaluationGrid.sample(GraphicEqProjector.project(model.copy(bands = trained.bands)))
            val reference = linkedMapOf("flat" to DoubleArray(fitted.size))
            for (row in CatalogSnapshot.all.filter { it.id == model.id && it.revision != CatalogSnapshot.MAIN }) {
                val grid = GraphicEqProjector.project(model, intensityPercent = 0).copy(bandGainsDb = row.gains())
                reference[row.revision] = EvaluationGrid.sample(grid)
            }
            val deltas = mutableListOf<FoldChange>()
            if (eligible) {
                for (scenario in heldOut) {
                    val candidate = EqResidual(scenario, fitted)
                    for ((revision, baseline) in reference) {
                        val control = EqResidual(scenario, baseline)
                        for (window in EvaluationGrid.windows) {
                            val a = candidate.score(window)
                            val b = control.score(window)
                            if (a.complete && b.complete) {
                                deltas += FoldChange(revision, window, a.centeredRms!! - b.centeredRms!!)
                            }
                        }
                    }
                }
            }
            val complete = eligible && deltas.count { it.baseline == "flat" && it.window == main } == heldOut.size
            Fold(family, trained, complete, deltas)
        }
    }
}

internal data class FoldChange(val baseline: String, val window: IntRange, val changeDb: Double)

internal data class Fold(val heldOut: String, val fit: Fit, val complete: Boolean, val changes: List<FoldChange>) {
    fun summary(baseline: String, window: IntRange): Pair<Double, Double>? {
        val values = changes.filter { it.baseline == baseline && it.window == window }.map { it.changeDb }.sorted()
        if (!complete || values.isEmpty()) return null
        return (values[(values.size - 1) / 2] + values[values.size / 2]) / 2 to values.last()
    }
}

internal fun List<Fold>.passesHeldOutGate(): Boolean {
    if (isEmpty() || any { !it.complete }) return false
    val results = map { it.summary("flat", EvaluationGrid.windows.first()) ?: return false }
    val medians = results.map { it.first }.sorted()
    val median = (medians[(size - 1) / 2] + medians[size / 2]) / 2
    return median < 0.0 && results.maxOf { it.second } <= EqFitter.MAX_HARM_DB
}
