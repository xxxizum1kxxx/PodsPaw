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
import com.podspaw.audio.eq.TargetCurve
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.PodsUiState
import com.podspaw.service.PodsService
import com.podspaw.protocol.BatteryComponent
import com.podspaw.ui.theme.formatBatterySummary
import com.podspaw.ui.theme.localizedSimpleName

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
        val session: Long? = null,
        val canCycle: Boolean = false,
    )

    private var lastLiveKey: LiveRenderKey? = null
    private var liveNotificationDismissed: Boolean = false
    private var checkedOldAlerts = false

    private val openLiveStatusPendingIntent: PendingIntent by lazy {
        openAppPendingIntent(requestCode = 0)
    }

    private val openBatteryAlertLeftPendingIntent: PendingIntent by lazy {
        openAppPendingIntent(requestCode = 3)
    }

    private val openBatteryAlertRightPendingIntent: PendingIntent by lazy {
        openAppPendingIntent(requestCode = 4)
    }

    private val openBatteryAlertCasePendingIntent: PendingIntent by lazy {
        openAppPendingIntent(requestCode = 5)
    }

    private fun controlIntent(action: String, code: Int, session: Long): PendingIntent {
        return PendingIntent.getBroadcast(
            context, code,
            Intent(action).setPackage(context.packageName).setIdentifier(session.toString())
                .putExtra(PodsService.EXTRA_SESSION, session),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val CHANNEL_LIVE_STATUS = "podspaw_live_status"
        const val CHANNEL_BATTERY_ALERT = "podspaw_battery_alert"
        const val NOTIF_ID_LIVE_STATUS = 1001
        const val NOTIF_ID_BATTERY_ALERT_LEFT = 1002
        const val NOTIF_ID_BATTERY_ALERT_RIGHT = 1003
        const val NOTIF_ID_BATTERY_ALERT_CASE = 1004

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

    private fun formatLiveStatus(effect: NotificationActionEffect.ShowLiveStatus): LiveRenderKey = with(effect) {
        val eqTag = when {
            eqCurve == null -> null
            !eqCustomName.isNullOrBlank() -> eqCustomName
            else -> eqCurve.localizedSimpleName(context)
        }
        val (title, body) = formatLiveNotificationContent(
            deviceName = deviceName.ifBlank { context.getString(R.string.app_name) },
            modeLabel = modeStatus?.let { context.getString(it) } ?: listeningMode.localizedLabel(context),
            batterySummary = formatBatterySummary(context, leftBattery, rightBattery, caseBattery),
            eqTag = eqTag,
            connectedFallback = context.getString(R.string.status_connected),
        )
        LiveRenderKey(title = title, body = body, session = session, canCycle = canCycle)
    }

    private fun formatStandbyStatus(): LiveRenderKey = LiveRenderKey(
        title = context.getString(R.string.app_name),
        body = context.getString(R.string.notif_standby_body),
    )

    fun buildLiveNotification(
        state: PodsUiState,
        activeEqCurve: TargetCurve?,
        showActions: Boolean = AppSettings.liveNotificationActions.value,
        activeEqCustomName: String? = null,
    ): Notification {
        val key = if (state.isConnected) {
            formatLiveStatus(state.liveStatus(activeEqCurve, showActions, activeEqCustomName))
        } else {
            formatStandbyStatus()
        }
        return buildLiveNotification(key)
    }

    private fun buildLiveNotification(key: LiveRenderKey): Notification {
        val builder = NotificationCompat.Builder(context, CHANNEL_LIVE_STATUS)
            .setSmallIcon(R.drawable.ic_stat_podspaw)
            .setContentTitle(key.title)
            .setContentText(key.body)
            .setContentIntent(openLiveStatusPendingIntent)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)

        key.session?.let { session ->
            if (key.canCycle) {
                builder.addAction(0, context.getString(R.string.notif_action_anc), controlIntent(ACTION_CYCLE_ANC, 1, session))
            }
            builder.addAction(0, context.getString(R.string.notif_action_eq), controlIntent(ACTION_TOGGLE_EQ, 2, session))
        }
        return builder.build()
    }

    private fun cancelLowBatteryAlerts(manager: NotificationManager) {
        manager.cancel(NOTIF_ID_BATTERY_ALERT_LEFT)
        manager.cancel(NOTIF_ID_BATTERY_ALERT_RIGHT)
        manager.cancel(NOTIF_ID_BATTERY_ALERT_CASE)
    }

    private fun notificationIdFor(component: BatteryComponent): Int = when (component) {
        BatteryComponent.LEFT, BatteryComponent.HEADSET -> NOTIF_ID_BATTERY_ALERT_LEFT
        BatteryComponent.RIGHT -> NOTIF_ID_BATTERY_ALERT_RIGHT
        BatteryComponent.CASE -> NOTIF_ID_BATTERY_ALERT_CASE
    }

    private fun openBatteryAlertPendingIntentFor(component: BatteryComponent): PendingIntent = when (component) {
        BatteryComponent.LEFT, BatteryComponent.HEADSET -> openBatteryAlertLeftPendingIntent
        BatteryComponent.RIGHT -> openBatteryAlertRightPendingIntent
        BatteryComponent.CASE -> openBatteryAlertCasePendingIntent
    }

    /**
     * Records a live status notification that was already posted via `Service.startForeground()`
     * so the immediate [update] call does not build and post a duplicate copy via `nm.notify()`.
     */
    @Synchronized
    fun markLiveNotificationPosted(
        state: PodsUiState,
        activeEqCurve: TargetCurve?,
        showActions: Boolean = AppSettings.liveNotificationActions.value,
        activeEqCustomName: String? = null,
    ) {
        lastLiveKey = if (state.isConnected) {
            formatLiveStatus(state.liveStatus(activeEqCurve, showActions, activeEqCustomName))
        } else formatStandbyStatus()
        liveNotificationDismissed = false
    }

    /**
     * Clears the cached live notification state when `Service.stopForeground(STOP_FOREGROUND_REMOVE)`
     * removes the notification so a subsequent reconnect or standby transition posts cleanly.
     */
    @Synchronized
    fun onForegroundRemoved() {
        lastLiveKey = null
        liveNotificationDismissed = true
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
                ?: buildLiveNotification(key)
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
    internal fun update(
        state: PodsUiState,
        activeEqCurve: TargetCurve?,
        lifetime: StatusLifetime,
        fallbackLiveNotification: Notification? = null,
        activeEqCustomName: String? = null,
    ) {
        val manager = nm ?: return
        val allowedToPost = canPostNotifications()
        val alertsEnabled = AppSettings.lowBatteryAlertEnabled.value && allowedToPost &&
            state.isConnected && manager.getNotificationChannel(CHANNEL_BATTERY_ALERT)?.importance != NotificationManager.IMPORTANCE_NONE
        if (!checkedOldAlerts) {
            // Clear orphan notifications from a process that did not get an onDestroy callback.
            checkedOldAlerts = true
            cancelLowBatteryAlerts(manager)
        }
        val effects = stateMachine.evaluate(
            state = state,
            liveStatusEnabled = lifetime != StatusLifetime.IDLE,
            liveActionsEnabled = AppSettings.liveNotificationActions.value,
            silentStandbyEnabled = lifetime == StatusLifetime.STANDBY || lifetime == StatusLifetime.STARTING,
            lowBatteryAlertEnabled = alertsEnabled,
            lowBatteryThreshold = AppSettings.lowBatteryThreshold.value,
            activeEqCurve = activeEqCurve,
            activeEqCustomName = activeEqCustomName,
        )

        val lowBatteryAlerts = mutableListOf<NotificationActionEffect.ShowLowBatteryAlert>()

        for (effect in effects) {
            when (effect) {
                is NotificationActionEffect.ShowLiveStatus -> {
                    if (!allowedToPost) {
                        lastLiveKey = null
                        stateMachine.invalidateLiveStatus()
                        continue
                    }
                    val key = formatLiveStatus(effect)
                    postLiveNotificationIfChanged(manager, key, fallbackLiveNotification)
                }

                NotificationActionEffect.ShowStandbyStatus -> {
                    // A brief OS-required start has already supplied its own quiet notification.
                    if (lifetime == StatusLifetime.STARTING) continue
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
                is NotificationActionEffect.DismissLowBatteryAlert ->
                    manager.cancel(notificationIdFor(effect.component))
            }
        }

        if (alertsEnabled) {
            for (alert in lowBatteryAlerts) {
                val componentLabel = when (alert.component) {
                    BatteryComponent.LEFT -> context.getString(R.string.battery_left)
                    BatteryComponent.HEADSET -> context.getString(R.string.section_battery)
                    BatteryComponent.RIGHT -> context.getString(R.string.battery_right)
                    BatteryComponent.CASE -> context.getString(R.string.battery_case)
                }
                val title = context.getString(R.string.notif_low_battery_title, alert.deviceName)
                val body = context.getString(R.string.notif_low_battery_body, componentLabel, alert.level)
                val notification = NotificationCompat.Builder(context, CHANNEL_BATTERY_ALERT)
                    .setSmallIcon(R.drawable.ic_stat_podspaw)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setContentIntent(openBatteryAlertPendingIntentFor(alert.component))
                    .setCategory(NotificationCompat.CATEGORY_STATUS)
                    .setAutoCancel(true)
                    .setOnlyAlertOnce(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .build()
                try {
                    manager.notify(notificationIdFor(alert.component), notification)
                    stateMachine.alertDelivery(alert.component, succeeded = true)
                } catch (_: SecurityException) {
                    stateMachine.alertDelivery(alert.component, succeeded = false)
                }
            }
        }
    }

    @Synchronized
    fun dismissAll() {
        val manager = nm
        if (manager != null) {
            manager.cancel(NOTIF_ID_LIVE_STATUS)
            cancelLowBatteryAlerts(manager)
        }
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
