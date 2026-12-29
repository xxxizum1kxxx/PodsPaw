package com.podspaw.audio.eq

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Projects a parametric EQ profile (plus optional [PersonalTiltConfig]) onto **127 log-spaced bands**
 * (20 Hz – 20 kHz) with **exact AOSP `DynamicsProcessing.EqBand` geometric upper-edge cutoff frequencies**,
 * **IEC 60268-1 program-weighted smart headroom**, and **ITU-R BS.1770-5 K-weighted loudness telemetry**.
 *
 * Each band `i` covers `(upperCutoff[i - 1], upperCutoff[i]]`, where
 * `upperCutoff[i] = sqrt(center[i] * center[i + 1])` and `upperCutoff[126] = 24000 Hz`.
 */
object GraphicEqProjector {
    const val BAND_COUNT = 127
    private const val MIN_FREQ_HZ = 20.0
    private const val MAX_CENTER_HZ = 20000.0
    private const val TOP_CUTOFF_HZ = 24000.0f

    val CenterFrequenciesHz: DoubleArray = centerFrequencies(BAND_COUNT)

    val UpperCutoffFrequenciesHz: FloatArray = upperCutoffFrequencies(BAND_COUNT, sampleRateHz = 48000)

    /** Log-spaced center frequencies across 20 Hz – 20 kHz for any [bandCount] >= 2. */
    fun centerFrequencies(bandCount: Int): DoubleArray {
        val count = bandCount.coerceAtLeast(2)
        return DoubleArray(count) { i ->
            MIN_FREQ_HZ * (MAX_CENTER_HZ / MIN_FREQ_HZ).pow(i.toDouble() / (count - 1))
        }
    }

    /**
     * Strictly monotonic geometric upper-edge cutoffs safe for [sampleRateHz]
     * (clamped to `sampleRateHz / 2`, max 24000 Hz).
     */
    fun upperCutoffFrequencies(bandCount: Int, sampleRateHz: Int = 48000): FloatArray {
        val count = bandCount.coerceAtLeast(2)
        val centers = if (count == BAND_COUNT) CenterFrequenciesHz else centerFrequencies(count)
        val nyquistHz = (sampleRateHz / 2.0f).coerceIn(20050f, TOP_CUTOFF_HZ)
        return FloatArray(count) { i ->
            if (i < count - 1) {
                sqrt(centers[i] * centers[i + 1]).toFloat().coerceAtMost(nyquistHz - 1f)
            } else {
                nyquistHz
            }
        }
    }

    /**
     * IEC 60268-1 program-spectrum headroom weight:
     * 1.0 for f <= 300 Hz (100% static bass headroom, zero limiter pumping),
     * tapering smoothly in log-frequency to 0.55 for f >= 4000 Hz.
     */
    fun programSpectrumWeight(freqHz: Double): Double {
        val f = if (freqHz.isFinite()) freqHz.coerceAtLeast(MIN_FREQ_HZ) else 1000.0
        if (f <= 300.0) return 1.0
        val t = (ln(f / 300.0) / ln(4000.0 / 300.0)).coerceIn(0.0, 1.0)
        return 1.0 - 0.45 * t
    }

    /**
     * Computes IEC 60268-1 program-weighted headroom preamp with a -0.5 dB safety floor
     * whenever any positive boost exists (backed by `DynamicsProcessing`'s -0.5 dBFS limiter).
     */
    fun computeProgramPreamp(centerFrequenciesHz: DoubleArray, bandGainsDb: DoubleArray): Double {
        val count = minOf(centerFrequenciesHz.size, bandGainsDb.size)
        var maxWeightedBoost = 0.0
        var hasAnyBoost = false
        for (i in 0 until count) {
            val g = bandGainsDb[i]
            if (!g.isFinite() || g <= 0.0) continue
            hasAnyBoost = true
            val weighted = programSpectrumWeight(centerFrequenciesHz[i]) * g
            if (weighted > maxWeightedBoost) maxWeightedBoost = weighted
        }
        return if (!hasAnyBoost) 0.0 else -(maxWeightedBoost + 0.5)
    }

