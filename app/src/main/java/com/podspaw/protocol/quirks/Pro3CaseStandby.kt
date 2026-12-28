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

    fun battery(readings: List<BatteryReading>, now: Long) {
        firstAt = null
        val left = readings.any { it.component == BatteryComponent.LEFT && it.isCharging }
        val right = readings.any { it.component == BatteryComponent.RIGHT && it.isCharging }
        chargedAt = now.takeIf { left && right }
    }

    fun position(bothInside: Boolean, now: Long): Boolean {
        if (!bothInside) {
            reset()
            return false
        }
        val previous = insideAt
        val battery = chargedAt
        val paired = firstAt?.let { now - it in 50L..600L } == true
        firstAt = now.takeIf {
            previous != null && now - previous >= 1_000L &&
                battery != null && now - battery in 1_000L..30_000L
        }
        insideAt = now
        return paired
    }

    companion object {
        const val STANDBY_MS = 5_000L
    }
}
