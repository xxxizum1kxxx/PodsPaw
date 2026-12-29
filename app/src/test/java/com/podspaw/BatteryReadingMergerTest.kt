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

    @Test fun relayCannotOverrideADockedReadingInEitherDirectionOrRefreshItsHistory() {
        for ((level, relayed) in listOf(61 to 60, 50 to 51)) {
            val history = BatteryReadingMerger()
            val docked = box.copy(level = level)
            history.record(docked, PRECISE, 100, fromDockedBud = true)
            val other = box.copy(level = relayed, status = NOT_CHARGING)
            history.record(other, PRECISE, 100)
            history.record(other, PRECISE, 1_490)
            history.record(other, COARSE, 3_100)
            assertEquals(docked, history.reading(CASE, 3_100))
            assertEquals(30_100L, history.nextChange(3_100))
            assertTrue(history.reading(CASE, 30_099).isCharging)
            val old = history.reading(CASE, 30_100)
            assertEquals(level, old.level)
            assertTrue(old.historical)
            assertFalse(old.isCharging)
            assertFalse(history.reading(CASE, 300_100).isAvailable)
        }
    }

    @Test fun newerDockedAndDirectValuesStillWinAndRelayCanTakeOverAfterTheGracePeriod() {
        merger.record(box, PRECISE, 100, fromDockedBud = true)
        val updated = box.copy(level = 73, status = NOT_CHARGING)
        merger.record(updated, PRECISE, 200, fromDockedBud = true)
        assertEquals(updated, merger.reading(CASE, 200))
        merger.record(box, DIRECT, 250)
        assertEquals(box, merger.reading(CASE, 250))
        merger.endDirect()
        merger.record(box, PRECISE, 3_200)
        assertEquals(updated, merger.reading(CASE, 3_200))
        merger.record(box, PRECISE, 3_201)
        assertEquals(box, merger.reading(CASE, 3_201))
    }

    @Test fun approximateDockedReportProtectsOnlyAgainstApproximateRelays() {
        merger.record(box.copy(level = 70), COARSE, 100, fromDockedBud = true)
        merger.record(box.copy(level = 60), COARSE, 101)
        val approximate = merger.reading(CASE, 101)
        assertTrue(approximate.approximate)
        assertEquals(70, approximate.level)
        merger.record(box, PRECISE, 102)
        assertEquals(box, merger.reading(CASE, 102))
    }

    @Test fun sameMillisecondPrecisionDoesNotDependOnArrivalOrderOrExpiry() {
        for (order in listOf(listOf(DIRECT, PRECISE, COARSE), listOf(COARSE, PRECISE, DIRECT))) {
            val history = BatteryReadingMerger()
            for (source in order) {
                history.record(box.copy(level = if (source == DIRECT) 72 else 70), source, 100)
            }
            assertEquals(box, history.reading(CASE, 100))
            history.endDirect(disconnected = true)
            val old = history.reading(CASE, 300_099)
            assertTrue(old.historical)
            assertFalse(old.approximate || old.isCharging)
            assertEquals(72, old.level)
            assertFalse(history.reading(CASE, 300_100).isAvailable)
        }
    }

    @Test fun invalidPercentagesDoNotEraseValuesOrAdvanceTheSourceClock() {
        merger.record(box, DIRECT, 100)
        assertFalse(merger.reading(CASE, 99).isAvailable)
        merger.record(box.copy(level = 255), DIRECT, 200)
        assertEquals(box, merger.reading(CASE, 200))
        merger.record(box.copy(level = 0), DIRECT, 150)
        assertEquals(0, merger.reading(CASE, 200).level)
        assertTrue(merger.reading(CASE, 30_150).historical)
        assertFalse(merger.reading(CASE, 300_150).isAvailable)
    }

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

    @Test fun withdrawalUsesTheOriginalSampleTimeAndKeepsLeftAndHeadsetOnOneTimeline() {
        val left = BatteryReading(LEFT, 20, NOT_CHARGING)
        val headset = BatteryReading(HEADSET, 10, NOT_CHARGING)
        merger.record(left, COARSE, 100)
        merger.record(headset, DIRECT, 100)
        merger.record(headset.copy(status = DISCONNECTED), DIRECT, 110)
        val older = merger.reading(LEFT, 110)
        assertTrue(older.fallback && older.isAvailable)
        merger.record(older, DIRECT, 111)
        merger.record(left.copy(component = RIGHT), COARSE, 100)
        assertFalse(merger.reading(RIGHT, 111).fallback)
        merger.record(left.copy(level = 30), COARSE, 105)
        assertFalse(merger.reading(HEADSET, 111).fallback)
        assertEquals(30, merger.reading(HEADSET, 111).level)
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
