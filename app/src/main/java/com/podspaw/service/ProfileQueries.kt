package com.podspaw.service

import android.bluetooth.BluetoothProfile
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.BluetoothSession

/** Main-thread ownership of short, passive system profile lookups. Never holds a proxy or device. */
internal class ProfileQueries {
    class Request(
        val profile: Int,
        val address: String?,
        private val ticket: Long,
        private val started: Long,
        private var targetOnly: Boolean,
    ) {
        private val departed = mutableSetOf<String>()

        fun valid(session: BluetoothSession, now: Long): Boolean =
            session.generation == ticket && session.target == address && !session.suppressed &&
                now - started in 0 until BluetoothSession.QUERY_TIMEOUT_MS

        fun limitToTarget() { targetOnly = true }

        fun exclude(address: String) { departed.add(address) }

        fun select(eligible: List<String>, preferred: String?): String? {
            val selected = if (targetOnly) eligible.firstOrNull { it.equals(address, true) }
                else BluetoothSession.select(eligible, address ?: preferred)
            // A departure can veto the original selection, never resolve an ambiguous list.
            return selected?.takeUnless { choice -> departed.any { it.equals(choice, true) } }
        }

        fun recheckButton(session: BluetoothSession, now: Long, previouslyConnected: Boolean): Boolean =
            profile == BluetoothProfile.A2DP && previouslyConnected && session.manualActive(now) &&
                address != null && valid(session, now)
    }

    private val pending = mutableMapOf<Int, Request>()
    @Volatile private var musicCheck: AudioAttempt? = null

    fun checkMusic(session: BluetoothSession, address: String, now: Long): AudioAttempt =
        AudioAttempt(session, address, now).also { musicCheck = it }

    fun current(attempt: AudioAttempt, session: BluetoothSession, now: Long): Boolean =
        attempt === musicCheck && attempt.current(session, now)

    /** A worker can only veto a main-thread approval. Recheck the current wear
     * evidence, including a private reader's return, then the original generations. */
    fun stillApproved(
        attempt: AudioAttempt, session: BluetoothSession, state: PodsUiState, now: Long, readerInside: Boolean = false,
    ): Boolean =
        state.deviceAddress == attempt.address && state.links.requestingMusic && !state.links.music &&
            session.mayRequestAudio(state, now, readerInside) && attempt.fresh(session, now) && attempt === musicCheck

    fun start(profile: Int, session: BluetoothSession, now: Long, targetOnly: Boolean = false): Request? {
        if (session.suppressed || targetOnly && session.target == null) return null
        val current = pending[profile]
        if (current?.valid(session, now) == true) {
            if (targetOnly) current.limitToTarget()
            return null
        }
        return Request(profile, session.target, session.generation, now, targetOnly || session.manual)
            .also { pending[profile] = it }
    }

    fun take(request: Request, profile: Int, session: BluetoothSession, now: Long): Boolean =
        pending.remove(request.profile, request) && profile == request.profile && request.valid(session, now)

    fun current(request: Request, session: BluetoothSession, now: Long): Boolean =
        pending[request.profile] === request && request.valid(session, now)

    fun discard(request: Request) {
        pending.remove(request.profile, request)
    }

    fun onBroadcast(profile: Int, address: String) {
        if (profile == BluetoothProfile.A2DP && musicCheck?.address.equals(address, true)) musicCheck = null
        val request = pending[profile] ?: return
        if (request.address == null || address.equals(request.address, true)) {
            discard(request)
        } else {
            // An old list can still describe the target. It can no longer justify a handoff.
            request.limitToTarget()
        }
    }

    /** A lost classic link or pairing can precede (or replace) both audio broadcasts. */
    fun onDeparture(address: String) {
        if (musicCheck?.address.equals(address, true)) musicCheck = null
        pending.values.removeAll { request ->
            request.exclude(address)
            address.equals(request.address, true)
        }
    }

    /** Renew the other half of a startup lookup for the actual selection, never adopt a stale reply. */
    fun beforeSelection(session: BluetoothSession, now: Long): List<Int> {
        val renew = pending.values.filter { it.address == null && it.valid(session, now) }.map { it.profile }
        pending.clear()
        musicCheck = null
        return renew
    }

    /** Only a direct, successful negative observation may correct an earlier positive broadcast. */
    fun confirmsAbsent(address: String, connected: List<String>, state: Int?): Boolean =
        connected.none { address.equals(it, true) } && state == BluetoothProfile.STATE_DISCONNECTED
}
