package com.podspaw

import com.podspaw.data.BluetoothJournal
import com.podspaw.data.DiagnosticsLog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

class BluetoothJournalTest {
    @get:Rule val temp = TemporaryFolder()
    private val direct = Executor { it.run() }
    private val root get() = temp.root.resolve("history")
    private val latest get() = root.resolve("0.log")

    @After fun reset() {
        DiagnosticsLog.attachDebugJournal(null)
        DiagnosticsLog.clear()
        DiagnosticsLog.setEnabled(BuildConfig.DEBUG)
    }

    @Test fun keepsFourSegmentsAcrossWriterRestartsAndClearsOnlyItsOwnFiles() {
        fun newWriter() = BluetoothJournal({ root }, direct, segmentBytes = 6)
        val first = newWriter()
        (1..3).forEach { first.append("line$it") }
        val second = newWriter()
        (4..6).forEach { second.append("line$it") }
        assertEquals(4, root.listFiles()!!.size)
        assertEquals((3..6).map { "line$it" }, (3 downTo 0).flatMap { root.resolve("$it.log").readLines() })
        val other = root.resolve("other")
        other.writeText("untouched")
        second.clear()
        assertEquals(listOf(other), root.listFiles()!!.toList())
    }

    @Test fun burstSchedulesOneWriterAndReportsLostRecords() {
        val tasks = ArrayDeque<Runnable>()
        val journal = BluetoothJournal({ root }, Executor { tasks.addLast(it) }, capacity = 3)
        repeat(8) { journal.append("event $it") }
        assertFalse(root.exists())
        tasks.removeFirst().run()
        assertTrue(tasks.isEmpty())
        assertEquals(listOf("Journal: dropped=5", "event 5", "event 6", "event 7"), latest.readLines())
        journal.append("queued")
        journal.clear()
        journal.append("after")
        tasks.single().run()
        assertEquals(listOf("after"), latest.readLines())
    }

    @Test fun clearingDuringAWriteDoesNotResurrectOldEvents() {
        var first = true
        lateinit var journal: BluetoothJournal
        journal = BluetoothJournal({
            if (first) {
                first = false
                journal.clear()
                journal.append("new")
            }
            root
        }, direct)
        journal.append("in flight")
        assertEquals(listOf("new"), latest.readLines())
    }

    @Test fun inaccessibleStorageDoesNotSpinAndRetriesEraseBeforeTheNextWrite() {
        var available = true
        var calls = 0
        val journal = BluetoothJournal({
            calls++
            if (!available) throw IOException("unavailable")
            root
        }, direct)
        journal.append("before")
        available = false
        journal.clear()
        journal.append("missed")
        assertEquals(3, calls)
        available = true
        journal.append("recovered")
        assertEquals(listOf("Journal: dropped=1", "recovered"), latest.readLines())
    }

    @Test fun rejectedDispatchCanRecoverWithoutWritingOnTheCallingThread() {
        val tasks = ArrayDeque<Runnable>()
        var reject = true
        val journal = BluetoothJournal({ root }, Executor {
            if (reject) throw RejectedExecutionException()
            tasks.addLast(it)
        })
        journal.append("first")
        reject = false
        journal.append("next")
        assertFalse(root.exists())
        tasks.single().run()
        assertEquals(listOf("first", "next"), latest.readLines())
    }

    @Test fun debugHistoryUsesSanitizedEventsAndOutlivesTheShareBuffer() {
        DiagnosticsLog.clear()
        DiagnosticsLog.setEnabled(true)
        DiagnosticsLog.attachDebugJournal(BluetoothJournal({ root }, direct)) { 123L }
        DiagnosticsLog.log("BLE", "first AA:BB:CC:DD:EE:FF\r\nobservation")
        DiagnosticsLog.log("CRASH", "private message")
        DiagnosticsLog.log("AutoEq", "private profile")
        DiagnosticsLog.traceAacp { "private packet" }
        DiagnosticsLog.setEnabled(false)
        DiagnosticsLog.log("BLE", "private paused")
        assertEquals(1, latest.readLines().size)
        DiagnosticsLog.setEnabled(true)
        DiagnosticsLog.log("Settings", "Auto-connect → false")
        repeat(220) { DiagnosticsLog.log("Service", "event $it") }
        val saved = latest.readLines()
        assertEquals(222, saved.size)
        assertTrue(saved[1].contains("Settings: Auto-connect → false"))
        assertTrue(saved.first().startsWith("wallMs="))
        assertTrue(saved.first().contains(" bootMs=123 "))
        assertTrue(saved.first().contains("first device#1  observation"))
        assertTrue(saved.none { "AA:BB" in it || "private" in it })
        assertEquals(200, DiagnosticsLog.lines.value.size)
        assertFalse("observation" in DiagnosticsLog.dumpText())
        DiagnosticsLog.clear()
        assertFalse(latest.exists())
    }

    @Test fun sustainedMultibyteTrafficRotatesWithinTheProductionQuota() {
        val tasks = ArrayDeque<Runnable>()
        val journal = BluetoothJournal({ root }, Executor { tasks.addLast(it) })
        val payload = "测".repeat(1100)
        repeat(32) { batch ->
            repeat(512) { journal.append("$batch-$it $payload") }
            tasks.removeFirst().run()
        }
        val files = root.listFiles()!!
        assertEquals(4, files.size)
        assertTrue(files.all { it.length() <= 8L * 1024 * 1024 })
        assertTrue(latest.useLines { it.last().startsWith("31-511 ") })
    }
}
