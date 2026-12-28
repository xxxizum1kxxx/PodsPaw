package com.podspaw.protocol

import java.io.InputStream

/** One per connection. A read can contain several frames or only part of a frame. */
class AacpStreamFramer(private val maxBufferBytes: Int = 8192) {
    private var buffer = ByteArray(0)

    /** Read into a buffer sized for the negotiated L2CAP receive packet. */
    internal fun readFrom(input: InputStream, chunk: ByteArray): List<ByteArray>? {
        val length = input.read(chunk)
        if (length <= 0) return null
        // A complete repeat response in a fresh L2CAP message cannot fit inside
        // an unfinished field. Never complete an earlier response with its prefix.
        if (buffer.size >= 6 && buffer[4] == AacpOpcodes.PROXIMITY_KEYS_RSP &&
            length >= 7 && chunk[4] == AacpOpcodes.PROXIMITY_KEYS_RSP && findHeader(chunk, 0, 4) == 0 &&
            frameSize(chunk, 0, length) in (11 + ProximityKeyType.WIRE_SIZE)..length
        ) reset()
        val frames = feed(chunk, length)
        val tail = flush()
        return if (tail.isEmpty()) frames else frames + tail
    }

    /** Only unconsumed bytes survive the call. The caller may reuse its input array. */
    fun feed(chunk: ByteArray, length: Int = chunk.size): List<ByteArray> {
        if (length <= 0) return emptyList()
        require(length <= chunk.size)
        val data = if (buffer.isEmpty()) chunk else buffer + chunk.copyOf(length)
        val end = buffer.size + length
        var offset = 0
        val frames = mutableListOf<ByteArray>()
        while (offset < end) {
            val start = findHeader(data, offset, end)
            if (start < 0) {
                // A header may straddle two reads.
                offset = maxOf(offset, end - 3)
                break
            }
            offset = start
            val size = frameSize(data, start, end)
            if (size == INCOMPLETE) break
            if (size == INVALID || size > maxBufferBytes) {
                offset += 4
                continue
            }

            // Length-bearing binary payloads (especially sensor samples) may contain
            // a byte-for-byte copy of a header. Never split them on that pattern.
            val next = if (size == DELIMITED) findHeader(data, start + 4, end) else start + size
            if (next < 0) break
            val opcode = data[start + 4]
            if (opcode == AacpOpcodes.CONTROL_COMMAND && next <= end && end < next + 2 &&
                findHeader(data, start + 7, next) == start + 7
            ) {
                // A complete header as the entire scalar value is not a valid mode report.
                // Preserve it even when the new opcode itself has not arrived yet.
                offset = start + 7
                continue
            }
            if (opcode == AacpOpcodes.BATTERY_INFO || opcode == AacpOpcodes.EAR_DETECTION ||
                opcode == AacpOpcodes.CONTROL_COMMAND || opcode == AacpOpcodes.CONVERSATION_AWARENESS ||
                opcode == AacpOpcodes.STEM_PRESS || opcode == AacpOpcodes.CUSTOM_EQ
            ) {
                // A truncated field cannot borrow another packet's header as a position or control.
                val resume = interruptedAt(data, start + 6, next, end)
                if (resume >= 0) {
                    offset = resume
                    continue
                }
            }
            if (opcode == AacpOpcodes.EAR_DETECTION && next <= end &&
                (!isPositionCode(data[start + 6]) || !isPositionCode(data[start + 7]))
            ) {
                // Preserve any partial header within the invalid position for the next read.
                offset = start + 6
                continue
            }
            if (opcode == AacpOpcodes.BATTERY_INFO) {
                // A doubled header resembles opcode 04 and count 04.
                if (findHeader(data, start + 4, minOf(start + 8, end)) != -1) {
                    offset = start + 4
                    continue
                }
                // Do not accept a prefix of a longer list with an under-reported count.
                if (next + 5 <= end && BatteryComponent.fromCode(data[next]) != null &&
                    findHeader(data, next, next + 4) == -1
                ) {
                    offset = next
                    continue
                }
            }
            if (next > end) break
            if (next - start in 6..maxBufferBytes) frames += data.copyOfRange(start, next)
            offset = next
        }
        // An oversized unterminated packet cannot be delivered as an arbitrary suffix.
        if (end - offset > maxBufferBytes) offset = end - minOf(3, maxBufferBytes)
        buffer = data.copyOfRange(offset, end)
        return frames
    }

