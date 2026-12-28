package com.podspaw.protocol

/**
 * The UI can merge the newest values per component. Evidence that both buds were charging
 * together must come from one report, even when Android delivers two frames in one millisecond.
 * The reader owns this bounded stash until publication or teardown.
 */
internal class SilentBatterySamples {
    private var lastValidCase: Pair<BatteryReading, Long>? = null
    private val components = mutableMapOf<BatteryComponent, Pair<BatteryReading, Long>>()
    var latestFrame = emptyList<Pair<BatteryReading, Long>>()
        private set

    fun observe(readings: List<BatteryReading>, time: Long) {
        latestFrame = readings.map { it to time }
        for (sample in latestFrame) {
            val reading = sample.first
            components[reading.component] = sample
            if (reading.component == BatteryComponent.CASE && reading.isAvailable) lastValidCase = sample
        }
    }

    fun samples() = buildList {
        if (components[BatteryComponent.CASE]?.first?.isAvailable == false) lastValidCase?.let(::add)
        addAll(components.values)
    }

    fun clear() {
        lastValidCase = null
        components.clear()
        latestFrame = emptyList()
    }
}
