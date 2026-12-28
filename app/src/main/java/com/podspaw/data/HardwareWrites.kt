package com.podspaw.data

import com.podspaw.protocol.PacketWriteOutcome

/**
 * Edits for one reader, under the repository lock. A successful local write is
 * a fallback display value, never device confirmation. There are no retries or timers.
 */
internal class HardwareWrites {
    class Edit(val field: HardwareSetting<*>, val desired: PodsUiState) {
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

    /** A real report retires earlier optimistic values, including callbacks already queued. */
    fun reported(field: HardwareSetting<*>) {
        histories.remove(field)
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

    fun completed(): List<Edit> = histories.values.flatMap { history ->
        history.pending.filter { it.outcome != null }
    }
}
