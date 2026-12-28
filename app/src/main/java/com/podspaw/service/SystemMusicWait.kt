package com.podspaw.service

import com.podspaw.protocol.BluetoothSession
import kotlinx.coroutines.delay

/** Android started first. Only check the selected profile, with no active connect or renewed deadline. */
internal class SystemMusicWait(
    private val session: BluetoothSession,
    private val address: String,
    private val deadline: Long,
) {
    private val ticket = session.generation

    suspend fun observe(
        now: () -> Long,
        eligible: () -> Boolean,
        query: () -> Unit,
        onUnconfirmed: () -> Unit,
    ) {
        fun current() = session.current(address, ticket) && session.pendingSystemDeadline == deadline && eligible()
        val lastQuery = deadline - BluetoothSession.QUERY_TIMEOUT_MS
        val firstQuery = lastQuery - BluetoothSession.SYSTEM_ATTEMPT_MS + BluetoothSession.AUDIO_TIMEOUT_MS
        // Repair a lost CONNECTED broadcast early. Coalesce with the last check on a late wake-up.
        delay((firstQuery - now()).coerceAtLeast(0))
        if (!current()) return
        if (now() + BluetoothSession.QUERY_TIMEOUT_MS < lastQuery) query()
        delay((lastQuery - now()).coerceAtLeast(0))
        if (!current()) return
        if (now() < deadline) query()
        delay((deadline - now()).coerceAtLeast(0))
        if (current()) onUnconfirmed()
    }
}
