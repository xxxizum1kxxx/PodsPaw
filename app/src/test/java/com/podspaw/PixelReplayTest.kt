package com.podspaw

import com.podspaw.PixelTrace.Battery
import com.podspaw.PixelTrace.Kind
import com.podspaw.PixelTrace.Link
import com.podspaw.PixelTrace.Position
import com.podspaw.data.BatteryReadingMerger
import com.podspaw.protocol.BatteryComponent
import org.junit.Assert.*
import org.junit.Test

class PixelReplayTest {
    @Test fun replayBatteryBeforeMusicAndThroughBothReturns() {
        var received = 0
        var missing = 0
        PixelTrace.runs.forEachIndexed { index, events ->
            val merger = BatteryReadingMerger()
            var lastCase: Int? = null
            assertTrue(events.zipWithNext().all { (a, b) -> a.ms <= b.ms })
            val music = events.filterIsInstance<Link>().first { it.kind == Kind.MUSIC }
            val output = events.filterIsInstance<Link>().first { it.kind == Kind.OUTPUT }
            assertEquals(listOf(203L, 83L)[index], music.ms - events.filterIsInstance<Battery>().first().ms)
            assertTrue(output.ms < events.filterIsInstance<Position>().first { it.right != 2 }.ms)
            for (event in events.filterIsInstance<Battery>()) {
                received++
                if (event.box == null) missing++ else lastCase = event.box
                event.readings.forEach { merger.record(it, BatteryReadingMerger.Source.DIRECT, event.ms) }
                val box = merger.reading(BatteryComponent.CASE, event.ms)
                assertEquals(lastCase, box.level)
                assertEquals(event.box == null, box.historical)
                if (box.historical) assertFalse(box.isCharging)
            }
        }
        assertEquals(31, received)
        assertEquals(7, missing)
    }
}
