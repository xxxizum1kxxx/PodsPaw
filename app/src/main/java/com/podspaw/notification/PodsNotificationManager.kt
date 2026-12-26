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
    private var liveNotificationDismissed: Boolean = false

    private val openLiveStatusPendingIntent: PendingIntent by lazy {
        openAppPendingIntent(requestCode = 0)
    }

    private val openBatteryAlertPendingIntent: PendingIntent by lazy {
        openAppPendingIntent(requestCode = 3)
    }

    private val cycleAncPendingIntent: PendingIntent by lazy {
        PendingIntent.getBroadcast(
            context,
            1,
            Intent(ACTION_CYCLE_ANC).setPackage(context.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private val toggleEqPendingIntent: PendingIntent by lazy {
        PendingIntent.getBroadcast(
            context,
            2,
            Intent(ACTION_TOGGLE_EQ).setPackage(context.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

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

    private fun formatLiveStatus(
        deviceName: String,
        listeningMode: ListeningMode,
        batterySummary: String,
        eqTag: String?,
        showActions: Boolean,
    ): LiveRenderKey {
        val (title, body) = formatLiveNotificationContent(
            deviceName = deviceName.ifBlank { context.getString(R.string.app_name) },
            modeLabel = listeningMode.localizedLabel(context),
            batterySummary = batterySummary,
            eqTag = eqTag,
            connectedFallback = context.getString(R.string.status_connected),
        )
        return LiveRenderKey(title = title, body = body, showActions = showActions)
    }

    private fun formatStandbyStatus(): LiveRenderKey = LiveRenderKey(
        title = context.getString(R.string.app_name),
        body = context.getString(R.string.status_disconnected),
        showActions = false,
    )

    fun buildLiveNotification(
        state: PodsUiState,
        activeEqTag: String?,
        showActions: Boolean = AppSettings.liveNotificationActions.value,
    ): Notification {
        val key = formatLiveStatus(
            deviceName = state.deviceName,
            listeningMode = state.listeningMode,
            batterySummary = state.batterySummary,
            eqTag = activeEqTag,
            showActions = showActions,
        )
        return buildLiveNotification(key.title, key.body, key.showActions)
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
            .setContentIntent(openLiveStatusPendingIntent)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)

        if (showActions) {
            builder.addAction(0, context.getString(R.string.notif_action_anc), cycleAncPendingIntent)
            builder.addAction(0, context.getString(R.string.notif_action_eq), toggleEqPendingIntent)
        }
        return builder.build()
    }

    /**
     * Records a live status notification that was already posted via `Service.startForeground()`
     * so the immediate [update] call does not build and post a duplicate copy via `nm.notify()`.
     */
    @Synchronized
    fun markLiveNotificationPosted(
        state: PodsUiState,
        activeEqTag: String?,
        showActions: Boolean = AppSettings.liveNotificationActions.value,
    ) {
        lastLiveKey = formatLiveStatus(
            deviceName = state.deviceName,
            listeningMode = state.listeningMode,
            batterySummary = state.batterySummary,
            eqTag = activeEqTag,
            showActions = showActions,
        )
        liveNotificationDismissed = false
    }

    /**
     * Clears the cached live notification state when `Service.stopForeground(STOP_FOREGROUND_REMOVE)`
     * removes the notification so a subsequent reconnect or standby transition posts cleanly.
     */
    @Synchronized
    fun onForegroundRemoved() {
        lastLiveKey = null
        liveNotificationDismissed = false
        stateMachine.invalidateLiveStatus()
    }

    @SuppressLint("MissingPermission")
    private fun postLiveNotificationIfChanged(
        manager: NotificationManager,
        key: LiveRenderKey,
        fallbackNotification: Notification? = null,
    ) {
        if (key != lastLiveKey) {
            val notification = fallbackNotification
                ?: buildLiveNotification(key.title, key.body, key.showActions)
            try {
                manager.notify(NOTIF_ID_LIVE_STATUS, notification)
                lastLiveKey = key
                liveNotificationDismissed = false
            } catch (_: SecurityException) {
                lastLiveKey = null
                stateMachine.invalidateLiveStatus()
            }
        }
    }

    @Synchronized
    @SuppressLint("MissingPermission")
    fun update(
        state: PodsUiState,
        activeEqTag: String?,
        fallbackLiveNotification: Notification? = null,
    ) {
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
                    if (!allowedToPost) {
                        lastLiveKey = null
                        stateMachine.invalidateLiveStatus()
                        continue
                    }
                    val key = formatLiveStatus(
                        deviceName = effect.deviceName,
                        listeningMode = effect.listeningMode,
                        batterySummary = effect.batterySummary,
                        eqTag = effect.eqTag,
                        showActions = effect.showActions,
                    )
                    postLiveNotificationIfChanged(manager, key, fallbackLiveNotification)
                }

                NotificationActionEffect.ShowStandbyStatus -> {
                    if (!allowedToPost) {
                        lastLiveKey = null
                        stateMachine.invalidateLiveStatus()
                        continue
                    }
                    postLiveNotificationIfChanged(manager, formatStandbyStatus())
                }

                NotificationActionEffect.DismissLiveStatus -> {
                    if (!liveNotificationDismissed) {
                        manager.cancel(NOTIF_ID_LIVE_STATUS)
                        liveNotificationDismissed = true
                    }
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
            val deviceName = lowBatteryAlerts.first().deviceName.ifBlank { context.getString(R.string.app_name) }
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
                .setContentIntent(openBatteryAlertPendingIntent)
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

    @Synchronized
    fun dismissAll() {
        nm?.cancel(NOTIF_ID_LIVE_STATUS)
        nm?.cancel(NOTIF_ID_BATTERY_ALERT)
        lastLiveKey = null
        liveNotificationDismissed = false
        stateMachine.resetCycle()
    }
}

internal fun formatLiveNotificationContent(
    deviceName: String,
    modeLabel: String,
    batterySummary: String,
    eqTag: String?,
    connectedFallback: String,
): Pair<String, String> {
    val title = "$deviceName  $modeLabel"
    val bodyParts = buildList {
        if (batterySummary.isNotBlank()) add(batterySummary)
        if (!eqTag.isNullOrBlank()) add(eqTag)
    }
    val body = bodyParts.joinToString("   ").ifBlank { connectedFallback }
    return title to body
}
