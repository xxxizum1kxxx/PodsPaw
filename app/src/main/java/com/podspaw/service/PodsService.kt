package com.podspaw.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.Service
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.podspaw.PodsPawApplication
import com.podspaw.R
import com.podspaw.audio.engine.ActiveMediaSessionTracker
import com.podspaw.audio.eq.TargetCurve
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.ConnectionState
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.DisconnectReason
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.feature.widgets.PodsWidgetUpdater
import com.podspaw.notification.PodsNotificationManager
import com.podspaw.protocol.BluetoothAacpClient
import com.podspaw.protocol.BluetoothDeviceCandidate
import com.podspaw.protocol.BluetoothEventCoordinator
import com.podspaw.protocol.ListeningMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Companion service uniting:
 * - Event-driven Classic BR/EDR L2CAP [BluetoothAacpClient] (AACP + BLE Proximity)
 * - [ActiveMediaSessionTracker] (auto-yield EQ during calls/VoIP)
 * - [EarDetectionMediaController] (in-ear play/resume & out-of-ear pause)
 * - Localized 2-channel [PodsNotificationManager] (with API 31+ FGS safety guard)
 * - Material You Home Screen Widget updates
 */
class PodsService : Service() {
    private lateinit var notificationManager: PodsNotificationManager
    private lateinit var audioManager: AudioManager
    private lateinit var aacpClient: BluetoothAacpClient
    private lateinit var mediaController: EarDetectionMediaController
    private lateinit var headGestureCallController: HeadGestureCallController
    private lateinit var sessionTracker: ActiveMediaSessionTracker
    private lateinit var bluetoothCoordinator: BluetoothEventCoordinator
    private val pendingDevicesByAddress = HashMap<String, BluetoothDevice>()
    private val lastAutoA2dpConnectElapsedByAddress = HashMap<String, Long>()
    private var manualReconnectTimeoutJob: Job? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var isForeground = false
    @Volatile private var serviceDestroyed = false

