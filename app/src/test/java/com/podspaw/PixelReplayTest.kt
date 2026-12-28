package com.podspaw

import com.podspaw.PixelTrace.Battery
import com.podspaw.PixelTrace.Kind
import com.podspaw.PixelTrace.Link
import com.podspaw.PixelTrace.Position
import com.podspaw.data.BatteryReadingMerger
import com.podspaw.data.PodsRepository
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.EarSideResolver
import com.podspaw.protocol.ListeningMode
import com.podspaw.protocol.ReadPublication
import com.podspaw.protocol.BatteryComponent
import org.junit.Assert.*
import org.junit.Test

class PixelReplayTest {
    @Test fun primaryChangesDoNotMoveTheChargingBudOrDelayRemoval() {
        val sides = EarSideResolver()
        var primaryRight = false
        val conflicts = mutableListOf<Long>()
        for (event in PixelTrace.runs.first()) {
            when (event) {
                is Link -> Unit
                is Battery -> if (primaryRight != event.primaryRight) {
                    primaryRight = event.primaryRight
                    val end = sides.deadline
                    val corrected = sides.primaryChanged(event.ms)
                    if (end != null) {
                        val position = requireNotNull(corrected)
                        assertEquals(primaryRight, position.leftInCase)
                        assertEquals(!primaryRight, position.rightInCase)
                    }
                }
                is Position -> {
                    val input = EarDetectionState(event.left == 0, event.right == 0, event.left == 2, event.right == 2)
                    val old = sides.deadline
                    val result = sides.observe(input, event.ms)
                    if (old == null && sides.deadline != null) conflicts += event.ms
                    assertEquals(listOf(input.leftInEar, input.rightInEar).count { it },
                        listOf(result.leftInEar, result.rightInEar).count { it })
                    when (event.ms) {
                        70289L, 70318L, 70409L -> assertTrue(result.rightInCase)
                        86059L, 86136L -> assertTrue(result.leftInCase)
                        else -> assertEquals(input, result)
                    }
                }
            }
        }
        assertEquals(listOf(70289L, 86059L), conflicts)
    }

    @Test fun pixelWearOnlyHandoffKeepsTheRightEarUntilThePrimaryUpdate93msLater() {
        val resolver = EarSideResolver()
        val right = EarDetectionState(rightInEar = true)
        val left = EarDetectionState(leftInEar = true)
        val both = EarDetectionState(leftInEar = true, rightInEar = true)
        assertEquals(both, resolver.observe(both, 0))
        assertEquals(right, resolver.observe(right, 6157))
        assertEquals(right, resolver.observe(left, 7200))
        assertEquals(right, resolver.primaryChanged(7293))
        assertEquals(right, resolver.observe(right, 7497))
        assertNull(resolver.deadline)
        assertEquals(right.copy(leftInCase = true), resolver.observe(right.copy(leftInCase = true), 7626))
        assertEquals(EarDetectionState(), resolver.observe(EarDetectionState(), 8000))
        assertEquals(left, resolver.observe(left, 8010))
        assertNull(resolver.deadline)
    }

    @Test fun unresolvedSwapExpiresOnceAndRealChangesStayImmediate() {
        val resolver = EarSideResolver()
        val left = EarDetectionState(rightInCase = true)
        val right = EarDetectionState(leftInCase = true)
        val both = EarDetectionState(leftInCase = true, rightInCase = true)
        assertEquals(left, resolver.observe(left, 0))
        assertEquals(left, resolver.observe(right, 20))
        assertEquals(left, resolver.observe(right, 150))
        assertNull(resolver.expire(199))
        val unknown = requireNotNull(resolver.expire(200))
        assertFalse(unknown.leftKnown || unknown.rightKnown)
        assertNull(resolver.primaryChanged(210))
        assertEquals(right, resolver.observe(right, 220))
        assertEquals(both, resolver.observe(both, 240))
        assertEquals(left, resolver.observe(left, 250))
        assertNull(resolver.deadline)
    }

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
                var button = 42L
                var previouslyUsable = false
                val expiredButtons = mutableSetOf<Long>()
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
                    if (e is Position && outside) {
                        assertEquals(e.left == 2 && state.leftBattery.isCharging, state.displayLeftBattery.isCharging)
                        assertEquals(e.right == 2 && state.rightBattery.isCharging, state.displayRightBattery.isCharging)
                    }
                    assertEquals(outside && routed, state.mediaAvailable)
                    assertEquals(state.mediaAvailable, repo.autoEq.state.value.airPodsConnected)
                    // One physical reader spans both case returns. Each new use must admit
                    // its own buttons and continue rejecting every previous activation.
                    val usable = outside && state.links.music
                    if (state.aacpConnected) assertEquals(42L, state.links.sessionId)
                    if (previouslyUsable && !usable) expiredButtons += button
                    if (!previouslyUsable && usable && expiredButtons.isNotEmpty()) {
                        button = requireNotNull(state.controlTarget).session
                    }
                    assertEquals(usable, state.acceptsControl(button))
                    assertEquals(usable, state.controlTarget != null)
                    assertTrue(expiredButtons.none(state::acceptsControl))
                    previouslyUsable = usable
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
