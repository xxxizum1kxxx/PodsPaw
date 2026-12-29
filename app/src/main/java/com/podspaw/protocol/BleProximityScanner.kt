package com.podspaw.protocol

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.podspaw.PodsPawApplication
import com.podspaw.data.DiagnosticsLog
import java.util.Base64

data class BleProximityStatus(
    val address: String,
    val modelName: String,
    val leftBattery: Int?,
    val rightBattery: Int?,
    val caseBattery: Int?,
    val leftCharging: Boolean,
    val rightCharging: Boolean,
    val caseCharging: Boolean,
    val leftInEar: Boolean,
    val rightInEar: Boolean,
    val lidOpen: Boolean,
    val exactPrecision: Boolean,
    val caseFromCache: Boolean = false,
    val lidReliable: Boolean = true,
    val sampleMs: Long? = runCatching { android.os.SystemClock.elapsedRealtime() }.getOrNull(),
    val delayed: Boolean = false,
    // Only decoded advertisements carry an order. Other callers already supply physical sides.
    internal val reversedWearBits: Boolean? = null,
) {
    val hasLiveReading: Boolean
        get() = leftBattery != null || rightBattery != null || (caseBattery != null && !caseFromCache)
}

/**
 * Pure-Kotlin decoder for Apple Continuity Proximity Pairing BLE advertisements
 * (`Manufacturer ID 0x004C`, header `0x07 0x19`).
 */
object AppleProximityDecoder {
    const val APPLE_MANUFACTURER_ID = 0x004C
    internal const val RECORD_BYTES = 2 + 0x19 // Type, length, then 25 bytes of proximity data.

    private val modelNames = mapOf(
        0x0E20 to "AirPods Pro 1",
        0x1420 to "AirPods Pro 2",
        0x2420 to "AirPods Pro 2 (USB-C)",
        0x2720 to "AirPods Pro 3",
        0x0220 to "AirPods 1",
        0x0F20 to "AirPods 2",
        0x1320 to "AirPods 3",
        0x1920 to "AirPods 4",
        0x1B20 to "AirPods 4 (ANC)",
        // Both hints identify the family. Only device information distinguishes the cases.
        0x3020 to "AirPods 5",
        0x3620 to "AirPods 5",
        0x0A20 to "AirPods Max",
        0x1F20 to "AirPods Max (USB-C)",
        0x2D20 to "AirPods Max 2",
    )

