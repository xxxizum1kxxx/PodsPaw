package com.podspaw.feature.controls

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import com.podspaw.ui.theme.LocalPageBackdrop
import com.podspaw.ui.theme.YoinMotion
import com.podspaw.ui.theme.withTabularFigures
import kotlin.math.roundToInt

private val ToneBarHeight = 40.dp
private val HeldBarHeight = 44.dp

internal fun toneTrackInset(widthPx: Int, minimum: Int): Int =
    (widthPx * (minimum / 100f)).roundToInt()

/** Only slider input can reach the stop. Reports and animation frames never enter this path. */
internal class ToneFloorFeedback(private val minimum: Int) {
    private var hasInput = false
    private var latched = false

    fun input(value: Float): Boolean {
        hasInput = true
        // Require a full percentage point of travel before a return can tick again.
        if (value >= minimum + 1f) latched = false
        if (minimum <= 0 || latched || value.roundToInt() != minimum) return false
        latched = true
        return true
    }

    fun finish(value: Float): Boolean {
        // Material can finish a tap on the current value without dispatching a change.
        val tappedStop = !hasInput && minimum > 0 && value.roundToInt() == minimum
        hasInput = false
        latched = false
        return tappedStop
    }
}

/** The fill is visual only. Touch, keyboard and accessibility use a single native slider. */
@Composable
internal fun ToneVolumeSlider(
    title: String,
    level: Float,
    minimum: Int,
    editing: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    val label = "${level.roundToInt()}%"
    val target = level.coerceIn(minimum.toFloat(), 100f)
    val fill = remember(minimum) { Animatable(target) }
    val interactions = remember(minimum) { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val dragged by interactions.collectIsDraggedAsState()
    val feedback = remember(minimum) { ToneFloorFeedback(minimum) }
    val haptics = LocalHapticFeedback.current
    val threshold = if (Build.VERSION.SDK_INT >= 34) {
        HapticFeedbackType.GestureThresholdActivate
    } else {
        HapticFeedbackType.TextHandleMove
    }
    val spring = YoinMotion.fastSpatialSpec<Float>()
    LaunchedEffect(target, editing, spring) {
        if (editing) fill.snapTo(target) else fill.animateTo(target, spring)
    }
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        ToneFill(label, minimum, held = pressed || dragged || editing) {
            if (editing) target else fill.value.coerceIn(minimum.toFloat(), 100f)
        }
        Slider(
            value = target,
            valueRange = minimum.toFloat()..100f,
            interactionSource = interactions,
            onValueChange = { value ->
                if (feedback.input(value)) haptics.performHapticFeedback(threshold)
                onValueChange(value)
            },
            onValueChangeFinished = {
                if (feedback.finish(target)) haptics.performHapticFeedback(threshold)
                onValueChangeFinished()
            },
            modifier = Modifier.reserveToneMinimum(minimum).semantics {
                contentDescription = title
                stateDescription = label
            },
            // Without a separate handle, the hit position and the fill use the same full width.
            thumb = {},
            track = { Spacer(Modifier.fillMaxWidth().height(48.dp)) },
        )
    }
}

@Composable
private fun ToneFill(label: String, minimum: Int, held: Boolean, level: () -> Float) {
    // Expand inside the existing 48 dp touch area without moving adjacent rows or scaling text.
    val height by animateDpAsState(
        targetValue = if (held) HeldBarHeight else ToneBarHeight,
        animationSpec = YoinMotion.fastSpatialSpec(),
        label = "Tone volume press",
    )
    val scheme = MaterialTheme.colorScheme
    val track = if (LocalPageBackdrop.current?.dark == true) {
        scheme.primary.copy(alpha = 0.18f)
    } else scheme.surfaceContainerHighest
    val style = MaterialTheme.typography.titleMedium.withTabularFigures()
    val path = remember { Path() }
    Box(
        Modifier.fillMaxWidth().heightIn(min = height.coerceAtMost(48.dp))
            .clearAndSetSemantics {}
            .clip(CircleShape)
            .background(track),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Text(label, Modifier.padding(end = 16.dp), color = scheme.onSurfaceVariant, style = style, maxLines = 1)
        Box(
            Modifier.matchParentSize().drawWithContent {
                val width = size.width * level() / 100f
                if (width <= 0f) return@drawWithContent
                val rtl = layoutDirection == LayoutDirection.Rtl
                val left = if (rtl) size.width - width else 0f
                val radius = CornerRadius(minOf(width, size.height) / 2f)
                path.rewind()
                path.addRoundRect(RoundRect(left, 0f, left + width, size.height, radius))
                clipPath(path) {
                    drawRect(scheme.primary)
                    this@drawWithContent.drawContent()
                    if (minimum > 0) {
                        val floor = size.width * minimum / 100f
                        val x = if (rtl) size.width - floor else floor
                        val reveal = ((width - floor) / 8.dp.toPx()).coerceIn(0f, 1f)
                        drawLine(
                            color = scheme.onPrimary,
                            start = Offset(x, center.y - 5.dp.toPx()),
                            end = Offset(x, center.y + 5.dp.toPx()),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round,
                            alpha = 0.48f * reveal,
                        )
                    }
                }
            },
            contentAlignment = Alignment.CenterEnd,
        ) {
            Text(label, Modifier.padding(end = 16.dp), color = scheme.onPrimary, style = style, maxLines = 1)
        }
    }
}

private fun Modifier.reserveToneMinimum(minimum: Int): Modifier {
    if (minimum <= 0) return this
    return layout { measurable, constraints ->
        val inset = if (constraints.hasBoundedWidth) {
            toneTrackInset(constraints.maxWidth, minimum)
        } else 0
        val slider = measurable.measure(constraints.offset(horizontal = -inset))
        layout(slider.width + inset, slider.height) {
            slider.placeRelative(inset, 0)
        }
    }
}
