package com.podspaw.data

import com.podspaw.audio.engine.AutoEqController
import com.podspaw.audio.eq.AutoEqProfile
import com.podspaw.audio.eq.TargetCurve
import com.podspaw.core.settings.AppSettings
import com.podspaw.protocol.AacpPacketCodec
import com.podspaw.protocol.AirPodsDeviceInfo
import com.podspaw.protocol.AirPodsModelSpec
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.AttHandle
import com.podspaw.protocol.AttStructs
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.BleProximityStatus
import com.podspaw.protocol.ConnectedPeerDevice
import com.podspaw.protocol.ControlCommandId
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.HardwareCustomEq
import com.podspaw.protocol.HeadGesture
import com.podspaw.protocol.HeadOrientationSample
import com.podspaw.protocol.HearingAidConfig
import com.podspaw.protocol.ListeningMode
import com.podspaw.protocol.StemPressActionWire
import com.podspaw.protocol.StemPressBudType
import com.podspaw.protocol.StemPressType
import com.podspaw.protocol.TransparencyConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Single source of truth for PodsPaw UI state.
 * Every user-facing control mutation emits its corresponding real AACP or ATT packet
 * through [onSendAacpPacket] / [onSendAttWrite] (verified by `PodsRepositoryWiringTest`).
 */
object PodsRepository {
    val autoEq = AutoEqController(onPersist = { persistEqState() })

    private val _state = MutableStateFlow(PodsUiState())
    val state: StateFlow<PodsUiState> = _state.asStateFlow()

    var onSendAacpPacket: ((ByteArray) -> Unit)? = null
    var onSendAttWrite: ((AttHandle, ByteArray) -> Unit)? = null
    var onSetHeadTracking: ((Boolean) -> Unit)? = null
    var onEarDetectionEvent: ((EarDetectionState) -> Unit)? = null
    var onCameraShutterTrigger: ((StemPressType, StemPressBudType) -> Unit)? = null
    var onLaunchAssistant: (() -> Unit)? = null
    var onDisconnectRequested: (() -> Unit)? = null
    var onRenameAlias: ((String) -> Unit)? = null
    var onHearingAssistMediaChanged: ((Boolean) -> Unit)? = null
    var onHeadGestureDetected: ((HeadGesture) -> Unit)? = null
    var onStateUpdatedForNotification: ((PodsUiState) -> Unit)? = null
    var onPersistEqState: (() -> Unit)? = null

    private var aacpCaseLive: Boolean = false
    private var lastHearingAidRaw: ByteArray? = null
    private var lastTransparencyLoaded: Boolean = false
    private var hearingAidHardwareEnabled: Boolean = false
    private var hearingAssistSeen: Boolean = false
    private var lastEffectiveHearingMediaAssist: Boolean = false
    private val accommodationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val accommodationLock = Any()
    private var pendingAccommodationJob: Job? = null
    private var pendingAccommodationPacket: ByteArray? = null
    private var lastAccommodationEmitMs: Long = Long.MIN_VALUE

    internal const val HEADPHONE_ACCOMMODATION_DEBOUNCE_MS: Long = 100L
    internal var headphoneAccommodationDebounceMs: Long = HEADPHONE_ACCOMMODATION_DEBOUNCE_MS
    internal var headphoneAccommodationClockMs: () -> Long = { System.currentTimeMillis() }

    fun setListeningMode(mode: ListeningMode, fromRemote: Boolean = false) {
        if (!fromRemote && !_state.value.isConnected) return
        _state.update { it.copy(listeningMode = mode) }
        if (!fromRemote) emitAacp(AacpPacketCodec.encodeListeningMode(mode))
        DiagnosticsLog.log("Pods", "Listening mode → $mode")
        notifyObserver()
    }

    fun cycleListeningMode() {
        val current = _state.value
        if (!current.isConnected) return
        val mask = current.controls.listeningCycleMask
        val allowOff = current.controls.allowOffListeningMode
        val ordered = buildList {
            if (allowOff && (mask and 0x01) != 0) add(ListeningMode.OFF)
            if ((mask and 0x02) != 0) add(ListeningMode.ANC)
            if ((mask and 0x04) != 0) add(ListeningMode.TRANSPARENCY)
            if ((mask and 0x08) != 0) add(ListeningMode.ADAPTIVE)
        }
        val next = if (ordered.size >= 2) {
            val idx = ordered.indexOf(current.listeningMode)
            ordered[(idx + 1) % ordered.size]
        } else {
            current.listeningMode.next(allowOff = allowOff)
        }
        setListeningMode(next)
    }

    fun setAdaptiveStrength(strength: Int, fromRemote: Boolean = false) {
        if (!fromRemote && !_state.value.isConnected) return
        val clamped = strength.coerceIn(0, 100)
        _state.update { it.copy(adaptiveStrength = clamped) }
        if (!fromRemote) emitAacp(AacpPacketCodec.encodeAdaptiveStrength(clamped))
    }

    fun setConversationalAwareness(enabled: Boolean, fromRemote: Boolean = false) {
        if (!fromRemote && !_state.value.isConnected) return
        _state.update { it.copy(conversationalAwareness = enabled) }
        if (!fromRemote) emitAacp(AacpPacketCodec.encodeConversationalAwareness(enabled))
        DiagnosticsLog.log("Pods", "Conversational awareness → $enabled")
    }

