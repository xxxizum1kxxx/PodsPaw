package com.podspaw.service

import com.podspaw.protocol.BleProximityStatus
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.LID_CLOSE_TIMEOUT_MS

/**
 * A docked bud often precedes removal of the second one by a couple of seconds.
 * Count stable time from the direct docking report, never from a proximity guess.
 * The lid can corroborate that report but cannot establish a listener or a pause.
 */
internal class SingleEarResume(
    val owner: MediaTarget,
    private val wearingLeft: Boolean,
    private val pausedAt: Long,
) {
    private var dockedAt: Long? = null
    private var lastLid: Long? = null
    private var closedAt: Long? = null
    var task: Runnable? = null

    fun observeWear(ear: EarDetectionState, now: Long): Boolean {
        if (now - pausedAt !in 0..MAX_PAUSE_MS || !ear.sidesAssigned || ear.wornCount() != 1 ||
            ear.leftInEar != wearingLeft
        ) return false
        val docked = if (wearingLeft) ear.rightInCase else ear.leftInCase
        if (!docked) return dockedAt == null
        if (dockedAt == null) dockedAt = now
        return true
    }

    /** False revokes the attempt. Ignore a duplicate, stale or unrelated sample. */
    fun observeLid(status: BleProximityStatus, now: Long): Boolean {
        val sample = status.sampleMs ?: return true
        if (status.address != owner.address || status.delayed || !status.lidReliable ||
            sample < pausedAt || sample <= (lastLid ?: -1L) || now - sample !in 0..LID_CLOSE_TIMEOUT_MS
        ) return true
        lastLid = sample
        if (status.lidOpen) return closedAt == null
        val docked = dockedAt ?: return true
        if (sample < docked) return true
        val listenerCharging = if (wearingLeft) status.leftCharging else status.rightCharging
        if (listenerCharging) return false
        closedAt = sample
        return true
    }

    fun delayMs(now: Long): Long? {
        val docked = dockedAt ?: return null
        val close = closedAt ?: return null
        if (now - pausedAt !in 0..MAX_PAUSE_MS || now - close !in 0..LID_CLOSE_TIMEOUT_MS) return null
        return (docked + STABLE_MS - now).coerceAtLeast(0L)
    }

    private companion object {
        const val STABLE_MS = 3_000L
        const val MAX_PAUSE_MS = 15_000L
    }
}
