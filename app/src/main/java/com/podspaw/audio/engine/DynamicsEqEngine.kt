package com.podspaw.audio.engine

import android.media.AudioManager
import android.media.AudioTrack
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.util.Log
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.audio.eq.LegacyEqLayout
import com.podspaw.data.DiagnosticsLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class EqEngineMode(val key: String) {
    GLOBAL("GLOBAL"),
    SESSION("SESSION"),
}

enum class EqBackendHealth {
    ACTIVE_DYNAMICS,
    DEGRADED_LEGACY_FALLBACK,
    FAILED,
    RELEASED,
}

interface EqBackend {
    fun apply(projected: GraphicEqProjector.ProjectedEq, enabled: Boolean)

    /**
     * Applies EQ or, when [enabled] is false and [bypassLoudnessMatchDb] is non-null,
     * holds flat PostEQ bands with estimated attenuation for a temporary comparison.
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
        get() = EqBackendHealth.ACTIVE_DYNAMICS

    val failureReason: String?
        get() = null

    val activeBandCount: Int
        get() = GraphicEqProjector.BAND_COUNT

    val sampleRateHz: Int get() = 48000

    val supportsSmartHeadroom: Boolean get() = false

    /** The same negotiated grid is used by the writer, comparison and controller readouts. */
    fun projectionFor(source: GraphicEqProjector.ProjectedEq): GraphicEqProjector.ProjectedEq =
        GraphicEqProjector.resampleToBandCount(
            source,
            activeBandCount,
            sampleRateHz,
            smartHeadroom = source.smartHeadroom && health == EqBackendHealth.ACTIVE_DYNAMICS && supportsSmartHeadroom,
        )

    fun setOnHealthChanged(listener: (() -> Unit)?) {}
}

/**
 * Android [DynamicsProcessing] PostEQ with negotiated band count and a limiter.
 * Normal changes use a short gain ramp. Calls and output changes bypass the ramp.
 * A legacy [Equalizer] can take over if the HAL rejects the processor or a write.
 * Neither the limiter configuration nor the nominal band gains certify actual output peaks.
 */
class DynamicsEqEngine(private val sessionId: Int) : EqBackend {
    private val effectLock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var released = false
    private var dp: DynamicsProcessing? = null
    private var fallbackEq: Equalizer? = null
    private var legacyLayout: LegacyEqLayout? = null
    private var useFallback = false
    private var rampJob: Job? = null
    override val sampleRateHz: Int = resolveNativeSampleRate()
    private var limiterVerified = false
    private var hasControl = true
    override val supportsSmartHeadroom: Boolean
        get() = synchronized(effectLock) { hasControl && dp != null && limiterVerified }

    override fun projectionFor(source: GraphicEqProjector.ProjectedEq): GraphicEqProjector.ProjectedEq =
        synchronized(effectLock) { legacyLayout?.project(source) ?: super.projectionFor(source) }

