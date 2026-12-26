package com.podspaw.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Coalesces high-frequency slider drag values (60-120 Hz) into bounded-rate outbound writes
 * while keeping local UI state responsive on every frame and guaranteeing that the final
 * value is committed on release via [onValueChangeFinished].
 */
class SliderWriteCoalescer<T>(
    private val scope: CoroutineScope,
    private val intervalMs: Long = DEFAULT_INTERVAL_MS,
    private val onEmit: (T) -> Unit,
) {
    private var windowJob: Job? = null
    private var hasPending = false
    private var pendingValue: T? = null
    private var hasEmittedInGesture = false
    private var lastEmittedInGesture: T? = null

    fun onValueChanged(value: T) {
        if (hasEmittedInGesture && value == lastEmittedInGesture && !hasPending) return
        if (windowJob?.isActive == true) {
            pendingValue = value
            hasPending = true
            return
        }
        emitNow(value)
        startCooldownWindow()
    }

    fun onValueChangeFinished(finalValue: T) {
        windowJob?.cancel()
        windowJob = null
        val shouldEmit = hasPending || !hasEmittedInGesture || finalValue != lastEmittedInGesture
        hasPending = false
        pendingValue = null
        if (shouldEmit) {
            onEmit(finalValue)
        }
        hasEmittedInGesture = false
        lastEmittedInGesture = null
    }

    fun commitNow(value: T) {
        windowJob?.cancel()
        windowJob = null
        hasPending = false
        pendingValue = null
        hasEmittedInGesture = false
        lastEmittedInGesture = null
        onEmit(value)
    }

    fun cancel() {
        windowJob?.cancel()
        windowJob = null
        hasPending = false
        pendingValue = null
        hasEmittedInGesture = false
        lastEmittedInGesture = null
    }

    private fun emitNow(value: T) {
        hasEmittedInGesture = true
        lastEmittedInGesture = value
        onEmit(value)
    }

    private fun startCooldownWindow() {
        windowJob = scope.launch {
            while (true) {
                delay(intervalMs)
                if (!hasPending) break
                val next = pendingValue
                hasPending = false
                pendingValue = null
                @Suppress("UNCHECKED_CAST")
                val typed = next as T
                if (!hasEmittedInGesture || typed != lastEmittedInGesture) {
                    emitNow(typed)
                } else {
                    break
                }
            }
        }
    }

    companion object {
        const val DEFAULT_INTERVAL_MS = 60L
    }
}
