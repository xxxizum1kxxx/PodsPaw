package com.podspaw.feature.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.podspaw.MainActivity
import com.podspaw.QuickSettingsSheetActivity
import com.podspaw.R
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.ListeningMode
import com.podspaw.service.PodsService

class BatteryWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        PodsRepository.refreshReadings()
        PodsWidgetUpdater.updateBatteryWidgets(context, manager, ids, PodsWidgetUpdater.snapshot().battery)
    }
}

class NoiseControlWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        PodsRepository.refreshReadings()
        PodsWidgetUpdater.updateNoiseWidgets(context, manager, ids, PodsWidgetUpdater.snapshot().noise)
    }
}

object PodsWidgetUpdater {
    private const val REQ_OPEN_APP = 10
    private const val REQ_MODE_OFF = 11
    private const val REQ_MODE_CLEAR = 12
    private const val REQ_MODE_ADAPTIVE = 13
    private const val REQ_MODE_ANC = 14
    private const val REQ_OPEN_SHEET = 20

    internal fun snapshot(state: PodsUiState = PodsRepository.state.value): WidgetSnapshot =
        WidgetSnapshot.of(state, AppSettings.widgetMobileBatteryEnabled.value)

    internal fun updateChanged(context: Context, next: WidgetSnapshot, previous: WidgetSnapshot? = null) {
        if (previous == next) return
        val manager = AppWidgetManager.getInstance(context)
        if (next.battery != previous?.battery) {
            val ids = manager.getAppWidgetIds(ComponentName(context, BatteryWidget::class.java))
            if (ids.isNotEmpty()) updateBatteryWidgets(context, manager, ids, next.battery)
        }
        if (next.noise != previous?.noise) {
            val ids = manager.getAppWidgetIds(ComponentName(context, NoiseControlWidget::class.java))
            if (ids.isNotEmpty()) updateNoiseWidgets(context, manager, ids, next.noise)
        }
    }

    internal fun updateBatteryWidgets(context: Context, manager: AppWidgetManager, ids: IntArray, state: BatteryWidgetContent) {
        val openPending = PendingIntent.getActivity(
            context,
            REQ_OPEN_APP,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val baseTitle = state.name.ifBlank { context.getString(R.string.app_name) }
        val widgetTitle = if (state.mobileLevel != null) {
            "$baseTitle  ${state.mobileLevel}%"
        } else {
            baseTitle
        }
        val rv = RemoteViews(context.packageName, R.layout.widget_battery).apply {
            setOnClickPendingIntent(R.id.widget_battery_root, openPending)
            setTextViewText(R.id.widget_device_name, widgetTitle)
            val single = state.left.component == BatteryComponent.HEADSET && !state.right.isAvailable && !state.case.isAvailable
            setTextViewText(R.id.widget_left_label, context.getString(if (single) R.string.section_battery else R.string.battery_left))
            setViewVisibility(R.id.widget_right_slot, if (single) View.GONE else View.VISIBLE)
            setViewVisibility(R.id.widget_case_slot, if (single) View.GONE else View.VISIBLE)
            setTextViewText(R.id.widget_right_label, context.getString(R.string.battery_right))
            setTextViewText(R.id.widget_case_label, context.getString(R.string.battery_case))
            bindBatterySlot(
                pctViewId = R.id.widget_left_pct,
                chargingViewId = R.id.widget_left_charging,
                barViewId = R.id.widget_left_bar,
                reading = state.left,
            )
            bindBatterySlot(
                pctViewId = R.id.widget_right_pct,
                chargingViewId = R.id.widget_right_charging,
                barViewId = R.id.widget_right_bar,
                reading = state.right,
            )
            bindBatterySlot(
                pctViewId = R.id.widget_case_pct,
                chargingViewId = R.id.widget_case_charging,
                barViewId = R.id.widget_case_bar,
                reading = state.case,
            )
        }
        manager.updateAppWidget(ids, rv)
    }

    private fun RemoteViews.bindBatterySlot(
        pctViewId: Int,
        chargingViewId: Int,
        barViewId: Int,
        reading: BatteryReading,
    ) {
        setTextViewText(pctViewId, reading.percentage)
        setColorStateList(
            pctViewId, "setTextColor",
            if (reading.historical) R.color.widget_text_muted else R.color.widget_text_primary,
        )
        setViewVisibility(barViewId, if (reading.historical) View.INVISIBLE else View.VISIBLE)
        setViewVisibility(chargingViewId, if (reading.isAvailable && reading.isCharging) View.VISIBLE else View.GONE)
        setProgressBar(barViewId, 100, if (reading.isAvailable) reading.level else 0, false)
    }

    internal fun updateNoiseWidgets(context: Context, manager: AppWidgetManager, ids: IntArray, state: NoiseWidgetContent) {
        val session = state.owner?.session ?: 0L
        fun modePending(mode: ListeningMode, req: Int): PendingIntent =
            PendingIntent.getForegroundService(
                context,
                req,
                Intent(context, PodsService::class.java)
                    .setAction(PodsService.ACTION_SET_MODE)
                    .setIdentifier(session.toString())
                    .putExtra(PodsService.EXTRA_SESSION, session)
                    .putExtra(PodsService.EXTRA_MODE_CODE, mode.code.toInt()),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val sheetPending = PendingIntent.getActivity(
            context,
            REQ_OPEN_SHEET,
            Intent(context, QuickSettingsSheetActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val rv = RemoteViews(context.packageName, R.layout.widget_noise_control).apply {
            setTextViewText(R.id.widget_nc_title, state.name.ifBlank { context.getString(R.string.app_name) })
            val status = state.status
            setTextViewText(R.id.widget_nc_status, status?.let { context.getString(it) })
            setViewVisibility(R.id.widget_nc_status, if (status == null) View.GONE else View.VISIBLE)
            setOnClickPendingIntent(R.id.widget_nc_header, sheetPending)
            setOnClickPendingIntent(R.id.widget_nc_title, sheetPending)

            setViewVisibility(R.id.widget_nc_unavailable, if (state.visible.isEmpty()) View.VISIBLE else View.GONE)
            setOnClickPendingIntent(R.id.widget_nc_unavailable, sheetPending)

            val buttons = listOf(
                Triple(R.id.widget_mode_off, ListeningMode.OFF, REQ_MODE_OFF),
                Triple(R.id.widget_mode_clear, ListeningMode.TRANSPARENCY, REQ_MODE_CLEAR),
                Triple(R.id.widget_mode_adaptive, ListeningMode.ADAPTIVE, REQ_MODE_ADAPTIVE),
                Triple(R.id.widget_mode_anc, ListeningMode.ANC, REQ_MODE_ANC),
            )
            for ((viewId, mode, req) in buttons) {
                setViewVisibility(viewId, if (mode in state.visible) View.VISIBLE else View.GONE)
                val allowed = mode in state.allowed
                val active = state.mode == mode
                setInt(
                    viewId,
                    "setBackgroundResource",
                    if (active) R.drawable.widget_pill_active_bg else R.drawable.widget_pill_bg,
                )
                val textColorRes = when {
                    active -> R.color.widget_pill_active_text
                    allowed -> R.color.widget_pill_inactive_text
                    else -> R.color.widget_text_muted
                }
                setColorStateList(viewId, "setTextColor", textColorRes)
                // Only invoke foreground service mode changes while connected; when disconnected
                // open the quick recovery sheet to avoid API 34+ FGS permission crashes.
                setOnClickPendingIntent(viewId, if (allowed) modePending(mode, req) else sheetPending)
            }
        }
        manager.updateAppWidget(ids, rv)
    }
}
