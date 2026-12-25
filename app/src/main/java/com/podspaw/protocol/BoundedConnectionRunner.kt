package com.podspaw.protocol

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Event-driven, bounded exponential-backoff connection runner with per-address deduplication.
 *
 * Replaces unbounded background polling loops:
 * - Concurrent triggers for the same device address are deduplicated while connecting or connected.
 * - Failed connection attempts retry up to [maxAttempts] times with exponential backoff, then stop
 *   and remain completely idle until the next external Bluetooth event.
 * - An established session that later disconnects (attempt returns `true`) exits without retrying.
 * - Explicit [cancel] aborts any pending backoff delay or active session immediately.
 */
class BoundedConnectionRunner(
    private val scope: CoroutineScope,
    private val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    private val initialBackoffMs: Long = DEFAULT_INITIAL_BACKOFF_MS,
    private val maxBackoffMs: Long = DEFAULT_MAX_BACKOFF_MS,
    private val delayFn: suspend (Long) -> Unit = { delay(it) },
    private val onExhausted: ((address: String, attempts: Int) -> Unit)? = null,
) {
    private val lock = Any()
    private var activeJob: Job? = null
    private var activeAddress: String? = null

    val currentAddress: String?
        get() = synchronized(lock) { activeAddress }

    val isActiveConnection: Boolean
        get() = synchronized(lock) { activeJob?.isActive == true }

    /**
     * Starts a bounded connection sequence for [address].
     *
     * [attemptConnect] receives the 1-based attempt index and must return `true` if a connection
     * session was established (even if it later ended on disconnect) or `false` if the attempt
     * failed before establishing a session and should be retried while attempts remain.
     *
     * Returns `true` if a new connection sequence was launched, or `false` if deduplicated because
     * a job is already active for [address].
     */
    fun triggerConnect(
        address: String,
        attemptConnect: suspend (attempt: Int) -> Boolean,
    ): Boolean {
        val normalized = normalizeAddress(address)
        val previousJob: Job?
        val newJob: Job

        synchronized(lock) {
            if (activeJob?.isActive == true && activeAddress == normalized) {
                return false
            }
            previousJob = activeJob
            newJob = scope.launch(start = CoroutineStart.LAZY) {
                var backoffMs = initialBackoffMs
                var established = false
                var attemptsMade = 0
                try {
                    for (attempt in 1..maxAttempts) {
                        if (!isActive) break
                        attemptsMade = attempt
                        if (attemptConnect(attempt)) {
                            established = true
                            break
                        }
                        if (attempt < maxAttempts && isActive) {
                            delayFn(backoffMs)
                            backoffMs = (backoffMs * 2).coerceAtMost(maxBackoffMs)
                        }
                    }
                    if (!established && isActive && attemptsMade >= maxAttempts) {
                        onExhausted?.invoke(normalized, attemptsMade)
                    }
                } finally {
                    val self = coroutineContext[Job]
                    synchronized(lock) {
                        if (activeJob === self) {
                            activeJob = null
                            activeAddress = null
                        }
                    }
                }
            }
            activeJob = newJob
            activeAddress = normalized
        }

        previousJob?.cancel()
        newJob.start()
        return true
    }

    /**
     * Cancels the active connection or retry sequence.
     *
     * If [address] is non-null, cancellation only occurs when it matches the active device address
     * (case-insensitive), preventing unrelated Bluetooth devices from disrupting an AirPods session.
     *
     * Returns `true` if an active job was cancelled.
     */
    fun cancel(address: String? = null): Boolean {
        val jobToCancel: Job? = synchronized(lock) {
            if (address != null && activeAddress != null &&
                !activeAddress.equals(normalizeAddress(address), ignoreCase = true)
            ) {
                return false
            }
            val current = activeJob
            activeJob = null
            activeAddress = null
            current
        }
        jobToCancel?.cancel()
        return jobToCancel != null
    }

    companion object {
        const val DEFAULT_MAX_ATTEMPTS = 4
        const val DEFAULT_INITIAL_BACKOFF_MS = 1_500L
        const val DEFAULT_MAX_BACKOFF_MS = 12_000L

        fun normalizeAddress(address: String): String = address.trim().uppercase(Locale.US)
    }
}