    fun setPersonalizedVolume(enabled: Boolean, fromRemote: Boolean = false) {
        if (!fromRemote && !_state.value.isConnected) return
        _state.update { it.copy(personalizedVolume = enabled) }
        if (!fromRemote) emitAacp(AacpPacketCodec.encodePersonalizedVolume(enabled))
        DiagnosticsLog.log("Pods", "Personalized volume → $enabled")
    }

    /** ATT `0x1B` Loud Sound Reduction (Pro 2 & Pro 3, requires Apple VendorID hook for ATT). */
    fun setLoudSoundReduction(enabled: Boolean, fromRemote: Boolean = false) {
        if (!fromRemote && !_state.value.isConnected) return
        _state.update { it.copy(loudSoundReduction = enabled) }
        if (!fromRemote) {
            onSendAttWrite?.invoke(AttHandle.LOUD_SOUND_REDUCTION, byteArrayOf(if (enabled) 0x01 else 0x00))
        }
        DiagnosticsLog.log("Pods", "Loud sound reduction (ATT 0x1B) → $enabled")
    }

    /** AACP `0x37` Hearing Protection / PPE Workspace Use (AirPods Pro 3 only). */
    fun setPpeWorkspaceProtection(enabled: Boolean, fromRemote: Boolean = false) {
        if (!fromRemote && !_state.value.isConnected) return
        _state.update { it.copy(controls = it.controls.copy(ppeWorkspaceProtection = enabled)) }
        if (!fromRemote) {
            emitAacp(AacpPacketCodec.encodePpeToggle(enabled))
        }
        DiagnosticsLog.log("Pods", "PPE workspace protection (AACP 0x37) → $enabled")
    }

    fun updateHardwareEq(eq: HardwareCustomEq, fromRemote: Boolean = false) {
        if (!fromRemote && !_state.value.isConnected) return
        _state.update { it.copy(hardwareEq = eq) }
        if (!fromRemote) emitAacp(eq.toPacket())
    }

    fun updateTransparency(config: TransparencyConfig, fromRemote: Boolean = false) {
        if (!fromRemote && !_state.value.isConnected) return
        if (fromRemote) lastTransparencyLoaded = true
        _state.update { it.copy(transparencyConfig = config) }
        if (!fromRemote) {
            onSendAttWrite?.invoke(AttHandle.TRANSPARENCY, AttStructs.encodeTransparency(config))
            DiagnosticsLog.log("ATT", "Transparency write enabled=${config.enabled}")
        }
    }

    fun updateHearingAid(config: HearingAidConfig, rawTemplate: ByteArray? = null, fromRemote: Boolean = false) {
        if (!fromRemote && !_state.value.isConnected) return
        if (rawTemplate != null) lastHearingAidRaw = rawTemplate
        val prev = _state.value
        val prevEnabled = prev.hearingAidConfig.enabled
        val prevConfig = prev.hearingAidConfig
        _state.update { it.copy(hearingAidConfig = config) }
        notifyHearingAssistMediaIfChanged()
        if (fromRemote) {
            resetHeadphoneAccommodationDebounce()
            return
        }
        if (config.enabled != prevEnabled) {
            hearingAidHardwareEnabled = config.enabled
            emitAacp(AacpPacketCodec.encodeHearingAidToggle(config.enabled))
            emitAacp(AacpPacketCodec.encodeHearingAssistConfig(config.enabled))
            if (config.enabled && lastTransparencyLoaded && prev.transparencyConfig.enabled) {
                updateTransparency(prev.transparencyConfig.copy(enabled = false))
            }
        }
        onSendAttWrite?.invoke(AttHandle.HEARING_AID, AttStructs.encodeHearingAid(config, lastHearingAidRaw))

        val avgEq = FloatArray(8) { idx ->
            ((config.leftAudiogram.getOrElse(idx) { 0f } + config.rightAudiogram.getOrElse(idx) { 0f }) / 2f)
        }
        val hasAudiogramData = avgEq.any { it != 0f }
        val existingHa = prev.headphoneAccommodation
        val audiogramChanged = config.leftAudiogram != prevConfig.leftAudiogram ||
            config.rightAudiogram != prevConfig.rightAudiogram
        val assistFlagsChanged = config.phoneAssist != prevConfig.phoneAssist ||
            config.mediaAssist != prevConfig.mediaAssist ||
            config.enabled != prevEnabled
        // Never overwrite Headphone Accommodation (0x53) with all-zero floats unless user edited audiogram
        // or we have a previously read non-zero accommodation curve from the earbuds.
        if (audiogramChanged && hasAudiogramData || (assistFlagsChanged && (hasAudiogramData || existingHa != null))) {
            val eqToSend = if (hasAudiogramData) avgEq else existingHa!!.eq
            val accommodationPacket = AacpPacketCodec.encodeHeadphoneAccommodation(
                eq = eqToSend,
                phoneEnabled = config.enabled && config.phoneAssist,
                mediaEnabled = config.enabled && config.mediaAssist,
            )
            emitHeadphoneAccommodationDebounced(accommodationPacket)
        }
    }

