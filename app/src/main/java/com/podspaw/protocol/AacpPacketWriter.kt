package com.podspaw.protocol

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.io.OutputStream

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
    private class WriterSession(
        val channel: Channel<ByteArray>,
        val job: Job,
    )

    private val sessionLock = Any()
    @Volatile private var activeSession: WriterSession? = null

    val isAttached: Boolean
        get() = activeSession != null

    fun attach(output: OutputStream) {
        val channel = Channel<ByteArray>(
            capacity = capacity,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
        lateinit var newSession: WriterSession
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                for (packet in channel) {
                    output.write(packet)
                    output.flush()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                onWriteError(t)
            } finally {
                channel.cancel()
                synchronized(sessionLock) {
                    if (activeSession === newSession) {
                        activeSession = null
                    }
                }
            }
        }
        newSession = WriterSession(channel = channel, job = job)
        val previous = synchronized(sessionLock) {
            val old = activeSession
            activeSession = newSession
            old
        }
        previous?.let {
            it.channel.cancel()
            it.job.cancel()
        }
        job.start()
    }

    fun enqueue(packet: ByteArray): Boolean {
        val session = activeSession ?: return false
        return session.channel.trySend(packet.copyOf()).isSuccess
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
