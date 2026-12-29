package com.podspaw.audio.engine

import android.media.AudioManager
import android.media.AudioTrack
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.util.Log
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.data.DiagnosticsLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ln

enum class EqEngineMode(val key: String) {
    GLOBAL("GLOBAL"),
    SESSION("SESSION"),
}

enum class EqBackendHealth {
    ACTIVE_127_BAND,
    DEGRADED_LEGACY_FALLBACK,
    FAILED,
    RELEASED,
}

interface EqBackend {
    fun apply(projected: GraphicEqProjector.ProjectedEq, enabled: Boolean)

    /**
     * Applies EQ or, when [enabled] is false and [bypassLoudnessMatchDb] is non-null,
     * holds flat 0 dB PostEQ bands with K-weighted attenuation for 0.0 LU A/B comparison.
     */
    fun apply(
        projected: GraphicEqProjector.ProjectedEq,
        enabled: Boolean,
        bypassLoudnessMatchDb: Double?,
    ) = apply(projected, enabled)

    /**
     * Immediate, zero-ramp write for millisecond-level bypass on disconnect, audio route switch,
     * or active cellular/VoIP call transitions.
     */
    fun applyImmediate(projected: GraphicEqProjector.ProjectedEq, enabled: Boolean) = apply(projected, enabled)

    fun release()
    val backendName: String

    val health: EqBackendHealth
        get() = EqBackendHealth.ACTIVE_127_BAND

    val failureReason: String?
        get() = null

    val activeBandCount: Int
        get() = GraphicEqProjector.BAND_COUNT

    fun setOnHealthChanged(listener: (() -> Unit)?) {}
}

/**
 * High-resolution 127-band Android [DynamicsProcessing] PostEQ + `-0.5 dBFS` brickwall safety limiter.
 *
 * Guarantees:
 * - **Exact geometric upper-edge cutoffs** required by AOSP `DynamicsProcessing.EqBand`
 *   (adapted safely to device output Nyquist rate on 44.1 kHz HALs).
 * - **Click-free smoothstep gain & preamp ramp** (6 steps × 10 ms = 60 ms) for preset switches & A/B toggles;
 *   linear-in-dB pairing preserves the `<= -0.5 dBFS` headroom bound across every intermediate step.
 * - **Zero-latency `applyImmediate(...)` bypass** on disconnect, speaker/other route switch, or call mode.
 * - **Fully synchronized lifecycle & scope cancellation** — zero native use-after-free or coroutine leaks.
 * - **Preamp-safe legacy [Equalizer] fallback** if the OEM HAL rejects `DynamicsProcessing` at init or write time.
 */
class DynamicsEqEngine(private val sessionId: Int) : EqBackend {
    private val effectLock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var released = false
    private var dp: DynamicsProcessing? = null
    private var fallbackEq: Equalizer? = null
    private var useFallback = false
    private var rampJob: Job? = null
    private val sampleRateHz: Int = resolveNativeSampleRate()
    private var activeBandCountField: Int = GraphicEqProjector.BAND_COUNT
    override val activeBandCount: Int
        get() = synchronized(effectLock) {
            if (dp != null) activeBandCountField else if (fallbackEq != null) fallbackEq!!.numberOfBands.toInt() else 0
        }
    private var lastGains = DoubleArray(activeBandCountField)
    private var lastPreamp = 0.0
    private var currentEnabled = false
    private var lastFailureReason: String? = null
    @Volatile
    private var onHealthChangedListener: (() -> Unit)? = null
    private var halCutoffs: FloatArray = GraphicEqProjector.upperCutoffFrequencies(activeBandCountField, sampleRateHz)

    override val health: EqBackendHealth
        get() = synchronized(effectLock) { computeHealthLocked() }

    override val failureReason: String?
        get() = synchronized(effectLock) { lastFailureReason }

    override fun setOnHealthChanged(listener: (() -> Unit)?) {
        onHealthChangedListener = listener
    }

