package com.podspaw.protocol

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.DisconnectReason
import com.podspaw.data.PodsRepository
import com.podspaw.data.StemPressAction
import com.podspaw.service.PodsService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

object StemPressActionWire {
    fun toCode(action: StemPressAction): Int = when (action) {
        StemPressAction.NOISE_CONTROL -> 0x01
        StemPressAction.DIGITAL_ASSISTANT -> 0x05
    }

    fun fromCode(code: Int): StemPressAction? = when (code) {
        1 -> StemPressAction.NOISE_CONTROL
        2, 5 -> StemPressAction.DIGITAL_ASSISTANT
        else -> null
    }
}

/**
 * Classic BR/EDR L2CAP AirPods client:
 * - **AACP (`PSM 0x1001`)** framed via [AacpStreamFramer] for battery, ear detection, listening mode,
 *   device info (`0x1D`), proximity keys (`0x31`), head tracking (`0x17`),
 *   custom EQ (`0x63`), and rename (`0x1A`).
 * - **BLE Proximity** via [BleProximityScanner] for lid-open & pre-connection battery telemetry.
 */
class BluetoothAacpClient(
    private val context: Context,
    private val onConversationAwareness: ((Byte) -> Unit)? = null,
    private val onInEarWhileAudioDisconnected: ((BluetoothDevice) -> Unit)? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val framer = AacpStreamFramer()
    private val headEngine = HeadGestureEngine(
        isGestureDetectionEnabled = { PodsRepository.state.value.controls.headGesturesEnabled },
        onGesture = { gesture -> PodsRepository.onHeadGesture(gesture) },
    )
    private val bleScanner = BleProximityScanner(context) { status -> PodsRepository.onBleProximityUpdate(status) }

    private val connectLock = Any()
    private val sessionCounter = AtomicLong(0L)
    @Volatile private var activeSessionToken: Long = 0L
    private val connectionRunner = BoundedConnectionRunner(
        scope = scope,
        maxAttempts = MAX_CONNECT_ATTEMPTS,
        initialBackoffMs = INITIAL_RETRY_BACKOFF_MS,
        maxBackoffMs = MAX_RETRY_BACKOFF_MS,
        onExhausted = { address, attempts ->
            DiagnosticsLog.log("AACP", "Bounded retries exhausted ($attempts/$MAX_CONNECT_ATTEMPTS) for $address; staying idle")
        },
    )
    private var initJob: Job? = null
    private var headTrackingFallbackJob: Job? = null
    @Volatile private var hasReceivedProximityKeys: Boolean = false
    @Volatile private var primaryPodIsRight: Boolean = false
    @Volatile private var headTrackingActive: Boolean = false
    @Volatile private var headTrackingSensorPackets: Int = 0
    @Volatile private var headTrackingDebugLogged: Int = 0
    @Volatile private var sentLegacyHeadTracking: Boolean = false
    private val packetWriter = AacpPacketWriter(
        scope = scope,
        onWriteError = { t -> DiagnosticsLog.log("AACP", "Send failed: ${t.message}") },
    )
    @Volatile private var aacpSocket: BluetoothSocket? = null
    @Volatile private var aacpOut: OutputStream? = null
    @Volatile private var sessionVisible: Boolean = true
    @Volatile private var currentDevice: BluetoothDevice? = null
    @Volatile private var requestedSilentProbe: Boolean = false
    private var stashedReadings: List<BatteryReading>? = null
    private var stashedEar: EarDetectionState? = null
    private var stashedDeviceInfo: AirPodsDeviceInfo? = null
    private val stashedControlCommands = LinkedHashMap<ControlCommandId, ByteArray>()
    private var stashedHardwareEq: HardwareCustomEq? = null

    val activeDeviceAddress: String?
        get() = connectionRunner.currentAddress

    companion object {
        val APPLE_AAP_UUID: UUID = UUID.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a")
        const val MAX_CONNECT_ATTEMPTS = BoundedConnectionRunner.DEFAULT_MAX_ATTEMPTS
        const val INITIAL_RETRY_BACKOFF_MS = BoundedConnectionRunner.DEFAULT_INITIAL_BACKOFF_MS
        const val MAX_RETRY_BACKOFF_MS = BoundedConnectionRunner.DEFAULT_MAX_BACKOFF_MS

        fun hasBluetoothConnectPermission(context: Context): Boolean {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED
        }

        fun isAirPodsCandidate(name: String?, uuids: Collection<UUID>?): Boolean {
            val hasAap = uuids?.any { it == APPLE_AAP_UUID } == true
            val nameHit = name?.contains("AirPods", ignoreCase = true) == true
            return hasAap || nameHit
        }

        @SuppressLint("MissingPermission")
        fun isAirPodsDevice(device: BluetoothDevice): Boolean {
            val uuids = runCatching { device.uuids?.mapNotNull { it.uuid } }.getOrNull()
            val name = runCatching { device.name }.getOrNull()
            return isAirPodsCandidate(name = name, uuids = uuids)
        }
    }

    /**
     * Triggers a bounded, deduplicated L2CAP connection sequence for [device].
     * Returns `true` if a new connection sequence started, or `false` if filtered out,
     * missing permission/adapter, or deduplicated against an already-active attempt/session.
     */
    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice, silentProbe: Boolean = false): Boolean {
        if (!hasBluetoothConnectPermission(context)) {
            DiagnosticsLog.log("AACP", "Connect skipped: BLUETOOTH_CONNECT not granted")
            if (!silentProbe) reportDisconnectedIfNotDemo(DisconnectReason.MISSING_PERMISSION)
            return false
        }
        if (!isAirPodsDevice(device)) return false
        val manager = context.getSystemService(BluetoothManager::class.java)
        val adapter = manager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            if (!silentProbe) reportDisconnectedIfNotDemo(DisconnectReason.BLUETOOTH_OFF)
            return false
        }

        val address = device.address ?: return false
        // If switching to a different AirPods address, abort the previous blocking socket first
        // so the superseded session cannot clobber the new socket or overwrite state on exit.
        val normalized = BoundedConnectionRunner.normalizeAddress(address)
        synchronized(connectLock) {
            val existingAddr = connectionRunner.currentAddress
            if (existingAddr != null && existingAddr != normalized) {
                activeSessionToken = sessionCounter.incrementAndGet()
                initJob?.cancel()
                initJob = null
                resetHeadTrackingState()
                closeAacp()
            } else if (!silentProbe && existingAddr == normalized) {
                requestedSilentProbe = false
                if (aacpSocket?.isConnected == true && !sessionVisible) {
                    sessionVisible = true
                    val model = PodsRepository.resolveInitialModel(device.address, device.name)
                    PodsRepository.onConnected(device.name ?: model.shortName, device.address, model)
                    replaySilentStashLocked()
                    DiagnosticsLog.log("AACP", "Promoted silent AACP probe to visible Connected ($address)")
                    send(AacpPacketCodec.requestNotificationsPacket())
                    return true
                }
            }
        }
        requestedSilentProbe = silentProbe
        val started = connectionRunner.triggerConnect(address) { attempt ->
            val silentAttempt = requestedSilentProbe
            if (silentAttempt && attempt > 1) {
                // Silent background ACL probes do not retry if the brief ACL already dropped.
                return@triggerConnect true
            }
            DiagnosticsLog.log(
                "AACP",
                "Connect attempt $attempt/$MAX_CONNECT_ATTEMPTS ($address, silent=$silentAttempt)",
            )
            tryConnectAndPump(adapter, device, initiallySilent = silentAttempt)
        }
        if (!started) {
            DiagnosticsLog.log("AACP", "Deduplicated concurrent connect trigger for $address")
        }
        return started
    }

    /**
     * One-shot check of permission, Bluetooth adapter state, and bonded AirPods,
     * starting BLE proximity scanning for pre-L2CAP lid/battery telemetry when permitted.
     */
    @SuppressLint("MissingPermission")
    fun evaluateInitialConnectionState() {
        if (!PodsService.hasBluetoothPermissions(context)) {
            bleScanner.stop()
            reportDisconnectedIfNotDemo(DisconnectReason.MISSING_PERMISSION)
            return
        }
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            bleScanner.stop()
            reportDisconnectedIfNotDemo(DisconnectReason.BLUETOOTH_OFF)
            return
        }
        bleScanner.start()
        if (findPairedAirPods(adapter) == null) {
            reportDisconnectedIfNotDemo(DisconnectReason.NO_PAIRED_DEVICE)
        }
    }

    /**
     * Cancels any active retry window or live session (optionally scoped to [deviceAddress])
     * and stays idle without restarting polling.
     */
    fun cancel(deviceAddress: String? = null, stopBle: Boolean = false) {
        val currentAddr = connectionRunner.currentAddress
        val matchesScope = deviceAddress == null ||
            currentAddr == null ||
            currentAddr.equals(deviceAddress, ignoreCase = true)
        connectionRunner.cancel(deviceAddress)
        if (matchesScope) {
            synchronized(connectLock) {
                activeSessionToken = sessionCounter.incrementAndGet()
                initJob?.cancel()
                initJob = null
                resetHeadTrackingState()
                closeAacp()
            }
            if (stopBle) bleScanner.stop()
        }
    }

    /**
     * Reconnects AACP L2CAP only to a [device] that already has an active A2DP/HFP audio profile.
     * Never scans bonded devices to open an orphan L2CAP link while audio stays on the speaker.
     */
    @SuppressLint("MissingPermission")
    fun reconnectDevice(device: BluetoothDevice) {
        if (!PodsService.hasBluetoothPermissions(context)) {
            bleScanner.stop()
            reportDisconnectedIfNotDemo(DisconnectReason.MISSING_PERMISSION)
            return
        }
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            bleScanner.stop()
            reportDisconnectedIfNotDemo(DisconnectReason.BLUETOOTH_OFF)
            return
        }
        cancel(deviceAddress = null, stopBle = false)
        bleScanner.restart()
        connect(device)
    }

    fun onBluetoothOff() {
        cancel(deviceAddress = null, stopBle = true)
        reportDisconnectedIfNotDemo(DisconnectReason.BLUETOOTH_OFF)
    }

    @SuppressLint("MissingPermission")
    fun findPairedAirPods(): BluetoothDevice? {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        return findPairedAirPods(adapter)
    }

    @SuppressLint("MissingPermission")
    private fun findPairedAirPods(adapter: BluetoothAdapter): BluetoothDevice? {
        if (!adapter.isEnabled) return null
        return runCatching {
            adapter.bondedDevices?.firstOrNull { device -> isAirPodsDevice(device) }
        }.onFailure { t ->
            DiagnosticsLog.log("AACP", "Bonded device scan failed: ${t.message}")
        }.getOrNull()
    }

    private fun reportDisconnectedIfNotDemo(reason: DisconnectReason) {
        val current = PodsRepository.state.value
        if (current.previewDemoMode) return
        if (current.isConnected ||
            current.connectionState != com.podspaw.data.ConnectionState.DISCONNECTED ||
            current.disconnectReason != reason
        ) {
            PodsRepository.onDisconnected(reason)
        }
    }

    fun stop() {
        cancel(deviceAddress = null, stopBle = true)
    }

    fun send(packet: ByteArray): Boolean {
        if (packet.size >= 5 && packet[0] == AacpOpcodes.HEADER_BYTE_0) {
            when (val opcode = packet[4]) {
                AacpOpcodes.CONTROL_COMMAND -> {
                    val cmdByte = if (packet.size >= 7) packet[6] else 0
                    val cmdName = if (packet.size >= 7) ControlCommandId.fromCode(cmdByte)?.name ?: "UNKNOWN" else "SHORT"
                    Log.d(
                        "PodsPawAACP",
                        "TX CONTROL_COMMAND $cmdName (0x${(cmdByte.toInt() and 0xFF).toString(16)}): ${packet.toHexShort()}",
                    )
                }
                AacpOpcodes.HEAD_TRACKING -> {
                    Log.d("PodsPawAACP", "TX HEAD_TRACKING (${packet.size}B): ${packet.toHexShort()}")
                }
                else -> {
                    Log.d(
                        "PodsPawAACP",
                        "TX opcode=0x%02X (${packet.size}B): ${packet.toHexShort(48)}".format(opcode),
                    )
                }
            }
        }
        return packetWriter.enqueue(packet)
    }

    fun setHeadTracking(enabled: Boolean) {
        headTrackingFallbackJob?.cancel()
        headTrackingFallbackJob = null
        headEngine.reset()
        headTrackingDebugLogged = 0
        headTrackingSensorPackets = 0

        if (enabled) {
            headTrackingActive = true
            sentLegacyHeadTracking = false
            val sessionToken = activeSessionToken
            Log.d("PodsPawAACP", "Head tracking start (alternate packet first, session=$sessionToken)")
            send(AacpPacketCodec.alternateStartHeadTrackingPacket())
            headTrackingFallbackJob = scope.launch {
                delay(1000L)
                if (activeSessionToken != sessionToken || !headTrackingActive) return@launch
                if (headTrackingSensorPackets == 0 && aacpSocket?.isConnected == true) {
                    sentLegacyHeadTracking = true
                    Log.d("PodsPawAACP", "No HEAD_TRACKING sensor frames after 1s; trying legacy start packet")
                    send(AacpPacketCodec.startHeadTrackingPacket())
                }
            }
        } else {
            headTrackingActive = false
            Log.d("PodsPawAACP", "Head tracking stop (sentLegacy=$sentLegacyHeadTracking)")
            send(AacpPacketCodec.alternateStopHeadTrackingPacket())
            if (sentLegacyHeadTracking) {
                send(AacpPacketCodec.stopHeadTrackingPacket())
                sentLegacyHeadTracking = false
            }
        }
    }

    private fun resetHeadTrackingState() {
        headTrackingFallbackJob?.cancel()
        headTrackingFallbackJob = null
        headTrackingActive = false
        headTrackingSensorPackets = 0
        headTrackingDebugLogged = 0
        sentLegacyHeadTracking = false
        headEngine.reset()
    }

    @SuppressLint("MissingPermission")
    private suspend fun tryConnectAndPump(
        adapter: BluetoothAdapter,
        device: BluetoothDevice,
        initiallySilent: Boolean = false,
    ): Boolean {
        val sessionToken = sessionCounter.incrementAndGet()
        activeSessionToken = sessionToken
        synchronized(connectLock) {
            clearSilentStashLocked()
            sessionVisible = !initiallySilent
            currentDevice = device
        }
        val initialModel = PodsRepository.resolveInitialModel(device.address, device.name)
        if (sessionVisible) {
            PodsRepository.onConnecting(device.name ?: initialModel.shortName, device.address, initialModel)
        }
        var localSock: BluetoothSocket? = null
        var established = false

        return try {
            val sock = ClassicL2capSocketFactory.createBrEdrL2capSocket(
                adapter = adapter,
                device = device,
                psm = ClassicL2capSocketFactory.PSM_AACP,
                uuid = ParcelUuid(APPLE_AAP_UUID),
            )
            localSock = sock
            synchronized(connectLock) {
                if (activeSessionToken != sessionToken) {
                    runCatching { sock.close() }
                    return false
                }
                aacpSocket = sock
            }
            sock.connect()
            established = true
            val out = sock.outputStream
            synchronized(connectLock) {
                if (activeSessionToken != sessionToken) {
                    runCatching { out.close() }
                    runCatching { sock.close() }
                    return false
                }
                aacpOut = out
                packetWriter.attach(out)
            }
            framer.reset()
            headEngine.reset()
            hasReceivedProximityKeys = false

            if (!requestedSilentProbe) {
                sessionVisible = true
            }
            if (sessionVisible) {
                PodsRepository.onConnected(device.name ?: initialModel.shortName, device.address, initialModel)
            }
            bleScanner.start()

            // Paced Apple AAP initialization sequence (matches LibrePods AirPodsService).
            // Sending feature flags / notifications / proximity keys immediately after handshake
            // without spacing causes AirPods (especially Pro 3) to drop them silently.
            Log.d("PodsPawAACP", "TX handshake (session=$sessionToken)")
            send(AacpPacketCodec.handshakePacket())
            initJob?.cancel()
            initJob = scope.launch {
                try {
                    delay(200L)
                    if (activeSessionToken != sessionToken || aacpSocket?.isConnected != true) return@launch
                    Log.d("PodsPawAACP", "TX setFeatureFlags (0xD7)")
                    send(AacpPacketCodec.setFeatureFlagsPacket())
                    delay(200L)
                    if (activeSessionToken != sessionToken || aacpSocket?.isConnected != true) return@launch
                    Log.d("PodsPawAACP", "TX requestNotifications")
                    send(AacpPacketCodec.requestNotificationsPacket())
                    delay(200L)
                    if (activeSessionToken != sessionToken || aacpSocket?.isConnected != true) return@launch
                    Log.d("PodsPawAACP", "TX enableEqCapability")
                    send(AacpPacketCodec.enableEqCapabilityPacket())
                    delay(200L)
                    if (activeSessionToken != sessionToken || aacpSocket?.isConnected != true) return@launch
                    Log.d("PodsPawAACP", "TX requestProximityKeys")
                    send(AacpPacketCodec.requestProximityKeysPacket())
                    delay(150L)
                    if (activeSessionToken == sessionToken && aacpSocket?.isConnected == true) {
                        val c = PodsRepository.state.value.controls
                        if (c.allowOffListeningMode) {
                            Log.d("PodsPawAACP", "TX allowOffOption (0x34 = 0x01)")
                            send(AacpPacketCodec.encodeAllowOffOption(true))
                            delay(100L)
                        }
                        val longCust = c.leftPressAndHold != StemPressAction.NOISE_CONTROL ||
                            c.rightPressAndHold != StemPressAction.NOISE_CONTROL
                        if (longCust && activeSessionToken == sessionToken && aacpSocket?.isConnected == true) {
                            Log.d(
                                "PodsPawAACP",
                                "TX stem customization (L=${c.leftPressAndHold}, R=${c.rightPressAndHold})",
                            )
                            send(
                                AacpPacketCodec.encodeClickHoldMode(
                                    rightMode = StemPressActionWire.toCode(c.rightPressAndHold),
                                    leftMode = StemPressActionWire.toCode(c.leftPressAndHold),
                                ),
                            )
                            delay(100L)
                            if (activeSessionToken == sessionToken && aacpSocket?.isConnected == true) {
                                send(AacpPacketCodec.encodeStemConfig(longCustomized = true))
                            }
                        }
                    }

                    // Follow-up pass so SET_FEATURE_FLAGS (0x4D) and notifications stick reliably
                    // (needed for Adaptive mode & Conversation Awareness).
                    delay(2500L)
                    if (activeSessionToken != sessionToken || aacpSocket?.isConnected != true) return@launch
                    val cur = PodsRepository.state.value
                    val missingBattery = !cur.leftBattery.isAvailable && !cur.rightBattery.isAvailable && !cur.caseBattery.isAvailable
                    Log.d("PodsPawAACP", "TX init pass 2 (missingBattery=$missingBattery, keys=$hasReceivedProximityKeys)")
                    send(AacpPacketCodec.setFeatureFlagsPacket())
                    delay(150L)
                    if (activeSessionToken != sessionToken || aacpSocket?.isConnected != true) return@launch
                    send(AacpPacketCodec.requestNotificationsPacket())
                    if (!hasReceivedProximityKeys) {
                        delay(150L)
                        if (activeSessionToken != sessionToken || aacpSocket?.isConnected != true) return@launch
                        send(AacpPacketCodec.requestProximityKeysPacket())
                    }
                } catch (ce: CancellationException) {
                    throw ce
                }
            }

            readLoop(sock.inputStream)
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            DiagnosticsLog.log("AACP", "Session dropped (${device.name}): ${t.message}")
            established
        } finally {
            var wasVisible = false
            val isCurrentSession = synchronized(connectLock) {
                if (activeSessionToken == sessionToken) {
                    wasVisible = sessionVisible
                    sessionVisible = true
                    currentDevice = null
                    clearSilentStashLocked()
                    initJob?.cancel()
                    initJob = null
                    resetHeadTrackingState()
                    closeAacp(expectedSocket = localSock)
                    true
                } else {
                    runCatching { localSock?.close() }
                    false
                }
            }
            if (isCurrentSession && wasVisible) {
                if (!PodsRepository.state.value.previewDemoMode) {
                    val reason = when {
                        !PodsService.hasBluetoothPermissions(context) -> DisconnectReason.MISSING_PERMISSION
                        !adapter.isEnabled -> DisconnectReason.BLUETOOTH_OFF
                        established -> DisconnectReason.NONE
                        else -> DisconnectReason.CONNECTION_FAILED
                    }
                    PodsRepository.onDisconnected(reason)
                }
            }
        }
    }

    private fun readLoop(input: InputStream) {
        val chunk = ByteArray(1024)
        while (aacpSocket?.isConnected == true) {
            val read = input.read(chunk)
            if (read <= 0) break
            var frames = framer.feed(chunk, read)
            // Classic L2CAP BluetoothSocket delivers one complete SDU per read().
            // Flush any trailing variable-length packet left in the framer so it is
            // never trapped waiting for the next frame's header.
            if (read in 6 until chunk.size &&
                chunk[0] == 0x04.toByte() && chunk[1] == 0x00.toByte() &&
                chunk[2] == 0x04.toByte() && chunk[3] == 0x00.toByte()
            ) {
                val flushed = framer.flush()
                if (flushed.isNotEmpty()) {
                    frames = if (frames.isEmpty()) flushed else frames + flushed
                }
            }
            for (frame in frames) {
                handleIncomingFrame(frame)
            }
        }
    }

    internal fun handleIncomingFrame(frame: ByteArray) {
        if (frame.size < 6 || frame[0] != AacpOpcodes.HEADER_BYTE_0) return
        when (val opcode = frame[4]) {
            AacpOpcodes.BATTERY_INFO -> {
                val payload = frame.copyOfRange(6, frame.size)
                AacpPacketCodec.decodeBatteryPrimaryComponent(payload)?.let { primary ->
                    primaryPodIsRight = (primary == BatteryComponent.RIGHT)
                }
                val readings = AacpPacketCodec.decodeBattery(payload)
                Log.d("PodsPawAACP", "RX BATTERY_INFO (${frame.size}B): ${frame.toHexShort()} -> $readings")
                if (readings.isNotEmpty()) {
                    if (sessionVisible) {
                        PodsRepository.updateBatteries(readings)
                    } else {
                        synchronized(connectLock) { stashedReadings = readings }
                    }
                }
            }

            AacpOpcodes.EAR_DETECTION -> {
                val payload = frame.copyOfRange(6, frame.size)
                Log.d("PodsPawAACP", "RX EAR_DETECTION (${frame.size}B, primaryRight=$primaryPodIsRight): ${frame.toHexShort()}")
                AacpPacketCodec.decodeEarDetection(payload, primaryIsRight = primaryPodIsRight)?.let { ear ->
                    if (sessionVisible) {
                        PodsRepository.updateEarDetection(ear)
                    } else {
                        synchronized(connectLock) { stashedEar = ear }
                        if (AacpPacketCodec.hasBudOutOfCaseOrInEar(payload)) {
                            val dev = currentDevice
                            if (dev != null) {
                                DiagnosticsLog.log(
                                    "AACP",
                                    "Bud out-of-case/in-ear detected on silent ACL link (${dev.address}); requesting A2DP audio connect",
                                )
                                onInEarWhileAudioDisconnected?.invoke(dev)
                            }
                        }
                    }
                }
            }

            AacpOpcodes.CONTROL_COMMAND -> {
                val cmd = AacpPacketCodec.decodeControlCommand(frame) ?: return
                Log.d(
                    "PodsPawAACP",
                    "RX CONTROL_COMMAND ${cmd.identifier} (0x${(cmd.rawId.toInt() and 0xFF).toString(16)}): ${frame.toHexShort()}",
                )
                if (sessionVisible) {
                    PodsRepository.applyRemoteControlCommand(cmd.identifier, cmd.value)
                } else {
                    synchronized(connectLock) { stashedControlCommands[cmd.identifier] = cmd.value }
                }
            }

            AacpOpcodes.INFORMATION -> {
                Log.d("PodsPawAACP", "RX INFORMATION (${frame.size}B): ${frame.toHexShort(64)}")
                AacpPacketCodec.decodeInformationPacket(frame)?.let { info ->
                    if (sessionVisible) {
                        PodsRepository.onDeviceInfoReceived(info)
                    } else {
                        synchronized(connectLock) { stashedDeviceInfo = info }
                        PodsRepository.cacheConfirmedModel(currentDevice?.address, info.modelNumber)
                    }
                }
            }

            AacpOpcodes.PROXIMITY_KEYS_RSP -> {
                val keys = AacpPacketCodec.decodeProximityKeysResponse(frame)
                if (keys.isNotEmpty()) {
                    hasReceivedProximityKeys = true
                    bleScanner.setProximityKeys(
                        irkBytes = keys[ProximityKeyType.IRK],
                        encKeyBytes = keys[ProximityKeyType.ENC_KEY],
                    )
                    Log.d("PodsPawAACP", "RX PROXIMITY_KEYS_RSP: stored ${keys.keys}")
                    DiagnosticsLog.log("BLE", "Stored proximity keys: ${keys.keys}")
                }
            }

            AacpOpcodes.HEAD_TRACKING -> {
                if (!headTrackingActive || !AacpPacketCodec.isHeadTrackingSensorFrame(frame) || frame.size !in 70..96) {
                    if (headTrackingDebugLogged < 5) {
                        headTrackingDebugLogged++
                        Log.d(
                            "PodsPawAACP",
                            "RX HEAD_TRACKING meta/ignored (active=$headTrackingActive, ${frame.size}B): ${frame.toHexShort(24)}",
                        )
                    }
                    return
                }
                if (headTrackingDebugLogged < 5) {
                    headTrackingDebugLogged++
                    Log.d("PodsPawAACP", "RX HEAD_TRACKING sensor (${frame.size}B): ${frame.toHexShort(24)}")
                }
                headEngine.processPacket(frame)?.let { sample ->
                    headTrackingSensorPackets++
                    PodsRepository.onHeadOrientation(sample)
                }
            }

            AacpOpcodes.CUSTOM_EQ -> {
                Log.d("PodsPawAACP", "RX CUSTOM_EQ (${frame.size}B): ${frame.toHexShort(64)}")
                HardwareCustomEq.fromPacket(frame)?.let { eq ->
                    if (sessionVisible) {
                        PodsRepository.updateHardwareEq(eq, fromRemote = true)
                    } else {
                        synchronized(connectLock) { stashedHardwareEq = eq }
                    }
                }
            }

            AacpOpcodes.CONVERSATION_AWARENESS -> {
                val status = AacpPacketCodec.decodeConversationAwareness(frame) ?: return
                Log.d("PodsPawAACP", "RX CONVERSATION_AWARENESS (${frame.size}B): ${frame.toHexShort()} status=$status")
                if (sessionVisible) {
                    DiagnosticsLog.log("CA", "Conversation awareness status=$status")
                    onConversationAwareness?.invoke(status)
                }
            }

            AacpOpcodes.STEM_PRESS -> {
                Log.d("PodsPawAACP", "RX STEM_PRESS (${frame.size}B): ${frame.toHexShort(64)}")
                if (!sessionVisible) return
                val parsed = AacpPacketCodec.decodeStemPress(frame) ?: return
                DiagnosticsLog.log("Stem", "Stem press ${parsed.first} on ${parsed.second}")
                PodsRepository.onStemPress(parsed.first, parsed.second)
            }

            AacpOpcodes.FEATURES_ACK -> {
                Log.d("PodsPawAACP", "RX FEATURES_ACK 0x2B (${frame.size}B): ${frame.toHexShort(48)}")
            }

            AacpOpcodes.HOST_CAPABILITIES_RSP -> {
                Log.d("PodsPawAACP", "RX HOST_CAPABILITIES_RSP 0x4E (${frame.size}B): ${frame.toHexShort(48)}")
            }

            else -> {
                Log.d(
                    "PodsPawAACP",
                    "RX UNHANDLED 0x${(opcode.toInt() and 0xFF).toString(16)} (${frame.size}B): ${frame.toHexShort(64)}",
                )
                DiagnosticsLog.log("AACP", "Unhandled opcode 0x${(opcode.toInt() and 0xFF).toString(16)} (${frame.size}B)")
            }
        }
    }

    private fun ByteArray.toHexShort(maxBytes: Int = size): String {
        val count = minOf(size, maxBytes)
        return buildString(count * 3) {
            for (i in 0 until count) {
                if (i > 0) append(' ')
                append("%02X".format(this@toHexShort[i]))
            }
        }
    }

    private fun clearSilentStashLocked() {
        stashedReadings = null
        stashedEar = null
        stashedDeviceInfo = null
        stashedControlCommands.clear()
        stashedHardwareEq = null
    }

    private fun replaySilentStashLocked() {
        stashedDeviceInfo?.let { PodsRepository.onDeviceInfoReceived(it) }
        stashedReadings?.let { if (it.isNotEmpty()) PodsRepository.updateBatteries(it) }
        stashedControlCommands.forEach { (id, value) ->
            PodsRepository.applyRemoteControlCommand(id, value)
        }
        stashedHardwareEq?.let { PodsRepository.updateHardwareEq(it, fromRemote = true) }
        stashedEar?.let { PodsRepository.updateEarDetection(it) }
        clearSilentStashLocked()
    }

    private fun closeAacp(expectedSocket: BluetoothSocket? = null) {
        if (expectedSocket != null && aacpSocket !== expectedSocket) {
            runCatching { expectedSocket.close() }
            return
        }
        packetWriter.detach()
        runCatching { aacpOut?.close() }
        runCatching { aacpSocket?.close() }
        aacpOut = null
        aacpSocket = null
    }
}
