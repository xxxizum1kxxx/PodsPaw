package com.podspaw.data

import com.podspaw.audio.engine.AutoEqController
import com.podspaw.audio.eq.AutoEqProfile
import com.podspaw.audio.eq.TargetCurve
import com.podspaw.core.settings.AppSettings
import com.podspaw.protocol.AacpPacketCodec
import com.podspaw.protocol.AirPodsDeviceInfo
import com.podspaw.protocol.AirPodsFormFactor
import com.podspaw.protocol.AirPodsModelSpec
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus
import com.podspaw.protocol.BleProximityStatus
import com.podspaw.protocol.Capability
import com.podspaw.protocol.ControlCommandId
import com.podspaw.protocol.DeviceModelCache
import com.podspaw.protocol.DeviceValueCache
import com.podspaw.protocol.EarDetectionState
import com.podspaw.protocol.HardwareCustomEq
import com.podspaw.protocol.HeadGesture
import com.podspaw.protocol.HeadOrientationSample
import com.podspaw.protocol.LID_CLOSE_TIMEOUT_MS
import com.podspaw.protocol.ListeningMode
import com.podspaw.protocol.ModelEvidence
import com.podspaw.protocol.PairingModels
import com.podspaw.protocol.advertisedModel
import com.podspaw.protocol.conflictingReports
import com.podspaw.protocol.StemPressBudType
import com.podspaw.protocol.StemPressType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Silence, a late packet or just one charging bud cannot dismiss the case. */
internal fun BleProximityStatus.closedWithBudsInside(position: BudPosition): Boolean =
    lidReliable && !delayed && !lidOpen && !leftInEar && !rightInEar &&
        (position == BudPosition.INSIDE || position == BudPosition.UNKNOWN && leftCharging && rightCharging)

/**
 * Single source of truth for PodsPaw UI state.
 * Every user-facing control mutation emits its corresponding real AACP packet
 * through [onSendAacpPacket] or the session-bound [onListeningWrite] path.
 */
object PodsRepository {
    val autoEq = AutoEqController(onPersist = { persistEqState() })

    private val _state = MutableStateFlow(PodsUiState())
    val state: StateFlow<PodsUiState> = _state.asStateFlow()

    var onSendAacpPacket: ((ByteArray) -> Unit)? = null
    var onSetHeadTracking: ((Boolean) -> Unit)? = null
    var onCallPermissionsChanged: (() -> Unit)? = null
    var onMediaUnavailable: (() -> Unit)? = null
    var onEarDetectionEvent: ((EarDetectionState) -> Unit)? = null
    var onDisconnectRequested: (() -> Unit)? = null
    var onRenameAlias: ((String) -> Unit)? = null
    var onHeadGestureDetected: ((HeadGesture) -> Unit)? = null
    var onStateUpdatedForNotification: ((PodsUiState) -> Unit)? = null
    var onPersistEqState: (() -> Unit)? = null

    internal var listeningScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    internal var onListeningWrite: ((ByteArray, Long, () -> Unit, () -> Boolean) -> Boolean)? = null
    private var readGeneration = 0L
    @Volatile private var modeRequest: ListeningRequest<ListeningMode>? = null
    private var stereoReport = false
    @Volatile private var settingRequest: ListeningRequest<Boolean>? = null

    internal var expiryScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var batteryExpiry: Job? = null
    private var nextExpiry: Long? = null
    private var openHintUntilMs: Long? = null
    private var batteries = BatteryReadingMerger()
    private val standbyEvidence = CaseStandbyEvidence()
    // Access under the repository lock, for the lifetime of continuous bond monitoring only.
    private val pairingModels = PairingModels()

    internal var elapsedMs: () -> Long = {
        runCatching { android.os.SystemClock.elapsedRealtime() }.getOrElse { System.nanoTime() / 1_000_000 }
    }

    @Synchronized
    private fun clearReadings() {
        batteryExpiry?.cancel()
        nextExpiry = null
        openHintUntilMs = null
        batteries = BatteryReadingMerger()
        standbyEvidence.reset()
    }

    @Synchronized
    fun refreshReadings() {
        if (_state.value.previewDemoMode) return
        val now = elapsedMs()
        val left = batteries.reading(BatteryComponent.LEFT, now)
        val right = batteries.reading(BatteryComponent.RIGHT, now)
        val case = batteries.reading(BatteryComponent.CASE, now)
        val standbyUntil = _state.value.caseStandbyUntil?.takeIf { it > now }
        openHintUntilMs = openHintUntilMs?.takeIf { it > now }
        val deadline = listOfNotNull(batteries.nextChange(now), standbyUntil, openHintUntilMs).minOrNull()
        if (deadline != nextExpiry || batteryExpiry?.isActive != true) {
            batteryExpiry?.cancel()
            nextExpiry = deadline
            batteryExpiry = deadline?.let { due ->
                expiryScope.launch {
                    // A delay can resume just before the elapsed-time boundary. The current
                    // job is still active then, so refreshReadings would not rearm it.
                    while (true) {
                        val remaining = due - elapsedMs()
                        if (remaining <= 0L) break
                        delay(remaining)
                    }
                    refreshReadings()
                }
            }
        }
        val before = _state.value
        _state.update {
            val links = if (it.links.caseOpenHint && openHintUntilMs == null) {
                it.links.copy(caseOpenHint = false)
            } else it.links
            it.copy(links = links, leftBattery = left, rightBattery = right, caseBattery = case, caseStandbyUntil = standbyUntil)
        }
        if (before.caseBattery != case && DiagnosticsLog.isEnabled) {
            DiagnosticsLog.log("Battery", "case=${case.percentage} history=${case.historical} nextMs=${deadline?.minus(now)}")
        }
        if (before != _state.value) notifyObserver()
    }
    private fun resetListening() {
        stereoReport = false
        modeRequest?.cancel()
        settingRequest?.cancel()
        modeRequest = null
        settingRequest = null
    }

