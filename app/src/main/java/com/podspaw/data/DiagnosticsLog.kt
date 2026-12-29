package com.podspaw.data

import android.util.Log
import com.podspaw.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * In-memory ring buffer for diagnostics & crash snapshots (Pawify rule A4).
 * Replaces noisy socket-failure notification spam with a clean, copyable log viewer.
 */
object DiagnosticsLog {
    private const val MAX_ENTRIES = 200
    private val startNs = System.nanoTime()
    private val address = Regex("(?i)(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}")
    private val devices = mutableMapOf<String, Int>()
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val entries = ArrayDeque<String>(MAX_ENTRIES)
    private var journal: BluetoothJournal? = null
    private var bootTimeMs: () -> Long = { android.os.SystemClock.elapsedRealtime() }
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    @Volatile
    private var enabled: Boolean = BuildConfig.DEBUG

    val isEnabled: Boolean get() = enabled

    @Synchronized
    internal fun attachDebugJournal(
        target: BluetoothJournal?,
        elapsed: () -> Long = { android.os.SystemClock.elapsedRealtime() },
    ) {
        if (!BuildConfig.DEBUG) return
        journal = target
        bootTimeMs = elapsed
    }

    @Synchronized
    fun setEnabled(value: Boolean) {
        enabled = value
    }

    /** Verbose protocol metadata for adb. Keep packet traces out of both local logs. */
    internal inline fun traceAacp(message: () -> String) {
        if (!isEnabled) return
        runCatching { Log.d("PodsPawAACP", message()) }
    }

    private fun sanitize(value: String): String = address.replace(value) { match ->
        val key = match.value.uppercase(Locale.US).replace('-', ':')
        val id = devices[key] ?: if (devices.size < MAX_ENTRIES) (devices.size + 1).also { devices[key] = it } else null
        if (id == null) "device#?" else "device#$id"
    }.replace('\r', ' ').replace('\n', ' ')

    @Synchronized
    fun log(tag: String, message: String) {
        if (!enabled) return
        val now = Date()
        val stamp = timeFormat.format(now)
        val safe = sanitize(message)
        val elapsed = (System.nanoTime() - startNs) / 1_000_000
        val line = "[$stamp +${elapsed}ms] ${sanitize(tag)}: $safe"
        if (entries.size >= MAX_ENTRIES) entries.removeFirst()
        entries.addLast(line)
        _lines.value = entries.toList()
        // Only audited events with pseudonymous addresses. Exclude crash messages, EQ
        // profile names, raw protocol traces and third-party exception descriptions.
        if (BuildConfig.DEBUG && journal != null) {
            when (tag) {
                "App", "Diagnostics", "BLE", "AACP", "L2CAP", "Service", "Companion", "Pods",
                "Dashboard", "Battery", "Listening", "Media", "Stem", "CA", "Settings" ->
                    journal?.append("wallMs=${now.time} bootMs=${bootTimeMs()} $line")
            }
        }
        runCatching { Log.d("PodsPawDiag", line) }
    }

    @Synchronized
    fun dumpText(header: String = ""): String = buildString {
        if (header.isNotBlank()) {
            appendLine(sanitize(header))
            appendLine("---")
        }
        entries.forEach { appendLine(it) }
    }

    @Synchronized
    fun clear() {
        entries.clear()
        devices.clear()
        journal?.clear()
        _lines.value = emptyList()
    }
}
