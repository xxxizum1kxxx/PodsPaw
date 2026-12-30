package com.podspaw.audio.eq

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln

/** Self-contained report for design review. Input values come only from the pinned test resources. */
internal object EqPilotReport {
    private fun Double?.fmt() = this?.let { String.format(Locale.US, "%.3f", it) } ?: "—"
    private val colors = linkedMapOf(
        "A" to "#243849", "B" to "#067c66", "C" to "#c7501a",
        "first" to "#764da4", "latest" to "#1c62b6", "main" to "#7d838c",
    )

    fun render(pilots: List<Pilot>) = buildString {
        appendLine("""<!doctype html><html lang="en"><meta charset="utf-8">""")
        appendLine("""<meta name="viewport" content="width=device-width, initial-scale=1">""")
        appendLine("<title>PodsPaw / Auto-EQ pilot review</title>")
        appendLine("""
            <style>
            body{font:16px/1.55 system-ui,sans-serif;background:#f4f5f5;color:#1a3242;margin:0}
            main{max-width:1040px;margin:auto;padding:30px 3% 60px}
            h1,h2,h3{line-height:1.18;font-weight:650;margin:1.1em 0 .5em}
            h1{font-size:clamp(30px,5vw,50px)}h2{font-size:30px}
            article{background:white;padding:1px 3% 20px;margin-top:24px;border:1px solid #dde4e6;border-radius:16px}
            section{overflow:auto}p{max-width:88ch}strong,a{color:#006856}a{margin-right:14px}
            header{color:#456477;font-size:.88rem}table{border-collapse:collapse;width:100%;font-size:14px}
            th,td{padding:8px 9px;border-bottom:1px solid #d9e0e4;text-align:right;white-space:nowrap;font-variant-numeric:tabular-nums}
            th{background:#eef3f5;font-weight:600}td:first-child,th:first-child{text-align:left}
            figure{margin:18px 0}svg{display:block;width:100%;min-width:500px}
            figcaption,small{font-size:14px;color:#496073}span{margin-right:18px;font-weight:650}
            summary{cursor:pointer;padding:10px 0;color:#006856}details{margin-top:10px}
            </style><main>
        """.trimIndent())
        appendLine("<header>PodsPaw / Offline experiment / ${EqFitter.VERSION} / ${EqEvidence.manifest.evidenceRevision}</header>")
        appendLine("<h1>Auto-EQ pilot review</h1>")
        appendLine("<p>Listening and hardware review pending. Neither pilot changes the 24 factory presets. " +
            "Numbers describe nominal digital filters. Loudness shifts use a K-weighted pink spectrum including preamp.</p>")
        appendLine("""<a href="sources.json">Source manifest</a><a href="parameters.txt">Scoring rules</a>""")
        pilots.forEach { pilot -> appendPilot(pilot) }
        appendLine("</main></html>")
    }

    private fun StringBuilder.table(headers: String, rows: List<List<String>>) {
        append("<section><table><thead><tr>")
        headers.split('/').forEach { append("<th>$it</th>") }
        appendLine("</tr></thead><tbody>")
        rows.forEach { row ->
            append("<tr>")
            row.forEach { append("<td>$it</td>") }
            appendLine("</tr>")
        }
        appendLine("</tbody></table></section>")
    }

