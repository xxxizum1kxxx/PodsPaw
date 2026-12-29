package com.podspaw.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.Service
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.podspaw.BuildConfig
import com.podspaw.PodsPawApplication
import com.podspaw.R
import com.podspaw.audio.engine.ActiveMediaSessionTracker
import com.podspaw.audio.eq.TargetCurve
import com.podspaw.core.settings.AppSettings
import com.podspaw.data.DiagnosticsLog
import com.podspaw.data.DisconnectReason
import com.podspaw.data.BudPosition
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.data.closedWithBudsInside
import com.podspaw.data.reportsOutside
import com.podspaw.feature.widgets.PodsWidgetUpdater
import com.podspaw.feature.widgets.WidgetSnapshot
import com.podspaw.notification.PodsNotificationManager
import com.podspaw.notification.StatusLifetime
import com.podspaw.protocol.quirks.AirPodsPro3Quirks
import com.podspaw.protocol.AirPodsFormFactor
import com.podspaw.protocol.BluetoothAacpClient
import com.podspaw.protocol.BluetoothDeviceCandidate
import com.podspaw.protocol.BluetoothEventCoordinator
import com.podspaw.protocol.BluetoothSession
import com.podspaw.protocol.BleProximityStatus
import com.podspaw.protocol.atDelivery
import com.podspaw.protocol.forProduct
import com.podspaw.protocol.isClassicAcl
import com.podspaw.protocol.ListeningMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A return to the home screen is not a new signal from the earbuds. */
internal fun BluetoothSession.mayProbeOnReturn(
    address: String,
    state: PodsUiState,
    timingModelId: String?,
    canRecognize: Boolean,
): Boolean {
    if (suppressed || manual || state.previewDemoMode || target != null && target != address) return false
    if (state.caseClosedFor(address)) return false
    if (state.deviceAddress == address && state.links.requestingMusic) return false
    // An existing audio connection is queried separately, even when we wait for a scan.
    // Keep the startup fallback for first use and scanners without an identity.
    return !AirPodsPro3Quirks.preferScan(timingModelId, canRecognize)
}

/** A proximity report only bridges the gap until a direct position is available. */
internal fun BluetoothSession.mayRequestAudio(state: PodsUiState, now: Long, readerInside: Boolean = false): Boolean {
    val address = target ?: return false
    if (readerInside || suppressed || address != state.deviceAddress ||
        state.previewDemoMode || state.caseClosed
    ) return false
    val wear = !state.isConfirmedMax && hasRecentWear(now)
    return when (state.links.position) {
        BudPosition.INSIDE -> false
        // The reader can publish OUTSIDE just before its main-thread position callback.
        // Keep a pending wear request valid across that handoff, without granting another one.
        // A later [in case, missing] report can retain OUTSIDE for display only.
        BudPosition.OUTSIDE -> manualActive(now) || state.aacpConnected &&
            ((outside && state.earDetection.reportsOutside) || wear)
        BudPosition.UNKNOWN -> manualActive(now) || wear
    }
}

/**
 * Companion service uniting:
 * - Event-driven Classic BR/EDR L2CAP [BluetoothAacpClient] (AACP + BLE Proximity)
 * - [ActiveMediaSessionTracker] (auto-yield EQ during calls/VoIP)
 * - [EarDetectionMediaController] (in-ear play/resume & out-of-ear pause)
 * - Localized 2-channel [PodsNotificationManager] (with API 31+ FGS safety guard)
 * - Material You Home Screen Widget updates
 */
class PodsService : Service() {
    private lateinit var notificationManager: PodsNotificationManager
    private lateinit var mediaOutput: MediaOutputMonitor
    private lateinit var aacpClient: BluetoothAacpClient
    private lateinit var mediaController: EarDetectionMediaController
    private lateinit var headGestureCallController: HeadGestureCallController
    private lateinit var sessionTracker: ActiveMediaSessionTracker
    private lateinit var bluetoothCoordinator: BluetoothEventCoordinator
    private val session = BluetoothSession()
    private val profileQueries = ProfileQueries()
    private val foregroundScan = ForegroundScanWait()
    private var audioJob: Job? = null
    private var idleJob: Job? = null
    private var readRetryJob: Job? = null
    private var readWakeAt = 0L
    private var audioBlocked = false
    private var manualReconnectTimeoutJob: Job? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val surfaceRequests = Channel<Unit>(Channel.CONFLATED)
    private var lastWidgets: WidgetSnapshot? = null
    private var isForeground = false
    private var temporaryForeground = false
    private var promotionDenied = false
    @Volatile private var serviceDestroyed = false

    private fun applyControl(intent: Intent, action: () -> Unit): Boolean {
        val state = PodsRepository.state.value
        if (!state.acceptsControl(intent.getLongExtra(EXTRA_SESSION, 0L))) return false
        return PodsRepository.editIfCurrent(state.controlTarget, action)
    }

    private fun applyMode(intent: Intent) {
        val code = intent.getIntExtra(EXTRA_MODE_CODE, -1)
        if (code in 1..4) applyControl(intent) {
            PodsRepository.setListeningMode(ListeningMode.fromCode(code.toByte()))
        }
    }

