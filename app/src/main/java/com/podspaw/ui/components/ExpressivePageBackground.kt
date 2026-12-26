package com.podspaw.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.podspaw.ui.theme.LocalPageBackdrop
import com.podspaw.ui.theme.LocalPiliDark
import com.podspaw.ui.theme.YoinMotion
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sqrt

/** How much of the accent the top of the wash takes (Yoin: lerp(surfaceContainer, accent, 0.18)). */
private const val WashAmount = 0.18f

/** Blooms are sized off the width, capped so a 1280dp landscape tablet doesn't get one giant glow. */
private val BloomSpan = 600.dp

/**
 * Upper bound on offscreen backdrop pixel count (~8 MiB RGBA_8888 per snapshot,
 * ~16 MiB peak during a 2-layer crossfade) so wide high-DPI displays such as
 * 1280dp tablets stay memory-bounded while standard viewports render 1:1.
 */
internal const val MaxBackdropCachePixels: Int = 1920 * 1080

internal data class BackdropPalette(
    val base: Color,
    val accent: Color,
    val surfaceContainer: Color,
    val surface: Color,
    val bottomColor: Color,
    val dark: Boolean,
)

internal data class BackdropGeometry(
    val belowPlayer: Boolean,
    val statusTopPx: Float,
    val viewportWidthPx: Float,
    val viewportHeightPx: Float,
    val bloomSpanPx: Float,
)

internal data class BackdropRenderSpec(
    val palette: BackdropPalette,
    val geometry: BackdropGeometry,
)

internal data class BloomSpec(
    val color: Color,
    val alpha: Float,
    val center: Offset,
    val radius: Float,
)

internal fun computeBackdropCacheSize(
    viewportWidthPx: Float,
    viewportHeightPx: Float,
    maxPixels: Int = MaxBackdropCachePixels,
): IntSize {
    val rawW = ceil(viewportWidthPx).toInt().coerceAtLeast(1)
    val rawH = ceil(viewportHeightPx).toInt().coerceAtLeast(1)
    val pixels = rawW.toLong() * rawH.toLong()
    if (pixels <= maxPixels.toLong()) {
        return IntSize(rawW, rawH)
    }
    val scale = sqrt(maxPixels.toDouble() / pixels.toDouble())
    val scaledW = (rawW * scale).toInt().coerceAtLeast(1)
    val scaledH = (rawH * scale).toInt().coerceAtLeast(1)
    return IntSize(scaledW, scaledH)
}

internal fun buildBloomSpecs(spec: BackdropRenderSpec): List<BloomSpec> {
    val g = spec.geometry
    val p = spec.palette
    val top = if (g.belowPlayer) g.statusTopPx + g.viewportWidthPx * 9f / 16f else 0f
    val h = (g.viewportHeightPx - top).coerceAtLeast(1f)
    val w = g.viewportWidthPx
    val span = min(w, g.bloomSpanPx)
    return listOf(
        BloomSpec(p.accent, if (p.dark) 0.24f else 0.20f, Offset(w * 0.10f, top + h * 0.04f), span * 0.95f),
        BloomSpec(p.base, if (p.dark) 0.20f else 0.14f, Offset(w * 0.92f, top + h * 0.20f), span * 0.80f),
        BloomSpec(p.accent, if (p.dark) 0.10f else 0.07f, Offset(w * 0.40f, top + h * 0.58f), span * 0.65f),
    )
}

internal fun resolveBackdropPalette(
    backdrop: com.podspaw.ui.theme.PageBackdrop?,
    scheme: androidx.compose.material3.ColorScheme,
    localDark: Boolean,
    bottomColor: Color,
): BackdropPalette {
    val base = backdrop?.base ?: scheme.primary
    val accent = backdrop?.accent ?: scheme.tertiary
    val washTop = backdrop?.surfaceContainer ?: scheme.surfaceContainer
    val surface = backdrop?.surface ?: scheme.surface
    val dark = backdrop?.dark ?: localDark
    val resolvedBottom = if (bottomColor == Color.Unspecified || (backdrop != null && bottomColor == scheme.surface)) {
        surface
    } else {
        bottomColor
    }
    return BackdropPalette(
        base = base,
        accent = accent,
        surfaceContainer = washTop,
        surface = surface,
        bottomColor = resolvedBottom,
        dark = dark,
    )
}

/**
 * Retains at most two offscreen backdrop layers (the active target and, during
 * a palette crossfade, the previous snapshot), releasing superseded layers
 * immediately on rapid palette changes, viewport geometry changes, crossfade
 * completion, or composable disposal.
 */
