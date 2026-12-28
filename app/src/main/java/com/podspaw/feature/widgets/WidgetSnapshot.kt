package com.podspaw.feature.widgets

import com.podspaw.data.ControlTarget
import com.podspaw.data.PodsUiState
import com.podspaw.data.canRequestMode
import com.podspaw.data.visibleMode
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.ListeningMode
import com.podspaw.ui.theme.connectionLabel
import com.podspaw.ui.theme.modeStatusLabel

internal data class BatteryWidgetContent(
    val name: String,
    val mobileLevel: Int?,
    val left: BatteryReading,
    val right: BatteryReading,
    val case: BatteryReading,
)

internal data class NoiseWidgetContent(
    val name: String,
    val status: Int?,
    val mode: ListeningMode?,
    val showOff: Boolean,
    val allowed: Set<ListeningMode>,
    val owner: ControlTarget?,
)

/** Only fields rendered in RemoteViews or used to build click actions invalidate a widget. */
internal data class WidgetSnapshot(val battery: BatteryWidgetContent, val noise: NoiseWidgetContent) {
    companion object {
        fun of(state: PodsUiState, showPhone: Boolean): WidgetSnapshot {
            val surface = state.forSystemSurface()
            val mode = surface.visibleMode.takeIf { surface.isConnected }
            val owner = surface.controlTarget
            return WidgetSnapshot(
                BatteryWidgetContent(
                    surface.deviceName, surface.phoneBatteryLevel.takeIf { showPhone },
                    surface.leftBattery, surface.rightBattery, surface.caseBattery,
                ),
                NoiseWidgetContent(
                    surface.deviceName,
                    if (surface.isConnected) surface.modeStatusLabel else surface.connectionLabel,
                    mode,
                    surface.controls.allowOffListeningMode || mode == ListeningMode.OFF,
                    if (owner == null) emptySet() else ListeningMode.entries.filterTo(mutableSetOf(), surface::canRequestMode),
                    owner,
                ),
            )
        }
    }
}
