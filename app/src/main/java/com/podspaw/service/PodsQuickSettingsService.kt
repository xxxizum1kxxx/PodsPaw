package com.podspaw.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.podspaw.QuickSettingsSheetActivity
import com.podspaw.R
import com.podspaw.ui.theme.connectionLabel
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.PodsRepository
import com.podspaw.notification.localizedLabel
import com.podspaw.protocol.ListeningMode
import com.podspaw.data.visibleMode
import com.podspaw.ui.theme.modeStatusLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Quick Settings tile for cycling AirPods listening modes cleanly from the shade.
 * Observes [PodsRepository.state] while the shade is visible for live subtitle updates.
 */
class PodsQuickSettingsService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateJob: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        PodsRepository.refreshReadings()
        updateTile()
        stateJob?.cancel()
        stateJob = scope.launch {
            PodsRepository.state.collect { updateTile() }
        }
    }

    override fun onStopListening() {
        stateJob?.cancel()
        stateJob = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val state = PodsRepository.state.value.forSystemSurface()
        if (state.isConnected) {
            if (AppSettings.qsClickBehavior.value == "sheet") {
                launchQuickSettingsSheet()
            } else {
                PodsRepository.cycleListeningMode()
            }
        } else {
            // Opening the sheet is a passive wake. Only its connection button may force audio.
            if (!state.aacpConnected && !state.links.caseDismissed && !state.links.reading &&
                !state.links.requestingMusic && !state.links.discovered
            ) PodsService.startIfNeeded(this)
            launchQuickSettingsSheet()
        }
        updateTile()
    }

    /** Opens [QuickSettingsSheetActivity] using API 34+ PendingIntent overload with API 31–33 fallback. */
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun launchQuickSettingsSheet() {
        val intent = Intent(this, QuickSettingsSheetActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(
                    this,
                    REQUEST_CODE_OPEN_SHEET,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val state = PodsRepository.state.value.forSystemSurface()
        tile.label = getString(R.string.qs_tile_anc_label)
        if (!state.isConnected) {
            tile.state = Tile.STATE_INACTIVE
            tile.subtitle = getString(state.connectionLabel)
        } else {
            val mode = state.visibleMode
            tile.state = if (mode == null || mode == ListeningMode.OFF) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
            tile.subtitle = state.modeStatusLabel?.let { getString(it) } ?: mode?.localizedLabel(this)
        }
        tile.updateTile()
    }

    companion object {
        private const val REQUEST_CODE_OPEN_SHEET = 30
    }
}
