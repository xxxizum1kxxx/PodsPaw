package com.podspaw.service

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.podspaw.R
import com.podspaw.data.PodsRepository
import com.podspaw.protocol.ListeningMode

/**
 * Quick Settings tile for cycling AirPods listening modes cleanly from the shade.
 */
class PodsQuickSettingsService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (PodsRepository.state.value.isConnected) {
            PodsRepository.cycleListeningMode()
        }
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val state = PodsRepository.state.value
        tile.label = getString(R.string.qs_tile_anc_label)
        if (!state.isConnected) {
            tile.state = Tile.STATE_UNAVAILABLE
            tile.subtitle = getString(R.string.status_disconnected)
        } else {
            tile.state = if (state.listeningMode == ListeningMode.OFF) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
            tile.subtitle = when (state.listeningMode) {
                ListeningMode.OFF -> getString(R.string.mode_off)
                ListeningMode.TRANSPARENCY -> getString(R.string.mode_transparency)
                ListeningMode.ADAPTIVE -> getString(R.string.mode_adaptive)
                ListeningMode.ANC -> getString(R.string.mode_anc)
            }
        }
        tile.updateTile()
    }
}