    fun decode(
        address: String,
        data: ByteArray,
        encKey: ByteArray? = null,
    ): BleProximityStatus? {
        if (data.size < RECORD_BYTES) return null
        if (data[0] != 0x07.toByte() || data[1] != 0x19.toByte()) return null

        val modelId = ((data[3].toInt() and 0xFF) shl 8) or (data[4].toInt() and 0xFF)
        val modelName = modelNames[modelId] ?: "AirPods"

        val status = data[5].toInt() and 0xFF
        val lid = data[8].toInt() and 0xFF
        val lidOpen = ((lid shr 3) and 0x01) == 0

        val primaryLeft = ((status shr 5) and 0x01) == 1
        val thisInCase = ((status shr 6) and 0x01) == 1
        // Pixel captures paired with direct positions reverse the two wear bits on these
        // products. The primary, battery order and charging flags are independent of wear.
        val reversedWear = modelId == 0x2720 || modelId == 0x1B20
        val leftUsesBit3 = primaryLeft xor thisInCase xor reversedWear
        val leftInEar = (status and (if (leftUsesBit3) 0x08 else 0x02)) != 0
        val rightInEar = (status and (if (leftUsesBit3) 0x02 else 0x08)) != 0
        val flipped = !primaryLeft

        val decrypted = encKey?.let {
            // Any following manufacturer record is outside the declared proximity payload.
            val record = if (data.size == RECORD_BYTES) data else data.copyOf(RECORD_BYTES)
            BluetoothCryptography.decryptProximityTail(record, it)
        }
        if (decrypted != null && decrypted.size == 16) {
            val lByte = decrypted[if (flipped) 2 else 1].toInt() and 0xFF
            val rByte = decrypted[if (flipped) 1 else 2].toInt() and 0xFF
            val cByte = decrypted[3].toInt() and 0xFF
            val leftLevel = (lByte and 0x7F).takeIf { lByte != 0xFF && it in 0..100 }
            val rightLevel = (rByte and 0x7F).takeIf { rByte != 0xFF && it in 0..100 }
            val caseLevel = (cByte and 0x7F).takeIf { cByte != 0xFF && it in 0..100 }
            return BleProximityStatus(
                address = address,
                modelName = modelName,
                leftBattery = leftLevel,
                rightBattery = rightLevel,
                caseBattery = caseLevel,
                leftCharging = leftLevel != null && (lByte and 0x80) != 0,
                rightCharging = rightLevel != null && (rByte and 0x80) != 0,
                caseCharging = caseLevel != null && (cByte and 0x80) != 0,
                leftInEar = leftInEar,
                rightInEar = rightInEar,
                reversedWearBits = reversedWear,
                lidReliable = thisInCase,
                lidOpen = lidOpen,
                exactPrecision = true,
            )
        }

        // Unencrypted 10%-step fallback nibbles
        val podsBattery = data[6].toInt() and 0xFF
        val flagsCase = data[7].toInt() and 0xFF
        val leftNib = if (flipped) (podsBattery shr 4) and 0x0F else podsBattery and 0x0F
        val rightNib = if (flipped) podsBattery and 0x0F else (podsBattery shr 4) and 0x0F
        val caseNib = flagsCase and 0x0F
        val flags = (flagsCase shr 4) and 0x0F

        fun nibToPct(n: Int): Int? = when (n) {
            in 0x0..0x9 -> n * 10
            in 0xA..0xE -> 100
            else -> null
        }

        val leftBattery = nibToPct(leftNib)
        val rightBattery = nibToPct(rightNib)
        val caseBattery = nibToPct(caseNib)

        return BleProximityStatus(
            address = address,
            modelName = modelName,
            leftBattery = leftBattery,
            rightBattery = rightBattery,
            caseBattery = caseBattery,
            leftCharging = leftBattery != null && (if (flipped) (flags and 0x02) != 0 else (flags and 0x01) != 0),
            rightCharging = rightBattery != null && (if (flipped) (flags and 0x01) != 0 else (flags and 0x02) != 0),
            caseCharging = caseBattery != null && (flags and 0x04) != 0,
            leftInEar = leftInEar,
            rightInEar = rightInEar,
            reversedWearBits = reversedWear,
            lidReliable = thisInCase,
            lidOpen = lidOpen,
            exactPrecision = false,
        )
    }
}

/**
 * A Max reports one headset. LibrePods' headset reader takes the first available level
 * with its own charging bit. Discard the fields that describe a pair of earbuds and a lid.
 * A recognized advertisement may narrow this observation but cannot grant product authority.
 */
internal fun BleProximityStatus.forProduct(product: AirPodsModelSpec?): BleProximityStatus {
    if ((product ?: advertisedModel(modelName))?.formFactor != AirPodsFormFactor.MAX) {
        // Direct or paired model evidence can supersede the advertising ID. Resolve once,
        // since the service and the repository both normalize incoming observations.
        if (product == null || reversedWearBits == null || leftInEar == rightInEar) return this
        val reversed = product.id == AirPodsModels.AirPodsPro3.id || product.id == AirPodsModels.AirPods4ANC.id
        if (reversed == reversedWearBits) return this
        return copy(leftInEar = rightInEar, rightInEar = leftInEar, reversedWearBits = null)
    }
    if (rightBattery == null && caseBattery == null && !rightCharging && !caseCharging &&
        !lidReliable && !lidOpen && !leftInEar && !rightInEar && !caseFromCache
    ) return this
    val level = leftBattery ?: rightBattery ?: caseBattery.takeUnless { caseFromCache }
    val charging = when {
        leftBattery != null -> leftCharging
        rightBattery != null -> rightCharging
        else -> level != null && caseCharging
    }
    return copy(
        leftBattery = level, leftCharging = charging,
        rightBattery = null, rightCharging = false, caseBattery = null, caseCharging = false,
        caseFromCache = false, lidReliable = false, lidOpen = false, leftInEar = false, rightInEar = false,
    )
}

