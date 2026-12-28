package com.podspaw.protocol

import android.os.Build

internal const val LID_CLOSE_TIMEOUT_MS = 3_500L
internal const val BATTERY_HINT_MS = 10_000L

/** Selection follows the paired device. Observation follows the user's automatic connection setting. */
internal class ProximityScanDemand {
    enum class Change { CHECK, STOP, KEEP }

    private var requested: String? = null

    fun update(address: String?, automatic: Boolean, refresh: Boolean = false): Change {
        val previous = requested
        requested = address?.takeIf { automatic && it.isNotBlank() }
        return when {
            requested == null -> if (previous == null) Change.KEEP else Change.STOP
            refresh || requested != previous -> Change.CHECK
            else -> Change.KEEP
        }
    }
}

/**
 * Compare clocks for diagnostics only. A delayed scan can appear fresh on the
 * uptime clock by coincidence when the phone slept during the delay.
 */
internal fun proximitySampleMs(stampMs: Long, elapsedMs: Long, uptimeMs: Long): Long? {
    if (stampMs <= 0 || stampMs > elapsedMs) return null
    val elapsedAge = elapsedMs - stampMs
    if (elapsedAge <= LID_CLOSE_TIMEOUT_MS) return stampMs
    if (elapsedAge <= BATTERY_HINT_MS) return null
    val awakeAge = uptimeMs - stampMs
    if (awakeAge !in 0..LID_CLOSE_TIMEOUT_MS) return null
    return elapsedMs - awakeAge
}

/** One selected device, shared across foreground and balanced registrations. */
internal class ProximityScanHistory {
    private var lastNanos = 0L
    private var lidDeadline: Long? = null

    fun reset(nowNanos: Long, keepLidDeadline: Boolean = false) {
        lastNanos = nowNanos
        if (!keepLidDeadline) lidDeadline = null
    }

    /** ScanResult timestamps use time since boot, including sleep. Only verified samples advance the cursor. */
    fun rejectReason(stampNanos: Long, nowNanos: Long): String? = when {
        stampNanos < 1_000_000L || stampNanos > nowNanos -> "invalidTime"
        stampNanos <= lastNanos -> "duplicateOrOlder"
        nowNanos - stampNanos > BATTERY_HINT_MS * 1_000_000L -> "expired"
        else -> null
    }

    /** True when a first timer is needed. Subsequent frames only move its deadline. */
    fun accepted(stampNanos: Long, delayed: Boolean): Boolean {
        lastNanos = stampNanos
        if (delayed) return false
        val arm = lidDeadline == null
        lidDeadline = stampNanos / 1_000_000L + LID_CLOSE_TIMEOUT_MS
        return arm
    }

    /** A zero return consumes the deadline, including a wake after deep sleep. */
    fun checkLid(nowMs: Long): Long? {
        val due = lidDeadline ?: return null
        if (nowMs < due) return due - nowMs
        lidDeadline = null
        return 0L
    }
}

/** Per-target scan credentials and a bounded cache of address matches, owned by the scanner lock. */
internal class ProximityScanIdentity(irk: ByteArray? = null, encKey: ByteArray? = null) {
    val irk = irk?.takeIf { it.size == KEY_BYTES }?.copyOf()
    val encKey = encKey?.takeIf { it.size == KEY_BYTES }?.copyOf()
    private val addressMatches = linkedMapOf<String, Boolean>()

    /** Ignore malformed updates. An identity change invalidates the previous payload key. */
    fun updated(identity: ByteArray?, payload: ByteArray?): ProximityScanIdentity {
        if (identity != null && identity.size != KEY_BYTES) return this
        val nextIdentity = identity ?: irk
        val changed = !irk.contentEquals(nextIdentity)
        val nextPayload = payload?.takeIf { it.size == KEY_BYTES } ?: encKey.takeUnless { changed && irk != null }
        if (!changed && encKey.contentEquals(nextPayload)) return this
        return ProximityScanIdentity(nextIdentity, nextPayload)
    }

    /** Repeated nearby devices need one match check per identity, including nonmatches. */
    fun matches(address: String, verify: (String, ByteArray) -> Boolean): Boolean {
        val identity = irk ?: return false
        addressMatches[address]?.let { return it }
        val matchesTarget = verify(address, identity)
        if (addressMatches.size >= MAX_ADDRESSES) addressMatches.remove(addressMatches.keys.first())
        addressMatches[address] = matchesTarget
        return matchesTarget
    }

    private companion object {
        const val KEY_BYTES = 16
        const val MAX_ADDRESSES = 32
    }
}

/**
 * Listen for the advertisement itself. The complete proximity payload already fits there.
 * Active scanning can hold it while waiting for a scan response that never arrives.
 */
internal object ProximityScanType {
    // Public ScanSettings.SCAN_TYPE_PASSIVE and Builder.setScanType(int) arrived in 36.1.
    // compileSdk is 36.0, so resolve the public setter only on platforms that provide it.
    private const val PASSIVE = 1

    fun requestPassive(builder: Any, sdkFull: Int): Boolean {
        if (sdkFull <= Build.VERSION_CODES_FULL.BAKLAVA) return false
        return try {
            builder.javaClass.getMethod("setScanType", Integer.TYPE).invoke(builder, PASSIVE)
            true
        } catch (_: ReflectiveOperationException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}

/** One bounded high-duty window per foreground visit. Visibility churn must not restart scans. */
internal class ProximityScanWindow {
    private var visible = false
    private var nextAllowedMs = 0L
    private var untilMs = 0L

    fun visibilityChanged(foreground: Boolean, now: Long, observing: Boolean = true) {
        // A foreground visit before the first paired target cannot spend the scan burst.
        if (foreground && !observing) return
        if (visible == foreground) return
        visible = foreground
        if (!visible) {
            untilMs = 0L
        } else if (now >= nextAllowedMs) {
            untilMs = now + BURST_MS
            nextAllowedMs = now + COOLDOWN_MS
        }
    }

    fun remainingMs(now: Long): Long = (untilMs - now).coerceAtLeast(0L)

    /** A mode change replaces an existing registration. Its caller must handle immediate failure
     * as well as a later ScanCallback failure. Timer drift only reschedules the existing burst. */
    inline fun reconcile(
        fast: Boolean,
        now: Long,
        replace: (Long) -> Boolean,
        rearm: (Long) -> Unit,
    ): Boolean {
        val remaining = remainingMs(now)
        if (fast != (remaining > 0)) return replace(remaining)
        if (fast) rearm(remaining)
        return true
    }

    private companion object {
        const val BURST_MS = 60_000L
        const val COOLDOWN_MS = 35_000L
    }
}
