package com.podspaw.protocol

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.OutputStream

/** WRITTEN means local write and flush completed. Only a device report proves the setting took effect. */
internal enum class PacketWriteOutcome { NOT_SENT, UNCERTAIN, WRITTEN }

/**
 * Bounded, FIFO-serialized outbound packet writer for an AACP Bluetooth socket.
 *
 * Callers invoke [enqueue] without blocking on socket I/O or acquiring any I/O lock;
 * a single coroutine on [scope] drains packets in order to [OutputStream.write] and
 * [OutputStream.flush]. Calling [detach] cancels the active writer session and discards
 * any queued packets so stale commands never leak into a reconnected session.
 */
class AacpPacketWriter(
    private val scope: CoroutineScope,
    private val capacity: Int = DEFAULT_QUEUE_CAPACITY,
    private val onWriteError: (Throwable) -> Unit = {},
) {
    private class Packet(
        val bytes: ByteArray,
        val completion: ((PacketWriteOutcome) -> Unit)?,
        val stillValid: (() -> Boolean)?,
    ) {
        fun complete(result: PacketWriteOutcome) {
            // Channel cancellation and overflow require a non-throwing handler.
            completion?.let { runCatching { it(result) } }
        }
    }

    private class WriterSession(
        val generation: Long,
        val channel: Channel<Packet>,
        val job: Job,
    )

    private val sessionLock = Any()
    @Volatile private var activeSession: WriterSession? = null

    val isAttached: Boolean
        get() = activeSession != null

    fun attach(output: OutputStream, generation: Long = 0L, onStreamFailure: (() -> Unit)? = null) {
        val channel = Channel<Packet>(
            capacity = capacity,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
            onUndeliveredElement = { it.complete(PacketWriteOutcome.NOT_SENT) },
        )
        lateinit var newSession: WriterSession
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                for (packet in channel) {
                    // Once dequeued, this item is no longer covered by onUndeliveredElement.
                    val valid = activeSession === newSession && isActive &&
                        runCatching { packet.stillValid?.invoke() != false }.getOrDefault(false)
                    // Validation can wait for repository state while the stream is retired.
                    if (!valid || activeSession !== newSession || !isActive) {
                        packet.complete(PacketWriteOutcome.NOT_SENT)
                        continue
                    }
                    try {
                        output.write(packet.bytes)
                        output.flush()
                    } catch (t: Throwable) {
                        // write() may have sent a prefix. Never infer a rollback from this exception.
                        packet.complete(PacketWriteOutcome.UNCERTAIN)
                        throw t
                    }
                    packet.complete(PacketWriteOutcome.WRITTEN)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                // Close only the failing stream. A concurrent replacement owns a different socket.
                if (activeSession === newSession) onStreamFailure?.let { runCatching(it) }
                onWriteError(t)
            }
        }
        newSession = WriterSession(generation, channel, job)
        val previous = synchronized(sessionLock) {
            val old = activeSession
            activeSession = newSession
            old
        }
        // Also covers cancellation before the lazy coroutine enters its body.
        job.invokeOnCompletion {
            synchronized(sessionLock) {
                if (activeSession === newSession) activeSession = null
            }
            channel.cancel()
        }
        previous?.let {
            it.channel.cancel()
            it.job.cancel()
        }
        job.start()
    }

    /**
     * A false result reports rejection to the caller. For accepted packets [onFailure]
     * reports later loss, invalidation or write failure. Both callbacks must be non-blocking.
     */
    fun enqueue(
        packet: ByteArray,
        generation: Long? = null,
        onFailure: (() -> Unit)? = null,
        stillValid: (() -> Boolean)? = null,
    ): Boolean = enqueueTracked(packet, generation, onFailure?.let { failed ->
        { outcome -> if (outcome != PacketWriteOutcome.WRITTEN) failed() }
    }, stillValid)

    /** Rejection returns false without invoking completion. Accepted packets report a single outcome. */
    internal fun enqueueTracked(
        packet: ByteArray,
        generation: Long?,
        completion: ((PacketWriteOutcome) -> Unit)?,
        stillValid: (() -> Boolean)? = null,
    ): Boolean {
        val session = activeSession ?: return false
        if (generation != null && generation != session.generation) return false
        return session.channel.trySend(Packet(packet.copyOf(), completion, stillValid)).isSuccess
    }

    fun detach() {
        val previous = synchronized(sessionLock) {
            val old = activeSession
            activeSession = null
            old
        } ?: return
        previous.channel.cancel()
        previous.job.cancel()
    }

    companion object {
        const val DEFAULT_QUEUE_CAPACITY = 64
    }
}