    internal fun flushPendingHeadphoneAccommodation() {
        val packet = synchronized(accommodationLock) {
            pendingAccommodationJob?.cancel()
            pendingAccommodationJob = null
            val pending = pendingAccommodationPacket
            pendingAccommodationPacket = null
            if (pending != null) {
                lastAccommodationEmitMs = headphoneAccommodationClockMs()
            }
            pending
        }
        if (packet != null) emitAacp(packet)
    }

    private fun emitHeadphoneAccommodationDebounced(packet: ByteArray) {
        val debounceMs = headphoneAccommodationDebounceMs
        val emitNow = synchronized(accommodationLock) {
            val now = headphoneAccommodationClockMs()
            val elapsed = if (lastAccommodationEmitMs == Long.MIN_VALUE) Long.MAX_VALUE else now - lastAccommodationEmitMs
            if (debounceMs <= 0L || (pendingAccommodationJob == null && elapsed >= debounceMs)) {
                pendingAccommodationJob?.cancel()
                pendingAccommodationJob = null
                pendingAccommodationPacket = null
                lastAccommodationEmitMs = now
                true
            } else {
                pendingAccommodationPacket = packet
                pendingAccommodationJob?.cancel()
                pendingAccommodationJob = accommodationScope.launch {
                    delay(debounceMs)
                    flushPendingHeadphoneAccommodation()
                }
                false
            }
        }
        if (emitNow) emitAacp(packet)
    }

    private fun resetHeadphoneAccommodationDebounce() {
        synchronized(accommodationLock) {
            pendingAccommodationJob?.cancel()
            pendingAccommodationJob = null
            pendingAccommodationPacket = null
            lastAccommodationEmitMs = Long.MIN_VALUE
        }
    }

    fun setChimeVolume(level: Int) {
        if (!_state.value.isConnected) return
        val clamped = level.coerceIn(0, 100)
        _state.update { it.copy(controls = it.controls.copy(chimeVolume = clamped)) }
        emitAacp(AacpPacketCodec.encodeChimeVolume(clamped))
        DiagnosticsLog.log("Pods", "Chime volume → $clamped%")
    }

    fun onHeadphoneAccommodationReceived(ha: com.podspaw.protocol.HeadphoneAccommodationState) {
        _state.update {
            it.copy(
                headphoneAccommodation = ha,
                hearingAidConfig = it.hearingAidConfig.copy(
                    phoneAssist = ha.phoneEnabled,
                    mediaAssist = ha.mediaEnabled,
                ),
            )
        }
        notifyHearingAssistMediaIfChanged()
    }

    private fun notifyHearingAssistMediaIfChanged() {
        val s = _state.value
        val active = (s.hearingAidConfig.enabled && s.hearingAidConfig.mediaAssist) ||
            (s.headphoneAccommodation?.mediaEnabled == true)
        if (active != lastEffectiveHearingMediaAssist) {
            lastEffectiveHearingMediaAssist = active
            onHearingAssistMediaChanged?.invoke(active)
        }
    }

