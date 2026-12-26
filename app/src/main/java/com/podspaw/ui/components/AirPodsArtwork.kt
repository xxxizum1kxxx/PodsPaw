package com.podspaw.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.toPath
import com.podspaw.ui.theme.YoinMotion

enum class AirPodsFormFactor {
    PRO_2,
    PRO_3,
    PRO_1,
    STANDARD,
    MAX,
}

enum class ListeningAuraMode {
    OFF,
    TRANSPARENCY,
    ADAPTIVE,
    ANC,
}

/**
 * Living AirPods Hero Stage: a morphing tonal MaterialShapes aura behind crisp,
 * theme-harmonized vector hardware illustrations that breathe with listening mode
 * and wearing state. Flat expressive geometry — zero drop shadows or raster cutouts.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AirPodsHeroArtwork(
    formFactor: AirPodsFormFactor,
    auraMode: ListeningAuraMode,
    leftInEar: Boolean = true,
    rightInEar: Boolean = true,
    chargingCaseOpen: Boolean = false,
    auraTintEnabled: Boolean = true,
    modifier: Modifier = Modifier,
    size: Dp = 200.dp,
) {
    val scheme = MaterialTheme.colorScheme
    val targetAuraColor = if (!auraTintEnabled) {
        scheme.surfaceContainerHighest
    } else {
        when (auraMode) {
            ListeningAuraMode.ANC -> scheme.primaryContainer
            ListeningAuraMode.TRANSPARENCY -> scheme.tertiaryContainer
            ListeningAuraMode.ADAPTIVE -> scheme.secondaryContainer
            ListeningAuraMode.OFF -> scheme.surfaceContainerHighest
        }
    }
    val auraColorState = animateColorAsState(
        targetValue = targetAuraColor,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "auraColor",
    )
    val auraRotationState = animateFloatAsState(
        targetValue = when (auraMode) {
            ListeningAuraMode.OFF -> 0f
            ListeningAuraMode.TRANSPARENCY -> 24f
            ListeningAuraMode.ADAPTIVE -> -18f
            ListeningAuraMode.ANC -> 42f
        },
        animationSpec = YoinMotion.slowSpatialSpec(),
        label = "auraRotation",
    )
    val budLiftLeftState = animateDpAsState(
        targetValue = if (leftInEar) (-6).dp else 4.dp,
        animationSpec = YoinMotion.defaultSpatialSpec(),
        label = "budLiftLeft",
    )
    val budLiftRightState = animateDpAsState(
        targetValue = if (rightInEar) (-6).dp else 4.dp,
        animationSpec = YoinMotion.defaultSpatialSpec(),
        label = "budLiftRight",
    )
    val auraProgressState = animateFloatAsState(
        targetValue = if (auraMode == ListeningAuraMode.OFF) 0f else 1f,
        animationSpec = YoinMotion.defaultSpatialSpec(),
        label = "auraMorph",
    )
    val auraMorph = remember(auraMode) {
        val targetPolygon = when (auraMode) {
            ListeningAuraMode.ANC -> MaterialShapes.Cookie7Sided
            ListeningAuraMode.TRANSPARENCY -> MaterialShapes.SoftBurst
            ListeningAuraMode.ADAPTIVE -> MaterialShapes.Clover4Leaf
            ListeningAuraMode.OFF -> MaterialShapes.Circle
        }
        Morph(MaterialShapes.Circle, targetPolygon)
    }

    val bodyColor = Color(0xFFF6F7FB)
    val shadeColor = Color(0xFFD5DAE8)
    val detailColor = Color(0xFF23283A).copy(alpha = 0.78f)
    val innerRingColor = scheme.surface.copy(alpha = 0.45f)
    val accentColor = if (!auraTintEnabled) {
        scheme.outline
    } else {
        when (auraMode) {
            ListeningAuraMode.ANC -> scheme.primary
            ListeningAuraMode.TRANSPARENCY -> scheme.tertiary
            ListeningAuraMode.ADAPTIVE -> scheme.secondary
            ListeningAuraMode.OFF -> scheme.outline
        }
    }
    val animatedAccentState = animateColorAsState(
        targetValue = accentColor,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "artworkAccent",
    )

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        // Outer morphing tonal aura
        Box(
            modifier = Modifier
                .fillMaxSize(0.92f)
                .graphicsLayer { rotationZ = auraRotationState.value }
                .drawWithCache {
                    val scaleMatrix = android.graphics.Matrix().apply {
                        setScale(this@drawWithCache.size.width, this@drawWithCache.size.height)
                    }
                    val androidPath = android.graphics.Path()
                    val composePath = androidPath.asComposePath()
                    var lastProgress = Float.NaN
                    onDrawBehind {
                        val color = auraColorState.value
                        val progress = auraProgressState.value.coerceIn(0f, 1f)
                        if (auraMode == ListeningAuraMode.OFF && progress <= 0f) {
                            drawCircle(color = color)
                        } else {
                            if (progress != lastProgress) {
                                lastProgress = progress
                                androidPath.rewind()
                                auraMorph.toPath(progress, androidPath)
                                androidPath.transform(scaleMatrix)
                            }
                            drawPath(path = composePath, color = color)
                        }
                    }
                },
        )
        // Subtle inner ring echoing acoustic wave isolation
        Box(
            modifier = Modifier
                .fillMaxSize(0.66f)
                .graphicsLayer { rotationZ = -auraRotationState.value * 0.5f }
                .clip(CircleShape)
                .drawBehind { drawRect(innerRingColor) },
        )

        if (formFactor == AirPodsFormFactor.MAX) {
            Spacer(
                modifier = Modifier
                    .fillMaxSize(0.76f)
                    .aspectRatio(1f)
                    .drawWithCache {
                        val w = this.size.width
                        val h = this.size.height
                        val archPath = Path().apply {
                            moveTo(w * 0.18f, h * 0.52f)
                            cubicTo(w * 0.16f, h * 0.06f, w * 0.84f, h * 0.06f, w * 0.82f, h * 0.52f)
                        }
                        val outerHeadbandStroke = Stroke(width = w * 0.09f, cap = StrokeCap.Round)
                        val innerHeadbandStroke = Stroke(width = w * 0.03f, cap = StrokeCap.Round)
                        onDrawBehind {
                            drawAirPodsMax(
                                archPath = archPath,
                                outerHeadbandStroke = outerHeadbandStroke,
                                innerHeadbandStroke = innerHeadbandStroke,
                                bodyColor = bodyColor,
                                shadeColor = shadeColor,
                                detailColor = detailColor,
                                accentColor = animatedAccentState.value,
                            )
                        }
                    },
            )
        } else {
            val isPro = formFactor != AirPodsFormFactor.STANDARD
            // Left earbud
            Canvas(
                modifier = Modifier
                    .fillMaxSize(0.48f)
                    .offset {
                        IntOffset(
                            x = (-size * 0.195f).roundToPx(),
                            y = (budLiftLeftState.value - 2.dp).roundToPx(),
                        )
                    }
                    .alpha(if (leftInEar) 1f else 0.78f),
            ) {
                drawSingleAirPod(
                    isLeft = true,
                    isPro = isPro,
                    bodyColor = bodyColor,
                    shadeColor = shadeColor,
                    detailColor = detailColor,
                    accentColor = animatedAccentState.value,
                )
            }
            // Right earbud
            Canvas(
                modifier = Modifier
                    .fillMaxSize(0.48f)
                    .offset {
                        IntOffset(
                            x = (size * 0.195f).roundToPx(),
                            y = (budLiftRightState.value - 2.dp).roundToPx(),
                        )
                    }
                    .alpha(if (rightInEar) 1f else 0.78f),
            ) {
                drawSingleAirPod(
                    isLeft = false,
                    isPro = isPro,
                    bodyColor = bodyColor,
                    shadeColor = shadeColor,
                    detailColor = detailColor,
                    accentColor = animatedAccentState.value,
                )
            }
            // Optional open-case hint LED pill near bottom
            if (chargingCaseOpen) {
                Canvas(
                    modifier = Modifier
                        .size(width = size * 0.2f, height = 6.dp)
                        .align(Alignment.BottomCenter)
                        .offset(y = (-size * 0.16f)),
                ) {
                    drawRoundRect(
                        color = animatedAccentState.value,
                        cornerRadius = CornerRadius(this.size.height / 2f),
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawSingleAirPod(
    isLeft: Boolean,
    isPro: Boolean,
    bodyColor: Color,
    shadeColor: Color,
    detailColor: Color,
    accentColor: Color,
) {
    val w = size.width
    val h = size.height
    val cx = w * 0.5f
    val headCy = h * 0.31f
    val headRx = w * if (isPro) 0.29f else 0.25f
    val headRy = h * if (isPro) 0.21f else 0.18f
    val tilt = if (isLeft) -10f else 10f
    val dir = if (isLeft) 1f else -1f

    rotate(degrees = tilt, pivot = Offset(cx, headCy)) {
        // Stem
        val stemW = w * 0.16f
        val stemTop = headCy + headRy * 0.35f
        val stemH = h * if (isPro) 0.43f else 0.52f
        val stemX = cx - stemW / 2f - dir * w * 0.04f
        drawRoundRect(
            color = bodyColor,
            topLeft = Offset(stemX, stemTop),
            size = Size(stemW, stemH),
            cornerRadius = CornerRadius(stemW / 2f),
        )
        // Subtle stem cap contact tip
        drawRoundRect(
            color = shadeColor,
            topLeft = Offset(stemX, stemTop + stemH - stemW * 0.55f),
            size = Size(stemW, stemW * 0.55f),
            cornerRadius = CornerRadius(stemW / 2f),
        )

        // Earbud acoustic head
        drawOval(
            color = bodyColor,
            topLeft = Offset(cx - headRx, headCy - headRy),
            size = Size(headRx * 2f, headRy * 2f),
        )

        // Silicone ear-tip silhouette for Pro models
        if (isPro) {
            val tipCenterX = cx + dir * headRx * 0.72f
            drawOval(
                color = shadeColor,
                topLeft = Offset(tipCenterX - w * 0.13f, headCy - headRy * 0.62f),
                size = Size(w * 0.26f, headRy * 1.24f),
            )
            // Tiny acoustic inner ring
            drawCircle(
                color = accentColor.copy(alpha = 0.28f),
                radius = w * 0.055f,
                center = Offset(tipCenterX + dir * w * 0.03f, headCy),
            )
        }

        // Outer black acoustic mesh grille
        val meshW = w * 0.075f
        val meshH = h * 0.125f
        val meshX = cx - dir * headRx * 0.42f - meshW / 2f
        drawRoundRect(
            color = detailColor,
            topLeft = Offset(meshX, headCy - meshH / 2f),
            size = Size(meshW, meshH),
            cornerRadius = CornerRadius(meshW / 2f),
        )

        // Subtle force-sensor groove along the stem
        val grooveW = w * 0.035f
        val grooveH = h * 0.10f
        drawRoundRect(
            color = accentColor.copy(alpha = 0.55f),
            topLeft = Offset(stemX + stemW / 2f - grooveW / 2f, stemTop + stemH * 0.36f),
            size = Size(grooveW, grooveH),
            cornerRadius = CornerRadius(grooveW / 2f),
        )
    }
}

private fun DrawScope.drawAirPodsMax(
    archPath: Path,
    outerHeadbandStroke: Stroke,
    innerHeadbandStroke: Stroke,
    bodyColor: Color,
    shadeColor: Color,
    detailColor: Color,
    accentColor: Color,
) {
    val w = size.width
    val h = size.height
    // Headband outer arc
    drawPath(
        path = archPath,
        color = shadeColor,
        style = outerHeadbandStroke,
    )
    // Inner breathable mesh canopy hint
    drawPath(
        path = archPath,
        color = accentColor.copy(alpha = 0.45f),
        style = innerHeadbandStroke,
    )
    // Left & Right earcups
    val cupW = w * 0.24f
    val cupH = h * 0.36f
    val cupY = h * 0.44f
    drawRoundRect(
        color = bodyColor,
        topLeft = Offset(w * 0.10f, cupY),
        size = Size(cupW, cupH),
        cornerRadius = CornerRadius(cupW * 0.42f),
    )
    drawRoundRect(
        color = bodyColor,
        topLeft = Offset(w * 0.66f, cupY),
        size = Size(cupW, cupH),
        cornerRadius = CornerRadius(cupW * 0.42f),
    )
    // Cushions
    drawRoundRect(
        color = detailColor.copy(alpha = 0.35f),
        topLeft = Offset(w * 0.25f, cupY + cupH * 0.08f),
        size = Size(w * 0.08f, cupH * 0.84f),
        cornerRadius = CornerRadius(w * 0.04f),
    )
    drawRoundRect(
        color = detailColor.copy(alpha = 0.35f),
        topLeft = Offset(w * 0.67f, cupY + cupH * 0.08f),
        size = Size(w * 0.08f, cupH * 0.84f),
        cornerRadius = CornerRadius(w * 0.04f),
    )
    // Digital Crown accent
    drawRoundRect(
        color = accentColor,
        topLeft = Offset(w * 0.81f, cupY + cupH * 0.12f),
        size = Size(w * 0.055f, h * 0.06f),
        cornerRadius = CornerRadius(w * 0.02f),
    )
}
