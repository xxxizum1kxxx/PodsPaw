package com.podspaw.feature.controls

import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import kotlin.math.roundToInt

// Material 3 measures travel between the thumb centers, excluding its resting width.
private val RestingThumbWidth = 4.dp

internal fun toneTrackInset(widthPx: Int, thumbPx: Int, minimum: Int): Int =
    ((widthPx - thumbPx).coerceAtLeast(0) * (minimum / 100f)).roundToInt()

/** Reserve the unavailable range outside the native slider's hit area. */
@Composable
internal fun Modifier.toneVolumeTrack(minimum: Int, level: Float): Modifier {
    if (minimum <= 0) return this
    val colors = SliderDefaults.colors()
    return drawBehind {
        val thumb = RestingThumbWidth.roundToPx()
        val inset = toneTrackInset(size.width.roundToInt(), thumb, minimum)
        val start = thumb / 2f
        val limit = start + inset
        val radius = 4.dp.toPx()
        fun x(distance: Float) = if (layoutDirection == LayoutDirection.Rtl) size.width - distance else distance
        if (inset > 4 * radius) {
            drawLine(
                color = colors.disabledInactiveTrackColor,
                start = Offset(x(start + radius), center.y),
                end = Offset(x(limit - 3 * radius), center.y),
                strokeWidth = 2 * radius,
                cap = StrokeCap.Round,
            )
        }
        // Mark the thumb's leading edge at the minimum. Let the thumb replace the mark nearby.
        val mark = x(inset - 1.dp.toPx())
        val distance = (level - minimum) / (100f - minimum) * (size.width - thumb - inset)
        drawLine(
            color = colors.disabledActiveTrackColor,
            start = Offset(mark, center.y - 5.dp.toPx()),
            end = Offset(mark, center.y + 5.dp.toPx()),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round,
            alpha = (distance / 12.dp.toPx()).coerceIn(0f, 1f),
        )
    }.layout { measurable, constraints ->
        val inset = if (constraints.hasBoundedWidth) {
            toneTrackInset(constraints.maxWidth, RestingThumbWidth.roundToPx(), minimum)
        } else 0
        val slider = measurable.measure(constraints.offset(horizontal = -inset))
        layout(slider.width + inset, slider.height) {
            slider.placeRelative(inset, 0)
        }
    }
}