    private fun writeListening(packet: ByteArray, valid: () -> Boolean, failed: () -> Unit) {
        val write = onListeningWrite
        val accepted = when {
            !valid() -> false
            write != null -> write(packet, readGeneration, { listeningScope.launch { failed() } }, valid)
            else -> readGeneration == 0L && onSendAacpPacket?.invoke(packet) != null
        }
        if (!accepted) failed()
    }

    @Synchronized
    fun setListeningMode(mode: ListeningMode, fromRemote: Boolean = false) {
        val current = state.value
        if (fromRemote) {
            DiagnosticsLog.log("Listening", "Reported $mode pending=${current.listeningSync.pendingMode}")
            stereoReport = current.wearingBoth || current.model.formFactor == AirPodsFormFactor.MAX
            val request = modeRequest
            if (request != null) {
                request.report(mode)
            } else if (!current.listeningSync.modeKnown || current.previewDemoMode) {
                publishMode(mode, null)
            } else if (mode != current.listeningMode || current.listeningSync.modeIssue != null) {
                modeRequest = ListeningRequest<ListeningMode>(null, listeningScope, ::settleMode).also { it.report(mode) }
            } else {
                rememberStereoMode(current, mode)
            }
            return
        }
        if (!current.canRequestMode(mode)) {
            DiagnosticsLog.log("Listening", "Blocked $mode restriction=${current.ancRestriction}")
            return
        }
        if (current.ancRestriction == AncRestriction.ONE_BUD_DISABLED && current.visibleMode == mode) return
        if (current.previewDemoMode) return publishMode(mode, null)
        if (current.listeningSync.pendingMode == mode) return
        modeRequest?.cancel()
        val request = ListeningRequest(mode, listeningScope, ::settleMode)
        modeRequest = request
        _state.update { it.copy(listeningSync = it.listeningSync.copy(pendingMode = mode, modeIssue = null)) }
        DiagnosticsLog.log("Listening", "Request $mode restriction=${current.ancRestriction}")
        val valid = { modeRequest === request && state.value.canRequestMode(mode) }
        val failed = { failMode(request) }
        if (mode == ListeningMode.OFF) {
            writeListening(AacpPacketCodec.encodeAllowOffOption(true), valid, failed)
        }
        if (modeRequest === request) writeListening(AacpPacketCodec.encodeListeningMode(mode), valid, failed)
        notifyObserver()
    }

    @Synchronized
    private fun settleMode(request: ListeningRequest<ListeningMode>, expected: ListeningMode?) {
        if (modeRequest !== request || expected != null && request.lastReport != expected) return
        val report = request.lastReport
        val issue = when {
            report == null -> ListeningIssue.UNCONFIRMED
            request.target != null && report != request.target -> ListeningIssue.FAILED
            else -> null
        }
        publishMode(report, issue)
    }

    @Synchronized
    private fun failMode(request: ListeningRequest<ListeningMode>) {
        if (modeRequest === request) publishMode(request.lastReport, ListeningIssue.FAILED)
    }

    private fun publishMode(report: ListeningMode?, issue: ListeningIssue?) {
        modeRequest?.cancel()
        modeRequest = null
        _state.update {
            val sync = it.listeningSync
            it.copy(
                listeningMode = report ?: it.listeningMode,
                listeningSync = sync.copy(
                    pendingMode = null, modeKnown = report != null || sync.modeKnown, modeIssue = issue,
                ),
            )
        }
        if (report != null && issue == null) rememberStereoMode(state.value, report)
        DiagnosticsLog.log("Listening", "Settled mode=$report issue=$issue")
        notifyObserver()
    }

    private fun rememberStereoMode(current: PodsUiState, mode: ListeningMode) {
        if (!stereoReport || !current.aacpConnected || current.previewDemoMode ||
            !current.wearingBoth && current.model.formFactor != AirPodsFormFactor.MAX ||
            Capability.LISTENING_MODE !in current.model.capabilities
        ) return
        val address = current.deviceAddress ?: return
        val key = AppSettings.stereoModesByAddress
        if (current.listeningSync.previousStereoMode == mode) return
        AppSettings.set(key, DeviceValueCache.upsert(key.value, address, mode.code.toString()))
        _state.update { it.copy(listeningSync = it.listeningSync.copy(previousStereoMode = mode)) }
    }

