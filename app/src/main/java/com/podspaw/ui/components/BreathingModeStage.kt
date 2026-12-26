package com.podspaw.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import com.podspaw.protocol.ListeningMode
import com.podspaw.ui.theme.LocalPageBackdrop
import com.podspaw.ui.theme.YoinMotion
import com.podspaw.ui.theme.modeStageColors
import com.podspaw.ui.theme.podsIsDark
import androidx.graphics.shapes.toPath

/**
 * Calm breathing mode stage floating directly on the page wash (no outer card frame):
 * - Off / Disconnected: still circle
 * - Transparency: 8-lobe soft burst, gentle spin
 * - Adaptive: 4-lobe clover, gentle counter-spin
 * - ANC: 9-lobe cookie, gentle spin
 *
 * Horizontal swipes step between [availableModes] without intercepting vertical scrolling.
 * Holds animated `State` references and reads them in `drawWithCache` / `graphicsLayer` so
 * frame-by-frame morphs and rotations avoid recomposition.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BreathingModeStage(
    mode: ListeningMode,
    modeLabel: String,
    connected: Boolean,
    auraTintEnabled: Boolean,
    availableModes: List<ListeningMode>,
    onSelectMode: (ListeningMode) -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 232.dp,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    val haptics = LocalHapticFeedback.current
    val (targetFill, targetContent) = modeStageColors(
        mode = mode,
        connected = connected,
        ancAuraTint = auraTintEnabled,
        scheme = scheme,
        dark = dark,
    )
    val fillColorState = animateColorAsState(
        targetValue = targetFill,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "breathingStageFill",
    )
    val contentColorState = animateColorAsState(
        targetValue = targetContent,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "breathingStageContent",
    )

    val effectiveMode = if (connected) mode else ListeningMode.OFF
    val targetPolygon = remember(effectiveMode) { polygonForMode(effectiveMode) }
    var fromPolygon by remember { mutableStateOf(targetPolygon) }
    var toPolygon by remember { mutableStateOf(targetPolygon) }
    val morph = remember(fromPolygon, toPolygon) { Morph(fromPolygon, toPolygon) }
    val morphProgress = remember { Animatable(1f) }
    val spinDeg = remember { mutableFloatStateOf(0f) }

    LaunchedEffect(targetPolygon) {
        if (targetPolygon != toPolygon) {
            fromPolygon = toPolygon
            toPolygon = targetPolygon
            morphProgress.snapTo(0f)
            morphProgress.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.55f, stiffness = 170f),
            )
        }
    }

    val spinDegPerSec = if (!connected) {
        0f
    } else {
        when (mode) {
            ListeningMode.OFF -> 0f
            ListeningMode.TRANSPARENCY -> 5f
            ListeningMode.ADAPTIVE -> -4f
            ListeningMode.ANC -> 3f
        }
    }

    LaunchedEffect(spinDegPerSec) {
        if (spinDegPerSec == 0f) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { now ->
                if (lastNanos != 0L) {
                    val dt = ((now - lastNanos) / 1_000_000_000f).coerceAtMost(0.05f)
                    spinDeg.floatValue = (spinDeg.floatValue + spinDegPerSec * dt) % 360f
                }
                lastNanos = now
            }
        }
    }

    val swipeModifier = if (connected && availableModes.size > 1) {
        var accumulatedDrag by remember { mutableFloatStateOf(0f) }
        Modifier.pointerInput(mode, availableModes) {
            detectHorizontalDragGestures(
                onDragStart = { accumulatedDrag = 0f },
                onDragCancel = { accumulatedDrag = 0f },
                onDragEnd = {
                    val thresholdPx = 36.dp.toPx()
                    if (accumulatedDrag > thresholdPx || accumulatedDrag < -thresholdPx) {
                        val currentIndex = availableModes.indexOf(mode).coerceAtLeast(0)
                        val delta = if (accumulatedDrag > 0f) 1 else -1
                        val nextIndex = (currentIndex + delta).coerceIn(0, availableModes.lastIndex)
                        if (nextIndex != currentIndex) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelectMode(availableModes[nextIndex])
                        }
                    }
                    accumulatedDrag = 0f
                },
                onHorizontalDrag = { change, dragAmount ->
                    change.consume()
                    accumulatedDrag += dragAmount
                },
            )
        }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .size(size)
            .then(swipeModifier),
        contentAlignment = Alignment.Center,
    ) {
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = spinDeg.floatValue }
                .drawWithCache {
                    val scaleMatrix = android.graphics.Matrix().apply {
                        setScale(this@drawWithCache.size.width, this@drawWithCache.size.height)
                    }
                    val androidPath = android.graphics.Path()
                    val composePath = androidPath.asComposePath()
                    var lastProgress = Float.NaN
                    onDrawBehind {
                        val fill = fillColorState.value
                        val progress = morphProgress.value.coerceIn(0f, 1f)
                        if (effectiveMode == ListeningMode.OFF && fromPolygon == toPolygon && progress >= 1f) {
                            drawCircle(color = fill)
                        } else {
                            if (progress != lastProgress) {
                                lastProgress = progress
                                androidPath.rewind()
                                morph.toPath(progress, androidPath)
                                androidPath.transform(scaleMatrix)
                            }
                            drawPath(path = composePath, color = fill)
                        }
                    }
                },
        )
        Text(
            text = modeLabel,
            style = if (size < 190.dp) {
                MaterialTheme.typography.titleLarge
            } else {
                MaterialTheme.typography.headlineMedium
            },
            fontWeight = FontWeight.SemiBold,
            color = contentColorState.value,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun polygonForMode(mode: ListeningMode): RoundedPolygon = when (mode) {
    ListeningMode.OFF -> MaterialShapes.Circle
    ListeningMode.TRANSPARENCY -> MaterialShapes.SoftBurst
    ListeningMode.ADAPTIVE -> MaterialShapes.Clover4Leaf
    ListeningMode.ANC -> MaterialShapes.Cookie9Sided
}
