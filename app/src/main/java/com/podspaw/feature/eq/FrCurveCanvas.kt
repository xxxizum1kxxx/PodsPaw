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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.podspaw.audio.eq.BiquadFilter
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.audio.eq.PeqBand
import com.podspaw.audio.eq.PersonalTiltConfig
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

private val GridFrequenciesHz = doubleArrayOf(
    50.0, 100.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0,
)
private val GridDbLevels = doubleArrayOf(-6.0, 6.0)

private data class BandNodePoint(
    val index: Int,
    val freqHz: Double,
    val gainDb: Double,
)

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

    val safeTilt = remember(tilt) { tilt.sanitized() }
    val activeCoeffs = remember(bands, intensityPercent, safeTilt) {
        val scale = intensityPercent.coerceIn(0, 150) / 100.0
        val targetCoeffs = BiquadFilter.precomputeCoefficients(bands, gainScale = scale)
        val tiltCoeffs = BiquadFilter.precomputeCoefficients(safeTilt.toExtraBands(), gainScale = 1.0)
        when {
            targetCoeffs.isEmpty() -> tiltCoeffs
            tiltCoeffs.isEmpty() -> targetCoeffs
            else -> targetCoeffs + tiltCoeffs
        }
    }

    val bandNodes = remember(bands, activeCoeffs, safeTilt, compact, showDelta) {
        if (compact || !showDelta) {
            emptyList()
        } else {
            bands.mapIndexedNotNull { idx, band ->
                if (!band.enabled) return@mapIndexedNotNull null
                val rawDb = BiquadFilter.compositeMagnitudeDb(activeCoeffs, band.freqHz) +
                    safeTilt.tiltOffsetDb(band.freqHz)
                BandNodePoint(
                    index = idx,
                    freqHz = band.freqHz,
                    gainDb = safeTilt.applyTrebleGuard(band.freqHz, rawDb),
                )
            }
        }
    }

    val resultPointsDb = remember(rawResponsePointsDb, activeCoeffs, safeTilt, compact, showResult) {
        if (compact || !showResult || rawResponsePointsDb.size < 2) {
            emptyList()
        } else {
            val denom = (rawResponsePointsDb.size - 1).coerceAtLeast(1)
            rawResponsePointsDb.mapIndexed { idx, rawDb ->
                val t = idx.toDouble() / denom
                val f = minFreq * (maxFreq / minFreq).pow(t)
                val eqDb = BiquadFilter.compositeMagnitudeDb(activeCoeffs, f) + safeTilt.tiltOffsetDb(f)
                (rawDb + safeTilt.applyTrebleGuard(f, eqDb)).toFloat()
            }
        }
    }

    val density = LocalDensity.current
    val preampDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 8f)) }
    val arrayDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 6f)) }
    val fillBrush = remember(fillTop, fillBottom) {
        Brush.verticalGradient(colors = listOf(fillTop, fillBottom))
    }
    val deltaStroke = remember(compact, density) {
        with(density) {
            Stroke(
                width = (if (compact) 2.2.dp else 2.8.dp).toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            )
        }
    }
    val arraySolidStroke = remember(density) {
        with(density) {
            Stroke(
                width = 1.8.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            )
        }
    }
    val arrayDashedStroke = remember(density, arrayDashEffect) {
        with(density) {
            Stroke(
                width = 1.8.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
                pathEffect = arrayDashEffect,
            )
        }
    }
    val strokePath = remember { Path() }
    val fillPath = remember { Path() }
    val arrayCurvePath = remember { Path() }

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
            for (f in GridFrequenciesHz) {
                val x = freqToX(f, w)
                drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1.dp.toPx())
            }
            for (db in GridDbLevels) {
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
                pathEffect = preampDashEffect,
            )
        }

        // Helper for 64-point normalized log arrays
        fun drawArrayCurve(points: List<Float>, color: androidx.compose.ui.graphics.Color, dashed: Boolean) {
            if (points.size < 2) return
            arrayCurvePath.reset()
            val denom = points.size - 1
            points.forEachIndexed { idx, db ->
                val t = idx.toDouble() / denom
                val f = minFreq * (maxFreq / minFreq).pow(t)
                val x = freqToX(f, w)
                val y = dbToY(db.toDouble(), h)
                if (idx == 0) arrayCurvePath.moveTo(x, y) else arrayCurvePath.lineTo(x, y)
            }
            drawPath(
                path = arrayCurvePath,
                color = color,
                style = if (dashed) arrayDashedStroke else arraySolidStroke,
            )
        }

        if (!compact && showRaw && rawResponsePointsDb.isNotEmpty()) {
            drawArrayCurve(rawResponsePointsDb, rawColor, dashed = true)
        }
        if (!compact && showTarget && targetResponsePointsDb.isNotEmpty()) {
            drawArrayCurve(targetResponsePointsDb, targetColor, dashed = true)
        }
        if (resultPointsDb.size >= 2) {
            drawArrayCurve(resultPointsDb, resultColor, dashed = false)
        }

        // Compensation Delta Curve + soft gradient fill
        if (showDelta && curvePoints.size >= 2) {
            strokePath.reset()
            fillPath.reset()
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
                brush = fillBrush,
            )
            drawPath(
                path = strokePath,
                color = lineColor,
                style = deltaStroke,
            )
        }

        // PEQ band nodes locked directly onto the composite delta curve
        if (bandNodes.isNotEmpty()) {
            bandNodes.forEach { node ->
                val x = freqToX(node.freqHz, w)
                val y = dbToY(node.gainDb, h)
                val isSelected = node.index == selectedBandIndex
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