    private fun cancelRestrictedMode() {
        val request = modeRequest ?: return
        val target = request.target ?: return // Unsolicited device reports still settle normally.
        if (state.value.ancRestriction?.blocks(target) == true) {
            DiagnosticsLog.log("Listening", "Cancelled $target after wear or setting change")
            publishMode(request.lastReport, null)
        }
    }

    private fun requestOneBud(enabled: Boolean) {
        settingRequest?.cancel()
        val request = ListeningRequest(enabled, listeningScope, ::settleOneBud)
        settingRequest = request
        _state.update {
            it.copy(listeningSync = it.listeningSync.copy(pendingOneBud = enabled, oneBudIssue = null))
        }
        cancelRestrictedMode()
        DiagnosticsLog.log("Listening", "Request single-bud setting=$enabled")
        writeListening(
            AacpPacketCodec.encodeOneBudAnc(enabled),
            { settingRequest === request && state.value.isConnected },
            { failOneBud(request) },
        )
        notifyObserver()
    }

    @Synchronized
    private fun receiveOneBud(value: Int) {
        DiagnosticsLog.log("Listening", "Single-bud setting report=$value")
        val enabled = when (value) {
            1 -> true
            2 -> false
            else -> return publishOneBud(null, ListeningIssue.UNCONFIRMED)
        }
        val request = settingRequest
        if (request == null) publishOneBud(enabled, null) else request.report(enabled)
    }

    @Synchronized
    private fun settleOneBud(request: ListeningRequest<Boolean>, expected: Boolean?) {
        if (settingRequest !== request || expected != null && request.lastReport != expected) return
        val report = request.lastReport
        val issue = when {
            report == null -> ListeningIssue.UNCONFIRMED
            report != request.target -> ListeningIssue.FAILED
            else -> null
        }
        publishOneBud(report, issue)
    }

    @Synchronized
    private fun failOneBud(request: ListeningRequest<Boolean>) {
        if (settingRequest === request) publishOneBud(request.lastReport, ListeningIssue.FAILED)
    }

    private fun publishOneBud(enabled: Boolean?, issue: ListeningIssue?) {
        settingRequest?.cancel()
        settingRequest = null
        _state.update {
            it.copy(
                controls = it.controls.copy(ancWithOneBud = enabled ?: it.controls.ancWithOneBud),
                listeningSync = it.listeningSync.copy(
                    oneBudKnown = enabled != null, pendingOneBud = null, oneBudIssue = issue,
                ),
            )
        }
        cancelRestrictedMode()
        notifyObserver()
    }

