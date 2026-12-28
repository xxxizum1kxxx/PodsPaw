package com.podspaw.protocol

/**
 * Short-lived evidence for requesting music only. It never supplies a position to
 * the repository, unlocks controls, selects an output or simulates a media gesture.
 * The scanner has already matched the advertisement to the selected paired device.
 */
internal class WearEvidence {
    private var lastSample = -1L
    private var pendingLeft = false
    private var pendingSince: Long? = null
    private var confirmedAt: Long? = null

    fun fresh(now: Long): Boolean = confirmedAt?.let { now - it in 0..MAX_AGE_MS } == true

    fun clear() {
        pendingSince = null
        confirmedAt = null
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
        if (!wasFresh && !(left && right)) {
            val since = pendingSince
            if (since == null || left != pendingLeft || sample - since > MAX_AGE_MS) {
                pendingLeft = left
                pendingSince = sample
                return false
            }
            if (sample - since < MIN_SPACING_MS) return false
        }
        pendingSince = null
        confirmedAt = sample
        return !wasFresh
    }

    private companion object {
        const val MAX_AGE_MS = 1_500L
        const val MIN_SPACING_MS = 50L
    }
}
