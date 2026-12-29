package com.podspaw.audio.eq

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin

/**
 * First-principles psychoacoustic EQ solver and ITU-R BS.1770-5 K-weighted loudness engine.
 * Pure Kotlin math — zero Android dependencies, fully JVM unit-testable.
 *
 * Implements:
 * 1. Glasberg & Moore (1990) ERB-rate perceptual smoothing widened above 4 kHz by coupling uncertainty.
 * 2. Non-minimum-phase pinna/canal cancellation notch detector (> 3.2 kHz dip boost suppression).
 * 3. ITU-R BS.1770-5 exact 48 kHz K-weighting biquad magnitude response & pink-weighted loudness delta.
 * 4. Asymmetric ridge-regularized bounded-boost biquad PEQ fitter.
 */
object PsychoacousticEqSolver {

    data class BandTemplate(
        val type: FilterType,
        val freqHz: Double,
        val q: Double,
    )

    // Exact ITU-R BS.1770-5 (Annex 1, 48 kHz) Stage 1: head-acoustics high-shelf (+4.0 dB asymptote)
    private val K_STAGE1 = BiquadFilter.Coefficients(
        b0 = 1.53512485958697,
        b1 = -2.69169618940638,
        b2 = 1.19839281085285,
        a0 = 1.0,
        a1 = -1.69065929318241,
        a2 = 0.73248077421585,
    )

    // Exact ITU-R BS.1770-5 (Annex 1, 48 kHz) Stage 2: RLB high-pass weighting (~38 Hz)
    private val K_STAGE2 = BiquadFilter.Coefficients(
        b0 = 1.0,
        b1 = -2.0,
        b2 = 1.0,
        a0 = 1.0,
        a1 = -1.99004745483398,
        a2 = 0.99007225036621,
    )

    private const val K_WEIGHT_SAMPLE_RATE = 48000.0

    /** Glasberg & Moore (1990) ERB-rate scale: E(f) = 21.4 * log10(0.00437 * f + 1). */
    fun erbRate(freqHz: Double): Double {
        val f = if (freqHz.isFinite()) freqHz.coerceAtLeast(0.0) else 0.0
        return 21.4 * log10(0.00437 * f + 1.0)
    }

    /** Glasberg & Moore (1990) equivalent rectangular bandwidth in Hz: ERB(f) = 24.7 * (0.00437 * f + 1). */
    fun erbBandwidthHz(freqHz: Double): Double {
        val f = if (freqHz.isFinite()) freqHz.coerceAtLeast(0.0) else 0.0
        return 24.7 * (0.00437 * f + 1.0)
    }

    /**
     * Evaluates the exact ITU-R BS.1770-5 K-weighting magnitude response in dB at [freqHz].
     * Normalized cleanly to the standard 48 kHz Stage 1 + Stage 2 cascade (~0.0 dB mid-low passband,
     * +0.68 dB @ 1 kHz, +4.0 dB high-shelf asymptote, < -10 dB below 26 Hz).
     */
    fun kWeightingDb(freqHz: Double): Double {
        val f = (if (freqHz.isFinite()) freqHz else 1000.0).coerceIn(1.0, K_WEIGHT_SAMPLE_RATE * 0.495)
        val omega = 2.0 * PI * f / K_WEIGHT_SAMPLE_RATE
        val cos1 = cos(omega)
        val sin1 = sin(omega)
        val cos2 = 2.0 * cos1 * cos1 - 1.0
        val sin2 = 2.0 * sin1 * cos1
        return evalCoeffDb(K_STAGE1, cos1, sin1, cos2, sin2) + evalCoeffDb(K_STAGE2, cos1, sin1, cos2, sin2)
    }

    private fun evalCoeffDb(
        c: BiquadFilter.Coefficients,
        cos1: Double,
        sin1: Double,
        cos2: Double,
        sin2: Double,
    ): Double {
        val numRe = c.b0 + c.b1 * cos1 + c.b2 * cos2
        val numIm = -(c.b1 * sin1 + c.b2 * sin2)
        val denRe = c.a0 + c.a1 * cos1 + c.a2 * cos2
        val denIm = -(c.a1 * sin1 + c.a2 * sin2)
        val numSq = numRe * numRe + numIm * numIm
        val denSq = (denRe * denRe + denIm * denIm).coerceAtLeast(1e-18)
        val db = 10.0 * log10((numSq / denSq).coerceAtLeast(1e-12))
        return if (db.isFinite()) db else 0.0
    }

