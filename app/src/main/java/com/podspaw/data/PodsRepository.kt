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
import com.podspaw.protocol.reverseSides
import com.podspaw.protocol.quirks.AirPodsPro3Quirks
import com.podspaw.protocol.quirks.Pro3CaseStandby
import com.podspaw.protocol.HardwareCustomEq
import com.podspaw.protocol.HeadGesture
import com.podspaw.protocol.HeadOrientationSample
import com.podspaw.protocol.LID_CLOSE_TIMEOUT_MS
import com.podspaw.protocol.ListeningMode
import com.podspaw.protocol.ModelEvidence
import com.podspaw.protocol.PairingModels
import com.podspaw.protocol.PacketWriteOutcome
import com.podspaw.protocol.acceptsReport
import com.podspaw.protocol.advertisedModel
import com.podspaw.protocol.forProduct
import com.podspaw.protocol.ReaderModels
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
import java.util.concurrent.atomic.AtomicBoolean

/** Silence, a late packet or just one charging bud cannot dismiss the case. */
internal fun BleProximityStatus.closedWithBudsInside(position: BudPosition): Boolean =
    lidReliable && !delayed && !lidOpen && !leftInEar && !rightInEar &&
        (position == BudPosition.INSIDE || position == BudPosition.UNKNOWN && leftCharging && rightCharging)

/**
 * Single source of truth for PodsPaw UI state.
 * Hardware settings and listening requests share one tracked writer for the active reader.
 */
object PodsRepository {
    val autoEq = AutoEqController(onPersist = { persistEqState() })

    private val _state = MutableStateFlow(PodsUiState())
    val state: StateFlow<PodsUiState> = _state.asStateFlow()

    // Synchronous transport for standalone callers without a live reader generation.
    internal var onSendAacpPacket: ((ByteArray) -> Unit)? = null
    internal var onSettingWrite: ((ByteArray, Long, (PacketWriteOutcome) -> Unit, () -> Boolean) -> Boolean)? = null
    @Volatile private var hardwareWrites = HardwareWrites()
    var onSetHeadTracking: ((Boolean) -> Unit)? = null
    var onCallPermissionsChanged: (() -> Unit)? = null
    var onMediaUnavailable: ((PodsUiState) -> Unit)? = null
    var onEarDetectionEvent: ((EarDetectionState) -> Unit)? = null
    var onDisconnectRequested: (() -> Unit)? = null
    var onRenameAlias: ((String) -> Unit)? = null
    var onStateUpdatedForNotification: ((PodsUiState) -> Unit)? = null
    var onPersistEqState: (() -> Unit)? = null

    internal var listeningScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var readGeneration = 0L
    @Volatile private var modeRequest: ListeningRequest<ListeningMode>? = null
    private var stereoReport = false
    private var singleOffReport = false
    @Volatile private var settingRequest: ListeningRequest<Boolean>? = null

    internal var expiryScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var batteryExpiry: Job? = null
    private var nextExpiry: Long? = null
    private var sleepAtArm = 0L
    internal var suspendedMs: () -> Long = {
        runCatching { android.os.SystemClock.elapsedRealtime() - android.os.SystemClock.uptimeMillis() }
            .getOrDefault(0L)
    }
    private var openHintUntilMs: Long? = null
    private var observedLidAt: Long? = null
    // Only a qualifying closure can renew this deadline. Lidless reports can
    // invalidate observedLidAt without erasing an earlier closure before link loss.
    private var closedSampleUntilMs: Long? = null
    private var batteries = BatteryReadingMerger()
    private val standbyEvidence = Pro3CaseStandby()
    // Access under the repository lock, for the lifetime of continuous bond monitoring only.
    private val pairingModels = PairingModels()
    private var readerModels = ReaderModels()

    internal var elapsedMs: () -> Long = {
        runCatching { android.os.SystemClock.elapsedRealtime() }.getOrElse { System.nanoTime() / 1_000_000 }
    }

    @Synchronized
    private fun clearReadings() {
        batteryExpiry?.cancel()
        batteryExpiry = null
        nextExpiry = null
        openHintUntilMs = null
        observedLidAt = null
        closedSampleUntilMs = null
        batteries = BatteryReadingMerger()
        standbyEvidence.reset()
    }

    /** Rebase the coroutine delay on elapsed time after Android has suspended the process. */
    fun refreshReadings() = refreshReadings(rebase = true)

    private fun canReuseExpiry(now: Long, deadline: Long?, slept: Long): Boolean {
        val armed = nextExpiry ?: return false
        // Coroutine delays count awake time. A radio event can precede activity resume.
        // Compare with the original arm, allowing rounding between the two clock reads.
        return deadline != null && now < armed && armed <= deadline && batteryExpiry?.isActive == true &&
            kotlin.math.abs(slept - sleepAtArm) <= 2L
    }

