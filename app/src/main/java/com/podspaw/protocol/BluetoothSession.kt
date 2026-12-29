package com.podspaw.protocol

/** One target per service. The main thread is the sole writer. Volatile fields
 * let the music worker veto expired evidence immediately before submission. */
internal class BluetoothSession {
    @Volatile var target: String? = null
        private set
    @Volatile var generation = 0L
        private set
    @Volatile private var buttonAt: Long? = null
    val manualStartedAt: Long? get() = buttonAt
    val manual: Boolean get() = buttonAt != null

    fun manualActive(now: Long): Boolean = buttonAt?.let { freshButton(it, now) } == true

    fun acceptsButton(pressedAt: Long, now: Long): Boolean =
        pressedAt > disconnectedAt && freshButton(pressedAt, now)
    @Volatile var suppressed = false
        private set
    @Volatile var outside = false
        private set
    var reads = ProximityReads()
        private set
    private val wear = WearEvidence()
    @Volatile var audioGeneration = 0L
        private set
    private var startedOnWear = false
    private var attempts = 0
    private var startedAt: Long? = null
    private var systemMusic: Pair<String, Long>? = null
    private var watchingSystemMusic = false
    // Retained only to respect a route release if the data channel disappears first.
    private var usedWhileMusicConnected = false
    var musicReleased = false
        private set
    private var failedAt: Long? = null
    private var consumedOpen = false
    private var sawClose = false
    private var retriedHint = false
    private var lastHint: Pair<String, Long>? = null
    private var disconnectedAt = -1L

    fun begin(address: String, pressedAt: Long? = null) {
        if (target == address && pressedAt == null) return
        val pending = systemMusic?.takeIf { it.first == address }
        invalidate()
        target = address
        systemMusic = pending
        buttonAt = pressedAt
        suppressed = false
        consumedOpen = false
    }

    fun invalidate(stopAutomatic: Boolean = false) {
        generation++
        reads = ProximityReads()
        wear.clear()
        // Only an identified pair can supply the close and reopen that ends suppression.
        // A late disconnect must still retire the old generation even after idle release.
        suppressed = stopAutomatic && target != null
        sawClose = false
        buttonAt = null
        outside = false
        usedWhileMusicConnected = false
        musicReleased = false
        resetAudio()
        if (!suppressed) {
            target = null
            consumedOpen = false
        }
    }

    fun releaseIdle(ticket: Long, hasAudio: Boolean, lidOpen: Boolean): Boolean {
        if (target == null || generation != ticket || suppressed || manual || outside || hasAudio || lidOpen || reads.awaitingReply) {
            return false
        }
        invalidate()
        return true
    }

    fun canReplaceProbe(musicConfirmed: Boolean, hasAudio: Boolean): Boolean =
        musicConfirmed && !hasAudio && !manual && !suppressed && !outside

    fun current(address: String, ticket: Long): Boolean =
        !suppressed && target == address && ticket == generation

