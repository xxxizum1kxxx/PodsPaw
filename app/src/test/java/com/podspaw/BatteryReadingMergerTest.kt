package com.podspaw

import com.podspaw.data.BatteryReadingMerger
import com.podspaw.data.BatteryReadingMerger.Source.*
import com.podspaw.protocol.BatteryComponent.*
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus.*
import org.junit.Assert.*
import org.junit.Test

class BatteryReadingMergerTest {
    private val merger = BatteryReadingMerger()
    private val box = BatteryReading(CASE, 72, CHARGING)

    @Test fun independentDeadlinesAndRealSameValueRefresh() {
        merger.record(box, DIRECT, 0)
        assertTrue(merger.reading(CASE, 29999).isCharging)
        assertTrue(merger.reading(CASE, 30000).historical)
        assertFalse(merger.reading(CASE, 30000).isCharging)
        merger.record(BatteryReading(LEFT, 60, CHARGING), DIRECT, 260000)
        assertFalse(merger.reading(CASE, 300000).isAvailable)
        merger.record(box, DIRECT, 310000)
        merger.record(box, DIRECT, 320000)
        merger.record(box.copy(level = 11), DIRECT, 315000)
        assertEquals(box, merger.reading(CASE, 349999))
        assertFalse(merger.reading(CASE, 620000).isAvailable)
    }

    @Test fun directLossLeavesIndependentFreshSamplesButNeverRevivesOldOnes() {
        merger.record(box, DIRECT, 0)
        merger.record(box.copy(level = 70), COARSE, 10)
        merger.record(BatteryReading(RIGHT, 85, CHARGING), PRECISE, 10)
        merger.endDirect()
        assertEquals(70, merger.reading(CASE, 20).level)
        assertTrue(merger.reading(CASE, 20).approximate)
        assertFalse(merger.reading(RIGHT, 300010).isAvailable)
    }

    @Test fun unavailablePayloadsDoNotBecomeZeroOrFullAndValidExtremesSurvive() {
        for (level in listOf(0, 100)) {
            val live = box.copy(level = level)
            merger.record(live, DIRECT, level.toLong())
            assertEquals("$level%", merger.reading(CASE, level.toLong()).percentage)
            merger.record(live.copy(status = DISCONNECTED), DIRECT, level + 1L)
            assertTrue(merger.reading(CASE, level + 1L).historical)
            assertFalse(merger.reading(CASE, level + 1L).isCharging)
        }
    }

    @Test fun historyKeepsLatestSampleTimeEvenWhileDirectWinsThePrecisionTie() {
        merger.record(box, DIRECT, 0)
        merger.record(box.copy(level = 71), PRECISE, 2000)
        assertEquals(72, merger.reading(CASE, 2000).level)
        merger.endDirect(disconnected = true)
        val stale = merger.reading(CASE, 301999)
        assertTrue(stale.historical)
        assertEquals(71, stale.level)
        merger.record(stale, DIRECT, 301999)
        assertEquals("—", merger.reading(CASE, 302000).percentage)
    }

    @Test fun lossClearsBadgeAndCacheCannotRenew() {
        merger.record(box, DIRECT, 0)
        merger.record(box.copy(status = DISCONNECTED), DIRECT, 1000)
        assertTrue(merger.reading(CASE, 1000).historical)
        assertFalse(merger.reading(CASE, 1000).isCharging)
        merger.restoreCase(44, 220000)
        assertFalse(merger.reading(CASE, 300000).isAvailable)
    }

    @Test fun preciseUpgradesCoarseAndIndependentSourcesCanTakeOver() {
        val left = BatteryReading(LEFT, 80, NOT_CHARGING)
        merger.record(left, COARSE, 0)
        assertTrue(merger.reading(LEFT, 0).approximate)
        merger.record(left.copy(level = 86), PRECISE, 1)
        merger.record(BatteryReading(RIGHT, 0, NOT_CHARGING), DIRECT, 2)
        merger.record(left, COARSE, 5000)
        assertEquals(86, merger.reading(LEFT, 6000).level)
        assertEquals(80, merger.reading(LEFT, 300001).level)
        assertTrue(merger.reading(RIGHT, 6000).isAvailable)
        merger.record(box, DIRECT, 1)
        merger.record(box.copy(level = 67), PRECISE, 2000)
        assertEquals(72, merger.reading(CASE, 2000).level)
        merger.record(box.copy(level = 66), PRECISE, 5000)
        assertEquals(66, merger.reading(CASE, 5000).level)
    }
}
