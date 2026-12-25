package com.podspaw.protocol

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.ParcelUuid
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.PodsRepository
import com.podspaw.data.StemPressAction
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

object StemPressActionWire {
    fun toCode(action: StemPressAction): Int = when (action) {
        StemPressAction.NOISE_CONTROL -> 1
        StemPressAction.DIGITAL_ASSISTANT -> 2
        StemPressAction.OFF -> 3
    }

    fun fromCode(code: Int): StemPressAction? = when (code) {
        1 -> StemPressAction.NOISE_CONTROL
        2, 5 -> StemPressAction.DIGITAL_ASSISTANT
        3 -> StemPressAction.OFF
        else -> null
    }
}

/**
 * Dual-transport Classic BR/EDR L2CAP AirPods client:
 * - **AACP (`PSM 0x1001`)** framed via [AacpStreamFramer] for battery, ear detection, listening mode,
 *   device info (`0x1D`), multipoint (`0x2E`), proximity keys (`0x31`), head tracking (`0x17`),
 *   custom EQ (`0x63`), and rename (`0x1A`).
 * - **ATT (`PSM 0x001F`)** via [AttEngine] for 100/104-byte Custom Transparency (`0x18`),
 *   Hearing Aid (`0x2A`), and Loud Sound Reduction (`0x1B`).
 * - **BLE Proximity** via [BleProximityScanner] for lid-open & pre-connection battery telemetry.
 */