    /** Record the close without looking up a device for every scan. Leave the
     * opening unconsumed until Android can resolve the selected pair. */
    fun observeWhileSuppressed(status: BleProximityStatus): Boolean {
        if (!suppressed || target != status.address || status.delayed || !status.lidReliable ||
            (status.sampleMs ?: return false) <= disconnectedAt
        ) return false
        if (status.lidOpen) return sawClose
        return observeLid(false)
    }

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
        reads.reopen()
        return true
    }

    fun observeWear(status: BleProximityStatus, now: Long): Boolean {
        if (suppressed || target != status.address || outside ||
            (status.sampleMs ?: return false) <= disconnectedAt
        ) return false
        val began = wear.observe(status, now)
        if (began) reads.reopen()
        return began
    }

    fun hasRecentWear(now: Long): Boolean = !suppressed && wear.fresh(now)

    fun onPosition(out: Boolean, bothInside: Boolean) {
        if (out || bothInside) wear.clear()
        if (bothInside) {
            outside = false
            usedWhileMusicConnected = false
            musicReleased = false
            // Returning to the case ends the user's earlier connect attempt, including late callbacks.
            buttonAt = null
            resetAudio(keepSystemAttempt = true)
        } else if (out) {
            outside = true
            reads.reopen()
        }
    }

    fun markDisconnected(now: Long) {
        disconnectedAt = maxOf(disconnectedAt, now)
    }

    /** Retire callbacks and wear evidence from the old link. An unchanged advertisement
     * cannot grant another opening, reset a music budget or reverse a route release. */
    fun keepFailedProbe(address: String, now: Long): Boolean {
        if (suppressed || manual || outside || target != address || !reads.keepFailedBurst(now)) return false
        generation++
        wear.clear()
        systemMusic = null
        watchingSystemMusic = false
        failedAt = null
        usedWhileMusicConnected = false
        return true
    }

    fun suppressAutomatic(now: Long) {
        // A batched close/open sampled before the tap can arrive with a new callback generation.
        markDisconnected(now)
        lastHint = null
        retriedHint = false
        invalidate(stopAutomatic = true)
    }

    /** A radio restart cannot stand in for a new button press or a verified close and open. */
    fun radioStopped(now: Long) {
        if (suppressed) suppressAutomatic(now) else {
            markDisconnected(now)
            invalidate()
        }
    }

    /** Never release suppression on an empty startup list or an unsuccessful bond query. */
    fun reconcileSuppression(bonded: Collection<String>, confirmedRemoval: Boolean) {
        if (suppressed && confirmedRemoval && bonded.any { it.isNotBlank() } &&
            bonded.none { it.equals(target, ignoreCase = true) }
        ) invalidate()
    }

    /** Changing a preference is neither a new opening nor an explicit connect button. */
    fun endAutomatic() {
        if (!manual && !suppressed) invalidate()
    }

    fun isCurrentSample(ticket: Long, sample: Long): Boolean = ticket == generation && sample > disconnectedAt

    /** The scanner already checked identity. A timed-out foreground probe may have released its target. */
    fun acceptHint(address: String, ticket: Long, sample: Long, visible: Boolean, connected: Boolean): Boolean {
        if (!isCurrentSample(ticket, sample) || suppressed || !visible || connected) return false
        if (target != null && target != address) return false
        val previous = lastHint
        if (previous == null || previous.first != address || sample - previous.second > 12_000L) {
            retriedHint = false
        } else if (sample <= previous.second) {
            return false
        }
        lastHint = address to sample
        return true
    }

    /** Called after the selected device is prepared, which can advance the generation. */
    fun retryFromHint(address: String, ticket: Long, visible: Boolean, busy: Boolean): Boolean {
        if (!visible || busy || retriedHint || manual || outside || !current(address, ticket)) return false
        retriedHint = true
        return true
    }

    // Android can keep a music request pending across several failed data reads.
    // An in-flight request does not authorize audio without fresh use evidence.
    private fun waitingForMusic(now: Long): Boolean =
        systemMusic?.let { it.first == target && now - it.second in 0..SYSTEM_ATTEMPT_MS } == true

    /** Only a request initiated by Android before the app's first attempt needs an independent timer. */
    val pendingSystemDeadline: Long?
        get() = systemMusic?.takeIf {
            it.first == target && !suppressed && !musicReleased && startedAt == null
        }?.second?.plus(SYSTEM_ATTEMPT_MS)

    /** Once we defer to Android, a repeat position cannot turn an overdue timer into a connect.
     * A first use long after an unrelated, expired CONNECTING event still gets a normal attempt. */
    fun observeSystemMusic(now: Long): Long? {
        val deadline = pendingSystemDeadline ?: return null
        if (!watchingSystemMusic && now > deadline) return null
        watchingSystemMusic = true
        return deadline
    }

    fun canSubmitMusic(now: Long): Boolean =
        startedAt != null && !suppressed && !musicReleased && !waitingForMusic(now) &&
            (!manual || manualActive(now))

    private fun justFailed(now: Long): Boolean =
        failedAt?.let { now - it in 0..LID_CLOSE_TIMEOUT_MS } == true

    fun musicStartedConnecting(address: String, now: Long) {
        if (suppressed || watchingSystemMusic || target != null && target != address) return
        val old = systemMusic
        if (old?.first != address || now - old.second !in 0..SYSTEM_ATTEMPT_MS) systemMusic = address to now
    }

    /** Called only with a confirmed music profile. Past use is a veto, never a request signal. */
    fun musicConnected(now: Long, reportedOutside: Boolean = false) {
        if (suppressed || target == null) return
        musicReleased = false
        if (outside || reportedOutside || hasRecentWear(now)) usedWhileMusicConnected = true
    }

    /** Don't reclaim an established route on repeated reports of the same removal from the case. */
    fun releasedBySystem(now: Long, reportedOutside: Boolean = false) {
        if (!manualActive(now) && (usedWhileMusicConnected || outside || reportedOutside || hasRecentWear(now))) {
            musicReleased = true
        }
        usedWhileMusicConnected = false
        resetAudio()
    }

    /** Only a failed connection, never a playback disconnect, can release the reserved retry. */
    fun musicDisconnected(address: String, now: Long, wasConnecting: Boolean): Boolean {
        if (systemMusic?.first != address) return false
        val pending = waitingForMusic(now)
        if (watchingSystemMusic && (!pending || !wasConnecting)) return false
        watchingSystemMusic = false
        systemMusic = null
        if (!wasConnecting || !pending || suppressed || musicReleased) return false
        // Android can initiate a connection before either a position report or our first request.
        val start = startedAt ?: return manualActive(now) || outside || hasRecentWear(now)
        if (manual || attempts != 1 || now - start < RETRY_MS) return false
        failedAt = now
        return true
    }

    fun endReading(now: Long) {
        outside = false
        if (!manual && !hasRecentWear(now) && !waitingForMusic(now) && !justFailed(now)) resetAudio()
    }

    fun finishManual() {
        // The manual attempt can expire while the case is closed. The next removal
        // needs its own budget even if the first position report omits one earbud.
        if (manual && !outside) resetAudio(keepSystemAttempt = true)
        buttonAt = null
    }

    fun resetAudio(keepSystemAttempt: Boolean = false) {
        if (startedAt != null) audioGeneration++
        startedOnWear = false
        watchingSystemMusic = false
        if (!keepSystemAttempt) systemMusic = null
        failedAt = null
        startedAt = null
        attempts = 0
    }

    fun requestAudio(now: Long, connectedOrConnecting: Boolean, retry: Boolean = false): Boolean {
        if (suppressed || musicReleased || target == null || connectedOrConnecting ||
            watchingSystemMusic || waitingForMusic(now)
        ) return false
        if (manual && !manualActive(now)) return false
        if (!outside && !manual && !hasRecentWear(now)) return false
        val start = startedAt
        if (start == null) {
            if (retry) return false
            startedAt = now
            startedOnWear = !manual && !outside
        } else {
            // A late direct position can use the one retry that expired wear evidence
            // could not authorize. Never renew the budget for repeated position packets.
            val handoff = !retry && startedOnWear && outside && now - start >= RETRY_MS
            val afterFailure = !retry && justFailed(now)
            val scheduled = retry && now - start in RETRY_MS until AUDIO_TIMEOUT_MS
            if (attempts >= 2 || !(handoff || afterFailure || scheduled)) return false
        }
        failedAt = null
        attempts++
        return true
    }

    companion object {
        const val RETRY_MS = 4_000L
        const val AUDIO_TIMEOUT_MS = 8_000L
        const val SYSTEM_ATTEMPT_MS = 25_000L
        const val MANUAL_TIMEOUT_MS = 10_000L
        const val QUERY_TIMEOUT_MS = 1_500L

        fun freshButton(pressedAt: Long, now: Long): Boolean =
            pressedAt >= 0L && now >= pressedAt && now - pressedAt < MANUAL_TIMEOUT_MS

        fun select(candidates: Collection<String>, preferred: String?): String? {
            val valid = candidates.filter { it.isNotBlank() }
            return valid.firstOrNull { it.equals(preferred, ignoreCase = true) }
                ?: valid.firstOrNull()?.takeIf { first -> valid.all { it.equals(first, ignoreCase = true) } }
        }
    }
}

/** A reply ends the transport deadline even when its display must wait for user intent. */
internal class ReadPublication(private val startedAt: Long = 0L) {
    // A silent reader can know both buds are in the case while the UI still shows UNKNOWN.
    // The reader updates this before posting main-thread work, including music proxy callbacks.
    @Volatile var bothInside = false
        private set
    private var outside = false
    private var explicit = false
    var answered = false
        private set
    var published = false
        private set

    fun answer() { answered = true }

    /** Timer callbacks can be delayed by sleep or a busy reader. Check on first input too. */
    fun remainingMs(now: Long): Long? = if (answered) null else
        (8_000L - (now - startedAt).coerceAtLeast(0L)).coerceAtLeast(0L)

    fun requestFromButton() { explicit = true }

    fun position(out: Boolean, inside: Boolean) {
        if (!out && !inside) return
        bothInside = inside
        outside = out && !inside
    }

    fun publish(foreground: Boolean, trustedIntent: Boolean, dismissed: Boolean = false): Boolean {
        if (published || !answered) return false
        if (!foreground && !outside && (dismissed || !explicit && !trustedIntent)) return false
        published = true
        return true
    }
}
