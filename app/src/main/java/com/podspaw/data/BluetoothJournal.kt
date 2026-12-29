package com.podspaw.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import java.io.File
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

/**
 * Private debug history, independent of the 200 lines exposed by Copy and Share.
 * A single drain owns disk I/O. Neither the scanner nor the UI waits for storage.
 * The newest segment is 0.log. Read 3, 2, 1, 0 to reconstruct chronological order.
 */
internal class BluetoothJournal(
    private val directory: () -> File,
    private val executor: Executor = Dispatchers.IO.asExecutor(),
    private val segmentBytes: Long = 8L * 1024 * 1024,
    private val capacity: Int = 512,
) {
    private val pending = ArrayDeque<String>()
    private var running = false
    private var erase = false
    private var retryErase = false
    private var dropped = 0L

    @Synchronized
    fun append(line: String) {
        if (pending.size == capacity) {
            pending.removeFirst()
            dropped++
        }
        pending.addLast(line.take(1024))
        schedule()
    }

    @Synchronized
    fun clear() {
        pending.clear()
        dropped = 0
        erase = true
        schedule()
    }

    private fun schedule() {
        if (running) return
        running = true
        try {
            executor.execute(::drain)
        } catch (_: RejectedExecutionException) {
            running = false
        }
    }

    private fun drain() {
        while (true) {
            val batch = synchronized(this) {
                if (!erase && pending.isEmpty()) {
                    running = false
                    return
                }
                Batch(erase || retryErase, dropped, pending.toList()).also {
                    erase = false
                    retryErase = false
                    dropped = 0
                    pending.clear()
                }
            }
            try {
                write(batch)
            } catch (_: IOException) {
                failed(batch)
            } catch (_: RuntimeException) {
                // Android can revoke access or make the app directory unavailable.
                failed(batch)
            }
        }
    }

    private data class Batch(val erase: Boolean, val dropped: Long, val lines: List<String>)

    @Synchronized
    private fun failed(batch: Batch) {
        // Retry a failed erase before accepting later records. Never loop on a full disk.
        if (!erase) dropped += batch.dropped + batch.lines.size
        if (batch.erase) retryErase = true
    }

    private fun write(batch: Batch) {
        val root = directory()
        fun segment(index: Int) = File(root, "$index.log")
        fun remove(file: File) {
            if (file.exists() && !file.delete()) throw IOException("Cannot remove journal segment")
        }
        if (batch.erase) {
            for (index in 0..3) remove(segment(index))
        }
        if (batch.lines.isEmpty()) return
        if (!root.isDirectory && !root.mkdirs() && !root.isDirectory) throw IOException("No journal directory")
        val bytes = buildString {
            if (batch.dropped != 0L) appendLine("Journal: dropped=${batch.dropped}")
            batch.lines.forEach { appendLine(it) }
        }.toByteArray(Charsets.UTF_8)
        // Even a full queue of 1024-character UTF-8 lines fits one production segment.
        val file = segment(0)
        if (file.length() + bytes.size > segmentBytes) {
            remove(segment(3))
            for (index in 2 downTo 0) {
                val previous = segment(index)
                if (previous.exists() && !previous.renameTo(segment(index + 1))) {
                    throw IOException("Cannot rotate journal segment")
                }
            }
        }
        file.appendBytes(bytes)
    }
}