    private val internalActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            when (intent.action) {
                PodsNotificationManager.ACTION_CYCLE_ANC -> applyControl(intent, PodsRepository::cycleListeningMode)
                PodsNotificationManager.ACTION_TOGGLE_EQ -> {
                    if (!applyControl(intent) { PodsRepository.autoEq.toggleQuick() }) return
                    val eqState = PodsRepository.autoEq.state.value
                    AppSettings.set(AppSettings.autoEqBypassed, eqState.bypassed)
                    if (eqState.enabled && !eqState.bypassed) {
                        AppSettings.set(AppSettings.autoEqEnabled, true)
                    }
                    syncSurface()
                }
                ACTION_SET_MODE -> applyMode(intent)
            }
        }
    }

    private val externalEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    if (!isClassicAcl(intent.aclTransport())) return
                    val device = extractBluetoothDevice(intent) ?: return
                    val candidate = toCandidate(device) ?: return
                    bluetoothCoordinator.onAclConnected(candidate)
                }
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
                -> {
                    val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                    if (state != BluetoothProfile.STATE_CONNECTED && state != BluetoothProfile.STATE_CONNECTING &&
                        state != BluetoothProfile.STATE_DISCONNECTED && state != BluetoothProfile.STATE_DISCONNECTING
                    ) return
                    val device = extractBluetoothDevice(intent) ?: return
                    val candidate = toCandidate(device, disconnect = state == BluetoothProfile.STATE_DISCONNECTED) ?: return
                    if (candidate.address != session.target && !candidate.confirmedPairing &&
                        !BluetoothAacpClient.isAirPodsCandidate(candidate.name, candidate.uuids)
                    ) return
                    DiagnosticsLog.log("Service", "profile=${intent.action} state=$state")
                    val profile = if (intent.action == BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED) {
                        BluetoothProfile.A2DP
                    } else {
                        BluetoothProfile.HEADSET
                    }
                    profileQueries.onBroadcast(profile, candidate.address)
                    if (state == BluetoothProfile.STATE_DISCONNECTING) return
                    bluetoothCoordinator.onAudioProfileConnectionStateChanged(
                        profile = profile,
                        state = state,
                        candidate = candidate,
                        connectedAddress = PodsRepository.state.value.deviceAddress,
                        activeAttemptAddress = aacpClient.activeDeviceAddress,
                    )
                    if (profile == BluetoothProfile.A2DP) {
                        when (state) {
                            BluetoothProfile.STATE_CONNECTING ->
                                session.musicStartedConnecting(candidate.address, SystemClock.elapsedRealtime())
                            BluetoothProfile.STATE_DISCONNECTED -> {
                                val previous = intent.getIntExtra(BluetoothProfile.EXTRA_PREVIOUS_STATE, -1)
                                if (session.musicDisconnected(
                                        candidate.address, SystemClock.elapsedRealtime(),
                                        wasConnecting = previous == BluetoothProfile.STATE_CONNECTING,
                                    )
                                ) ensureAudio(device)
                            }
                        }
                    }
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL
                    if (level >= 0) {
                        PodsRepository.updatePhoneBattery((level * 100 / scale).coerceIn(0, 100), charging)
                    }
                }
                BluetoothDevice.ACTION_UUID,
                BluetoothDevice.ACTION_BOND_STATE_CHANGED,
                -> {
                    val bond = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1)
                    val previous = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, -1)
                    val device = extractBluetoothDevice(intent) ?: return
                    if (intent.action == BluetoothDevice.ACTION_UUID || bond == BluetoothDevice.BOND_BONDED) {
                        if ((enabled() && session.target == null || session.suppressed && AppSettings.autoConnectEnabled.value) &&
                            hasBluetoothPermissions(this@PodsService) &&
                            device.stillPaired() && BluetoothAacpClient.isAirPodsDevice(device)
                        ) {
                            aacpClient.evaluateInitialConnectionState(session)
                            queryConnectedProfiles()
                        }
                        return
                    }
                    if (bond != BluetoothDevice.BOND_NONE &&
                        !(bond == BluetoothDevice.BOND_BONDING && previous == BluetoothDevice.BOND_NONE)
                    ) return
                    val address = device.address ?: return
                    profileQueries.onDeparture(address)
                    if (session.target == address || PodsRepository.state.value.deviceAddress == address) {
                        disconnectActiveDevice()
                        session.invalidate()
                    }
                    bluetoothCoordinator.forget(address)
                    aacpClient.forget(address)
                    PodsRepository.forgetDevice(address)
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    if (!isClassicAcl(intent.aclTransport())) return
                    val device = extractBluetoothDevice(intent) ?: return
                    val address = device.address ?: return
                    profileQueries.onDeparture(address)
                    bluetoothCoordinator.onAclDisconnected(
                        deviceAddress = address,
                        connectedAddress = PodsRepository.state.value.deviceAddress,
                        activeAttemptAddress = aacpClient.activeDeviceAddress,
                    )
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (state == BluetoothAdapter.STATE_ON && session.suppressed && AppSettings.autoConnectEnabled.value) {
                        // Observe only the suppressed pair for a new close/open. Profile discovery
                        // remains off unless the former pairing has actually been removed.
                        aacpClient.evaluateInitialConnectionState(session)
                        if (!session.suppressed) queryConnectedProfiles()
                        return
                    }
                    bluetoothCoordinator.onAdapterStateChanged(state)
                }
                "android.media.action.OPEN_AUDIO_EFFECT_CONTROL_SESSION" -> {
                    val sessionId = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1)
                    val pkg = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)
                    if (sessionId > 0) {
                        DiagnosticsLog.log("AutoEq", "Session opened id=$sessionId")
                        PodsRepository.autoEq.onSessionOpened(sessionId, pkg)
                    }
                }
                "android.media.action.CLOSE_AUDIO_EFFECT_CONTROL_SESSION" -> {
                    val sessionId = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1)
                    if (sessionId > 0) {
                        DiagnosticsLog.log("AutoEq", "Session closed id=$sessionId")
                        PodsRepository.autoEq.onSessionClosed(sessionId)
                    }
                }
            }
        }
    }

    private fun extractBluetoothDevice(intent: Intent): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
    }

    @SuppressLint("MissingPermission")
    private fun BluetoothDevice.pairedName(): String? = runCatching { name }.getOrNull()

    @SuppressLint("MissingPermission")
    private fun toCandidate(device: BluetoothDevice, disconnect: Boolean = false): BluetoothDeviceCandidate? {
        val address = device.address ?: return null
        if (!BluetoothAacpClient.hasBluetoothConnectPermission(this)) {
            DiagnosticsLog.log("Service", "BLUETOOTH_CONNECT permission not granted; ignoring device event")
            return null
        }
        if (!disconnect && !device.stillPaired()) return null
        val name = device.pairedName()
        val uuids = runCatching { device.uuids?.mapNotNull { it.uuid } }.getOrNull()
        return BluetoothDeviceCandidate(address, name, uuids, PodsRepository.timingModelFor(address) != null)
    }

    private fun resolveDevice(address: String): BluetoothDevice? {
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        return runCatching { adapter.getRemoteDevice(address) }.getOrNull()
    }

    private fun enabled() = !serviceDestroyed && !session.suppressed &&
        (session.manualActive(SystemClock.elapsedRealtime()) || AppSettings.autoConnectEnabled.value) &&
        !PodsRepository.state.value.previewDemoMode

    private fun prepare(
        device: BluetoothDevice, button: ReconnectRequest? = null, musicConfirmed: Boolean = false,
        pairedCandidate: BluetoothDeviceCandidate? = null, current: () -> Boolean = { true },
    ): Boolean {
        if (serviceDestroyed || PodsRepository.state.value.previewDemoMode || !hasBluetoothPermissions(this)) return false
        val address = device.address
        val links = PodsRepository.state.value.links
        val manual = button != null
        if (!manual && !enabled()) return false
        if (!manual && session.target != null && session.target != address &&
            !session.canReplaceProbe(musicConfirmed, links.music || links.calls)
        ) return false
        if (pairedCandidate != null) {
            if (address != pairedCandidate.address || button != null) return false
        } else if (!device.stillPaired()) return false
        if (!current()) return false
        if (button != null) {
            if (button.target.address != null && address != button.target.address ||
                !button.current(session, PodsRepository.state.value, SystemClock.elapsedRealtime())
            ) return false
            cancelManualReconnectTimeout()
        }
        if (session.target != address || manual) {
            audioJob?.cancel()
            idleJob?.cancel()
            readRetryJob?.cancel()
            audioBlocked = false
            if (session.target != null && session.target != address) {
                aacpClient.cancel()
                mediaController.reset()
            }
            val renew = profileQueries.beforeSelection(session, SystemClock.elapsedRealtime())
            if (button != null) {
                session.beginFromButton(address, aacpClient.activeDeviceAddress, PodsRepository.state.value, button.pressedAt)
            } else session.begin(address)
            val name = if (pairedCandidate != null) pairedCandidate.name else device.pairedName()
            PodsRepository.selectTarget(address, name)
            PodsRepository.updateLinks {
                it.copy(sessionId = SystemClock.elapsedRealtimeNanos(), caseDismissed = false, musicReleased = false)
            }
            renew.forEach { queryProfile(it) }
        }
        return true
    }

    private fun readDevice(
        device: BluetoothDevice,
        silent: Boolean,
        presence: Boolean = false,
        explicitRequest: Boolean = false,
        profileCandidate: BluetoothDeviceCandidate? = null,
    ) {
        // Final profile callbacks can arrive after the case closed but before
        // Android delivers the disconnect. Do not reopen a socket in that gap.
        val state = PodsRepository.state.value
        if (silent && !session.manual && state.caseClosedFor(device.address)) return
        if (profileCandidate == null) {
            if (!prepare(device)) return
        } else if (session.target != device.address || !enabled()) return
        // A selected device actually appeared. Give foreground feedback even if its first
        // direct reply is still in flight. Startup probes and background wakes stay silent.
        val showProgress = !silent || (presence && PodsPawApplication.hasVisibleActivity)
        if (aacpClient.connect(device, silentProbe = silent, showProgress = showProgress,
                explicitRequest = explicitRequest, profileCandidate = profileCandidate)
        ) {
            readRetryJob?.cancel()
            idleJob?.cancel()
            session.reads.started(SystemClock.elapsedRealtime())
            if (BuildConfig.DEBUG && DiagnosticsLog.isEnabled) {
                DiagnosticsLog.log(
                    "Service",
                    "Read started generation=${session.generation} silent=$silent presence=$presence " +
                        "explicit=$explicitRequest profile=${profileCandidate != null}",
                )
            }
        }
    }

    private fun dispatchPendingRead(device: BluetoothDevice) {
        if (session.target != device.address || !enabled()) return
        session.reads.selectTiming(PodsRepository.timingModelFor(device.address))
        val now = SystemClock.elapsedRealtime()
        val wait = session.reads.delayMs(now) ?: return
        if (wait > 0L) {
            // A wear report can bring the deadline forward. An earlier timer
            // can be kept because it rechecks the latest deadline when it fires.
            if (readRetryJob?.isActive == true && readWakeAt <= now + wait) return
            readRetryJob?.cancel()
            readWakeAt = now + wait
            val ticket = session.generation
            val read = aacpClient.readGeneration
            DiagnosticsLog.log("Service", "Deferred data read for $wait ms")
            readRetryJob = serviceScope.launch {
                delay(wait)
                readRetryJob = null
                if (session.current(device.address, ticket) && read == aacpClient.readGeneration) {
                    dispatchPendingRead(device)
                }
            }
            return
        }
        val read = session.takeReadyRead(
            device.address, PodsRepository.state.value, now,
            eligible = enabled() && hasBluetoothPermissions(this),
            busy = aacpClient.activeDeviceAddress != null,
        ) ?: return
        readDevice(device, silent = read == ReadIntent.SILENT, presence = true)
    }

    private fun releaseIfIdle() {
        idleJob?.cancel()
        if (session.outside || session.manual || session.reads.awaitingReply) return
        val ticket = session.generation
        val read = aacpClient.readGeneration
        idleJob = serviceScope.launch {
            delay(15_000)
            if (read != aacpClient.readGeneration || readRetryJob?.isActive == true ||
                session.reads.hasRecentSignal(SystemClock.elapsedRealtime())
            ) return@launch
            val state = PodsRepository.state.value
            val address = session.target ?: return@launch
            if (PodsPawApplication.hasVisibleActivity && state.aacpConnected) return@launch
            if (!session.releaseIdle(ticket, state.links.music || state.links.calls, PodsRepository.hasFreshOpen(address))) {
                return@launch
            }
            readRetryJob?.cancel()
            aacpClient.cancel(address)
            if (state.links.caseDismissed) {
                PodsRepository.onDisconnected(keepCaseHistory = true)
            } else {
                PodsRepository.finishReading(address, failed = false)
                PodsRepository.updateLinks { it.copy(discovered = false) }
            }
            syncSurface()
        }
    }

    private val deliveryCounts = linkedMapOf<String, Int>()
    private var deliveryRound = -1L
    private var loggedWear: Pair<Long, Int>? = null

    private fun traceDelivery(ticket: Long, reason: String) {
        if (!DiagnosticsLog.isEnabled) return
        if (deliveryRound != ticket) {
            deliveryCounts.clear()
            deliveryRound = ticket
        }
        val n = (deliveryCounts[reason] ?: 0) + 1
        deliveryCounts[reason] = n
        if (n == 1 || deliveryCounts.values.sum() % 16 == 0) {
            DiagnosticsLog.log("BLE", "delivery=$ticket $deliveryCounts")
        }
    }

    private fun proximity(scan: BleProximityStatus, ticket: Long) {
        if (!AppSettings.autoConnectEnabled.value || serviceDestroyed) return
        fun trace(reason: String) = traceDelivery(session.generation, reason)
        val sample = scan.sampleMs ?: return trace("undated")
        if (!session.isCurrentSample(ticket, sample)) return trace("oldSession")
        val received = SystemClock.elapsedRealtime()
        val currentSample = scan.atDelivery(received) ?: return trace("expiredAtDelivery")
        expireManualReconnect(received)
        val before = PodsRepository.state.value
        if (session.target != null && session.target != scan.address) return trace("otherDevice")
        val product = PodsRepository.timingModelFor(scan.address)
        val incoming = currentSample.forProduct(product)
        // The deferred foreground check has received an actual scan. Normal read budgets now apply.
        foregroundScan.clear()
        if (incoming.delayed && before.caseClosedFor(incoming.address)) return trace("afterClose")
        if (incoming.delayed && (!PodsPawApplication.hasVisibleActivity || before.aacpConnected)) {
            return trace("ignoredLateHint")
        }
        val hasCase = product?.formFactor != AirPodsFormFactor.MAX
        val position = before.links.position.takeIf { before.deviceAddress == incoming.address } ?: BudPosition.UNKNOWN
        // Repeated closed-case frames need no Android device during idle. A manual
        // disconnect still needs the close edge before a later opening can re-arm it.
        if ((session.target == null || session.suppressed) && hasCase && incoming.closedWithBudsInside(position)) {
            PodsRepository.onIdleCaseClosed(incoming)
            if (!session.suppressed) return trace("idleClosed")
        }
        if (session.suppressed && (!hasCase || !session.observeWhileSuppressed(incoming))) return trace("suppressed")
        val device = resolveDevice(incoming.address) ?: return trace("unresolved")
        if (!hasBluetoothPermissions(this) || !device.stillPaired()) return trace("notEligible")
        val name = if (session.target == null || session.suppressed) device.pairedName() else null
        val now = SystemClock.elapsedRealtime()
        val status = session.afterPairingLookup(
            incoming, ticket, now, PodsRepository.state.value, PodsPawApplication.hasVisibleActivity,
        ) ?: return trace("expiredOrIneligibleAfterLookup")
        if (session.target == null) {
            val paired = BluetoothDeviceCandidate(status.address, name, null)
            if (!prepare(device, pairedCandidate = paired)) return trace("notEligible")
        } else if (!enabled()) return trace("notEligible")
        // ADV is decoded before the paired model can correct its side mapping.
        if (BuildConfig.DEBUG && DiagnosticsLog.isEnabled && !status.delayed && hasCase) {
            val wear = (if (status.leftInEar) 1 else 0) + (if (status.rightInEar) 2 else 0)
            if (loggedWear?.first != session.generation || loggedWear?.second != wear) {
                loggedWear = session.generation to wear
                DiagnosticsLog.log(
                    "BLE", "Effective wear L=${status.leftInEar} R=${status.rightInEar} " +
                        "adjusted=${status.leftInEar != currentSample.leftInEar} ageMs=${now - sample}",
                )
            }
        }
        val previous = PodsRepository.state.value
        val closedInCase = hasCase && status.closedWithBudsInside(previous.links.position)
        val openEdge = hasCase && status.lidReliable && session.observeLid(status.lidOpen)
        val foregroundSample = PodsPawApplication.hasVisibleActivity && status.hasLiveReading && !closedInCase
        PodsRepository.onBleProximityUpdate(status, discover = openEdge || foregroundSample)
        if (hasCase && status.lidReliable && !status.delayed) mediaController.onCaseSample(status)
        val current = PodsRepository.state.value
        session.reads.selectTiming(PodsRepository.timingModelFor(status.address))
        if (closedInCase && session.manual) cancelManualReconnectTimeout()
        trace(when {
            !current.aacpConnected && !current.links.discovered -> "lidOnly"
            previous.leftBattery != current.leftBattery || previous.rightBattery != current.rightBattery ||
                previous.caseBattery != current.caseBattery -> "batteryUpdated"
            else -> "unchangedOrLowerPrecision"
        })
        // A direct position always takes priority. A scan can only open the music
        // request window, never publish a position, enable controls or start playback.
        var wearBegan = false
        if (current.links.position == BudPosition.UNKNOWN && !status.delayed) {
            if (current.links.caseDismissed || aacpClient.confirmsBothInside(status.address) ||
                (status.leftCharging && status.rightCharging)
            ) {
                if (!session.manual) {
                    session.onPosition(out = false, bothInside = true)
                    audioJob?.cancel()
                    audioBlocked = false
                    if (current.links.requestingMusic || current.links.musicReleased || current.links.musicUnavailable) {
                        PodsRepository.updateLinks {
                            it.copy(requestingMusic = false, musicUnavailable = false, musicReleased = false)
                        }
                    }
                }
            } else if (session.observeWear(status, now)) {
                DiagnosticsLog.log("Service", "Wear confirmed by fresh proximity ageMs=${now - sample}")
                wearBegan = true
                ensureAudio(device)
            }
        }
        when {
            session.closeReadIfDismissed(current) -> {
                readRetryJob?.cancel()
            }
            status.delayed -> {
                if (session.reads.allowsHint(sample, SystemClock.elapsedRealtime()) && session.retryFromHint(
                        status.address, session.generation, PodsPawApplication.hasVisibleActivity,
                        busy = aacpClient.activeDeviceAddress != null,
                    )
                ) {
                    trace("silentHintRetry")
                    readDevice(device, silent = true, presence = true)
                }
            }
            else -> {
                val active = aacpClient.activeDeviceAddress != null
                if (!current.aacpConnected && (!active || session.reads.awaitingReply)) {
                    session.reads.observe(
                        status, now, opening = openEdge,
                        worn = wearBegan || (!session.reads.awaitingReply && session.hasRecentWear(now)),
                        visible = PodsPawApplication.hasVisibleActivity,
                    )
                }
                when {
                    !active -> dispatchPendingRead(device)
                    openEdge -> readDevice(device, silent = false)
                    // A reply may have arrived during a gap in reliable lid reports. The next
                    // confirmed open can publish that reply even though it isn't a new opening.
                    !current.aacpConnected && PodsRepository.hasFreshOpen(status.address) ->
                        aacpClient.refreshVisibility(status.address)
                }
            }
        }
        if ((!status.lidReliable || !status.lidOpen) && idleJob?.isActive != true) releaseIfIdle()
    }

    private fun onCurrentRead(address: String, action: () -> Unit) {
        val ticket = session.generation
        val read = aacpClient.readGeneration
        serviceScope.launch(Dispatchers.Main) {
            if (session.current(address, ticket) && read == aacpClient.readGeneration) action()
        }
    }

    private fun profilesChanged(address: String, profiles: Set<Int>) {
        expireManualReconnect(SystemClock.elapsedRealtime())
        if (session.target != address) {
            if (profiles.isEmpty()) return
            val device = resolveDevice(address) ?: return
            if (!prepare(device, musicConfirmed = BluetoothProfile.A2DP in profiles)) return
        }
        if (session.suppressed) return
        val music = BluetoothProfile.A2DP in profiles
        val calls = BluetoothProfile.HEADSET in profiles
        val previous = PodsRepository.state.value.links
        if (!music && previous.music) {
            session.releasedBySystem(SystemClock.elapsedRealtime(), previous.position == BudPosition.OUTSIDE)
        }
        PodsRepository.updateLinks {
            it.copy(music = music, calls = calls, requestingMusic = !music && it.requestingMusic,
                musicReleased = !music && session.musicReleased,
                musicUnavailable = !music && it.musicUnavailable, routed = music && it.routed)
        }
        if (music) {
            audioJob?.cancel()
            audioBlocked = false
            session.musicConnected(SystemClock.elapsedRealtime(), previous.position == BudPosition.OUTSIDE)
            session.resetAudio()
            if (PodsRepository.state.value.aacpConnected) cancelManualReconnectTimeout()
            evaluateAudioRoute()
        } else {
            mediaController.reset()
            if (profiles.isEmpty()) releaseIfIdle()
        }
    }

    private fun position(device: BluetoothDevice, outside: Boolean, bothInside: Boolean) {
        if (serviceDestroyed || session.suppressed || PodsRepository.state.value.previewDemoMode ||
            device.address != session.target
        ) return
        expireManualReconnect(SystemClock.elapsedRealtime())
        session.onPosition(outside, bothInside)
        if (bothInside) {
            cancelManualReconnectTimeout()
            audioJob?.cancel()
            audioBlocked = false
            PodsRepository.updateLinks { it.copy(requestingMusic = false, musicUnavailable = false, musicReleased = false) }
            if (idleJob?.isActive != true) releaseIfIdle()
        } else if (outside) {
            idleJob?.cancel()
            ensureAudio(device)
        }
    }

    private fun mayRequestAudio() = session.mayRequestAudio(
        PodsRepository.state.value, SystemClock.elapsedRealtime(), aacpClient.confirmsBothInside(session.target),
    )

    private fun ensureAudio(device: BluetoothDevice) {
        if (!mayRequestAudio() || !enabled() || audioBlocked) return
        val now = SystemClock.elapsedRealtime()
        if (PodsRepository.state.value.links.music) {
            // Android may have connected before the first use report.
            session.musicConnected(now)
            return
        }
        val pending = session.observeSystemMusic(now)
        if (pending != null) {
            // Handler delays pause in deep sleep. A fresh report can reach us before the timer.
            if (now >= pending) {
                audioJob?.cancel()
                markMusicUnavailable()
            } else if (audioJob?.isActive != true) {
                val wait = SystemMusicWait(session, device.address, pending)
                audioJob = serviceScope.launch {
                    wait.observe(
                        now = SystemClock::elapsedRealtime,
                        eligible = {
                            enabled() && !audioBlocked && !PodsRepository.state.value.links.music && mayRequestAudio()
                        },
                        query = { queryProfile(BluetoothProfile.A2DP, targetOnly = true) },
                        onUnconfirmed = ::markMusicUnavailable,
                    )
                }
            }
            return
        }
        if (!session.requestAudio(now, connectedOrConnecting = false)) return
        val ticket = session.generation
        PodsRepository.updateLinks { it.copy(requestingMusic = true, musicUnavailable = false) }
        audioJob?.cancel()
        audioJob = serviceScope.launch {
            delay(BluetoothSession.RETRY_MS)
            if (enabled() && !audioBlocked && session.current(device.address, ticket) && mayRequestAudio() &&
                session.requestAudio(SystemClock.elapsedRealtime(), PodsRepository.state.value.links.music, retry = true)
            ) requestA2dpConnect(device)
            delay(BluetoothSession.AUDIO_TIMEOUT_MS - BluetoothSession.RETRY_MS - BluetoothSession.QUERY_TIMEOUT_MS)
            if (session.current(device.address, ticket) && !PodsRepository.state.value.links.music) {
                queryProfile(BluetoothProfile.A2DP, targetOnly = true)
            }
            delay(BluetoothSession.QUERY_TIMEOUT_MS)
            if (session.current(device.address, ticket) && !PodsRepository.state.value.links.music) {
                PodsRepository.updateLinks { it.copy(requestingMusic = false, musicUnavailable = true) }
                DiagnosticsLog.log("Service", "Music not confirmed within audio deadline")
            }
        }
        requestA2dpConnect(device)
    }

    private fun markMusicUnavailable() {
        audioBlocked = true
        PodsRepository.updateLinks { it.copy(requestingMusic = false, musicUnavailable = true) }
    }

    private fun cancelManualReconnectTimeout() {
        manualReconnectTimeoutJob?.cancel()
        manualReconnectTimeoutJob = null
        session.finishManual()
    }

    private data class MusicCheck(
        val state: Int,
        val submission: SystemAudioConnect.Result? = null,
        val connected: ProfileDevice? = null,
        val needsAssociation: Boolean = false,
    )

    @SuppressLint("MissingPermission")
    private fun requestA2dpConnect(device: BluetoothDevice) {
        val address = device.address ?: return
        val attempt = profileQueries.checkMusic(session, address, SystemClock.elapsedRealtime())
        fun current(): Boolean = enabled() && !audioBlocked && hasBluetoothPermissions(this) &&
            profileQueries.current(attempt, session, SystemClock.elapsedRealtime())

        if (!current() || !mayRequestAudio()) return
        withProfile(
            profile = BluetoothProfile.A2DP,
            access = ProfileAccess.connect,
            current = ::current,
            onUnavailable = {
                // No proof that the profile is disconnected. Only the existing bounded retry may try again.
                if (current()) DiagnosticsLog.log("Service", "Cannot check the music profile")
            },
            read = { proxy ->
                val state = proxy.getConnectionState(device)
                if (state == BluetoothProfile.STATE_CONNECTED) {
                    MusicCheck(state, connected = readProfileDevice(device))
                } else if (state != BluetoothProfile.STATE_DISCONNECTED) {
                    MusicCheck(state)
                } else {
                    val associated = CompanionDeviceBridge.isAssociated(applicationContext, address)
                    val result = SystemAudioConnect.submit(
                        sdk = Build.VERSION.SDK_INT,
                        associated = associated,
                        eligible = {
                            // A slow lookup must not outlive a return to the case or a newer system decision.
                            device.stillPaired() && withContext(Dispatchers.Main.immediate) {
                                current() && !PodsRepository.state.value.links.music && mayRequestAudio() &&
                                    session.canSubmitMusic(SystemClock.elapsedRealtime())
                            } && !serviceDestroyed && profileQueries.stillApproved(
                                attempt, session, PodsRepository.state.value, SystemClock.elapsedRealtime(),
                                readerInside = aacpClient.confirmsBothInside(address),
                            )
                        },
                        companionConnect = { BluetoothDevice::class.java.getMethod("connect").invoke(device) as? Int },
                        legacyMusic = {
                            proxy.javaClass.getMethod("connect", BluetoothDevice::class.java).invoke(proxy, device) as? Boolean
                        },
                    )
                    DiagnosticsLog.log("Service", "Music request=$result associated=$associated")
                    MusicCheck(
                        state, result,
                        needsAssociation = !associated && SystemAudioConnect.requiresAssociation(Build.VERSION.SDK_INT) &&
                            CompanionDeviceBridge.isSupported(applicationContext),
                    )
                }
            },
        ) { check ->
            when (check.state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    check.connected?.let { acceptProfile(it, BluetoothProfile.A2DP, ::current) }
                    return@withProfile
                }
                BluetoothProfile.STATE_CONNECTING -> {
                    session.musicStartedConnecting(address, SystemClock.elapsedRealtime())
                    DiagnosticsLog.log("Service", "System already connecting music")
                    return@withProfile
                }
            }
            // Acceptance does not establish the profile or the active media route.
            if (check.submission != SystemAudioConnect.Result.BLOCKED &&
                check.submission != SystemAudioConnect.Result.UNAVAILABLE
            ) return@withProfile
            if (!current() || !mayRequestAudio() || PodsRepository.state.value.links.music) return@withProfile
            markMusicUnavailable()
            if (attempt.canSuggestSettings(session, SystemClock.elapsedRealtime(), PodsPawApplication.hasVisibleActivity)) {
                if (check.needsAssociation) {
                    Toast.makeText(applicationContext, R.string.reconnect_link_airpods, Toast.LENGTH_LONG).show()
                    return@withProfile
                }
                Toast.makeText(applicationContext, R.string.reconnect_connect_bt_audio_toast, Toast.LENGTH_SHORT).show()
                runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
    }

    /** An elapsed deadline still applies when Android suspends the delayed callback in deep sleep. */
    private fun expireManualReconnect(now: Long) {
        if (!session.manual || session.manualActive(now)) return
        if (BuildConfig.DEBUG) DiagnosticsLog.log("Service", "Manual reconnect expired")
        cancelManualReconnectTimeout()
        PodsRepository.updateLinks {
            it.copy(requestingMusic = false, musicUnavailable = !it.music && it.position != BudPosition.INSIDE)
        }
        releaseIfIdle()
    }

    @SuppressLint("MissingPermission")
    private fun handleManualReconnect(button: ReconnectRequest) {
        if (!button.current(session, PodsRepository.state.value, SystemClock.elapsedRealtime())) return
        val pressedAt = button.pressedAt
        val device = button.target.resolve(::resolveDevice, aacpClient::findPairedAirPods)
        if (device == null || !BluetoothAacpClient.isAirPodsDevice(device)) {
            aacpClient.evaluateInitialConnectionState(session)
            return
        }
        if (!prepare(device, button)) return
        val ticket = session.generation
        manualReconnectTimeoutJob = serviceScope.launch {
            delay((pressedAt + BluetoothSession.MANUAL_TIMEOUT_MS - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
            if (!session.current(device.address, ticket)) return@launch
            expireManualReconnect(SystemClock.elapsedRealtime())
        }
        if (!session.manualActive(SystemClock.elapsedRealtime())) return
        readDevice(device, silent = false, explicitRequest = true)
        ensureAudio(device)
        // The music request already reads the actual profile before attempting a connect.
        if (!PodsRepository.state.value.links.requestingMusic) queryProfile(BluetoothProfile.A2DP)
        queryProfile(BluetoothProfile.HEADSET)
    }

    private fun queryConnectedProfiles() {
        queryProfile(BluetoothProfile.A2DP)
        queryProfile(BluetoothProfile.HEADSET)
    }

    private data class ProfileDevice(val device: BluetoothDevice, val candidate: BluetoothDeviceCandidate)

    /** Read all device metadata on the bounded worker. A pairing change revokes the pending result. */
    private fun readProfileDevice(device: BluetoothDevice): ProfileDevice? {
        val candidate = toCandidate(device) ?: return null
        if (!candidate.confirmedPairing && !BluetoothAacpClient.isAirPodsCandidate(candidate.name, candidate.uuids)) {
            return null
        }
        return ProfileDevice(device, candidate)
    }

    private fun acceptProfile(match: ProfileDevice, profile: Int, current: () -> Boolean) {
        val candidate = match.candidate
        if (!BluetoothAacpClient.isAirPodsCandidate(candidate.name, candidate.uuids) &&
            PodsRepository.timingModelFor(candidate.address) == null
        ) return
        if (!prepare(match.device, musicConfirmed = profile == BluetoothProfile.A2DP,
                pairedCandidate = candidate, current = current)
        ) return
        // Reconcile the Android profile even when another data read would exceed the limit.
        val previous = PodsRepository.state.value.links
        bluetoothCoordinator.onProfileConnectedDevices(listOf(candidate), profile) {
            if (session.mayRefreshRead(candidate.address, previous, SystemClock.elapsedRealtime(), profile)) {
                readDevice(match.device, silent = true, profileCandidate = candidate)
            }
        }
    }

    private data class ProfileSnapshot(
        val addresses: List<String>,
        val eligible: List<ProfileDevice>,
        val absentTarget: BluetoothDevice?,
        val targetState: Int?,
    )

    /** A failed bind, a late callback and an unreadable list all mean "unknown", never "disconnected". */
    @SuppressLint("MissingPermission")
    private fun queryProfile(profile: Int, targetOnly: Boolean = false) {
        if (!enabled() || !hasBluetoothPermissions(this)) return
        val request = profileQueries.start(profile, session, SystemClock.elapsedRealtime(), targetOnly) ?: return
        val target = request.address
        withProfile(
            profile = profile,
            access = if (profile == BluetoothProfile.A2DP) ProfileAccess.music else ProfileAccess.calls,
            current = { enabled() && profileQueries.current(request, session, SystemClock.elapsedRealtime()) },
            onUnavailable = { profileQueries.discard(request) },
            read = { proxy ->
                val devices = proxy.connectedDevices.toList()
                val missing = target?.takeIf { address -> devices.none { it.address == address } }?.let(::resolveDevice)
                val state = missing?.let(proxy::getConnectionState)
                ProfileSnapshot(devices.map { it.address }, devices.mapNotNull(::readProfileDevice), missing, state)
            },
        ) { snapshot ->
            // Consume only on the main thread after the last system call. A broadcast or
            // replacement while the worker was blocked must still be able to revoke this result.
            if (!profileQueries.take(request, profile, session, SystemClock.elapsedRealtime())) return@withProfile
            if (target != null && target !in snapshot.addresses) {
                val device = snapshot.absentTarget ?: return@withProfile
                if (!profileQueries.confirmsAbsent(target, snapshot.addresses, snapshot.targetState)) {
                    return@withProfile
                }
                val previouslyConnected = PodsRepository.state.value.links.music
                bluetoothCoordinator.onProfileAbsent(target, profile)
                if (request.recheckButton(session, SystemClock.elapsedRealtime(), previouslyConnected)) {
                    // The button initially saw a stale positive and did not spend its first attempt.
                    ensureAudio(device)
                }
                if (PodsRepository.state.value.links.requestingMusic || session.manual) return@withProfile
            }
            val address = request.select(snapshot.eligible.map { it.candidate.address }, AppSettings.lastDeviceAddress.value)
                ?: return@withProfile
            val match = snapshot.eligible.first { it.candidate.address == address }
            acceptProfile(match, profile) { request.valid(session, SystemClock.elapsedRealtime()) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun <R : Any> withProfile(
        profile: Int,
        access: ProfileAccess,
        current: () -> Boolean,
        onUnavailable: () -> Unit,
        read: suspend (BluetoothProfile) -> R?,
        accept: (R) -> Unit,
    ) {
        val context = applicationContext
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return onUnavailable()
        access.start(
            owner = serviceScope,
            bind = { deliver ->
                val listener = object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(connectedProfile: Int, proxy: BluetoothProfile) {
                        if (connectedProfile != profile) {
                            runCatching { adapter.closeProfileProxy(connectedProfile, proxy) }
                            onServiceDisconnected(connectedProfile)
                            return
                        }
                        context.mainExecutor.execute { deliver(proxy) }
                    }
                    override fun onServiceDisconnected(disconnectedProfile: Int) {
                        context.mainExecutor.execute { deliver(null) }
                    }
                }
                adapter.isEnabled && adapter.getProfileProxy(context, listener, profile)
            },
            close = { adapter.closeProfileProxy(profile, it) },
            current = { hasBluetoothPermissions(context) && current() },
            read = read,
            accept = accept,
            unavailable = onUnavailable,
        )
    }

    override fun onCreate() {
        super.onCreate()
        serviceDestroyed = false
        notificationManager = PodsNotificationManager(this)
    }

    private fun initializeObservers() {
        val audioManager = getSystemService(AudioManager::class.java)
        mediaOutput = MediaOutputMonitor(this, audioManager, ::evaluateAudioRoute)
        sessionTracker = ActiveMediaSessionTracker(audioManager, mainExecutor) { activity ->
            PodsRepository.autoEq.onPlaybackStateChanged(activity.playing, activity.yieldEq)
            mediaOutput.invalidate()
            if (activity.automationAllowed) mediaController.onPlaybackChanged(activity.playing)
            else mediaController.interruptForCall()
        }
        mediaController = EarDetectionMediaController(this, sessionTracker::allowsMedia, mediaOutput::selected)

        aacpClient = BluetoothAacpClient(
            context = this,
            gestureWindow = { headGestureCallController.gestureWindow },
            onConversationAwareness = { status ->
                MediaTarget.from(PodsRepository.state.value)?.let { owner ->
                    serviceScope.launch(Dispatchers.Main) { mediaController.onConversationAwarenessStatus(owner, status) }
                }
            },
            onPosition = { device, outside, inside ->
                onCurrentRead(device.address) { position(device, outside, inside) }
            },
            onProximity = { status ->
                val ticket = session.generation
                // A burst may include both edges. Process each main-thread result before the
                // next one takes a generation snapshot, including the first scan after idle.
                serviceScope.launch(Dispatchers.Main.immediate) { proximity(status, ticket) }
            },
            onLidUnknown = { address ->
                PodsRepository.onLidUnknown(address)
                if (address == session.target) releaseIfIdle()
            },
            onScanUnavailable = { address ->
                serviceScope.launch(Dispatchers.Main) {
                    if (foregroundScan.takeFallback(
                            address, session, aacpClient.readGeneration, PodsRepository.state.value,
                            visible = PodsPawApplication.hasVisibleActivity && enabled() && hasBluetoothPermissions(this@PodsService),
                            busy = aacpClient.activeDeviceAddress != null,
                            scannerAvailable = aacpClient.canRecognizeNearby(address),
                        ) && session.mayRefreshRead(address, PodsRepository.state.value.links, SystemClock.elapsedRealtime())
                    ) {
                        DiagnosticsLog.log("BLE", "Foreground scan unavailable, using the deferred data check")
                        resolveDevice(address)?.let { readDevice(it, silent = true) }
                    }
                }
            },
            onAnswered = { address ->
                onCurrentRead(address) {
                    session.reads.answered()
                    readRetryJob?.cancel()
                    if (temporaryForeground) syncSurface()
                    if (idleJob?.isActive != true) releaseIfIdle()
                }
            },
            onEnded = { address ->
                onCurrentRead(address) {
                    if (PodsRepository.state.value.aacpConnected) return@onCurrentRead
                    val now = SystemClock.elapsedRealtime()
                    session.reads.ended(now)
                    session.endReading(now)
                    if (!session.manual && !session.hasRecentWear(now)) {
                        audioJob?.cancel()
                        PodsRepository.updateLinks { it.copy(requestingMusic = false, musicUnavailable = false) }
                    }
                    resolveDevice(address)?.let { dispatchPendingRead(it) }
                    if (!PodsRepository.hasFreshOpen(address) && idleJob?.isActive != true) releaseIfIdle()
                    syncSurface()
                }
            },
        )
        headGestureCallController = HeadGestureCallController(
            context = this,
            onStartHeadTracking = { aacpClient.setHeadTracking(true) },
            onStopHeadTracking = { aacpClient.setHeadTracking(false) },
        )
        bluetoothCoordinator = BluetoothEventCoordinator(
            isAutoConnectEnabled = ::enabled,
            onProfilesChanged = ::profilesChanged,
            mayRefreshExistingLink = { address ->
                session.mayRefreshRead(address, PodsRepository.state.value.links, SystemClock.elapsedRealtime())
            },
            onConnectDevice = { address -> resolveDevice(address)?.let { readDevice(it, silent = true) } },
            onSilentProbeDevice = { address ->
                resolveDevice(address)?.let { readDevice(it, silent = true, presence = true) }
            },
            onDisconnectDevice = { address ->
                if (deliveryCounts.isNotEmpty()) DiagnosticsLog.log("BLE", "delivery=$deliveryRound $deliveryCounts")
                audioJob?.cancel()
                idleJob?.cancel()
                val now = SystemClock.elapsedRealtime()
                readRetryJob?.cancel()
                DiagnosticsLog.log("Service", "Bluetooth disconnected/off (${address ?: "adapter"})")
                if (address == null) {
                    session.radioStopped(now)
                    aacpClient.onBluetoothOff()
                    PodsRepository.stopObservingPairings()
                } else {
                    aacpClient.cancel(address)
                    session.dropClassicLink(address, now, AppSettings.autoConnectEnabled.value && hasBluetoothPermissions(this))
                    if (session.target == address && !session.suppressed) releaseIfIdle()
                }
                cancelManualReconnectTimeout()
                mediaController.reset()
            },
            onQueryActiveProfiles = {
                DiagnosticsLog.log("Service", "Checking connected music and call profiles")
                aacpClient.evaluateInitialConnectionState(session)
                queryConnectedProfiles()
            },
        )

        val internalFilter = IntentFilter().apply {
            addAction(PodsNotificationManager.ACTION_CYCLE_ANC)
            addAction(PodsNotificationManager.ACTION_TOGGLE_EQ)
            addAction(ACTION_SET_MODE)
        }
        ContextCompat.registerReceiver(
            this, internalActionReceiver, internalFilter, ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        val externalFilter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_UUID)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction("android.media.action.OPEN_AUDIO_EFFECT_CONTROL_SESSION")
            addAction("android.media.action.CLOSE_AUDIO_EFFECT_CONTROL_SESSION")
        }
        ContextCompat.registerReceiver(
            this, externalEventReceiver, externalFilter, ContextCompat.RECEIVER_EXPORTED,
        )

        headGestureCallController.start()
        sessionTracker.start()

        PodsRepository.onSettingWrite = aacpClient::sendSetting
        PodsRepository.onSetHeadTracking = { enabled ->
            serviceScope.launch(Dispatchers.Main) {
                headGestureCallController.onTrackingPreferenceChanged(enabled)
            }
        }
        PodsRepository.onCallPermissionsChanged = headGestureCallController::start
        // Reader callbacks hold the repository lock. Enqueue media work in report order, including
        // the last in-case pause before its reset. Android 12's MediaRouter needs the main thread.
        PodsRepository.onEarDetectionEvent = { ear ->
            MediaTarget.from(PodsRepository.state.value, finalPause = true)?.let { owner ->
                serviceScope.launch(Dispatchers.Main) {
                    if (sessionTracker.allowsMedia()) mediaController.onEarStateChanged(owner, ear)
                }
            }
        }
        PodsRepository.onMediaUnavailable = { previous ->
            MediaTarget.from(previous)?.let { owner ->
                serviceScope.launch(Dispatchers.Main) { mediaController.reset(owner) }
            }
        }
        PodsRepository.onDisconnectRequested = {
            if (BuildConfig.DEBUG) DiagnosticsLog.log("Service", "Disconnect requested")
            disconnectActiveDevice()
        }
        PodsRepository.onRenameAlias = { name -> applyDeviceAliasBestEffort(name) }
        // Repository updates may hold the reader lock. Coalesce a burst and render on the next main turn.
        PodsRepository.onStateUpdatedForNotification = { surfaceRequests.trySend(Unit) }
        serviceScope.launch(Dispatchers.Main) {
            for (request in surfaceRequests) syncSurface()
        }

        // A configuration change can stop and restart the activity in one main-loop turn.
        // Conflate only the scanner's view of that turn. Publication and audio checks still
        // see the actual visibility immediately, even between the two callbacks.
        serviceScope.launch(Dispatchers.Main) {
            PodsPawApplication.activityVisibility.collect { aacpClient.onScanVisibilityChanged(it) }
        }
        serviceScope.launch {
            PodsPawApplication.activityVisibility.collect { visible ->
                if (visible) {
                    headGestureCallController.start()
                    sessionTracker.refresh()
                } else foregroundScan.clear()
                val address = session.target ?: return@collect
                if (visible && !session.suppressed && hasBluetoothPermissions(this@PodsService)) {
                    PodsRepository.refreshReadings()
                    aacpClient.refreshVisibility(address)
                } else if (!visible && !session.suppressed) {
                    releaseIfIdle()
                }
            }
        }

        serviceScope.launch {
            AppSettings.autoConnectEnabled.state.drop(1).collect { auto ->
                if (!auto) {
                    // A live or manual reader may remain. Its existence does not authorize scanning.
                    mediaController.cancelSingleEarResume()
                    foregroundScan.clear()
                    aacpClient.stopObservation()
                    session.target?.let(PodsRepository::onLidUnknown)
                }
                if (!auto && !session.manual) {
                    audioJob?.cancel()
                    idleJob?.cancel()
                    readRetryJob?.cancel()
                    if (!PodsRepository.state.value.isConnected) {
                        aacpClient.cancel()
                        session.endAutomatic()
                        if (!PodsRepository.state.value.previewDemoMode) PodsRepository.onDisconnected()
                    }
                    PodsRepository.updateLinks { it.copy(requestingMusic = false) }
                } else if (auto) {
                    aacpClient.evaluateInitialConnectionState(session)
                    queryConnectedProfiles()
                }
                syncSurface()
            }
        }

        serviceScope.launch {
            AppSettings.earDetectionAutoPlayPause.state.drop(1).collect { enabled ->
                mediaController.resetEarDetection()
                if (enabled) mediaOutput.invalidate()
            }
        }

        serviceScope.launch {
            AppSettings.resumeSingleEar.state.drop(1).collect { mediaController.cancelSingleEarResume() }
        }

        serviceScope.launch {
            combine(AppSettings.caDuckMusic.state, AppSettings.caPauseMusic.state) { duck, pause -> duck && !pause }
                .distinctUntilChanged().collect { if (!it) mediaController.stopConversationDuck() }
        }

        // Never enter the client's connection lock synchronously from a repository update.
        serviceScope.launch(Dispatchers.Main) {
            var connectedSession: Long? = null
            var preview = false
            var last = PodsRepository.state.value
            PodsRepository.state.collect { st ->
                if (last.controls.allowOffListeningMode != st.controls.allowOffListeningMode ||
                    last.controls.listeningCycleMask != st.controls.listeningCycleMask ||
                    last.phoneBatteryLevel != st.phoneBatteryLevel && AppSettings.widgetMobileBatteryEnabled.value
                ) surfaceRequests.trySend(Unit)
                last = st
                headGestureCallController.onPodsStateChanged(st)
                mediaOutput.watch(!st.previewDemoMode && st.links.music)
                if (preview != st.previewDemoMode) {
                    preview = st.previewDemoMode
                    if (preview) {
                        // Only a silent probe can still be pending when the preview becomes available.
                        audioJob?.cancel()
                        idleJob?.cancel()
                        readRetryJob?.cancel()
                        cancelManualReconnectTimeout()
                        aacpClient.cancel(stopBle = true)
                        if (!session.suppressed) session.invalidate()
                    } else if (enabled()) {
                        aacpClient.evaluateInitialConnectionState(session)
                        queryConnectedProfiles()
                    }
                }
                if (preview) {
                    connectedSession = null
                    return@collect
                }
                if (st.isConnected && st.links.sessionId != connectedSession) {
                    evaluateAudioRoute()
                }
                connectedSession = st.links.sessionId.takeIf { st.isConnected }
            }
        }

        serviceScope.launch {
            combine(
                AppSettings.liveNotificationEnabled.state,
                AppSettings.liveNotificationActions.state,
                AppSettings.lowBatteryAlertEnabled.state,
                AppSettings.lowBatteryThreshold.state,
                AppSettings.silentStandbyMonitor.state,
            ) { _, _, _, _, _ -> Unit }
                .drop(1)
                .collect { syncSurface() }
        }

        evaluateAudioRoute()
        serviceScope.launch {
            combine(AppSettings.lastDeviceAddress.state, AppSettings.autoConnectEnabled.state) { address, auto ->
                address to auto
            }.collect { (address, auto) ->
                CompanionDeviceBridge.ensureObservingPresence(this@PodsService, address, auto)
            }
        }
    }

    private fun startSource(intent: Intent?, widget: Boolean): ServiceStart =
        ServiceStart(
            intent?.getBooleanExtra(EXTRA_STARTED_FROM_BACKGROUND, true) ?: true,
            widget || intent?.getBooleanExtra(EXTRA_FOREGROUND_REQUIRED, false) == true,
        )

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val widget = intent?.action == ACTION_SET_MODE
        val start = startSource(intent, widget)
        if (start.promote || PodsPawApplication.hasVisibleActivity) promotionDenied = false
        if (start.promote && !isForeground) {
            promoteToForegroundIfNeeded()
            temporaryForeground = isForeground && !PodsRepository.state.value.isConnected
        }
        val first = !::aacpClient.isInitialized
        val button = if (intent?.action == ACTION_RECONNECT) {
            ReconnectRequest(
                ReconnectTarget(intent.getStringExtra(EXTRA_RECONNECT_ADDRESS), intent.getLongExtra(EXTRA_SESSION, -1L)),
                intent.getLongExtra(EXTRA_PRESSED_AT, -1L),
            ).takeIf { it.current(session, PodsRepository.state.value, SystemClock.elapsedRealtime()) }
        } else null
        val eligible = start.mayInitialize(
            isForeground, widget, PodsRepository.state.value.previewDemoMode,
            automatic = AppSettings.autoConnectEnabled.value, button = button != null,
        )
        val permitted = hasBluetoothPermissions(this)
        if (BuildConfig.DEBUG && DiagnosticsLog.isEnabled) {
            val source = when (intent?.action) {
                ACTION_CHECK_ACTIVE_PROFILES -> "check"
                ACTION_CONNECT_DEVICE -> "device"
                ACTION_RECONNECT -> "button"
                ACTION_SET_MODE -> "mode"
                null -> if (intent == null) "restart" else "default"
                else -> "other"
            }
            DiagnosticsLog.log(
                "Service",
                "Start source=$source first=$first background=${start.fromBackground} " +
                    "visible=${PodsPawApplication.hasVisibleActivity} automatic=${AppSettings.autoConnectEnabled.value} " +
                    "buttonCurrent=${button != null} permitted=$permitted eligible=$eligible",
            )
        }
        if (!permitted || first && !eligible) {
            // A cold widget action has no owning reader. Never turn a stale tap into discovery.
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (first) initializeObservers()
        val startupDevice = if (first || intent?.action == ACTION_CHECK_ACTIVE_PROFILES || intent == null) {
            aacpClient.evaluateInitialConnectionState(session)
        } else null
        when (intent?.action) {
            ACTION_SET_MODE -> applyMode(intent)
            ACTION_CONNECT_DEVICE -> {
                val device = extractBluetoothDevice(intent)
                if (device != null && AppSettings.autoConnectEnabled.value) {
                    val candidate = toCandidate(device)
                    if (candidate != null) {
                        bluetoothCoordinator.onAclConnected(candidate)
                    }
                }
            }
            ACTION_RECONNECT -> {
                if (button != null) handleManualReconnect(button)
            }
            ACTION_CHECK_ACTIVE_PROFILES,
            null,
            -> {
                if (enabled()) {
                    if (start.mayProbeOnReturn(PodsPawApplication.hasVisibleActivity) &&
                        aacpClient.activeDeviceAddress == null
                    ) {
                        foregroundScan.clear()
                        startupDevice?.let { device ->
                            val model = PodsRepository.timingModelFor(device.address)
                            val state = PodsRepository.state.value
                            if (!session.mayRefreshRead(device.address, state.links, SystemClock.elapsedRealtime())) return@let
                            val canRecognize = aacpClient.canRecognizeNearby(device.address)
                            if (session.mayProbeOnReturn(device.address, state, model?.id, canRecognize)) {
                                readDevice(device, silent = true)
                            } else if (canRecognize && session.mayProbeOnReturn(device.address, state, model?.id, false)) {
                                foregroundScan.defer(device.address, session, aacpClient.readGeneration)
                                DiagnosticsLog.log("Service", "Awaiting a recognized foreground scan or profile")
                            }
                        }
                    }
                    queryConnectedProfiles()
                }
            }
        }
        syncSurface()
        return if (AppSettings.autoConnectEnabled.value) START_STICKY else START_NOT_STICKY
    }

    @Synchronized
    private fun promoteToForegroundIfNeeded(
        state: PodsUiState = PodsRepository.state.value.forSystemSurface(),
        activeEqCurve: TargetCurve? = PodsRepository.activeEqCurve(),
        activeEqCustomName: String? = PodsRepository.activeEqCustomName(),
    ): Notification? {
        if (isForeground || promotionDenied) return null
        val showActions = AppSettings.liveNotificationActions.value
        val notification = notificationManager.buildLiveNotification(
            state = state,
            activeEqCurve = activeEqCurve,
            showActions = state.isConnected && showActions,
            activeEqCustomName = activeEqCustomName,
        )
        return try {
            startForeground(
                PodsNotificationManager.NOTIF_ID_LIVE_STATUS,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
            isForeground = true
            notificationManager.markLiveNotificationPosted(
                state = state,
                activeEqCurve = activeEqCurve,
                showActions = showActions,
                activeEqCustomName = activeEqCustomName,
            )
            null
        } catch (e: ForegroundServiceStartNotAllowedException) {
            promotionDenied = true
            DiagnosticsLog.log("Service", "FGS promotion deferred (API 31+ policy): ${e.javaClass.simpleName}")
            if (state.isConnected) notification else null
        } catch (t: Throwable) {
            promotionDenied = true
            DiagnosticsLog.log("Service", "startForeground skipped: ${t.javaClass.simpleName}")
            if (state.isConnected) notification else null
        }
    }

    @Synchronized
    private fun syncSurface() {
        val observed = PodsRepository.state.value
        val state = observed.forSystemSurface()
        val eqCurve = PodsRepository.activeEqCurve()
        val eqCustomName = PodsRepository.activeEqCustomName()
        var fallbackLiveNotification: Notification? = null
        val lifetime = StatusLifetime.resolve(
            state = observed,
            live = AppSettings.liveNotificationEnabled.value,
            standby = AppSettings.silentStandbyMonitor.value,
            auto = AppSettings.autoConnectEnabled.value,
            temporaryForeground = temporaryForeground,
            awaitingReply = session.reads.awaitingReply && aacpClient.activeDeviceAddress != null,
        )
        temporaryForeground = lifetime == StatusLifetime.STARTING
        if (lifetime == StatusLifetime.LIVE || lifetime == StatusLifetime.STANDBY) {
            fallbackLiveNotification = promoteToForegroundIfNeeded(
                state = state,
                activeEqCurve = eqCurve,
                activeEqCustomName = eqCustomName,
            )
        } else if (isForeground && lifetime == StatusLifetime.IDLE) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            isForeground = false
            notificationManager.onForegroundRemoved()
        }
        notificationManager.update(
            // Preserve actual in-case charging evidence even when standby hides it from the widget.
            if (observed.previewDemoMode) state else observed,
            eqCurve,
            lifetime = lifetime,
            fallbackLiveNotification = fallbackLiveNotification,
            activeEqCustomName = eqCustomName,
        )
        val widgets = PodsWidgetUpdater.snapshot(observed)
        PodsWidgetUpdater.updateChanged(this, widgets, lastWidgets)
        lastWidgets = widgets
    }

    private fun evaluateAudioRoute() {
        val before = PodsRepository.state.value
        val links = before.links
        val active = links.music && !before.previewDemoMode && mediaOutput.selected(before.deviceAddress)
        if (links.routed != active) {
            DiagnosticsLog.log("Service", "Target media output=$active")
            mediaController.reset()
            PodsRepository.updateLinks {
                if (it.sessionId == links.sessionId && it.music == links.music) it.copy(routed = active) else it
            }
        }
        val state = PodsRepository.state.value
        if (active && state.links.sessionId == links.sessionId && sessionTracker.allowsMedia()) {
            // Music can precede initial wear, and the route can stay selected through a call.
            MediaTarget.from(state)?.let { mediaController.establishBaseline(it, state.earDetection) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun applyDeviceAliasBestEffort(name: String) {
        val address = PodsRepository.state.value.deviceAddress ?: return
        if (!BluetoothAacpClient.hasBluetoothConnectPermission(this)) return
        val device = resolveDevice(address) ?: return
        if (!CompanionDeviceBridge.isAssociated(applicationContext, address)) {
            DiagnosticsLog.log("Service", "Local alias unchanged without device association")
            return
        }
        runCatching {
            // Keep a separate nickname deliberately chosen in Android settings.
            val alias = device.alias
            if (alias.isNullOrBlank() || alias == device.name) {
                val result = device.setAlias(name)
                DiagnosticsLog.log("Service", "Local alias result=$result")
            }
        }
            .onFailure { t -> DiagnosticsLog.log("Service", "setAlias skipped: ${t.javaClass.simpleName}") }
    }

    @SuppressLint("MissingPermission")
    private fun disconnectActiveDevice() {
        val address = PodsRepository.state.value.deviceAddress ?: aacpClient.activeDeviceAddress
        session.suppressAutomatic(SystemClock.elapsedRealtime())
        foregroundScan.clear()
        audioJob?.cancel()
        idleJob?.cancel()
        readRetryJob?.cancel()
        cancelManualReconnectTimeout()
        aacpClient.cancel(address)
        mediaController.reset()
        if (!PodsRepository.state.value.previewDemoMode) {
            PodsRepository.onDisconnected(DisconnectReason.NONE)
        }
        syncSurface()
    }

    override fun onDestroy() {
        serviceDestroyed = true
        if (BuildConfig.DEBUG) DiagnosticsLog.log("Service", "Destroyed")
        surfaceRequests.close()
        serviceScope.cancel()
        runCatching { unregisterReceiver(internalActionReceiver) }
        runCatching { unregisterReceiver(externalEventReceiver) }
        if (::mediaOutput.isInitialized) mediaOutput.watch(false)
        if (::headGestureCallController.isInitialized) headGestureCallController.stop()
        if (::mediaController.isInitialized) mediaController.reset()
        if (::sessionTracker.isInitialized) sessionTracker.stop()
        if (::aacpClient.isInitialized) aacpClient.stop()
        PodsRepository.stopObservingPairings()
        if (::notificationManager.isInitialized) notificationManager.dismissAll()
        PodsRepository.onSettingWrite = null
        PodsRepository.onSetHeadTracking = null
        PodsRepository.onCallPermissionsChanged = null
        PodsRepository.onEarDetectionEvent = null
        PodsRepository.onMediaUnavailable = null
        PodsRepository.onDisconnectRequested = null
        PodsRepository.onRenameAlias = null
        PodsRepository.onStateUpdatedForNotification = null
        if (!PodsRepository.state.value.previewDemoMode) {
            if (!hasBluetoothPermissions(this)) PodsRepository.onDisconnected(DisconnectReason.MISSING_PERMISSION)
            else if (::aacpClient.isInitialized) PodsRepository.onDisconnected()
        }
        // The notification observer has been detached. Retire widget buttons and values explicitly.
        PodsWidgetUpdater.updateChanged(this, PodsWidgetUpdater.snapshot())
        PodsRepository.autoEq.releaseAllBackends()
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep the companion service alive when the user swipes the UI task from Recents
        // so AirPods auto-connect and background ear-detection continue working.
        if (::aacpClient.isInitialized && AppSettings.autoConnectEnabled.value) {
            syncSurface()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val EXTRA_STARTED_FROM_BACKGROUND = "started_from_background"
        private const val EXTRA_FOREGROUND_REQUIRED = "foreground_required"
        const val ACTION_SET_MODE = "com.podspaw.action.SET_MODE"
        private const val ACTION_RECONNECT = "com.podspaw.action.RECONNECT"
        private const val EXTRA_PRESSED_AT = "reconnect_pressed_at"
        private const val EXTRA_RECONNECT_ADDRESS = "reconnect_address"
        const val EXTRA_SESSION = "bluetooth_session"
        const val EXTRA_MODE_CODE = "mode_code"
        const val ACTION_CHECK_ACTIVE_PROFILES = "com.podspaw.action.CHECK_ACTIVE_PROFILES"
        const val ACTION_CONNECT_DEVICE = "com.podspaw.action.CONNECT_DEVICE"

        fun hasBluetoothPermissions(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED

        private fun startServiceSafely(context: Context, intent: Intent, fromBackground: Boolean) {
            fun launch(start: ServiceStart) {
                val request = Intent(intent)
                    .putExtra(EXTRA_STARTED_FROM_BACKGROUND, start.fromBackground)
                    .putExtra(EXTRA_FOREGROUND_REQUIRED, start.promote)
                if (start.promote) ContextCompat.startForegroundService(context, request)
                else context.startService(request)
            }
            val start = ServiceStart.forCheck(fromBackground, PodsPawApplication.hasVisibleActivity)
            runCatching { launch(start) }.onFailure { error ->
                DiagnosticsLog.log("Service", "Service start skipped: ${error.javaClass.simpleName}")
                if (start.promote && error is IllegalStateException) {
                    runCatching { launch(start.fallback()) }.onFailure {
                        DiagnosticsLog.log("Service", "Background start unavailable: ${it.javaClass.simpleName}")
                    }
                }
            }
        }

        fun startIfNeeded(
            context: Context,
            fromBackground: Boolean = !PodsPawApplication.hasVisibleActivity,
        ) {
            if (!AppSettings.autoConnectEnabled.value || !hasBluetoothPermissions(context) ||
                PodsRepository.state.value.previewDemoMode
            ) return
            val intent = Intent(context, PodsService::class.java)
                .setAction(ACTION_CHECK_ACTIVE_PROFILES)
            startServiceSafely(context, intent, fromBackground)
        }

        fun startForDevice(
            context: Context,
            device: BluetoothDevice,
            fromBackground: Boolean = !PodsPawApplication.hasVisibleActivity,
        ) {
            if (!AppSettings.autoConnectEnabled.value || !hasBluetoothPermissions(context) ||
                PodsRepository.state.value.previewDemoMode
            ) return
            val intent = Intent(context, PodsService::class.java)
                .setAction(ACTION_CONNECT_DEVICE)
                .putExtra(BluetoothDevice.EXTRA_DEVICE, device)
            startServiceSafely(context, intent, fromBackground)
        }

        /** Only the dashboard and quick sheet's explicit connection buttons grant manual intent. */
        internal fun requestReconnect(context: Context, target: ReconnectTarget) {
            val pressedAt = SystemClock.elapsedRealtime()
            val matches = target.matches(PodsRepository.state.value)
            if (BuildConfig.DEBUG) DiagnosticsLog.log("Service", "Connect pressedAt=$pressedAt current=$matches")
            if (!matches) return
            if (!hasBluetoothPermissions(context)) {
                PodsRepository.onDisconnected(DisconnectReason.MISSING_PERMISSION)
                return
            }
            runCatching {
                context.startService(
                    Intent(context, PodsService::class.java).setAction(ACTION_RECONNECT)
                        .putExtra(EXTRA_RECONNECT_ADDRESS, target.address)
                        .putExtra(EXTRA_SESSION, target.sessionId)
                        .putExtra(EXTRA_PRESSED_AT, pressedAt),
                )
            }.onFailure { t ->
                DiagnosticsLog.log("Service", "requestReconnect skipped: ${t.javaClass.simpleName}")
            }
        }
    }
}