    fun updateControls(transform: (ControlsConfig) -> ControlsConfig) {
        if (!_state.value.isConnected) return
        val before = _state.value.controls
        var after = transform(before)

        // Enforce >= 2 listening modes in cycle mask (AirPods firmware rejects 0 or 1 mode).
        if (after.listeningCycleMask != before.listeningCycleMask && Integer.bitCount(after.listeningCycleMask and 0x0F) < 2) {
            after = after.copy(listeningCycleMask = before.listeningCycleMask)
        }
        // Couple mute/end call controls; answer call is fixed to press once in AirPods protocol.
        if (after.answerCallAction != 0) {
            after = after.copy(answerCallAction = 0)
        }
        if (after.muteCallAction != before.muteCallAction) {
            after = after.copy(endCallAction = if (after.muteCallAction == 1) 0 else 1)
        } else if (after.endCallAction != before.endCallAction) {
            after = after.copy(muteCallAction = if (after.endCallAction == 1) 0 else 1)
        }

        _state.update { it.copy(controls = after) }

        if (after.leftPressAndHold != before.leftPressAndHold || after.rightPressAndHold != before.rightPressAndHold) {
            val rightCode = StemPressActionWire.toCode(after.rightPressAndHold)
            val leftCode = StemPressActionWire.toCode(after.leftPressAndHold)
            if (rightCode != null && leftCode != null) {
                emitAacp(
                    AacpPacketCodec.encodeClickHoldMode(
                        rightMode = rightCode,
                        leftMode = leftCode,
                    ),
                )
            }
            emitAacp(
                AacpPacketCodec.encodeStemConfig(
                    singleCustomized = after.cameraControlEnabled,
                    longCustomized = after.leftPressAndHold != StemPressAction.NOISE_CONTROL ||
                        after.rightPressAndHold != StemPressAction.NOISE_CONTROL,
                ),
            )
        }
        if (after.listeningCycleMask != before.listeningCycleMask) {
            emitAacp(AacpPacketCodec.encodeListeningModeConfigMask(after.listeningCycleMask))
        }
        if (after.pressSpeed != before.pressSpeed) {
            emitAacp(AacpPacketCodec.encodeDoubleClickInterval(after.pressSpeed))
        }
        if (after.holdDuration != before.holdDuration) {
            emitAacp(AacpPacketCodec.encodeClickHoldInterval(after.holdDuration))
        }
        if (after.chimeVolume != before.chimeVolume) {
            emitAacp(AacpPacketCodec.encodeChimeVolume(after.chimeVolume))
        }
        if (after.ancWithOneBud != before.ancWithOneBud) {
            emitAacp(AacpPacketCodec.encodeOneBudAnc(after.ancWithOneBud))
        }
        if (after.volumeSwipe != before.volumeSwipe) {
            emitAacp(AacpPacketCodec.encodeVolumeSwipe(after.volumeSwipe))
        }
        if (after.volumeSwipeSpeed != before.volumeSwipeSpeed) {
            emitAacp(AacpPacketCodec.encodeVolumeSwipeInterval(after.volumeSwipeSpeed + 1))
        }
        if (after.crownRotationReversed != before.crownRotationReversed) {
            emitAacp(AacpPacketCodec.encodeCrownRotation(after.crownRotationReversed))
        }
        if (after.micMode != before.micMode) {
            emitAacp(AacpPacketCodec.encodeMicMode(after.micMode))
        }
        if (after.muteCallAction != before.muteCallAction || after.endCallAction != before.endCallAction) {
            emitAacp(AacpPacketCodec.encodeCallManagement(flipped = after.muteCallAction == 1))
        }
        if (after.pauseOnSleep != before.pauseOnSleep) {
            emitAacp(AacpPacketCodec.encodeSleepDetection(after.pauseOnSleep))
        }
        if (after.allowOffListeningMode != before.allowOffListeningMode) {
            emitAacp(AacpPacketCodec.encodeAllowOffOption(after.allowOffListeningMode))
        }
        if (after.optimizedBatteryCharging != before.optimizedBatteryCharging) {
            emitAacp(AacpPacketCodec.encodeDynamicEndOfCharge(after.optimizedBatteryCharging))
            DiagnosticsLog.log("Pods", "Optimized battery charging → ${after.optimizedBatteryCharging}")
        }
        if (after.hpsGainSwipe != before.hpsGainSwipe) {
            emitAacp(AacpPacketCodec.encodeHpsGainSwipe(after.hpsGainSwipe))
            DiagnosticsLog.log("Pods", "Amplification swipe → ${after.hpsGainSwipe}")
        }
        if (after.ppeWorkspaceProtection != before.ppeWorkspaceProtection) {
            emitAacp(AacpPacketCodec.encodePpeToggle(after.ppeWorkspaceProtection))
            DiagnosticsLog.log("Pods", "PPE workspace protection → ${after.ppeWorkspaceProtection}")
        }
        if (after.earDetectionHardwareEnabled != before.earDetectionHardwareEnabled) {
            emitAacp(AacpPacketCodec.encodeEarDetectionConfig(after.earDetectionHardwareEnabled))
            DiagnosticsLog.log("Pods", "Hardware ear detection → ${after.earDetectionHardwareEnabled}")
        }
        if (after.autoConnectHardwareEnabled != before.autoConnectHardwareEnabled) {
            emitAacp(AacpPacketCodec.encodeAutomaticConnectionConfig(after.autoConnectHardwareEnabled))
            DiagnosticsLog.log("Pods", "Hardware auto-connect → ${after.autoConnectHardwareEnabled}")
        }
        if (after.headGesturesEnabled != before.headGesturesEnabled) {
            AppSettings.set(AppSettings.headGesturesEnabled, after.headGesturesEnabled)
            if (!after.headGesturesEnabled) {
                _state.update { it.copy(controls = it.controls.copy(lastHeadGesture = null)) }
            }
            DiagnosticsLog.log("Head", "Head gestures → ${after.headGesturesEnabled}")
        }
        if (after.cameraControlEnabled != before.cameraControlEnabled) {
            AppSettings.set(AppSettings.cameraControlEnabled, after.cameraControlEnabled)
            emitAacp(
                AacpPacketCodec.encodeStemConfig(
                    singleCustomized = after.cameraControlEnabled,
                    longCustomized = after.leftPressAndHold != StemPressAction.NOISE_CONTROL ||
                        after.rightPressAndHold != StemPressAction.NOISE_CONTROL,
                ),
            )
            DiagnosticsLog.log("Pods", "Stem camera trigger → ${after.cameraControlEnabled}")
        }
        if (after.headTrackingEnabled != before.headTrackingEnabled) {
            if (!after.headTrackingEnabled) {
                _state.update {
                    it.copy(
                        controls = it.controls.copy(
                            headPitchDeg = 0f,
                            headYawDeg = 0f,
                            headRollDeg = 0f,
                            headCalibrated = false,
                        ),
                    )
                }
            }
            val callback = onSetHeadTracking
            if (callback != null) {
                callback(after.headTrackingEnabled)
            } else {
                emitAacp(
                    if (after.headTrackingEnabled) AacpPacketCodec.alternateStartHeadTrackingPacket()
                    else AacpPacketCodec.alternateStopHeadTrackingPacket(),
                )
            }
        }
    }