    /**
     * Resamples a [ProjectedEq] onto [targetBandCount] using linear-in-log-frequency interpolation
     * so HALs capped below 127 bands (e.g., Android 17 AIDL `DynamicsProcessing` max 32 bands)
     * preserve the target curve shape, headroom, and loudness telemetry.
     */
    fun resampleToBandCount(
        projected: ProjectedEq,
        targetBandCount: Int,
        sampleRateHz: Int = 48000,
    ): ProjectedEq {
        val count = targetBandCount.coerceAtLeast(2)
        val srcCenters = projected.centerFrequenciesHz
        val srcGains = projected.bandGainsDb
        val cutoffs = upperCutoffFrequencies(count, sampleRateHz)
        if (count == srcGains.size && srcCenters.size == count) {
            return projected.copy(upperCutoffFrequenciesHz = cutoffs)
        }
        if (srcCenters.isEmpty() || srcGains.isEmpty()) {
            return ProjectedEq(
                centerFrequenciesHz = centerFrequencies(count),
                upperCutoffFrequenciesHz = cutoffs,
                bandGainsDb = DoubleArray(count),
                preampDb = projected.preampDb,
                strictPreampDb = projected.strictPreampDb,
                kWeightedLoudnessDeltaDb = projected.kWeightedLoudnessDeltaDb,
            )
        }
        val dstCenters = if (count == BAND_COUNT) CenterFrequenciesHz else centerFrequencies(count)
        val srcLogs = DoubleArray(srcCenters.size) { ln(srcCenters[it].coerceAtLeast(1.0)) }
        val dstGains = DoubleArray(count) { i ->
            val targetLog = ln(dstCenters[i].coerceAtLeast(1.0))
            val lastIdx = minOf(srcLogs.lastIndex, srcGains.lastIndex)
            when {
                targetLog <= srcLogs[0] -> srcGains[0]
                targetLog >= srcLogs[lastIdx] -> srcGains[lastIdx]
                else -> {
                    var lo = 0
                    var hi = lastIdx
                    while (hi - lo > 1) {
                        val mid = (lo + hi) ushr 1
                        if (srcLogs[mid] <= targetLog) lo = mid else hi = mid
                    }
                    val span = (srcLogs[hi] - srcLogs[lo]).coerceAtLeast(1e-9)
                    val t = (targetLog - srcLogs[lo]) / span
                    val g0 = srcGains[lo]
                    val g1 = srcGains[hi]
                    (g0 + (g1 - g0) * t).coerceIn(-18.0, 18.0)
                }
            }
        }
        return ProjectedEq(
            centerFrequenciesHz = dstCenters,
            upperCutoffFrequenciesHz = cutoffs,
            bandGainsDb = dstGains,
            preampDb = projected.preampDb,
            strictPreampDb = projected.strictPreampDb,
            kWeightedLoudnessDeltaDb = projected.kWeightedLoudnessDeltaDb,
        )
    }

    /** Legacy 31 ISO 1/3-octave centers retained for compact visualizations/tests. */
    val Iso31FrequenciesHz: DoubleArray = doubleArrayOf(
        20.0, 25.0, 31.5, 40.0, 50.0, 63.0, 80.0, 100.0, 125.0, 160.0,
        200.0, 250.0, 315.0, 400.0, 500.0, 630.0, 800.0, 1000.0, 1250.0, 1600.0,
        2000.0, 2500.0, 3150.0, 4000.0, 5000.0, 6300.0, 8000.0, 10000.0, 12500.0, 16000.0,
        20000.0,
    )

    /**
     * Returns strictly monotonic upper-edge cutoff frequencies safe for the given audio output
     * [sampleRateHz] (e.g. clamped to 22050 Hz on 44.1 kHz HALs, full 24000 Hz on 48 kHz+ HALs).
     */
    fun safeUpperCutoffsForSampleRate(sampleRateHz: Int): FloatArray {
        val nyquistHz = (sampleRateHz / 2.0f).coerceIn(20050f, TOP_CUTOFF_HZ)
        if (nyquistHz >= TOP_CUTOFF_HZ - 1f) return UpperCutoffFrequenciesHz
        return FloatArray(BAND_COUNT) { i ->
            if (i == BAND_COUNT - 1) nyquistHz else UpperCutoffFrequenciesHz[i].coerceAtMost(nyquistHz - 1f)
        }
    }

