package com.podspaw.service

import android.annotation.SuppressLint
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.podspaw.R
import com.podspaw.audio.engine.ActiveMediaSessionTracker
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DiagnosticsLog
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

    private val internalActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                PodsNotificationManager.ACTION_CYCLE_ANC -> {
                    PodsRepository.cycleListeningMode()
                    syncSurface()
                }
                PodsNotificationManager.ACTION_TOGGLE_EQ -> {
                    PodsRepository.autoEq.toggleQuick()
                    syncSurface()
                }
                ACTION_SET_MODE -> {
                    val code = intent.getIntExtra(EXTRA_MODE_CODE, -1)
                    if (code in 1..4) {
                        PodsRepository.setListeningMode(ListeningMode.fromCode(code.toByte()))
                        syncSurface()
                    }
                }
            }
        }
    }

    private val externalEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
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
                    syncSurface()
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
        }
        ContextCompat.registerReceiver(
            this, internalActionReceiver, internalFilter, ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        val externalFilter = IntentFilter().apply {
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

        serviceScope.launch {
            combine(
                AppSettings.liveNotificationEnabled.state,
                AppSettings.liveNotificationActions.state,
                AppSettings.lowBatteryAlertEnabled.state,
                AppSettings.silentStandbyMonitor.state,
            ) { _, _, _, _ -> Unit }
                .drop(1)
                .collect { syncSurface() }
        }

        evaluateAudioRoute()
        syncSurface()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        syncSurface()
        return START_STICKY
    }

    @SuppressLint("InlinedApi")
    private fun syncSurface() {
        val state = PodsRepository.state.value
        val eqTag = PodsRepository.activeEqTag()
        val localizedMode = when (state.listeningMode) {
            ListeningMode.OFF -> getString(R.string.mode_off)
            ListeningMode.TRANSPARENCY -> getString(R.string.mode_transparency)
            ListeningMode.ADAPTIVE -> getString(R.string.mode_adaptive)
            ListeningMode.ANC -> getString(R.string.mode_anc)
        }
        val title = "${state.deviceName}  $localizedMode"
        val body = buildList {
            if (state.batterySummary.isNotBlank()) add(state.batterySummary)
            if (!eqTag.isNullOrBlank()) add(eqTag)
        }.joinToString("   ").ifBlank { getString(R.string.status_connected) }

        if (state.isConnected && AppSettings.liveNotificationEnabled.value) {
            val notification = notificationManager.buildLiveNotification(
                title = title,
                body = body,
                showActions = AppSettings.liveNotificationActions.value,
            )
            if (!isForeground) {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        startForeground(
                            PodsNotificationManager.NOTIF_ID_LIVE_STATUS,
                            notification,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
                        )
                    } else {
                        startForeground(PodsNotificationManager.NOTIF_ID_LIVE_STATUS, notification)
                    }
                    isForeground = true
                } catch (e: ForegroundServiceStartNotAllowedException) {
                    DiagnosticsLog.log("Service", "FGS promotion deferred (API 31+ policy): ${e.message}")
                } catch (t: Throwable) {
                    DiagnosticsLog.log("Service", "startForeground skipped: ${t.message}")
                }
            }
        } else if (isForeground && (!AppSettings.liveNotificationEnabled.value || !AppSettings.silentStandbyMonitor.value)) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            isForeground = false
        }
        notificationManager.update(state, eqTag)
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
        const val EXTRA_MODE_CODE = "mode_code"

        fun startIfNeeded(context: Context) {
            runCatching {
                context.startService(Intent(context, PodsService::class.java))
            }.onFailure { t ->
                DiagnosticsLog.log("Service", "startService skipped: ${t.message}")
            }
        }
    }
}