    /** Applies remote device-originated `CONTROL_COMMAND` state updates without re-emitting packets. */
    fun applyRemoteControlCommand(id: ControlCommandId, value: ByteArray) {
        val first = value.firstOrNull() ?: return
        val uFirst = first.toInt() and 0xFF
        val enabled = first == 0x01.toByte()
        when (id) {
            ControlCommandId.LISTENING_MODE -> {
                val mode = ListeningMode.fromCodeOrNull(first)
                if (mode != null) {
                    setListeningMode(mode, fromRemote = true)
                } else {
                    DiagnosticsLog.log("Pods", "Ignored unknown listening mode byte 0x${uFirst.toString(16)}")
                }
            }
            ControlCommandId.AUTO_ANC_STRENGTH ->
                setAdaptiveStrength(AacpPacketCodec.decodeAdaptiveStrength(first), fromRemote = true)
            ControlCommandId.CONVERSATION_DETECT_CONFIG ->
                setConversationalAwareness(enabled, fromRemote = true)
            ControlCommandId.ADAPTIVE_VOLUME_CONFIG ->
                setPersonalizedVolume(enabled, fromRemote = true)
            ControlCommandId.PPE_TOGGLE_CONFIG ->
                setPpeWorkspaceProtection(enabled, fromRemote = true)
            ControlCommandId.ALLOW_OFF_OPTION ->
                _state.update { it.copy(controls = it.controls.copy(allowOffListeningMode = enabled)) }
            ControlCommandId.ONE_BUD_ANC_MODE ->
                _state.update { it.copy(controls = it.controls.copy(ancWithOneBud = enabled)) }
            ControlCommandId.VOLUME_SWIPE_MODE ->
                _state.update { it.copy(controls = it.controls.copy(volumeSwipe = enabled)) }
            ControlCommandId.VOLUME_SWIPE_INTERVAL ->
                _state.update { it.copy(controls = it.controls.copy(volumeSwipeSpeed = (uFirst - 1).coerceIn(0, 2))) }
            ControlCommandId.DOUBLE_CLICK_INTERVAL ->
                _state.update { it.copy(controls = it.controls.copy(pressSpeed = uFirst.coerceIn(0, 2))) }
            ControlCommandId.CLICK_HOLD_INTERVAL ->
                _state.update { it.copy(controls = it.controls.copy(holdDuration = uFirst.coerceIn(0, 2))) }
            ControlCommandId.CHIME_VOLUME ->
                _state.update { it.copy(controls = it.controls.copy(chimeVolume = uFirst.coerceIn(0, 100))) }
            ControlCommandId.MIC_MODE ->
                _state.update { it.copy(controls = it.controls.copy(micMode = uFirst.coerceIn(0, 2))) }
            ControlCommandId.LISTENING_MODE_CONFIGS ->
                _state.update { it.copy(controls = it.controls.copy(listeningCycleMask = uFirst and 0x0F)) }
            ControlCommandId.SLEEP_DETECTION_CONFIG ->
                _state.update { it.copy(controls = it.controls.copy(pauseOnSleep = enabled)) }
            ControlCommandId.DYNAMIC_END_OF_CHARGE ->
                _state.update { it.copy(controls = it.controls.copy(optimizedBatteryCharging = enabled)) }
            ControlCommandId.HPS_GAIN_SWIPE ->
                _state.update { it.copy(controls = it.controls.copy(hpsGainSwipe = enabled)) }
            ControlCommandId.EAR_DETECTION_CONFIG ->
                _state.update { it.copy(controls = it.controls.copy(earDetectionHardwareEnabled = enabled)) }
            ControlCommandId.AUTOMATIC_CONNECTION_CONFIG ->
                _state.update { it.copy(controls = it.controls.copy(autoConnectHardwareEnabled = enabled)) }
            ControlCommandId.CROWN_ROTATION_DIRECTION ->
                _state.update { it.copy(controls = it.controls.copy(crownRotationReversed = first == 0x01.toByte())) }
            ControlCommandId.CLICK_HOLD_MODE -> {
                val right = StemPressActionWire.fromCode(uFirst)
                val left = value.getOrNull(1)?.let { StemPressActionWire.fromCode(it.toInt() and 0xFF) }
                _state.update {
                    it.copy(
                        controls = it.controls.copy(
                            rightPressAndHold = right ?: it.controls.rightPressAndHold,
                            leftPressAndHold = left ?: it.controls.leftPressAndHold,
                        ),
                    )
                }
            }
            ControlCommandId.CALL_MANAGEMENT_CONFIG -> {
                val muteByte = value.getOrNull(1)
                if (muteByte == 0x02.toByte() || muteByte == 0x03.toByte()) {
                    val flipped = muteByte == 0x02.toByte()
                    _state.update {
                        it.copy(
                            controls = it.controls.copy(
                                answerCallAction = 0,
                                muteCallAction = if (flipped) 1 else 0,
                                endCallAction = if (flipped) 0 else 1,
                            ),
                        )
                    }
                }
            }
            ControlCommandId.STEM_CONFIG -> {
                val singleCustomized = (uFirst and 0x01) != 0
                _state.update { it.copy(controls = it.controls.copy(cameraControlEnabled = singleCustomized)) }
            }
            ControlCommandId.HEARING_AID -> {
                val enrolled = first == 0x01.toByte()
                val haOn = (value.getOrNull(1) ?: first) == 0x01.toByte()
                hearingAidHardwareEnabled = haOn
                _state.update {
                    val effective = enrolled && haOn && (!hearingAssistSeen || it.hearingAssistEnabled)
                    it.copy(
                        hearingAidEnrolled = enrolled,
                        hearingAidConfig = it.hearingAidConfig.copy(enabled = effective),
                    )
                }
                notifyHearingAssistMediaIfChanged()
            }
            ControlCommandId.HEARING_ASSIST_CONFIG -> {
                hearingAssistSeen = true
                _state.update {
                    val effective = hearingAidHardwareEnabled && enabled && it.hearingAidEnrolled
                    it.copy(
                        hearingAssistEnabled = enabled,
                        hearingAidConfig = it.hearingAidConfig.copy(enabled = effective),
                    )
                }
                notifyHearingAssistMediaIfChanged()
            }
            else -> Unit
        }
    }

