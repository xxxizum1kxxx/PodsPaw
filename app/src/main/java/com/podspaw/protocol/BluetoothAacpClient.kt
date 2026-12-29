package com.podspaw.protocol

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.bluetooth.BluetoothSocketException
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.DisconnectReason
import com.podspaw.data.PodsRepository
import com.podspaw.service.PodsService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/** Framework exception messages may include peer names, addresses or other environment details. */
internal fun Throwable.socketDiagnostic(): String {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && this is BluetoothSocketException) {
        return "BluetoothSocketException code=$errorCode"
    }
    return javaClass.simpleName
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
    private val onPosition: (BluetoothDevice, Boolean, Boolean) -> Unit = { _, _, _ -> },
    private val onProximity: (BleProximityStatus) -> Unit = { PodsRepository.onBleProximityUpdate(it) },
    private val onAnswered: (String) -> Unit = {},
    private val onEnded: (String) -> Unit = {},
    onLidUnknown: (String) -> Unit = PodsRepository::onLidUnknown,
    onScanUnavailable: (String) -> Unit = {},
    private val gestureWindow: () -> HeadGestureWindow? = { null },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val headEngine = HeadGestureEngine(
        isGestureDetectionEnabled = { PodsRepository.state.value.controls.headGesturesEnabled },
        onGesture = { gesture -> PodsRepository.onHeadGesture(gesture) },
    )
    private val bleScanner = BleProximityScanner(context, onLidUnknown, onScanUnavailable, onProximity)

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
    private var sides = EarSideResolver()
    private var sideTimeout: Job? = null
    @Volatile private var headTrackingActive: Boolean = false
    @Volatile private var headTrackingSensorPackets: Int = 0
    @Volatile private var headTrackingDebugLogged: Int = 0
    @Volatile private var sentLegacyHeadTracking: Boolean = false
    private val packetWriter = AacpPacketWriter(
        scope = scope,
        onWriteError = { t -> DiagnosticsLog.log("AACP", "Send failed: ${t.socketDiagnostic()}") },
    )
    @Volatile private var aacpSocket: BluetoothSocket? = null
    @Volatile private var aacpOut: OutputStream? = null
    @Volatile private var sessionVisible: Boolean = true
    @Volatile private var currentDevice: BluetoothDevice? = null
    @Volatile private var requestedSilentProbe: Boolean = false
    private val stashedReadings = SilentBatterySamples()
    @Volatile private var publication = ReadPublication()

    fun onScanVisibilityChanged(visible: Boolean) = bleScanner.onVisibilityChanged(visible)

    internal fun stopObservation() = bleScanner.stop()

    internal fun canRecognizeNearby(address: String): Boolean = bleScanner.canRecognize(address)

    fun refreshVisibility(address: String) {
        synchronized(connectLock) {
            if (currentDevice?.address == address) publishIfReady()
        }
    }
    private var watchdog: Job? = null
    private var stashedEar: Pair<EarDetectionState, Long>? = null
    private var stashedDeviceInfo: AirPodsDeviceInfo? = null
    private var stashedModels = ReaderModels()
    private val stashedControlCommands = LinkedHashMap<ControlCommandId, ByteArray>()
    private var stashedHardwareEq: HardwareCustomEq? = null

    val activeDeviceAddress: String?
        get() = currentDevice?.address

    // Queued callbacks and idle timers must not affect a newer socket to the same address.
    internal val readGeneration: Long get() = activeSessionToken

    internal fun confirmsBothInside(address: String?): Boolean =
        address != null && currentDevice?.address == address && publication.bothInside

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
            if (PodsRepository.timingModelFor(device.address) != null) return true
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
        explicitRequest: Boolean = false,
        profileCandidate: BluetoothDeviceCandidate? = null,
    ): Boolean {
        if (!hasBluetoothConnectPermission(context)) {
            DiagnosticsLog.log("AACP", "Connect skipped: BLUETOOTH_CONNECT not granted")
            if (!silentProbe) reportDisconnectedIfNotDemo(DisconnectReason.MISSING_PERMISSION)
            return false
        }
        if (profileCandidate == null) {
            if (!isAirPodsDevice(device)) return false
        } else {
            if (profileCandidate.address != device.address) return false
            if (!isAirPodsCandidate(profileCandidate.name, profileCandidate.uuids) &&
                PodsRepository.timingModelFor(profileCandidate.address) == null
            ) return false
        }
        val manager = context.getSystemService(BluetoothManager::class.java)
        val adapter = manager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            if (!silentProbe) reportDisconnectedIfNotDemo(DisconnectReason.BLUETOOTH_OFF)
            return false
        }

        val address = device.address ?: return false
        val normalized = BoundedConnectionRunner.normalizeAddress(address)
        synchronized(connectLock) {
            // A profile may resolve an initially ambiguous pairing before the socket succeeds.
            bleScanner.select(address, automatic = AppSettings.autoConnectEnabled.value)
            val current = connectionRunner.currentAddress
            if (showProgress) PodsRepository.markReading(address)
            if (current == normalized && currentDevice != null) {
                if (explicitRequest) publication.requestFromButton()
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
            publication = ReadPublication(PodsRepository.elapsedMs())
            if (explicitRequest) publication.requestFromButton()
            sides = EarSideResolver()
            clearSilentStashLocked()
            requestedSilentProbe = silentProbe
            watchdog?.cancel()
            watchdog = scope.watchFirstReply(
                publication, connectLock, PodsRepository.elapsedMs,
                current = { token == activeSessionToken },
            ) {
                DiagnosticsLog.log("AACP", "session=$token read deadline without valid reply")
                this@BluetoothAacpClient.cancel(deviceAddress = address)
                PodsRepository.finishReading(address, !requestedSilentProbe)
                onEnded(address)
            }
            return connectionRunner.triggerConnect(address) {
                DiagnosticsLog.log("AACP", "session=$token read $address silent=$silentProbe")
                tryConnectAndPump(adapter, device, token)
                // The service owns retries. Do not compound its deadline with a second retry loop.
                true
            }
        }
    }

    private fun publishIfReady() {
        if (sessionVisible) return
        val device = currentDevice ?: return
        val state = PodsRepository.state.value
        if (state.deviceAddress != device.address || state.previewDemoMode) return
        val visible = com.podspaw.PodsPawApplication.hasVisibleActivity
        if (!publication.publish(visible, PodsRepository.hasFreshOpen(device.address), state.links.caseDismissed)) return
        // Selection already captured Android's name for this address. Do not block the
        // reader or the main thread on Bluetooth IPC while holding the connection lock.
        // A name in the accessory's own report still supersedes this initial label.
        val name = state.deviceName
        val model = PodsRepository.resolveInitialModel(device.address, name)
        sessionVisible = true
        watchdog?.cancel()
        PodsRepository.onConnected(
            name.ifBlank { model.shortName }, device.address, model, confirmedData = true,
            initialReadings = stashedReadings.samples(), initialBatteryFrame = stashedReadings.latestFrame,
            initialEar = stashedEar?.first, initialEarAt = stashedEar?.second, generation = activeSessionToken,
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
    internal fun evaluateInitialConnectionState(session: BluetoothSession): BluetoothDevice? {
        if (PodsRepository.state.value.previewDemoMode) return null
        if (!PodsService.hasBluetoothPermissions(context)) {
            cancel(stopBle = true)
            PodsRepository.stopObservingPairings()
            reportDisconnectedIfNotDemo(DisconnectReason.MISSING_PERMISSION)
            return null
        }
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            cancel(stopBle = true)
            PodsRepository.stopObservingPairings()
            reportDisconnectedIfNotDemo(DisconnectReason.BLUETOOTH_OFF)
            return null
        }
        val active = currentDevice
        val suppressed = session.target?.takeIf { session.suppressed }
        val candidates = if (active == null) pairedCandidates(adapter, suppressed) ?: return null else emptyList()
        if (suppressed != null && candidates.isNotEmpty() && candidates.none { it.address == suppressed }) {
            val removed = runCatching { adapter.getRemoteDevice(suppressed).bondState == BluetoothDevice.BOND_NONE }
                .getOrDefault(false)
            session.reconcileSuppression(candidates.map { it.address }, removed)
        }
        val paired = active ?: if (session.suppressed) candidates.firstOrNull { it.address == suppressed }
            else selectPaired(candidates)
        bleScanner.select(paired?.address, automatic = AppSettings.autoConnectEnabled.value, refresh = true)
        if (paired != null) {
            PodsRepository.onPairedDeviceAvailable()
        } else if (candidates.isEmpty()) {
            reportDisconnectedIfNotDemo(DisconnectReason.NO_PAIRED_DEVICE)
        }
        return paired
    }

    /**
     * Cancels any active retry window or live session (optionally scoped to [deviceAddress])
     * and stays idle without restarting polling.
     */
    fun cancel(deviceAddress: String? = null, stopBle: Boolean = false) {
        synchronized(connectLock) {
            val current = currentDevice?.address ?: connectionRunner.currentAddress
            if (deviceAddress != null && current != null && !current.equals(deviceAddress, true)) return
            connectionRunner.cancel(deviceAddress)
            bleScanner.report()
            activeSessionToken = sessionCounter.incrementAndGet()
            currentDevice = null
            watchdog?.cancel()
            initJob?.cancel()
            initJob = null
            clearSilentStashLocked()
            resetHeadTrackingState()
            closeAacp()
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
        return pairedCandidates(adapter)?.let(::selectPaired)
    }

    private fun selectPaired(candidates: List<BluetoothDevice>): BluetoothDevice? {
        val address = BluetoothSession.select(candidates.map { it.address },
            AppSettings.lastDeviceAddress.value) ?: return null
        return candidates.firstOrNull { it.address == address }
    }

    @SuppressLint("MissingPermission")
    private fun pairedCandidates(adapter: BluetoothAdapter, suppressed: String? = null): List<BluetoothDevice>? {
        if (!adapter.isEnabled) return null
        return runCatching {
            val preferred = AppSettings.lastDeviceAddress.value
            // A known bonded address may still receive scans while the system loads its name/UUIDs.
            // An active request separately checks AirPods identity before opening any connection.
            adapter.bondedDevices?.filter {
                it.address == suppressed || it.address.equals(preferred, true) || isAirPodsDevice(it)
            }
        }.onFailure { t ->
            DiagnosticsLog.log("AACP", "Bonded device scan failed: ${t.javaClass.simpleName}")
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
        scope.cancel()
    }

    internal fun sendSetting(
        packet: ByteArray,
        generation: Long,
        completed: (PacketWriteOutcome) -> Unit,
        stillValid: () -> Boolean,
    ): Boolean {
        tracePacket(packet)
        return packetWriter.enqueueTracked(packet, generation, completed, stillValid)
    }

    fun send(
        packet: ByteArray,
        generation: Long,
        onFailure: (() -> Unit)? = null,
        stillValid: (() -> Boolean)? = null,
    ): Boolean {
        tracePacket(packet)
        return packetWriter.enqueue(packet, generation, onFailure, stillValid)
    }

    private fun tracePacket(packet: ByteArray) {
        if (DiagnosticsLog.isEnabled && packet.size >= 5 && packet[0] == AacpOpcodes.HEADER_BYTE_0) {
            when (val opcode = packet[4]) {
                AacpOpcodes.CONTROL_COMMAND -> {
                    val cmdByte = if (packet.size >= 7) packet[6] else 0
                    val cmdName = if (packet.size >= 7) ControlCommandId.fromCode(cmdByte)?.name ?: "UNKNOWN" else "SHORT"
                    DiagnosticsLog.traceAacp { "Queue CONTROL_COMMAND $cmdName (0x${(cmdByte.toInt() and 0xFF).toString(16)})" }
                }
                AacpOpcodes.HEAD_TRACKING -> {
                    DiagnosticsLog.traceAacp { "Queue HEAD_TRACKING (${packet.size}B)" }
                }
                else -> {
                    DiagnosticsLog.traceAacp { "Queue opcode=0x%02X (${packet.size}B)".format(opcode) }
                }
            }
        }
    }

    fun setHeadTracking(enabled: Boolean) {
        synchronized(connectLock) {
            if (!sessionVisible || currentDevice == null || aacpSocket?.isConnected != true ||
                !hasBluetoothConnectPermission(context) || enabled == headTrackingActive
            ) return
            val token = activeSessionToken
            if (!enabled) {
                send(AacpPacketCodec.alternateStopHeadTrackingPacket(), token)
                if (sentLegacyHeadTracking) send(AacpPacketCodec.stopHeadTrackingPacket(), token)
                resetHeadTrackingState()
                return
            }
            resetHeadTrackingState()
            headTrackingActive = send(AacpPacketCodec.alternateStartHeadTrackingPacket(), token)
            if (!headTrackingActive) return
            headTrackingFallbackJob = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                delay(1_000)
                val self = coroutineContext[Job]
                synchronized(connectLock) {
                    if (headTrackingFallbackJob !== self || activeSessionToken != token ||
                        !headTrackingActive || headTrackingSensorPackets > 0 ||
                        aacpSocket?.isConnected != true || !hasBluetoothConnectPermission(context)
                    ) return@launch
                    sentLegacyHeadTracking = send(AacpPacketCodec.startHeadTrackingPacket(), token)
                }
            }.also { it.start() }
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
                if (activeSessionToken != sessionToken || publication.remainingMs(PodsRepository.elapsedMs()) == 0L) {
                    runCatching { out.close() }
                    runCatching { sock.close() }
                    return false
                }
                aacpOut = out
                packetWriter.attach(out, sessionToken) { sock.close() }
                proximityKeys.clear()
                headEngine.reset()
                if (!send(AacpPacketCodec.handshakePacket(), sessionToken)) return false
                initJob = scope.launch {
                    initializeSubscriptions(
                        generation = sessionToken,
                        enqueue = { packet, token ->
                            token == activeSessionToken && sock.isConnected && send(packet, token)
                        },
                        missingRequest = {
                            synchronized(connectLock) {
                                if (activeSessionToken == sessionToken) proximityKeys.missingRequest() else null
                            }
                        },
                    )
                }
            }
            readLoop(sock.inputStream, sessionToken)
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            DiagnosticsLog.log("AACP", "Session $sessionToken dropped: ${t.socketDiagnostic()} established=$established")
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
                    if (!publication.answered && publication.remainingMs(PodsRepository.elapsedMs()) == 0L) {
                        DiagnosticsLog.log("AACP", "session=$token first reply arrived after deadline")
                        return
                    }
                    handleIncomingFrame(frame)
                }
            }
        }
    }

    private fun applyPosition(value: EarDetectionState) {
        if (sessionVisible) PodsRepository.updateEarDetection(value)
        else stashedEar = value to PodsRepository.elapsedMs()
    }

    private fun resolvePosition(ear: EarDetectionState): EarDetectionState {
        val now = PodsRepository.elapsedMs()
        val resolved = sides.observeRaw(ear, now)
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
                sides.onPrimary(report.primary, PodsRepository.elapsedMs())?.let { corrected ->
                    sideTimeout?.cancel()
                    sideTimeout = null
                    if (!corrected.leftKnown && !corrected.rightKnown) applyPosition(corrected)
                    else if (sessionVisible) PodsRepository.correctEarSides(corrected)
                    else stashedEar = stashedEar?.copy(first = corrected)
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
                        stashedReadings.observe(readings, PodsRepository.elapsedMs())
                        if (readings.any { it.isAvailable }) confirmReply()
                    }
                }
            }

            AacpOpcodes.EAR_DETECTION -> {
                val payload = frame.copyOfRange(6, frame.size)
                DiagnosticsLog.log("AACP", "session=$activeSessionToken RX EAR_DETECTION (${frame.size}B, primaryRight=${sides.primaryRight})")
                AacpPacketCodec.decodeEarDetection(payload)?.let { ear ->
                    val outside = AacpPacketCodec.hasBudOutOfCaseOrInEar(payload)
                    val inside = ear.leftInCase && ear.rightInCase
                    publication.position(outside, inside)
                    val resolved = resolvePosition(ear)
                    if (DiagnosticsLog.isEnabled) DiagnosticsLog.log("AACP", "position=$resolved outside=$outside")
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
                DiagnosticsLog.traceAacp { "RX CONTROL_COMMAND ${cmd.identifier} (0x${(cmd.rawId.toInt() and 0xFF).toString(16)})" }
                if (sessionVisible) {
                    PodsRepository.applyRemoteControlCommand(cmd.identifier, cmd.value)
                } else {
                    synchronized(connectLock) { stashedControlCommands[cmd.identifier] = cmd.value }
                }
            }

            AacpOpcodes.INFORMATION -> {
                DiagnosticsLog.traceAacp { "RX INFORMATION (${frame.size}B)" }
                AacpPacketCodec.decodeInformationPacket(frame)?.let { info ->
                    if (info.modelNumber.isNotBlank()) confirmReply()
                    if (sessionVisible) {
                        PodsRepository.onDeviceInfoReceived(info)
                    } else {
                        val previous = stashedDeviceInfo?.modelNumber
                        stashedModels.observe(info.modelNumber)
                        stashedDeviceInfo = if (info.modelNumber.isBlank() && previous != null) {
                            info.copy(modelNumber = previous)
                        } else info
                        PodsRepository.cacheConfirmedModel(currentDevice?.address, info.modelNumber, stashedModels.conflict)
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
                    if (DiagnosticsLog.isEnabled && headTrackingDebugLogged < 5) {
                        headTrackingDebugLogged++
                        DiagnosticsLog.traceAacp { "RX HEAD_TRACKING meta/ignored (active=$headTrackingActive, ${frame.size}B)" }
                    }
                    return
                }
                if (DiagnosticsLog.isEnabled && headTrackingDebugLogged < 5) {
                    headTrackingDebugLogged++
                    DiagnosticsLog.traceAacp { "RX HEAD_TRACKING sensor (${frame.size}B)" }
                }
                headEngine.processPacket(frame, PodsRepository.elapsedMs(), gestureWindow())?.let { sample ->
                    headTrackingSensorPackets++
                    PodsRepository.onHeadOrientation(sample)
                }
            }

            AacpOpcodes.CUSTOM_EQ -> {
                DiagnosticsLog.traceAacp { "RX CUSTOM_EQ (${frame.size}B)" }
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
                DiagnosticsLog.traceAacp { "RX CONVERSATION_AWARENESS (${frame.size}B) status=$status" }
                if (sessionVisible && PodsRepository.state.value.mediaAvailable) {
                    DiagnosticsLog.log("CA", "Conversation awareness status=$status")
                    onConversationAwareness?.invoke(status)
                }
            }

            AacpOpcodes.STEM_PRESS -> {
                DiagnosticsLog.traceAacp { "RX STEM_PRESS (${frame.size}B)" }
                if (!sessionVisible || !PodsRepository.state.value.mediaAvailable) return
                val parsed = AacpPacketCodec.decodeStemPress(frame) ?: return
                DiagnosticsLog.log("Stem", "Stem press ${parsed.first} on ${parsed.second}")
                PodsRepository.onStemPress(parsed.first, parsed.second)
            }

            AacpOpcodes.FEATURES_ACK -> {
                DiagnosticsLog.traceAacp { "RX FEATURES_ACK 0x2B (${frame.size}B)" }
            }

            AacpOpcodes.HOST_CAPABILITIES_RSP -> {
                DiagnosticsLog.traceAacp { "RX HOST_CAPABILITIES_RSP 0x4E (${frame.size}B)" }
            }

            else -> {
                DiagnosticsLog.log("AACP", "Unhandled opcode 0x${(opcode.toInt() and 0xFF).toString(16)} (${frame.size}B)")
            }
        }
    }

    private fun clearSilentStashLocked() {
        stashedReadings.clear()
        stashedEar = null
        stashedDeviceInfo = null
        stashedModels = ReaderModels()
        stashedControlCommands.clear()
        stashedHardwareEq = null
    }

    private fun replaySilentStashLocked() {
        stashedDeviceInfo?.let { PodsRepository.publishStashedDeviceInfo(it, stashedModels) }
        stashedControlCommands.forEach { (id, value) ->
            PodsRepository.applyRemoteControlCommand(id, value)
        }
        stashedHardwareEq?.let { PodsRepository.updateHardwareEq(it, fromRemote = true) }
        clearSilentStashLocked()
    }

    private fun closeAacp(expectedSocket: BluetoothSocket? = null) {
        if (expectedSocket != null && aacpSocket !== expectedSocket) {
            runCatching { expectedSocket.close() }
            return
        }
        sideTimeout?.cancel()
        sideTimeout = null
        proximityKeys.clear()
        packetWriter.detach()
        runCatching { aacpOut?.close() }
        runCatching { aacpSocket?.close() }
        aacpOut = null
        aacpSocket = null
    }
}