    /**
     * Estimates ITU-R BS.1770-5 K-weighted loudness shift (in dB / LU) for pink-spectrum music
     * (1/f power density = equal power per log-frequency interval) passing through [bandGainsDb]
     * plus broadband [preampDb].
     */
    fun estimateKWeightedLoudnessDeltaDb(
        centerFreqsHz: DoubleArray,
        bandGainsDb: DoubleArray,
        preampDb: Double = 0.0,
    ): Double {
        val n = min(centerFreqsHz.size, bandGainsDb.size)
        if (n == 0) return if (preampDb.isFinite()) preampDb else 0.0
        val safePreamp = if (preampDb.isFinite()) preampDb else 0.0
        val logs = DoubleArray(n) { i ->
            ln(centerFreqsHz[i].takeIf { it.isFinite() && it > 1.0 } ?: 1000.0)
        }
        var weightedEqPower = 0.0
        var weightedRefPower = 0.0
        for (i in 0 until n) {
            val dLog = when {
                n == 1 -> 1.0
                i == 0 -> max(1e-6, logs[1] - logs[0])
                i == n - 1 -> max(1e-6, logs[n - 1] - logs[n - 2])
                else -> max(1e-6, 0.5 * (logs[i + 1] - logs[i - 1]))
            }
            val kLinearPower = 10.0.pow(kWeightingDb(centerFreqsHz[i]) / 10.0)
            val w = kLinearPower * dLog
            val g = if (bandGainsDb[i].isFinite()) bandGainsDb[i].coerceIn(-36.0, 36.0) else 0.0
            weightedRefPower += w
            weightedEqPower += w * 10.0.pow((g + safePreamp) / 10.0)
        }
        if (weightedRefPower <= 1e-18 || weightedEqPower <= 1e-18) return safePreamp
        val delta = 10.0 * log10(weightedEqPower / weightedRefPower)
        return if (delta.isFinite()) delta else safePreamp
    }

    /**
     * Smooths [responseDb] across [freqsHz] with a Gaussian kernel in Glasberg & Moore (1990)
     * ERB-rate space, using coupling-dependent bandwidth widened above 4 kHz.
     */
    fun smoothErb(
        freqsHz: DoubleArray,
        responseDb: DoubleArray,
        couplingClass: AcousticCouplingClass = AcousticCouplingClass.IN_EAR_OCCLUDED,
        widthScale: Double = 1.0,
    ): DoubleArray {
        val n = min(freqsHz.size, responseDb.size)
        if (n <= 1) return responseDb.copyOf(n)
        val erbs = DoubleArray(n) { i -> erbRate(freqsHz[i]) }
        val dErb = erbTrapezoidWeights(erbs)
        val safeScale = if (widthScale.isFinite() && widthScale > 0.0) widthScale else 1.0
        return DoubleArray(n) { i ->
            val sigma = (couplingClass.erbWidthFactorAt(freqsHz[i]) * safeScale).coerceAtLeast(0.15)
            val invTwoSigmaSq = 0.5 / (sigma * sigma)
            val ei = erbs[i]
            var num = 0.0
            var den = 0.0
            for (j in 0 until n) {
                val r = responseDb[j]
                if (!r.isFinite()) continue
                val diff = erbs[j] - ei
                if (abs(diff) > sigma * 4.5) continue
                val w = exp(-diff * diff * invTwoSigmaSq) * dErb[j]
                num += w * r
                den += w
            }
            if (den > 1e-12) num / den else responseDb[i]
        }
    }

    /** Fixed-width ERB Gaussian smoothing (used by the narrow-vs-wide notch detector). */
    fun smoothErbFixed(
        freqsHz: DoubleArray,
        responseDb: DoubleArray,
        sigmaErb: Double,
    ): DoubleArray {
        val n = min(freqsHz.size, responseDb.size)
        if (n <= 1) return responseDb.copyOf(n)
        val erbs = DoubleArray(n) { i -> erbRate(freqsHz[i]) }
        val dErb = erbTrapezoidWeights(erbs)
        val sigma = sigmaErb.coerceAtLeast(0.15)
        val invTwoSigmaSq = 0.5 / (sigma * sigma)
        return DoubleArray(n) { i ->
            val ei = erbs[i]
            var num = 0.0
            var den = 0.0
            for (j in 0 until n) {
                val r = responseDb[j]
                if (!r.isFinite()) continue
                val diff = erbs[j] - ei
                if (abs(diff) > sigma * 4.5) continue
                val w = exp(-diff * diff * invTwoSigmaSq) * dErb[j]
                num += w * r
                den += w
            }
            if (den > 1e-12) num / den else responseDb[i]
        }
    }