    @Synchronized
    fun cycleListeningMode() {
        val current = state.value
        val from = current.listeningSync.pendingMode ?: current.visibleMode ?: current.listeningMode
        val next = current.nextListeningMode(from) ?: return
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

    fun setChimeVolume(level: Int) {
        if (!_state.value.isConnected) return
        val clamped = level.coerceIn(0, 100)
        _state.update { it.copy(controls = it.controls.copy(chimeVolume = clamped)) }
        emitAacp(AacpPacketCodec.encodeChimeVolume(clamped))
        DiagnosticsLog.log("Pods", "Chime volume → $clamped%")
    }

    @Synchronized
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

        val singleChanged = after.ancWithOneBud != before.ancWithOneBud
        _state.update {
            val confirmed = if (singleChanged && !it.previewDemoMode) after.copy(ancWithOneBud = before.ancWithOneBud) else after
            it.copy(controls = confirmed)
        }
        if (singleChanged && !state.value.previewDemoMode) requestOneBud(after.ancWithOneBud)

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
            AppSettings.set(AppSettings.allowOffListeningMode, after.allowOffListeningMode)
            emitAacp(AacpPacketCodec.encodeAllowOffOption(after.allowOffListeningMode))
        }
        if (after.optimizedBatteryCharging != before.optimizedBatteryCharging) {
            emitAacp(AacpPacketCodec.encodeDynamicEndOfCharge(after.optimizedBatteryCharging))
            DiagnosticsLog.log("Pods", "Optimized battery charging → ${after.optimizedBatteryCharging}")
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
            ControlCommandId.ONE_BUD_ANC_MODE -> receiveOneBud(uFirst)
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
            ControlCommandId.EAR_DETECTION_CONFIG ->
                _state.update { it.copy(controls = it.controls.copy(earDetectionHardwareEnabled = enabled)) }
            ControlCommandId.AUTOMATIC_CONNECTION_CONFIG ->
                _state.update { it.copy(controls = it.controls.copy(autoConnectHardwareEnabled = enabled)) }
            ControlCommandId.CROWN_ROTATION_DIRECTION ->
                _state.update { it.copy(controls = it.controls.copy(crownRotationReversed = first == 0x01.toByte())) }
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
            else -> Unit
        }
    }

    /** Hydrates local persisted control preferences on startup without emitting AACP packets. */
    fun hydrateLocalControls(
        headGestures: Boolean,
        allowOffListeningMode: Boolean = true,
    ) {
        _state.update {
            it.copy(
                controls = it.controls.copy(
                    headGesturesEnabled = headGestures,
                    allowOffListeningMode = allowOffListeningMode,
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

    @Synchronized
    internal fun timingModelFor(address: String): AirPodsModelSpec? {
        val current = state.value
        if (current.previewDemoMode) return null
        if (current.deviceAddress.equals(address, ignoreCase = true)) {
            if (current.modelEvidence == ModelEvidence.CONFLICT || current.modelEvidence == ModelEvidence.UNRECOGNIZED) return null
            current.reportedModel?.let { return it }
        }
        return pairingModels.lookup(address)
    }

    @Synchronized
    internal fun stopObservingPairings() {
        pairingModels.clear()
        _state.update { old ->
            if (!old.modelEvidence.allowsTiming) old else old.copy(modelEvidence = ModelEvidence.DISPLAY)
        }
    }

    @Synchronized
    fun resolveInitialModel(address: String?, name: String?): AirPodsModelSpec {
        pairingModels.lookup(address)?.let { return it }
        val current = state.value
        if (!current.previewDemoMode && current.modelEvidence == ModelEvidence.ADVERTISEMENT &&
            address != null && address.equals(current.deviceAddress, ignoreCase = true)
        ) return current.model
        DeviceModelCache.lookupModelId(AppSettings.deviceModelsByAddress.value, address)
            ?.let { AirPodsModels.findById(it) }
            ?.let { return it }
        if (!address.isNullOrBlank() &&
            address.equals(AppSettings.lastDeviceAddress.value, ignoreCase = true)
        ) {
            AirPodsModels.findById(AppSettings.lastDeviceModel.value)?.let { return it }
        }
        return AirPodsModels.guessByName(name)
    }

    private fun PodsUiState.withoutDevice() = PodsUiState(
        phoneBatteryLevel = phoneBatteryLevel, phoneBatteryCharging = phoneBatteryCharging,
        rootlessSupported = rootlessSupported, hiddenApiExempted = hiddenApiExempted,
        controls = ControlsConfig(
            headGesturesEnabled = controls.headGesturesEnabled,
            allowOffListeningMode = AppSettings.allowOffListeningMode.value,
        ),
    )

    /** Forget only this pairing. A disconnect or a missing scan is insufficient evidence. */
    @Synchronized
    internal fun forgetDevice(address: String) {
        if (address.isBlank()) return
        pairingModels.record(address, null)
        for (key in listOf(AppSettings.deviceModelsByAddress, AppSettings.stereoModesByAddress)) {
            AppSettings.set(key, DeviceValueCache.remove(key.value, address))
        }
        if (AppSettings.lastDeviceAddress.value.equals(address, ignoreCase = true)) {
            AppSettings.set(AppSettings.lastDeviceAddress, "")
            AppSettings.set(AppSettings.lastDeviceModel, "")
            AppSettings.set(AppSettings.lastDeviceName, "")
        }
        val active = state.value
        if (!active.previewDemoMode && active.deviceAddress.equals(address, ignoreCase = true)) {
            onDisconnected(DisconnectReason.NO_PAIRED_DEVICE)
        }
    }

    @Synchronized
    fun selectTarget(address: String, name: String?) {
        val previous = state.value
        if (previous.previewDemoMode || previous.deviceAddress == address) return
        resetListening()
        clearReadings()
        val model = resolveInitialModel(address, name)
        _state.update {
            it.withoutDevice().copy(
                deviceAddress = address, deviceName = name ?: model.shortName, model = model,
                modelEvidence = if (pairingModels.lookup(address) != null) ModelEvidence.PAIRING else ModelEvidence.DISPLAY,
            )
        }
        autoEq.onAirPodsConnectionChanged(false, null)
    }

    @Synchronized
    fun updateLinks(transform: (BluetoothLinks) -> BluetoothLinks) {
        val before = state.value
        if (before.previewDemoMode) return
        _state.update { old -> old.withLinkState(transform(old.links)) }
        if (before != state.value) {
            syncMedia(before)
            notifyObserver()
        }
    }

    private fun syncMedia(before: PodsUiState) {
        val now = state.value
        if (before.mediaAvailable == now.mediaAvailable && before.model == now.model) return
        autoEq.onAirPodsConnectionChanged(now.mediaAvailable, now.model.eqModelKey)
        autoEq.onAudioRouteChanged(now.mediaAvailable)
        if (before.mediaAvailable && !now.mediaAvailable) onMediaUnavailable?.invoke()
        DiagnosticsLog.log("Pods", "Media allowed=${now.mediaAvailable} position=${now.links.position}")
    }

    @Synchronized
    internal fun markReading(address: String) {
        _state.update { state ->
            if (state.deviceAddress != address || state.previewDemoMode || state.aacpConnected ||
                state.links.caseDismissed || state.links.reading
            ) state else state.copy(links = state.links.copy(reading = true, musicUnavailable = false))
        }
    }

    private fun ControlsConfig.withoutTracking() = copy(
        headTrackingEnabled = false, headPitchDeg = 0f, headYawDeg = 0f, headRollDeg = 0f,
        headCalibrated = false, lastHeadGesture = null,
    )

    @Synchronized
    fun finishReading(address: String, failed: Boolean) {
        if (state.value.deviceAddress != address || state.value.previewDemoMode) return
        val before = state.value
        resetListening()
        batteries.endDirect()
        refreshReadings()
        _state.update { old ->
            old.copy(
                aacpConnected = false,
                modelEvidence = old.afterReadEvidence(),
                modelNumber = null,
                listeningSync = ListeningSync(),
                connectionState = ConnectionState.DISCONNECTED,
                links = old.links.copy(reading = false, position = BudPosition.UNKNOWN),
                controls = old.controls.withoutTracking(),
                earDetection = EarDetectionState(leftKnown = false, rightKnown = false),
                disconnectReason = if (failed) DisconnectReason.CONNECTION_FAILED else DisconnectReason.NONE,
            )
        }
        syncMedia(before)
        notifyObserver()
    }

    private fun PodsUiState.afterReadEvidence(): ModelEvidence =
        if (pairingModels.lookup(deviceAddress) == model) ModelEvidence.PAIRING else ModelEvidence.DISPLAY

    @Synchronized
    fun onConnecting(name: String, address: String?, model: AirPodsModelSpec) {
        if (_state.value.previewDemoMode) return
        _state.update {
            it.copy(
                connectionState = ConnectionState.CONNECTING,
                disconnectReason = DisconnectReason.NONE,
                deviceName = name.ifBlank { model.shortName },
                deviceAddress = address,
                model = model,
                modelNumber = null,
                modelEvidence = if (pairingModels.lookup(address) == model) ModelEvidence.PAIRING else ModelEvidence.DISPLAY,
            )
        }
        DiagnosticsLog.log("Pods", "Connecting: ${name.ifBlank { model.shortName }} (${model.name})")
        notifyObserver()
    }

    @Synchronized
    fun onConnected(
        name: String,
        address: String?,
        model: AirPodsModelSpec,
        confirmedData: Boolean = false,
        initialReadings: Collection<Pair<BatteryReading, Long>> = emptyList(),
        initialEar: EarDetectionState? = null,
        generation: Long = 0L,
    ) {
        if (confirmedData && (state.value.deviceAddress != address || state.value.previewDemoMode)) return
        val before = state.value
        if (!confirmedData) clearReadings()
        for ((reading, observed) in initialReadings) {
            batteries.record(reading, BatteryReadingMerger.Source.DIRECT, observed)
        }
        val now = elapsedMs()
        val left = batteries.reading(BatteryComponent.LEFT, now)
        val right = batteries.reading(BatteryComponent.RIGHT, now)
        val box = batteries.reading(BatteryComponent.CASE, now)
        standbyEvidence.reset()
        if (confirmedData) {
            standbyEvidence.battery(initialReadings.map { it.first }, now)
            if (initialEar?.position() == BudPosition.INSIDE) standbyEvidence.position(true, now)
        }
        resetListening()
        readGeneration = generation
        val previousMode = DeviceValueCache.lookup(AppSettings.stereoModesByAddress.value, address)
            ?.toByteOrNull()?.let(ListeningMode::fromCodeOrNull)
        val source = when {
            pairingModels.lookup(address) == model -> ModelEvidence.PAIRING
            before.deviceAddress == address && before.model == model && before.modelEvidence == ModelEvidence.ADVERTISEMENT ->
                ModelEvidence.ADVERTISEMENT
            else -> ModelEvidence.DISPLAY
        }
        _state.update {
            it.copy(
                connectionState = ConnectionState.CONNECTED,
                links = it.links.copy(
                    reading = false,
                    position = initialEar?.position() ?: BudPosition.UNKNOWN,
                ),
                listeningSync = ListeningSync(previousStereoMode = previousMode),
                controls = it.controls.withoutTracking().copy(ancWithOneBud = false),
                earDetection = initialEar ?: EarDetectionState(leftKnown = false, rightKnown = false),
                caseStandbyUntil = null,
                leftBattery = left,
                rightBattery = right,
                caseBattery = box,
                disconnectReason = DisconnectReason.NONE,
                aacpConnected = true,
                deviceName = name.ifBlank { model.shortName },
                deviceAddress = address,
                model = model,
                modelEvidence = source,
                modelNumber = null,
                previewDemoMode = false,
            ).let { connected ->
                if (confirmedData) connected.withLinkState(connected.links) else connected
            }
        }
        if (initialReadings.isNotEmpty()) refreshReadings()
        AppSettings.set(AppSettings.lastDeviceName, name)
        if (address != null) AppSettings.set(AppSettings.lastDeviceAddress, address)
        AppSettings.set(AppSettings.lastDeviceModel, model.id)
        if (confirmedData) syncMedia(before) else {
            autoEq.onAirPodsConnectionChanged(connected = true, eqModelKey = model.eqModelKey)
        }
        DiagnosticsLog.log("Pods", "Data connected: $address (${model.name})")
        notifyObserver()
    }

    @Synchronized
    internal fun cacheConfirmedModel(address: String?, modelNumber: String?, conflict: Boolean = false) {
        if (modelNumber.isNullOrBlank() && !conflict) return
        val matched = AirPodsModels.findByModelNumber(modelNumber)?.takeUnless { conflict }
        if (!address.isNullOrBlank()) {
            pairingModels.record(address, matched)
            // A silent probe can identify B while A is still the last published device.
            if (address.equals(AppSettings.lastDeviceAddress.value, ignoreCase = true)) {
                AppSettings.set(AppSettings.lastDeviceModel, matched?.id.orEmpty())
            }
            val key = AppSettings.deviceModelsByAddress
            AppSettings.set(key, if (matched == null) DeviceValueCache.remove(key.value, address)
                else DeviceModelCache.upsert(key.value, address, matched.id))
        }
    }

    @Synchronized
    fun onDeviceInfoReceived(info: AirPodsDeviceInfo, conflict: Boolean = false) {
        val before = state.value
        if (before.previewDemoMode || !before.aacpConnected) return
        val direct = AirPodsModels.findByModelNumber(info.modelNumber)
        val evidence = when {
            conflict || before.modelEvidence == ModelEvidence.CONFLICT ||
                conflictingReports(before.modelNumber, info.modelNumber) -> ModelEvidence.CONFLICT
            info.modelNumber.isBlank() -> before.modelEvidence
            direct != null -> ModelEvidence.DIRECT
            else -> ModelEvidence.UNRECOGNIZED
        }
        val matched = direct?.takeIf { evidence == ModelEvidence.DIRECT } ?: before.model
        _state.update {
            it.copy(
                deviceName = info.name.ifBlank { it.deviceName },
                model = matched,
                modelEvidence = evidence,
                modelNumber = if (evidence == ModelEvidence.CONFLICT) null else info.modelNumber.ifBlank { it.modelNumber },
                firmwareVersion = info.version1.ifBlank { it.firmwareVersion },
                version2 = info.version2.ifBlank { it.version2 },
                version3 = info.version3.ifBlank { it.version3 },
                hardwareRevision = info.hardwareRevision.ifBlank { it.hardwareRevision },
                serialNumber = info.serialNumber.ifBlank { it.serialNumber },
                leftSerialNumber = info.leftSerialNumber.ifBlank { it.leftSerialNumber },
                rightSerialNumber = info.rightSerialNumber.ifBlank { it.rightSerialNumber },
            ).let { updated ->
                if (updated.links.sessionId != 0L) updated.withLinkState(updated.links) else updated
            }
        }
        cacheConfirmedModel(before.deviceAddress, info.modelNumber, evidence == ModelEvidence.CONFLICT)
        syncMedia(before)
        DiagnosticsLog.log("Pods", "Info: ${info.modelNumber} fw=${info.version1} → ${matched.shortName}")
        notifyObserver()
    }

    @Synchronized
    fun onBleProximityUpdate(status: BleProximityStatus, discover: Boolean = false) {
        val current = state.value
        if (current.previewDemoMode || current.deviceAddress != null && !status.address.equals(current.deviceAddress, true)
        ) return
        val links = current.links
        val now = elapsedMs()
        val known = status.lidReliable && !status.delayed
        val worn = !status.delayed && (status.leftInEar || status.rightInEar)
        val dismiss = when {
            (known && status.lidOpen) || worn || links.position == BudPosition.OUTSIDE -> false
            status.closedWithBudsInside(links.position) && current.model.formFactor != AirPodsFormFactor.MAX -> true
            else -> links.caseDismissed
        }
        // The two earbuds can alternate reliable lid reports with battery-only reports.
        // Bridge that gap only for presentation, without changing service or audio intent.
        val discovered = !dismiss && (discover || links.discovered)
        openHintUntilMs = when {
            !discovered || worn || current.model.formFactor == AirPodsFormFactor.MAX -> null
            known && status.lidOpen -> status.sampleMs?.plus(LID_CLOSE_TIMEOUT_MS)?.takeIf { it > now }
            known -> null
            else -> openHintUntilMs?.takeIf { it > now }
        }
        if (worn || dismiss) standbyEvidence.reset() else if (known) standbyEvidence.cancelPair()
        _state.update { it.copy(
            caseStandbyUntil = if (known || worn) null else it.caseStandbyUntil,
            bleLidOpen = known && status.lidOpen,
            bleExactPrecision = status.exactPrecision,
            links = it.links.copy(
                lidKnown = known,
                caseDismissed = dismiss,
                reading = !dismiss && it.links.reading,
                discovered = discovered,
                caseOpenHint = openHintUntilMs != null,
            ),
        ) }
        if (current.caseAtRest != state.value.caseAtRest || links.discovered != discovered ||
            links.caseOpenHint != state.value.links.caseOpenHint
        ) notifyObserver()
        if (!current.aacpConnected && !links.discovered && !discovered) return
        if (!status.delayed && current.modelEvidence == ModelEvidence.DISPLAY &&
            current.deviceAddress.equals(status.address, ignoreCase = true)
        ) {
            advertisedModel(status.modelName)?.let { model ->
                _state.update { it.copy(model = model, modelEvidence = ModelEvidence.ADVERTISEMENT) }
            }
        }
        val source = if (status.exactPrecision) BatteryReadingMerger.Source.PRECISE else BatteryReadingMerger.Source.COARSE
        fun add(component: BatteryComponent, level: Int?, charging: Boolean) {
            if (level == null) return
            val state = if (charging) BatteryStatus.CHARGING else BatteryStatus.NOT_CHARGING
            batteries.record(BatteryReading(component, level, state), source, status.sampleMs ?: now)
        }
        add(BatteryComponent.LEFT, status.leftBattery, status.leftCharging)
        add(BatteryComponent.RIGHT, status.rightBattery, status.rightCharging)
        if (!status.caseFromCache) add(BatteryComponent.CASE, status.caseBattery, status.caseCharging)
        if (status.caseFromCache && status.caseBattery != null && status.sampleMs != null) {
            batteries.restoreCase(status.caseBattery, status.sampleMs)
        }
        refreshReadings()
    }

    @Synchronized
    fun onLidUnknown(address: String) {
        if (state.value.deviceAddress != address) return
        openHintUntilMs = null
        _state.update { it.copy(bleLidOpen = false, links = it.links.copy(lidKnown = false, caseOpenHint = false)) }
    }

    fun onHeadOrientation(sample: HeadOrientationSample) {
        _state.update {
            if (!it.aacpConnected || it.previewDemoMode) it else it.copy(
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
        val state = _state.value
        if (!state.aacpConnected || state.previewDemoMode || !state.controls.headGesturesEnabled) return
        _state.update { it.copy(controls = it.controls.copy(lastHeadGesture = gesture)) }
        DiagnosticsLog.log("Head", "Gesture detected: $gesture")
        onHeadGestureDetected?.invoke(gesture)
    }

    fun onStemPress(type: StemPressType, bud: StemPressBudType): Boolean {
        return when (type) {
            StemPressType.LONG_PRESS -> {
                DiagnosticsLog.log("Stem", "Long press on $bud → cycle listening mode")
                cycleListeningMode()
                true
            }
            else -> false
        }
    }

    @Synchronized
    fun onDisconnected(reason: DisconnectReason = DisconnectReason.NONE, keepCaseHistory: Boolean = false) {
        standbyEvidence.reset()
        openHintUntilMs = null
        if (keepCaseHistory && reason == DisconnectReason.NONE) {
            batteries.endDirect(disconnected = true)
        } else {
            clearReadings()
        }
        val caseHistory = batteries.reading(BatteryComponent.CASE, elapsedMs())
        resetListening()
        _state.update {
            if (reason == DisconnectReason.NO_PAIRED_DEVICE) {
                return@update it.withoutDevice().copy(disconnectReason = reason)
            }
            it.copy(
                connectionState = ConnectionState.DISCONNECTED,
                disconnectReason = reason,
                modelEvidence = it.afterReadEvidence(),
                modelNumber = null,
                links = BluetoothLinks(),
                listeningSync = ListeningSync(),
                caseStandbyUntil = null,
                bleLidOpen = false,
                bleExactPrecision = false,
                aacpConnected = false,
                earDetection = EarDetectionState(),
                leftBattery = BatteryReading(BatteryComponent.LEFT, 0, BatteryStatus.DISCONNECTED),
                rightBattery = BatteryReading(BatteryComponent.RIGHT, 0, BatteryStatus.DISCONNECTED),
                caseBattery = caseHistory,
                controls = it.controls.withoutTracking(),
            )
        }
        autoEq.onAirPodsConnectionChanged(connected = false, eqModelKey = null)
        if (caseHistory.isAvailable) refreshReadings()
        DiagnosticsLog.log("Pods", "Disconnected ($reason)")
        notifyObserver()
    }

    @Synchronized
    fun updateBatteries(readings: List<BatteryReading>, observedMs: Long = elapsedMs()) {
        standbyEvidence.battery(readings, observedMs)
        if (state.value.caseStandbyUntil != null && readings.any {
                (it.component == BatteryComponent.LEFT || it.component == BatteryComponent.RIGHT) && !it.isCharging
            }
        ) _state.update { it.copy(caseStandbyUntil = null) }
        readings.forEach { batteries.record(it, BatteryReadingMerger.Source.DIRECT, observedMs) }
        refreshReadings()
    }

    private fun EarDetectionState.position(previous: BudPosition = BudPosition.UNKNOWN) = when {
        leftKnown && !leftInCase || rightKnown && !rightInCase -> BudPosition.OUTSIDE
        leftKnown && rightKnown && leftInCase && rightInCase -> BudPosition.INSIDE
        else -> previous
    }

    @Synchronized
    fun updateEarDetection(ear: EarDetectionState) {
        val before = state.value
        if (before.previewDemoMode || !before.aacpConnected) return
        val position = ear.position(before.links.position)
        val now = elapsedMs()
        val inside = ear.position() == BudPosition.INSIDE && !ear.leftInEar && !ear.rightInEar
        val suggestStandby = standbyEvidence.position(inside, now) &&
            before.model.id == AirPodsModels.AirPodsPro3.id && !before.bleLidOpen && !before.caseAtRest
        _state.update { old ->
            val until = when {
                !inside -> null
                suggestStandby -> now + CaseStandbyEvidence.STANDBY_MS
                else -> old.caseStandbyUntil
            }
            old.copy(earDetection = ear, caseStandbyUntil = until).withLinkState(old.links.copy(position = position))
        }
        if (before.ancRestriction != state.value.ancRestriction) cancelRestrictedMode()
        if (suggestStandby) {
            DiagnosticsLog.log("Pods", "Temporary in-case standby from paired position reports")
            refreshReadings()
        }
        // A final removal can pause the current track before the media controller is reset.
        val wasPlayingTarget = before.mediaAvailable && position == BudPosition.INSIDE
        if ((state.value.mediaAvailable || wasPlayingTarget) && ear.leftKnown && ear.rightKnown) {
            onEarDetectionEvent?.invoke(ear)
        }
        syncMedia(before)
        if (position != before.links.position || before.caseAtRest != state.value.caseAtRest ||
            before.ancRestriction != state.value.ancRestriction
        ) notifyObserver()
    }

    fun updateCompatibilityState(rootless: Boolean, hiddenApi: Boolean) {
        _state.update {
            it.copy(
                rootlessSupported = rootless,
                hiddenApiExempted = hiddenApi,
            )
        }
    }

    fun selectedDemoModel(): AirPodsModelSpec =
        AirPodsModels.findById(AppSettings.previewDemoModelId.value) ?: AirPodsModels.AirPodsPro3

    private fun applyDemoPreviewModel(model: AirPodsModelSpec) {
        resetListening()
        val isMax = model.formFactor == AirPodsFormFactor.MAX
        _state.update {
            it.copy(
                connectionState = ConnectionState.CONNECTED,
                disconnectReason = DisconnectReason.NONE,
                aacpConnected = true,
                bleLidOpen = false,
                bleExactPrecision = true,
                deviceName = model.name,
                model = model,
                modelNumber = model.modelNumbers.first(),
                firmwareVersion = "7E93",
                hardwareRevision = "1.0.0",
                serialNumber = "H3Q9X2PAW",
                leftBattery = if (isMax) {
                    BatteryReading(BatteryComponent.HEADSET, 86, BatteryStatus.NOT_CHARGING)
                } else {
                    BatteryReading(BatteryComponent.LEFT, 92, BatteryStatus.NOT_CHARGING)
                },
                rightBattery = if (isMax) {
                    BatteryReading(BatteryComponent.RIGHT, 0, BatteryStatus.DISCONNECTED)
                } else {
                    BatteryReading(BatteryComponent.RIGHT, 89, BatteryStatus.NOT_CHARGING)
                },
                caseBattery = if (isMax) {
                    BatteryReading(BatteryComponent.CASE, 0, BatteryStatus.DISCONNECTED)
                } else {
                    BatteryReading(BatteryComponent.CASE, 68, BatteryStatus.OPTIMIZED_CHARGING)
                },
                earDetection = EarDetectionState(leftInEar = true, rightInEar = true),
                listeningMode = if (Capability.LISTENING_MODE in model.capabilities) ListeningMode.ANC else ListeningMode.OFF,
                conversationalAwareness = Capability.CONVERSATION_AWARENESS in model.capabilities,
                personalizedVolume = Capability.ADAPTIVE_VOLUME in model.capabilities,
                controls = it.controls.copy(
                    headTrackingEnabled = false,
                    headPitchDeg = 0f,
                    headYawDeg = 0f,
                    headRollDeg = 0f,
                    headCalibrated = false,
                    lastHeadGesture = null,
                    ppeWorkspaceProtection = false,
                    crownRotationReversed = false,
                ),
                links = it.links.copy(caseDismissed = false),
                caseStandbyUntil = null,
                listeningSync = ListeningSync(oneBudKnown = true, modeKnown = true),
                previewDemoMode = true,
            )
        }
        autoEq.onAirPodsConnectionChanged(connected = true, eqModelKey = model.eqModelKey)
        DiagnosticsLog.log("Demo", "Preview model → ${model.name} (eq=${model.eqModelKey})")
        notifyObserver()
    }

    /** Load a realistic preview state for testing UI without paired physical AirPods. */
    fun toggleDemoPreview(model: AirPodsModelSpec = selectedDemoModel()) {
        val next = !_state.value.previewDemoMode
        if (next) {
            AppSettings.set(AppSettings.previewDemoModelId, model.id)
            applyDemoPreviewModel(model)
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
            notifyObserver()
        }
    }

    fun selectDemoPreviewModel(model: AirPodsModelSpec) {
        AppSettings.set(AppSettings.previewDemoModelId, model.id)
        if (_state.value.previewDemoMode) {
            applyDemoPreviewModel(model)
        }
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

    fun activeEqCustomName(): String? {
        val eq = autoEq.state.value
        if (!eq.enabled || eq.bypassed) return null
        return if (!eq.activeProfile.isBuiltIn) eq.activeProfile.name.takeIf { it.isNotBlank() } else null
    }

    fun activeEqTag(): String? = activeEqCustomName() ?: activeEqCurve()?.simpleName

    private fun emitAacp(packet: ByteArray) {
        if (state.value.isConnected && !state.value.previewDemoMode) onSendAacpPacket?.invoke(packet)
    }

    private fun notifyObserver() {
        onStateUpdatedForNotification?.invoke(_state.value)
    }
}
