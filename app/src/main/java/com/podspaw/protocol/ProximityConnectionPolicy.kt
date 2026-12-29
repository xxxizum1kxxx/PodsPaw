package com.podspaw.protocol

import com.podspaw.protocol.quirks.AirPodsPro3Quirks

/**
 * Short-lived evidence for requesting music only. It never supplies a position to
 * the repository, unlocks controls, selects an output or simulates a media gesture.
 * The scanner has already matched the advertisement to the selected paired device.
 */
internal class WearEvidence {
    private var lastSample = -1L
    private var pendingLeft = false
    private var pendingSince: Long? = null
    // Only the confirmed timestamp is visible to the final music eligibility check.
    @Volatile private var confirmedAt: Long? = null
    private var confirmedSingleLeft: Boolean? = null

    fun fresh(now: Long): Boolean = confirmedAt?.let { now - it in 0..MAX_AGE_MS } == true

    fun clear() {
        pendingSince = null
        confirmedAt = null
        confirmedSingleLeft = null
    }

    /** Returns true only on the leading edge. Further samples can renew an existing request. */
    fun observe(status: BleProximityStatus, now: Long): Boolean {
        val sample = status.sampleMs ?: return false
        if (status.delayed || sample <= 0L || sample <= lastSample || now - sample !in 0..MAX_AGE_MS) return false
        lastSample = sample
        val left = status.leftInEar && !status.leftCharging && (status.leftBattery ?: 0) in 1..100
        val right = status.rightInEar && !status.rightCharging && (status.rightBattery ?: 0) in 1..100
        if ((status.leftInEar && status.leftCharging) || (status.rightInEar && status.rightCharging) ||
            (status.lidReliable && left && right) || (!left && !right)
        ) {
            clear()
            return false
        }

        // Both live earbuds corroborate one another. A single ear needs two distinct
        // observations of that side, not two callbacks for the same scan batch.
        val wasFresh = fresh(now)
        val singleLeft = left.takeUnless { left && right }
        // A side flip starts a new pair. Keep the previous observation only until its original
        // expiry, so alternating primaries cannot renew a single-bud request indefinitely.
        val sameSide = confirmedSingleLeft == null || confirmedSingleLeft == singleLeft
        if (singleLeft != null && (!wasFresh || !sameSide || pendingSince != null)) {
            val since = pendingSince
            if (since == null || left != pendingLeft || now - since > MAX_AGE_MS) {
                pendingLeft = left
                pendingSince = sample
                return false
            }
            if (sample - since < MIN_SPACING_MS) return false
        }
        pendingSince = null
        confirmedSingleLeft = singleLeft
        confirmedAt = sample
        return !wasFresh
    }

    private companion object {
        const val MAX_AGE_MS = 1_500L
        const val MIN_SPACING_MS = 50L
    }
}

private const val QUIET_MS = 12_000L

/** One advertising history per selected pair, retained when an idle reader is released.
 * Both kinds of scan count towards continuity. Only fresh scans can supply live evidence. */
internal class ProximityBurst {
    private var address: String? = null
    private var first = -1L
    var latest = -1L
        private set
    private var hintSpent = false

    fun clear() {
        address = null
        first = -1L
        latest = -1L
        hintSpent = false
    }

    fun record(target: String, sample: Long): Boolean {
        if (sample <= 0 || target == address && sample <= latest) return false
        if (target != address || sample - latest > QUIET_MS) {
            address = target
            first = sample
            hintSpent = false
        }
        latest = sample
        return true
    }

    /** Also supports checking a candidate before it becomes the latest recorded signal. */
    fun startFor(sample: Long): Long =
        if (address == null || sample - latest > QUIET_MS) sample else first

    fun takeHint(): Boolean {
        if (hintSpent) return false
        hintSpent = true
        return true
    }
}

/**
 * One pending read per selected device. Failure alone never schedules a connection.
 * New observations can authorize up to two retries, with a short gap for Android
 * to release its previous connection. A real close discards pending evidence.
 */
internal class ProximityReads(private val burst: ProximityBurst = ProximityBurst()) {
    private var startedAt: Long? = null
    private var lastSeen: Long? = null
    private var sawOpeningOrWear = false
    private var endedAt = -1L
    private class PendingRead(val sample: Long, val openingAddress: String?)
    private var pendingRead: PendingRead? = null
    private var closed = false
    private var failures = 0
    private var notBefore = 0L
    private var timing: AirPodsPro3Quirks.ProbeTiming? = null
    private val earliestMs get() = maxOf(notBefore, timing?.earliestMs ?: 0L)

    /** The caller resolves the current pairing. An advertisement cannot authorize timing by name. */
    fun selectTiming(model: AirPodsModelSpec?) {
        val eligible = AirPodsPro3Quirks.appliesTo(model?.id)
        if (eligible == (timing != null)) return
        // A queued product-specific suggestion loses its authority with the pairing.
        if (timing != null) pendingRead = null
        timing = if (eligible) AirPodsPro3Quirks.ProbeTiming() else null
    }

    val awaitingReply: Boolean get() = startedAt != null

    fun started(now: Long) {
        timing?.reset()
        startedAt = now
        pendingRead = null
    }