    @Synchronized
    private fun refreshReadings(rebase: Boolean, endingReader: ((PodsUiState) -> PodsUiState)? = null) {
        if (_state.value.previewDemoMode) return
        val now = elapsedMs()
        val unconfirmed = endingReader != null || !_state.value.aacpConnected
        val scanExpiry = if (unconfirmed) batteries.expireUnconfirmedScans(now) else null
        val left = batteries.reading(BatteryComponent.LEFT, now)
        val right = batteries.reading(BatteryComponent.RIGHT, now)
        val case = batteries.reading(BatteryComponent.CASE, now)
        val standbyUntil = _state.value.caseStandbyUntil?.takeIf { it > now }
        openHintUntilMs = openHintUntilMs?.takeIf { it > now }
        closedSampleUntilMs = closedSampleUntilMs?.takeIf { it > now }
        val idleCloseUntil = closedSampleUntilMs?.takeIf { _state.value.idleCaseAddress != null }
        // The scanner's handler can wake later than the UI after deep sleep. Expiring lid
        // evidence must neither manufacture a closure nor undo a previously confirmed one.
        val expiredLid = observedLidAt?.let { now - it !in 0 until LID_CLOSE_TIMEOUT_MS } == true
        if (expiredLid) observedLidAt = null
        val deadline = listOfNotNull(
            batteries.nextChange(now), standbyUntil, openHintUntilMs, scanExpiry, idleCloseUntil,
        ).minOrNull()
        // Keep an earlier alarm when repeated samples only move expiry later. It will recheck
        // the latest observations once. A newly earlier boundary must still preempt this alarm.
        val slept = if (deadline != null) suspendedMs() else 0L
        if (rebase || !canReuseExpiry(now, deadline, slept)) {
            batteryExpiry?.cancel()
            sleepAtArm = slept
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
                    refreshReadings(rebase = false)
                }
            }
        }
        val before = _state.value
        _state.update {
            val lid = when {
                expiredLid -> it.links.copy(lidKnown = false, caseOpenHint = false)
                it.links.caseOpenHint && openHintUntilMs == null -> it.links.copy(caseOpenHint = false)
                else -> it.links
            }
            // Android music can stay up indefinitely after data reads time out.
            val links = if (unconfirmed && scanExpiry == null && !lid.caseOpenHint && lid.discovered) {
                lid.copy(discovered = false)
            } else lid
            val refreshed = it.copy(
                links = links, bleLidOpen = !expiredLid && it.bleLidOpen, caseStandbyUntil = standbyUntil,
                idleCaseAddress = it.idleCaseAddress.takeIf { idleCloseUntil != null },
                leftBattery = left, rightBattery = right, caseBattery = case,
            )
            // A fallback scan must never appear on a reader that has already ended.
            endingReader?.invoke(refreshed) ?: refreshed
        }
        if (before.caseBattery != case && DiagnosticsLog.isEnabled) {
            DiagnosticsLog.log("Battery", "case=${case.percentage} history=${case.historical} nextMs=${deadline?.minus(now)}")
        }
        if (endingReader == null && before != _state.value) notifyObserver()
    }
    private fun resetCommands() {
        hardwareWrites.retire().forEach { finishSetting(it, retiring = true) }
        hardwareWrites = HardwareWrites()
        readerModels = ReaderModels()
        readGeneration = 0L
        stereoReport = false
        singleOffReport = false
        modeRequest?.cancel()
        settingRequest?.cancel()
        modeRequest = null
        settingRequest = null
    }

    private fun writeListening(
        packet: ByteArray,
        valid: () -> Boolean,
        failed: () -> Unit,
        onWritten: (() -> Unit)? = null,
        flushed: (() -> Unit)? = null,
    ) {
        val write = onSettingWrite
        if (write == null) {
            if (readGeneration == 0L && valid() && onSendAacpPacket?.invoke(packet) != null) {
                flushed?.invoke()
                onWritten?.invoke()
            } else failed()
            return
        }
        // The worker checks eligibility after earlier packets have finished. Never block the
        // sender waiting for a repository callback that could still be on the dispatcher.
        val accepted = write(packet, readGeneration, { outcome ->
            when (outcome) {
                PacketWriteOutcome.WRITTEN -> {
                    flushed?.invoke()
                    if (onWritten != null) listeningScope.launch { onWritten() }
                }
                PacketWriteOutcome.NOT_SENT -> listeningScope.launch { failed() }
                // An uncertain final packet can still receive a device reply. Keep its
                // original deadline. A prerequisite must complete or Off cannot be sent.
                PacketWriteOutcome.UNCERTAIN -> if (flushed != null) listeningScope.launch { failed() }
            }
        }, valid)
        if (!accepted) failed()
    }

    @Synchronized
    fun setListeningMode(mode: ListeningMode, fromRemote: Boolean = false) {
        val current = state.value
        if (fromRemote) {
            if (!current.aacpConnected || current.previewDemoMode) return
            DiagnosticsLog.log("Listening", "Reported $mode pending=${current.listeningSync.pendingMode}")
            stereoReport = current.wearingBoth || current.isConfirmedMax
            // Check wear at receipt. A stereo reply can settle after the listener removes a bud.
            singleOffReport = mode == ListeningMode.OFF && current.singleListener
            val request = modeRequest
            if (request != null) {
                request.report(mode)
            } else if (!current.listeningSync.modeKnown || current.previewDemoMode) {
                publishMode(mode, null)
            } else if (mode != current.listeningMode || current.listeningSync.modeIssue != null ||
                singleOffReport && !current.listeningSync.singleEarOffReported
            ) {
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
        val packet = AacpPacketCodec.encodeListeningMode(mode)
        if (mode == ListeningMode.OFF) {
            // Overflow can evict just the prerequisite. Its failure handler may run too late
            // to cancel the second packet, so require positive local completion in the FIFO.
            val allowed = AtomicBoolean(false)
            writeListening(AacpPacketCodec.encodeAllowOffOption(true), valid, failed) { allowed.set(true) }
            if (modeRequest === request) writeListening(packet, { allowed.get() && valid() }, failed)
        } else {
            writeListening(packet, valid, failed)
        }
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
                    singleEarOffReported = if (report == null) sync.singleEarOffReported
                        else report == ListeningMode.OFF && singleOffReport && it.singleListener,
                ),
            )
        }
        if (report != null && issue == null) rememberStereoMode(state.value, report)
        DiagnosticsLog.log("Listening", "Settled mode=$report issue=$issue")
        notifyObserver()
    }

    private fun rememberStereoMode(current: PodsUiState, mode: ListeningMode) {
        if (!stereoReport || !current.aacpConnected || current.previewDemoMode ||
            !current.wearingBoth && !current.isConfirmedMax ||
            !current.modelSupportsMode(mode)
        ) return
        val address = current.deviceAddress ?: return
        val key = AppSettings.stereoModesByAddress
        if (current.listeningSync.previousStereoMode == mode) return
        AppSettings.set(key, DeviceValueCache.upsert(key.value, address, mode.code.toString()))
        _state.update { it.copy(listeningSync = it.listeningSync.copy(previousStereoMode = mode)) }
    }

    /** Invalidate the request object itself so a later recovery cannot revive a queued write. */
    private fun revalidateCommands(before: PodsUiState) {
        val current = state.value
        if (!current.sameSingleListener(before)) singleOffReport = false
        val sessionChanged = before.links.sessionId != current.links.sessionId
        if (sessionChanged || before.isConnected && !current.isConnected) {
            // The same reader can keep receiving data. Retire only work that hasn't reached the
            // stream, and let any in-flight write settle against the original device.
            hardwareWrites.retire().forEach { finishSetting(it, retiring = true) }
        }
        val setting = settingRequest
        if (setting != null && (sessionChanged || !current.isConnected || !current.supportsOneBudSetting)) {
            publishOneBud(setting.lastReport, null)
        }
        cancelRestrictedMode(sessionChanged)
    }

    private fun cancelRestrictedMode(sessionChanged: Boolean = false) {
        val request = modeRequest ?: return
        val target = request.target ?: return // Unsolicited device reports still settle normally.
        if (sessionChanged || !state.value.canRequestMode(target)) {
            DiagnosticsLog.log("Listening", "Cancelled ineligible mode $target")
            publishMode(request.lastReport, null)
        }
    }

    private fun requestOneBud(enabled: Boolean) {
        settingRequest?.cancel()
        val request = ListeningRequest(enabled, listeningScope, ::settleOneBud)
        settingRequest = request
        _state.update {
            it.copy(listeningSync = it.listeningSync.copy(pendingOneBud = enabled, oneBudIssue = null))
                .withCurrentListeningFeedback(it)
        }
        cancelRestrictedMode()
        DiagnosticsLog.log("Listening", "Request single-bud setting=$enabled")
        writeListening(
            AacpPacketCodec.encodeOneBudAnc(enabled),
            { settingRequest === request && state.value.isConnected && state.value.supportsOneBudSetting },
            { failOneBud(request) },
            onWritten = { writtenOneBud(request, enabled) },
        )
        notifyObserver()
    }

    @Synchronized
    private fun writtenOneBud(request: ListeningRequest<Boolean>, enabled: Boolean) {
        // A report may have beaten the writer callback. Let the normal burst settle in that case.
        if (settingRequest !== request || request.lastReport != null) return
        DiagnosticsLog.log("Listening", "Single-bud setting written=$enabled")
        publishOneBud(null, null, written = enabled)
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
        if (settingRequest !== request) return
        // Only a definite no-send reaches here. Keep prior evidence unless a newer reply won.
        val current = state.value
        val prior = current.controls.ancWithOneBud
        val known = request.lastReport ?: prior.takeIf { current.listeningSync.oneBudKnown }
        val written = prior.takeIf { known == null && current.listeningSync.oneBudWritten }
        publishOneBud(known, ListeningIssue.FAILED, written)
    }

    private fun publishOneBud(enabled: Boolean?, issue: ListeningIssue?, written: Boolean? = null) {
        settingRequest?.cancel()
        settingRequest = null
        _state.update {
            it.copy(
                controls = it.controls.copy(ancWithOneBud = enabled ?: written ?: it.controls.ancWithOneBud),
                listeningSync = it.listeningSync.copy(
                    oneBudKnown = enabled != null, oneBudWritten = written != null,
                    pendingOneBud = null, oneBudIssue = issue,
                ),
            ).withCurrentListeningFeedback(it)
        }
        cancelRestrictedMode()
        notifyObserver()
    }

    @Synchronized
    fun cycleListeningMode() {
        val next = state.value.nextListeningMode() ?: return
        setListeningMode(next)
    }

    @Synchronized
    private fun <T> editSetting(field: HardwareSetting<T>, value: T, fromRemote: Boolean) {
        val before = state.value
        if (fromRemote) {
            if (before.previewDemoMode || !before.aacpConnected) return
            val received = field.edit(before, value)
            if (field === HardwareSettings.allowOff) rememberAllowOff(received)
            val display = hardwareWrites.reported(field, received)
            _state.update { field.restore(display, it) }
            if (field === HardwareSettings.allowOff) cancelRestrictedMode()
            return
        } else if (!before.isConnected || !field.supportedBy(before)) return
        _state.update { field.edit(it, value) }
        if (!before.previewDemoMode) writeSetting(field, before, state.value)
    }

    private fun writeSetting(field: HardwareSetting<*>, before: PodsUiState, edited: PodsUiState) {
        val owner = hardwareWrites
        val request = owner.begin(field, before, edited)
        val valid = {
            val current = state.value
            owner === hardwareWrites && current.isConnected && current.aacpConnected && !current.previewDemoMode &&
                current.deviceAddress == before.deviceAddress && current.controlSession == before.controlSession &&
                field.supportedBy(current) && (field !== HardwareSettings.cycle ||
                    current.validCycleEdit(edited.controls.listeningCycleMask) == edited.controls.listeningCycleMask)
        }
        val send = onSettingWrite
        val accepted = when {
            !valid() -> false
            send != null -> send(field.packet(edited), readGeneration, { result ->
                request.outcome = result
                listeningScope.launch { finishSetting(request) }
            }) {
                // Serialize the last eligibility check with retirement, never the actual I/O.
                synchronized(this@PodsRepository) {
                    if (!valid() || request.outcome != null) false
                    else {
                        request.started = true
                        true
                    }
                }
            }
            readGeneration == 0L && onSendAacpPacket?.invoke(field.packet(edited)) != null -> {
                request.outcome = PacketWriteOutcome.WRITTEN
                finishSetting(request)
                true
            }
            else -> false
        }
        if (!accepted) {
            request.outcome = PacketWriteOutcome.NOT_SENT
            finishSetting(request)
        }
    }

    @Synchronized
    private fun finishSetting(edit: HardwareWrites.Edit, retiring: Boolean = false) {
        val resolution = hardwareWrites.resolve(edit) ?: return
        val field = edit.field
        val current = state.value
        if (current.previewDemoMode || current.deviceAddress != edit.desired.deviceAddress ||
            field.changed(current, edit.desired)
        ) return
        if (edit.outcome == PacketWriteOutcome.NOT_SENT) {
            _state.update { field.restore(resolution.state, it) }
            if (!retiring && field === HardwareSettings.allowOff) cancelRestrictedMode()
        }
        if (DiagnosticsLog.isEnabled) {
            val name = field.id?.name ?: if (field === HardwareSettings.name) "RENAME" else "EQ"
            DiagnosticsLog.log("AACP", "session=$readGeneration local $name ${edit.outcome}")
        }
        if (!resolution.flushed) return
        if (field === HardwareSettings.allowOff) {
            rememberAllowOff(resolution.state)
            AppSettings.set(AppSettings.allowOffListeningMode, resolution.state.controls.allowOffListeningMode)
        }
        if (field === HardwareSettings.name) {
            rememberDeviceName(current.deviceAddress, resolution.state.deviceName)
            if (!retiring && current.isConnected && current.controlSession == edit.desired.controlSession) {
                onRenameAlias?.invoke(resolution.state.deviceName)
            }
            notifyObserver()
        }
    }

    fun setAdaptiveStrength(strength: Int, fromRemote: Boolean = false) =
        editSetting(HardwareSettings.strength, strength.coerceIn(0, 100), fromRemote)

    fun setConversationalAwareness(enabled: Boolean, fromRemote: Boolean = false) =
        editSetting(HardwareSettings.conversation, enabled, fromRemote)

    fun setPersonalizedVolume(enabled: Boolean, fromRemote: Boolean = false) =
        editSetting(HardwareSettings.personalized, enabled, fromRemote)

    fun setPpeWorkspaceProtection(enabled: Boolean, fromRemote: Boolean = false) =
        editSetting(HardwareSettings.ppe, enabled, fromRemote)

    fun updateHardwareEq(eq: HardwareCustomEq, fromRemote: Boolean = false) =
        editSetting(HardwareSettings.equalizer, eq, fromRemote)

    @Synchronized
    fun setChimeVolume(level: Int) =
        editSetting(HardwareSettings.chime, level.coerceIn(HardwareSettings.chimeMinimum(state.value), 100), false)

    /** Check and apply under the same lock used to replace a reader. */
    @Synchronized
    internal fun editIfCurrent(target: ControlTarget?, edit: () -> Unit): Boolean {
        if (target == null || state.value.controlTarget != target) return false
        edit()
        return true
    }

    @Synchronized
    fun updateControls(transform: (ControlsConfig) -> ControlsConfig) {
        if (!_state.value.isConnected) return
        val original = state.value
        val before = original.controls
        var after = transform(before)
        if (after.chimeVolume != before.chimeVolume) {
            after = after.copy(chimeVolume = after.chimeVolume.coerceIn(HardwareSettings.chimeMinimum(original), 100))
        }
        if (!original.supportsOneBudSetting) after = after.copy(ancWithOneBud = before.ancWithOneBud)
        if (Capability.HEAD_GESTURES !in original.model.capabilities) {
            after = after.copy(headTrackingEnabled = false, headGesturesEnabled = before.headGesturesEnabled)
        }
        var allowed = original.copy(controls = after)
        for (field in HardwareSettings.controls) {
            if (field.changed(original, allowed) && !field.supportedBy(original)) allowed = field.restore(original, allowed)
        }
        after = allowed.controls

        // Normalize local edits only. Never rewrite a raw device report or count an unavailable mode.
        if (after.listeningCycleMask != before.listeningCycleMask) {
            val mask = allowed.validCycleEdit(after.listeningCycleMask) ?: before.listeningCycleMask
            after = after.copy(listeningCycleMask = mask)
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
        if (after.allowOffListeningMode != before.allowOffListeningMode) cancelRestrictedMode()
        if (original.previewDemoMode) return

        val edited = original.copy(controls = after)
        for (field in HardwareSettings.controls) {
            if (!field.changed(original, edited)) continue
            writeSetting(field, original, edited)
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
    @Synchronized
    fun applyRemoteControlCommand(id: ControlCommandId, value: ByteArray) {
        if (!state.value.aacpConnected || state.value.previewDemoMode) return
        if (!id.acceptsReport(value)) {
            if (id == ControlCommandId.ONE_BUD_ANC_MODE) receiveOneBud(-1)
            return
        }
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
            ControlCommandId.ALLOW_OFF_OPTION -> editSetting(HardwareSettings.allowOff, enabled, true)
            ControlCommandId.ONE_BUD_ANC_MODE -> receiveOneBud(uFirst)
            ControlCommandId.VOLUME_SWIPE_MODE -> editSetting(HardwareSettings.swipe, enabled, true)
            ControlCommandId.VOLUME_SWIPE_INTERVAL -> editSetting(HardwareSettings.swipeSpeed, uFirst - 1, true)
            ControlCommandId.DOUBLE_CLICK_INTERVAL -> editSetting(HardwareSettings.press, uFirst, true)
            ControlCommandId.CLICK_HOLD_INTERVAL -> editSetting(HardwareSettings.hold, uFirst, true)
            ControlCommandId.CHIME_VOLUME -> {
                if (com.podspaw.BuildConfig.DEBUG) DiagnosticsLog.log("Settings", "Tone report=$uFirst")
                editSetting(HardwareSettings.chime, uFirst, true)
            }
            ControlCommandId.MIC_MODE -> editSetting(HardwareSettings.mic, uFirst, true)
            ControlCommandId.LISTENING_MODE_CONFIGS -> editSetting(HardwareSettings.cycle, uFirst and 0x0F, true)
            ControlCommandId.SLEEP_DETECTION_CONFIG -> editSetting(HardwareSettings.sleep, enabled, true)
            ControlCommandId.DYNAMIC_END_OF_CHARGE -> editSetting(HardwareSettings.optimized, enabled, true)
            ControlCommandId.EAR_DETECTION_CONFIG -> editSetting(HardwareSettings.earDetection, enabled, true)
            ControlCommandId.AUTOMATIC_CONNECTION_CONFIG -> editSetting(HardwareSettings.automaticConnection, enabled, true)
            ControlCommandId.CROWN_ROTATION_DIRECTION -> editSetting(HardwareSettings.crown, enabled, true)
            ControlCommandId.CALL_MANAGEMENT_CONFIG ->
                editSetting(HardwareSettings.calls, if (value[1] == 0x02.toByte()) 1 else 0, true)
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

    @Synchronized
    fun renameDevice(newName: String): Boolean {
        if (!state.value.isConnected) return false
        val trimmed = AacpPacketCodec.deviceName(newName)
        if (trimmed.isEmpty()) return false
        if (state.value.deviceName == trimmed) return true
        editSetting(HardwareSettings.name, trimmed, false)
        return state.value.deviceName == trimmed
    }

    fun requestDisconnect() {
        if (state.value.previewDemoMode) {
            toggleDemoPreview()
            return
        }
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
        val before = state.value
        pairingModels.clear()
        standbyEvidence.reset()
        _state.update { old ->
            if (!old.modelEvidence.allowsTiming) old
            else old.copy(modelEvidence = ModelEvidence.DISPLAY, caseStandbyUntil = null)
        }
        if (!before.previewDemoMode) syncMedia(before)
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

    private fun rememberAllowOff(source: PodsUiState) {
        val address = source.deviceAddress ?: return
        val key = AppSettings.allowOffByAddress
        val value = source.controls.allowOffListeningMode.toString()
        if (DeviceValueCache.lookup(key.value, address) != value) {
            AppSettings.set(key, DeviceValueCache.upsert(key.value, address, value))
        }
    }

    private fun PodsUiState.withoutDevice(nextAddress: String? = null) = PodsUiState(
        phoneBatteryLevel = phoneBatteryLevel, phoneBatteryCharging = phoneBatteryCharging,
        rootlessSupported = rootlessSupported, hiddenApiExempted = hiddenApiExempted,
        controls = ControlsConfig(
            headGesturesEnabled = controls.headGesturesEnabled,
            allowOffListeningMode = DeviceValueCache.lookup(AppSettings.allowOffByAddress.value, nextAddress)
                ?.toBooleanStrictOrNull() ?: AppSettings.allowOffListeningMode.default,
        ),
    )

    /** Forget only this pairing. A disconnect or a missing scan is insufficient evidence. */
    @Synchronized
    internal fun forgetDevice(address: String) {
        if (address.isBlank()) return
        if (state.value.idleCaseAddress.equals(address, ignoreCase = true)) {
            closedSampleUntilMs = null
            refreshReadings()
        }
        pairingModels.record(address, null)
        for (key in listOf(AppSettings.deviceModelsByAddress, AppSettings.stereoModesByAddress,
            AppSettings.allowOffByAddress, AppSettings.deviceNamesByAddress)) {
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

    /** A successful passive check clears obsolete setup instructions, never a real read failure. */
    @Synchronized
    internal fun onPairedDeviceAvailable() {
        val current = state.value
        if (current.previewDemoMode || current.aacpConnected) return
        when (current.disconnectReason) {
            DisconnectReason.MISSING_PERMISSION, DisconnectReason.BLUETOOTH_OFF, DisconnectReason.NO_PAIRED_DEVICE -> {
                _state.update { it.copy(disconnectReason = DisconnectReason.NONE) }
                notifyObserver()
            }
            else -> Unit
        }
    }

    // Local Android aliases can lag a rename made from another phone. Use these names only
    // for presentation, never to establish product identity or initiate a rename.
    private fun displayName(address: String?, paired: String?, model: AirPodsModelSpec): String {
        val encoded = DeviceValueCache.lookup(AppSettings.deviceNamesByAddress.value, address)
        val saved = encoded?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() }
        return saved?.takeIf { it.isNotBlank() } ?: paired?.takeIf { it.isNotBlank() } ?: model.shortName
    }

    private fun rememberDeviceName(address: String?, name: String) {
        if (address.isNullOrBlank() || name.isBlank()) return
        val key = AppSettings.deviceNamesByAddress
        val encoded = java.net.URLEncoder.encode(name, "UTF-8")
        if (DeviceValueCache.lookup(key.value, address) != encoded) {
            AppSettings.set(key, DeviceValueCache.upsert(key.value, address, encoded))
        }
        if (address.equals(AppSettings.lastDeviceAddress.value, ignoreCase = true)) {
            AppSettings.set(AppSettings.lastDeviceName, name)
        }
    }

    @Synchronized
    fun selectTarget(address: String, name: String?) {
        val previous = state.value
        if (previous.previewDemoMode || previous.deviceAddress == address) return
        val until = closedSampleUntilMs?.takeIf { previous.idleCaseAddress == address && it > elapsedMs() }
        resetCommands()
        clearReadings()
        closedSampleUntilMs = until
        val model = resolveInitialModel(address, name)
        _state.update {
            it.withoutDevice(address).copy(
                deviceAddress = address, deviceName = displayName(address, name, model), model = model,
                idleCaseAddress = address.takeIf { until != null },
                modelEvidence = if (pairingModels.lookup(address) != null) ModelEvidence.PAIRING else ModelEvidence.DISPLAY,
            )
        }
        if (until != null) refreshReadings()
        autoEq.onAirPodsConnectionChanged(false, null)
    }

    /** Revoke taps and drags without interrupting the data reader, call stream or final ear pause. */
    private fun PodsUiState.updateControlAccess(next: BluetoothLinks): PodsUiState {
        val updated = withLinkState(next)
        val id = when {
            next.sessionId != links.sessionId -> null
            links.sessionId != 0L && isConnected && !updated.isConnected -> System.nanoTime()
            else -> links.controlId
        }
        return if (id == updated.links.controlId) updated else updated.copy(links = updated.links.copy(controlId = id))
    }

    @Synchronized
    fun updateLinks(transform: (BluetoothLinks) -> BluetoothLinks) {
        val before = state.value
        if (before.previewDemoMode) return
        _state.update { old -> old.updateControlAccess(transform(old.links)).withCurrentListeningFeedback(old) }
        if (before != state.value) {
            revalidateCommands(before)
            syncMedia(before)
            notifyObserver()
        }
    }

    private fun syncMedia(before: PodsUiState) {
        val now = state.value
        val pairChanged = now.changedEqPair(before)
        if (!pairChanged && before.mediaAvailable == now.mediaAvailable && before.model == now.model &&
            before.automaticEqKey == now.automaticEqKey && before.modelEvidence == now.modelEvidence
        ) return
        autoEq.onAirPodsConnectionChanged(
            now.mediaAvailable, now.automaticEqKey, deviceId = now.model.id, pairChanged = pairChanged,
        )
        autoEq.onAudioRouteChanged(now.mediaAvailable)
        if (before.mediaAvailable && !now.mediaAvailable) onMediaUnavailable?.invoke(before)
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
        resetCommands()
        batteries.endDirect()
        refreshReadings(rebase = true) { old ->
            old.copy(
                aacpConnected = false,
                modelEvidence = old.afterReadEvidence(),
                modelNumber = null,
                listeningSync = ListeningSync(),
                connectionState = ConnectionState.DISCONNECTED,
                // The Bluetooth profiles may remain up. An old slider, notification or widget
                // action must not regain control after the data channel alone reconnects.
                links = old.links.copy(
                    reading = false, position = BudPosition.UNKNOWN, controlId = null,
                    sessionId = if (old.aacpConnected && old.links.sessionId != 0L) System.nanoTime() else old.links.sessionId,
                ),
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
        val before = state.value
        if (before.previewDemoMode) return
        _state.update {
            it.copy(
                connectionState = ConnectionState.CONNECTING,
                disconnectReason = DisconnectReason.NONE,
                deviceName = displayName(address, name, model),
                deviceAddress = address,
                model = model,
                modelNumber = null,
                modelEvidence = if (pairingModels.lookup(address) == model) ModelEvidence.PAIRING else ModelEvidence.DISPLAY,
            )
        }
        syncMedia(before)
        DiagnosticsLog.log("Pods", "Connecting: $address (${model.name})")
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
        initialEarAt: Long? = null,
        initialBatteryFrame: Collection<Pair<BatteryReading, Long>> = initialReadings,
    ) {
        if (state.value.previewDemoMode || confirmedData && state.value.deviceAddress != address) return
        val before = state.value
        if (!confirmedData) clearReadings()
        for ((reading, observed) in initialReadings) {
            batteries.record(reading, BatteryReadingMerger.Source.DIRECT, observed)
        }
        val now = elapsedMs()
        if (!before.aacpConnected) batteries.expireUnconfirmedScans(now)
        val left = batteries.reading(BatteryComponent.LEFT, now)
        val right = batteries.reading(BatteryComponent.RIGHT, now)
        val box = batteries.reading(BatteryComponent.CASE, now)
        standbyEvidence.reset()
        if (confirmedData) {
            standbyEvidence.restore(
                initialBatteryFrame, initialEarAt?.takeIf { initialEar?.position() == BudPosition.INSIDE }, now,
            )
        }
        resetCommands()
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
                idleCaseAddress = it.idleCaseAddress.takeIf { confirmedData && closedSampleUntilMs != null },
                leftBattery = left,
                rightBattery = right,
                caseBattery = box,
                disconnectReason = DisconnectReason.NONE,
                aacpConnected = true,
                deviceName = displayName(address, name, model),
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
        AppSettings.set(AppSettings.lastDeviceName, state.value.deviceName)
        if (address != null) AppSettings.set(AppSettings.lastDeviceAddress, address)
        AppSettings.set(AppSettings.lastDeviceModel, model.id)
        if (confirmedData) syncMedia(before) else {
            val now = state.value
            autoEq.onAirPodsConnectionChanged(
                true, now.automaticEqKey, deviceId = model.id, pairChanged = now.changedEqPair(before),
            )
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

    /** Transfer the history together with the latest silent report, even if that one was unknown. */
    @Synchronized
    internal fun publishStashedDeviceInfo(info: AirPodsDeviceInfo, observations: ReaderModels) {
        if (state.value.previewDemoMode || !state.value.aacpConnected) return
        readerModels = observations
        onDeviceInfoReceived(info)
    }

    @Synchronized
    fun onDeviceInfoReceived(info: AirPodsDeviceInfo, conflict: Boolean = false) {
        val before = state.value
        if (before.previewDemoMode || !before.aacpConnected) return
        val reportedName = info.name.filterNot { it.isISOControl() }.trim()
        val displayName = if (reportedName.isNotEmpty()) {
            rememberDeviceName(before.deviceAddress, reportedName)
            hardwareWrites.reported(HardwareSettings.name, before.copy(deviceName = reportedName)).deviceName
        } else before.deviceName
        val direct = readerModels.observe(info.modelNumber)
        val evidence = when {
            conflict || readerModels.conflict || before.modelEvidence == ModelEvidence.CONFLICT -> ModelEvidence.CONFLICT
            info.modelNumber.isBlank() -> before.modelEvidence
            direct != null -> ModelEvidence.DIRECT
            else -> ModelEvidence.UNRECOGNIZED
        }
        val matched = direct?.takeIf { evidence == ModelEvidence.DIRECT } ?: before.model
        val allowStandby = evidence.allowsTiming && AirPodsPro3Quirks.appliesTo(matched.id)
        if (!allowStandby) standbyEvidence.reset()
        _state.update {
            it.copy(
                deviceName = displayName,
                caseStandbyUntil = it.caseStandbyUntil.takeIf { allowStandby },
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
                if (updated.links.sessionId != 0L) updated.updateControlAccess(updated.links) else updated
            }.withCurrentListeningFeedback(it)
        }
        revalidateCommands(before)
        cacheConfirmedModel(before.deviceAddress, info.modelNumber, evidence == ModelEvidence.CONFLICT)
        syncMedia(before)
        DiagnosticsLog.log("Pods", "Info: model=${matched.id} evidence=$evidence")
        notifyObserver()
    }

    /** A closed idle case can veto a tap. It cannot select a device, refresh battery
     * history, imply a data connection or consume the next opening. */
    @Synchronized
    internal fun onIdleCaseClosed(scan: BleProximityStatus) {
        val current = state.value
        val sample = scan.sampleMs ?: return
        val now = elapsedMs()
        if (current.previewDemoMode || current.aacpConnected || current.isConfirmedMax ||
            current.deviceAddress != null && current.deviceAddress != scan.address ||
            scan.address.isBlank() || sample <= 0L || now - sample !in 0 until LID_CLOSE_TIMEOUT_MS ||
            !scan.closedWithBudsInside(BudPosition.UNKNOWN)
        ) return
        val until = sample + LID_CLOSE_TIMEOUT_MS
        val same = current.idleCaseAddress == scan.address
        closedSampleUntilMs = if (same) maxOf(until, closedSampleUntilMs ?: 0L) else until
        // The earlier alarm will recheck the latest deadline. Repeated closed frames
        // need no new timer, state emission or Android surface update.
        if (same && canReuseExpiry(now, closedSampleUntilMs, suspendedMs())) return
        _state.update { it.copy(idleCaseAddress = scan.address) }
        refreshReadings(rebase = false)
        if (!same) notifyObserver()
    }

    @Synchronized
    fun onBleProximityUpdate(scan: BleProximityStatus, discover: Boolean = false) {
        val current = state.value
        if (current.previewDemoMode || current.deviceAddress != null && !scan.address.equals(current.deviceAddress, true)
        ) return
        val product = current.timingModel ?: advertisedModel(scan.modelName)
        val headset = product?.formFactor == AirPodsFormFactor.MAX
        val status = scan.forProduct(product)
        val links = current.links
        val now = elapsedMs()
        val known = status.lidReliable && !status.delayed && !current.isConfirmedMax
        observedLidAt = status.sampleMs?.takeIf { known }
        // Single-side flags can disagree with charging side on a worn pair. Both charging
        // leaves no plausible worn side. That contradiction can neither dismiss nor reopen
        // a case by itself. A reliable open and a direct removal still take precedence.
        val possibleWear = !status.delayed && (status.leftInEar || status.rightInEar) &&
            !(status.leftCharging && status.rightCharging)
        val reopened = (known && status.lidOpen) || possibleWear || links.position == BudPosition.OUTSIDE
        val closed = !current.isConfirmedMax && status.closedWithBudsInside(links.position)
        val dismiss = !reopened && (closed || links.caseDismissed)
        // The two earbuds can alternate reliable lid reports with battery-only reports.
        // Bridge that gap only for presentation, without changing service or audio intent.
        val discovered = !dismiss && (discover || links.discovered)
        openHintUntilMs = when {
            !discovered || possibleWear || headset -> null
            known && status.lidOpen -> status.sampleMs?.plus(LID_CLOSE_TIMEOUT_MS)?.takeIf { it > now }
            known -> null
            else -> openHintUntilMs?.takeIf { it > now }
        }
        if (possibleWear || dismiss) standbyEvidence.reset() else if (known) standbyEvidence.cancelPair()
        closedSampleUntilMs = when {
            reopened -> null
            closed -> status.sampleMs?.plus(LID_CLOSE_TIMEOUT_MS)
            else -> closedSampleUntilMs
        }
        _state.update { it.copy(
            idleCaseAddress = it.idleCaseAddress.takeUnless { reopened || dismiss },
            caseStandbyUntil = if (known || possibleWear) null else it.caseStandbyUntil,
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
            product?.let { model ->
                _state.update {
                    it.copy(model = model, modelEvidence = ModelEvidence.ADVERTISEMENT).withCurrentListeningFeedback(it)
                }
                // A reader can publish before the first matched scan. Apply generic capability
                // and EQ changes now, while keeping timing and exclusive commands unconfirmed.
                if (current.model != model) revalidateCommands(current)
                syncMedia(current)
                notifyObserver()
            }
        }
        val source = if (status.exactPrecision) BatteryReadingMerger.Source.PRECISE else BatteryReadingMerger.Source.COARSE
        fun add(component: BatteryComponent, level: Int?, charging: Boolean) {
            if (level == null) return
            val state = if (charging) BatteryStatus.CHARGING else BatteryStatus.NOT_CHARGING
            batteries.record(
                BatteryReading(component, level, state), source, status.sampleMs ?: now,
                fromDockedBud = component == BatteryComponent.CASE && known,
            )
        }
        // Keep a matched headset reading labelled through reader teardown. The shared
        // left slot is storage only and cannot authorize a Max route or crown command.
        val identifiedHeadset = headset && (current.isConfirmedMax || state.value.let {
            it.modelEvidence == ModelEvidence.ADVERTISEMENT && it.model.formFactor == AirPodsFormFactor.MAX
        })
        add(if (identifiedHeadset) BatteryComponent.HEADSET else BatteryComponent.LEFT,
            status.leftBattery, status.leftCharging)
        add(BatteryComponent.RIGHT, status.rightBattery, status.rightCharging)
        if (!status.caseFromCache) add(BatteryComponent.CASE, status.caseBattery, status.caseCharging)
        if (status.caseFromCache && status.caseBattery != null && status.sampleMs != null) {
            batteries.restoreCase(status.caseBattery, status.sampleMs)
        }
        refreshReadings(rebase = false)
    }

    /** The UI can bridge lidless packets, but a background publication requires a live observation. */
    @Synchronized
    internal fun hasFreshOpen(address: String): Boolean {
        val current = state.value
        val at = observedLidAt ?: return false
        return current.deviceAddress == address && current.links.lidKnown && current.bleLidOpen &&
            !current.links.caseDismissed && elapsedMs() - at in 0 until LID_CLOSE_TIMEOUT_MS
    }

    @Synchronized
    fun onLidUnknown(address: String) {
        if (state.value.deviceAddress != address) return
        val hadHint = state.value.links.caseOpenHint
        openHintUntilMs = null
        observedLidAt = null
        _state.update { it.copy(bleLidOpen = false, links = it.links.copy(lidKnown = false, caseOpenHint = false)) }
        if (hadHint) notifyObserver()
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
        if (state.value.previewDemoMode) return
        val previous = state.value
        val now = elapsedMs()
        // A link loss can occur between the closed advertisement and the next tap.
        // Only the remaining lifetime of that exact sample can cross the disconnect.
        val owner = if (previous.links.caseDismissed) previous.deviceAddress else previous.idleCaseAddress
        closedSampleUntilMs = closedSampleUntilMs?.takeIf {
            keepCaseHistory && reason == DisconnectReason.NONE && owner != null && it > now
        }
        standbyEvidence.reset()
        openHintUntilMs = null
        observedLidAt = null
        if (keepCaseHistory && reason == DisconnectReason.NONE) {
            batteries.endDirect(disconnected = true)
        } else {
            clearReadings()
        }
        val caseHistory = batteries.reading(BatteryComponent.CASE, elapsedMs())
        resetCommands()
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
                idleCaseAddress = owner.takeIf { closedSampleUntilMs != null },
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
        if (caseHistory.isAvailable || closedSampleUntilMs != null) refreshReadings()
        DiagnosticsLog.log("Pods", "Disconnected ($reason)")
        notifyObserver()
    }

    @Synchronized
    fun updateBatteries(readings: List<BatteryReading>, observedMs: Long = elapsedMs()) {
        if (state.value.previewDemoMode) return
        standbyEvidence.battery(readings, observedMs)
        if (state.value.caseStandbyUntil != null && readings.any {
                (it.component == BatteryComponent.LEFT || it.component == BatteryComponent.RIGHT) && !it.isCharging
            }
        ) _state.update { it.copy(caseStandbyUntil = null) }
        readings.forEach { batteries.record(it, BatteryReadingMerger.Source.DIRECT, observedMs) }
        refreshReadings(rebase = false)
    }

    private fun EarDetectionState.position(previous: BudPosition = BudPosition.UNKNOWN) = when {
        reportsOutside -> BudPosition.OUTSIDE
        leftKnown && rightKnown && leftInCase && rightInCase -> BudPosition.INSIDE
        else -> previous
    }

    /** A delayed primary identifier does not replay a removal, insertion or pair of case reports. */
    @Synchronized
    internal fun correctEarSides(corrected: EarDetectionState) {
        val before = state.value
        _state.update {
            val prior = it.earDetection
            val assigned = prior.copy(sidesAssigned = true)
            if (!it.previewDemoMode && it.aacpConnected &&
                (assigned.reverseSides() == corrected || !prior.sidesAssigned && assigned == corrected)
            ) {
                it.copy(earDetection = corrected)
            } else it
        }
        if (before.chargingDisplayChanged(state.value)) notifyObserver()
    }

    private fun PodsUiState.chargingDisplayChanged(next: PodsUiState): Boolean =
        displayLeftBattery.isCharging != next.displayLeftBattery.isCharging ||
            displayRightBattery.isCharging != next.displayRightBattery.isCharging

    @Synchronized
    fun updateEarDetection(ear: EarDetectionState) {
        val before = state.value
        if (before.previewDemoMode || !before.aacpConnected) return
        val position = ear.position(before.links.position)
        val now = elapsedMs()
        val inside = ear.position() == BudPosition.INSIDE && !ear.leftInEar && !ear.rightInEar
        val openHint = openHintUntilMs?.let { it > now } == true ||
            (before.bleLidOpen && observedLidAt?.let { now - it in 0 until LID_CLOSE_TIMEOUT_MS } == true)
        val suggestStandby = standbyEvidence.position(inside, now, openHint) &&
            AirPodsPro3Quirks.appliesTo(before.timingModel?.id) && !before.caseAtRest
        _state.update { old ->
            val until = when {
                !inside -> null
                suggestStandby -> now + Pro3CaseStandby.STANDBY_MS
                else -> old.caseStandbyUntil
            }
            old.copy(earDetection = ear, caseStandbyUntil = until)
                .updateControlAccess(old.links.copy(position = position)).withCurrentListeningFeedback(old)
        }
        revalidateCommands(before)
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
            before.ancRestriction != state.value.ancRestriction || before.chargingDisplayChanged(state.value) ||
            before.listeningSync.modeIssue != state.value.listeningSync.modeIssue || before.visibleMode != state.value.visibleMode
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
        resetCommands()
        clearReadings()
        val isMax = model.formFactor == AirPodsFormFactor.MAX
        _state.update {
            it.withoutDevice().copy(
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
                listeningSync = ListeningSync(oneBudKnown = true, modeKnown = true),
                previewDemoMode = true,
            )
        }
        autoEq.onAirPodsConnectionChanged(connected = false, eqModelKey = model.eqModelKey, preview = true)
        DiagnosticsLog.log("Demo", "Preview model → ${model.name} (eq=${model.eqModelKey})")
        notifyObserver()
    }

    /** Load a realistic preview state for testing UI without paired physical AirPods. */
    @Synchronized
    fun toggleDemoPreview(model: AirPodsModelSpec = selectedDemoModel()) {
        if (!state.value.canToggleDemo) return
        val next = !_state.value.previewDemoMode
        if (next) {
            AppSettings.set(AppSettings.previewDemoModelId, model.id)
            applyDemoPreviewModel(model)
        } else {
            clearReadings()
            resetCommands()
            _state.update {
                val empty = it.withoutDevice()
                empty.copy(
                    controls = empty.controls.copy(headGesturesEnabled = AppSettings.headGesturesEnabled.value),
                )
            }
            autoEq.onAirPodsConnectionChanged(connected = false, eqModelKey = null)
            notifyObserver()
        }
    }

    @Synchronized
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
        val eq = autoEq.state.value
        AppSettings.set(AppSettings.autoEqAutoMatch, eq.autoMatch)
        if (!state.value.previewDemoMode && !eq.autoMatchOnHold) {
            AppSettings.set(AppSettings.autoEqSelectedProfileId, eq.activeProfile.id)
        }
        onPersistEqState?.invoke()
    }

    fun activeEqCurve(): TargetCurve? {
        val eq = autoEq.state.value
        if (!eq.enabled || eq.bypassed || eq.autoMatchOnHold || eq.comparingOriginal) return null
        return eq.activeProfile.targetCurve
    }

    fun activeEqCustomName(): String? {
        val eq = autoEq.state.value
        if (!eq.enabled || eq.bypassed || eq.autoMatchOnHold || eq.comparingOriginal) return null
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
