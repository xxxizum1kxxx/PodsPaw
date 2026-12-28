package com.podspaw.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Serialized by the repository. AirPods reports do not carry request IDs. Hold a conflicting
 * response until the deadline, but never discard it. A short burst settles on its last value.
 */
internal class ListeningRequest<T : Any>(
    val target: T?,
    private val scope: CoroutineScope,
    private val complete: (ListeningRequest<T>, T?) -> Unit,
) {
    private var latest: T? = null
    private var settle: Job? = null
    private val deadline = scope.launch {
        delay(2_000L)
        complete(this@ListeningRequest, null)
    }

    val lastReport: T? get() = latest

    fun report(value: T) {
        if (latest == value) return
        latest = value
        settle?.cancel()
        if (target == null || value == target) {
            settle = scope.launch {
                delay(150L)
                complete(this@ListeningRequest, value)
            }
        }
    }

    fun cancel() {
        settle?.cancel()
        deadline.cancel()
    }
}
