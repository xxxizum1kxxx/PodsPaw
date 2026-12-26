package com.podspaw.protocol

/**
 * Pure-Kotlin stream framer for Apple AACP packets delimited by `04 00 04 00` headers.
 *
 * Handles:
 * - Multiple packets coalesced into a single `InputStream.read()` chunk.
 * - Single packets fragmented across multiple reads.
 * - Leading junk bytes before the first valid `04 00 04 00` header.
 */
class AacpStreamFramer(private val maxBufferBytes: Int = 8192) {
    private var buffer = ByteArray(0)

    /**
     * Appends incoming bytes and emits all complete packets.
     * Note: the trailing packet is held until the next header arrives OR [flush] is called
     * (unless its opcode has a known fixed wire length).
     */
    fun feed(chunk: ByteArray, length: Int = chunk.size): List<ByteArray> {
        if (length <= 0) return emptyList()
        val incoming = if (length == chunk.size) chunk else chunk.copyOf(length)
        buffer = if (buffer.isEmpty()) incoming else buffer + incoming

        if (buffer.size > maxBufferBytes) {
            buffer = buffer.copyOfRange(buffer.size - maxBufferBytes, buffer.size)
        }

        val frames = mutableListOf<ByteArray>()
        while (true) {
            val firstHeader = findHeader(buffer, 0)
            if (firstHeader < 0) {
                // Keep up to 3 trailing bytes in case the header spans chunk boundaries
                buffer = if (buffer.size > 3) buffer.copyOfRange(buffer.size - 3, buffer.size) else buffer
                break
            }
            if (firstHeader > 0) {
                buffer = buffer.copyOfRange(firstHeader, buffer.size)
            }
            val nextHeader = findHeader(buffer, 4)
            if (nextHeader > 0) {
                frames += buffer.copyOfRange(0, nextHeader)
                buffer = buffer.copyOfRange(nextHeader, buffer.size)
                continue
            }

            // No second header yet: emit immediately if we have the exact known packet length.
            val knownLen = knownFrameLength(buffer)
            if (knownLen != null && buffer.size >= knownLen) {
                frames += buffer.copyOfRange(0, knownLen)
                buffer = buffer.copyOfRange(knownLen, buffer.size)
                continue
            }
            break
        }
        return frames
    }

    /** Emits any remaining complete frame waiting in the buffer (e.g., on idle timeout). */
    fun flush(): List<ByteArray> {
        val start = findHeader(buffer, 0)
        if (start < 0 || buffer.size - start < 6) return emptyList()
        val frame = buffer.copyOfRange(start, buffer.size)
        buffer = ByteArray(0)
        return listOf(frame)
    }

    fun reset() {
        buffer = ByteArray(0)
    }

    private fun findHeader(data: ByteArray, fromIndex: Int): Int {
        var i = fromIndex
        val limit = data.size - 4
        while (i <= limit) {
            if (data[i] == 0x04.toByte() &&
                data[i + 1] == 0x00.toByte() &&
                data[i + 2] == 0x04.toByte() &&
                data[i + 3] == 0x00.toByte()
            ) {
                return i
            }
            i++
        }
        return -1
    }

    /** Exact frame sizes for common AirPods packets so we don't wait for the next packet to emit. */
    private fun knownFrameLength(data: ByteArray): Int? {
        if (data.size < 6) return null
        return when (data[4]) {
            AacpOpcodes.BATTERY_INFO -> {
                if (data.size < 7) return null
                val count = (data[6].toInt() and 0xFF).coerceIn(0, 4)
                7 + count * 5
            }
            AacpOpcodes.EAR_DETECTION -> 8
            AacpOpcodes.AUDIO_SOURCE -> 13
            AacpOpcodes.STEM_PRESS -> 8
            AacpOpcodes.CONTROL_COMMAND -> 11
            AacpOpcodes.CONVERSATION_AWARENESS -> 10
            AacpOpcodes.CUSTOM_EQ -> 13
            AacpOpcodes.HEAD_TRACKING -> {
                if (data.size < 12) return null
                val payloadLen = (data[10].toInt() and 0xFF) or ((data[11].toInt() and 0xFF) shl 8)
                if (payloadLen <= 0 || payloadLen > 512) return null
                12 + payloadLen
            }
            AacpOpcodes.HEADPHONE_ACCOMMODATION -> 140
            AacpOpcodes.CONNECTED_DEVICES -> {
                if (data.size < 9) return null
                val count = (data[8].toInt() and 0xFF).coerceAtMost(8)
                9 + count * 8
            }
            AacpOpcodes.PROXIMITY_KEYS_RSP -> {
                if (data.size < 7) return null
                val keyCount = data[6].toInt() and 0xFF
                var off = 7
                repeat(keyCount) {
                    if (off + 3 >= data.size) return null
                    val len = (data[off + 2].toInt() and 0xFF) or
                        ((data[off + 3].toInt() and 0xFF) shl 8)
                    off += 4 + len
                }
                off
            }
            else -> null
        }
    }
}