    private var activeBandCountField: Int = GraphicEqProjector.BAND_COUNT
    override val activeBandCount: Int
        get() = synchronized(effectLock) {
            if (dp != null) activeBandCountField else legacyLayout?.count ?: 0
        }
    private var lastGains = DoubleArray(activeBandCountField)
    private var lastPreamp = 0.0
    private var currentEnabled = false
    private var forceWrite = false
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
        !hasControl -> EqBackendHealth.FAILED
        dp != null -> EqBackendHealth.ACTIVE_DYNAMICS
        fallbackEq != null -> EqBackendHealth.DEGRADED_LEGACY_FALLBACK
        else -> EqBackendHealth.FAILED
    }

    override val backendName: String
        get() = synchronized(effectLock) {
            when (computeHealthLocked()) {
                EqBackendHealth.RELEASED -> "Released"
                EqBackendHealth.ACTIVE_DYNAMICS -> "DynamicsProcessing ($activeBandCountField-band)"
                EqBackendHealth.DEGRADED_LEGACY_FALLBACK -> "Equalizer (fallback)"
                EqBackendHealth.FAILED -> "Failed"
            }
        }

    init {
        initBackend()
    }

    private fun resolveNativeSampleRate(): Int = runCatching {
        AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC)
    }.getOrNull()?.takeIf { it >= 41000 } ?: 48000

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
                    processor.enabled = false
                    check(!processor.enabled && processor.channelCount == 2) { "Cannot probe disabled stereo effect" }
                    val cutoffs = GraphicEqProjector.upperCutoffFrequencies(count, sampleRateHz)
                    val limiter = DynamicsProcessing.Limiter(
                        true, true, 0,
                        1f, 60f, 10f,
                        -0.5f, 0f,
                    )
                    processor.setLimiterAllChannelsTo(limiter)
                    val hasLimiter = runCatching {
                        (0..1).all { channel ->
                            val read = processor.getLimiterByChannelIndex(channel)
                            read.isEnabled && read.ratio >= 9.9f && read.threshold <= -0.49f && read.postGain <= 0f
                        }
                    }.getOrDefault(false)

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

                    for (channel in 0..1) {
                        val first = processor.getPostEqBandByChannelIndex(channel, 0)
                        val last = processor.getPostEqBandByChannelIndex(channel, count - 1)
                        check(
                            abs(processor.getInputGainByChannelIndex(channel) + 1.5f) < 0.1f &&
                                first.isEnabled && last.isEnabled &&
                                abs(first.gain - 1.5f) < 0.1f && abs(last.gain + 1.5f) < 0.1f &&
                                abs(first.cutoffFrequency - cutoffs.first()) < 1f &&
                                abs(last.cutoffFrequency - cutoffs.last()) < 1f
                        ) { "Stereo readback mismatch for $count bands on channel $channel" }
                    }

                    // Reset probe to flat while remaining disabled until apply() turns it on.
                    val flatEq = DynamicsProcessing.Eq(true, true, count)
                    for (i in 0 until count) {
                        flatEq.setBand(i, DynamicsProcessing.EqBand(true, cutoffs[i], 0f))
                    }
                    processor.setInputGainAllChannelsTo(0f)
                    processor.setPostEqAllChannelsTo(flatEq)
                    processor.enabled = false

                    processor.setControlStatusListener { _, granted ->
                        val changed = synchronized(effectLock) {
                            if (released || dp !== processor || hasControl == granted) return@synchronized false
                            hasControl = granted
                            rampJob?.cancel()
                            rampJob = null
                            // The other controller may have changed every band during preemption.
                            lastFailureReason = if (granted) null else "Control preempted by another audio effect"
                            forceWrite = true
                            true
                        }
                        if (changed) onHealthChangedListener?.invoke()
                    }

                    dp = processor
                    limiterVerified = hasLimiter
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
                    runCatching { candidateDp?.enabled = false }
                    runCatching { candidateDp?.release() }
                }
            }
            Log.w("PodsPawEQ", "All DynamicsProcessing candidates failed (session=$sessionId): $lastError; using Equalizer fallback")
            DiagnosticsLog.log("EqEngine", "DynamicsProcessing unavailable (session=$sessionId): $lastError; using Equalizer fallback")
            switchToFallbackLocked(lastError)
        }
    }

    private fun switchToFallbackLocked(dpError: String? = null) {
        runCatching { dp?.enabled = false }
        runCatching { dp?.release() }
        dp = null
        useFallback = true
        if (released || fallbackEq != null) return
        runCatching {
            val eq = Equalizer(0, sessionId)
            fallbackEq = eq
            eq.enabled = false
            val range = eq.bandLevelRange
            legacyLayout = LegacyEqLayout(
                DoubleArray(eq.numberOfBands.toInt()) { eq.getCenterFreq(it.toShort()) / 1000.0 },
                range[0].toInt(),
                range[1].toInt(),
            )
            lastFailureReason = null
        }.onFailure { e ->
            DiagnosticsLog.log("EqEngine", "Fallback Equalizer unavailable: ${e.message}")
            runCatching { fallbackEq?.release() }
            fallbackEq = null
            legacyLayout = null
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
        val resampled = projectionFor(projected)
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
            if (released || !hasControl) return
            rampJob?.cancel()
            rampJob = null
            needsFallback = useFallback || dp == null
            if (!needsFallback) {
                val maxDelta = maxDeltaDb(lastGains, targetGains)
                if (!forceWrite && targetDpEnabled == currentEnabled && maxDelta == 0.0 && abs(lastPreamp - targetPreamp) < 1e-6) {
                    return
                }
                val cutoffs = if (halCutoffs.size == targetGains.size) halCutoffs else resampled.upperCutoffFrequenciesHz
                if (forceWrite || (targetDpEnabled == currentEnabled && maxDelta <= 2.5 && abs(lastPreamp - targetPreamp) <= 2.5)) {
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
                        if (released || !isActive) return@launch
                        val t = step.toDouble() / steps
                        val alpha = t * t * (3.0 - 2.0 * t)
                        val blendedGains = DoubleArray(targetGains.size) { i ->
                            val s = startGains.getOrElse(i) { 0.0 }
                            s + (targetGains[i] - s) * alpha
                        }
                        val blendedPreamp = startPreamp + (targetPreamp - startPreamp) * alpha
                        val writeOk = synchronized(effectLock) {
                            // A newer off or call write may have cancelled this job while it waited for the lock.
                            if (released || !isActive) return@launch
                            writeDpLocked(cutoffs, blendedGains, blendedPreamp, targetDpEnabled || step < steps, logApply = step == steps)
                        }
                        if (!writeOk) {
                            synchronized(effectLock) {
                                if (released || !isActive) return@launch
                                applyFallbackLocked(projected, enabled)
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
            if (released || !hasControl) return
            val beforeHealth = computeHealthLocked()
            rampJob?.cancel()
            rampJob = null
            val resampled = projectionFor(projected)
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
            // Tighten headroom before a boost and relax it only after writing smaller gains.
            if (forceWrite || !enabled) processor.enabled = false
            if (safePreamp <= lastPreamp || forceWrite) processor.setInputGainAllChannelsTo(safePreamp)
            processor.setPostEqAllChannelsTo(postEq)
            if (safePreamp > lastPreamp && !forceWrite) processor.setInputGainAllChannelsTo(safePreamp)
            processor.enabled = enabled
            check(processor.enabled == enabled) { "DynamicsProcessing rejected the requested state" }
            forceWrite = false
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
            val layout = checkNotNull(legacyLayout)
            if (!enabled) eq.enabled = false
            val levels = if (enabled) layout.levelsMb(projected) else ShortArray(layout.count)
            levels.forEachIndexed { i, mb -> eq.setBandLevel(i.toShort(), mb) }
            if (enabled) {
                check(levels.indices.all { eq.getBandLevel(it.toShort()) == levels[it] }) {
                    "Legacy EQ did not accept the requested levels"
                }
                eq.enabled = true
            }
            check(eq.enabled == enabled) { "Legacy EQ rejected the requested state" }
            currentEnabled = enabled
            lastFailureReason = null
            if (!enabled) {
                lastGains = DoubleArray(activeBandCountField)
                lastPreamp = 0.0
            }
        }.onFailure { t ->
            DiagnosticsLog.log("EqEngine", "Fallback Equalizer apply failed: ${t.message}")
            runCatching { eq.enabled = false }
            runCatching { eq.release() }
            legacyLayout = null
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
            runCatching { dp?.enabled = false }
            runCatching { dp?.release() }
            dp = null
            runCatching { fallbackEq?.enabled = false }
            runCatching { fallbackEq?.release() }
            legacyLayout = null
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
