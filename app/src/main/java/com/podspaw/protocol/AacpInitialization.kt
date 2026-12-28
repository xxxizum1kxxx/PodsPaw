package com.podspaw.protocol

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Check the same reader under its lock, including after a wake from sleep.
 * A silent peer can leave the socket blocked in read indefinitely. The expiry
 * callback must close the transport so that a new attempt can use the address. */
internal fun CoroutineScope.watchFirstReply(
    publication: ReadPublication,
    lock: Any,
    elapsedMs: () -> Long,
    current: () -> Boolean,
    expireReader: () -> Unit,
): Job = launch {
    while (true) {
        val wait = synchronized(lock) {
            if (!current()) return@launch
            val remaining = publication.remainingMs(elapsedMs()) ?: return@launch
            if (remaining == 0L) {
                expireReader()
                return@launch
            }
            remaining
        }
        delay(wait)
    }
}

/**
 * The handshake is queued synchronously when the writer is attached. Keep the existing pacing
 * for the two subscription passes. Never initialize personal controls on a new connection.
 * Each enqueue checks the same reader generation, even if cancellation races with a delay.
 */
internal suspend fun initializeSubscriptions(
    generation: Long,
    enqueue: (ByteArray, Long) -> Boolean,
    missingRequest: () -> ByteArray?,
) {
    delay(200)
    if (!enqueue(AacpPacketCodec.setFeatureFlagsPacket(), generation)) return
    delay(200)
    if (!enqueue(AacpPacketCodec.requestNotificationsPacket(), generation)) return
    delay(200)
    if (!enqueue(AacpPacketCodec.enableEqCapabilityPacket(), generation)) return
    delay(200)
    if (!enqueue(AacpPacketCodec.requestProximityKeysPacket(), generation)) return

    delay(2_500)
    if (!enqueue(AacpPacketCodec.setFeatureFlagsPacket(), generation)) return
    delay(150)
    if (!enqueue(AacpPacketCodec.requestNotificationsPacket(), generation)) return
    delay(150)
    missingRequest()?.let { enqueue(it, generation) }
}