    data class ProjectedEq(
        val centerFrequenciesHz: DoubleArray,
        val upperCutoffFrequenciesHz: FloatArray,
        val bandGainsDb: DoubleArray,
        /** Effective preamp applied to DynamicsProcessing (program-weighted when smartHeadroom is on, else strict). */
        val preampDb: Double,
        /** Pure-sine strict worst-case preamp -(maxBoost + 0.5 dB), enforced on legacy Equalizer and APO export. */
        val strictPreampDb: Double = preampDb,
        /** ITU-R BS.1770-5 pink-weighted loudness delta (dB / LU) with [preampDb] applied. */
        val kWeightedLoudnessDeltaDb: Double = 0.0,
    ) {
        val frequenciesHz: DoubleArray get() = centerFrequenciesHz

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ProjectedEq) return false
            return preampDb == other.preampDb &&
                strictPreampDb == other.strictPreampDb &&
                kWeightedLoudnessDeltaDb == other.kWeightedLoudnessDeltaDb &&
                centerFrequenciesHz.contentEquals(other.centerFrequenciesHz) &&
                upperCutoffFrequenciesHz.contentEquals(other.upperCutoffFrequenciesHz) &&
                bandGainsDb.contentEquals(other.bandGainsDb)
        }

        override fun hashCode(): Int {
            var result = centerFrequenciesHz.contentHashCode()
            result = 31 * result + upperCutoffFrequenciesHz.contentHashCode()
            result = 31 * result + bandGainsDb.contentHashCode()
            result = 31 * result + preampDb.hashCode()
            result = 31 * result + strictPreampDb.hashCode()
            result = 31 * result + kWeightedLoudnessDeltaDb.hashCode()
            return result
        }
    }

    fun project(
        profile: AutoEqProfile,
        intensityPercent: Int = 100,
        tilt: PersonalTiltConfig = PersonalTiltConfig(),
        sampleRate: Double = BiquadFilter.DEFAULT_SAMPLE_RATE,
    ): ProjectedEq {
        val scale = intensityPercent.coerceIn(0, 150) / 100.0
        val safeTilt = tilt.sanitized()
        // Keep listener preference tone (bass shelf, presence bell, spectral tilt) independent from target intensity
        val targetCoeffs = BiquadFilter.precomputeCoefficients(profile.bands, gainScale = scale, sampleRate = sampleRate)
        val tiltCoeffs = BiquadFilter.precomputeCoefficients(
            safeTilt.toExtraBands(profile.couplingClass),
            gainScale = 1.0,
            sampleRate = sampleRate,
        )
        val activeCoeffs = when {
            targetCoeffs.isEmpty() -> tiltCoeffs
            tiltCoeffs.isEmpty() -> targetCoeffs
            else -> targetCoeffs + tiltCoeffs
        }
        val hasSpectralTilt = abs(safeTilt.spectralTiltDbPerOct) >= 0.01f
        if (activeCoeffs.isEmpty() && !hasSpectralTilt) {
            return ProjectedEq(
                centerFrequenciesHz = CenterFrequenciesHz,
                upperCutoffFrequenciesHz = UpperCutoffFrequenciesHz,
                bandGainsDb = DoubleArray(BAND_COUNT),
                preampDb = 0.0,
                strictPreampDb = 0.0,
                kWeightedLoudnessDeltaDb = 0.0,
            )
        }
        val gains = DoubleArray(BAND_COUNT) { i ->
            val f = CenterFrequenciesHz[i]
            val raw = BiquadFilter.compositeMagnitudeDb(activeCoeffs, f, sampleRate = sampleRate) +
                if (hasSpectralTilt) safeTilt.tiltOffsetDb(f) else 0.0
            val guarded = safeTilt.applyTrebleGuard(f, raw)
            (if (guarded.isFinite()) guarded else 0.0).coerceIn(-18.0, 18.0)
        }
        val strictPreamp = computeSafePreamp(gains)
        val programPreamp = computeProgramPreamp(CenterFrequenciesHz, gains)
        val effectivePreamp = if (safeTilt.smartHeadroom) programPreamp else strictPreamp
        val loudnessDelta = PsychoacousticEqSolver.estimateKWeightedLoudnessDeltaDb(
            centerFreqsHz = CenterFrequenciesHz,
            bandGainsDb = gains,
            preampDb = effectivePreamp,
        )
        return ProjectedEq(
            centerFrequenciesHz = CenterFrequenciesHz,
            upperCutoffFrequenciesHz = UpperCutoffFrequenciesHz,
            bandGainsDb = gains,
            preampDb = effectivePreamp,
            strictPreampDb = strictPreamp,
            kWeightedLoudnessDeltaDb = loudnessDelta,
        )
    }

    /** Computes strict pure-sine safe preamp gain so peak boost stays at or below -0.5 dBFS. */
    fun computeSafePreamp(bandGainsDb: DoubleArray): Double {
        val maxBoost = bandGainsDb.maxOfOrNull { if (it.isFinite()) max(0.0, it) else 0.0 } ?: 0.0
        return if (maxBoost <= 0.0) 0.0 else -(maxBoost + 0.5)
    }

    /** Computes strict safe preamp gain from the true composite biquad peak across 20 Hz – 20 kHz. */
    fun computeSafePreamp(
        bands: List<PeqBand>,
        sampleRate: Double = BiquadFilter.DEFAULT_SAMPLE_RATE,
    ): Double {
        val coeffs = BiquadFilter.precomputeCoefficients(bands, gainScale = 1.0, sampleRate = sampleRate)
        if (coeffs.isEmpty()) return 0.0
        val gains = DoubleArray(BAND_COUNT) { i ->
            BiquadFilter.compositeMagnitudeDb(coeffs, CenterFrequenciesHz[i], sampleRate = sampleRate)
        }
        return computeSafePreamp(gains)
    }

    /** Dense log-spaced curve points for smooth Compose FR canvas rendering. */
    fun sampleCurve(
        bands: List<PeqBand>,
        intensityPercent: Int = 100,
        tilt: PersonalTiltConfig = PersonalTiltConfig(),
        pointCount: Int = 128,
        minFreqHz: Double = 20.0,
        maxFreqHz: Double = 20000.0,
        couplingClass: AcousticCouplingClass = AcousticCouplingClass.IN_EAR_OCCLUDED,
    ): List<Pair<Double, Double>> {
        val scale = intensityPercent.coerceIn(0, 150) / 100.0
        val safeTilt = tilt.sanitized()
        val targetCoeffs = BiquadFilter.precomputeCoefficients(bands, gainScale = scale)
        val tiltCoeffs = BiquadFilter.precomputeCoefficients(safeTilt.toExtraBands(couplingClass), gainScale = 1.0)
        val activeCoeffs = when {
            targetCoeffs.isEmpty() -> tiltCoeffs
            tiltCoeffs.isEmpty() -> targetCoeffs
            else -> targetCoeffs + tiltCoeffs
        }
        val hasSpectralTilt = abs(safeTilt.spectralTiltDbPerOct) >= 0.01f
        val ratio = maxFreqHz / minFreqHz
        val denom = (pointCount - 1).coerceAtLeast(1)
        if (activeCoeffs.isEmpty() && !hasSpectralTilt) {
            return List(pointCount) { idx ->
                val t = idx.toDouble() / denom
                (minFreqHz * ratio.pow(t)) to 0.0
            }
        }
        return List(pointCount) { idx ->
            val t = idx.toDouble() / denom
            val freq = minFreqHz * ratio.pow(t)
            val raw = BiquadFilter.compositeMagnitudeDb(activeCoeffs, freq) +
                if (hasSpectralTilt) safeTilt.tiltOffsetDb(freq) else 0.0
            val guarded = safeTilt.applyTrebleGuard(freq, raw)
            freq to (if (guarded.isFinite()) guarded else 0.0)
        }
    }
}
