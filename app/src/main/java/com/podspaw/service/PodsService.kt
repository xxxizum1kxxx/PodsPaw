package com.podspaw.service

import android.Manifest
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.podspaw.audio.engine.ActiveMediaSessionTracker
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.DisconnectReason
import com.podspaw.data.PodsRepository
import com.podspaw.feature.widgets.PodsWidgetUpdater
import com.podspaw.notification.PodsNotificationManager
import com.podspaw.protocol.BluetoothAacpClient
import com.podspaw.protocol.ListeningMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * Companion service uniting:
 * - Dual-transport [BluetoothAacpClient] (BR/EDR L2CAP AACP + ATT + BLE Proximity)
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
    private lateinit var sessionTracker: ActiveMediaSessionTracker
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var isForeground = false
    private var justCreated = false

    private val internalActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                PodsNotificationManager.ACTION_CYCLE_ANC -> {
                    PodsRepository.cycleListeningMode()
                }
                PodsNotificationManager.ACTION_TOGGLE_EQ -> {
                    PodsRepository.autoEq.toggleQuick()
                    if (PodsRepository.autoEq.state.value.enabled) {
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
                    aacpClient.reconnectNow()
                    syncSurface()
                }
            }
        }
    }

    private val externalEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                        BluetoothAdapter.STATE_ON -> {
                            DiagnosticsLog.log("Service", "Bluetooth turned ON — resetting backoff")
                            aacpClient.reconnectNow()
                            syncSurface()
                        }
                        BluetoothAdapter.STATE_TURNING_OFF,
                        BluetoothAdapter.STATE_OFF -> {
                            DiagnosticsLog.log("Service", "Bluetooth turned OFF")
                            aacpClient.onBluetoothOff()
                            mediaController.reset()
                            syncSurface()
                        }
                    }
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val device = extractBluetoothDevice(intent)
                    val currentAddr = PodsRepository.state.value.deviceAddress
                    if (currentAddr != null && device != null &&
                        !device.address.equals(currentAddr, ignoreCase = true)
                    ) {
                        // Ignore unrelated Bluetooth devices (watches, keyboards, car kits).
                        return
                    }
                    DiagnosticsLog.log("Service", "AirPods ACL disconnected (${device?.address})")
                    PodsRepository.onDisconnected()
                    mediaController.reset()
                }
                "android.media.action.OPEN_AUDIO_EFFECT_CONTROL_SESSION" -> {
                    val sessionId = intent.getIntExtra("android.media.extra.AUDIO_SESSION", -1)
                    if (sessionId > 0) PodsRepository.autoEq.onSessionOpened(sessionId)
                }
                "android.media.action.CLOSE_AUDIO_EFFECT_CONTROL_SESSION" -> {
                    val sessionId = intent.getIntExtra("android.media.extra.AUDIO_SESSION", -1)
                    if (sessionId > 0) PodsRepository.autoEq.onSessionClosed(sessionId)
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

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = evaluateAudioRoute()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = evaluateAudioRoute()
    }

    override fun onCreate() {
        super.onCreate()
        notificationManager = PodsNotificationManager(this)
        audioManager = getSystemService(AudioManager::class.java)
        mediaController = EarDetectionMediaController(this)
        sessionTracker = ActiveMediaSessionTracker(audioManager) { playing, inCall ->
            PodsRepository.autoEq.onPlaybackStateChanged(playing, inCall)
        }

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
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction("android.media.action.OPEN_AUDIO_EFFECT_CONTROL_SESSION")
            addAction("android.media.action.CLOSE_AUDIO_EFFECT_CONTROL_SESSION")
        }
        ContextCompat.registerReceiver(
            this, externalEventReceiver, externalFilter, ContextCompat.RECEIVER_EXPORTED,
        )

        audioManager.registerAudioDeviceCallback(audioDeviceCallback, null)
        sessionTracker.start()

        aacpClient = BluetoothAacpClient(
            context = this,
            onConversationAwareness = { status -> mediaController.onConversationAwarenessStatus(status) },
        )
        PodsRepository.onSendAacpPacket = { aacpClient.send(it) }
        PodsRepository.onSendAttWrite = { handle, data -> aacpClient.writeAtt(handle, data) }
        PodsRepository.onEarDetectionEvent = { ear -> mediaController.onEarStateChanged(ear) }
        PodsRepository.onCameraShutterTrigger = { _, _ -> mediaController.triggerCameraShutter() }
        PodsRepository.onStateUpdatedForNotification = { syncSurface() }
        aacpClient.start()
        justCreated = true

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
        syncSurface()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val skipInitialReconnect = justCreated
        justCreated = false
        if (intent?.action == ACTION_RECONNECT && !skipInitialReconnect) {
            DiagnosticsLog.log("Service", "Reconnect requested")
            aacpClient.reconnectNow()
        }
        syncSurface()
        return START_STICKY
    }

    @Synchronized
    private fun syncSurface() {
        val state = PodsRepository.state.value
        val eqTag = PodsRepository.activeEqTag()
        var fallbackLiveNotification: Notification? = null

        if (state.isConnected && AppSettings.liveNotificationEnabled.value) {
            if (!isForeground) {
                val showActions = AppSettings.liveNotificationActions.value
                val notification = notificationManager.buildLiveNotification(
                    state = state,
                    activeEqTag = eqTag,
                    showActions = showActions,
                )
                try {
                    startForeground(
                        PodsNotificationManager.NOTIF_ID_LIVE_STATUS,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
                    )
                    isForeground = true
                    notificationManager.markLiveNotificationPosted(
                        state = state,
                        activeEqTag = eqTag,
                        showActions = showActions,
                    )
                } catch (e: ForegroundServiceStartNotAllowedException) {
                    fallbackLiveNotification = notification
                    DiagnosticsLog.log("Service", "FGS promotion deferred (API 31+ policy): ${e.message}")
                } catch (t: Throwable) {
                    fallbackLiveNotification = notification
                    DiagnosticsLog.log("Service", "startForeground skipped: ${t.message}")
                }
            }
        } else if (isForeground && (!AppSettings.liveNotificationEnabled.value || !AppSettings.silentStandbyMonitor.value)) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            isForeground = false
            notificationManager.onForegroundRemoved()
        }
        notificationManager.update(state, eqTag, fallbackLiveNotification = fallbackLiveNotification)
        PodsWidgetUpdater.updateAll(this, state)
    }

    private fun evaluateAudioRoute() {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val routedToBt = outputs.any { info ->
            info.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                info.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                info.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                info.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
        }
        PodsRepository.autoEq.onAudioRouteChanged(routedToBt)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        runCatching { unregisterReceiver(internalActionReceiver) }
        runCatching { unregisterReceiver(externalEventReceiver) }
        runCatching { audioManager.unregisterAudioDeviceCallback(audioDeviceCallback) }
        if (::mediaController.isInitialized) mediaController.reset()
        if (::sessionTracker.isInitialized) sessionTracker.stop()
        if (::aacpClient.isInitialized) aacpClient.stop()
        if (::notificationManager.isInitialized) notificationManager.dismissAll()
        PodsRepository.onSendAacpPacket = null
        PodsRepository.onSendAttWrite = null
        PodsRepository.onEarDetectionEvent = null
        PodsRepository.onCameraShutterTrigger = null
        PodsRepository.onStateUpdatedForNotification = null
        PodsRepository.autoEq.releaseAllBackends()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_SET_MODE = "com.podspaw.action.SET_MODE"
        const val ACTION_RECONNECT = "com.podspaw.action.RECONNECT"
        const val EXTRA_MODE_CODE = "mode_code"

        fun hasBluetoothPermissions(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED

        fun startIfNeeded(context: Context) {
            runCatching {
                context.startService(Intent(context, PodsService::class.java))
            }.onFailure { t ->
                DiagnosticsLog.log("Service", "startService skipped: ${t.message}")
            }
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
