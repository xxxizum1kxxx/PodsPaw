package com.podspaw.notification

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.podspaw.MainActivity
import com.podspaw.R
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.ListeningMode

/**
 * Clean 2-channel notification manager for PodsPaw.
 * Replaces LibrePods's cluttered 3-channel / "Useless notification" setup:
 * 1. [CHANNEL_LIVE_STATUS]: strictly silent single status card shown only while connected
 *    (or optional silent standby), dismissed cleanly on disconnect.
 * 2. [CHANNEL_BATTERY_ALERT]: fires at most once per discharge cycle per bud (with hysteresis).
 * Zero connection-error, retry, or socket-failure notification spam.
 */
class PodsNotificationManager(private val context: Context) {
    private val nm: NotificationManager? = context.getSystemService(NotificationManager::class.java)
    private val nmCompat: NotificationManagerCompat = NotificationManagerCompat.from(context)
    private val stateMachine = NotificationStateMachine()

    private data class LiveRenderKey(
        val title: String,
        val body: String,
        val showActions: Boolean,
    )

    private var lastLiveKey: LiveRenderKey? = null

    companion object {
        const val CHANNEL_LIVE_STATUS = "podspaw_live_status"
        const val CHANNEL_BATTERY_ALERT = "podspaw_battery_alert"
        const val NOTIF_ID_LIVE_STATUS = 1001
        const val NOTIF_ID_BATTERY_ALERT = 1002

        const val ACTION_CYCLE_ANC = "com.podspaw.action.CYCLE_ANC"
        const val ACTION_TOGGLE_EQ = "com.podspaw.action.TOGGLE_EQ"
    }

    init {
        ensureChannels()
    }

    fun ensureChannels() {
        val manager = nm ?: return
        val liveChannel = NotificationChannel(
            CHANNEL_LIVE_STATUS,
            context.getString(R.string.notif_channel_live_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.notif_channel_live_desc)
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val batteryChannel = NotificationChannel(
            CHANNEL_BATTERY_ALERT,
            context.getString(R.string.notif_channel_battery_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.notif_channel_battery_desc)
            setShowBadge(true)
        }

        manager.createNotificationChannel(liveChannel)
        manager.createNotificationChannel(batteryChannel)
    }

    private fun canPostNotifications(): Boolean {
        if (!nmCompat.areNotificationsEnabled()) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun openAppPendingIntent(requestCode: Int): PendingIntent {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun buildLiveNotification(
        title: String,
        body: String,
        showActions: Boolean,
    ): Notification {
        val builder = NotificationCompat.Builder(context, CHANNEL_LIVE_STATUS)
            .setSmallIcon(R.drawable.ic_stat_podspaw)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(openAppPendingIntent(requestCode = 0))
            .setCategory(Notification.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)

        if (showActions) {
            val cycleAncIntent = PendingIntent.getBroadcast(
                context,
                1,
                Intent(ACTION_CYCLE_ANC).setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val toggleEqIntent = PendingIntent.getBroadcast(
                context,
                2,
                Intent(ACTION_TOGGLE_EQ).setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, context.getString(R.string.notif_action_anc), cycleAncIntent)
            builder.addAction(0, context.getString(R.string.notif_action_eq), toggleEqIntent)
        }
        return builder.build()
    }

    @SuppressLint("MissingPermission")
    fun update(state: PodsUiState, activeEqTag: String?) {
        val effects = stateMachine.evaluate(
            state = state,
            liveStatusEnabled = AppSettings.liveNotificationEnabled.value,
            liveActionsEnabled = AppSettings.liveNotificationActions.value,
            silentStandbyEnabled = AppSettings.silentStandbyMonitor.value,
            lowBatteryAlertEnabled = AppSettings.lowBatteryAlertEnabled.value,
            lowBatteryThreshold = AppSettings.lowBatteryThreshold.value,
            activeEqTag = activeEqTag,
        )

        val manager = nm ?: return
        val allowedToPost = canPostNotifications()
        val lowBatteryAlerts = mutableListOf<NotificationActionEffect.ShowLowBatteryAlert>()

        for (effect in effects) {
            when (effect) {
                is NotificationActionEffect.ShowLiveStatus -> {
                    if (!allowedToPost) continue
                    val localizedTitle: String
                    val localizedBody: String
                    if (effect.isStandby) {
                        localizedTitle = context.getString(R.string.app_name)
                        localizedBody = context.getString(R.string.status_disconnected)
                    } else {
                        val modeLabel = when (effect.listeningMode) {
                            ListeningMode.OFF -> context.getString(R.string.mode_off)
                            ListeningMode.TRANSPARENCY -> context.getString(R.string.mode_transparency)
                            ListeningMode.ADAPTIVE -> context.getString(R.string.mode_adaptive)
                            ListeningMode.ANC -> context.getString(R.string.mode_anc)
                        }
                        localizedTitle = "${effect.deviceName}  $modeLabel"
                        val bodyParts = buildList {
                            if (effect.batterySummary.isNotBlank()) add(effect.batterySummary)
                            if (!effect.eqTag.isNullOrBlank()) add(effect.eqTag)
                        }
                        localizedBody = bodyParts.joinToString("   ")
                            .ifBlank { context.getString(R.string.status_connected) }
                    }

                    val key = LiveRenderKey(localizedTitle, localizedBody, effect.showActions)
                    if (key != lastLiveKey) {
                        try {
                            manager.notify(
                                NOTIF_ID_LIVE_STATUS,
                                buildLiveNotification(localizedTitle, localizedBody, effect.showActions),
                            )
                            lastLiveKey = key
                        } catch (_: SecurityException) {
                            lastLiveKey = null
                        }
                    }
                }

                NotificationActionEffect.DismissLiveStatus -> {
                    manager.cancel(NOTIF_ID_LIVE_STATUS)
                    lastLiveKey = null
                }

                is NotificationActionEffect.ShowLowBatteryAlert -> {
                    lowBatteryAlerts += effect
                }
            }
        }

        if (!state.isConnected || !AppSettings.lowBatteryAlertEnabled.value) {
            manager.cancel(NOTIF_ID_BATTERY_ALERT)
        } else if (allowedToPost && lowBatteryAlerts.isNotEmpty()) {
            val deviceName = lowBatteryAlerts.first().deviceName
            val summary = lowBatteryAlerts.joinToString("   ") { alert ->
                val label = when (alert.component) {
                    BatteryComponent.LEFT -> context.getString(R.string.battery_left)
                    BatteryComponent.RIGHT -> context.getString(R.string.battery_right)
                    BatteryComponent.CASE -> context.getString(R.string.battery_case)
                }
                "$label ${alert.level}%"
            }
            val notification = NotificationCompat.Builder(context, CHANNEL_BATTERY_ALERT)
                .setSmallIcon(R.drawable.ic_stat_podspaw)
                .setContentTitle(deviceName)
                .setContentText(summary)
                .setContentIntent(openAppPendingIntent(requestCode = 3))
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            try {
                manager.notify(NOTIF_ID_BATTERY_ALERT, notification)
            } catch (_: SecurityException) {
                // Permission revoked concurrently on API 33+.
            }
        }
    }

    fun dismissAll() {
        nm?.cancel(NOTIF_ID_LIVE_STATUS)
        nm?.cancel(NOTIF_ID_BATTERY_ALERT)
        lastLiveKey = null
        stateMachine.resetCycle()
    }
}
