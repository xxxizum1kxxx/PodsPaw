package com.podspaw.feature.eq

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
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
import com.podspaw.audio.eq.PersonalTiltConfig
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

/**
 * Interactive 4-layer Logarithmic Frequency Response Canvas (20 Hz – 20 kHz):
 * - Optional **Raw B&K 5128 FR** (muted dotted curve)
 * - Optional **Target Curve** (JM-1 / Harman dashed curve)
 * - **PEQ Compensation Delta** (primary curve + tonal gradient fill)
 * - Optional **Resultant Corrected FR** (Raw + Delta)
 *
 * Supports direct **touch-drag** on PEQ band nodes (horizontal = log freq, vertical = gain dB)
 * with smooth live updates and tap-to-open-editor.
 */
@Composable
fun FrCurveCanvas(
    bands: List<PeqBand>,
    intensityPercent: Int,
    preampDb: Double,
    modifier: Modifier = Modifier,
    tilt: PersonalTiltConfig = PersonalTiltConfig(),
    rawResponsePointsDb: List<Float> = emptyList(),
    targetResponsePointsDb: List<Float> = emptyList(),
    showRaw: Boolean = false,
    showTarget: Boolean = false,
    showDelta: Boolean = true,
    showResult: Boolean = false,
    compact: Boolean = false,
    selectedBandIndex: Int? = null,
    onSelectBand: ((Int) -> Unit)? = null,
    onDragBand: ((index: Int, newFreqHz: Double, newGainDb: Double) -> Unit)? = null,
    onDragEnd: (() -> Unit)? = null,
    active: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val lineColor = if (active) scheme.primary else scheme.outline
    val fillTop = lineColor.copy(alpha = if (compact) 0.20f else 0.26f)
    val fillBottom = lineColor.copy(alpha = 0.0f)
    val rawColor = scheme.onSurfaceVariant.copy(alpha = 0.50f)
    val targetColor = scheme.tertiary.copy(alpha = 0.85f)
    val resultColor = scheme.secondary.copy(alpha = 0.90f)
    val gridColor = scheme.outlineVariant.copy(alpha = 0.32f)
    val zeroLineColor = scheme.outline.copy(alpha = 0.45f)
    val preampColor = scheme.tertiary.copy(alpha = 0.65f)
    val nodeSelectedColor = scheme.tertiary
    val nodeIdleColor = scheme.surfaceContainerLowest

    val minFreq = 20.0
    val maxFreq = 20000.0
    val dbRange = if (compact) 4.5 else if (showRaw || showTarget) 14.0 else 9.0

    val curvePoints = remember(bands, intensityPercent, tilt, compact) {
        GraphicEqProjector.sampleCurve(
            bands = bands,
            intensityPercent = intensityPercent,
            tilt = tilt,
            pointCount = if (compact) 64 else 128,
        )
    }

    val freqToX: (Double, Float) -> Float = { f, width ->
        val t = ln(f.coerceIn(minFreq, maxFreq) / minFreq) / ln(maxFreq / minFreq)
        (t * width).toFloat()
    }
    val xToFreq: (Float, Float) -> Double = { x, width ->
        val t = (x / width.coerceAtLeast(1f)).coerceIn(0f, 1f).toDouble()
        minFreq * (maxFreq / minFreq).pow(t)
    }
    val dbToY: (Double, Float) -> Float = { db, height ->
        val pad = if (compact) height * 0.12f else height * 0.09f
        val usable = height - pad * 2f
        val norm = (dbRange - db.coerceIn(-dbRange, dbRange)) / (dbRange * 2.0)
        (pad + norm * usable).toFloat()
    }
    val yToDb: (Float, Float) -> Double = { y, height ->
        val pad = if (compact) height * 0.12f else height * 0.09f
        val usable = (height - pad * 2f).coerceAtLeast(1f)
        val norm = ((y - pad) / usable).coerceIn(0f, 1f).toDouble()
        (dbRange - norm * dbRange * 2.0).coerceIn(-12.0, 12.0)
    }

    val tapMod = if (onSelectBand != null && bands.isNotEmpty()) {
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

    val dragMod = if (onDragBand != null && bands.isNotEmpty()) {
        Modifier.pointerInput(bands) {
            var draggedIdx = -1
            detectDragGestures(
                onDragStart = { start ->
                    val w = size.width.toFloat()
                    val candidate = bands.indices.minByOrNull { idx ->
                        abs(freqToX(bands[idx].freqHz, w) - start.x)
                    } ?: -1
                    if (candidate >= 0 && abs(freqToX(bands[candidate].freqHz, w) - start.x) < 48.dp.toPx()) {
                        draggedIdx = candidate
                    }
                },
                onDragEnd = {
                    draggedIdx = -1
                    onDragEnd?.invoke()
                },
                onDragCancel = { draggedIdx = -1 },
                onDrag = { change, _ ->
                    if (draggedIdx in bands.indices) {
                        change.consume()
                        val w = size.width.toFloat()
                        val h = size.height.toFloat()
                        val newFreq = xToFreq(change.position.x, w).coerceIn(20.0, 16000.0)
                        val newGain = yToDb(change.position.y, h)
                        onDragBand(draggedIdx, newFreq, newGain)
                    }
                },
            )
        }
    } else {
        Modifier
    }

    Canvas(modifier = modifier.fillMaxSize().then(tapMod).then(dragMod)) {
        val w = size.width
        val h = size.height
        val zeroY = dbToY(0.0, h)

        if (!compact) {
            listOf(50.0, 100.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0).forEach { f ->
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
        if (!compact && preampDb < -0.1 && showDelta) {
            val py = dbToY(preampDb, h)
            drawLine(
                color = preampColor,
                start = Offset(0f, py),
                end = Offset(w, py),
                strokeWidth = 1.4.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
            )
        }

        // Helper for 64-point normalized log arrays
        fun drawArrayCurve(points: List<Float>, color: androidx.compose.ui.graphics.Color, dashed: Boolean) {
            if (points.size < 2) return
            val path = Path()
            points.forEachIndexed { idx, db ->
                val t = idx.toDouble() / (points.size - 1)
                val f = minFreq * (maxFreq / minFreq).pow(t)
                val x = freqToX(f, w)
                val y = dbToY(db.toDouble(), h)
                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(
                path = path,
                color = color,
                style = Stroke(
                    width = 1.8.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                    pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(8f, 6f)) else null,
                ),
            )
        }

        if (!compact && showRaw && rawResponsePointsDb.isNotEmpty()) {
            drawArrayCurve(rawResponsePointsDb, rawColor, dashed = true)
        }
        if (!compact && showTarget && targetResponsePointsDb.isNotEmpty()) {
            drawArrayCurve(targetResponsePointsDb, targetColor, dashed = true)
        }
        if (!compact && showResult && rawResponsePointsDb.size >= 2) {
            val scale = intensityPercent.coerceIn(0, 150) / 100.0
            val effectiveBands = bands + tilt.toExtraBands()
            val resultPts = rawResponsePointsDb.mapIndexed { idx, rawDb ->
                val t = idx.toDouble() / (rawResponsePointsDb.size - 1)
                val f = minFreq * (maxFreq / minFreq).pow(t)
                val eqDb = BiquadFilter.compositeMagnitudeDb(effectiveBands, f, scale) + tilt.tiltOffsetDb(f)
                (rawDb + tilt.applyTrebleGuard(f, eqDb)).toFloat()
            }
            drawArrayCurve(resultPts, resultColor, dashed = false)
        }

        // Compensation Delta Curve + soft gradient fill
        if (showDelta && curvePoints.size >= 2) {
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

        // PEQ band nodes locked directly onto the composite delta curve
        if (!compact && showDelta) {
            val scale = intensityPercent.coerceIn(0, 150) / 100.0
            val effectiveBands = bands + tilt.toExtraBands()
            bands.forEachIndexed { idx, band ->
                if (!band.enabled) return@forEachIndexed
                val x = freqToX(band.freqHz, w)
                val rawDb = BiquadFilter.compositeMagnitudeDb(effectiveBands, band.freqHz, scale) +
                    tilt.tiltOffsetDb(band.freqHz)
                val y = dbToY(tilt.applyTrebleGuard(band.freqHz, rawDb), h)
                val isSelected = idx == selectedBandIndex
                val radius = if (isSelected) 7.dp.toPx() else 4.8.dp.toPx()
                drawCircle(
                    color = if (isSelected) nodeSelectedColor else lineColor,
                    radius = radius + 2.dp.toPx(),
                    center = Offset(x, y),
                )
                drawCircle(
                    color = nodeIdleColor,
                    radius = radius * 0.52f,
                    center = Offset(x, y),
                )
            }
        }
    }
}
