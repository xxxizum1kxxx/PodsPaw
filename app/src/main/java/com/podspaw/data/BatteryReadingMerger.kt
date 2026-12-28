package com.podspaw.data

import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryComponent.CASE
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus

/** Owned by one paired device. Time is elapsed since boot, including sleep. */
internal class BatteryReadingMerger {
    enum class Source { COARSE, PRECISE, DIRECT }
    private data class Sample(val reading: BatteryReading, val time: Long, val source: Source)

    private val samples = mutableMapOf<Pair<BatteryComponent, Source>, Sample>()
    private val observed = mutableMapOf<Pair<BatteryComponent, Source>, Long>()
    private var lastCase: Sample? = null

    /** Keep the original case observation time. Losing one link need not invalidate the other. */
    fun endDirect(disconnected: Boolean = false) {
        if (disconnected) {
            samples.clear()
        } else {
            samples.keys.removeAll { it.second == Source.DIRECT }
        }
    }

    fun restoreCase(level: Int, time: Long) {
        if (lastCase == null) lastCase = Sample(
            BatteryReading(CASE, level, BatteryStatus.NOT_CHARGING, historical = true), time, Source.COARSE,
        )
    }

    fun record(reading: BatteryReading, source: Source, time: Long) {
        val part = if (reading.component == BatteryComponent.HEADSET) BatteryComponent.LEFT else reading.component
        val key = part to source
        if (time < (observed[key] ?: Long.MIN_VALUE)) return
        observed[key] = time
        if (!reading.isAvailable) {
            samples.remove(key)
            return
        }
        val sample = Sample(reading.copy(approximate = source == Source.COARSE), time, source)
        samples[key] = sample
        if (part == CASE && time >= (lastCase?.time ?: Long.MIN_VALUE)) {
            lastCase = choose(CASE, time) ?: sample
        }
    }

    private fun choose(part: BatteryComponent, now: Long): Sample? {
        val candidates = samples.filterKeys { it.first == part }.values
        val fresh = candidates.filter { now - it.time < lifetime(part) }
        val pool = fresh.ifEmpty { return null }
        val precise = pool.filter { it.source != Source.COARSE }
        val valid = precise.ifEmpty { pool }
        val newest = valid.maxByOrNull { it.time } ?: return null
        return valid.filter { newest.time - it.time <= 3_000 }.maxBy { it.source }
    }

    fun reading(part: BatteryComponent, now: Long): BatteryReading {
        val best = choose(part, now)
        if (best != null) {
            if (part == CASE) lastCase = best
            return best.reading
        }
        val old = lastCase
        if (part == CASE && old != null && now - old.time < HIDE_MS) {
            return old.reading.copy(status = BatteryStatus.NOT_CHARGING, historical = true)
        }
        return BatteryReading(part, 0, BatteryStatus.DISCONNECTED)
    }

    fun nextChange(now: Long): Long? =
        (samples.values.map { it.time + lifetime(it.reading.component) } +
            listOfNotNull(lastCase?.let { it.time + HIDE_MS })).filter { it > now }.minOrNull()

    private fun lifetime(part: BatteryComponent) = if (part == CASE) 30_000L else HIDE_MS

    companion object { const val HIDE_MS = 300_000L }
}
