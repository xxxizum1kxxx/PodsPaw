package com.podspaw.feature.eq

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.podspaw.audio.eq.BiquadFilter
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.audio.eq.PeqBand
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

/**
 * Logarithmic Frequency Response Canvas (20 Hz – 20 kHz, -12 dB to +12 dB).
 * Flat, airy Yoin styling — zero harsh borders, crisp tonal gridlines, smooth curve fill,
 * dashed preamp headroom line, and selectable PEQ band nodes.
 */
@Composable
fun FrCurveCanvas(
    bands: List<PeqBand>,
    intensityPercent: Int,
    preampDb: Double,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    selectedBandIndex: Int? = null,
    onSelectBand: ((Int) -> Unit)? = null,
    active: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val lineColor = if (active) scheme.primary else scheme.outline
    val fillTop = lineColor.copy(alpha = if (compact) 0.20f else 0.26f)
    val fillBottom = lineColor.copy(alpha = 0.0f)
    val gridColor = scheme.outlineVariant.copy(alpha = 0.35f)
    val zeroLineColor = scheme.outline.copy(alpha = 0.45f)
    val preampColor = scheme.tertiary.copy(alpha = 0.70f)
    val nodeSelectedColor = scheme.tertiary
    val nodeIdleColor = scheme.surfaceContainerLowest

    val minFreq = 20.0
    val maxFreq = 20000.0
    val dbRange = if (compact) 4.5 else 8.0 // Tighter window for gentle 5128/JM-1 corrections

    val curvePoints = remember(bands, intensityPercent) {
        GraphicEqProjector.sampleCurve(bands, intensityPercent, pointCount = if (compact) 64 else 128)
    }

    val freqToX: (Double, Float) -> Float = { f, width ->
        val t = ln(f.coerceIn(minFreq, maxFreq) / minFreq) / ln(maxFreq / minFreq)
        (t * width).toFloat()
    }
    val dbToY: (Double, Float) -> Float = { db, height ->
        val pad = if (compact) height * 0.12f else height * 0.10f
        val usable = height - pad * 2f
        val norm = (dbRange - db.coerceIn(-dbRange, dbRange)) / (dbRange * 2.0)
        (pad + norm * usable).toFloat()
    }

    val tapModifier = if (onSelectBand != null && bands.isNotEmpty()) {
        Modifier.pointerInput(bands) {
            detectTapGestures { pos ->
                val w = size.width.toFloat()
                val nearest = bands.indices.minByOrNull { idx ->
                    abs(freqToX(bands[idx].freqHz, w) - pos.x)
                }
                if (nearest != null) onSelectBand(nearest)
            }
        }
    } else {
        Modifier
    }

    Canvas(modifier = modifier.fillMaxSize().then(tapModifier)) {
        val w = size.width
        val h = size.height
        val zeroY = dbToY(0.0, h)

        // Subtle logarithmic gridlines (full mode only)
        if (!compact) {
            val gridFreqs = listOf(50.0, 100.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0)
            gridFreqs.forEach { f ->
                val x = freqToX(f, w)
                drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1.dp.toPx())
            }
            listOf(-6.0, 6.0).forEach { db ->
                val y = dbToY(db, h)
                drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1.dp.toPx())
            }
        }

        // 0 dB baseline
        drawLine(zeroLineColor, Offset(0f, zeroY), Offset(w, zeroY), strokeWidth = 1.2.dp.toPx())

        // Preamp headroom dashed indicator
        if (!compact && preampDb < -0.1) {
            val py = dbToY(preampDb, h)
            drawLine(
                color = preampColor,
                start = Offset(0f, py),
                end = Offset(w, py),
                strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
            )
        }

        // Build smooth curve path + fill path
        if (curvePoints.size >= 2) {
            val strokePath = Path()
            val fillPath = Path()
            curvePoints.forEachIndexed { idx, (f, db) ->
                val x = freqToX(f, w)
                val y = dbToY(db, h)
                if (idx == 0) {
                    strokePath.moveTo(x, y)
                    fillPath.moveTo(x, zeroY)
                    fillPath.lineTo(x, y)
                } else {
                    strokePath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
            }
            fillPath.lineTo(w, zeroY)
            fillPath.close()

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(colors = listOf(fillTop, fillBottom)),
            )
            drawPath(
                path = strokePath,
                color = lineColor,
                style = Stroke(
                    width = if (compact) 2.2.dp.toPx() else 2.8.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }

        // PEQ band nodes placed directly on the composite curve
        if (!compact) {
            val scale = intensityPercent.coerceIn(0, 150) / 100.0
            bands.forEachIndexed { idx, band ->
                if (!band.enabled) return@forEachIndexed
                val x = freqToX(band.freqHz, w)
                val curveDb = BiquadFilter.compositeMagnitudeDb(bands, band.freqHz, gainScale = scale)
                val y = dbToY(curveDb, h)
                val isSelected = idx == selectedBandIndex
                val radius = if (isSelected) 7.dp.toPx() else 4.5.dp.toPx()
                drawCircle(
                    color = if (isSelected) nodeSelectedColor else lineColor,
                    radius = radius + 2.dp.toPx(),
                    center = Offset(x, y),
                )
                drawCircle(
                    color = if (isSelected) scheme.surfaceContainerLowest else nodeIdleColor,
                    radius = radius * 0.55f,
                    center = Offset(x, y),
                )
            }
        }
    }
}