    /** Hydrates local persisted control preferences on startup without emitting AACP packets. */
    fun hydrateLocalControls(headGestures: Boolean, cameraControl: Boolean) {
        _state.update {
            it.copy(
                controls = it.controls.copy(
                    headGesturesEnabled = headGestures,
                    cameraControlEnabled = cameraControl,
                ),
            )
        }
    }

    fun notifySettingsChanged() {
        notifyObserver()
    }

    fun renameDevice(newName: String) {
        if (!_state.value.isConnected) return
        val trimmed = newName.trim().take(32)
        if (trimmed.isEmpty()) return
        _state.update { it.copy(deviceName = trimmed) }
        AppSettings.set(AppSettings.lastDeviceName, trimmed)
        emitAacp(AacpPacketCodec.encodeRenamePacket(trimmed))
        onRenameAlias?.invoke(trimmed)
        DiagnosticsLog.log("Pods", "Rename requested → $trimmed")
    }

    fun requestDisconnect() {
        DiagnosticsLog.log("Pods", "Manual disconnect requested")
        onDisconnectRequested?.invoke()
    }

    fun updatePhoneBattery(level: Int?, charging: Boolean) {
        _state.update { it.copy(phoneBatteryLevel = level, phoneBatteryCharging = charging) }
    }

    fun onConnecting(name: String, address: String?, model: AirPodsModelSpec) {
        if (_state.value.previewDemoMode) return
        _state.update {
            it.copy(
                connectionState = ConnectionState.CONNECTING,
                disconnectReason = DisconnectReason.NONE,
                deviceName = name.ifBlank { model.shortName },
                deviceAddress = address,
                model = model,
            )
        }
        DiagnosticsLog.log("Pods", "Connecting: ${name.ifBlank { model.shortName }} (${model.name})")
        notifyObserver()
    }

    fun onConnected(name: String, address: String?, model: AirPodsModelSpec) {
        aacpCaseLive = false
        _state.update {
            it.copy(
                connectionState = ConnectionState.CONNECTED,
                disconnectReason = DisconnectReason.NONE,
                aacpConnected = true,
                attReadBlocked = false,
                deviceName = name.ifBlank { model.shortName },
                deviceAddress = address,
                model = model,
                previewDemoMode = false,
            )
        }
        AppSettings.set(AppSettings.lastDeviceName, name)
        if (address != null) AppSettings.set(AppSettings.lastDeviceAddress, address)
        AppSettings.set(AppSettings.lastDeviceModel, model.id)
        autoEq.onAirPodsConnectionChanged(connected = true, eqModelKey = model.eqModelKey)
        DiagnosticsLog.log("Pods", "Connected: $name (${model.name})")
        notifyObserver()
    }

    fun onAttStateChanged(connected: Boolean) {
        _state.update {
            it.copy(
                attConnected = connected,
                attReadBlocked = if (connected) it.attReadBlocked else false,
            )
        }
    }

    fun onAttReadBlocked(blocked: Boolean) {
        _state.update { it.copy(attReadBlocked = blocked) }
    }

    fun onLoudSoundReductionRead(enabled: Boolean) {
        _state.update { it.copy(loudSoundReduction = enabled) }
        DiagnosticsLog.log("ATT", "Loud sound reduction read → $enabled")
    }

    fun onDeviceInfoReceived(info: AirPodsDeviceInfo) {
        val matched = AirPodsModels.findByModelNumber(info.modelNumber) ?: _state.value.model
        _state.update {
            it.copy(
                deviceName = info.name.ifBlank { it.deviceName },
                model = matched,
                modelNumber = info.modelNumber.ifBlank { it.modelNumber },
                firmwareVersion = info.version1.ifBlank { it.firmwareVersion },
                version2 = info.version2.ifBlank { it.version2 },
                version3 = info.version3.ifBlank { it.version3 },
                hardwareRevision = info.hardwareRevision.ifBlank { it.hardwareRevision },
                serialNumber = info.serialNumber.ifBlank { it.serialNumber },
                leftSerialNumber = info.leftSerialNumber.ifBlank { it.leftSerialNumber },
                rightSerialNumber = info.rightSerialNumber.ifBlank { it.rightSerialNumber },
            )
        }
        autoEq.onAirPodsConnectionChanged(connected = true, eqModelKey = matched.eqModelKey)
        DiagnosticsLog.log("Pods", "Info: ${info.modelNumber} fw=${info.version1} → ${matched.shortName}")
        notifyObserver()
    }