    private val internalActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                PodsNotificationManager.ACTION_CYCLE_ANC -> {
                    PodsRepository.cycleListeningMode()
                }
                PodsNotificationManager.ACTION_TOGGLE_EQ -> {
                    PodsRepository.autoEq.toggleQuick()
                    val eqState = PodsRepository.autoEq.state.value
                    AppSettings.set(AppSettings.autoEqBypassed, eqState.bypassed)
                    if (eqState.enabled && !eqState.bypassed) {
                        AppSettings.set(AppSettings.autoEqEnabled, true)
                    }
                    syncSurface()
                }
                ACTION_SET_MODE -> {
                    val code = intent.getIntExtra(EXTRA_MODE_CODE, -1)
                    if (code in 1..4) {
                        PodsRepository.setListeningMode(ListeningMode.fromCode(code.toByte()))
                    }
                }
                ACTION_RECONNECT -> {
                    handleManualReconnect()
                }
            }
        }
    }

    private val externalEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val device = extractBluetoothDevice(intent) ?: return
                    val candidate = toCandidate(device) ?: return
                    rememberDevice(device)
                    bluetoothCoordinator.onAclConnected(candidate)
                }
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
                -> {
                    val state = intent.getIntExtra(
                        BluetoothProfile.EXTRA_STATE,
                        BluetoothProfile.STATE_DISCONNECTED,
                    )
                    val device = extractBluetoothDevice(intent) ?: return
                    val candidate = toCandidate(device) ?: return
                    rememberDevice(device)
                    DiagnosticsLog.log("Service", "profile=${intent.action} state=$state device=${candidate.address}")
                    val profile = if (intent.action == BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED) {
                        BluetoothProfile.A2DP
                    } else {
                        BluetoothProfile.HEADSET
                    }
                    bluetoothCoordinator.onAudioProfileConnectionStateChanged(
                        profile = profile,
                        state = state,
                        candidate = candidate,
                        connectedAddress = PodsRepository.state.value.deviceAddress,
                        activeAttemptAddress = aacpClient.activeDeviceAddress,
                    )
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL
                    if (level >= 0) {
                        PodsRepository.updatePhoneBattery((level * 100 / scale).coerceIn(0, 100), charging)
                    }
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val device = extractBluetoothDevice(intent)
                    bluetoothCoordinator.onAclDisconnected(
                        deviceAddress = device?.address,
                        connectedAddress = PodsRepository.state.value.deviceAddress,
                        activeAttemptAddress = aacpClient.activeDeviceAddress,
                    )
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    bluetoothCoordinator.onAdapterStateChanged(state)
                }
                "android.media.action.OPEN_AUDIO_EFFECT_CONTROL_SESSION" -> {
                    val sessionId = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1)
                    val pkg = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)
                    if (sessionId > 0) {
                        DiagnosticsLog.log("AutoEq", "Session opened id=$sessionId pkg=${pkg ?: "?"}")
                        PodsRepository.autoEq.onSessionOpened(sessionId, pkg)
                    }
                }
                "android.media.action.CLOSE_AUDIO_EFFECT_CONTROL_SESSION" -> {
                    val sessionId = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1)
                    if (sessionId > 0) {
                        DiagnosticsLog.log("AutoEq", "Session closed id=$sessionId")
                        PodsRepository.autoEq.onSessionClosed(sessionId)
                    }
                }
            }
        }
    }

    private fun extractBluetoothDevice(intent: Intent): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
    }

    @SuppressLint("MissingPermission")
    private fun toCandidate(device: BluetoothDevice): BluetoothDeviceCandidate? {
        val address = device.address ?: return null
        if (!BluetoothAacpClient.hasBluetoothConnectPermission(this)) {
            DiagnosticsLog.log("Service", "BLUETOOTH_CONNECT permission not granted; ignoring device event")
            return null
        }
        val name = runCatching { device.name }.getOrNull()
        val uuids = runCatching { device.uuids?.mapNotNull { it.uuid } }.getOrNull()
        return BluetoothDeviceCandidate(address = address, name = name, uuids = uuids)
    }

    private fun rememberDevice(device: BluetoothDevice) {
        val address = device.address ?: return
        synchronized(pendingDevicesByAddress) {
            pendingDevicesByAddress[address.uppercase(Locale.US)] = device
        }
    }

    private fun resolveDevice(address: String): BluetoothDevice? {
        synchronized(pendingDevicesByAddress) {
            pendingDevicesByAddress[address.uppercase(Locale.US)]?.let { return it }
        }
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        return runCatching { adapter.getRemoteDevice(address) }.getOrNull()
    }

    private fun cancelManualReconnectTimeout() {
        manualReconnectTimeoutJob?.cancel()
        manualReconnectTimeoutJob = null
    }

    /**
     * Initiates system `BluetoothA2dp.connect(device)` via reflection (matching LibrePods
     * `AirPodsService.connectAudio`). Verified on Android 12–17 `A2dpServiceBinder.connect`
     * to require only `BLUETOOTH_CONNECT` (`enforcePrivileged = false`), pulling audio onto
     * Android even when Apple H2 firmware passively holds BR/EDR ACL for an iCloud peer.
     */
    @SuppressLint("MissingPermission")
    private fun requestA2dpConnect(
        device: BluetoothDevice,
        force: Boolean = false,
        onBlockedByRom: (() -> Unit)? = null,
    ) {
        if (serviceDestroyed) return
        if (!BluetoothAacpClient.hasBluetoothConnectPermission(this)) return
        val address = device.address ?: return
        val norm = address.uppercase(Locale.US)
        val now = SystemClock.elapsedRealtime()
        if (!force) {
            synchronized(lastAutoA2dpConnectElapsedByAddress) {
                val prev = lastAutoA2dpConnectElapsedByAddress[norm] ?: 0L
                if (now - prev < AUTO_A2DP_CONNECT_COOLDOWN_MS) return
                lastAutoA2dpConnectElapsedByAddress[norm] = now
            }
        }
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return
        if (!adapter.isEnabled) return

        // When associated via CompanionDeviceManager, Android's AdapterServiceBinder authorizes
        // BluetoothDevice.connect() (connectAllEnabledProfiles) which connects A2DP + HFP
        // simultaneously without PhonePolicy's 6-second HFP delay.
        if (CompanionDeviceBridge.isAssociated(this, address)) {
            val allProfilesResult = runCatching {
                val method = BluetoothDevice::class.java.getMethod("connect")
                method.invoke(device) as? Int ?: -1
            }
            val code = allProfilesResult.getOrNull()
            if (code == 0) {
                DiagnosticsLog.log("Service", "Requested all-profile BluetoothDevice.connect ($address, force=$force) -> SUCCESS")
                return
            } else {
                DiagnosticsLog.log(
                    "Service",
                    "All-profile connect fallback to A2DP ($address): code=$code err=${allProfilesResult.exceptionOrNull()?.message}",
                )
            }
        }

        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                try {
                    if (serviceDestroyed) return
                    val state = runCatching { proxy.getConnectionState(device) }
                        .getOrDefault(BluetoothProfile.STATE_DISCONNECTED)
                    if (state == BluetoothProfile.STATE_CONNECTED) {
                        cancelManualReconnectTimeout()
                        rememberDevice(device)
                        aacpClient.connect(device, silentProbe = false)
                        return
                    }
                    if (state == BluetoothProfile.STATE_CONNECTING) {
                        DiagnosticsLog.log("Service", "A2DP already connecting ($address)")
                        return
                    }
                    val result = runCatching {
                        val connectMethod = proxy.javaClass.getMethod("connect", BluetoothDevice::class.java)
                        connectMethod.invoke(proxy, device) as? Boolean ?: false
                    }
                    result.onSuccess { ok ->
                        DiagnosticsLog.log("Service", "Requested A2DP audio connect ($address, force=$force) -> $ok")
                    }.onFailure { t ->
                        val cause = t.cause ?: t
                        DiagnosticsLog.log("Service", "A2DP connect reflection blocked ($address): ${cause.message}")
                        if (force && cause is SecurityException) {
                            onBlockedByRom?.invoke()
                        }
                    }
                } finally {
                    runCatching { adapter.closeProfileProxy(profile, proxy) }
                }
            }

            override fun onServiceDisconnected(profile: Int) = Unit
        }
        runCatching { adapter.getProfileProxy(applicationContext, listener, BluetoothProfile.A2DP) }
            .onFailure { t ->
                DiagnosticsLog.log("Service", "getProfileProxy(A2DP) for connect failed: ${t.message}")
            }
    }

    @SuppressLint("MissingPermission")
    private fun handleManualReconnect() {
        DiagnosticsLog.log("Service", "Reconnect requested")
        cancelManualReconnectTimeout()
        queryConnectedProfiles(
            userInitiated = true,
            onNoActiveAudioProfile = {
                val paired = aacpClient.findPairedAirPods()
                if (paired == null) {
                    aacpClient.evaluateInitialConnectionState()
                    serviceScope.launch { syncSurface() }
                    return@queryConnectedProfiles
                }
                rememberDevice(paired)
                val model = PodsRepository.resolveInitialModel(paired.address, paired.name)
                if (!PodsRepository.state.value.previewDemoMode) {
                    PodsRepository.onConnecting(paired.name ?: model.shortName, paired.address, model)
                }
                aacpClient.connect(paired, silentProbe = true)
                manualReconnectTimeoutJob = serviceScope.launch {
                    delay(MANUAL_RECONNECT_TIMEOUT_MS)
                    if (!PodsRepository.state.value.isConnected &&
                        PodsRepository.state.value.connectionState == ConnectionState.CONNECTING
                    ) {
                        DiagnosticsLog.log("Service", "Manual A2DP reconnect timed out (${paired.address})")
                        aacpClient.cancel(paired.address, stopBle = false)
                        if (!PodsRepository.state.value.previewDemoMode) {
                            PodsRepository.onDisconnected(DisconnectReason.CONNECTION_FAILED)
                        }
                        syncSurface()
                    }
                }
                requestA2dpConnect(
                    device = paired,
                    force = true,
                    onBlockedByRom = {
                        cancelManualReconnectTimeout()
                        aacpClient.cancel(paired.address, stopBle = false)
                        if (!PodsRepository.state.value.previewDemoMode) {
                            PodsRepository.onDisconnected(DisconnectReason.NONE)
                        }
                        serviceScope.launch {
                            Toast.makeText(
                                applicationContext,
                                R.string.reconnect_connect_bt_audio_toast,
                                Toast.LENGTH_SHORT,
                            ).show()
                            runCatching {
                                startActivity(
                                    Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                            syncSurface()
                        }
                    },
                )
            },
        )
    }

    @SuppressLint("MissingPermission")
    private fun queryConnectedProfiles(
        userInitiated: Boolean = false,
        onNoActiveAudioProfile: (() -> Unit)? = null,
    ) {
        if (serviceDestroyed) return
        if (!userInitiated && !AppSettings.autoConnectEnabled.value) return
        if (!BluetoothAacpClient.hasBluetoothConnectPermission(this)) {
            DiagnosticsLog.log("Service", "Skipping active profile check (BLUETOOTH_CONNECT not granted)")
            if (userInitiated) aacpClient.evaluateInitialConnectionState()
            return
        }
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return
        if (!adapter.isEnabled) {
            if (userInitiated) aacpClient.evaluateInitialConnectionState()
            return
        }

        val profiles = listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)
        val remaining = AtomicInteger(profiles.size)
        val matchedAudioDevice = AtomicBoolean(false)
        for (profile in profiles) {
            val listener = object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(connectedProfile: Int, proxy: BluetoothProfile) {
                    try {
                        if (serviceDestroyed || (!userInitiated && !AppSettings.autoConnectEnabled.value)) return
                        val devices = runCatching { proxy.connectedDevices }.getOrDefault(emptyList())
                        val airPodsDevice = devices.firstOrNull { BluetoothAacpClient.isAirPodsDevice(it) }
                        val candidates = devices.mapNotNull { device ->
                            rememberDevice(device)
                            toCandidate(device)
                        }
                        if (airPodsDevice != null) {
                            if (matchedAudioDevice.compareAndSet(false, true)) {
                                rememberDevice(airPodsDevice)
                                if (userInitiated) {
                                    cancelManualReconnectTimeout()
                                    aacpClient.reconnectDevice(airPodsDevice)
                                } else {
                                    bluetoothCoordinator.onProfileConnectedDevices(candidates, connectedProfile)
                                }
                            } else if (!userInitiated) {
                                bluetoothCoordinator.onProfileConnectedDevices(candidates, connectedProfile)
                            }
                        } else if (!userInitiated) {
                            bluetoothCoordinator.onProfileConnectedDevices(candidates, connectedProfile)
                        }
                    } finally {
                        runCatching { adapter.closeProfileProxy(connectedProfile, proxy) }
                        if (remaining.decrementAndGet() == 0 && !matchedAudioDevice.get()) {
                            onNoActiveAudioProfile?.invoke()
                        }
                    }
                }

                override fun onServiceDisconnected(disconnectedProfile: Int) = Unit
            }
            val requested = runCatching { adapter.getProfileProxy(applicationContext, listener, profile) }
                .onFailure { t ->
                    DiagnosticsLog.log("Service", "getProfileProxy($profile) failed: ${t.message}")
                }
                .getOrDefault(false)
            if (!requested && remaining.decrementAndGet() == 0 && !matchedAudioDevice.get()) {
                onNoActiveAudioProfile?.invoke()
            }
        }
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = evaluateAudioRoute()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = evaluateAudioRoute()
    }

    override fun onCreate() {
        super.onCreate()
        serviceDestroyed = false
        notificationManager = PodsNotificationManager(this)
        audioManager = getSystemService(AudioManager::class.java)
        mediaController = EarDetectionMediaController(this)
        sessionTracker = ActiveMediaSessionTracker(audioManager) { playing, inCall ->
            PodsRepository.autoEq.onPlaybackStateChanged(playing, inCall)
        }

        aacpClient = BluetoothAacpClient(
            context = this,
            onConversationAwareness = { status -> mediaController.onConversationAwarenessStatus(status) },
            onInEarWhileAudioDisconnected = { device -> requestA2dpConnect(device, force = false) },
        )
        headGestureCallController = HeadGestureCallController(
            context = this,
            onStartHeadTracking = { aacpClient.setHeadTracking(true) },
            onStopHeadTracking = { aacpClient.setHeadTracking(false) },
        )
        bluetoothCoordinator = BluetoothEventCoordinator(
            isAutoConnectEnabled = { AppSettings.autoConnectEnabled.value },
            onConnectDevice = { address ->
                cancelManualReconnectTimeout()
                resolveDevice(address)?.let { device ->
                    aacpClient.connect(device, silentProbe = false)
                }
            },
            onSilentProbeDevice = { address ->
                resolveDevice(address)?.let { device ->
                    aacpClient.connect(device, silentProbe = true)
                }
            },
            onDisconnectDevice = { address ->
                cancelManualReconnectTimeout()
                DiagnosticsLog.log("Service", "Bluetooth disconnected/off (${address ?: "adapter"})")
                if (address == null) {
                    aacpClient.onBluetoothOff()
                } else {
                    aacpClient.cancel(address)
                    if (!PodsRepository.state.value.previewDemoMode) {
                        PodsRepository.onDisconnected()
                    }
                }
                mediaController.reset()
            },
            onQueryActiveProfiles = {
                DiagnosticsLog.log("Service", "Bluetooth adapter ON; querying active A2DP/Headset profiles")
                aacpClient.evaluateInitialConnectionState()
                queryConnectedProfiles()
            },
        )

        val internalFilter = IntentFilter().apply {
            addAction(PodsNotificationManager.ACTION_CYCLE_ANC)
            addAction(PodsNotificationManager.ACTION_TOGGLE_EQ)
            addAction(ACTION_SET_MODE)
            addAction(ACTION_RECONNECT)
        }
        ContextCompat.registerReceiver(
            this, internalActionReceiver, internalFilter, ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        val externalFilter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction("android.media.action.OPEN_AUDIO_EFFECT_CONTROL_SESSION")
            addAction("android.media.action.CLOSE_AUDIO_EFFECT_CONTROL_SESSION")
        }
        ContextCompat.registerReceiver(
            this, externalEventReceiver, externalFilter, ContextCompat.RECEIVER_EXPORTED,
        )

        audioManager.registerAudioDeviceCallback(audioDeviceCallback, null)
        mediaController.start()
        headGestureCallController.start()
        sessionTracker.start()

        PodsRepository.onSendAacpPacket = { aacpClient.send(it) }
        PodsRepository.onSetHeadTracking = { enabled -> aacpClient.setHeadTracking(enabled) }
        PodsRepository.onEarDetectionEvent = { ear -> mediaController.onEarStateChanged(ear) }
        PodsRepository.onHeadGestureDetected = { gesture -> headGestureCallController.onGestureDetected(gesture) }
        PodsRepository.onDisconnectRequested = { disconnectActiveDevice() }
        PodsRepository.onRenameAlias = { name -> applyDeviceAliasBestEffort(name) }
        PodsRepository.onStateUpdatedForNotification = { syncSurface() }
        aacpClient.evaluateInitialConnectionState()

        serviceScope.launch {
            var prevConnected = false
            PodsRepository.state.collect { st ->
                if (st.isConnected && !prevConnected) {
                    evaluateAudioRoute()
                }
                prevConnected = st.isConnected
            }
        }

        serviceScope.launch {
            combine(
                AppSettings.liveNotificationEnabled.state,
                AppSettings.liveNotificationActions.state,
                AppSettings.lowBatteryAlertEnabled.state,
                AppSettings.lowBatteryThreshold.state,
                AppSettings.silentStandbyMonitor.state,
            ) { _, _, _, _, _ -> Unit }
                .drop(1)
                .collect { syncSurface() }
        }

        evaluateAudioRoute()
        CompanionDeviceBridge.ensureObservingPresence(
            this,
            AppSettings.lastDeviceAddress.value.ifBlank { null },
        )
        syncSurface()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val startedFromBackground = intent?.getBooleanExtra(EXTRA_STARTED_FROM_BACKGROUND, false) == true
        if (startedFromBackground) {
            promoteToForegroundIfNeeded()
        }
        when (intent?.action) {
            ACTION_SET_MODE -> {
                promoteToForegroundIfNeeded()
                if (!isForeground && !hasBluetoothPermissions(this)) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                val code = intent.getIntExtra(EXTRA_MODE_CODE, -1)
                if (code in 1..4) {
                    PodsRepository.setListeningMode(ListeningMode.fromCode(code.toByte()))
                }
            }
            ACTION_CONNECT_DEVICE -> {
                val device = extractBluetoothDevice(intent)
                if (device != null && AppSettings.autoConnectEnabled.value) {
                    val candidate = toCandidate(device)
                    if (candidate != null) {
                        rememberDevice(device)
                        bluetoothCoordinator.onAclConnected(candidate)
                    }
                }
            }
            ACTION_RECONNECT -> {
                handleManualReconnect()
            }
            ACTION_CHECK_ACTIVE_PROFILES,
            null,
            -> {
                aacpClient.evaluateInitialConnectionState()
                if (AppSettings.autoConnectEnabled.value) {
                    queryConnectedProfiles()
                }
            }
        }
        syncSurface()
        return if (AppSettings.autoConnectEnabled.value) START_STICKY else START_NOT_STICKY
    }

    @Synchronized
    private fun promoteToForegroundIfNeeded(
        state: PodsUiState = PodsRepository.state.value,
        activeEqCurve: TargetCurve? = PodsRepository.activeEqCurve(),
        activeEqCustomName: String? = PodsRepository.activeEqCustomName(),
    ): Notification? {
        if (isForeground) return null
        val showActions = AppSettings.liveNotificationActions.value
        val notification = notificationManager.buildLiveNotification(
            state = state,
            activeEqCurve = activeEqCurve,
            showActions = state.isConnected && showActions,
            activeEqCustomName = activeEqCustomName,
        )
        return try {
            startForeground(
                PodsNotificationManager.NOTIF_ID_LIVE_STATUS,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
            isForeground = true
            if (state.isConnected) {
                notificationManager.markLiveNotificationPosted(
                    state = state,
                    activeEqCurve = activeEqCurve,
                    showActions = showActions,
                    activeEqCustomName = activeEqCustomName,
                )
            }
            null
        } catch (e: ForegroundServiceStartNotAllowedException) {
            DiagnosticsLog.log("Service", "FGS promotion deferred (API 31+ policy): ${e.message}")
            if (state.isConnected) notification else null
        } catch (t: Throwable) {
            DiagnosticsLog.log("Service", "startForeground skipped: ${t.message}")
            if (state.isConnected) notification else null
        }
    }

    @Synchronized
    private fun syncSurface() {
        val state = PodsRepository.state.value
        val eqCurve = PodsRepository.activeEqCurve()
        val eqCustomName = PodsRepository.activeEqCustomName()
        var fallbackLiveNotification: Notification? = null
        val keepStandbyForeground = AppSettings.liveNotificationEnabled.value &&
            AppSettings.silentStandbyMonitor.value &&
            AppSettings.autoConnectEnabled.value
        val hasActiveProbe = aacpClient.activeDeviceAddress != null

        if ((state.isConnected && AppSettings.liveNotificationEnabled.value) || keepStandbyForeground) {
            fallbackLiveNotification = promoteToForegroundIfNeeded(
                state = state,
                activeEqCurve = eqCurve,
                activeEqCustomName = eqCustomName,
            )
        } else if (isForeground && !hasActiveProbe) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            isForeground = false
            notificationManager.onForegroundRemoved()
        }
        notificationManager.update(
            state,
            eqCurve,
            fallbackLiveNotification = fallbackLiveNotification,
            activeEqCustomName = eqCustomName,
        )
        PodsWidgetUpdater.updateAll(this, state)
    }

    private fun evaluateAudioRoute() {
        val connectedMac = PodsRepository.state.value.deviceAddress
        val mediaDevices = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            runCatching { audioManager.getAudioDevicesForAttributes(attrs) }
                .getOrElse { audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList() }
        } else {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        }
        val routedToBt = mediaDevices.any { info ->
            val isBtType = info.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                info.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                info.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                info.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
            if (!isBtType) return@any false
            val devAddr = runCatching { info.address }.getOrNull()
            if (!connectedMac.isNullOrBlank() && !devAddr.isNullOrBlank()) {
                devAddr.equals(connectedMac, ignoreCase = true)
            } else {
                true
            }
        }
        PodsRepository.autoEq.onAudioRouteChanged(routedToBt)
    }

    @SuppressLint("MissingPermission")
    private fun applyDeviceAliasBestEffort(name: String) {
        val address = PodsRepository.state.value.deviceAddress ?: return
        if (!BluetoothAacpClient.hasBluetoothConnectPermission(this)) return
        val device = resolveDevice(address) ?: return
        runCatching { device.setAlias(name) }
            .onFailure { t -> DiagnosticsLog.log("Service", "setAlias skipped: ${t.message}") }
    }

    @SuppressLint("MissingPermission")
    private fun disconnectActiveDevice() {
        val address = PodsRepository.state.value.deviceAddress ?: aacpClient.activeDeviceAddress
        aacpClient.cancel(address)
        mediaController.reset()
        if (!PodsRepository.state.value.previewDemoMode) {
            PodsRepository.onDisconnected(DisconnectReason.NONE)
        }
        syncSurface()
    }

    override fun onDestroy() {
        serviceDestroyed = true
        serviceScope.cancel()
        synchronized(pendingDevicesByAddress) { pendingDevicesByAddress.clear() }
        runCatching { unregisterReceiver(internalActionReceiver) }
        runCatching { unregisterReceiver(externalEventReceiver) }
        runCatching { audioManager.unregisterAudioDeviceCallback(audioDeviceCallback) }
        if (::headGestureCallController.isInitialized) headGestureCallController.stop()
        if (::mediaController.isInitialized) mediaController.stop()
        if (::sessionTracker.isInitialized) sessionTracker.stop()
        if (::aacpClient.isInitialized) aacpClient.stop()
        if (::notificationManager.isInitialized) notificationManager.dismissAll()
        PodsRepository.onSendAacpPacket = null
        PodsRepository.onSetHeadTracking = null
        PodsRepository.onEarDetectionEvent = null
        PodsRepository.onHeadGestureDetected = null
        PodsRepository.onDisconnectRequested = null
        PodsRepository.onRenameAlias = null
        PodsRepository.onStateUpdatedForNotification = null
        PodsRepository.autoEq.releaseAllBackends()
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep the companion service alive when the user swipes the UI task from Recents
        // so AirPods auto-connect and background ear-detection continue working.
        if (AppSettings.autoConnectEnabled.value) {
            syncSurface()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val AUTO_A2DP_CONNECT_COOLDOWN_MS = 4_000L
        private const val MANUAL_RECONNECT_TIMEOUT_MS = 6_500L
        private const val EXTRA_STARTED_FROM_BACKGROUND = "started_from_background"
        const val ACTION_SET_MODE = "com.podspaw.action.SET_MODE"
        const val ACTION_RECONNECT = "com.podspaw.action.RECONNECT"
        const val EXTRA_MODE_CODE = "mode_code"
        const val ACTION_CHECK_ACTIVE_PROFILES = "com.podspaw.action.CHECK_ACTIVE_PROFILES"
        const val ACTION_CONNECT_DEVICE = "com.podspaw.action.CONNECT_DEVICE"

        fun hasBluetoothPermissions(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED

        private fun startServiceSafely(context: Context, intent: Intent, fromBackground: Boolean) {
            if (fromBackground) {
                intent.putExtra(EXTRA_STARTED_FROM_BACKGROUND, true)
                runCatching {
                    ContextCompat.startForegroundService(context, intent)
                }.onFailure { t ->
                    DiagnosticsLog.log("Service", "startForegroundService blocked (${intent.action}): ${t.message}")
                    runCatching { context.startService(intent.putExtra(EXTRA_STARTED_FROM_BACKGROUND, false)) }
                        .onFailure { fallbackErr ->
                            DiagnosticsLog.log("Service", "startService fallback skipped: ${fallbackErr.message}")
                        }
                }
            } else {
                runCatching {
                    context.startService(intent)
                }.onFailure { t ->
                    DiagnosticsLog.log("Service", "startService skipped (${intent.action}): ${t.message}")
                }
            }
        }

        fun startIfNeeded(
            context: Context,
            fromBackground: Boolean = !PodsPawApplication.hasVisibleActivity,
        ) {
            if (!AppSettings.autoConnectEnabled.value) return
            val intent = Intent(context, PodsService::class.java)
                .setAction(ACTION_CHECK_ACTIVE_PROFILES)
            startServiceSafely(context, intent, fromBackground)
        }

        fun startForDevice(
            context: Context,
            device: BluetoothDevice,
            fromBackground: Boolean = !PodsPawApplication.hasVisibleActivity,
        ) {
            if (!AppSettings.autoConnectEnabled.value) return
            val intent = Intent(context, PodsService::class.java)
                .setAction(ACTION_CONNECT_DEVICE)
                .putExtra(BluetoothDevice.EXTRA_DEVICE, device)
            startServiceSafely(context, intent, fromBackground)
        }

        fun requestReconnect(context: Context) {
            if (!hasBluetoothPermissions(context)) {
                PodsRepository.onDisconnected(DisconnectReason.MISSING_PERMISSION)
                return
            }
            runCatching {
                context.startService(
                    Intent(context, PodsService::class.java).setAction(ACTION_RECONNECT),
                )
            }.onFailure { t ->
                DiagnosticsLog.log("Service", "requestReconnect skipped: ${t.message}")
            }
        }
    }
}
