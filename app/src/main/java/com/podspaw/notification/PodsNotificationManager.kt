package com.podspaw.notification

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.podspaw.MainActivity
import com.podspaw.R
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.PodsUiState

/**
 * Clean 2-channel notification manager for PodsPaw.
 * Replaces LibrePods's cluttered 3-channel / "Useless notification" setup.
 */
class PodsNotificationManager(private val context: Context) {
    private val nm = context.getSystemService(NotificationManager::class.java)
    private val stateMachine = NotificationStateMachine()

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
        }

        val batteryChannel = NotificationChannel(
            CHANNEL_BATTERY_ALERT,
            context.getString(R.string.notif_channel_battery_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.notif_channel_battery_desc)
            setShowBadge(true)
        }

        nm.createNotificationChannel(liveChannel)
        nm.createNotificationChannel(batteryChannel)
    }

    private fun canPostNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun buildLiveNotification(
        title: String,
        body: String,
        showActions: Boolean,
    ): Notification {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            context, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_LIVE_STATUS)
            .setSmallIcon(R.drawable.ic_stat_podspaw)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(openPending)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)

        if (showActions) {
            val cycleAncIntent = PendingIntent.getBroadcast(
                context, 1,
                Intent(ACTION_CYCLE_ANC).setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val toggleEqIntent = PendingIntent.getBroadcast(
                context, 2,
                Intent(ACTION_TOGGLE_EQ).setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, context.getString(R.string.notif_action_anc), cycleAncIntent)
            builder.addAction(0, context.getString(R.string.notif_action_eq), toggleEqIntent)
        }
        return builder.build()
    }

    fun update(state: PodsUiState, activeEqTag: String?) {
        if (!canPostNotifications()) return
        val effects = stateMachine.evaluate(
            state = state,
            liveStatusEnabled = AppSettings.liveNotificationEnabled.value,
            liveActionsEnabled = AppSettings.liveNotificationActions.value,
            silentStandbyEnabled = AppSettings.silentStandbyMonitor.value,
            lowBatteryAlertEnabled = AppSettings.lowBatteryAlertEnabled.value,
            lowBatteryThreshold = AppSettings.lowBatteryThreshold.value,
            activeEqTag = activeEqTag,
        )

        for (effect in effects) {
            when (effect) {
                is NotificationActionEffect.ShowLiveStatus -> {
                    nm.notify(
                        NOTIF_ID_LIVE_STATUS,
                        buildLiveNotification(effect.title, effect.body, effect.showActions),
                    )
                }

                NotificationActionEffect.DismissLiveStatus -> {
                    nm.cancel(NOTIF_ID_LIVE_STATUS)
                }

                is NotificationActionEffect.ShowLowBatteryAlert -> {
                    val alert = NotificationCompat.Builder(context, CHANNEL_BATTERY_ALERT)
                        .setSmallIcon(R.drawable.ic_stat_podspaw)
                        .setContentTitle(effect.deviceName)
                        .setContentText("${effect.componentLabel} ${effect.level}%")
                        .setAutoCancel(true)
                        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                        .build()
                    nm.notify(NOTIF_ID_BATTERY_ALERT, alert)
                }
            }
        }
    }

    fun dismissAll() {
        nm.cancel(NOTIF_ID_LIVE_STATUS)
        nm.cancel(NOTIF_ID_BATTERY_ALERT)
    }
}