/** A late scan can supply battery evidence, never a lid transition or a wear event. */
internal fun BleProximityStatus.atDelivery(now: Long): BleProximityStatus? {
    val stamp = sampleMs ?: return null
    if (stamp <= 0L || stamp > now) return null
    return when (now - stamp) {
        in 0..LID_CLOSE_TIMEOUT_MS -> this
        in 0..BATTERY_HINT_MS -> if (!hasLiveReading) null else copy(
            delayed = true, lidReliable = false, lidOpen = false, leftInEar = false, rightInEar = false,
        )
        else -> null
    }
}

/**
 * Low-overhead BLE proximity scanner for AirPods lid-open and pre-L2CAP battery updates.
 * Automatically verifies RPA against the stored IRK when available and decrypts 1%-resolution
 * battery bytes using ENC_KEY.
 */
class BleProximityScanner(
    private val context: Context,
    private val onLidUnknown: (String) -> Unit = {},
    private val onUnavailable: (String) -> Unit = {},
    private val onStatus: (BleProximityStatus) -> Unit,
) {
    private var scanner: BluetoothLeScanner? = null
    private var callback: ScanCallback? = null
    private val demand = ProximityScanDemand()
    private val window = ProximityScanWindow()
    private val endBurst = Runnable { applyWindow() }
    private var fast = false
    private var compatibilityMode = false
    private var identity = ProximityScanIdentity()
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val history = ProximityScanHistory()
    private val checkLid = Runnable { checkLidDeadline() }
    private var owner: String? = null
    private var lastClockLog = -1L
    private var scanRound = 0
    private val outcomes = linkedMapOf<String, Int>()
    private var total = 0
    private var lastLogged: BleProximityStatus? = null

    private fun count(reason: String) {
        if (!DiagnosticsLog.isEnabled) return
        val n = (outcomes[reason] ?: 0) + 1
        outcomes[reason] = n
        total++
        if (n == 1 || total % 16 == 0) report()
    }

    @Synchronized
    fun report() {
        if (total > 0) DiagnosticsLog.log("BLE", "round=$scanRound callbacks=$total $outcomes")
    }

    @Synchronized
    fun forget(address: String) {
        if (owner == address) select(null, automatic = false)
        context.getSharedPreferences("podspaw_keys", Context.MODE_PRIVATE).edit {
            remove("IRK:$address")
            remove("ENC_KEY:$address")
        }
    }

    /** Registration and a known identity are both necessary to wait for this device. */
    @Synchronized
    internal fun canRecognize(address: String): Boolean =
        callback != null && checkScanPermission() && owner.equals(address, ignoreCase = true) && identity.irk != null

    @Synchronized
    fun select(address: String?, automatic: Boolean, refresh: Boolean = false) {
        updateOwner(address)
        when (demand.update(address, automatic, refresh)) {
            ProximityScanDemand.Change.CHECK -> start()
            ProximityScanDemand.Change.STOP -> stop()
            ProximityScanDemand.Change.KEEP -> Unit
        }
    }

    private fun updateOwner(address: String?) {
        if (owner == address) return
        report()
        outcomes.clear()
        total = 0
        scanRound++
        owner = address
        lastLogged = null
        history.reset(SystemClock.elapsedRealtimeNanos())
        lastClockLog = -1L
        handler.removeCallbacks(checkLid)
        val sp = context.getSharedPreferences("podspaw_keys", Context.MODE_PRIVATE)
        fun load(name: String) = address?.let {
            sp.getString("$name:$it", null)?.let { raw -> runCatching { Base64.getDecoder().decode(raw) }.getOrNull() }
        }
        identity = ProximityScanIdentity(load("IRK"), load("ENC_KEY"))
    }

    @Synchronized
    fun setProximityKeys(address: String, irkBytes: ByteArray?, encKeyBytes: ByteArray?) {
        if (owner != address) return
        val next = identity.updated(irkBytes, encKeyBytes)
        if (next === identity) return
        identity = next
        // A queued result could belong to the previous credentials. Let the
        // last valid observation expire at its original deadline.
        history.reset(SystemClock.elapsedRealtimeNanos(), keepLidDeadline = true)
        lastLogged = null
        context.getSharedPreferences("podspaw_keys", Context.MODE_PRIVATE).edit {
            putString("IRK:$address", next.irk?.let { Base64.getEncoder().encodeToString(it) })
            putString("ENC_KEY:$address", next.encKey?.let { Base64.getEncoder().encodeToString(it) })
        }
    }

    fun onVisibilityChanged(visible: Boolean) {
        applyWindow(visible)
        // Handler delays pause during deep sleep. Check elapsed time on return.
        if (visible) checkLidDeadline()
    }

    private fun checkLidDeadline() {
        val target = synchronized(this) {
            val wait = history.checkLid(SystemClock.elapsedRealtime()) ?: return
            handler.removeCallbacks(checkLid)
            if (wait > 0L) {
                handler.postDelayed(checkLid, wait)
                return
            }
            owner ?: return
        }
        onLidUnknown(target)
    }

    private fun applyWindow(visible: Boolean? = null) {
        val failedTarget = synchronized(this) {
            val now = SystemClock.elapsedRealtime()
            if (visible != null) window.visibilityChanged(visible, now, observing = callback != null)
            if (callback == null || !checkScanPermission() || compatibilityMode) return
            val registered = window.reconcile(
                fast, now,
                replace = { remaining ->
                    // Keep the target, ordering and lid deadline across a mode change.
                    stopRegistration()
                    register(remaining)
                },
                rearm = { remaining ->
                    handler.removeCallbacks(endBurst)
                    handler.postDelayed(endBurst, remaining)
                },
            )
            if (registered) return
            owner
        }
        // A foreground probe may already have deferred to the old registration.
        failedTarget?.let(onUnavailable)
    }

    @Synchronized
    private fun start(): Boolean {
        if (owner == null) return false
        if (callback != null) return checkScanPermission()
        val now = SystemClock.elapsedRealtime()
        window.visibilityChanged(PodsPawApplication.hasVisibleActivity, now)
        return register(window.remainingMs(now))
    }

    /** Permission can disappear while this callback or a foreground boost is still registered. */
    private fun checkScanPermission(): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
            PackageManager.PERMISSION_GRANTED
        ) return true
        DiagnosticsLog.log("BLE", "Scan deferred: missing BLUETOOTH_SCAN permission")
        if (callback != null) {
            stopRegistration()
            history.reset(SystemClock.elapsedRealtimeNanos(), keepLidDeadline = true)
        }
        return false
    }

    @SuppressLint("MissingPermission")
    private fun register(remaining: Long): Boolean {
        if (!checkScanPermission()) return false
        val leScanner = try {
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return false
            if (!adapter.isEnabled) return false
            adapter.bluetoothLeScanner ?: return false
        } catch (_: SecurityException) {
            DiagnosticsLog.log("BLE", "Scanner access revoked before registration")
            return false
        }
        scanner = leScanner

        val mfg = ByteArray(AppleProximityDecoder.RECORD_BYTES).also { it[0] = 0x07; it[1] = 0x19 }
        val mask = ByteArray(mfg.size).also { it[0] = -1; it[1] = -1 }
        val filter = ScanFilter.Builder()
            .setManufacturerData(AppleProximityDecoder.APPLE_MANUFACTURER_ID, mfg, mask)
            .build()
        fast = !compatibilityMode && remaining > 0
        val mode = if (fast) ScanSettings.SCAN_MODE_LOW_LATENCY else ScanSettings.SCAN_MODE_BALANCED
        val builder = ScanSettings.Builder().setScanMode(mode).setReportDelay(0L)
        val passive = !compatibilityMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
            ProximityScanType.requestPassive(builder, Build.VERSION.SDK_INT_FULL)

        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                handleScanResult(this, result)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                // Preserve both edges of a short open/close cycle delivered in reverse order.
                for (result in results.sortedBy { it.timestampNanos }) handleScanResult(this, result)
            }

            override fun onScanFailed(errorCode: Int) {
                val target = synchronized(this@BleProximityScanner) {
                    if (callback !== this) return
                    DiagnosticsLog.log("BLE", "Scan failed: error=$errorCode")
                    if (failedRegistration(errorCode == SCAN_FAILED_FEATURE_UNSUPPORTED && (passive || fast))) return
                    owner
                }
                // A successful compatibility registration still owns the scan.
                target?.let(onUnavailable)
            }
        }
        callback = cb
        return try {
            leScanner.startScan(listOf(filter), builder.build(), cb)
            if (fast) handler.postDelayed(endBurst, window.remainingMs(SystemClock.elapsedRealtime()))
            DiagnosticsLog.log("BLE", "Proximity scanner started passive=$passive fast=$fast")
            true
        } catch (t: RuntimeException) {
            DiagnosticsLog.log("BLE", "Scan start skipped: ${t.javaClass.simpleName}")
            failedRegistration((passive || fast) && (t is IllegalArgumentException || t is UnsupportedOperationException))
        }
    }

    private fun failedRegistration(unsupported: Boolean): Boolean {
        handler.removeCallbacks(endBurst)
        callback = null
        scanner = null
        if (!unsupported || compatibilityMode) return false
        compatibilityMode = true
        return register(0)
    }

    @Synchronized
    fun stop() {
        demand.update(null, automatic = false)
        report()
        handler.removeCallbacks(checkLid)
        history.reset(SystemClock.elapsedRealtimeNanos())
        stopRegistration()
    }

    @SuppressLint("MissingPermission")
    private fun stopRegistration() {
        handler.removeCallbacks(endBurst)
        val cb = callback
        callback = null
        val leScanner = scanner
        scanner = null
        if (cb != null) {
            runCatching { leScanner?.stopScan(cb) }
        }
    }

    private fun traceClock(sample: Long, elapsed: Long, matched: Boolean) {
        if (!DiagnosticsLog.isEnabled || lastClockLog >= 0 && elapsed - lastClockLog < 10_000L) return
        lastClockLog = elapsed
        val uptime = SystemClock.uptimeMillis()
        val candidate = proximitySampleMs(sample, elapsed, uptime)
        DiagnosticsLog.log("BLE", "scan age ms elapsed=${elapsed - sample} awake=${uptime - sample} " +
            "candidate=${candidate?.let { elapsed - it }} matched=$matched")
    }

    private fun traceStatus(status: BleProximityStatus, age: Long) {
        if (!DiagnosticsLog.isEnabled) return
        // Suppress repeated log formatting only. Each sample still refreshes the policy.
        val comparable = status.copy(sampleMs = null, lidOpen = status.lidReliable && status.lidOpen)
        if (lastLogged == comparable) return
        lastLogged = comparable
        with(status) {
            val summary = "L=$leftBattery(c=$leftCharging) R=$rightBattery(c=$rightCharging) " +
                "C=$caseBattery(c=$caseCharging,cache=$caseFromCache) inEar=$leftInEar/$rightInEar " +
                "delayed=$delayed lid=${lidOpen.takeIf { lidReliable }} exact=$exactPrecision"
            DiagnosticsLog.log("BLE", "ADV $address $summary ageMs=$age hint=$modelName")
        }
    }

    private fun handleScanResult(source: ScanCallback, result: ScanResult) {
        val status = synchronized(this) {
            if (source !== callback) return
            val target = owner ?: return count("noTarget")
            val stampNanos = result.timestampNanos
            val nowNanos = SystemClock.elapsedRealtimeNanos()
            val elapsed = nowNanos / 1_000_000L
            val sample = stampNanos / 1_000_000L
            val age = elapsed - sample
            history.rejectReason(stampNanos, nowNanos)?.let {
                if (it == "expired") traceClock(sample, elapsed, matched = false)
                return count(it)
            }
            if (!checkScanPermission()) return
            val data = result.scanRecord?.getManufacturerSpecificData(AppleProximityDecoder.APPLE_MANUFACTURER_ID)
                ?: return count("noPayload")
            val addr = result.device.address ?: return count("noAddress")
            if (!addr.equals(target, true)) {
                if (identity.irk == null) return count("noIdentity")
                if (!identity.matches(addr, BluetoothCryptography::verifyRpa)) return count("unmatched")
            }
            traceClock(sample, elapsed, matched = true)
            val decoded = AppleProximityDecoder.decode(target, data, identity.encKey) ?: return count("invalid")
            val merged = decoded.copy(sampleMs = sample).atDelivery(elapsed) ?: return count("expired")
            count(if (merged.delayed) "batteryHint" else "accepted")
            if (history.accepted(stampNanos, merged.delayed)) {
                handler.postDelayed(checkLid, LID_CLOSE_TIMEOUT_MS - age)
            }
            traceStatus(merged, age)
            merged
        }
        // Direct reads can acquire the connection lock. Release the scanner lock first.
        onStatus(status)
    }
}