    private fun erbTrapezoidWeights(erbs: DoubleArray): DoubleArray {
        val n = erbs.size
        return DoubleArray(n) { i ->
            when {
                n == 1 -> 1.0
                i == 0 -> max(1e-4, erbs[1] - erbs[0])
                i == n - 1 -> max(1e-4, erbs[n - 1] - erbs[n - 2])
                else -> max(1e-4, 0.5 * (erbs[i + 1] - erbs[i - 1]))
            }
        }
    }

    /**
     * Computes a regularized, loudness-anchored target compensation delta from raw & target FR curves:
     * 1. ERB-smooths raw and target curves with coupling-dependent uncertainty above 4 kHz.
     * 2. Detects non-minimum-phase pinna/canal cancellation notches above 3.2 kHz (where narrow 0.8-ERB
     *    response dips > 1.5 dB below the wide 3.2-ERB envelope) and prevents boosting into the notch.
     * 3. Anchors K-weighted pink loudness slightly subtractive ([targetLoudnessOffsetDb] = -0.3 dB)
     *    to avoid unnecessary broadband positive boosts and preamp loss.
     * 4. Applies coupling-class positive boost ceilings (`maxPositiveBoostDbAt`).
     */
    fun computeRegularizedTargetDelta(
        freqsHz: DoubleArray,
        rawDb: DoubleArray,
        targetDb: DoubleArray,
        couplingClass: AcousticCouplingClass,
        targetLoudnessOffsetDb: Double = -0.3,
    ): DoubleArray {
        val n = minOf(freqsHz.size, rawDb.size, targetDb.size)
        if (n == 0) return DoubleArray(0)

        val rawSmoothed = smoothErb(freqsHz, rawDb, couplingClass)
        val targetSmoothed = smoothErb(freqsHz, targetDb, couplingClass)
        val rawNarrow = smoothErbFixed(freqsHz, rawDb, sigmaErb = 0.8)
        val rawWide = smoothErbFixed(freqsHz, rawDb, sigmaErb = 3.2)

        val unanchored = DoubleArray(n) { i ->
            val f = freqsHz[i]
            var effectiveRaw = rawSmoothed[i]
            // Non-minimum-phase notch immunity above 3.2 kHz: bridge cancellation dips instead of boosting them
            if (f > 3200.0 && rawNarrow[i] < rawWide[i] - 1.5) {
                effectiveRaw = max(effectiveRaw, rawWide[i])
            }
            targetSmoothed[i] - effectiveRaw
        }

        val anchored = anchorLoudnessCenter(freqsHz, unanchored, targetLoudnessOffsetDb)

        return DoubleArray(n) { i ->
            val f = freqsHz[i]
            val cap = couplingClass.maxPositiveBoostDbAt(f)
            val notchSuppressed = if (f > 3200.0 && rawNarrow[i] < rawWide[i] - 1.5 && anchored[i] > 0.0) {
                val notchDepth = (rawWide[i] - rawNarrow[i]).coerceAtLeast(0.0)
                val suppressFactor = (1.0 / (1.0 + 0.5 * notchDepth)).coerceIn(0.15, 1.0)
                anchored[i] * suppressFactor
            } else {
                anchored[i]
            }
            notchSuppressed.coerceIn(-12.0, cap)
        }
    }

    /**
     * Shifts [deltaDb] uniformly so its ITU-R BS.1770-5 pink-weighted loudness change equals
     * [targetLoudnessOffsetDb] (default -0.3 dB slightly subtractive).
     */
    fun anchorLoudnessCenter(
        freqsHz: DoubleArray,
        deltaDb: DoubleArray,
        targetLoudnessOffsetDb: Double = -0.3,
    ): DoubleArray {
        val currentLu = estimateKWeightedLoudnessDeltaDb(freqsHz, deltaDb, preampDb = 0.0)
        val shift = currentLu - targetLoudnessOffsetDb
        return DoubleArray(deltaDb.size) { i ->
            val v = deltaDb[i]
            if (v.isFinite()) v - shift else 0.0
        }
    }

