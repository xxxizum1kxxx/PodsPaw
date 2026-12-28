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
    private val onPosition: (BluetoothDevice, Boolean, Boolean) -> Unit = { _, _, _ -> },
    private val onProximity: (BleProximityStatus) -> Unit = { PodsRepository.onBleProximityUpdate(it) },
    private val onAnswered: (String) -> Unit = {},
    private val onEnded: (String) -> Unit = {},
    onLidUnknown: (String) -> Unit = PodsRepository::onLidUnknown,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val headEngine = HeadGestureEngine(
        isGestureDetectionEnabled = { PodsRepository.state.value.controls.headGesturesEnabled },
        onGesture = { gesture -> PodsRepository.onHeadGesture(gesture) },
    )
    private val bleScanner = BleProximityScanner(context, onLidUnknown, onProximity)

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
    private val proximityKeys = ProximityKeySession()
    @Volatile private var primaryPodIsRight: Boolean = false
    private var sides = EarSideResolver()
    private var sideTimeout: Job? = null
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
    private var lastValidBox: Pair<BatteryReading, Long>? = null
    private val stashedReadings = mutableMapOf<BatteryComponent, Pair<BatteryReading, Long>>()
    private var publication = ReadPublication()

    fun onScanVisibilityChanged(visible: Boolean) = bleScanner.onVisibilityChanged(visible)

    internal fun canRecognizeNearby(address: String): Boolean = bleScanner.canRecognize(address)

    fun refreshVisibility(address: String) {
        synchronized(connectLock) {
            if (currentDevice?.address == address) publishIfReady()
        }
    }
    private var watchdog: Job? = null
    private var stashedEar: EarDetectionState? = null
    private var stashedDeviceInfo: AirPodsDeviceInfo? = null
    private var stashedModelConflict = false
    private val stashedControlCommands = LinkedHashMap<ControlCommandId, ByteArray>()
    private var stashedHardwareEq: HardwareCustomEq? = null

    val activeDeviceAddress: String?
        get() = connectionRunner.currentAddress

    // Queued callbacks and idle timers must not affect a newer socket to the same address.
    internal val readGeneration: Long get() = activeSessionToken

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
    fun connect(
        device: BluetoothDevice,
        silentProbe: Boolean = false,
        showProgress: Boolean = !silentProbe,
    ): Boolean {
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
        bleScanner.select(address)
        val normalized = BoundedConnectionRunner.normalizeAddress(address)
        synchronized(connectLock) {
            val current = connectionRunner.currentAddress
            if (showProgress) PodsRepository.markReading(address)
            if (current == normalized && currentDevice != null) {
                if (!silentProbe) {
                    requestedSilentProbe = false
                    publishIfReady()
                }
                return false
            }
            if (current != null) cancel(current)
            val token = sessionCounter.incrementAndGet()
            activeSessionToken = token
            currentDevice = device
            sessionVisible = false
            publication = ReadPublication()
            primaryPodIsRight = false
            sides = EarSideResolver()
            clearSilentStashLocked()
            requestedSilentProbe = silentProbe
            watchdog?.cancel()
            watchdog = scope.launch {
                delay(8_000)
                synchronized(connectLock) {
                    if (token == activeSessionToken && !publication.answered) {
                        DiagnosticsLog.log("AACP", "session=$token read deadline without valid reply")
                        cancel(address)
                        PodsRepository.finishReading(address, !requestedSilentProbe)
                        onEnded(address)
                    }
                }
            }
            return connectionRunner.triggerConnect(address) {
                DiagnosticsLog.log("AACP", "session=$token read $address silent=$silentProbe")
                tryConnectAndPump(adapter, device, token)
                // The service owns retries. Do not compound its deadline with a second retry loop.
                true
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun publishIfReady() {
        val device = currentDevice ?: return
        val state = PodsRepository.state.value
        if (state.deviceAddress != device.address || state.previewDemoMode) return
        val visible = com.podspaw.PodsPawApplication.hasVisibleActivity
        if (!publication.publish(visible, !requestedSilentProbe || state.bleLidOpen)) return
        val model = PodsRepository.resolveInitialModel(device.address, device.name)
        sessionVisible = true
        watchdog?.cancel()
        val samples = buildList {
            if (stashedReadings[BatteryComponent.CASE]?.first?.isAvailable == false) {
                lastValidBox?.let(::add)
            }
            addAll(stashedReadings.values)
        }
        PodsRepository.onConnected(
            device.name ?: model.shortName, device.address, model, confirmedData = true,
            initialReadings = samples, initialEar = stashedEar, generation = activeSessionToken,
        )
        DiagnosticsLog.log("AACP", "session=$activeSessionToken published foreground=$visible")
        replaySilentStashLocked()
    }

    private fun confirmReply() {
        if (!publication.answered) {
            publication.answer()
            watchdog?.cancel()
            DiagnosticsLog.log("AACP", "session=$activeSessionToken first valid reply")
            currentDevice?.let { onAnswered(it.address) }
        }
        publishIfReady()
    }

    /**
     * One-shot check of permission, Bluetooth adapter state, and bonded AirPods,
     * starting BLE proximity scanning for pre-L2CAP lid/battery telemetry when permitted.
     */
    @SuppressLint("MissingPermission")
    fun evaluateInitialConnectionState() {
        if (PodsRepository.state.value.previewDemoMode) return
        if (!PodsService.hasBluetoothPermissions(context)) {
            bleScanner.stop()
            PodsRepository.stopObservingPairings()
            reportDisconnectedIfNotDemo(DisconnectReason.MISSING_PERMISSION)
            return
        }
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            bleScanner.stop()
            PodsRepository.stopObservingPairings()
            reportDisconnectedIfNotDemo(DisconnectReason.BLUETOOTH_OFF)
            return
        }
        val paired = findPairedAirPods(adapter)
        bleScanner.select(activeDeviceAddress ?: paired?.address)
        bleScanner.start()
        if (paired == null && activeDeviceAddress == null &&
            runCatching { adapter.bondedDevices.none { isAirPodsDevice(it) } }.getOrDefault(false)
        ) {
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
            bleScanner.report()
            synchronized(connectLock) {
                activeSessionToken = sessionCounter.incrementAndGet()
                currentDevice = null
                watchdog?.cancel()
                initJob?.cancel()
                initJob = null
                resetHeadTrackingState()
                closeAacp()
            }
            if (stopBle) bleScanner.stop()
        }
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
            val preferred = com.podspaw.core.settings.AppSettings.lastDeviceAddress.value
            val candidates = adapter.bondedDevices.orEmpty().filter {
                it.address.equals(preferred, true) || isAirPodsDevice(it)
            }
            candidates.firstOrNull { it.address.equals(preferred, true) } ?: candidates.singleOrNull()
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

    fun forget(address: String) = bleScanner.forget(address)

    fun stop() {
        cancel(deviceAddress = null, stopBle = true)
    }

    internal fun sendSetting(
        packet: ByteArray,
        generation: Long,
        completed: (PacketWriteOutcome) -> Unit,
        stillValid: () -> Boolean,
    ): Boolean = packetWriter.enqueueTracked(packet, generation, completed, stillValid)

    fun send(
        packet: ByteArray,
        generation: Long? = null,
        onFailure: (() -> Unit)? = null,
        stillValid: (() -> Boolean)? = null,
    ): Boolean {
        if (packet.size >= 5 && packet[0] == AacpOpcodes.HEADER_BYTE_0) {
            when (val opcode = packet[4]) {
                AacpOpcodes.CONTROL_COMMAND -> {
                    val cmdByte = if (packet.size >= 7) packet[6] else 0
                    val cmdName = if (packet.size >= 7) ControlCommandId.fromCode(cmdByte)?.name ?: "UNKNOWN" else "SHORT"
                    Log.d(
                        "PodsPawAACP",
                        "TX CONTROL_COMMAND $cmdName (0x${(cmdByte.toInt() and 0xFF).toString(16)})",
                    )
                }
                AacpOpcodes.HEAD_TRACKING -> {
                    Log.d("PodsPawAACP", "TX HEAD_TRACKING (${packet.size}B)")
                }
                else -> {
                    Log.d(
                        "PodsPawAACP",
                        "TX opcode=0x%02X (${packet.size}B)".format(opcode),
                    )
                }
            }
        }
        return packetWriter.enqueue(packet, generation, onFailure, stillValid)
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
        sessionToken: Long,
    ): Boolean {
        if (sessionToken != activeSessionToken) return false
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
                packetWriter.attach(out, sessionToken) { sock.close() }
                proximityKeys.clear()
            }
            if (sessionToken != activeSessionToken) return false
            headEngine.reset()
            bleScanner.start()

            // Paced Apple AAP initialization sequence (matches LibrePods AirPodsService).
            // Sending feature flags / notifications / proximity keys immediately after handshake
            // without spacing causes AirPods (especially Pro 3) to drop them silently.
            Log.d("PodsPawAACP", "TX handshake (session=$sessionToken)")
            val initialization = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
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
                    // A status subscription must never rewrite personal controls.

                    // Follow-up pass so SET_FEATURE_FLAGS (0x4D) and notifications stick reliably
                    // (needed for Adaptive mode & Conversation Awareness).
                    delay(2500L)
                    if (activeSessionToken != sessionToken || aacpSocket?.isConnected != true) return@launch
                    val cur = PodsRepository.state.value
                    val missingBattery = !cur.leftBattery.isAvailable && !cur.rightBattery.isAvailable && !cur.caseBattery.isAvailable
                    Log.d("PodsPawAACP", "TX init pass 2 (missingBattery=$missingBattery, keys=${proximityKeys.complete})")
                    send(AacpPacketCodec.setFeatureFlagsPacket())
                    delay(150L)
                    if (activeSessionToken != sessionToken || aacpSocket?.isConnected != true) return@launch
                    send(AacpPacketCodec.requestNotificationsPacket())
                    if (!proximityKeys.complete) {
                        delay(150L)
                        synchronized(connectLock) {
                            if (activeSessionToken != sessionToken || aacpSocket?.isConnected != true) return@launch
                            proximityKeys.missingRequest()?.let {
                                send(it, generation = sessionToken)
                            }
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                }
            }

            synchronized(connectLock) {
                if (sessionToken != activeSessionToken) {
                    initialization.cancel()
                    return false
                }
                send(AacpPacketCodec.handshakePacket())
                initJob = initialization
                initialization.start()
            }
            readLoop(sock.inputStream, sessionToken)
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            DiagnosticsLog.log("AACP", "Session $sessionToken dropped: ${t.message}")
            established
        } finally {
            synchronized(connectLock) {
                if (activeSessionToken == sessionToken) {
                    watchdog?.cancel()
                    currentDevice = null
                    clearSilentStashLocked()
                    initJob?.cancel()
                    initJob = null
                    resetHeadTrackingState()
                    closeAacp(expectedSocket = localSock)
                    PodsRepository.finishReading(device.address, !sessionVisible && !requestedSilentProbe)
                    onEnded(device.address)
                } else {
                    runCatching { localSock?.close() }
                }
            }
        }
    }

    private fun readLoop(input: InputStream, token: Long) {
        val framer = AacpStreamFramer()
        // Android can split a single L2CAP message when the destination is too small.
        val chunk = ByteArray(maxOf(1024, aacpSocket?.maxReceivePacketSize ?: 0))
        while (token == activeSessionToken && aacpSocket?.isConnected == true) {
            val frames = framer.readFrom(input, chunk) ?: break
            for (frame in frames) {
                synchronized(connectLock) {
                    if (token != activeSessionToken) return
                    handleIncomingFrame(frame)
                }
            }
        }
    }

    private fun applyPosition(value: EarDetectionState) {
        if (sessionVisible) PodsRepository.updateEarDetection(value) else stashedEar = value
    }

    private fun resolvePosition(ear: EarDetectionState): EarDetectionState {
        val now = PodsRepository.elapsedMs()
        val resolved = sides.observe(ear, now)
        val end = sides.deadline
        if (end == null) {
            sideTimeout?.cancel()
            sideTimeout = null
        } else if (sideTimeout == null) {
            val token = activeSessionToken
            DiagnosticsLog.log("AACP", "session=$token waiting for primary update")
            sideTimeout = scope.launch {
                while (true) {
                    val remaining = end - PodsRepository.elapsedMs()
                    if (remaining <= 0) break
                    delay(remaining)
                }
                synchronized(connectLock) {
                    if (token == activeSessionToken && sides.deadline == end) {
                        sideTimeout = null
                        sides.expire(PodsRepository.elapsedMs())?.let(::applyPosition)
                    }
                }
            }
        }
        return resolved
    }

    internal fun handleIncomingFrame(frame: ByteArray) {
        if (frame.size < 6 || frame[5] != 0.toByte()) return
        if (AacpOpcodes.HEADER.indices.any { frame[it] != AacpOpcodes.HEADER[it] }) return
        when (val opcode = frame[4]) {
            AacpOpcodes.BATTERY_INFO -> {
                val report = AacpPacketCodec.decodeBatteryReport(frame.copyOfRange(6, frame.size)) ?: return
                report.primary?.let { primary ->
                    val right = primary == BatteryComponent.RIGHT
                    if (right != primaryPodIsRight) {
                        primaryPodIsRight = right
                        sides.primaryChanged(PodsRepository.elapsedMs())?.let { corrected ->
                            sideTimeout?.cancel()
                            sideTimeout = null
                            applyPosition(corrected)
                        }
                    }
                }
                val readings = report.readings
                if (DiagnosticsLog.isEnabled) {
                    val summary = readings.joinToString { reading ->
                        if (reading.isAvailable) "${reading.component}=${reading.percentage} ${reading.status}"
                        else "${reading.component}=unavailable"
                    }
                    DiagnosticsLog.log("AACP", "session=$activeSessionToken RX BATTERY_INFO $summary")
                }
                if (readings.isNotEmpty()) {
                    if (sessionVisible) {
                        PodsRepository.updateBatteries(readings)
                    } else {
                        val time = PodsRepository.elapsedMs()
                        readings.forEach {
                            val sample = it to time
                            stashedReadings[it.component] = sample
                            if (it.component == BatteryComponent.CASE && it.isAvailable) lastValidBox = sample
                        }
                        if (readings.any { it.isAvailable }) confirmReply()
                    }
                }
            }

            AacpOpcodes.EAR_DETECTION -> {
                val payload = frame.copyOfRange(6, frame.size)
                DiagnosticsLog.log("AACP", "session=$activeSessionToken RX EAR_DETECTION (${frame.size}B, primaryRight=$primaryPodIsRight)")
                AacpPacketCodec.decodeEarDetection(payload, primaryIsRight = primaryPodIsRight)?.let { ear ->
                    val outside = AacpPacketCodec.hasBudOutOfCaseOrInEar(payload)
                    val inside = ear.leftInCase && ear.rightInCase
                    val resolved = resolvePosition(ear)
                    DiagnosticsLog.log("AACP", "position=$resolved outside=$outside")
                    if (outside) requestedSilentProbe = false
                    applyPosition(resolved)
                    if (!sessionVisible && (ear.leftKnown || ear.rightKnown)) confirmReply()
                    currentDevice?.let { onPosition(it, outside, inside) }
                }
            }

            AacpOpcodes.CONTROL_COMMAND -> {
                val cmd = AacpPacketCodec.decodeControlCommand(frame) ?: return
                if (!cmd.identifier.acceptsReport(cmd.value)) {
                    // A malformed one-bud permission can revoke an earlier grant, never establish a link.
                    if (cmd.identifier == ControlCommandId.ONE_BUD_ANC_MODE) {
                        if (sessionVisible) PodsRepository.applyRemoteControlCommand(cmd.identifier, cmd.value)
                        else stashedControlCommands.remove(cmd.identifier)
                    }
                    return
                }
                confirmReply()
                Log.d(
                    "PodsPawAACP",
                    "RX CONTROL_COMMAND ${cmd.identifier} (0x${(cmd.rawId.toInt() and 0xFF).toString(16)})",
                )
                if (sessionVisible) {
                    PodsRepository.applyRemoteControlCommand(cmd.identifier, cmd.value)
                } else {
                    synchronized(connectLock) { stashedControlCommands[cmd.identifier] = cmd.value }
                }
            }

            AacpOpcodes.INFORMATION -> {
                Log.d("PodsPawAACP", "RX INFORMATION (${frame.size}B)")
                AacpPacketCodec.decodeInformationPacket(frame)?.let { info ->
                    if (info.modelNumber.isNotBlank()) confirmReply()
                    if (sessionVisible) {
                        PodsRepository.onDeviceInfoReceived(info)
                    } else {
                        val previous = stashedDeviceInfo?.modelNumber
                        stashedModelConflict = stashedModelConflict || conflictingReports(previous, info.modelNumber)
                        stashedDeviceInfo = if (info.modelNumber.isBlank() && previous != null) {
                            info.copy(modelNumber = previous)
                        } else info
                        PodsRepository.cacheConfirmedModel(currentDevice?.address, info.modelNumber, stashedModelConflict)
                    }
                }
            }

            AacpOpcodes.PROXIMITY_KEYS_RSP -> {
                val address = currentDevice?.address ?: return
                proximityKeys.accept(frame) { identity, precision ->
                    bleScanner.setProximityKeys(address, identity, precision)
                    DiagnosticsLog.log("BLE", "Stored proximity data (identity=${identity != null}, precision=${precision != null})")
                }
            }

            AacpOpcodes.HEAD_TRACKING -> {
                if (!headTrackingActive || !AacpPacketCodec.isHeadTrackingSensorFrame(frame) || frame.size !in 70..96) {
                    if (headTrackingDebugLogged < 5) {
                        headTrackingDebugLogged++
                        Log.d(
                            "PodsPawAACP",
                            "RX HEAD_TRACKING meta/ignored (active=$headTrackingActive, ${frame.size}B)",
                        )
                    }
                    return
                }
                if (headTrackingDebugLogged < 5) {
                    headTrackingDebugLogged++
                    Log.d("PodsPawAACP", "RX HEAD_TRACKING sensor (${frame.size}B)")
                }
                headEngine.processPacket(frame)?.let { sample ->
                    headTrackingSensorPackets++
                    PodsRepository.onHeadOrientation(sample)
                }
            }

            AacpOpcodes.CUSTOM_EQ -> {
                Log.d("PodsPawAACP", "RX CUSTOM_EQ (${frame.size}B)")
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
                Log.d("PodsPawAACP", "RX CONVERSATION_AWARENESS (${frame.size}B) status=$status")
                if (sessionVisible && PodsRepository.state.value.mediaAvailable) {
                    DiagnosticsLog.log("CA", "Conversation awareness status=$status")
                    onConversationAwareness?.invoke(status)
                }
            }

            AacpOpcodes.STEM_PRESS -> {
                Log.d("PodsPawAACP", "RX STEM_PRESS (${frame.size}B)")
                if (!sessionVisible || !PodsRepository.state.value.mediaAvailable) return
                val parsed = AacpPacketCodec.decodeStemPress(frame) ?: return
                DiagnosticsLog.log("Stem", "Stem press ${parsed.first} on ${parsed.second}")
                PodsRepository.onStemPress(parsed.first, parsed.second)
            }

            AacpOpcodes.FEATURES_ACK -> {
                Log.d("PodsPawAACP", "RX FEATURES_ACK 0x2B (${frame.size}B)")
            }

            AacpOpcodes.HOST_CAPABILITIES_RSP -> {
                Log.d("PodsPawAACP", "RX HOST_CAPABILITIES_RSP 0x4E (${frame.size}B)")
            }

            else -> {
                Log.d(
                    "PodsPawAACP",
                    "RX UNHANDLED 0x${(opcode.toInt() and 0xFF).toString(16)} (${frame.size}B)",
                )
                DiagnosticsLog.log("AACP", "Unhandled opcode 0x${(opcode.toInt() and 0xFF).toString(16)} (${frame.size}B)")
            }
        }
    }

    private fun clearSilentStashLocked() {
        lastValidBox = null
        stashedReadings.clear()
        stashedEar = null
        stashedDeviceInfo = null
        stashedModelConflict = false
        stashedControlCommands.clear()
        stashedHardwareEq = null
    }

    private fun replaySilentStashLocked() {
        stashedDeviceInfo?.let { PodsRepository.onDeviceInfoReceived(it, stashedModelConflict) }
        stashedControlCommands.forEach { (id, value) ->
            PodsRepository.applyRemoteControlCommand(id, value)
        }
        stashedHardwareEq?.let { PodsRepository.updateHardwareEq(it, fromRemote = true) }
        clearSilentStashLocked()
    }

    private fun closeAacp(expectedSocket: BluetoothSocket? = null) {
        sideTimeout?.cancel()
        sideTimeout = null
        if (expectedSocket != null && aacpSocket !== expectedSocket) {
            runCatching { expectedSocket.close() }
            return
        }
        proximityKeys.clear()
        packetWriter.detach()
        runCatching { aacpOut?.close() }
        runCatching { aacpSocket?.close() }
        aacpOut = null
        aacpSocket = null
    }
}
