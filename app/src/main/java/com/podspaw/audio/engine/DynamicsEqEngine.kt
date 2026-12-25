package com.podspaw.audio.engine

import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.data.DiagnosticsLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class EqEngineMode(val key: String) {
    GLOBAL("GLOBAL"),
    SESSION("SESSION"),
}

interface EqBackend {
    fun apply(projected: GraphicEqProjector.ProjectedEq, enabled: Boolean)
    fun release()
    val backendName: String
}

/**
 * High-resolution 127-band Android [DynamicsProcessing] PostEQ + `-0.5 dB` safety limiter.
 *
 * Improvements over v0.1.0:
 * - Uses **exact geometric upper-edge cutoffs** (`upperCutoffFrequenciesHz`) required by AOSP `EqBand`.
 * - Smooth **click-free 4-step gain ramp** (~60 ms) during preset switches and A/B bypass toggles.
 * - Graceful fallback to Android legacy [Equalizer] if the OEM HAL rejects `DynamicsProcessing`.
 */
class DynamicsEqEngine(private val sessionId: Int) : EqBackend {
    private var dp: DynamicsProcessing? = null
    private var fallbackEq: Equalizer? = null
    private var useFallback = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var rampJob: Job? = null
    private var lastGains = DoubleArray(GraphicEqProjector.BAND_COUNT)
    private var lastPreamp = 0.0

    override val backendName: String
        get() = when {
            dp != null -> "DynamicsProcessing (127-band)"
            fallbackEq != null -> "Equalizer (fallback)"
            else -> "Inactive"
        }

    init {
        initBackend()
    }

    private fun initBackend() {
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
            dp = null
            useFallback = true
            runCatching {
                fallbackEq = Equalizer(0, sessionId).apply { enabled = false }
            }.onFailure { e ->
                DiagnosticsLog.log("EqEngine", "Fallback Equalizer unavailable: ${e.message}")
                fallbackEq = null
            }
        }
    }

    override fun apply(projected: GraphicEqProjector.ProjectedEq, enabled: Boolean) {
        val processor = dp
        if (!useFallback && processor != null) {
            rampJob?.cancel()
            val targetGains = if (enabled) projected.bandGainsDb else DoubleArray(projected.bandGainsDb.size)
            val targetPreamp = if (enabled) projected.preampDb else 0.0
            val startGains = lastGains.copyOf()
            val startPreamp = lastPreamp
            val cutoffs = projected.upperCutoffFrequenciesHz

            rampJob = scope.launch {
                val steps = 4
                for (step in 1..steps) {
                    val alpha = step.toDouble() / steps
                    val blendedGains = DoubleArray(targetGains.size) { i ->
                        startGains.getOrElse(i) { 0.0 } + (targetGains[i] - startGains.getOrElse(i) { 0.0 }) * alpha
                    }
                    val blendedPreamp = startPreamp + (targetPreamp - startPreamp) * alpha
                    writeDpImmediate(processor, cutoffs, blendedGains, blendedPreamp, enabled || step < steps)
                    if (step < steps) delay(15L)
                }
                lastGains = targetGains.copyOf()
                lastPreamp = targetPreamp
            }
            return
        }

        val eq = fallbackEq ?: return
        runCatching {
            val range = eq.bandLevelRange
            val minMb = range[0].toInt()
            val maxMb = range[1].toInt()
            val bands = eq.numberOfBands
            for (i in 0 until bands.toInt()) {
                val freqHz = eq.getCenterFreq(i.toShort()) / 1000.0
                val nearestIdx = projected.centerFrequenciesHz.indices.minByOrNull {
                    abs(projected.centerFrequenciesHz[it] - freqHz)
                } ?: 0
                val gainMb = (projected.bandGainsDb[nearestIdx] * 100.0).toInt().coerceIn(minMb, maxMb)
                eq.setBandLevel(i.toShort(), gainMb.toShort())
            }
            eq.enabled = enabled
        }.onFailure { t ->
            DiagnosticsLog.log("EqEngine", "Fallback Equalizer apply failed: ${t.message}")
        }
    }

    private fun writeDpImmediate(
        processor: DynamicsProcessing,
        cutoffs: FloatArray,
        gains: DoubleArray,
        preampDb: Double,
        enabled: Boolean,
    ) {
        runCatching {
            val postEq = DynamicsProcessing.Eq(true, true, cutoffs.size)
            for (i in cutoffs.indices) {
                postEq.setBand(i, DynamicsProcessing.EqBand(true, cutoffs[i], gains[i].toFloat()))
            }
            processor.setInputGainAllChannelsTo(preampDb.toFloat())
            processor.setPostEqAllChannelsTo(postEq)
            processor.enabled = enabled
        }.onFailure { t ->
            DiagnosticsLog.log("EqEngine", "DynamicsProcessing write failed: ${t.message}")
        }
    }

    override fun release() {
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
    }
}