    /** Default coupling-aware PEQ filter bank templates for regularized fitting. */
    fun defaultTemplateFor(couplingClass: AcousticCouplingClass): List<BandTemplate> = when (couplingClass) {
        AcousticCouplingClass.SEMI_OPEN_CONCHA -> listOf(
            // No low-shelf below 65 Hz so open-concha drivers never receive sub-bass excursion boost
            BandTemplate(FilterType.PEAKING, 110.0, 1.10),
            BandTemplate(FilterType.PEAKING, 210.0, 1.05),
            BandTemplate(FilterType.PEAKING, 420.0, 1.15),
            BandTemplate(FilterType.PEAKING, 850.0, 1.15),
            BandTemplate(FilterType.PEAKING, 1450.0, 1.20),
            BandTemplate(FilterType.PEAKING, 2700.0, 1.10),
            BandTemplate(FilterType.PEAKING, 4500.0, 1.20),
            BandTemplate(FilterType.PEAKING, 7500.0, 1.20),
            BandTemplate(FilterType.HIGH_SHELF, 11000.0, 0.71),
        )
        AcousticCouplingClass.OVER_EAR_CIRCUMAURAL -> listOf(
            BandTemplate(FilterType.LOW_SHELF, 105.0, 0.71),
            BandTemplate(FilterType.PEAKING, 200.0, 1.10),
            BandTemplate(FilterType.PEAKING, 420.0, 1.10),
            BandTemplate(FilterType.PEAKING, 900.0, 1.20),
            BandTemplate(FilterType.PEAKING, 2300.0, 1.05),
            BandTemplate(FilterType.PEAKING, 3800.0, 1.35),
            BandTemplate(FilterType.PEAKING, 5600.0, 1.00),
            BandTemplate(FilterType.PEAKING, 8500.0, 1.50),
            BandTemplate(FilterType.HIGH_SHELF, 11500.0, 0.75),
        )
        AcousticCouplingClass.IN_EAR_OCCLUDED -> listOf(
            BandTemplate(FilterType.LOW_SHELF, 105.0, 0.71),
            BandTemplate(FilterType.PEAKING, 180.0, 1.10),
            BandTemplate(FilterType.PEAKING, 420.0, 1.05),
            BandTemplate(FilterType.PEAKING, 850.0, 1.20),
            BandTemplate(FilterType.PEAKING, 1600.0, 1.25),
            BandTemplate(FilterType.PEAKING, 2800.0, 1.25),
            BandTemplate(FilterType.PEAKING, 4200.0, 1.45),
            BandTemplate(FilterType.PEAKING, 6000.0, 1.60),
            BandTemplate(FilterType.PEAKING, 8000.0, 1.65),
            BandTemplate(FilterType.HIGH_SHELF, 11500.0, 0.75),
        )
    }

