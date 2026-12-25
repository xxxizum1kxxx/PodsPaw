package com.podspaw.service

import android.annotation.SuppressLint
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
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.PodsRepository
import com.podspaw.notification.PodsNotificationManager
import com.podspaw.protocol.AacpPacketCodec
import com.podspaw.protocol.BluetoothAacpClient

/**
 * Lightweight companion service for AirPods connection events, inline notification
 * actions, and automatic audio-route detection for Auto-EQ (bypassing on phone speakers).
 *
 * Unlike LibrePods, PodsService does NOT post a permanent "Useless notification" when
 * disconnected; it only enters foreground with the clean live status card while AirPods
 * are connected (or if the user explicitly enables Silent Standby Monitor).
 */
class PodsService : Service() {
    private lateinit var notificationManager: PodsNotificationManager
    private lateinit var audioManager: AudioManager
    private lateinit var aacpClient: BluetoothAacpClient
    private var isForeground = false

    private val actionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                PodsNotificationManager.ACTION_CYCLE_ANC -> {
                    PodsRepository.cycleListeningMode()
                    syncNotification()
                }

                PodsNotificationManager.ACTION_TOGGLE_EQ -> {
                    PodsRepository.autoEq.toggleBypass()
                    syncNotification()
                }

                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    DiagnosticsLog.log("Service", "Bluetooth ACL disconnected")
                    PodsRepository.onDisconnected()
                    syncNotification()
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

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            evaluateAudioRoute()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            evaluateAudioRoute()
        }
    }

    override fun onCreate() {
        super.onCreate()
        notificationManager = PodsNotificationManager(this)
        audioManager = getSystemService(AudioManager::class.java)

        val filter = IntentFilter().apply {
            addAction(PodsNotificationManager.ACTION_CYCLE_ANC)
            addAction(PodsNotificationManager.ACTION_TOGGLE_EQ)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction("android.media.action.OPEN_AUDIO_EFFECT_CONTROL_SESSION")
            addAction("android.media.action.CLOSE_AUDIO_EFFECT_CONTROL_SESSION")
        }
        ContextCompat.registerReceiver(this, actionReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        audioManager.registerAudioDeviceCallback(audioDeviceCallback, null)
        aacpClient = BluetoothAacpClient(this)
        PodsRepository.onListeningModeCommand = { aacpClient.send(AacpPacketCodec.encodeListeningMode(it)) }
        PodsRepository.onConversationalAwarenessCommand = {
            aacpClient.send(AacpPacketCodec.encodeConversationalAwareness(it))
        }
        PodsRepository.onAdaptiveStrengthCommand = {
            aacpClient.send(AacpPacketCodec.encodeAdaptiveStrength(it))
        }
        PodsRepository.onHardwareEqCommand = { aacpClient.send(it.toPacket()) }
        PodsRepository.onRenameCommand = { aacpClient.send(AacpPacketCodec.encodeRenamePacket(it)) }
        PodsRepository.onStateUpdatedForNotification = { syncNotification() }
        aacpClient.start()
        evaluateAudioRoute()
        syncNotification()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        syncNotification()
        return START_STICKY
    }

    @SuppressLint("InlinedApi")
    private fun syncNotification() {
        val state = PodsRepository.state.value
        val eqTag = PodsRepository.activeEqTag()
        if (state.isConnected) {
            val notification = notificationManager.buildLiveNotification(
                title = "${state.deviceName}  ${state.listeningMode.name}",
                body = buildList {
                    if (state.batterySummary.isNotBlank()) add(state.batterySummary)
                    if (!eqTag.isNullOrBlank()) add(eqTag)
                }.joinToString("   ").ifBlank { "Connected" },
                showActions = com.podspaw.core.settings.AppSettings.liveNotificationActions.value,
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
                } catch (t: Throwable) {
                    DiagnosticsLog.log("Service", "startForeground skipped: ${t.message}")
                }
            }
        } else if (isForeground && !com.podspaw.core.settings.AppSettings.silentStandbyMonitor.value) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            isForeground = false
        }
        notificationManager.update(state, eqTag)
    }

    private fun evaluateAudioRoute() {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val routedToBt = outputs.any { info ->
            info.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                info.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    (info.type == AudioDeviceInfo.TYPE_BLE_HEADSET || info.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
        }
        PodsRepository.autoEq.onAudioRouteChanged(routedToBt)
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(actionReceiver)
        } catch (_: Throwable) {
        }
        try {
            audioManager.unregisterAudioDeviceCallback(audioDeviceCallback)
        } catch (_: Throwable) {
        }
        if (::aacpClient.isInitialized) aacpClient.stop()
        PodsRepository.onListeningModeCommand = null
        PodsRepository.onConversationalAwarenessCommand = null
        PodsRepository.onAdaptiveStrengthCommand = null
        PodsRepository.onHardwareEqCommand = null
        PodsRepository.onRenameCommand = null
        PodsRepository.onStateUpdatedForNotification = null
        PodsRepository.autoEq.releaseAllBackends()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun startIfNeeded(context: Context) {
            val intent = Intent(context, PodsService::class.java)
            try {
                context.startService(intent)
            } catch (t: Throwable) {
                DiagnosticsLog.log("Service", "startService skipped: ${t.message}")
            }
        }
    }
}
