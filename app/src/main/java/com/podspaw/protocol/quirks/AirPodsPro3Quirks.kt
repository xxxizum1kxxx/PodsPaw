package com.podspaw.protocol.quirks

import com.podspaw.protocol.AirPodsModels

/**
 * Observations inferred from Pixel and Pro 3 traces. No Android dependencies, I/O, link
 * authority or retry budget. The common policy owns the observations and dispatches all reads.
 */
internal object AirPodsPro3Quirks {
    fun appliesTo(modelId: String?) = modelId == AirPodsModels.AirPodsPro3.id

    // On the tested firmware, 14 and 10 both echoed the previous successful level of 15.
    const val MIN_CHIME_PERCENT = 15

    fun preferScan(modelId: String?, canRecognize: Boolean) = appliesTo(modelId) && canRecognize

    /** Owned by one read sequence. Repeated wear or charging must not extend the original hold. */
    class ProbeTiming {
        private var coldSince: Long? = null
        private var musicFirst = false
        var earliestMs = 0L
            private set

        fun reset() {
            coldSince = null
            musicFirst = false
            earliestMs = 0L
        }

        val waitingForLid: Boolean get() = coldSince != null

        fun observe(sample: Long, now: Long, worn: Boolean, lidKnown: Boolean, charging: Boolean) {
            if (musicFirst) return
            when {
                worn -> {
                    // A real profile connection bypasses this delay. No extra music request.
                    musicFirst = true
                    earliestMs = now + MUSIC_FIRST_MS
                }
                lidKnown -> reset()
                else -> {
                    val first = coldSince ?: sample.also { coldSince = it }
                    val delay = if (charging) BOX_PROBE_MS else REMOVAL_PROBE_MS
                    earliestMs = maxOf(earliestMs, first + delay)
                }
            }
        }
    }

    // Independent of the Android profile query timeout and the wear evidence lifetime.
    private const val MUSIC_FIRST_MS = 1_500L
    private const val BOX_PROBE_MS = 2_000L
    private const val REMOVAL_PROBE_MS = 6_000L
}
