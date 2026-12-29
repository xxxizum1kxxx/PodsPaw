package com.podspaw.data

import com.podspaw.protocol.AacpPacketCodec
import com.podspaw.protocol.AirPodsFormFactor
import com.podspaw.protocol.Capability
import com.podspaw.protocol.ControlCommandId
import com.podspaw.protocol.HardwareCustomEq
import com.podspaw.protocol.quirks.AirPodsPro3Quirks

/** One independent hardware setting. The mute and end-call choices always travel together. */
internal class HardwareSetting<T>(
    val id: ControlCommandId?,
    val read: (PodsUiState) -> T,
    val edit: (PodsUiState, T) -> PodsUiState,
    private val encode: (T) -> ByteArray,
) {
    fun changed(before: PodsUiState, after: PodsUiState) = read(before) != read(after)
    fun packet(state: PodsUiState) = encode(read(state))
    fun restore(from: PodsUiState, into: PodsUiState) = edit(into, read(from))

    /** Rechecked by the writer. An advertised product alone cannot enable a model-exclusive command. */
    fun supportedBy(state: PodsUiState): Boolean {
        val caps = state.model.capabilities
        val exclusive = if (state.previewDemoMode) state.model else state.reportedModel
        return when (id) {
            ControlCommandId.PPE_TOGGLE_CONFIG -> exclusive?.capabilities?.contains(Capability.PPE) == true
            ControlCommandId.CROWN_ROTATION_DIRECTION -> exclusive?.formFactor == AirPodsFormFactor.MAX
            ControlCommandId.LISTENING_MODE_CONFIGS, ControlCommandId.ALLOW_OFF_OPTION -> Capability.LISTENING_MODE in caps
            ControlCommandId.VOLUME_SWIPE_MODE, ControlCommandId.VOLUME_SWIPE_INTERVAL -> Capability.SWIPE_FOR_VOLUME in caps
            ControlCommandId.SLEEP_DETECTION_CONFIG -> Capability.SLEEP_DETECTION in caps
            ControlCommandId.AUTO_ANC_STRENGTH -> Capability.ADAPTIVE_AUDIO in caps
            ControlCommandId.CONVERSATION_DETECT_CONFIG -> Capability.CONVERSATION_AWARENESS in caps
            ControlCommandId.ADAPTIVE_VOLUME_CONFIG -> Capability.ADAPTIVE_VOLUME in caps
            else -> true
        }
    }
}

/** Listening mode and single-bud permission have their own confirmation policy. */
internal object HardwareSettings {
    fun chimeMinimum(state: PodsUiState): Int =
        if (AirPodsPro3Quirks.appliesTo(state.reportedModel?.id)) AirPodsPro3Quirks.MIN_CHIME_PERCENT else 0

    private fun <T> control(
        id: ControlCommandId,
        read: (ControlsConfig) -> T,
        edit: ControlsConfig.(T) -> ControlsConfig,
        encode: (T) -> ByteArray,
    ) = HardwareSetting(id, { read(it.controls) }, { state, v -> state.copy(controls = state.controls.edit(v)) }, encode)

