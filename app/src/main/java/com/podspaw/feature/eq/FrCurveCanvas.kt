package com.podspaw.feature.eq

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.podspaw.audio.eq.AcousticCouplingClass
import com.podspaw.audio.eq.BiquadFilter
import com.podspaw.audio.eq.GraphicEqProjector
import com.podspaw.audio.eq.PeqBand
import com.podspaw.audio.eq.PersonalTiltConfig
import com.podspaw.ui.theme.YoinMotion
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

internal const val FR_MIN_HZ = 20.0
internal const val FR_MAX_HZ = 20000.0
internal const val BAND_SLIDER_MIN_HZ = 20.0
internal const val BAND_SLIDER_MAX_HZ = 16000.0

private val GridFrequenciesHz = doubleArrayOf(
    50.0, 100.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0,
)
private val GridDbLevels = doubleArrayOf(-6.0, 6.0)
private val GridDbLevelsWide = doubleArrayOf(-12.0, -6.0, 6.0, 12.0)
private val YLabelTicks = doubleArrayOf(6.0, 0.0, -6.0)
private val YLabelTicksWide = doubleArrayOf(12.0, 6.0, 0.0, -6.0, -12.0)

private data class BandNodePoint(
    val index: Int,
    val freqHz: Double,
    val gainDb: Double,
)

internal fun freqToLogFraction(
    freqHz: Double,
    minHz: Double = FR_MIN_HZ,
    maxHz: Double = FR_MAX_HZ,
): Float = (ln(freqHz.coerceIn(minHz, maxHz) / minHz) / ln(maxHz / minHz))
    .toFloat()
    .coerceIn(0f, 1f)

internal fun freqToLogSlider(freqHz: Double): Float =
    freqToLogFraction(freqHz, minHz = BAND_SLIDER_MIN_HZ, maxHz = BAND_SLIDER_MAX_HZ)

internal fun logSliderToFreq(normalized: Float): Double {
    val t = normalized.coerceIn(0f, 1f).toDouble()
    return BAND_SLIDER_MIN_HZ * (BAND_SLIDER_MAX_HZ / BAND_SLIDER_MIN_HZ).pow(t)
}

/** Linearly interpolates a log-spaced raw FR array ([FR_MIN_HZ]–[FR_MAX_HZ]) at [freqHz]. */
internal fun interpolateRawDb(rawResponsePointsDb: List<Float>, freqHz: Double): Double {
    if (rawResponsePointsDb.isEmpty()) return 0.0
    if (rawResponsePointsDb.size == 1) return rawResponsePointsDb[0].toDouble()
    val norm = freqToLogFraction(freqHz, FR_MIN_HZ, FR_MAX_HZ).toDouble()
    val pos = norm * (rawResponsePointsDb.size - 1)
    val lo = pos.toInt().coerceIn(0, rawResponsePointsDb.lastIndex)
    val hi = (lo + 1).coerceIn(0, rawResponsePointsDb.lastIndex)
    val frac = pos - lo
    val a = rawResponsePointsDb[lo].toDouble()
    val b = rawResponsePointsDb[hi].toDouble()
    return a + (b - a) * frac
}

internal data class FrCurveColors(
    val raw: Color,
    val target: Color,
    val delta: Color,
    val result: Color,
)

@Composable
internal fun rememberFrCurveColors(active: Boolean): FrCurveColors {
    val scheme = MaterialTheme.colorScheme
    return FrCurveColors(
        raw = scheme.onSurfaceVariant.copy(alpha = 0.50f),
        target = scheme.tertiary.copy(alpha = 0.85f),
        delta = if (active) scheme.primary else scheme.outline,
        result = if (active) scheme.secondary.copy(alpha = 0.90f) else scheme.outline.copy(alpha = 0.65f),
    )
}

