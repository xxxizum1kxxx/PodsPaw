package com.podspaw.protocol

import kotlinx.coroutines.delay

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
