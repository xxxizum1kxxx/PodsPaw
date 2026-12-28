package com.podspaw.data

import com.podspaw.protocol.PacketWriteOutcome

/**
 * Edits for one reader, under the repository lock. A successful local write is
 * a fallback display value, never device confirmation. There are no retries or timers.
 */
internal class HardwareWrites {
    class Edit(val field: HardwareSetting<*>, val desired: PodsUiState) {
        // Only the writer's final permission check can set this, under the repository lock.
        var started = false
        // The queue may be drained while the caller holds the repository lock.
        @Volatile var outcome: PacketWriteOutcome? = null
    }

    private class History(var fallback: PodsUiState) {
        var flushed = false
        val pending = mutableListOf<Edit>()
    }

    class Resolution(val state: PodsUiState, val flushed: Boolean)

    private val histories = mutableMapOf<HardwareSetting<*>, History>()

    fun begin(field: HardwareSetting<*>, before: PodsUiState, desired: PodsUiState): Edit {
        val edit = Edit(field, desired)
        histories.getOrPut(field) { History(before) }.pending.add(edit)
        return edit
    }

    /** A reply cannot acknowledge a packet that is still waiting in the sender's queue. */
    fun reported(field: HardwareSetting<*>, received: PodsUiState): PodsUiState {
        val history = histories[field] ?: return received
        val pending = history.pending
        val sent = pending.indexOfLast {
            it.started || it.outcome == PacketWriteOutcome.WRITTEN || it.outcome == PacketWriteOutcome.UNCERTAIN
        }
        if (sent >= 0) {
            // A matching report may beat a flush callback. Keep that callback for local effects
            // such as updating the Android alias, but never let it undo a different report.
            val keep = !field.changed(pending[sent].desired, received)
            pending.subList(0, if (keep) sent else sent + 1).clear()
        }
        if (pending.isEmpty()) {
            histories.remove(field)
            return received
        }
        history.flushed = history.flushed && !field.changed(history.fallback, received)
        history.fallback = received
        return field.restore(pending.last().desired, received)
    }

    /** Callbacks can run out of order on the dispatcher, although socket writes are FIFO. */
    fun resolve(edit: Edit): Resolution? {
        val result = edit.outcome ?: return null
        val history = histories[edit.field] ?: return null
        val pending = history.pending
        val index = pending.indexOf(edit)
        if (index < 0) return null
        val newest = index == pending.lastIndex
        if (result == PacketWriteOutcome.NOT_SENT) {
            pending.removeAt(index)
        } else {
            history.fallback = edit.desired
            history.flushed = result == PacketWriteOutcome.WRITTEN
            pending.subList(0, index + 1).clear()
        }
        if (pending.isEmpty()) histories.remove(edit.field)
        if (!newest) return null
        return Resolution(pending.lastOrNull()?.desired ?: history.fallback, pending.isEmpty() && history.flushed)
    }

    fun retire(): List<Edit> = histories.values.flatMap { history ->
        history.pending.filter { edit ->
            // A waiting channel receiver may already own the packet without having run the
            // final check. It cannot pass that check once this reader is retired.
            if (!edit.started && edit.outcome == null) edit.outcome = PacketWriteOutcome.NOT_SENT
            edit.outcome != null
        }
    }
}