    fun onConnectedPeersUpdated(peers: List<ConnectedPeerDevice>) {
        _state.update { it.copy(connectedPeers = peers) }
    }

    fun onBleProximityUpdate(status: BleProximityStatus) {
        _state.update { current ->
            val bleLeft = status.leftBattery?.let {
                BatteryReading(
                    BatteryComponent.LEFT, it,
                    if (status.leftCharging) BatteryStatus.CHARGING else BatteryStatus.NOT_CHARGING,
                )
            }
            val bleRight = status.rightBattery?.let {
                BatteryReading(
                    BatteryComponent.RIGHT, it,
                    if (status.rightCharging) BatteryStatus.CHARGING else BatteryStatus.NOT_CHARGING,
                )
            }
            val bleCase = status.caseBattery?.let {
                BatteryReading(
                    BatteryComponent.CASE, it,
                    if (status.caseCharging) BatteryStatus.CHARGING else BatteryStatus.NOT_CHARGING,
                )
            }
            if (current.aacpConnected) {
                // Fill missing battery components without overriding live AACP readings.
                // When AACP reports the case disconnected, allow live (non-cached) BLE updates
                // to refresh the case level and charging badge.
                val nextCase = when {
                    aacpCaseLive -> current.caseBattery
                    !current.caseBattery.isAvailable -> bleCase ?: current.caseBattery
                    !status.caseFromCache && bleCase != null -> bleCase
                    else -> current.caseBattery
                }
                current.copy(
                    bleLidOpen = status.lidOpen,
                    bleExactPrecision = status.exactPrecision,
                    leftBattery = if (current.leftBattery.isAvailable) current.leftBattery else (bleLeft ?: current.leftBattery),
                    rightBattery = if (current.rightBattery.isAvailable) current.rightBattery else (bleRight ?: current.rightBattery),
                    caseBattery = nextCase,
                )
            } else {
                current.copy(
                    bleLidOpen = status.lidOpen,
                    bleExactPrecision = status.exactPrecision,
                    leftBattery = bleLeft ?: current.leftBattery,
                    rightBattery = bleRight ?: current.rightBattery,
                    caseBattery = bleCase ?: current.caseBattery,
                    earDetection = EarDetectionState(
                        leftInEar = status.leftInEar,
                        rightInEar = status.rightInEar,
                    ),
                )
            }
        }
        notifyObserver()
    }

    fun onHeadOrientation(sample: HeadOrientationSample) {
        _state.update {
            it.copy(
                controls = it.controls.copy(
                    headPitchDeg = sample.pitchDeg,
                    headYawDeg = sample.yawDeg,
                    headRollDeg = sample.rollDeg,
                    headCalibrated = sample.calibrated,
                ),
            )
        }
    }

    fun onHeadGesture(gesture: HeadGesture) {
        if (!_state.value.controls.headGesturesEnabled) return
        _state.update { it.copy(controls = it.controls.copy(lastHeadGesture = gesture)) }
        DiagnosticsLog.log("Head", "Gesture detected: $gesture")
        onHeadGestureDetected?.invoke(gesture)
    }

    fun onStemPress(type: StemPressType, bud: StemPressBudType): Boolean {
        return when (type) {
            StemPressType.SINGLE_PRESS -> {
                if (!_state.value.controls.cameraControlEnabled) return false
                DiagnosticsLog.log("Stem", "Camera shutter triggered ($type on $bud)")
                onCameraShutterTrigger?.invoke(type, bud)
                true
            }
            StemPressType.LONG_PRESS -> {
                val c = _state.value.controls
                val action = if (bud == StemPressBudType.LEFT) c.leftPressAndHold else c.rightPressAndHold
                DiagnosticsLog.log("Stem", "Long press on $bud → $action")
                when (action) {
                    StemPressAction.NOISE_CONTROL -> cycleListeningMode()
                    StemPressAction.DIGITAL_ASSISTANT -> onLaunchAssistant?.invoke()
                    StemPressAction.OFF -> Unit
                }
                true
            }
            else -> false
        }
    }

    fun onDisconnected(reason: DisconnectReason = DisconnectReason.NONE) {
        aacpCaseLive = false
        lastHearingAidRaw = null
        lastTransparencyLoaded = false
        hearingAidHardwareEnabled = false
        hearingAssistSeen = false
        lastEffectiveHearingMediaAssist = false
        resetHeadphoneAccommodationDebounce()
        onHearingAssistMediaChanged?.invoke(false)
        val clearUnpairedIdentity = reason == DisconnectReason.NO_PAIRED_DEVICE
        _state.update {
            it.copy(
                connectionState = ConnectionState.DISCONNECTED,
                disconnectReason = reason,
                aacpConnected = false,
                attConnected = false,
                attReadBlocked = false,
                deviceName = if (clearUnpairedIdentity) "" else it.deviceName,
                deviceAddress = if (clearUnpairedIdentity) null else it.deviceAddress,
                earDetection = EarDetectionState(),
                connectedPeers = emptyList(),
                leftBattery = BatteryReading(BatteryComponent.LEFT, 0, BatteryStatus.DISCONNECTED),
                rightBattery = BatteryReading(BatteryComponent.RIGHT, 0, BatteryStatus.DISCONNECTED),
                caseBattery = BatteryReading(BatteryComponent.CASE, 0, BatteryStatus.DISCONNECTED),
                controls = it.controls.copy(
                    headTrackingEnabled = false,
                    headPitchDeg = 0f,
                    headYawDeg = 0f,
                    headRollDeg = 0f,
                    headCalibrated = false,
                    lastHeadGesture = null,
                ),
            )
        }
        autoEq.onAirPodsConnectionChanged(connected = false, eqModelKey = null)
        DiagnosticsLog.log("Pods", "Disconnected ($reason)")
        notifyObserver()
    }

