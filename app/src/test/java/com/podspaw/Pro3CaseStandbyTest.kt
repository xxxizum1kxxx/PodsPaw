package com.podspaw

import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.SilentBatterySamples
import com.podspaw.protocol.quirks.Pro3CaseStandby
import org.junit.Assert.*
import org.junit.Test

class Pro3CaseStandbyTest {
    private val left = BatteryReading(BatteryComponent.LEFT, 100, BatteryStatus.CHARGING)
    private val right = left.copy(component = BatteryComponent.RIGHT)
    private val charging = listOf(left, right)

    @Test fun pairAndQuietTimeBoundariesMatchThePixelTraceRule() {
        for (rest in listOf(999L, 1_000L, 1_001L)) for (gap in listOf(49L, 50L, 51L, 599L, 600L, 601L)) {
            val hint = Pro3CaseStandby()
            hint.battery(charging, 0)
            assertFalse(hint.position(true, 0))
            assertFalse(hint.position(true, rest))
            assertEquals("rest=$rest gap=$gap", rest >= 1_000L && gap in 50..600, hint.position(true, rest + gap))
        }
    }

    @Test fun chargeMustStillBeRecentAtTheSecondReport() {
        for (age in listOf(29_999L, 30_000L, 30_001L)) {
            val hint = Pro3CaseStandby()
            hint.restore(charging.map { it to 0L }, 0, 7_000)
            assertFalse(hint.position(true, age - 100))
            assertEquals(age <= 30_000L, hint.position(true, age))
        }
    }

    @Test fun simultaneousPartialFramesProvideDisplayLevelsButNeverEvidenceOfChargingTogether() {
        val stash = SilentBatterySamples()
        val box = left.copy(component = BatteryComponent.CASE)
        stash.observe(listOf(left, box), 100)
        stash.observe(listOf(right, box.copy(status = BatteryStatus.DISCONNECTED)), 100)
        assertTrue(stash.samples().containsAll(listOf(left to 100L, right to 100L, box to 100L)))
        assertEquals(4, stash.samples().size)
        val hint = Pro3CaseStandby()
        hint.restore(stash.latestFrame, 100, 100)
        assertFalse(hint.position(true, 1_300))
        assertFalse(hint.position(true, 1_465))
        stash.clear()
        assertTrue(stash.samples().isEmpty() && stash.latestFrame.isEmpty())
    }

    @Test fun openingTheAppDoesNotRetimestampSilentPacketsOrAssembleTwoPartialReports() {
        val hint = Pro3CaseStandby()
        for (readings in listOf(
            charging.map { it to 0L },
            listOf(left to 39_000L, right to 39_200L),
            listOf(left to 39_000L, right.copy(historical = true) to 39_000L),
            listOf(left to 39_000L, right to 39_000L, left.copy(status = BatteryStatus.DISCONNECTED) to 39_000L),
            charging.map { it to 45_000L },
        )) {
            hint.restore(readings, 39_000, 40_000)
            assertFalse(hint.position(true, 41_300))
            assertFalse(hint.position(true, 41_465))
        }
        hint.restore(charging.map { it to 39_000L }, 39_000, 40_000)
        assertFalse(hint.position(true, 40_001))
        assertTrue(hint.position(true, 40_166))
        hint.restore(charging.map { it to 39_000L }, null, 40_000)
        assertFalse(hint.position(true, 40_001))
        assertFalse(hint.position(true, 40_166))
    }
}
