package com.podspaw.protocol

/** Only established values can confirm a read or replace a setting. Ignore reserved trailing bytes. */
internal fun ControlCommandId.acceptsReport(value: ByteArray): Boolean {
    val first = value.firstOrNull()?.toInt() ?: return false
    return when (this) {
        ControlCommandId.LISTENING_MODE -> ListeningMode.fromCodeOrNull(value[0]) != null
        ControlCommandId.LISTENING_MODE_CONFIGS -> Integer.bitCount(first and 0x0f) >= 2
        ControlCommandId.CHIME_VOLUME, ControlCommandId.AUTO_ANC_STRENGTH -> first in 0..100
        ControlCommandId.DOUBLE_CLICK_INTERVAL, ControlCommandId.CLICK_HOLD_INTERVAL,
        ControlCommandId.MIC_MODE -> first in 0..2
        ControlCommandId.VOLUME_SWIPE_INTERVAL -> first in 1..3
        ControlCommandId.CALL_MANAGEMENT_CONFIG -> first == 0 && value.size >= 2 && value[1].toInt() in 2..3
        ControlCommandId.ONE_BUD_ANC_MODE, ControlCommandId.CONVERSATION_DETECT_CONFIG,
        ControlCommandId.ADAPTIVE_VOLUME_CONFIG, ControlCommandId.PPE_TOGGLE_CONFIG,
        ControlCommandId.ALLOW_OFF_OPTION, ControlCommandId.VOLUME_SWIPE_MODE,
        ControlCommandId.SLEEP_DETECTION_CONFIG, ControlCommandId.DYNAMIC_END_OF_CHARGE,
        ControlCommandId.EAR_DETECTION_CONFIG, ControlCommandId.AUTOMATIC_CONNECTION_CONFIG,
        ControlCommandId.CROWN_ROTATION_DIRECTION -> first in 1..2
        else -> false
    }
}