    fun updateBatteries(readings: List<BatteryReading>) {
        _state.update { current ->
            var left = current.leftBattery
            var right = current.rightBattery
            var case = current.caseBattery
            readings.forEach { r ->
                when (r.component) {
                    BatteryComponent.LEFT, BatteryComponent.HEADSET -> left = r
                    BatteryComponent.RIGHT -> right = r
                    BatteryComponent.CASE -> {
                        aacpCaseLive = r.isAvailable
                        // Match LibrePods battery.hpp: keep last valid case level when lid shuts
                        // and AACP reports the case as disconnected.
                        if (r.isAvailable || !case.isAvailable) {
                            case = r
                        }
                    }
                }
            }
            current.copy(leftBattery = left, rightBattery = right, caseBattery = case)
        }
        notifyObserver()
    }

    fun updateEarDetection(ear: EarDetectionState) {
        _state.update { it.copy(earDetection = ear) }
        onEarDetectionEvent?.invoke(ear)
    }

    fun updateCompatibilityState(rootless: Boolean, hiddenApi: Boolean, xposed: Boolean, vendorHook: Boolean) {
        _state.update {
            it.copy(
                rootlessSupported = rootless,
                hiddenApiExempted = hiddenApi,
                xposedActive = xposed,
                vendorIdHookEnabled = vendorHook,
            )
        }
    }

    /** Load a realistic preview state for testing UI without paired physical AirPods. */
    fun toggleDemoPreview(model: AirPodsModelSpec = AirPodsModels.AirPodsPro2USBC) {
        val next = !_state.value.previewDemoMode
        if (next) {
            _state.update {
                it.copy(
                    connectionState = ConnectionState.CONNECTED,
                    disconnectReason = DisconnectReason.NONE,
                    aacpConnected = true,
                    attConnected = true,
                    bleLidOpen = false,
                    bleExactPrecision = true,
                    deviceName = model.shortName,
                    model = model,
                    modelNumber = model.modelNumbers.first(),
                    firmwareVersion = "7E93",
                    hardwareRevision = "1.0.0",
                    serialNumber = "H3Q9X2PAW",
                    leftBattery = BatteryReading(BatteryComponent.LEFT, 92, BatteryStatus.NOT_CHARGING),
                    rightBattery = BatteryReading(BatteryComponent.RIGHT, 89, BatteryStatus.NOT_CHARGING),
                    caseBattery = BatteryReading(BatteryComponent.CASE, 68, BatteryStatus.OPTIMIZED_CHARGING),
                    earDetection = EarDetectionState(leftInEar = true, rightInEar = true),
                    listeningMode = ListeningMode.ANC,
                    conversationalAwareness = true,
                    personalizedVolume = true,
                    connectedPeers = listOf(
                        ConnectedPeerDevice("AA:BB:CC:11:22:33", 0x01, 0x00, "Mac"),
                    ),
                    previewDemoMode = true,
                )
            }
            autoEq.onAirPodsConnectionChanged(connected = true, eqModelKey = model.eqModelKey)
        } else {
            onDisconnected(DisconnectReason.NONE)
            _state.update {
                it.copy(
                    deviceName = "",
                    deviceAddress = null,
                    modelNumber = null,
                    firmwareVersion = null,
                    hardwareRevision = null,
                    serialNumber = null,
                    leftBattery = BatteryReading(BatteryComponent.LEFT, 0, BatteryStatus.DISCONNECTED),
                    rightBattery = BatteryReading(BatteryComponent.RIGHT, 0, BatteryStatus.DISCONNECTED),
                    caseBattery = BatteryReading(BatteryComponent.CASE, 0, BatteryStatus.DISCONNECTED),
                    previewDemoMode = false,
                )
            }
        }
        notifyObserver()
    }

    fun selectProfile(profile: AutoEqProfile) {
        autoEq.selectProfile(profile)
        notifyObserver()
    }

    private fun persistEqState() {
        AppSettings.set(AppSettings.autoEqSelectedProfileId, autoEq.state.value.activeProfile.id)
        onPersistEqState?.invoke()
    }

    fun activeEqCurve(): TargetCurve? {
        val eq = autoEq.state.value
        if (!eq.enabled || eq.bypassed) return null
        return eq.activeProfile.targetCurve
    }

    fun activeEqTag(): String? = activeEqCurve()?.shortName

    private fun emitAacp(packet: ByteArray) {
        onSendAacpPacket?.invoke(packet)
    }

    private fun notifyObserver() {
        onStateUpdatedForNotification?.invoke(_state.value)
    }
}
