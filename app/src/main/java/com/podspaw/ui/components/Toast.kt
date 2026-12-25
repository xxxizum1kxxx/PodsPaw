package com.podspaw.ui.components

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long a completion toast stays on screen before sliding away (Pawify D6). */
const val ToastHoldMillis = 820L

val LocalSnackbarHost = staticCompositionLocalOf { SnackbarHostState() }

/** App-root scope so a toast survives the screen that fired it (e.g. right before pop). */
val LocalToastScope = staticCompositionLocalOf<CoroutineScope?> { null }

/**
 * Completion toast holding for [ToastHoldMillis] (820ms) with checkmark visual,
 * then dismissing smoothly. Cancels any prior active toast immediately.
 */
@Composable
fun rememberToast(): (String) -> Unit {
    val host = LocalSnackbarHost.current
    val local = rememberCoroutineScope()
    val scope = LocalToastScope.current ?: local
    return remember(host, scope) {
        var activeJob: Job? = null
        { msg: String ->
            activeJob?.cancel()
            activeJob = scope.launch {
                host.currentSnackbarData?.dismiss()
                val showJob = launch {
                    host.showSnackbar(
                        message = msg,
                        duration = SnackbarDuration.Indefinite,
                    )
                }
                delay(ToastHoldMillis)
                host.currentSnackbarData?.dismiss()
                showJob.cancel()
            }
            Unit
        }
    }
}