internal class BackdropLayerCache<Layer>(
    private val createLayer: () -> Layer,
    private val releaseLayer: (Layer) -> Unit,
) {
    var activeLayer: Layer? = null
        private set
    var previousLayer: Layer? = null
        private set
    var activeSpec: BackdropRenderSpec? = null
        private set
    var activeCacheSize: IntSize = IntSize.Zero
        private set

    fun ensureBaked(
        spec: BackdropRenderSpec,
        bake: (layer: Layer, spec: BackdropRenderSpec, cacheSize: IntSize) -> Unit,
    ) {
        val currentSpec = activeSpec
        val currentActive = activeLayer
        if (currentActive != null && currentSpec == spec) {
            return
        }

        val cacheSize = computeBackdropCacheSize(
            viewportWidthPx = spec.geometry.viewportWidthPx,
            viewportHeightPx = spec.geometry.viewportHeightPx,
        )

        val geometryChanged = currentSpec == null || currentSpec.geometry != spec.geometry
        if (geometryChanged) {
            // Viewport dimensions or layout geometry changed: discard any prior
            // snapshot so we never crossfade mismatched aspect ratios.
            previousLayer?.let {
                releaseLayer(it)
                previousLayer = null
            }
            currentActive?.let {
                releaseLayer(it)
                activeLayer = null
            }
        } else {
            // Palette changed at the same geometry: release any superseded
            // previous snapshot and retain the current active snapshot for crossfade.
            previousLayer?.let { releaseLayer(it) }
            previousLayer = currentActive
        }

        val nextLayer = createLayer()
        bake(nextLayer, spec, cacheSize)
        activeLayer = nextLayer
        activeSpec = spec
        activeCacheSize = cacheSize
    }

    fun releasePrevious() {
        previousLayer?.let {
            releaseLayer(it)
            previousLayer = null
        }
    }

    fun releaseAll() {
        previousLayer?.let {
            releaseLayer(it)
            previousLayer = null
        }
        activeLayer?.let {
            releaseLayer(it)
            activeLayer = null
        }
        activeSpec = null
        activeCacheSize = IntSize.Zero
    }
}

/**
 * Yoin's expressive page wash, behind [content]: a vertical wash from
 * `lerp(surfaceContainer, accent, 0.18)` at the top through `surface` to
 * [bottomColor], plus three soft radial blooms of the page's base / accent
 * ([LocalPageBackdrop], from [com.podspaw.ui.theme.CoverTheme]; the
 * theme's primary / tertiary elsewhere). It is static: a drifting glow
 * read as a moving edge behind text (owner, 2026-10-18).
 *
 * Cost: the static wash and three blooms are baked once per target palette or
 * viewport size into a cached offscreen [GraphicsLayer]. Palette changes
 * crossfade between the previous and new cached layers in the draw phase via
 * [YoinMotion.defaultEffectsSpec] without recomposing [content], and steady
 * state draws a single cached layer.
 *
 * [belowPlayer]: the page pins a 16:9 player under the status bar (stacked
 * video / live layouts); the wash then starts under it, so its tinted top is
 * the part you see, not the part the player covers. [animated] is kept for
 * callers and has no effect now that the wash is static.
 */
@Composable
fun ExpressivePageBackground(
    modifier: Modifier = Modifier,
    belowPlayer: Boolean = false,
    @Suppress("UNUSED_PARAMETER") animated: Boolean = true,
    bottomColor: Color = Color.Unspecified,
    content: @Composable BoxScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val backdrop = LocalPageBackdrop.current
    val localDark = LocalPiliDark.current
    val statusTop = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
    val targetPalette = resolveBackdropPalette(
        backdrop = backdrop,
        scheme = scheme,
        localDark = localDark,
        bottomColor = bottomColor,
    )
    val crossfadeSpec = YoinMotion.defaultEffectsSpec<Float>()
    val graphicsContext = LocalGraphicsContext.current
    val cache = remember(graphicsContext) {
        BackdropLayerCache<GraphicsLayer>(
            createLayer = {
                graphicsContext.createGraphicsLayer().apply {
                    compositingStrategy = CompositingStrategy.Offscreen
                }
            },
            releaseLayer = { graphicsContext.releaseGraphicsLayer(it) },
        )
    }
    val crossfadeProgress = remember { Animatable(1f) }
    val settledPalette = remember { mutableStateOf(targetPalette) }

    LaunchedEffect(targetPalette) {
        if (targetPalette == settledPalette.value) return@LaunchedEffect
        crossfadeProgress.snapTo(0f)
        settledPalette.value = targetPalette
        crossfadeProgress.animateTo(1f, animationSpec = crossfadeSpec)
        cache.releasePrevious()
    }

    DisposableEffect(cache) {
        onDispose { cache.releaseAll() }
    }

    Box(modifier) {
        Spacer(
            Modifier
                .matchParentSize()
                .graphicsLayer { clip = true }
                .drawBehind {
                    if (size.width <= 0f || size.height <= 0f) return@drawBehind
                    val spec = BackdropRenderSpec(
                        palette = targetPalette,
                        geometry = BackdropGeometry(
                            belowPlayer = belowPlayer,
                            statusTopPx = statusTop,
                            viewportWidthPx = size.width,
                            viewportHeightPx = size.height,
                            bloomSpanPx = BloomSpan.toPx(),
                        ),
                    )
                    cache.ensureBaked(spec) { layer, renderSpec, cacheSize ->
                        bakeBackdropIntoLayer(layer, renderSpec, cacheSize)
                    }
                    val active = cache.activeLayer ?: return@drawBehind
                    val previous = cache.previousLayer
                    val cacheSize = cache.activeCacheSize
                    // Always read both snapshot states so drawBehind stays subscribed
                    // even on the initial frame before LaunchedEffect snaps progress to 0f.
                    val animProgress = crossfadeProgress.value
                    val currentSettled = settledPalette.value
                    val progress = if (previous != null) {
                        if (currentSettled == targetPalette) {
                            animProgress.coerceIn(0f, 1f)
                        } else {
                            // LaunchedEffect has not snapped progress to 0f yet;
                            // hold the previous snapshot so the new palette never flashes.
                            0f
                        }
                    } else {
                        1f
                    }
                    val needsUpscale = cacheSize.width < size.width || cacheSize.height < size.height
                    if (needsUpscale && cacheSize.width > 0 && cacheSize.height > 0) {
                        scale(
                            scaleX = size.width / cacheSize.width.toFloat(),
                            scaleY = size.height / cacheSize.height.toFloat(),
                            pivot = Offset.Zero,
                        ) {
                            drawCachedBackdropLayers(previous, active, progress)
                        }
                    } else {
                        drawCachedBackdropLayers(previous, active, progress)
                    }
                },
        )
        CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
            content()
        }
    }
}