    private fun StringBuilder.appendPilot(pilot: Pilot) {
        val model = pilot.model
        val key = pilot.key
        val scenario = pilot.scenario
        val drafts = pilot.drafts.filter { it.kind !in listOf("balanced", "style") }
        val projections = drafts.associate { it.id to it.project(model) }
        val curves = projections.mapValues { EvaluationGrid.sample(it.value) }
        appendLine("<article><h2>${model.modelDisplayName}</h2><strong>${pilot.recommendation}</strong>")
        val reason = if (scenario == null) {
            "The historical Pro 3 curves are estimates. Residuals, fit stress and holdouts are unavailable."
        } else {
            "One RTINGS family via AutoEq, 5128, ANC on. The project reference is a provisional design choice. " +
                "No evidence transfers to other listening modes. The single family leaves no independent training set."
        }
        appendLine("<p>$reason</p>")
        appendLine("<h3>Digital response</h3>")
        appendLine("<p>A is stock. Test A against B, then B against C. D isolates the second change. " +
            "The historical controls use a common strict preamp here. Compare designs at matched levels separately.</p>")
        plot(curves, "EQ gain in dB without preamp. Log frequency in Hz.")
        table("Candidate/Strict dB/Pink LU/160 − 500 Hz/3.2–4.5 kHz/Original dB/Original LU", drafts.map { draft ->
            val p = projections.getValue(draft.id)
            val old = CatalogSnapshot.all.firstOrNull { it.id == model.id && it.revision == draft.historic }
            val presence = p.centerFrequenciesHz.indices.filter { p.centerFrequenciesHz[it] in 3200.0..4500.0 }
                .map { p.bandGainsDb[it] }.average()
            listOf(draft.id, p.strictPreampDb.fmt(), p.kWeightedLoudnessDeltaDb.fmt(),
                (p.interpolateDb(160.0) - p.interpolateDb(500.0)).fmt(), presence.fmt(), old?.defaultDb.fmt(), old?.pinkLu.fmt())
        })
        appendLine("<small>48 kHz, 127 centers. Main fb5b394, first d3aa6d2, latest d3fdc85. " +
            "13e446c matches latest at zero presence. See presence.tsv for nonzero settings. " +
            "Original columns retain each historical policy.</small>")
        if (scenario != null) {
            val residuals = curves.mapValues { EqResidual(scenario, it.value) }
            appendLine("<h3>Residual against the fixed reference</h3>")
            plot(residuals.mapValues { it.value.smooth }, "ERB-smoothed raw + EQ − design reference in dB. Missing tails omitted.")
            val stock = residuals.getValue("A")
            val stress = EqCatalogGenerator.scenarios(pilot).filter { it.simulation }
            val main = EvaluationGrid.windows.first()
            val flatStress = stress.map { EqResidual(it, curves.getValue("A")).score(main) }
            table("Centered RMS/40–6500 Hz/100–6000 Hz/60–8000 Hz/20–16000 Hz/Worst stress Δ/Review", drafts.map { d ->
                val residual = residuals.getValue(d.id)
                val scores = EvaluationGrid.windows.map { residual.score(it) }
                val changes = EvaluationGrid.windows.mapIndexedNotNull { i, window ->
                    val a = scores[i]
                    val b = stock.score(window)
                    if (a.complete && b.complete) a.centeredRms!! - b.centeredRms!! else null
                }
                val worst = stress.mapIndexedNotNull { i, s ->
                    val a = EqResidual(s, curves.getValue(d.id)).score(main)
                    val b = flatStress[i]
                    if (a.complete && b.complete) a.centeredRms!! - b.centeredRms!! else null
                }.maxOrNull()
                val flags = mutableListOf<String>()
                if (changes.any { it < -1e-6 } && changes.any { it > 1e-6 }) flags += "reversal"
                if (residual.score(main).worstUnsmoothedDb!! > 4.0) flags += "local >4 dB"
                if (worst != null && worst > EqFitter.MAX_HARM_DB) flags += "stress"
                listOf(d.id) + scores.map { if (it.complete) it.centeredRms.fmt() else "partial" } +
                    listOf(worst.fmt(), flags.joinToString(", ").ifEmpty { "—" })
            })
            appendLine("<small>Changes versus stock. Positive deltas indicate degradation. " +
                "Stress includes seal, resonance, mode simulations and a wider alignment check. None adds a listener or a lab.</small>")
        }

        appendLine("<h3>Digital checks</h3>")
        table("Draft/127 RMS/32 RMS/16 RMS/Max local dB/Style RMS/Gate", pilot.reviews.map { (id, r) ->
            val worst = EqDigitalGate.budgets.keys.map { count -> r.checks.filter { it.count == count }.maxOf { it.rms }.fmt() }
            val style = pilot.drafts.single { it.id == id }.styleError(model)
            listOf(id) + worst + listOf(r.checks.maxOf { it.worst }.fmt(), style.fmt(),
                if (!r.passed) "Fail" else if (r.warnings.isNotEmpty()) "Review" else "Pass")
        })
        appendLine("<small>Worst over 44.1 and 48 kHz in dB. A digital pass allows further testing. " +
            "Style RMS compares the realized offset with the requested one. The four style slots share a flat base.</small>")
        appendLine("<details><summary>Proposed filters and scoring terms</summary>")
        table("Draft/PEQ (frequency Hz, gain dB, Q)", pilot.drafts.filter { it.historic == null }.map { draft ->
            val text = draft.bands.joinToString(", ") { "${it.type.apoCode} ${it.freqHz} / ${it.gainDb} / ${it.q}" }
            listOf(draft.id, text.ifEmpty { "Flat" })
        })
        val cost = pilot.fit.cost
        if (cost != null) {
            table("Outside RMS/Gain/Peak/Curvature/Worst degradation/Total",
                listOf(listOf(cost.outside, cost.magnitude, cost.positivePeak, cost.curvature, cost.worstDegradation, cost.total)
                    .map { it.fmt() }))
        }
        table("Region Hz/Request dB/Reason", pilot.fit.decisions.map {
            listOf(it.window.toString(), it.requestDb.fmt(), it.reason)
        })
        appendLine("</details><p>")
        for (file in listOf("catalog.json", "digital.tsv", "projections.tsv", "metrics.tsv", "decisions.tsv", "folds.tsv", "presence.tsv")) {
            append("""<a href="$key/$file">$file</a>""")
        }
        appendLine("</p><p>Editable APO files for personal review with tone controls neutral</p>")
        for (id in listOf("B", "C", "D")) append("""<a href="$key/apo/$id.txt">Candidate $id</a>""")
        appendLine("</article>")
    }

