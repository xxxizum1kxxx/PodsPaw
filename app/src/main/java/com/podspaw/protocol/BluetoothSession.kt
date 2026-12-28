package com.podspaw.protocol

/** One target per service. Mutated only on the service main thread. */
internal class BluetoothSession {
    var target: String? = null
        private set
    @Volatile var generation = 0L
        private set
    var manual = false
        private set
    var suppressed = false
        private set
    var outside = false
        private set
    private var attempts = 0
    private var startedAt: Long? = null
    private var consumedOpen = false
    private var sawClose = false
    private var retriedHint = false

    fun begin(address: String, user: Boolean = false) {
        if (target == address && !user) return
        invalidate()
        target = address
        manual = user
        suppressed = false
        consumedOpen = false
    }

    fun invalidate(stopAutomatic: Boolean = false) {
        generation++
        retriedHint = false
        suppressed = stopAutomatic
        if (stopAutomatic) sawClose = false
        manual = false
        outside = false
        resetAudio()
        if (!stopAutomatic) {
            target = null
            consumedOpen = false
            sawClose = false
        }
    }

    fun releaseIdle(ticket: Long, hasAudio: Boolean, lidOpen: Boolean): Boolean {
        if (target == null || generation != ticket || suppressed || manual || outside || hasAudio || lidOpen) {
            return false
        }
        invalidate()
        return true
    }

    fun canReplaceProbe(musicConfirmed: Boolean, hasAudio: Boolean): Boolean =
        musicConfirmed && !hasAudio && !manual && !suppressed && !outside

    fun current(address: String, ticket: Long): Boolean =
        !suppressed && target == address && ticket == generation

    /** A timeout is not a close edge. Repeated advertisements never re-arm requests. */
    fun observeLid(isOpen: Boolean): Boolean {
        if (!isOpen) {
            sawClose = true
            consumedOpen = false
            return false
        }
        if (suppressed && sawClose) {
            generation++
            suppressed = false
        }
        sawClose = false
        if (consumedOpen || suppressed) return false
        consumedOpen = true
        return true
    }

    fun onPosition(out: Boolean, bothInside: Boolean) {
        if (bothInside) {
            outside = false
            if (!manual) resetAudio()
        } else if (out) {
            outside = true
        }
    }

    /** One extra silent read after an unanswered attempt, never start a session from old data. */
    fun retryFromHint(address: String, ticket: Long, visible: Boolean, busy: Boolean): Boolean {
        if (!visible || busy || retriedHint || manual || outside || !current(address, ticket)) return false
        retriedHint = true
        return true
    }

    fun endReading() {
        outside = false
        if (!manual) resetAudio()
    }

    fun finishManual() { manual = false }

    fun resetAudio() {
        startedAt = null
        attempts = 0
    }

    fun requestAudio(now: Long, connectedOrConnecting: Boolean, retry: Boolean = false): Boolean {
        if (suppressed || target == null || (!outside && !manual) || connectedOrConnecting) return false
        val start = startedAt
        if (start != null && (!retry || now - start !in RETRY_MS until AUDIO_TIMEOUT_MS || attempts >= 2)) {
            return false
        }
        if (start == null) startedAt = now
        attempts++
        return true
    }

    companion object {
        const val RETRY_MS = 4_000L
        const val AUDIO_TIMEOUT_MS = 8_000L
        const val MANUAL_TIMEOUT_MS = 10_000L
        const val QUERY_TIMEOUT_MS = 1_500L

        fun select(candidates: Collection<String>, preferred: String?): String? =
            candidates.firstOrNull { it.equals(preferred, ignoreCase = true) } ?: candidates.distinct().singleOrNull()
    }
}

/** A reply ends the transport deadline even when its display must wait for user intent. */
internal class ReadPublication {
    var answered = false
        private set
    var published = false
        private set

    fun answer() { answered = true }

    fun publish(foreground: Boolean, trustedIntent: Boolean): Boolean {
        if (published || !answered || !(foreground || trustedIntent)) return false
        published = true
        return true
    }
}