    fun answered() {
        startedAt = null
        failures = 0
        notBefore = 0L
        pendingRead = null
    }

    fun ended(now: Long) {
        startedAt = null
        endedAt = now
        if (closed) return
        failures++
        notBefore = now + if (failures == 1) FIRST_GAP_MS else SECOND_GAP_MS
    }

    /** Android can release the idle classic link before or after the reader reports failure.
     * Keep the cost of that attempt exactly once, never its queued signal or old deadline. */
    fun keepFailedBurst(now: Long): Boolean {
        val seen = lastSeen ?: return false
        if (closed || now - seen !in 0..QUIET_MS) return false
        if (awaitingReply) ended(now)
        if (failures == 0) return false
        pendingRead = null
        timing?.reset()
        return true
    }

    fun close() {
        burst.clear()
        timing?.reset()
        pendingRead = null
        lastSeen = null
        sawOpeningOrWear = false
        failures = 0
        closed = true
    }

    /** A verified opening or use may happen while a socket is already serving the current session.
     * Forget only the closure. It never schedules a read, spends a retry or refreshes a sample. */
    fun reopen() {
        closed = false
    }

    fun observe(
        status: BleProximityStatus,
        now: Long,
        opening: Boolean,
        worn: Boolean,
        visible: Boolean,
    ) {
        val sample = status.sampleMs ?: return
        if (status.delayed || sample <= 0L || sample <= endedAt || sample <= (lastSeen ?: -1L) ||
            now - sample !in 0..LID_CLOSE_TIMEOUT_MS
        ) return
        if (closed && !opening && !worn) return
        if (!opening && !worn && !status.hasLiveReading) return
        if (status.lidReliable && !status.lidOpen && !worn) return
        if (!burst.record(status.address, sample)) return
        val returned = lastSeen?.let { it < burst.startFor(sample) } == true
        // Android may retain music through failed checks before the case opens.
        // Grant one fresh budget on the first reliable opening or corroborated wear
        // in this burst, even if battery-only reports arrived first. Keep notBefore.
        if (returned) sawOpeningOrWear = false
        val firstUse = !sawOpeningOrWear && (worn || status.lidReliable && status.lidOpen)
        if (firstUse) sawOpeningOrWear = true
        if (returned || firstUse && failures > 0) {
            failures = 0
            timing?.reset()
        }
        closed = false
        lastSeen = sample
        // An actual opening during a busy read can queue one follow-up. A newer
        // reliable open sample can refresh that same opportunity, never create one
        // for a reader already started by the open or for a wear-only observation.
        val start = startedAt
        val reliableOpen = status.lidReliable && status.lidOpen
        if (start != null) {
            if (sample <= start) return
            if (!opening && !worn) {
                val queued = pendingRead ?: return
                if (reliableOpen && queued.openingAddress == status.address &&
                    sample - queued.sample <= LID_CLOSE_TIMEOUT_MS
                ) pendingRead = PendingRead(sample, status.address)
                return
            }
        }
        val uncertain = !status.lidReliable
        // The raw lid bit on a report from an out-of-case transmitter is not
        // an open event. Live battery can still justify a silent, deferred read.
        val charging = status.leftCharging && status.rightCharging
        val probe = uncertain && (visible || timing?.waitingForLid == true || failures == 0 && charging)
        if (!(opening || worn || reliableOpen || probe ||
                (visible && (failures > 0 || returned)))
        ) return
        pendingRead = PendingRead(sample, status.address.takeIf { start != null && opening && reliableOpen })
        if (start == null && failures == 0) {
            timing?.observe(sample, now, worn, status.lidReliable, charging)
        }
    }

    fun hasRecentSignal(now: Long): Boolean = lastSeen?.let { now - it in 0..LID_CLOSE_TIMEOUT_MS } == true

    /** A screen return or a repeated profile lookup must respect the current burst.
     * With no further advertisements, allow a later visit to check the device again. */
    fun allowsRefresh(now: Long): Boolean {
        if (closed || awaitingReply || now < earliestMs) return false
        return failures <= MAX_RETRIES || now - maxOf(endedAt, burst.latest) > QUIET_MS
    }

    /** A queue delay cannot create a quiet interval. After exhausting a burst require
     * a new burst sampled more than 12 seconds after the failure. Never reset live retries here. */
    fun allowsHint(sample: Long, now: Long): Boolean =
        !closed && !awaitingReply && sample > 0L && sample > endedAt && now - sample in 0..BATTERY_HINT_MS &&
            now >= earliestMs && (failures <= MAX_RETRIES || burst.startFor(sample) - endedAt > QUIET_MS)

    /** Recheck at dispatch. A queued task is not evidence that the case is still open. */
    fun delayMs(now: Long): Long? {
        val sample = pendingRead?.sample ?: return null
        if (closed || awaitingReply || failures > MAX_RETRIES || now - sample !in 0..LID_CLOSE_TIMEOUT_MS) return null
        return (earliestMs - now).coerceAtLeast(0L)
    }

    fun consume(now: Long): Boolean {
        if (delayMs(now) != 0L) return false
        pendingRead = null
        return true
    }

    private companion object {
        const val MAX_RETRIES = 2
        const val FIRST_GAP_MS = 750L
        const val SECOND_GAP_MS = 2_500L
    }
}