/**
 * Interactive Logarithmic Frequency Response Canvas (20 Hz – 20 kHz):
 * - **PEQ Compensation Curve** (solid primary curve + soft tonal gradient fill to 0 dB)
 * - **Fitted Resultant FR** (`Raw + EQ`, dashed secondary curve)
 * - Optional **Raw B&K 5128 FR** (muted short-dashed curve)
 * - Optional **Target Curve** (tertiary long-dashed curve)
 *
 * PEQ band nodes anchor directly onto the solid EQ curve and support 1:1 touch-drag
 * (horizontal = log freq, vertical = solved band gain dB) plus tap-to-open-editor.
 */
@Composable
fun FrCurveCanvas(
    bands: List<PeqBand>,
    intensityPercent: Int,
    preampDb: Double,
    modifier: Modifier = Modifier,
    tilt: PersonalTiltConfig = PersonalTiltConfig(),
    couplingClass: AcousticCouplingClass = AcousticCouplingClass.IN_EAR_OCCLUDED,
    rawResponsePointsDb: List<Float> = emptyList(),
    targetResponsePointsDb: List<Float> = emptyList(),
    showRaw: Boolean = false,
    showTarget: Boolean = false,
    showDelta: Boolean = true,
    showResult: Boolean = false,
    showNodes: Boolean = true,
    compact: Boolean = false,
    selectedBandIndex: Int? = null,
    onSelectBand: ((Int) -> Unit)? = null,
    onDragStart: (() -> Unit)? = null,
    onDragEnd: (() -> Unit)? = null,
    onDragBand: ((index: Int, newFreqHz: Double, newGainDb: Double) -> Unit)? = null,
    active: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val curveColors = rememberFrCurveColors(active)
    val lineColor = curveColors.delta
    val fillTop = lineColor.copy(alpha = if (compact) 0.20f else 0.26f)
    val fillBottom = lineColor.copy(alpha = 0.0f)
    val rawColor = curveColors.raw
    val targetColor = curveColors.target
    val fittedColor = curveColors.result
    val gridColor = scheme.outlineVariant.copy(alpha = 0.32f)
    val zeroLineColor = scheme.outline.copy(alpha = 0.45f)
    val preampColor = scheme.tertiary.copy(alpha = 0.65f)
    val nodeSelectedColor = scheme.tertiary
    val nodeIdleColor = scheme.surfaceContainerLowest
    val axisLabelStyle = MaterialTheme.typography.labelSmall.copy(
        color = scheme.onSurfaceVariant.copy(alpha = 0.78f),
    )
    val textMeasurer = rememberTextMeasurer()

    val minFreq = FR_MIN_HZ
    val maxFreq = FR_MAX_HZ
    val hasRawPoints = rawResponsePointsDb.size >= 2
    val hasTargetPoints = targetResponsePointsDb.size >= 2
    val drawFitted = showResult && hasRawPoints
    val drawDelta = showDelta
    val dbRange = if (hasRawPoints || showRaw || showTarget || drawFitted) 14.0 else if (compact) 4.5 else 9.0

    val rawAlphaState = animateFloatAsState(
        targetValue = if (!compact && showRaw && hasRawPoints) 1f else 0f,
        animationSpec = YoinMotion.fastEffectsSpec(),
        label = "fr_raw_alpha",
    )
    val targetAlphaState = animateFloatAsState(
        targetValue = if (!compact && showTarget && hasTargetPoints) 1f else 0f,
        animationSpec = YoinMotion.fastEffectsSpec(),
        label = "fr_target_alpha",
    )
    val nodesAlphaState = animateFloatAsState(
        targetValue = if (!compact && showNodes && drawDelta) 1f else 0f,
        animationSpec = YoinMotion.fastEffectsSpec(),
        label = "fr_nodes_alpha",
    )

    val curvePoints = remember(bands, intensityPercent, tilt, compact, couplingClass) {
        GraphicEqProjector.sampleCurve(
            bands = bands,
            intensityPercent = intensityPercent,
            tilt = tilt,
            pointCount = if (compact) 64 else 128,
            couplingClass = couplingClass,
        )
    }

    val safeTilt = remember(tilt) { tilt.sanitized() }
    val activeCoeffs = remember(bands, intensityPercent, safeTilt, couplingClass) {
        val scale = intensityPercent.coerceIn(0, 150) / 100.0
        val targetCoeffs = BiquadFilter.precomputeCoefficients(bands, gainScale = scale)
        val tiltCoeffs = BiquadFilter.precomputeCoefficients(
            safeTilt.toExtraBands(couplingClass),
            gainScale = 1.0,
        )
        when {
            targetCoeffs.isEmpty() -> tiltCoeffs
            tiltCoeffs.isEmpty() -> targetCoeffs
            else -> targetCoeffs + tiltCoeffs
        }
    }

    val fittedPoints = remember(rawResponsePointsDb, activeCoeffs, safeTilt, compact, drawFitted) {
        if (!drawFitted) {
            emptyList()
        } else {
            val count = if (compact) 64 else 128
            val denom = (count - 1).coerceAtLeast(1)
            List(count) { idx ->
                val t = idx.toDouble() / denom
                val f = minFreq * (maxFreq / minFreq).pow(t)
                val eqDb = BiquadFilter.compositeMagnitudeDb(activeCoeffs, f) + safeTilt.tiltOffsetDb(f)
                val rawDb = interpolateRawDb(rawResponsePointsDb, f)
                f to (rawDb + safeTilt.applyTrebleGuard(f, eqDb))
            }
        }
    }

    val bandNodes = remember(bands, activeCoeffs, safeTilt, compact, drawDelta) {
        if (compact || !drawDelta) {
            emptyList()
        } else {
            bands.mapIndexedNotNull { idx, band ->
                if (!band.enabled) return@mapIndexedNotNull null
                val eqDb = BiquadFilter.compositeMagnitudeDb(activeCoeffs, band.freqHz) +
                    safeTilt.tiltOffsetDb(band.freqHz)
                val guardedEq = safeTilt.applyTrebleGuard(band.freqHz, eqDb)
                BandNodePoint(
                    index = idx,
                    freqHz = band.freqHz,
                    gainDb = guardedEq,
                )
            }
        }
    }

    val density = LocalDensity.current
    val preampDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 8f)) }
    val rawDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(5f, 5f)) }
    val targetDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(14f, 6f)) }
    val fittedDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 6f)) }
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
    val rawDashedStroke = remember(density, rawDashEffect) {
        with(density) {
            Stroke(
                width = 1.6.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
                pathEffect = rawDashEffect,
            )
        }
    }
    val targetDashedStroke = remember(density, targetDashEffect) {
        with(density) {
            Stroke(
                width = 1.8.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
                pathEffect = targetDashEffect,
            )
        }
    }
    val fittedDashedStroke = remember(density, fittedDashEffect) {
        with(density) {
            Stroke(
                width = 2.0.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
                pathEffect = fittedDashEffect,
            )
        }
    }
    val strokePath = remember { Path() }
    val fillPath = remember { Path() }
    val arrayCurvePath = remember { Path() }

    val freqToX: (Double, Float) -> Float = { f, width ->
        freqToLogFraction(f, minFreq, maxFreq) * width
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

    val currentBands by rememberUpdatedState(bands)
    val currentIntensityPercent by rememberUpdatedState(intensityPercent)
    val currentTilt by rememberUpdatedState(tilt)
    val currentCouplingClass by rememberUpdatedState(couplingClass)
    val currentOnSelectBand by rememberUpdatedState(onSelectBand)
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val currentOnDragBand by rememberUpdatedState(onDragBand)
    val currentDbRange by rememberUpdatedState(dbRange)
    val currentCompact by rememberUpdatedState(compact)

    val tapEnabled = onSelectBand != null
    val dragEnabled = onDragBand != null

    val tapMod = if (tapEnabled) {
        Modifier.pointerInput(tapEnabled) {
            detectTapGestures { pos ->
                val activeBands = currentBands
                if (activeBands.isEmpty()) return@detectTapGestures
                val w = size.width.toFloat()
                val enabledIndices = activeBands.indices.filter { activeBands[it].enabled }
                val candidates = enabledIndices.ifEmpty { activeBands.indices.toList() }
                val nearest = candidates.minByOrNull { idx ->
                    abs(freqToX(activeBands[idx].freqHz, w) - pos.x)
                }
                if (nearest != null) currentOnSelectBand?.invoke(nearest)
            }
        }
    } else {
        Modifier
    }

    val dragMod = if (dragEnabled) {
        Modifier.pointerInput(dragEnabled) {
            var draggedIdx = -1
            detectDragGestures(
                onDragStart = { start ->
                    val activeBands = currentBands
                    if (activeBands.isEmpty()) return@detectDragGestures
                    val w = size.width.toFloat()
                    val enabledIndices = activeBands.indices.filter { activeBands[it].enabled }
                    val candidate = enabledIndices.minByOrNull { idx ->
                        abs(freqToX(activeBands[idx].freqHz, w) - start.x)
                    } ?: -1
                    if (candidate >= 0 && abs(freqToX(activeBands[candidate].freqHz, w) - start.x) < 48.dp.toPx()) {
                        draggedIdx = candidate
                        currentOnDragStart?.invoke()
                    }
                },
                onDragEnd = {
                    if (draggedIdx >= 0) {
                        currentOnDragEnd?.invoke()
                        draggedIdx = -1
                    }
                },
                onDragCancel = {
                    if (draggedIdx >= 0) {
                        currentOnDragEnd?.invoke()
                        draggedIdx = -1
                    }
                },
                onDrag = { change, _ ->
                    val activeBands = currentBands
                    if (draggedIdx in activeBands.indices) {
                        change.consume()
                        val w = size.width.toFloat()
                        val h = size.height.toFloat()
                        val pad = if (currentCompact) h * 0.12f else h * 0.09f
                        val usable = (h - pad * 2f).coerceAtLeast(1f)
                        val normY = ((change.position.y - pad) / usable).coerceIn(0f, 1f).toDouble()
                        val range = currentDbRange
                        val newFreq = xToFreq(change.position.x, w).coerceIn(BAND_SLIDER_MIN_HZ, BAND_SLIDER_MAX_HZ)
                        val pointerDb = range - normY * range * 2.0

                        val scale = currentIntensityPercent.coerceIn(0, 150) / 100.0
                        val safeTiltVal = currentTilt.sanitized()
                        val otherBands = activeBands.filterIndexed { i, _ -> i != draggedIdx }
                        val otherCoeffs = BiquadFilter.precomputeCoefficients(otherBands, gainScale = scale)
                        val tiltCoeffs = BiquadFilter.precomputeCoefficients(
                            safeTiltVal.toExtraBands(currentCouplingClass),
                            gainScale = 1.0,
                        )
                        val combinedOther = when {
                            otherCoeffs.isEmpty() -> tiltCoeffs
                            tiltCoeffs.isEmpty() -> otherCoeffs
                            else -> otherCoeffs + tiltCoeffs
                        }
                        val otherEqDb = BiquadFilter.compositeMagnitudeDb(combinedOther, newFreq) +
                            safeTiltVal.tiltOffsetDb(newFreq)
                        val newGain = if (scale > 0.05) {
                            ((pointerDb - otherEqDb) / scale).coerceIn(-12.0, 12.0)
                        } else {
                            activeBands[draggedIdx].gainDb
                        }
                        currentOnDragBand?.invoke(draggedIdx, newFreq, newGain)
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
            val gridDbTicks = if (dbRange >= 12.0) GridDbLevelsWide else GridDbLevels
            for (db in gridDbTicks) {
                val y = dbToY(db, h)
                drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1.dp.toPx())
            }
        }

        // 0 dB baseline
        drawLine(zeroLineColor, Offset(0f, zeroY), Offset(w, zeroY), strokeWidth = 1.2.dp.toPx())

        // Preamp headroom dashed indicator (delta-only legacy view without FR curves)
        if (!compact && preampDb < -0.1 && drawDelta && !drawFitted && !showRaw && !showTarget) {
            val py = dbToY(preampDb, h)
            drawLine(
                color = preampColor,
                start = Offset(0f, py),
                end = Offset(w, py),
                strokeWidth = 1.4.dp.toPx(),
                pathEffect = preampDashEffect,
            )
        }

        fun drawArrayCurve(points: List<Float>, color: Color, style: Stroke) {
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
            drawPath(path = arrayCurvePath, color = color, style = style)
        }

        // 1. Optional Raw B&K 5128 FR (muted short-dashed, draw-phase fade)
        val rawAlpha = rawAlphaState.value
        if (!compact && hasRawPoints && rawAlpha > 0.01f) {
            drawArrayCurve(rawResponsePointsDb, rawColor.copy(alpha = rawColor.alpha * rawAlpha), rawDashedStroke)
        }
        // 2. Optional Target Curve (tertiary long-dashed, draw-phase fade)
        val targetAlpha = targetAlphaState.value
        if (!compact && hasTargetPoints && targetAlpha > 0.01f) {
            drawArrayCurve(
                targetResponsePointsDb,
                targetColor.copy(alpha = targetColor.alpha * targetAlpha),
                targetDashedStroke,
            )
        }
        // 3. Fitted Resultant FR (dashed secondary, no fill)
        if (drawFitted && fittedPoints.size >= 2) {
            arrayCurvePath.reset()
            fittedPoints.forEachIndexed { idx, (f, db) ->
                val x = freqToX(f, w)
                val y = dbToY(db, h)
                if (idx == 0) arrayCurvePath.moveTo(x, y) else arrayCurvePath.lineTo(x, y)
            }
            drawPath(path = arrayCurvePath, color = fittedColor, style = fittedDashedStroke)
        }
        // 4. Classic PEQ Compensation Curve (solid primary + soft gradient fill to 0 dB)
        if (drawDelta && curvePoints.size >= 2) {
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

            drawPath(path = fillPath, brush = fillBrush)
            drawPath(path = strokePath, color = lineColor, style = deltaStroke)
        }

        // Y-axis dB scale labels aligned with horizontal gridlines
        if (!compact) {
            val yLabelTicks = if (dbRange >= 12.0) YLabelTicksWide else YLabelTicks
            for (db in yLabelTicks) {
                val label = when {
                    db > 0.0 -> "+${db.toInt()}"
                    db < 0.0 -> "${db.toInt()}"
                    else -> "0 dB"
                }
                val measured = textMeasurer.measure(text = label, style = axisLabelStyle)
                val y = (dbToY(db, h) - measured.size.height / 2f)
                    .coerceIn(0f, (h - measured.size.height).coerceAtLeast(0f))
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(2.dp.toPx(), y),
                )
            }
        }

        // PEQ band nodes anchored onto the solid EQ curve (draw-phase fade)
        val nodesAlpha = nodesAlphaState.value
        if (bandNodes.isNotEmpty() && nodesAlpha > 0.01f) {
            bandNodes.forEach { node ->
                val x = freqToX(node.freqHz, w)
                val y = dbToY(node.gainDb, h)
                val isSelected = node.index == selectedBandIndex
                val radius = if (isSelected) 7.dp.toPx() else 4.8.dp.toPx()
                val ringColor = if (isSelected) nodeSelectedColor else lineColor
                drawCircle(
                    color = ringColor.copy(alpha = ringColor.alpha * nodesAlpha),
                    radius = radius + 2.dp.toPx(),
                    center = Offset(x, y),
                )
                drawCircle(
                    color = nodeIdleColor.copy(alpha = nodeIdleColor.alpha * nodesAlpha),
                    radius = radius * 0.52f,
                    center = Offset(x, y),
                )
            }
        }
    }
}
