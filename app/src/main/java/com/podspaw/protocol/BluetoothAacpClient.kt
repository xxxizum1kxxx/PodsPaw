package com.podspaw.protocol

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.ParcelUuid
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.PodsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/**
 * Clean, API 31-safe Bluetooth L2CAP/AACP client for Apple AirPods.
 *
 * - Discovers paired AirPods via `bondedDevices` (checking Apple's AAP service UUID).
 * - Connects over L2CAP (PSM 0x1001) using public API or hidden reflection fallback where needed.
 * - Retries silently with exponential backoff (never spamming heads-up notifications).
 * - Feeds decoded Battery, Ear Detection, Listening Mode, and Custom EQ frames into [PodsRepository].
 */
class BluetoothAacpClient(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var connectJob: Job? = null
    private var socket: BluetoothSocket? = null
    private var outputStream: OutputStream? = null

    companion object {
        val APPLE_AAP_UUID: UUID = UUID.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a")
        const val AACP_PSM = 0x1001

        private val HANDSHAKE_PACKET = byteArrayOf(
            0x00, 0x00, 0x04, 0x00, 0x01, 0x00, 0x02, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        )
        private val SET_SPECIFIC_FEATURES = byteArrayOf(
            0x04, 0x00, 0x04, 0x00, 0x4D, 0x00, 0xFF.toByte(), 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        )
        private val REQUEST_NOTIFICATIONS = byteArrayOf(
            0x04, 0x00, 0x04, 0x00, 0x0F, 0x00, 0xFF.toByte(), 0xFF.toByte(),
            0xFF.toByte(), 0xFF.toByte(),
        )
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (connectJob?.isActive == true) return
        connectJob = scope.launch {
            var backoffMs = 1500L
            while (isActive) {
                val device = findPairedAirPods()
                if (device == null) {
                    delay(5000L)
                    continue
                }
                val connected = tryConnectAndPump(device)
                if (connected) {
                    backoffMs = 1500L
                } else {
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
                }
            }
        }
    }

    fun stop() {
        connectJob?.cancel()
        connectJob = null
        closeSocket()
    }

    fun send(packet: ByteArray): Boolean {
        val out = outputStream ?: return false
        return try {
            synchronized(this) {
                out.write(packet)
                out.flush()
            }
            true
        } catch (t: Throwable) {
            DiagnosticsLog.log("AACP", "Send failed: ${t.message}")
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun findPairedAirPods(): BluetoothDevice? {
        val manager = context.getSystemService(BluetoothManager::class.java) ?: return null
        val adapter = manager.adapter ?: return null
        if (!adapter.isEnabled) return null
        return try {
            adapter.bondedDevices?.firstOrNull { device ->
                val uuids: Array<ParcelUuid>? = device.uuids
                val hasAap = uuids?.any { it.uuid == APPLE_AAP_UUID } == true
                val nameHit = device.name?.contains("AirPods", ignoreCase = true) == true
                hasAap || nameHit
            }
        } catch (t: Throwable) {
            DiagnosticsLog.log("AACP", "Bonded device scan failed: ${t.message}")
            null
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun tryConnectAndPump(device: BluetoothDevice): Boolean {
        val sock = try {
            createL2capSocket(device)
        } catch (t: Throwable) {
            DiagnosticsLog.log("AACP", "L2CAP create failed for ${device.address}: ${t.message}")
            return false
        } ?: return false

        return try {
            sock.connect()
            socket = sock
            outputStream = sock.outputStream
            val model = AirPodsModels.guessByName(device.name)
            PodsRepository.onConnected(device.name ?: model.shortName, device.address, model)

            // Send Apple AAP handshake & enable status notifications
            send(HANDSHAKE_PACKET)
            send(SET_SPECIFIC_FEATURES)
            send(REQUEST_NOTIFICATIONS)

            readLoop(sock.inputStream)
            true
        } catch (t: Throwable) {
            DiagnosticsLog.log("AACP", "Connection dropped (${device.name}): ${t.message}")
            false
        } finally {
            closeSocket()
            if (PodsRepository.state.value.isConnected && !PodsRepository.state.value.previewDemoMode) {
                PodsRepository.onDisconnected()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createL2capSocket(device: BluetoothDevice): BluetoothSocket? {
        return try {
            device.createInsecureL2capChannel(AACP_PSM)
        } catch (_: Throwable) {
            // Fallback via RFCOMM-style reflection for devices where L2CAP needs explicit socket type
            try {
                val method = device.javaClass.getMethod("createInsecureRfcommSocketToServiceRecord", UUID::class.java)
                method.invoke(device, APPLE_AAP_UUID) as? BluetoothSocket
            } catch (t: Throwable) {
                DiagnosticsLog.log("AACP", "Socket fallback unavailable: ${t.message}")
                null
            }
        }
    }

    private fun readLoop(input: InputStream) {
        val buffer = ByteArray(1024)
        while (socket?.isConnected == true) {
            val read = input.read(buffer)
            if (read <= 0) break
            handleIncomingFrame(buffer.copyOf(read))
        }
    }

    private fun handleIncomingFrame(frame: ByteArray) {
        if (frame.size < 6 || frame[0] != AacpOpcodes.HEADER_BYTES) return
        val opcode = frame[4]
        val payload = frame.copyOfRange(6, frame.size)
        when (opcode) {
            AacpOpcodes.BATTERY_INFO -> {
                val readings = AacpPacketCodec.decodeBattery(payload)
                if (readings.isNotEmpty()) {
                    PodsRepository.updateBatteries(readings)
                }
            }

            AacpOpcodes.EAR_DETECTION -> {
                AacpPacketCodec.decodeEarDetection(payload)?.let {
                    PodsRepository.updateEarDetection(it)
                }
            }

            AacpOpcodes.CONTROL_COMMAND -> {
                if (payload.size >= 2) {
                    val id = payload[0]
                    val value = payload.copyOfRange(1, payload.size)
                    when (id) {
                        ControlCommandId.LISTENING_MODE.code -> {
                            AacpPacketCodec.decodeListeningMode(value)?.let {
                                PodsRepository.setListeningMode(it)
                            }
                        }

                        ControlCommandId.CONVERSATION_AWARENESS_CONFIG.code -> {
                            if (value.isNotEmpty()) {
                                PodsRepository.setConversationalAwareness(value[0] == 0x01.toByte())
                            }
                        }
                    }
                }
            }

            AacpOpcodes.CUSTOM_EQ -> {
                HardwareCustomEq.fromPacket(frame.copyOfRange(4, frame.size))?.let {
                    PodsRepository.updateHardwareEq(it)
                }
            }
        }
    }

    private fun closeSocket() {
        try {
            outputStream?.close()
        } catch (_: Throwable) {
        } finally {
            outputStream = null
        }
        try {
            socket?.close()
        } catch (_: Throwable) {
        } finally {
            socket = null
        }
    }
}
