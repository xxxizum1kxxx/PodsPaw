package com.podspaw.audio.engine

import android.media.AudioManager
import android.media.AudioTrack
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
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

enum class EqBackendKind {
    DYNAMICS_PROCESSING,
    EQUALIZER_FALLBACK,
    INACTIVE,
    RELEASED,
}

interface EqBackend {
    fun apply(projected: GraphicEqProjector.ProjectedEq, enabled: Boolean)

    /**
     * Immediate, zero-ramp write for millisecond-level bypass on disconnect, audio route switch,
     * or active cellular/VoIP call transitions.
     */
    fun applyImmediate(projected: GraphicEqProjector.ProjectedEq, enabled: Boolean) = apply(projected, enabled)

    fun release()
    val backendKind: EqBackendKind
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
    private var lastGains = DoubleArray(GraphicEqProjector.BAND_COUNT)
    private var lastPreamp = 0.0
    private var currentEnabled = false
    private val halCutoffs: FloatArray = resolveHalCutoffs()

    override val backendKind: EqBackendKind
        get() = synchronized(effectLock) {
            when {
                released -> EqBackendKind.RELEASED
                dp != null -> EqBackendKind.DYNAMICS_PROCESSING
                fallbackEq != null -> EqBackendKind.EQUALIZER_FALLBACK
                else -> EqBackendKind.INACTIVE
            }
        }

    init {
        initBackend()
    }

    private fun resolveHalCutoffs(): FloatArray {
        val sampleRate = runCatching {
            AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC)
        }.getOrDefault(48000)
        return GraphicEqProjector.safeUpperCutoffsForSampleRate(sampleRate)
    }

    private fun initBackend() {
        synchronized(effectLock) {
            if (released) return
            try {
                val config = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    2,
                    false, 0,
                    false, 0,
                    true, GraphicEqProjector.BAND_COUNT,
                    true,
                ).build()
                dp = DynamicsProcessing(0, sessionId, config).apply {
                    val limiter = DynamicsProcessing.Limiter(
                        true, true, 0,
                        1f, 60f, 10f,
                        -0.5f, 0f,
                    )
                    setLimiterAllChannelsTo(limiter)
                    enabled = false
                }
                DiagnosticsLog.log("EqEngine", "Initialized 127-band DynamicsProcessing (session=$sessionId)")
            } catch (t: Throwable) {
                DiagnosticsLog.log("EqEngine", "DynamicsProcessing unavailable (session=$sessionId): ${t.message}; using Equalizer fallback")
                switchToFallbackLocked()
            }
        }
    }

    private fun switchToFallbackLocked() {
        runCatching {
            dp?.enabled = false
            dp?.release()
        }
        dp = null
        useFallback = true
        if (released || fallbackEq != null) return
        runCatching {
            fallbackEq = Equalizer(0, sessionId).apply { enabled = false }
        }.onFailure { e ->
            DiagnosticsLog.log("EqEngine", "Fallback Equalizer unavailable: ${e.message}")
            fallbackEq = null
        }
    }

    override fun apply(projected: GraphicEqProjector.ProjectedEq, enabled: Boolean) {
        if (released) return
        val targetGains = if (enabled) sanitizeGains(projected.bandGainsDb) else DoubleArray(GraphicEqProjector.BAND_COUNT)
        val targetPreamp = if (enabled && projected.preampDb.isFinite()) projected.preampDb.coerceIn(-24.0, 0.0) else 0.0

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
                if (enabled == currentEnabled && maxDelta < 0.02 && abs(lastPreamp - targetPreamp) < 0.02) {
                    return
                }
                startGains = lastGains.copyOf()
                startPreamp = lastPreamp
                val cutoffs = if (halCutoffs.size == targetGains.size) halCutoffs else projected.upperCutoffFrequenciesHz
                rampJob = scope.launch {
                    val steps = 6
                    for (step in 1..steps) {
                        if (released) return@launch
                        val t = step.toDouble() / steps
                        // Smoothstep curve eliminates sharp slope discontinuities (clicks/zipper)
                        val alpha = t * t * (3.0 - 2.0 * t)
                        val blendedGains = DoubleArray(targetGains.size) { i ->
                            val s = startGains.getOrElse(i) { 0.0 }
                            s + (targetGains[i] - s) * alpha
                        }
                        val blendedPreamp = startPreamp + (targetPreamp - startPreamp) * alpha
                        val writeOk = synchronized(effectLock) {
                            if (released) return@launch
                            writeDpLocked(cutoffs, blendedGains, blendedPreamp, enabled || step < steps)
                        }
                        if (!writeOk) {
                            synchronized(effectLock) {
                                if (!released) applyFallbackLocked(projected, enabled)
                            }
                            return@launch
                        }
                        if (step < steps) delay(10L)
                    }
                    synchronized(effectLock) {
                        if (!released) {
                            lastGains = targetGains
                            lastPreamp = targetPreamp
                            currentEnabled = enabled
                        }
                    }
                }
                return
            }
            applyFallbackLocked(projected, enabled)
        }
    }

    override fun applyImmediate(projected: GraphicEqProjector.ProjectedEq, enabled: Boolean) {
        synchronized(effectLock) {
            if (released) return
            rampJob?.cancel()
            rampJob = null
            val targetGains = if (enabled) sanitizeGains(projected.bandGainsDb) else DoubleArray(GraphicEqProjector.BAND_COUNT)
            val targetPreamp = if (enabled && projected.preampDb.isFinite()) projected.preampDb.coerceIn(-24.0, 0.0) else 0.0
            if (!useFallback && dp != null) {
                val cutoffs = if (halCutoffs.size == targetGains.size) halCutoffs else projected.upperCutoffFrequenciesHz
                if (writeDpLocked(cutoffs, targetGains, targetPreamp, enabled)) {
                    lastGains = targetGains
                    lastPreamp = targetPreamp
                    currentEnabled = enabled
                    return
                }
            }
            applyFallbackLocked(projected, enabled)
        }
    }

    private fun writeDpLocked(
        cutoffs: FloatArray,
        gains: DoubleArray,
        preampDb: Double,
        enabled: Boolean,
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
            true
        } catch (t: Throwable) {
            DiagnosticsLog.log("EqEngine", "DynamicsProcessing write failed: ${t.message}; falling back to Equalizer")
            switchToFallbackLocked()
            false
        }
    }

    private fun applyFallbackLocked(projected: GraphicEqProjector.ProjectedEq, enabled: Boolean) {
        val eq = fallbackEq ?: return
        runCatching {
            val range = eq.bandLevelRange
            val minMb = range[0].toInt()
            val maxMb = range[1].toInt()
            val bands = eq.numberOfBands.toInt()
            val preampOffset = if (enabled && projected.preampDb.isFinite()) projected.preampDb.coerceIn(-24.0, 0.0) else 0.0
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
            if (!enabled) {
                lastGains = DoubleArray(GraphicEqProjector.BAND_COUNT)
                lastPreamp = 0.0
            }
        }.onFailure { t ->
            DiagnosticsLog.log("EqEngine", "Fallback Equalizer apply failed: ${t.message}")
        }
    }

    private fun sanitizeGains(gains: DoubleArray): DoubleArray =
        DoubleArray(GraphicEqProjector.BAND_COUNT) { i ->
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
}
