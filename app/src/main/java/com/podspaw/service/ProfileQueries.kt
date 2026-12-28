package com.podspaw.service

import android.bluetooth.BluetoothProfile
import com.podspaw.protocol.BluetoothSession

/** Main-thread ownership of short, passive system profile lookups. Never holds a proxy or device. */
internal class ProfileQueries {
    class Request(
        val profile: Int,
        val address: String?,
        private val ticket: Long,
        private val started: Long,
    ) {
        fun valid(session: BluetoothSession, now: Long): Boolean =
            session.generation == ticket && session.target == address && !session.suppressed &&
                now - started in 0 until BluetoothSession.QUERY_TIMEOUT_MS
    }

    private val pending = mutableMapOf<Int, Request>()

    fun start(profile: Int, session: BluetoothSession, now: Long): Request? {
        if (session.suppressed || pending[profile]?.valid(session, now) == true) return null
        return Request(profile, session.target, session.generation, now).also { pending[profile] = it }
    }

    fun take(request: Request, profile: Int, session: BluetoothSession, now: Long): Boolean =
        pending.remove(request.profile, request) && profile == request.profile && request.valid(session, now)

    fun discard(request: Request) {
        pending.remove(request.profile, request)
    }

    fun onBroadcast(profile: Int, address: String) {
        val request = pending[profile] ?: return
        if (request.address == null || address.equals(request.address, true)) discard(request)
    }

    /** Renew the other half of a startup lookup for the actual selection, never adopt a stale reply. */
    fun beforeSelection(session: BluetoothSession, now: Long): List<Int> {
        val renew = pending.values.filter { it.address == null && it.valid(session, now) }.map { it.profile }
        pending.clear()
        return renew
    }

    /** Only a direct, successful negative observation may correct an earlier positive broadcast. */
    fun confirmsAbsent(address: String, connected: List<String>, state: Int?): Boolean =
        connected.none { address.equals(it, true) } && state == BluetoothProfile.STATE_DISCONNECTED
}