private fun DrawScope.drawCachedBackdropLayers(
    previous: GraphicsLayer?,
    active: GraphicsLayer,
    progress: Float,
) {
    if (previous != null && progress < 1f) {
        previous.alpha = 1f
        drawLayer(previous)
        if (progress > 0f) {
            active.alpha = progress
            drawLayer(active)
        }
    } else {
        active.alpha = 1f
        drawLayer(active)
    }
}

private fun DrawScope.bakeBackdropIntoLayer(
    layer: GraphicsLayer,
    spec: BackdropRenderSpec,
    cacheSize: IntSize,
) {
    val p = spec.palette
    val g = spec.geometry
    val top = if (g.belowPlayer) g.statusTopPx + g.viewportWidthPx * 9f / 16f else 0f
    val w = g.viewportWidthPx
    val h = g.viewportHeightPx
    val washFrom = lerp(p.surfaceContainer, p.accent, WashAmount)
    val wash = Brush.verticalGradient(
        colorStops = Array(WashStops + 1) { i ->
            val t = i / WashStops.toFloat()
            // Smoothstep down to the surface by the middle, then to bottomColor: no kink.
            val c = if (t <= 0.5f) {
                lerp(washFrom, p.surface, smooth(t / 0.5f))
            } else {
                lerp(p.surface, p.bottomColor, smooth((t - 0.5f) / 0.5f))
            }
            t to c
        },
        startY = top,
        endY = h,
    )
    val blooms = buildBloomSpecs(spec).map { Bloom(it.color, it.alpha, it.center, it.radius) }
    val scaleX = cacheSize.width.toFloat() / w
    val scaleY = cacheSize.height.toFloat() / h
    val viewportSize = Size(w, h)
    layer.record(
        density = this,
        layoutDirection = layoutDirection,
        size = cacheSize,
    ) {
        if (scaleX < 1f || scaleY < 1f) {
            scale(scaleX = scaleX, scaleY = scaleY, pivot = Offset.Zero) {
                drawRect(brush = wash, size = viewportSize)
                blooms.forEach { it.draw(this) }
            }
        } else {
            drawRect(brush = wash, size = viewportSize)
            blooms.forEach { it.draw(this) }
        }
    }
}

/**
 * A soft radial glow: [alpha] at the centre, gone at [radius]. The falloff is a
 * smoothstep (flat at the centre and at the rim), so there is no ring where the
 * glow ends, and it is drawn with a dithered paint so the long, faint ramp does
 * not band on 8-bit panels. Fades to the colour itself at zero alpha, never grey.
 */
private class Bloom(color: Color, alpha: Float, private val center: Offset, private val radius: Float) {
    private val paint = android.graphics.Paint().apply {
        isAntiAlias = true
        isDither = true
        val argb = IntArray(BloomStops + 1) { i ->
            val t = i / BloomStops.toFloat()
            color.copy(alpha = alpha * (1f - smooth(t))).toArgb()
        }
        val positions = FloatArray(BloomStops + 1) { i -> i / BloomStops.toFloat() }
        shader = android.graphics.RadialGradient(
            center.x, center.y, radius, argb, positions, android.graphics.Shader.TileMode.CLAMP,
        )
    }

    fun draw(scope: DrawScope) {
        scope.drawIntoCanvas { it.nativeCanvas.drawCircle(center.x, center.y, radius, paint) }
    }
}

private const val BloomStops = 16
private const val WashStops = 12

/** Smoothstep: zero slope at both ends. */
private fun smooth(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}


