package com.podspaw.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.graphics.shapes.toPath
import com.podspaw.protocol.ListeningMode
import com.podspaw.ui.theme.LocalPageBackdrop
import com.podspaw.ui.theme.YoinMotion
import com.podspaw.ui.theme.YoinMotionRole
import com.podspaw.ui.theme.YoinMotionSpeed
import com.podspaw.ui.theme.modeStageColors
import com.podspaw.ui.theme.podsIsDark
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

/**
 * Calm breathing mode stage floating directly on the page wash (no outer card frame):
 * - Disconnected: still circle
 * - Connecting: Expressive morph loop + gentle spin & breathing scale pulse
 * - Off: still circle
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
    connecting: Boolean = false,
    size: Dp = 232.dp,
    disabledModes: Set<ListeningMode> = emptySet(),
    swipeFrom: ListeningMode = mode,
    visible: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalPageBackdrop.current?.dark ?: podsIsDark()
    val haptics = LocalHapticFeedback.current
    val isConnecting = connecting && !connected
    val (targetFill, targetContent) = if (isConnecting) {
        scheme.primaryContainer to scheme.onPrimaryContainer
    } else {
        modeStageColors(
            mode = mode,
            connected = connected,
            ancAuraTint = auraTintEnabled,
            scheme = scheme,
            dark = dark,
        )
    }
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

    val connectingShapes = remember {
        listOf(
            MaterialShapes.SoftBurst,
            MaterialShapes.Clover4Leaf,
            MaterialShapes.Cookie9Sided,
        )
    }
    var connectingShapeIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(isConnecting, visible) {
        if (!visible) return@LaunchedEffect
        if (!isConnecting) {
            connectingShapeIndex = 0
            return@LaunchedEffect
        }
        while (true) {
            delay(900L)
            connectingShapeIndex = (connectingShapeIndex + 1) % connectingShapes.size
        }
    }

    val effectiveMode = if (connected) mode else ListeningMode.OFF
    val targetPolygon = if (isConnecting) {
        connectingShapes[connectingShapeIndex]
    } else {
        remember(effectiveMode) { polygonForMode(effectiveMode) }
    }
    var fromPolygon by remember { mutableStateOf(targetPolygon) }
    var toPolygon by remember { mutableStateOf(targetPolygon) }
    val morph = remember(fromPolygon, toPolygon) { Morph(fromPolygon, toPolygon) }
    val morphProgress = remember { Animatable(1f) }
    val spinDeg = remember { mutableFloatStateOf(0f) }
    val pulseOffset = remember { mutableFloatStateOf(0f) }

    LaunchedEffect(targetPolygon, isConnecting) {
        if (targetPolygon != toPolygon) {
            fromPolygon = toPolygon
            toPolygon = targetPolygon
            morphProgress.snapTo(0f)
            morphProgress.animateTo(
                targetValue = 1f,
                animationSpec = if (isConnecting) {
                    spring(dampingRatio = 0.62f, stiffness = 150f)
                } else {
                    spring(dampingRatio = 0.55f, stiffness = 170f)
                },
            )
        }
    }

    val spinDegPerSec = when {
        isConnecting -> 18f
        !connected -> 0f
        mode == ListeningMode.OFF -> 0f
        mode == ListeningMode.TRANSPARENCY -> 5f
        mode == ListeningMode.ADAPTIVE -> -4f
        else -> 3f
    }

    // The main tab stays composed under controls for predictive back. Pause its
    // frame clock while fully covered and resume at the same angle on reveal.
    LaunchedEffect(spinDegPerSec, isConnecting, visible) {
        if (!visible) return@LaunchedEffect
        if (spinDegPerSec == 0f && !isConnecting) {
            pulseOffset.floatValue = 0f
            return@LaunchedEffect
        }
        var lastNanos = 0L
        var elapsedSec = 0f
        while (true) {
            withFrameNanos { now ->
                if (lastNanos != 0L) {
                    val dt = ((now - lastNanos) / 1_000_000_000f).coerceAtMost(0.05f)
                    spinDeg.floatValue = (spinDeg.floatValue + spinDegPerSec * dt) % 360f
                    if (isConnecting) {
                        elapsedSec += dt
                        pulseOffset.floatValue = 0.03f * sin(elapsedSec * 2f * PI.toFloat() / 1.8f)
                    } else {
                        pulseOffset.floatValue = 0f
                    }
                }
                lastNanos = now
            }
        }
    }

    val swipeModifier = if (connected && availableModes.count { it !in disabledModes } > 1) {
        var accumulatedDrag by remember { mutableFloatStateOf(0f) }
        Modifier.pointerInput(swipeFrom, availableModes, disabledModes) {
            detectHorizontalDragGestures(
                onDragStart = { accumulatedDrag = 0f },
                onDragCancel = { accumulatedDrag = 0f },
                onDragEnd = {
                    val thresholdPx = 36.dp.toPx()
                    if (accumulatedDrag > thresholdPx || accumulatedDrag < -thresholdPx) {
                        val delta = if (accumulatedDrag > 0f) 1 else -1
                        nextSwipeMode(availableModes, swipeFrom, delta, disabledModes)?.let { next ->
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelectMode(next)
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
                .graphicsLayer {
                    rotationZ = spinDeg.floatValue
                    val scale = 1f + pulseOffset.floatValue
                    scaleX = scale
                    scaleY = scale
                }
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
                        if (!isConnecting && effectiveMode == ListeningMode.OFF && fromPolygon == toPolygon && progress >= 1f) {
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
        val renderLabel: @Composable (String) -> Unit = { label ->
            val type = MaterialTheme.typography
            val style = if (size < 190.dp) type.titleLarge else type.headlineMedium
            Text(
                text = label,
                modifier = Modifier.padding(horizontal = 8.dp),
                style = style,
                autoSize = TextAutoSize.StepBased(minFontSize = type.bodySmall.fontSize, maxFontSize = style.fontSize),
                fontWeight = FontWeight.SemiBold,
                color = contentColorState.value,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
        // Never keep an outgoing connection status over the new battery and controls.
        if (!connected) {
            renderLabel(modeLabel)
        } else {
            AnimatedContent(
                targetState = modeLabel,
                transitionSpec = {
                    (YoinMotion.fadeIn(YoinMotionRole.Expressive, YoinMotionSpeed.Fast) +
                        YoinMotion.scaleIn(YoinMotionRole.Expressive, YoinMotionSpeed.Fast, initialScale = 0.9f))
                        .togetherWith(
                            YoinMotion.fadeOut(YoinMotionRole.Expressive, YoinMotionSpeed.Fast) +
                                YoinMotion.scaleOut(YoinMotionRole.Expressive, YoinMotionSpeed.Fast, targetScale = 0.94f),
                        )
                },
                contentAlignment = Alignment.Center,
                label = "breathingStageLabel",
            ) { label -> renderLabel(label) }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun polygonForMode(mode: ListeningMode): RoundedPolygon = when (mode) {
    ListeningMode.OFF -> MaterialShapes.Circle
    ListeningMode.TRANSPARENCY -> MaterialShapes.SoftBurst
    ListeningMode.ADAPTIVE -> MaterialShapes.Clover4Leaf
    ListeningMode.ANC -> MaterialShapes.Cookie9Sided
}

internal fun nextSwipeMode(
    modes: List<ListeningMode>,
    from: ListeningMode,
    delta: Int,
    disabled: Set<ListeningMode>,
): ListeningMode? {
    val index = modes.indexOf(from)
    if (index < 0 || delta !in listOf(-1, 1)) return null
    var next = index + delta
    while (next in modes.indices && modes[next] in disabled) next += delta
    return modes.getOrNull(next)
}
