package com.podspaw.feature.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.podspaw.MainActivity
import com.podspaw.QuickSettingsSheetActivity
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

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == PodsService.ACTION_SET_MODE) {
            val code = intent.getIntExtra(PodsService.EXTRA_MODE_CODE, -1)
            if (code in 1..4) {
                PodsRepository.setListeningMode(ListeningMode.fromCode(code.toByte()))
                PodsWidgetUpdater.updateAll(context, PodsRepository.state.value)
            }
        }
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

    private fun isDarkMode(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    fun updateBatteryWidgets(context: Context, manager: AppWidgetManager, ids: IntArray, state: PodsUiState) {
        val dark = isDarkMode(context)
        val bgRes = if (dark) R.drawable.widget_surface_dark_bg else R.drawable.widget_surface_bg
        val textColor = ContextCompat.getColor(
            context,
            if (dark) android.R.color.system_neutral1_50 else android.R.color.system_neutral1_900,
        )
        val openPending = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val rv = RemoteViews(context.packageName, R.layout.widget_battery).apply {
            setInt(R.id.widget_battery_root, "setBackgroundResource", bgRes)
            setOnClickPendingIntent(R.id.widget_battery_root, openPending)
            setTextViewText(R.id.widget_device_name, state.deviceName.ifBlank { context.getString(R.string.app_name) })
            setTextColor(R.id.widget_device_name, textColor)
            setTextViewText(R.id.widget_left_pct, if (state.leftBattery.isAvailable) "${state.leftBattery.level}%" else "—")
            setTextViewText(R.id.widget_right_pct, if (state.rightBattery.isAvailable) "${state.rightBattery.level}%" else "—")
            setTextViewText(R.id.widget_case_pct, if (state.caseBattery.isAvailable) "${state.caseBattery.level}%" else "—")
            setTextColor(R.id.widget_left_pct, textColor)
            setTextColor(R.id.widget_right_pct, textColor)
            setTextColor(R.id.widget_case_pct, textColor)
            setTextColor(R.id.widget_left_label, textColor)
            setTextColor(R.id.widget_right_label, textColor)
            setTextColor(R.id.widget_case_label, textColor)
            setProgressBar(R.id.widget_left_bar, 100, if (state.leftBattery.isAvailable) state.leftBattery.level else 0, false)
            setProgressBar(R.id.widget_right_bar, 100, if (state.rightBattery.isAvailable) state.rightBattery.level else 0, false)
            setProgressBar(R.id.widget_case_bar, 100, if (state.caseBattery.isAvailable) state.caseBattery.level else 0, false)
        }
        ids.forEach { manager.updateAppWidget(it, rv) }
    }

    fun updateNoiseWidgets(context: Context, manager: AppWidgetManager, ids: IntArray, state: PodsUiState) {
        val dark = isDarkMode(context)
        val surfaceBg = if (dark) R.drawable.widget_surface_dark_bg else R.drawable.widget_surface_bg
        val inactivePillBg = if (dark) R.drawable.widget_pill_dark_bg else R.drawable.widget_pill_bg
        val titleColor = ContextCompat.getColor(
            context,
            if (dark) android.R.color.system_neutral1_50 else android.R.color.system_neutral1_900,
        )
        val inactiveTextColor = ContextCompat.getColor(
            context,
            if (dark) android.R.color.system_accent1_100 else android.R.color.system_accent1_900,
        )
        val activeTextColor = ContextCompat.getColor(context, android.R.color.white)

        fun modePending(mode: ListeningMode, req: Int): PendingIntent =
            PendingIntent.getBroadcast(
                context, req,
                Intent(context, NoiseControlWidget::class.java)
                    .setAction(PodsService.ACTION_SET_MODE)
                    .putExtra(PodsService.EXTRA_MODE_CODE, mode.code.toInt()),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val sheetPending = PendingIntent.getActivity(
            context,
            20,
            Intent(context, QuickSettingsSheetActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val rv = RemoteViews(context.packageName, R.layout.widget_noise_control).apply {
            setInt(R.id.widget_nc_root, "setBackgroundResource", surfaceBg)
            setTextViewText(R.id.widget_nc_title, state.deviceName.ifBlank { context.getString(R.string.app_name) })
            setTextColor(R.id.widget_nc_title, titleColor)
            setOnClickPendingIntent(R.id.widget_nc_title, sheetPending)

            setViewVisibility(
                R.id.widget_mode_off,
                if (state.controls.allowOffListeningMode) android.view.View.VISIBLE else android.view.View.GONE,
            )

            val buttons = listOf(
                Triple(R.id.widget_mode_off, ListeningMode.OFF, 11),
                Triple(R.id.widget_mode_clear, ListeningMode.TRANSPARENCY, 12),
                Triple(R.id.widget_mode_adaptive, ListeningMode.ADAPTIVE, 13),
                Triple(R.id.widget_mode_anc, ListeningMode.ANC, 14),
            )
            for ((viewId, mode, req) in buttons) {
                val active = state.isConnected && state.listeningMode == mode
                setInt(
                    viewId,
                    "setBackgroundResource",
                    if (active) R.drawable.widget_pill_active_bg else inactivePillBg,
                )
                setTextColor(viewId, if (active) activeTextColor else inactiveTextColor)
                setOnClickPendingIntent(viewId, modePending(mode, req))
            }
        }
        ids.forEach { manager.updateAppWidget(it, rv) }
    }
}
