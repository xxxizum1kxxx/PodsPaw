package com.podspaw.protocol

import android.bluetooth.BluetoothSocket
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
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()
    private val pending = ConcurrentHashMap<Byte, CompletableDeferred<ByteArray>>()
    private val cache = ConcurrentHashMap<AttHandle, ByteArray>()
    private var readerJob: Job? = null
    private var debounceJobs = ConcurrentHashMap<AttHandle, Job>()
    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var output: OutputStream? = null

    val isConnected: Boolean get() = socket?.isConnected == true

    fun attach(attSocket: BluetoothSocket) {
        detach()
        socket = attSocket
        output = runCatching { attSocket.outputStream }.getOrNull()
        readerJob = scope.launch { readLoop(attSocket) }
        DiagnosticsLog.log("ATT", "Attached PSM 0x001F reader")
    }

    fun detach() {
        debounceJobs.values.forEach { it.cancel() }
        debounceJobs.clear()
        readerJob?.cancel()
        readerJob = null
        pending.values.forEach { it.cancel() }
        pending.clear()
        cache.clear()
        runCatching { output?.close() }
        runCatching { socket?.close() }
        output = null
        socket = null
    }

    fun cached(handle: AttHandle): ByteArray? = cache[handle]

    suspend fun enableNotifications() {
        writeRaw(AttHandle.TRANSPARENCY.cccdCode, byteArrayOf(0x01))
        writeRaw(AttHandle.HEARING_AID.cccdCode, byteArrayOf(0x01))
    }

    suspend fun read(handle: AttHandle, timeoutMs: Long = 2000L): ByteArray? = writeMutex.withLock {
        val out = output ?: return null
        val deferred = CompletableDeferred<ByteArray>()
        pending[0x0B] = deferred
        try {
            out.write(AttStructs.encodeAttReadRequest(handle.code))
            out.flush()
            val resp = withTimeoutOrNull(timeoutMs) { deferred.await() } ?: return null
            if (resp.size <= 1) return null
            val value = resp.copyOfRange(1, resp.size)
            cache[handle] = value
            value
        } catch (t: Throwable) {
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
            out.write(AttStructs.encodeAttWriteRequest(handleCode, data))
            out.flush()
            val ack = withTimeoutOrNull(timeoutMs) { deferred.await() }
            ack != null
        } catch (t: Throwable) {
            DiagnosticsLog.log("ATT", "Write 0x${handleCode.toString(16)} failed: ${t.message}")
            false
        } finally {
            pending.remove(0x13, deferred)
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
                // Fail any waiting read/write immediately instead of blocking until timeout
                pending.values.forEach { it.completeExceptionally(IllegalStateException("ATT error rsp")) }
                continue
            }
            pending[opcode]?.complete(pdu)
            if (opcode == ATT_HANDLE_VALUE_NTF && pdu.size >= 3) {
                val handleCode = (pdu[1].toInt() and 0xFF) or ((pdu[2].toInt() and 0xFF) shl 8)
                val handle = AttHandle.entries.find { it.code == handleCode }
                if (handle != null) {
                    val value = if (pdu.size > 3) pdu.copyOfRange(3, pdu.size) else ByteArray(0)
                    cache[handle] = value
                    onNotification(handle, value)
                }
            }
        }
    }

    companion object {
        private const val ATT_ERROR_RSP: Byte = 0x01
        private const val ATT_HANDLE_VALUE_NTF: Byte = 0x1B
    }
}
