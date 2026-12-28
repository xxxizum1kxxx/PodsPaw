package com.podspaw.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.podspaw.data.PodsRepository
import com.podspaw.data.PodsUiState
import com.podspaw.data.SliderWriteCoalescer
import com.podspaw.ui.shell.rememberPodsSlice

/** Slider gestures and confirmation sheets share the same reader lifetime. */
@Composable
internal fun rememberControlTarget() = rememberPodsSlice(PodsUiState::controlTarget)

/** Dispose the drag, local draft and delayed sends together on a reader or target change. */
@Composable
internal fun <T> HardwareSliderScope(
    onWrite: (T) -> Unit,
    content: @Composable (SliderWriteCoalescer<T>) -> Unit,
) {
    val target = rememberControlTarget()
    key(target) {
        val scope = rememberCoroutineScope()
        val write by rememberUpdatedState(onWrite)
        val slider = remember(scope) {
            SliderWriteCoalescer<T>(scope) { value -> PodsRepository.editIfCurrent(target) { write(value) } }
        }
        DisposableEffect(slider) { onDispose { slider.cancel() } }
        content(slider)
    }
}