    /**
     * Fits a bounded-boost parametric EQ to [targetDeltaDb] via iteratively reweighted asymmetric
     * ridge least squares using exact RBJ biquad basis functions.
     *
     * Cuts resonances freely while penalizing and clamping fragile positive boosts according to
     * [couplingClass]. When [enforceCouplingCaps] is false (e.g., arbitrary user GraphicEQ import),
     * keeps mild asymmetric ridge regularization without overriding the user's explicit boost targets.
     */
    fun fitRegularizedPeq(
        freqsHz: DoubleArray,
        targetDeltaDb: DoubleArray,
        couplingClass: AcousticCouplingClass = AcousticCouplingClass.IN_EAR_OCCLUDED,
        template: List<BandTemplate> = defaultTemplateFor(couplingClass),
        ridgeLambda: Double = 0.12,
        positivePenaltyRatio: Double = 2.2,
        iterations: Int = 6,
        maxCutDb: Double = -12.0,
        enforceCouplingCaps: Boolean = true,
    ): List<PeqBand> {
        val n = min(freqsHz.size, targetDeltaDb.size)
        val m = template.size
        if (n == 0 || m == 0) return emptyList()

        val clampedTemplate = template.map { band ->
            val cappedQ = if (enforceCouplingCaps) {
                band.q.coerceIn(0.4, couplingClass.maxQAt(band.freqHz))
            } else {
                band.q.coerceIn(0.4, 6.0)
            }
            band.copy(q = cappedQ)
        }

        // Unit-gain (1 dB) RBJ biquad basis matrix A[j][i]
        val basis = Array(m) { j ->
            val b = clampedTemplate[j]
            val coeff = BiquadFilter.coefficients(PeqBand(b.type, b.freqHz, 1.0, b.q))
            DoubleArray(n) { i -> BiquadFilter.magnitudeDb(coeff, freqsHz[i]) }
        }

        // Perceptual frequency weights: strongest in 50 Hz - 6.5 kHz, tapering above 8 kHz
        val baseWeights = DoubleArray(n) { i ->
            val f = freqsHz[i]
            when {
                f < 40.0 -> if (couplingClass == AcousticCouplingClass.SEMI_OPEN_CONCHA) 0.35 else 0.75
                f <= 6500.0 -> 1.0
                f <= 12000.0 -> 0.55
                else -> 0.25
            }
        }

        val freqBoostCaps = DoubleArray(n) { i ->
            if (enforceCouplingCaps) couplingClass.maxPositiveBoostDbAt(freqsHz[i]) else 18.0
        }
        val bandBoostCaps = DoubleArray(m) { j ->
            val b = clampedTemplate[j]
            if (!enforceCouplingCaps) {
                18.0
            } else if (couplingClass == AcousticCouplingClass.SEMI_OPEN_CONCHA && b.type == FilterType.LOW_SHELF) {
                0.0
            } else {
                couplingClass.maxPositiveBoostDbAt(b.freqHz)
            }
        }

        var gains = DoubleArray(m)
        val safeIterations = iterations.coerceIn(1, 16)
        val safeLambda = ridgeLambda.coerceAtLeast(1e-4)
        val safeRatio = positivePenaltyRatio.coerceAtLeast(1.0)

        for (iter in 0 until safeIterations) {
            val pred = DoubleArray(n) { i ->
                var s = 0.0
                for (j in 0 until m) s += basis[j][i] * gains[j]
                s
            }

            val ata = Array(m) { DoubleArray(m) }
            val aty = DoubleArray(m)
            for (i in 0 until n) {
                var wi = baseWeights[i]
                var yi = targetDeltaDb[i].let { if (it.isFinite()) it else 0.0 }
                if (enforceCouplingCaps && yi > freqBoostCaps[i]) {
                    yi = freqBoostCaps[i]
                }
                // Asymmetric positive penalty: excess composite boost is weighted more heavily
                if (pred[i] > freqBoostCaps[i]) {
                    wi *= safeRatio * 2.5
                    yi = freqBoostCaps[i]
                } else if (pred[i] > 0.0 && iter > 0) {
                    wi *= 1.0 + 0.35 * (safeRatio - 1.0)
                }
                for (j in 0 until m) {
                    val bj = basis[j][i] * wi
                    aty[j] += bj * yi
                    for (k in j until m) {
                        ata[j][k] += bj * basis[k][i]
                    }
                }
            }

            for (j in 0 until m) {
                for (k in 0 until j) ata[j][k] = ata[k][j]
                val diagPenalty = if (gains[j] > 0.0) safeLambda * safeRatio else safeLambda
                ata[j][j] += diagPenalty
            }

            val solved = solveLinearSystem(ata, aty) ?: break
            for (j in 0 until m) {
                val damped = if (iter == 0) solved[j] else 0.35 * gains[j] + 0.65 * solved[j]
                gains[j] = damped.coerceIn(maxCutDb, bandBoostCaps[j])
            }
        }

        // Final safeguard for SEMI_OPEN_CONCHA: trim any positive mid-bass peak if it leaks > +0.05 dB below 65 Hz
        if (enforceCouplingCaps && couplingClass == AcousticCouplingClass.SEMI_OPEN_CONCHA) {
            for (pass in 0 until 4) {
                var maxSub65 = 0.0
                for (i in 0 until n) {
                    if (freqsHz[i] > 65.0) break
                    var g = 0.0
                    for (j in 0 until m) g += basis[j][i] * gains[j]
                    if (g > maxSub65) maxSub65 = g
                }
                if (maxSub65 <= 0.04) break
                for (j in 0 until m) {
                    if (clampedTemplate[j].freqHz <= 200.0 && gains[j] > 0.0) {
                        gains[j] = (gains[j] - maxSub65).coerceAtLeast(0.0)
                    }
                }
            }
        }

        return clampedTemplate.mapIndexed { idx, b ->
            val rounded = round(gains[idx].coerceIn(-18.0, 18.0) * 10.0) / 10.0
            PeqBand(
                type = b.type,
                freqHz = b.freqHz,
                gainDb = rounded,
                q = b.q,
                enabled = abs(rounded) >= 0.05,
            )
        }
    }

    internal fun solveLinearSystem(matrix: Array<DoubleArray>, rhs: DoubleArray): DoubleArray? {
        val n = rhs.size
        val a = Array(n) { i -> matrix[i].copyOf() }
        val b = rhs.copyOf()
        for (col in 0 until n) {
            var pivot = col
            for (row in col + 1 until n) {
                if (abs(a[row][col]) > abs(a[pivot][col])) pivot = row
            }
            if (abs(a[pivot][col]) < 1e-12) return null
            val tmpRow = a[col]; a[col] = a[pivot]; a[pivot] = tmpRow
            val tmpVal = b[col]; b[col] = b[pivot]; b[pivot] = tmpVal

            val diag = a[col][col]
            for (k in col until n) a[col][k] /= diag
            b[col] /= diag

            for (row in 0 until n) {
                if (row == col) continue
                val factor = a[row][col]
                for (k in col until n) a[row][k] -= factor * a[col][k]
                b[row] -= factor * b[col]
            }
        }
        return b
    }
}