    private fun StringBuilder.plot(curves: Map<String, DoubleArray>, title: String) {
        val range = maxOf(2.0, ceil(colors.keys.maxOf { id -> curves.getValue(id).filter(Double::isFinite).maxOf { abs(it) } }))
        fun x(hz: Double) = (48 + 840 * ln(hz / 20) / ln(1000.0)).fmt()
        fun y(db: Double) = (130 - 107 * db / range).fmt()
        appendLine("""<figure><section><svg role="img" aria-label="$title" viewBox="0 0 926 282">""")
        for (tick in listOf(-range, -range / 2, 0.0, range / 2, range)) {
            val line = y(tick)
            val stroke = if (tick == 0.0) "#a6b5ba" else "#e2e8ea"
            appendLine("""<path d="M48 $line H888" stroke="$stroke"/><text x="7" y="$line" dy="4" font-size="13">$tick</text>""")
        }
        for (tick in listOf(20, 50, 100, 200, 500, 1000, 2000, 5000, 10000, 20000)) {
            val line = x(tick.toDouble())
            appendLine("""<path d="M$line 23 V237" stroke="#e2e8ea"/><text x="$line" y="263" text-anchor="middle" font-size="13">$tick</text>""")
        }
        for (id in colors.keys.reversed()) {
            val curve = curves.getValue(id)
            val width = if (id.length == 1) 2.7 else 1.7
            val dash = if (id.length == 1) "none" else "6,4"
            append("""<path fill="none" stroke="${colors.getValue(id)}" stroke-width="$width" stroke-dasharray="$dash" d=" """)
            var command = 'M'
            for (i in curve.indices) {
                if (curve[i].isFinite()) {
                    append("$command${x(EvaluationGrid.hz[i])} ${y(curve[i])} ")
                    command = 'L'
                } else command = 'M'
            }
            appendLine("\"/>")
        }
        appendLine("</svg></section><figcaption>")
        colors.forEach { (id, color) -> append("""<span style="color:$color">$id</span>""") }
        appendLine("$title</figcaption></figure>")
    }
}
