package com.podspaw.data

import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryComponent.CASE
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus

/** Owned by one paired device. Time is elapsed since boot, including sleep. */
internal class BatteryReadingMerger {
    enum class Source { COARSE, PRECISE, DIRECT }
    private data class Sample(
        val reading: BatteryReading,
        val time: Long,
        val source: Source,
        val fromDockedBud: Boolean = false,
    )

    // One bounded slot per component and source. Avoid rebuilding maps and filtered lists
    // for every advertisement while a case is open.
    private val samples = arrayOfNulls<Sample>(BatteryComponent.entries.size * Source.entries.size)
    private val observed = LongArray(samples.size) { Long.MIN_VALUE }
    private val retired = arrayOfNulls<Sample>(BatteryComponent.entries.size)
    private var lastCase: Sample? = null

    private fun partIndex(part: BatteryComponent) =
        if (part == BatteryComponent.HEADSET) BatteryComponent.LEFT.ordinal else part.ordinal

    private fun slot(part: BatteryComponent, source: Source) = partIndex(part) * Source.entries.size + source.ordinal

    private fun Sample.newerThan(other: Sample): Boolean =
        time > other.time || time == other.time && source > other.source

    private fun retire(key: Int) {
        val sample = samples[key] ?: return
        samples[key] = null
        if (sample.reading.component == CASE) return
        val part = partIndex(sample.reading.component)
        val previous = retired[part]
        if (previous == null || sample.newerThan(previous)) retired[part] = sample
    }

    /** Keep the original case observation time. Losing one link need not invalidate the other. */
    fun endDirect(disconnected: Boolean = false) {
        for (key in samples.indices) {
            if (disconnected || samples[key]?.source == Source.DIRECT) retire(key)
        }
    }

    fun restoreCase(level: Int, time: Long) {
        if (level in 0..100 && time >= 0 && lastCase == null) lastCase = Sample(
            BatteryReading(CASE, level, BatteryStatus.NOT_CHARGING, historical = true), time, Source.COARSE,
        )
    }

    fun record(reading: BatteryReading, source: Source, time: Long, fromDockedBud: Boolean = false) {
        val part = reading.component
        val key = slot(part, source)
        if (reading.historical || reading.fallback || time < 0 || time < observed[key]) return
        if (reading.status != BatteryStatus.DISCONNECTED && !reading.isAvailable) return
        // One bud can relay an older case value while the other measures it in the dock.
        // Reject the whole relay sample so it cannot change the badge or extend history.
        if (part == CASE && source != Source.DIRECT && !fromDockedBud && reading.isAvailable) {
            fun recentDocked(precision: Source): Boolean {
                val docked = samples[slot(CASE, precision)] ?: return false
                return docked.fromDockedBud && time - docked.time in 0..SOURCE_GRACE_MS
            }
            if (recentDocked(Source.PRECISE) || source == Source.COARSE && recentDocked(Source.COARSE)) return
        }
        observed[key] = time
        if (!reading.isAvailable) {
            retire(key)
            return
        }
        val sample = Sample(reading.copy(approximate = source == Source.COARSE), time, source, fromDockedBud)
        samples[key] = sample
        val previous = lastCase
        if (part == CASE && (previous == null || time > previous.time ||
                time == previous.time && source >= previous.source)
        ) {
            lastCase = sample
        }
    }

    private fun choose(part: BatteryComponent, now: Long): Sample? {
        fun fresh(source: Source) = samples[slot(part, source)]?.takeIf {
            now - it.time in 0 until lifetime(part)
        }
        val direct = fresh(Source.DIRECT)
        val precise = fresh(Source.PRECISE)
        if (direct != null && (precise == null || precise.time - direct.time <= SOURCE_GRACE_MS)) return direct
        return precise ?: fresh(Source.COARSE)
    }

    fun reading(part: BatteryComponent, now: Long): BatteryReading {
        val best = choose(part, now)
        if (best != null) {
            // Compare actual measurements, never the later time of a missing-value report.
            val prior = retired[partIndex(part)]
            return if (prior?.newerThan(best) == true) best.reading.copy(fallback = true) else best.reading
        }
        val old = lastCase
        if (part == CASE && old != null && now - old.time in 0 until HIDE_MS) {
            return old.reading.copy(status = BatteryStatus.NOT_CHARGING, historical = true)
        }
        return BatteryReading(part, 0, BatteryStatus.DISCONNECTED)
    }

    fun nextChange(now: Long): Long? {
        var next = lastCase?.let { it.time + HIDE_MS }?.takeIf { it > now } ?: Long.MAX_VALUE
        for (sample in samples) {
            if (sample == null) continue
            val expiry = sample.time + lifetime(sample.reading.component)
            if (expiry > now && expiry < next) next = expiry
        }
        return next.takeUnless { it == Long.MAX_VALUE }
    }

    /**
     * Without a confirmed reader a scan is the only evidence for a data connection.
     * Expire each broadcast at its own deadline, keeping the case history and timestamp
     * cursors intact. A later reader must not bring back the dropped samples.
     */
    fun expireUnconfirmedScans(now: Long): Long? {
        var next = Long.MAX_VALUE
        for (index in samples.indices) {
            val sample = samples[index] ?: continue
            if (sample.source == Source.DIRECT) continue
            val expiry = sample.time + LIVE_MS
            if (expiry <= now) retire(index) else next = minOf(next, expiry)
        }
        return next.takeUnless { it == Long.MAX_VALUE }
    }

    private fun lifetime(part: BatteryComponent) = if (part == CASE) LIVE_MS else HIDE_MS

    companion object {
        private const val SOURCE_GRACE_MS = 3_000L
        private const val LIVE_MS = 30_000L
        const val HIDE_MS = 300_000L
    }
}