    val cycle = control(
        ControlCommandId.LISTENING_MODE_CONFIGS, ControlsConfig::listeningCycleMask,
        { copy(listeningCycleMask = it) }, AacpPacketCodec::encodeListeningModeConfigMask,
    )
    val press = control(
        ControlCommandId.DOUBLE_CLICK_INTERVAL, ControlsConfig::pressSpeed,
        { copy(pressSpeed = it) }, AacpPacketCodec::encodeDoubleClickInterval,
    )
    val hold = control(
        ControlCommandId.CLICK_HOLD_INTERVAL, ControlsConfig::holdDuration,
        { copy(holdDuration = it) }, AacpPacketCodec::encodeClickHoldInterval,
    )
    val chime = control(
        ControlCommandId.CHIME_VOLUME, ControlsConfig::chimeVolume,
        { copy(chimeVolume = it) }, AacpPacketCodec::encodeChimeVolume,
    )
    val swipe = control(
        ControlCommandId.VOLUME_SWIPE_MODE, ControlsConfig::volumeSwipe,
        { copy(volumeSwipe = it) }, AacpPacketCodec::encodeVolumeSwipe,
    )
    val swipeSpeed = control(
        ControlCommandId.VOLUME_SWIPE_INTERVAL, ControlsConfig::volumeSwipeSpeed,
        { copy(volumeSwipeSpeed = it) }, { AacpPacketCodec.encodeVolumeSwipeInterval(it + 1) },
    )
    val crown = control(
        ControlCommandId.CROWN_ROTATION_DIRECTION, ControlsConfig::crownRotationReversed,
        { copy(crownRotationReversed = it) }, AacpPacketCodec::encodeCrownRotation,
    )
    val mic = control(
        ControlCommandId.MIC_MODE, ControlsConfig::micMode,
        { copy(micMode = it) }, AacpPacketCodec::encodeMicMode,
    )
    val calls = control(
        ControlCommandId.CALL_MANAGEMENT_CONFIG, ControlsConfig::muteCallAction,
        { copy(answerCallAction = 0, muteCallAction = it, endCallAction = 1 - it) },
        { AacpPacketCodec.encodeCallManagement(flipped = it == 1) },
    )
    val sleep = control(
        ControlCommandId.SLEEP_DETECTION_CONFIG, ControlsConfig::pauseOnSleep,
        { copy(pauseOnSleep = it) }, AacpPacketCodec::encodeSleepDetection,
    )
    val allowOff = control(
        ControlCommandId.ALLOW_OFF_OPTION, ControlsConfig::allowOffListeningMode,
        { copy(allowOffListeningMode = it) }, AacpPacketCodec::encodeAllowOffOption,
    )
    val optimized = control(
        ControlCommandId.DYNAMIC_END_OF_CHARGE, ControlsConfig::optimizedBatteryCharging,
        { copy(optimizedBatteryCharging = it) }, AacpPacketCodec::encodeDynamicEndOfCharge,
    )
    val ppe = control(
        ControlCommandId.PPE_TOGGLE_CONFIG, ControlsConfig::ppeWorkspaceProtection,
        { copy(ppeWorkspaceProtection = it) }, AacpPacketCodec::encodePpeToggle,
    )
    val earDetection = control(
        ControlCommandId.EAR_DETECTION_CONFIG, ControlsConfig::earDetectionHardwareEnabled,
        { copy(earDetectionHardwareEnabled = it) }, AacpPacketCodec::encodeEarDetectionConfig,
    )
    val automaticConnection = control(
        ControlCommandId.AUTOMATIC_CONNECTION_CONFIG, ControlsConfig::autoConnectHardwareEnabled,
        { copy(autoConnectHardwareEnabled = it) }, AacpPacketCodec::encodeAutomaticConnectionConfig,
    )

    val strength = HardwareSetting(
        ControlCommandId.AUTO_ANC_STRENGTH, PodsUiState::adaptiveStrength,
        { s, v -> s.copy(adaptiveStrength = v) }, AacpPacketCodec::encodeAdaptiveStrength,
    )
    val conversation = HardwareSetting(
        ControlCommandId.CONVERSATION_DETECT_CONFIG, PodsUiState::conversationalAwareness,
        { s, v -> s.copy(conversationalAwareness = v) }, AacpPacketCodec::encodeConversationalAwareness,
    )
    val personalized = HardwareSetting(
        ControlCommandId.ADAPTIVE_VOLUME_CONFIG, PodsUiState::personalizedVolume,
        { s, v -> s.copy(personalizedVolume = v) }, AacpPacketCodec::encodePersonalizedVolume,
    )
    val equalizer = HardwareSetting(
        null, PodsUiState::hardwareEq, { s, v -> s.copy(hardwareEq = v) }, HardwareCustomEq::toPacket,
    )
    val name = HardwareSetting(
        null, PodsUiState::deviceName, { s, v -> s.copy(deviceName = v) }, AacpPacketCodec::encodeRenamePacket,
    )

    val controls = listOf(
        cycle, press, hold, chime, swipe, swipeSpeed, crown, mic, calls,
        sleep, allowOff, optimized, ppe, earDetection, automaticConnection,
    )
    val commands = (controls + listOf(strength, conversation, personalized)).associateBy { requireNotNull(it.id) }
}
