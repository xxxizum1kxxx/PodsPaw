package com.podspaw.protocol

import android.bluetooth.BluetoothSocket
import android.util.Log
import com.podspaw.data.DiagnosticsLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * Coroutine-driven BR/EDR ATT client (PSM `0x001F`) for AirPods Custom Transparency,
 * Hearing Aid (8-band L/R audiogram), and Loud Sound Reduction characteristics.
 */
class AttEngine(
    private val onNotification: (AttHandle, ByteArray) -> Unit,
    private val onDisconnected: (() -> Unit)? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()
    private val pending = ConcurrentHashMap<Byte, CompletableDeferred<ByteArray>>()
    private val cache = ConcurrentHashMap<AttHandle, ByteArray>()
    private var readerJob: Job? = null
    private var debounceJobs = ConcurrentHashMap<AttHandle, Job>()
    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var output: OutputStream? = null
    @Volatile var lastReadErrorCode: Int? = null
        private set

    val isConnected: Boolean get() = socket?.isConnected == true

    fun attach(attSocket: BluetoothSocket) {
        detach()
        lastReadErrorCode = null
        socket = attSocket
        output = runCatching { attSocket.outputStream }.getOrNull()
        readerJob = scope.launch { readLoop(attSocket) }
        Log.d("PodsPawATT", "ATTACH PSM 0x001F")
        DiagnosticsLog.log("ATT", "Attached PSM 0x001F reader")
    }

    fun detach() {
        Log.d("PodsPawATT", "DETACH")
        debounceJobs.values.forEach { it.cancel() }
        debounceJobs.clear()
        readerJob?.cancel()
        readerJob = null
        pending.values.forEach { it.cancel() }
        pending.clear()
        cache.clear()
        lastReadErrorCode = null
        runCatching { output?.close() }
        runCatching { socket?.close() }
        output = null
        socket = null
    }

    fun cached(handle: AttHandle): ByteArray? = cache[handle]

    suspend fun enableNotifications() {
        Log.d("PodsPawATT", "ENABLE_NOTIFICATIONS")
        // BT Core Spec Vol 3 Part G §3.3.3.3: CCCD value is 2-byte LE (0x0001 = Notify enabled).
        writeRaw(AttHandle.TRANSPARENCY.cccdCode, byteArrayOf(0x01, 0x00))
        writeRaw(AttHandle.HEARING_AID.cccdCode, byteArrayOf(0x01, 0x00))
    }

    suspend fun read(handle: AttHandle, timeoutMs: Long = 2000L): ByteArray? = writeMutex.withLock {
        val out = output ?: return null
        lastReadErrorCode = null
        val deferred = CompletableDeferred<ByteArray>()
        pending[0x0B] = deferred
        try {
            Log.d("PodsPawATT", "TX READ handle=0x${handle.code.toString(16)} (${handle.name})")
            out.write(AttStructs.encodeAttReadRequest(handle.code))
            out.flush()
            val resp = withTimeoutOrNull(timeoutMs) { deferred.await() }
            if (resp == null) {
                Log.d("PodsPawATT", "RX READ timeout handle=0x${handle.code.toString(16)} (${handle.name})")
                return null
            }
            if (resp.size <= 1) {
                Log.d("PodsPawATT", "RX READ empty handle=0x${handle.code.toString(16)} (${resp.toHex()})")
                return null
            }
            val value = resp.copyOfRange(1, resp.size)
            Log.d("PodsPawATT", "RX READ handle=0x${handle.code.toString(16)} (${handle.name}) (${value.size}B): ${value.toHex(64)}")
            cache[handle] = value
            value
        } catch (t: Throwable) {
            Log.d("PodsPawATT", "RX READ failed handle=0x${handle.code.toString(16)}: ${t.message}")
            DiagnosticsLog.log("ATT", "Read 0x${handle.code.toString(16)} failed: ${t.message}")
            null
        } finally {
            pending.remove(0x0B, deferred)
        }
    }

    fun writeDebounced(handle: AttHandle, data: ByteArray, debounceMs: Long = 100L) {
        cache[handle] = data
        debounceJobs.remove(handle)?.cancel()
        debounceJobs[handle] = scope.launch {
            delay(debounceMs)
            writeRaw(handle.code, data)
        }
    }

    suspend fun writeRaw(handleCode: Int, data: ByteArray, timeoutMs: Long = 2000L): Boolean = writeMutex.withLock {
        val out = output ?: return false
        val deferred = CompletableDeferred<ByteArray>()
        pending[0x13] = deferred
        try {
            Log.d("PodsPawATT", "TX WRITE handle=0x${handleCode.toString(16)} (${data.size}B): ${data.toHex(64)}")
            out.write(AttStructs.encodeAttWriteRequest(handleCode, data))
            out.flush()
            val ack = withTimeoutOrNull(timeoutMs) { deferred.await() }
            if (ack != null) {
                Log.d("PodsPawATT", "RX WRITE_ACK handle=0x${handleCode.toString(16)} (${ack.toHex()})")
            } else {
                Log.d("PodsPawATT", "RX WRITE timeout handle=0x${handleCode.toString(16)}")
            }
            ack != null
        } catch (t: Throwable) {
            Log.d("PodsPawATT", "RX WRITE failed handle=0x${handleCode.toString(16)}: ${t.message}")
            DiagnosticsLog.log("ATT", "Write 0x${handleCode.toString(16)} failed: ${t.message}")
            false
        } finally {
            pending.remove(0x13, deferred)
        }
    }

    private suspend fun sendConfirmation() {
        writeMutex.withLock {
            val out = output ?: return
            runCatching {
                out.write(AttStructs.encodeAttHandleValueCfm())
                out.flush()
            }.onFailure { t ->
                Log.d("PodsPawATT", "TX CFM 0x1E failed: ${t.message}")
            }
        }
    }

    private suspend fun readLoop(attSocket: BluetoothSocket) {
        val input = runCatching { attSocket.inputStream }.getOrNull() ?: return
        val buf = ByteArray(512)
        while (scope.isActive && socket === attSocket && attSocket.isConnected) {
            val len = try {
                input.read(buf)
            } catch (t: Throwable) {
                DiagnosticsLog.log("ATT", "Reader stopped: ${t.message}")
                break
            }
            if (len <= 0) break
            val pdu = buf.copyOf(len)
            val opcode = pdu[0]
            if (opcode == ATT_ERROR_RSP) {
                val reqOpcode = if (pdu.size > 1) "0x%02X".format(pdu[1]) else "?"
                val errHandle = if (pdu.size > 3) "0x%04X".format((pdu[2].toInt() and 0xFF) or ((pdu[3].toInt() and 0xFF) shl 8)) else "?"
                val errCodeInt = if (pdu.size > 4) pdu[4].toInt() and 0xFF else null
                val errCode = errCodeInt?.let { "0x%02X".format(it) } ?: "?"
                lastReadErrorCode = errCodeInt
                Log.d("PodsPawATT", "RX ERROR_RSP req=$reqOpcode handle=$errHandle err=$errCode raw=${pdu.toHex()}")
                // Fail any waiting read/write immediately instead of blocking until timeout
                val ex = IllegalStateException("ATT error rsp $errCode")
                pending.values.forEach { it.completeExceptionally(ex) }
                continue
            }
            val matchedPending = pending[opcode]
            if (matchedPending != null) {
                matchedPending.complete(pdu)
            } else if (opcode == ATT_HANDLE_VALUE_NTF && pdu.size >= 3) {
                val handleCode = (pdu[1].toInt() and 0xFF) or ((pdu[2].toInt() and 0xFF) shl 8)
                val value = if (pdu.size > 3) pdu.copyOfRange(3, pdu.size) else ByteArray(0)
                val handle = AttHandle.entries.find { it.code == handleCode }
                Log.d(
                    "PodsPawATT",
                    "RX NTF handle=0x${handleCode.toString(16)} (${handle?.name ?: "UNKNOWN"}) (${value.size}B): ${value.toHex(64)}",
                )
                if (handle != null) {
                    cache[handle] = value
                    onNotification(handle, value)
                }
            } else if (opcode == ATT_HANDLE_VALUE_IND && pdu.size >= 3) {
                // BT Core Spec Vol 3 Part F §3.4.7.2: confirm every Indication with 0x1E within 30s
                // or the peer terminates the ATT L2CAP channel.
                val handleCode = (pdu[1].toInt() and 0xFF) or ((pdu[2].toInt() and 0xFF) shl 8)
                val value = if (pdu.size > 3) pdu.copyOfRange(3, pdu.size) else ByteArray(0)
                val handle = AttHandle.entries.find { it.code == handleCode }
                Log.d(
                    "PodsPawATT",
                    "RX IND handle=0x%04X (%s) (%dB) -> TX CFM 0x1E: %s".format(
                        handleCode,
                        handle?.name ?: "UNKNOWN",
                        value.size,
                        value.toHex(64),
                    ),
                )
                scope.launch { sendConfirmation() }
                if (handle != null) {
                    cache[handle] = value
                    onNotification(handle, value)
                }
            } else {
                Log.d("PodsPawATT", "RX UNEXPECTED opcode=0x%02X (${pdu.size}B): ${pdu.toHex(32)}".format(opcode))
            }
        }
        if (socket === attSocket) {
            Log.d("PodsPawATT", "ATT stream closed (EOF)")
            DiagnosticsLog.log("ATT", "ATT stream closed (EOF)")
            debounceJobs.values.forEach { it.cancel() }
            debounceJobs.clear()
            pending.values.forEach { it.cancel() }
            pending.clear()
            cache.clear()
            runCatching { output?.close() }
            runCatching { attSocket.close() }
            output = null
            socket = null
            onDisconnected?.invoke()
        }
    }

    private fun ByteArray.toHex(maxBytes: Int = size): String {
        val count = minOf(size, maxBytes)
        return buildString(count * 3) {
            for (i in 0 until count) {
                if (i > 0) append(' ')
                append("%02X".format(this@toHex[i]))
            }
        }
    }

    companion object {
        private const val ATT_ERROR_RSP: Byte = 0x01
        private const val ATT_HANDLE_VALUE_NTF: Byte = 0x1B
        private const val ATT_HANDLE_VALUE_IND: Byte = 0x1D
    }
}
