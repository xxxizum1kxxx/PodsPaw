package com.podspaw.service

import com.podspaw.data.DiagnosticsLog
import com.podspaw.protocol.BluetoothSession
import java.util.concurrent.Semaphore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A Bluetooth service call can outlive its deadline, even after cancellation. Keep the
 * slot and proxy until the actual worker exits. No unbounded queue behind a stuck binder.
 * The owner, delivery callback, validation and result handlers run on the main thread.
 */
internal class ProfileAccess(
    capacity: Int,
    private val worker: CoroutineDispatcher = Dispatchers.IO,
) {
    private val slots = Semaphore(capacity)
    private val cleanup = CoroutineScope(worker)

    fun <P : Any, R : Any> start(
        owner: CoroutineScope,
        bind: (deliver: (P?) -> Unit) -> Boolean,
        close: (P) -> Unit,
        current: () -> Boolean,
        read: suspend (P) -> R?,
        accept: (R) -> Unit,
        unavailable: () -> Unit,
    ) {
        if (!owner.isActive || !current() || !slots.tryAcquire()) return unavailable()
        owner.launch(start = CoroutineStart.UNDISPATCHED) {
            val operation = coroutineContext.job
            val ready = CompletableDeferred<P?>()
            var owned: P? = null
            var lastRejected: P? = null
            var retired = false
            var accepted = false
            fun deliver(proxy: P?) {
                if (proxy == null) {
                    if (!retired && !ready.complete(null)) operation.cancel()
                } else if (proxy !== owned && proxy !== lastRejected) {
                    if (retired || ready.isCompleted) {
                        // A proxy can arrive even after the service and its scope are gone.
                        lastRejected = proxy
                        cleanup.launch { runCatching { close(proxy) } }
                    } else {
                        owned = proxy
                        ready.complete(proxy)
                    }
                }
            }
            try {
                val result = withTimeoutOrNull(BluetoothSession.QUERY_TIMEOUT_MS) {
                    if (platform { bind(::deliver) } != true) return@withTimeoutOrNull null
                    val proxy = ready.await() ?: return@withTimeoutOrNull null
                    if (!current()) return@withTimeoutOrNull null
                    platform { read(proxy) }
                }
                if (result != null && isActive && current()) {
                    accepted = true
                    accept(result)
                }
            } finally {
                retired = true
                try {
                    owned?.let { proxy ->
                        withContext(NonCancellable + worker) { runCatching { close(proxy) } }
                    }
                } finally {
                    slots.release()
                    if (!accepted) unavailable()
                }
            }
        }
    }

    private suspend fun <T> platform(action: suspend () -> T): T? = try {
        withContext(worker) { action() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: RuntimeException) {
        // Android can reject a lookup after permission loss or an adapter restart.
        DiagnosticsLog.log("Service", "Profile lookup failed: ${failure.javaClass.simpleName}")
        null
    }

    companion object {
        // Each passive lookup can be replaced once when an unbound startup selects a pair.
        // Share limits across service recreation. A check for calls cannot starve music.
        val music = ProfileAccess(capacity = 2)
        val calls = ProfileAccess(capacity = 2)
        val connect = ProfileAccess(capacity = 1)
    }
}