class BluetoothAacpClient(
    private val context: Context,
    private val onConversationAwareness: ((Byte) -> Unit)? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val framer = AacpStreamFramer()
    private val headEngine = HeadGestureEngine(
        isGestureDetectionEnabled = { PodsRepository.state.value.controls.headGesturesEnabled },
        onGesture = { gesture -> PodsRepository.onHeadGesture(gesture) },
    )
    private val bleScanner = BleProximityScanner(context) { status -> PodsRepository.onBleProximityUpdate(status) }

    val attEngine = AttEngine { handle, value ->
        when (handle) {
            AttHandle.TRANSPARENCY -> {
                AttStructs.decodeTransparency(value)?.let {
                    PodsRepository.updateTransparency(it, fromRemote = true)
                }
            }
            AttHandle.HEARING_AID -> {
                val currentEnabled = PodsRepository.state.value.hearingAidConfig.enabled
                AttStructs.decodeHearingAid(value, currentEnabled = currentEnabled)?.let {
                    PodsRepository.updateHearingAid(it, rawTemplate = value, fromRemote = true)
                }
            }
            AttHandle.LOUD_SOUND_REDUCTION -> {
                if (value.isNotEmpty()) {
                    PodsRepository.setLoudSoundReduction(value[0] == 0x01.toByte(), fromRemote = true)
                }
            }
        }
    }

    private var connectJob: Job? = null
    private var attConnectJob: Job? = null
    @Volatile private var aacpSocket: BluetoothSocket? = null
    @Volatile private var aacpOut: OutputStream? = null

    companion object {
        val APPLE_AAP_UUID: UUID = UUID.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a")
        val APPLE_ATT_UUID: UUID = UUID.fromString("00001800-0000-1000-8000-00805f9b34fb")
    }

    fun start() {
        if (connectJob?.isActive == true) return
        bleScanner.start()
        connectJob = scope.launch {
            var backoffMs = 1500L
            while (isActive) {
                val manager = context.getSystemService(BluetoothManager::class.java)
                val adapter = manager?.adapter
                val device = adapter?.let { findPairedAirPods(it) }
                if (adapter == null || device == null) {
                    delay(5000L)
                    continue
                }
                val connected = tryConnectAndPump(adapter, device)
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
        attConnectJob?.cancel()
        attConnectJob = null
        bleScanner.stop()
        attEngine.detach()
        PodsRepository.onAttStateChanged(false)
        closeAacp()
    }

    fun send(packet: ByteArray): Boolean {
        val out = aacpOut ?: return false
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

    fun writeAtt(handle: AttHandle, data: ByteArray) {
        if (!attEngine.isConnected) return
        attEngine.writeDebounced(handle, data)
    }

    @SuppressLint("MissingPermission")
    private fun findPairedAirPods(adapter: BluetoothAdapter): BluetoothDevice? {
        if (!adapter.isEnabled) return null
        return runCatching {
            adapter.bondedDevices?.firstOrNull { device ->
                val hasAap = device.uuids?.any { it.uuid == APPLE_AAP_UUID } == true
                val nameHit = device.name?.contains("AirPods", ignoreCase = true) == true
                hasAap || nameHit
            }
        }.onFailure { t ->
            DiagnosticsLog.log("AACP", "Bonded device scan failed: ${t.message}")
        }.getOrNull()
    }

    @SuppressLint("MissingPermission")
    private suspend fun tryConnectAndPump(adapter: BluetoothAdapter, device: BluetoothDevice): Boolean {
        val sock = try {
            ClassicL2capSocketFactory.createBrEdrL2capSocket(
                adapter = adapter,
                device = device,
                psm = ClassicL2capSocketFactory.PSM_AACP,
                uuid = ParcelUuid(APPLE_AAP_UUID),
            )
        } catch (t: Throwable) {
            DiagnosticsLog.log("AACP", "BR/EDR L2CAP create failed: ${t.message}")
            return false
        }

        return try {
            sock.connect()
            aacpSocket = sock
            aacpOut = sock.outputStream
            framer.reset()
            headEngine.reset()

            val guessed = AirPodsModels.guessByName(device.name)
            PodsRepository.onConnected(device.name ?: guessed.shortName, device.address, guessed)

            // Real Apple AAP initialization sequence (matches LibrePods AirPodsService)
            send(AacpPacketCodec.handshakePacket())
            send(AacpPacketCodec.setFeatureFlagsPacket())
            send(AacpPacketCodec.requestNotificationsPacket())
            send(AacpPacketCodec.enableEqCapabilityPacket())
            send(AacpPacketCodec.requestProximityKeysPacket())

            // Attach companion ATT channel on PSM 0x001F (best-effort)
            attConnectJob?.cancel()
            attConnectJob = scope.launch { attachAttBestEffort(adapter, device) }

            readLoop(sock.inputStream)
            true
        } catch (t: Throwable) {
            DiagnosticsLog.log("AACP", "Session dropped (${device.name}): ${t.message}")
            false
        } finally {
            attConnectJob?.cancel()
            attConnectJob = null
            attEngine.detach()
            PodsRepository.onAttStateChanged(false)
            closeAacp()
            if (PodsRepository.state.value.isConnected && !PodsRepository.state.value.previewDemoMode) {
                PodsRepository.onDisconnected()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun attachAttBestEffort(adapter: BluetoothAdapter, device: BluetoothDevice) {
        try {
            val attSock = ClassicL2capSocketFactory.createBrEdrL2capSocket(
                adapter = adapter,
                device = device,
                psm = ClassicL2capSocketFactory.PSM_ATT,
                uuid = ParcelUuid(APPLE_ATT_UUID),
            )
            attSock.connect()
            attEngine.attach(attSock)
            PodsRepository.onAttStateChanged(true)
            attEngine.enableNotifications()
            attEngine.read(AttHandle.TRANSPARENCY)?.let { data ->
                AttStructs.decodeTransparency(data)?.let {
                    PodsRepository.updateTransparency(it, fromRemote = true)
                }
            }
            attEngine.read(AttHandle.HEARING_AID)?.let { data ->
                val currentEnabled = PodsRepository.state.value.hearingAidConfig.enabled
                AttStructs.decodeHearingAid(data, currentEnabled = currentEnabled)?.let {
                    PodsRepository.updateHearingAid(it, rawTemplate = data, fromRemote = true)
                }
            }
        } catch (t: Throwable) {
            DiagnosticsLog.log("ATT", "Optional PSM 0x001F unavailable: ${t.message}")
            PodsRepository.onAttStateChanged(false)
        }
    }

    private fun readLoop(input: InputStream) {
        val chunk = ByteArray(1024)
        while (aacpSocket?.isConnected == true) {
            val read = input.read(chunk)
            if (read <= 0) break
            val frames = framer.feed(chunk, read)
            for (frame in frames) {
                handleFrame(frame)
            }
        }
    }

    private fun handleFrame(frame: ByteArray) {
        if (frame.size < 6 || frame[0] != AacpOpcodes.HEADER_BYTE_0) return
        when (val opcode = frame[4]) {
            AacpOpcodes.BATTERY_INFO -> {
                val payload = frame.copyOfRange(6, frame.size)
                val readings = AacpPacketCodec.decodeBattery(payload)
                if (readings.isNotEmpty()) PodsRepository.updateBatteries(readings)
            }

            AacpOpcodes.EAR_DETECTION -> {
                val payload = frame.copyOfRange(6, frame.size)
                AacpPacketCodec.decodeEarDetection(payload)?.let { PodsRepository.updateEarDetection(it) }
            }

            AacpOpcodes.CONTROL_COMMAND -> {
                val cmd = AacpPacketCodec.decodeControlCommand(frame) ?: return
                PodsRepository.applyRemoteControlCommand(cmd.identifier, cmd.value)
            }

            AacpOpcodes.INFORMATION -> {
                AacpPacketCodec.decodeInformationPacket(frame)?.let { info ->
                    PodsRepository.onDeviceInfoReceived(info)
                }
            }

            AacpOpcodes.PROXIMITY_KEYS_RSP -> {
                val keys = AacpPacketCodec.decodeProximityKeysResponse(frame)
                if (keys.isNotEmpty()) {
                    bleScanner.setProximityKeys(
                        irkBytes = keys[ProximityKeyType.IRK],
                        encKeyBytes = keys[ProximityKeyType.ENC_KEY],
                    )
                    DiagnosticsLog.log("BLE", "Stored proximity keys: ${keys.keys}")
                }
            }

            AacpOpcodes.CONNECTED_DEVICES -> {
                val peers = AacpPacketCodec.decodeConnectedDevices(frame)
                PodsRepository.onConnectedPeersUpdated(peers)
            }

            AacpOpcodes.HEAD_TRACKING -> {
                headEngine.processPacket(frame)?.let { sample ->
                    PodsRepository.onHeadOrientation(sample)
                }
            }

            AacpOpcodes.CUSTOM_EQ -> {
                HardwareCustomEq.fromPacket(frame)?.let {
                    PodsRepository.updateHardwareEq(it, fromRemote = true)
                }
            }

            AacpOpcodes.CONVERSATION_AWARENESS -> {
                val status = AacpPacketCodec.decodeConversationAwareness(frame) ?: return
                DiagnosticsLog.log("CA", "Conversation awareness status=$status")
                onConversationAwareness?.invoke(status)
            }

            AacpOpcodes.STEM_PRESS -> {
                val parsed = AacpPacketCodec.decodeStemPress(frame) ?: return
                DiagnosticsLog.log("Stem", "Stem press ${parsed.first} on ${parsed.second}")
                PodsRepository.onStemPress(parsed.first, parsed.second)
            }

            AacpOpcodes.AUDIO_SOURCE -> {
                val parsed = AacpPacketCodec.decodeAudioSource(frame) ?: return
                DiagnosticsLog.log("AACP", "Audio source ${parsed.first} type=${parsed.second}")
            }

            AacpOpcodes.SMART_ROUTING_RESP -> {
                val parsed = AacpPacketCodec.decodeSmartRoutingPeerType(frame) ?: return
                DiagnosticsLog.log("AACP", "Smart routing peer ${parsed.first} type=${parsed.second}")
            }

            AacpOpcodes.HEADPHONE_ACCOMMODATION -> {
                val parsed = AacpPacketCodec.decodeHeadphoneAccommodation(frame) ?: return
                DiagnosticsLog.log("EQ", "Headphone accommodation phone=${parsed.phoneEnabled} media=${parsed.mediaEnabled}")
            }

            else -> DiagnosticsLog.log("AACP", "Unhandled opcode 0x${(opcode.toInt() and 0xFF).toString(16)} (${frame.size}B)")
        }
    }

    private fun closeAacp() {
        runCatching { aacpOut?.close() }
        runCatching { aacpSocket?.close() }
        aacpOut = null
        aacpSocket = null
    }
}