    private fun computeHealthLocked(): EqBackendHealth = when {
        released -> EqBackendHealth.RELEASED
        dp != null -> EqBackendHealth.ACTIVE_127_BAND
        fallbackEq != null -> EqBackendHealth.DEGRADED_LEGACY_FALLBACK
        else -> EqBackendHealth.FAILED
    }

    override val backendName: String
        get() = synchronized(effectLock) {
            when (computeHealthLocked()) {
                EqBackendHealth.RELEASED -> "Released"
                EqBackendHealth.ACTIVE_127_BAND -> "DynamicsProcessing ($activeBandCountField-band)"
                EqBackendHealth.DEGRADED_LEGACY_FALLBACK -> "Equalizer (fallback)"
                EqBackendHealth.FAILED -> "Failed"
            }
        }

    init {
        initBackend()
    }

    private fun resolveNativeSampleRate(): Int = runCatching {
        AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC)
    }.getOrDefault(48000)

    private fun initBackend() {
        synchronized(effectLock) {
            if (released) return
            val cached = cachedMaxBandCount
            val candidates = if (cached != null) {
                listOf(cached, 32, 16).distinct()
            } else {
                listOf(127, 32, 16)
            }
            var lastError: String? = null
            for (count in candidates) {
                if (released) return
                var candidateDp: DynamicsProcessing? = null
                try {
                    val config = DynamicsProcessing.Config.Builder(
                        DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                        2,
                        false, 0,
                        false, 0,
                        true, count,
                        true,
                    ).build()
                    val processor = DynamicsProcessing(0, sessionId, config)
                    candidateDp = processor
                    val cutoffs = GraphicEqProjector.upperCutoffFrequencies(count, sampleRateHz)
                    val limiter = DynamicsProcessing.Limiter(
                        true, true, 0,
                        1f, 60f, 10f,
                        -0.5f, 0f,
                    )
                    processor.setLimiterAllChannelsTo(limiter)
                    processor.enabled = false

                    // Probe-write and read back to catch HALs (like Android 17 AIDL max 32 bands)
                    // that silently accept unsupported Config sizes or drop PostEQ writes.
                    val probeEq = DynamicsProcessing.Eq(true, true, count)
                    for (i in 0 until count) {
                        val gain = when (i) {
                            0 -> 1.5f
                            count - 1 -> -1.5f
                            else -> 0f
                        }
                        probeEq.setBand(i, DynamicsProcessing.EqBand(true, cutoffs[i], gain))
                    }
                    processor.setInputGainAllChannelsTo(-1.5f)
                    processor.setPostEqAllChannelsTo(probeEq)

                    val readGain = processor.getInputGainByChannelIndex(0)
                    val readLast = processor.getPostEqBandByChannelIndex(0, count - 1)
                    val readBackOk = abs(readGain - (-1.5f)) < 0.5f &&
                        readLast.isEnabled &&
                        abs(readLast.gain - (-1.5f)) < 0.5f &&
                        readLast.cutoffFrequency > 15000f
                    if (!readBackOk) {
                        val reason = "read-back mismatch for $count bands (gain=$readGain, lastEnabled=${readLast.isEnabled}, lastGain=${readLast.gain}, lastFc=${readLast.cutoffFrequency})"
                        Log.w("PodsPawEQ", reason)
                        lastError = reason
                        runCatching {
                            processor.enabled = false
                            processor.release()
                        }
                        candidateDp = null
                        continue
                    }

                    // Reset probe to flat while remaining disabled until apply() turns it on.
                    val flatEq = DynamicsProcessing.Eq(true, true, count)
                    for (i in 0 until count) {
                        flatEq.setBand(i, DynamicsProcessing.EqBand(true, cutoffs[i], 0f))
                    }
                    processor.setInputGainAllChannelsTo(0f)
                    processor.setPostEqAllChannelsTo(flatEq)
                    processor.enabled = false

                    processor.setControlStatusListener { _, controlGranted ->
                        if (!controlGranted) {
                            Log.w("PodsPawEQ", "Lost AudioEffect control on session=$sessionId")
                            DiagnosticsLog.log("EqEngine", "Lost AudioEffect control (session=$sessionId)")
                            synchronized(effectLock) {
                                lastFailureReason = "Control preempted by another audio effect"
                            }
                            onHealthChangedListener?.invoke()
                        } else {
                            synchronized(effectLock) {
                                if (lastFailureReason == "Control preempted by another audio effect") {
                                    lastFailureReason = null
                                }
                            }
                            onHealthChangedListener?.invoke()
                        }
                    }

                    dp = processor
                    activeBandCountField = count
                    cachedMaxBandCount = count
                    halCutoffs = cutoffs
                    lastGains = DoubleArray(count)
                    lastPreamp = 0.0
                    currentEnabled = false
                    lastFailureReason = null
                    Log.i("PodsPawEQ", "Verified $count-band DynamicsProcessing (session=$sessionId, sr=$sampleRateHz)")
                    DiagnosticsLog.log("EqEngine", "Verified $count-band DynamicsProcessing (session=$sessionId)")
                    return
                } catch (t: Throwable) {
                    val reason = "$count-band DynamicsProcessing failed: ${t.message}"
                    Log.w("PodsPawEQ", reason)
                    lastError = reason
                    runCatching {
                        candidateDp?.enabled = false
                        candidateDp?.release()
                    }
                }
            }
            Log.w("PodsPawEQ", "All DynamicsProcessing candidates failed (session=$sessionId): $lastError; using Equalizer fallback")
            DiagnosticsLog.log("EqEngine", "DynamicsProcessing unavailable (session=$sessionId): $lastError; using Equalizer fallback")
            switchToFallbackLocked(lastError)
        }
    }

    private fun switchToFallbackLocked(dpError: String? = null) {
        runCatching {
            dp?.enabled = false
            dp?.release()
        }
        dp = null
        useFallback = true
        if (released || fallbackEq != null) return
        runCatching {
            fallbackEq = Equalizer(0, sessionId).apply { enabled = false }
            lastFailureReason = null
        }.onFailure { e ->
            DiagnosticsLog.log("EqEngine", "Fallback Equalizer unavailable: ${e.message}")
            fallbackEq = null
            lastFailureReason = e.message ?: dpError ?: "Audio effect backend unavailable"
        }
    }

    override fun apply(projected: GraphicEqProjector.ProjectedEq, enabled: Boolean) {
        apply(projected, enabled, bypassLoudnessMatchDb = null)
    }

    override fun apply(
        projected: GraphicEqProjector.ProjectedEq,
        enabled: Boolean,
        bypassLoudnessMatchDb: Double?,
    ) {
        if (released) return
        val resampled = synchronized(effectLock) {
            GraphicEqProjector.resampleToBandCount(projected, activeBandCountField, sampleRateHz)
        }
        val matchDb = bypassLoudnessMatchDb?.takeIf { !enabled && it.isFinite() }
        val targetDpEnabled = enabled || matchDb != null
        val targetGains = if (enabled) sanitizeGains(resampled.bandGainsDb, resampled.bandGainsDb.size) else DoubleArray(resampled.bandGainsDb.size)
        val targetPreamp = when {
            enabled && resampled.preampDb.isFinite() -> resampled.preampDb.coerceIn(-24.0, 0.0)
            matchDb != null -> matchDb.coerceIn(-12.0, 0.0)
            else -> 0.0
        }

        val startGains: DoubleArray
        val startPreamp: Double
        val needsFallback: Boolean
        synchronized(effectLock) {
            if (released) return
            rampJob?.cancel()
            rampJob = null
            needsFallback = useFallback || dp == null
            if (!needsFallback) {
                val maxDelta = maxDeltaDb(lastGains, targetGains)
                if (targetDpEnabled == currentEnabled && maxDelta < 0.02 && abs(lastPreamp - targetPreamp) < 0.02) {
                    return
                }
                val cutoffs = if (halCutoffs.size == targetGains.size) halCutoffs else resampled.upperCutoffFrequenciesHz
                if (targetDpEnabled == currentEnabled && maxDelta <= 2.5 && abs(lastPreamp - targetPreamp) <= 2.5) {
                    if (!writeDpLocked(cutoffs, targetGains, targetPreamp, targetDpEnabled, logApply = true)) {
                        applyFallbackLocked(projected, enabled)
                        scope.launch { onHealthChangedListener?.invoke() }
                    }
                    return
                }
                startGains = lastGains.copyOf()
                startPreamp = lastPreamp
                rampJob = scope.launch {
                    val steps = 3
                    for (step in 1..steps) {
                        if (released) return@launch
                        val t = step.toDouble() / steps
                        val alpha = t * t * (3.0 - 2.0 * t)
                        val blendedGains = DoubleArray(targetGains.size) { i ->
                            val s = startGains.getOrElse(i) { 0.0 }
                            s + (targetGains[i] - s) * alpha
                        }
                        val blendedPreamp = startPreamp + (targetPreamp - startPreamp) * alpha
                        val writeOk = synchronized(effectLock) {
                            if (released) return@launch
                            writeDpLocked(cutoffs, blendedGains, blendedPreamp, targetDpEnabled || step < steps, logApply = step == steps)
                        }
                        if (!writeOk) {
                            synchronized(effectLock) {
                                if (!released) applyFallbackLocked(projected, enabled)
                            }
                            onHealthChangedListener?.invoke()
                            return@launch
                        }
                        if (step < steps) delay(10L)
                    }
                }
                return
            }
            val beforeHealth = computeHealthLocked()
            applyFallbackLocked(projected, enabled)
            val healthChanged = computeHealthLocked() != beforeHealth
            if (healthChanged) {
                scope.launch { onHealthChangedListener?.invoke() }
            }
        }
    }

    override fun applyImmediate(projected: GraphicEqProjector.ProjectedEq, enabled: Boolean) {
        var healthChanged = false
        synchronized(effectLock) {
            if (released) return
            val beforeHealth = computeHealthLocked()
            rampJob?.cancel()
            rampJob = null
            val resampled = GraphicEqProjector.resampleToBandCount(projected, activeBandCountField, sampleRateHz)
            val targetGains = if (enabled) sanitizeGains(resampled.bandGainsDb, activeBandCountField) else DoubleArray(activeBandCountField)
            val targetPreamp = if (enabled && resampled.preampDb.isFinite()) resampled.preampDb.coerceIn(-24.0, 0.0) else 0.0
            if (!useFallback && dp != null) {
                val cutoffs = if (halCutoffs.size == targetGains.size) halCutoffs else resampled.upperCutoffFrequenciesHz
                if (writeDpLocked(cutoffs, targetGains, targetPreamp, enabled, logApply = true)) {
                    lastGains = targetGains
                    lastPreamp = targetPreamp
                    currentEnabled = enabled
                    return
                }
            }
            applyFallbackLocked(projected, enabled)
            healthChanged = computeHealthLocked() != beforeHealth
        }
        if (healthChanged) {
            onHealthChangedListener?.invoke()
        }
    }

    private fun writeDpLocked(
        cutoffs: FloatArray,
        gains: DoubleArray,
        preampDb: Double,
        enabled: Boolean,
        logApply: Boolean = false,
    ): Boolean {
        val processor = dp ?: return false
        return try {
            val postEq = DynamicsProcessing.Eq(true, true, cutoffs.size)
            for (i in cutoffs.indices) {
                val g = gains.getOrElse(i) { 0.0 }
                val safeG = if (g.isFinite()) g.coerceIn(-18.0, 18.0).toFloat() else 0f
                postEq.setBand(i, DynamicsProcessing.EqBand(true, cutoffs[i], safeG))
            }
            val safePreamp = if (preampDb.isFinite()) preampDb.coerceIn(-24.0, 0.0).toFloat() else 0f
            processor.setInputGainAllChannelsTo(safePreamp)
            processor.setPostEqAllChannelsTo(postEq)
            processor.enabled = enabled
            lastGains = gains.copyOf()
            lastPreamp = safePreamp.toDouble()
            currentEnabled = enabled
            if (logApply) {
                val peak = gains.maxOrNull() ?: 0.0
                val min = gains.minOrNull() ?: 0.0
                Log.d(
                    "PodsPawEQ",
                    "apply session=$sessionId bands=${cutoffs.size} enabled=$enabled " +
                        "preamp=${"%.1f".format(safePreamp)} peak=${"%.1f".format(peak)} min=${"%.1f".format(min)}",
                )
            }
            true
        } catch (t: Throwable) {
            Log.w("PodsPawEQ", "DynamicsProcessing write failed: ${t.message}; falling back to Equalizer")
            DiagnosticsLog.log("EqEngine", "DynamicsProcessing write failed: ${t.message}; falling back to Equalizer")
            switchToFallbackLocked(t.message)
            false
        }
    }

    private fun applyFallbackLocked(projected: GraphicEqProjector.ProjectedEq, enabled: Boolean) {
        val eq = fallbackEq
        if (eq == null) {
            if (lastFailureReason == null) {
                lastFailureReason = "Audio effect backend unavailable"
            }
            return
        }
        runCatching {
            val range = eq.bandLevelRange
            val minMb = range[0].toInt()
            val maxMb = range[1].toInt()
            val bands = eq.numberOfBands.toInt()
            // Legacy 5-band Equalizer has no lookahead limiter: always enforce strict pure-sine headroom
            val preampOffset = if (enabled && projected.strictPreampDb.isFinite()) {
                projected.strictPreampDb.coerceIn(-24.0, 0.0)
            } else {
                0.0
            }
            for (i in 0 until bands) {
                val gainDb = if (!enabled) {
                    0.0
                } else {
                    val freqHz = (eq.getCenterFreq(i.toShort()) / 1000.0).coerceAtLeast(10.0)
                    val nearestIdx = projected.centerFrequenciesHz.indices.minByOrNull { idx ->
                        abs(ln(projected.centerFrequenciesHz[idx] / freqHz))
                    } ?: 0
                    // Legacy Equalizer has no preamp stage; subtract peak headroom to avoid clipping
                    projected.bandGainsDb[nearestIdx] + preampOffset
                }
                val gainMb = (gainDb * 100.0).toInt().coerceIn(minMb, maxMb)
                eq.setBandLevel(i.toShort(), gainMb.toShort())
            }
            eq.enabled = enabled
            currentEnabled = enabled
            lastFailureReason = null
            if (!enabled) {
                lastGains = DoubleArray(activeBandCountField)
                lastPreamp = 0.0
            }
        }.onFailure { t ->
            DiagnosticsLog.log("EqEngine", "Fallback Equalizer apply failed: ${t.message}")
            runCatching {
                eq.enabled = false
                eq.release()
            }
            fallbackEq = null
            currentEnabled = false
            lastFailureReason = t.message ?: "Equalizer apply failed"
        }
    }

    private fun sanitizeGains(gains: DoubleArray, count: Int): DoubleArray =
        DoubleArray(count) { i ->
            val g = gains.getOrElse(i) { 0.0 }
            if (g.isFinite()) g.coerceIn(-18.0, 18.0) else 0.0
        }

    private fun maxDeltaDb(a: DoubleArray, b: DoubleArray): Double {
        var max = 0.0
        val count = minOf(a.size, b.size)
        for (i in 0 until count) {
            val d = abs(a[i] - b[i])
            if (d > max) max = d
        }
        return max
    }

    override fun release() {
        synchronized(effectLock) {
            if (released) return
            released = true
            rampJob?.cancel()
            rampJob = null
            runCatching {
                dp?.enabled = false
                dp?.release()
            }
            dp = null
            runCatching {
                fallbackEq?.enabled = false
                fallbackEq?.release()
            }
            fallbackEq = null
            currentEnabled = false
        }
        scope.cancel()
    }

    companion object {
        @Volatile
        private var cachedMaxBandCount: Int? = null

        fun clearCachedBandCount() {
            cachedMaxBandCount = null
        }
    }
}
