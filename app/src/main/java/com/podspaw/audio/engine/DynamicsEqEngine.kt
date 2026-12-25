package com.podspaw.audio.engine

import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.data.DiagnosticsLog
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
 * Android DynamicsProcessing 31-band PostEQ + safe -0.5 dB limiter backend (API 28+, native on API 31+).
 * Falls back gracefully to legacy Android Equalizer if the device OEM HAL rejects DynamicsProcessing.
 */
class DynamicsEqEngine(private val sessionId: Int) : EqBackend {
    private var dp: DynamicsProcessing? = null
    private var fallbackEq: Equalizer? = null
    private var useFallback = false

    override val backendName: String
        get() = when {
            dp != null -> "DynamicsProcessing (31-band)"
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
                false, 0, // preEq unused
                false, 0, // mbc unused
                true, GraphicEqProjector.Iso31FrequenciesHz.size, // 31-band postEq
                true, // safety limiter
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
            DiagnosticsLog.log("EqEngine", "Initialized DynamicsProcessing for session=$sessionId")
        } catch (t: Throwable) {
            DiagnosticsLog.log("EqEngine", "DynamicsProcessing unavailable (session=$sessionId): ${t.message}; using Equalizer fallback")
            dp = null
            useFallback = true
            try {
                fallbackEq = Equalizer(0, sessionId).apply { enabled = false }
            } catch (e: Throwable) {
                DiagnosticsLog.log("EqEngine", "Fallback Equalizer unavailable: ${e.message}")
                fallbackEq = null
            }
        }
    }

    override fun apply(projected: GraphicEqProjector.ProjectedEq, enabled: Boolean) {
        val processor = dp
        if (!useFallback && processor != null) {
            try {
                val postEq = DynamicsProcessing.Eq(true, true, projected.frequenciesHz.size)
                for (i in projected.frequenciesHz.indices) {
                    val cutoff = projected.frequenciesHz[i].toFloat()
                    val gain = projected.bandGainsDb[i].toFloat()
                    postEq.setBand(i, DynamicsProcessing.EqBand(true, cutoff, gain))
                }
                processor.setInputGainAllChannelsTo(projected.preampDb.toFloat())
                processor.setPostEqAllChannelsTo(postEq)
                processor.enabled = enabled
            } catch (t: Throwable) {
                DiagnosticsLog.log("EqEngine", "DynamicsProcessing apply failed: ${t.message}")
            }
            return
        }

        val eq = fallbackEq ?: return
        try {
            val range = eq.bandLevelRange
            val minMb = range[0].toInt()
            val maxMb = range[1].toInt()
            val bands = eq.numberOfBands
            for (i in 0 until bands.toInt()) {
                val freqHz = eq.getCenterFreq(i.toShort()) / 1000.0
                val nearestIdx = projected.frequenciesHz.indices.minByOrNull {
                    abs(projected.frequenciesHz[it] - freqHz)
                } ?: 0
                val gainMb = (projected.bandGainsDb[nearestIdx] * 100.0).toInt().coerceIn(minMb, maxMb)
                eq.setBandLevel(i.toShort(), gainMb.toShort())
            }
            eq.enabled = enabled
        } catch (t: Throwable) {
            DiagnosticsLog.log("EqEngine", "Fallback Equalizer apply failed: ${t.message}")
        }
    }

    override fun release() {
        try {
            dp?.enabled = false
            dp?.release()
        } catch (_: Throwable) {
        } finally {
            dp = null
        }
        try {
            fallbackEq?.enabled = false
            fallbackEq?.release()
        } catch (_: Throwable) {
        } finally {
            fallbackEq = null
        }
    }
}