    /**
     * End of a transport message. Device information and unrecognized opcodes have
     * no known length. A short read never completes a partial length-bearing frame.
     */
    fun flush(): List<ByteArray> {
        if (frameSize(buffer, 0, buffer.size) != DELIMITED) return emptyList()
        val frame = buffer
        reset()
        return listOf(frame)
    }

    fun reset() {
        buffer = ByteArray(0)
    }

    private fun findHeader(data: ByteArray, from: Int, end: Int): Int {
        for (i in from..end - 4) {
            if (data[i] == 0x04.toByte() && data[i + 1] == 0x00.toByte() &&
                data[i + 2] == 0x04.toByte() && data[i + 3] == 0x00.toByte()
            ) return i
        }
        return -1
    }

    private fun interruptedAt(data: ByteArray, payload: Int, next: Int, end: Int): Int {
        // A valid DISCONNECTED entry may end in 04 00. Its suffix followed by the first
        // half of a real header also spells 04 00 04 00. Prefer the declared boundary.
        if (next + 4 <= end && findHeader(data, next, next + 4) == next &&
            (next + 6 > end || data[next + 5] == 0.toByte())
        ) return -1
        var search = payload
        var incomplete = -1
        while (search < next) {
            val candidate = findHeader(data, search, minOf(next + 3, end))
            if (candidate < 0 || candidate + 6 > end) break
            val length = frameSize(data, candidate, end)
            if (length > 0 && candidate + length <= end) return candidate
            if (length != INVALID) incomplete = candidate
            search = candidate + 1
        }
        return incomplete
    }

    private fun frameSize(data: ByteArray, start: Int, end: Int): Int {
        val available = end - start
        if (available < 6) return INCOMPLETE
        if (data[start + 5] != 0.toByte()) return INVALID
        return when (data[start + 4]) {
            AacpOpcodes.BATTERY_INFO -> {
                if (available < 7) return INCOMPLETE
                val payload = AacpPacketCodec.batteryPayloadSize(data[start + 6]) ?: return INVALID
                6 + payload
            }
            AacpOpcodes.EAR_DETECTION, AacpOpcodes.STEM_PRESS -> 8
            AacpOpcodes.CONTROL_COMMAND -> 11
            AacpOpcodes.CONVERSATION_AWARENESS -> 10
            AacpOpcodes.CUSTOM_EQ -> 13
            AacpOpcodes.HEAD_TRACKING -> {
                if (available < 12) return INCOMPLETE
                val payload = (data[start + 10].toInt() and 0xFF) or ((data[start + 11].toInt() and 0xFF) shl 8)
                if (payload !in 1..512) return INVALID
                12 + payload
            }
            AacpOpcodes.PROXIMITY_KEYS_RSP -> {
                if (available < 7) return INCOMPLETE
                val count = data[start + 6].toInt() and 0xFF
                var offset = start + 7
                repeat(count) {
                    if (offset + 4 > end) return INCOMPLETE
                    // At an entry boundary a fresh AACP header cannot be a valid
                    // 16-byte precision entry. The entry's payload remains opaque.
                    if (findHeader(data, offset, offset + 4) != -1) return INVALID
                    val length = data[offset + 2].toInt() and 0xFF
                    if (length != ProximityKeyType.WIRE_SIZE && ProximityKeyType.fromCode(data[offset]) != null &&
                        offset + 4 + length > end
                    ) return INVALID
                    offset += 4 + length
                    if (offset - start > maxBufferBytes) return INVALID
                }
                offset - start
            }
            else -> DELIMITED
        }
    }

    private companion object {
        const val INCOMPLETE = 0
        const val INVALID = -1
        const val DELIMITED = -2
    }
}
