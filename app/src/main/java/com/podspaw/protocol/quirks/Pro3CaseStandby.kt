package com.podspaw.protocol.quirks

import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading

/**
 * In the Pro 3 traces the last two in-case reports arrived 114-476 ms apart after
 * a quiet interval. Inserting a bud also produces pairs, accompanied by new battery
 * reports or a position change. Only suggest temporary UI standby on an isolated
 * pair. Never publish a lid edge or alter a Bluetooth session on this evidence.
 */
internal class Pro3CaseStandby {
    private var chargedAt: Long? = null
    private var insideAt: Long? = null
    private var firstAt: Long? = null

    fun reset() {
        chargedAt = null
        insideAt = null
        firstAt = null
    }

    // A fresh open disqualifies a pending pair without erasing measured charging
    // and position history. If the radio later falls quiet, new pairs still count.
    fun cancelPair() {
        firstAt = null
    }

    /** Publishing a silent read cannot make old or separately reported charge levels simultaneous. */
    fun restore(readings: Collection<Pair<BatteryReading, Long>>, insideObservedAt: Long?, now: Long) {
        reset()
        val latest = readings.maxOfOrNull { it.second } ?: return
        if (latest !in 0..now) return
        battery(readings.mapNotNull { (reading, at) -> reading.takeIf { at == latest } }, latest)
        insideAt = insideObservedAt?.takeIf { it in 0..now }
    }

    fun battery(readings: List<BatteryReading>, now: Long) {
        firstAt = null
        val left = readings.lastOrNull { it.component == BatteryComponent.LEFT }
        val right = readings.lastOrNull { it.component == BatteryComponent.RIGHT }
        chargedAt = now.takeIf {
            left?.isAvailable == true && left.isCharging && right?.isAvailable == true && right.isCharging
        }
    }

    fun position(bothInside: Boolean, now: Long, openHint: Boolean = false): Boolean {
        if (!bothInside) {
            reset()
            return false
        }
        val previous = insideAt
        insideAt = now
        // Either report overlapping the short open hint disqualifies the whole pair.
        if (openHint) {
            cancelPair()
            return false
        }
        val battery = chargedAt
        val recentCharge = battery != null && now - battery in 1_000L..30_000L
        val paired = recentCharge && firstAt?.let { now - it in 50L..600L } == true
        firstAt = now.takeIf {
            previous != null && now - previous >= 1_000L && recentCharge
        }
        return paired
    }

    companion object {
        const val STANDBY_MS = 5_000L
    }
}
