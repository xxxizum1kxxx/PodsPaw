package com.podspaw

import com.podspaw.PixelTrace.Battery
import com.podspaw.PixelTrace.Kind
import com.podspaw.PixelTrace.Link
import com.podspaw.PixelTrace.Position
import com.podspaw.data.BatteryReadingMerger
import com.podspaw.data.PodsRepository
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.ListeningMode
import com.podspaw.protocol.ReadPublication
import com.podspaw.protocol.BatteryComponent
import org.junit.Assert.*
import org.junit.Test

class PixelReplayTest {
    @Test fun firstValidReplyPublishesWithoutAudioEvenWhenAudioEventsAreMissing() {
        for (run in PixelTrace.runs) {
            val first = run.filterIsInstance<Battery>().first()
            for (events in listOf(run, run.filterNot { it is Link })) {
                val foreground = ReadPublication()
                val background = ReadPublication()
                val returning = ReadPublication()
                val publishes = mutableListOf<Long>()
                var outside = false
                assertFalse(foreground.publish(true, true))
                for (e in events) {
                    if (e is Battery && e.readings.any { it.isAvailable }) {
                        foreground.answer()
                        background.answer()
                        returning.answer()
                    }
                    if (e is Position) outside = e.left != 2 || e.right != 2
                    if (foreground.publish(true, false)) publishes += e.ms
                    if (e == first) {
                        assertTrue(returning.answered)
                        assertFalse(returning.publish(false, false))
                        assertTrue(returning.publish(true, false))
                        assertFalse(returning.publish(true, true))
                    }
                    if (background.publish(false, outside)) assertTrue(outside)
                    if (!outside && e.ms < events.filterIsInstance<Position>().first { it.right != 2 }.ms) {
                        assertFalse(background.published)
                    }
                }
                assertEquals(listOf(first.ms), publishes)
                assertTrue(background.published)
            }
        }
    }

    @Test fun controlsAndEffectsTrackActualUseEvenWithoutARouteChange() {
        val repo = PodsRepository
        val oldClock = repo.elapsedMs
        val writes = mutableListOf<ByteArray>()
        val previous = repo.onSendAacpPacket
        try {
            repo.onSendAacpPacket = { writes.add(it) }
            for (run in PixelTrace.runs) {
                repo.onDisconnected()
                repo.selectTarget("A", "Pro 3")
                repo.updateLinks { it.copy(sessionId = 42) }
                var outside = false
                var routed = false
                for (e in run) {
                    repo.elapsedMs = { e.ms }
                    when (e) {
                        is Battery -> {
                            if (!repo.state.value.aacpConnected) {
                                repo.onConnected("Pro 3", "A", AirPodsModels.AirPodsPro3, confirmedData = true,
                                    initialReadings = e.readings.map { it to e.ms })
                                assertEquals(e.box, repo.state.value.caseBattery.level)
                            } else repo.updateBatteries(e.readings)
                        }
                        is Position -> {
                            outside = e.left != 2 || e.right != 2
                            repo.updateEarDetection(EarDetectionState(e.left == 0, e.right == 0, e.left == 2, e.right == 2))
                        }
                        is Link -> when (e.kind) {
                            Kind.MUSIC -> repo.updateLinks { it.copy(music = true) }
                            Kind.CALLS -> repo.updateLinks { it.copy(calls = true) }
                            Kind.OUTPUT -> {
                                routed = true
                                repo.updateLinks { it.copy(routed = true) }
                            }
                            Kind.END -> repo.onDisconnected()
                        }
                    }
                    val state = repo.state.value
                    if (!outside) repo.setListeningMode(ListeningMode.TRANSPARENCY)
                    assertEquals(outside && routed, state.mediaAvailable)
                    assertEquals(state.mediaAvailable, repo.autoEq.state.value.airPodsConnected)
                    assertEquals(outside && state.links.music, state.acceptsControl(42))
                }
            }
            assertTrue(writes.isEmpty())
        } finally {
            repo.onSendAacpPacket = previous
            repo.elapsedMs = oldClock
            repo.onDisconnected()
        }
    }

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
