package com.podspaw.feature.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.podspaw.MainActivity
import com.podspaw.R
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.ListeningMode
import com.podspaw.service.PodsService

class BatteryWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        PodsWidgetUpdater.updateBatteryWidgets(context, manager, ids, PodsRepository.state.value)
    }
}

class NoiseControlWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        PodsWidgetUpdater.updateNoiseWidgets(context, manager, ids, PodsRepository.state.value)
    }
}

object PodsWidgetUpdater {
    fun updateAll(context: Context, state: PodsUiState) {
        val manager = AppWidgetManager.getInstance(context)
        val batIds = manager.getAppWidgetIds(ComponentName(context, BatteryWidget::class.java))
        if (batIds.isNotEmpty()) updateBatteryWidgets(context, manager, batIds, state)
        val ncIds = manager.getAppWidgetIds(ComponentName(context, NoiseControlWidget::class.java))
        if (ncIds.isNotEmpty()) updateNoiseWidgets(context, manager, ncIds, state)
    }

    fun updateBatteryWidgets(context: Context, manager: AppWidgetManager, ids: IntArray, state: PodsUiState) {
        val openPending = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val rv = RemoteViews(context.packageName, R.layout.widget_battery).apply {
            setOnClickPendingIntent(R.id.widget_battery_root, openPending)
            setTextViewText(R.id.widget_device_name, state.deviceName)
            setTextViewText(R.id.widget_left_pct, if (state.leftBattery.isAvailable) "${state.leftBattery.level}%" else "—")
            setTextViewText(R.id.widget_right_pct, if (state.rightBattery.isAvailable) "${state.rightBattery.level}%" else "—")
            setTextViewText(R.id.widget_case_pct, if (state.caseBattery.isAvailable) "${state.caseBattery.level}%" else "—")
            setProgressBar(R.id.widget_left_bar, 100, if (state.leftBattery.isAvailable) state.leftBattery.level else 0, false)
            setProgressBar(R.id.widget_right_bar, 100, if (state.rightBattery.isAvailable) state.rightBattery.level else 0, false)
            setProgressBar(R.id.widget_case_bar, 100, if (state.caseBattery.isAvailable) state.caseBattery.level else 0, false)
        }
        ids.forEach { manager.updateAppWidget(it, rv) }
    }

    fun updateNoiseWidgets(context: Context, manager: AppWidgetManager, ids: IntArray, state: PodsUiState) {
        fun modePending(mode: ListeningMode, req: Int): PendingIntent =
            PendingIntent.getBroadcast(
                context, req,
                Intent(PodsService.ACTION_SET_MODE)
                    .setPackage(context.packageName)
                    .putExtra(PodsService.EXTRA_MODE_CODE, mode.code.toInt()),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val rv = RemoteViews(context.packageName, R.layout.widget_noise_control).apply {
            setTextViewText(R.id.widget_nc_title, state.deviceName)
            setOnClickPendingIntent(R.id.widget_mode_off, modePending(ListeningMode.OFF, 11))
            setOnClickPendingIntent(R.id.widget_mode_clear, modePending(ListeningMode.TRANSPARENCY, 12))
            setOnClickPendingIntent(R.id.widget_mode_adaptive, modePending(ListeningMode.ADAPTIVE, 13))
            setOnClickPendingIntent(R.id.widget_mode_anc, modePending(ListeningMode.ANC, 14))
        }
        ids.forEach { manager.updateAppWidget(it, rv) }
    }
}
