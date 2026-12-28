package com.podspaw.feature.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.podspaw.R
import com.podspaw.data.AncRestriction
import com.podspaw.ui.theme.ContinuousRoundedCornerShape
import com.podspaw.ui.theme.YoinMotion
import com.podspaw.ui.theme.explanation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Stable
internal class ModeHintState(private val scope: CoroutineScope) {
    // Retain the text until the exit spring has finished.
    var reason by mutableStateOf(AncRestriction.ONE_BUD_DISABLED)
        private set
    var visible by mutableStateOf(false)
        private set
    private var timer: Job? = null

    fun show(restriction: AncRestriction) {
        reason = restriction
        visible = true
        restartTimer()
    }

    fun onRestrictionChanged(restriction: AncRestriction?) {
        if (!visible) return
        if (restriction == null || restriction == AncRestriction.WEAR_REQUIRED && reason != restriction) {
            dismiss()
        } else {
            reason = restriction
        }
    }

    fun dismiss() {
        pauseTimer()
        visible = false
    }

    fun pauseTimer() {
        timer?.cancel()
        timer = null
    }

    fun restartTimer() {
        if (!visible) return
        pauseTimer()
        timer = scope.launch {
            delay(3_000L)
            visible = false
        }
    }
}

/** Observe releases, including after scrolling, without consuming the child's gesture. */
internal fun Modifier.observeModeHintActivity(hint: ModeHintState) = pointerInput(hint) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        hint.pauseTimer()
        try {
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
            } while (event.changes.any { it.pressed })
        } finally {
            hint.restartTimer()
        }
    }
}

@Composable
internal fun ModeHintBanner(visible: Boolean, reason: AncRestriction, onOpenControls: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(YoinMotion.smoothSpatialNoBounceSpec(), expandFrom = Alignment.Top) +
            fadeIn(YoinMotion.defaultEffectsSpec()),
        exit = shrinkVertically(YoinMotion.smoothSpatialNoBounceSpec(), shrinkTowards = Alignment.Top) +
            fadeOut(YoinMotion.fastEffectsSpec()),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
            shape = ContinuousRoundedCornerShape(18.dp),
            color = scheme.secondaryContainer,
            contentColor = scheme.onSecondaryContainer,
        ) {
            Row(
                modifier = Modifier.padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f).padding(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (reason != AncRestriction.WEAR_REQUIRED) {
                        Text(
                            stringResource(R.string.anc_transparency_only),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        stringResource(if (reason == AncRestriction.ONE_BUD_DISABLED) R.string.anc_switch_hint else reason.explanation),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSecondaryContainer.copy(alpha = 0.84f),
                    )
                }
                if (reason != AncRestriction.WEAR_REQUIRED) {
                    TextButton(
                        onClick = onOpenControls,
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        colors = ButtonDefaults.textButtonColors(
                            containerColor = scheme.onSecondaryContainer.copy(alpha = 0.10f),
                            contentColor = scheme.onSecondaryContainer,
                        ),
                    ) {
                        Text(stringResource(R.string.anc_open_controls), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
