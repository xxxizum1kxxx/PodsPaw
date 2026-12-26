package com.podspaw

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.IntSize
import com.podspaw.ui.components.BackdropGeometry
import com.podspaw.ui.components.BackdropLayerCache
import com.podspaw.ui.components.BackdropPalette
import com.podspaw.ui.components.BackdropRenderSpec
import com.podspaw.ui.components.MaxBackdropCachePixels
import com.podspaw.ui.components.buildBloomSpecs
import com.podspaw.ui.components.computeBackdropCacheSize
import com.podspaw.ui.components.resolveBackdropPalette
import com.podspaw.protocol.ListeningMode
import com.podspaw.ui.theme.PageBackdrop
import com.podspaw.ui.theme.YoinMotion
import com.podspaw.ui.theme.modeStageColors
import com.podspaw.ui.theme.modeTintedBackdrop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ExpressiveBackdropCacheTest {

    private class FakeLayer(val id: Int) {
        var released: Boolean = false
        var bakedBloomCount: Int = 0
    }

    private fun phoneGeometry(
        belowPlayer: Boolean = false,
        width: Float = 1080f,
        height: Float = 1920f,
    ) = BackdropGeometry(
        belowPlayer = belowPlayer,
        statusTopPx = 84f,
        viewportWidthPx = width,
        viewportHeightPx = height,
        bloomSpanPx = 1575f,
    )

    private fun paletteA() = BackdropPalette(
        base = Color(0xFF5B6BC0),
        accent = Color(0xFF39A0A8),
        surfaceContainer = Color(0xFF1E2028),
        surface = Color(0xFF14151B),
        bottomColor = Color(0xFF14151B),
        dark = true,
    )

    private fun paletteB() = BackdropPalette(
        base = Color(0xFFC05B7A),
        accent = Color(0xFFA88B39),
        surfaceContainer = Color(0xFF281E22),
        surface = Color(0xFF1B1417),
        bottomColor = Color(0xFF1B1417),
        dark = true,
    )

    private fun paletteC() = BackdropPalette(
        base = Color(0xFF3B8E6E),
        accent = Color(0xFF6B5BC0),
        surfaceContainer = Color(0xFFF1F5F3),
        surface = Color(0xFFFAFDFB),
        bottomColor = Color(0xFFFAFDFB),
        dark = false,
    )

    @Test
    fun yoinMotionExposesSharedMotionSchemeSingletons() {
        assertSame(YoinMotion.expressiveMotionScheme, YoinMotion.expressiveMotionScheme)
        assertSame(YoinMotion.standardMotionScheme, YoinMotion.standardMotionScheme)
    }

    @Test
    fun podsThemeAndPreviewReuseMotionSchemeSingletonAndAvoidBackdropSprings() {
        var root = File(System.getProperty("user.dir") ?: ".")
        if (root.name == "app") root = root.parentFile ?: root
        val podsTheme = File(root, "app/src/main/java/com/podspaw/ui/theme/PodsTheme.kt").readText()
        val animatedScheme = File(root, "app/src/main/java/com/podspaw/ui/theme/AnimatedColorScheme.kt").readText()

        assertTrue("PodsTheme must not allocate MotionScheme.expressive()", !podsTheme.contains("MotionScheme.expressive()"))
        assertTrue("PodsTheme must not chain animateColorAsState for backdrop", !podsTheme.contains("animateColorAsState("))
        assertTrue("PodsTheme must reuse YoinMotion.expressiveMotionScheme", podsTheme.contains("YoinMotion.expressiveMotionScheme"))
        assertTrue(
            "AnimatedColorSchemePreview must reuse YoinMotion.expressiveMotionScheme",
            !animatedScheme.contains("MotionScheme.expressive()"),
        )
    }

    @Test
    fun fullWashTransitionBoundsBloomShaderConstructionToOncePerTargetPalette() {
        var nextId = 1
        var bloomSetBuilds = 0
        var totalBloomsConstructed = 0
        val created = mutableListOf<FakeLayer>()
        val cache = BackdropLayerCache(
            createLayer = { FakeLayer(nextId++).also { created += it } },
            releaseLayer = { it.released = true },
        )

        val geom = phoneGeometry()
        val schemeA = darkColorScheme(
            primary = paletteA().base,
            tertiary = paletteA().accent,
            surfaceContainer = paletteA().surfaceContainer,
            surface = paletteA().surface,
        )
        val schemeB = darkColorScheme(
            primary = paletteB().base,
            tertiary = paletteB().accent,
            surfaceContainer = paletteB().surfaceContainer,
            surface = paletteB().surface,
        )
        val backdropA = PageBackdrop(
            base = schemeA.primary,
            accent = schemeA.tertiary,
            surfaceContainer = schemeA.surfaceContainer,
            surface = schemeA.surface,
            dark = true,
        )
        val backdropB = PageBackdrop(
            base = schemeB.primary,
            accent = schemeB.tertiary,
            surfaceContainer = schemeB.surfaceContainer,
            surface = schemeB.surface,
            dark = true,
        )

        fun drawFrame(backdrop: PageBackdrop, displayedScheme: androidx.compose.material3.ColorScheme) {
            val resolved = resolveBackdropPalette(
                backdrop = backdrop,
                scheme = displayedScheme,
                localDark = true,
                bottomColor = Color.Unspecified,
            )
            cache.ensureBaked(BackdropRenderSpec(resolved, geom)) { layer, spec, _ ->
                val blooms = buildBloomSpecs(spec)
                bloomSetBuilds++
                totalBloomsConstructed += blooms.size
                layer.bakedBloomCount = blooms.size
            }
        }

        // Initial steady-state frames on Palette A
        repeat(10) { drawFrame(backdropA, schemeA) }
        assertEquals(1, bloomSetBuilds)
        assertEquals(3, totalBloomsConstructed)
        assertNull(cache.previousLayer)
        assertNotNull(cache.activeLayer)

        // Full 12-step quantized ColorScheme wash from A -> B with 5 display frames per step (60 frames total)
        for (step in 1..12) {
            val fraction = step / 12f
            val stepScheme = darkColorScheme(
                primary = lerp(schemeA.primary, schemeB.primary, fraction),
                tertiary = lerp(schemeA.tertiary, schemeB.tertiary, fraction),
                surfaceContainer = lerp(schemeA.surfaceContainer, schemeB.surfaceContainer, fraction),
                surface = lerp(schemeA.surface, schemeB.surface, fraction),
            )
            repeat(5) { drawFrame(backdropB, stepScheme) }
        }

        // Exactly 1 new bloom set (3 blooms) constructed for target palette B across all 60 frames
        assertEquals(2, bloomSetBuilds)
        assertEquals(6, totalBloomsConstructed)
        assertNotNull("Previous snapshot must be retained during crossfade", cache.previousLayer)
        assertEquals(1, cache.previousLayer?.id)
        assertEquals(2, cache.activeLayer?.id)

        // Crossfade completes -> previous snapshot released; steady state draws only active layer
        cache.releasePrevious()
        assertNull(cache.previousLayer)
        assertTrue(created[0].released)
        assertTrue(!created[1].released)

        // Subsequent steady-state frames do zero bakes
        repeat(30) { drawFrame(backdropB, schemeB) }
        assertEquals(2, bloomSetBuilds)
        assertEquals(6, totalBloomsConstructed)

        cache.releaseAll()
        assertTrue(created.all { it.released })
    }

    @Test
    fun rapidConsecutivePaletteSwitchesReleaseSupersededSnapshotsWithoutLeaking() {
        var nextId = 1
        val created = mutableListOf<FakeLayer>()
        val cache = BackdropLayerCache(
            createLayer = { FakeLayer(nextId++).also { created += it } },
            releaseLayer = { it.released = true },
        )
        val geom = phoneGeometry()

        // Palette A baked
        cache.ensureBaked(BackdropRenderSpec(paletteA(), geom)) { _, _, _ -> }
        assertEquals(1, cache.activeLayer?.id)
        assertNull(cache.previousLayer)

        // Switch A -> B (crossfade starts: previous = A, active = B)
        cache.ensureBaked(BackdropRenderSpec(paletteB(), geom)) { _, _, _ -> }
        assertEquals(1, cache.previousLayer?.id)
        assertEquals(2, cache.activeLayer?.id)
        assertTrue(!created[0].released)
        assertTrue(!created[1].released)

        // Rapid switch B -> C before A -> B finishes: A must be released immediately!
        cache.ensureBaked(BackdropRenderSpec(paletteC(), geom)) { _, _, _ -> }
        assertTrue("Superseded snapshot A must be released immediately", created[0].released)
        assertEquals(2, cache.previousLayer?.id)
        assertEquals(3, cache.activeLayer?.id)
        assertTrue(!created[1].released)
        assertTrue(!created[2].released)

        // Rapid switch C -> A before B -> C finishes: B must be released immediately!
        cache.ensureBaked(BackdropRenderSpec(paletteA(), geom)) { _, _, _ -> }
        assertTrue("Superseded snapshot B must be released immediately", created[1].released)
        assertEquals(3, cache.previousLayer?.id)
        assertEquals(4, cache.activeLayer?.id)

        // Settle crossfade on final target A
        cache.releasePrevious()
        assertTrue(created[2].released)
        assertNull(cache.previousLayer)
        assertEquals(4, cache.activeLayer?.id)
        assertEquals(paletteA(), cache.activeSpec?.palette)

        // Dispose releases final active layer
        cache.releaseAll()
        assertTrue(created.all { it.released })
    }

    @Test
    fun viewportResizeReleasesPriorSnapshotAndBoundsWideTabletMemory() {
        var nextId = 1
        val created = mutableListOf<FakeLayer>()
        val cache = BackdropLayerCache(
            createLayer = { FakeLayer(nextId++).also { created += it } },
            releaseLayer = { it.released = true },
        )

        val phoneSpec = BackdropRenderSpec(paletteA(), phoneGeometry(width = 1080f, height = 1920f))
        cache.ensureBaked(phoneSpec) { _, _, _ -> }
        assertEquals(IntSize(1080, 1920), cache.activeCacheSize)

        // Trigger palette crossfade so previousLayer is non-null
        cache.ensureBaked(BackdropRenderSpec(paletteB(), phoneGeometry(width = 1080f, height = 1920f))) { _, _, _ -> }
        assertNotNull(cache.previousLayer)

        // Rotate / resize to 1280dp x 800dp tablet at 3x density (3840 x 2400 px)
        val tabletSpec = BackdropRenderSpec(paletteB(), phoneGeometry(width = 3840f, height = 2400f))
        cache.ensureBaked(tabletSpec) { _, _, _ -> }

        // Both old phone layers must be released (no stretched crossfade)
        assertTrue(created[0].released)
        assertTrue(created[1].released)
        assertNull(cache.previousLayer)
        assertNotNull(cache.activeLayer)

        val tabletPixels = cache.activeCacheSize.width.toLong() * cache.activeCacheSize.height.toLong()
        assertTrue(
            "Tablet offscreen cache ($tabletPixels px) must stay within MaxBackdropCachePixels ($MaxBackdropCachePixels)",
            tabletPixels <= MaxBackdropCachePixels.toLong(),
        )
        assertTrue(cache.activeCacheSize.width > cache.activeCacheSize.height)

        cache.releaseAll()
        assertTrue(created.all { it.released })
    }

    @Test
    fun computeBackdropCacheSizePreservesExactSizeUnderBudgetAndScalesDownAbove() {
        assertEquals(IntSize(412, 915), computeBackdropCacheSize(412f, 915f))
        assertEquals(IntSize(1280, 800), computeBackdropCacheSize(1280f, 800f))
        assertEquals(IntSize(1080, 1920), computeBackdropCacheSize(1080f, 1920f))

        val tablet2x = computeBackdropCacheSize(2560f, 1600f)
        assertTrue(tablet2x.width.toLong() * tablet2x.height.toLong() <= MaxBackdropCachePixels.toLong())
        assertTrue(tablet2x.width > 0 && tablet2x.height > 0)
    }

    @Test
    fun resolveBackdropPaletteHonorsExplicitBottomColorAndFallbackWhenLocalMissing() {
        val scheme = lightColorScheme(
            primary = Color(0xFF112233),
            tertiary = Color(0xFF445566),
            surfaceContainer = Color(0xFFE0E0E0),
            surface = Color(0xFFFFFFFF),
        )
        val customBottom = Color(0xFF000000)

        // Fallback when LocalPageBackdrop is null
        val fallback = resolveBackdropPalette(
            backdrop = null,
            scheme = scheme,
            localDark = false,
            bottomColor = Color.Unspecified,
        )
        assertEquals(scheme.primary, fallback.base)
        assertEquals(scheme.tertiary, fallback.accent)
        assertEquals(scheme.surfaceContainer, fallback.surfaceContainer)
        assertEquals(scheme.surface, fallback.surface)
        assertEquals(scheme.surface, fallback.bottomColor)
        assertEquals(false, fallback.dark)

        // Explicit custom bottomColor preserved even when PageBackdrop is present
        val backdrop = PageBackdrop(
            base = paletteA().base,
            accent = paletteA().accent,
            surfaceContainer = paletteA().surfaceContainer,
            surface = paletteA().surface,
            dark = true,
        )
        val withCustom = resolveBackdropPalette(
            backdrop = backdrop,
            scheme = scheme,
            localDark = false,
            bottomColor = customBottom,
        )
        assertEquals(customBottom, withCustom.bottomColor)
        assertEquals(true, withCustom.dark)
    }

    @Test
    fun buildBloomSpecsPreservesExactPositionsAlphasAndSpanCapping() {
        val wideGeom = BackdropGeometry(
            belowPlayer = false,
            statusTopPx = 0f,
            viewportWidthPx = 1280f,
            viewportHeightPx = 800f,
            bloomSpanPx = 600f,
        )
        val darkBlooms = buildBloomSpecs(BackdropRenderSpec(paletteA(), wideGeom))
        assertEquals(3, darkBlooms.size)
        assertEquals(0.24f, darkBlooms[0].alpha, 1e-5f)
        assertEquals(0.20f, darkBlooms[1].alpha, 1e-5f)
        assertEquals(0.10f, darkBlooms[2].alpha, 1e-5f)
        assertEquals(Offset(128f, 32f), darkBlooms[0].center)
        assertEquals(600f * 0.95f, darkBlooms[0].radius, 1e-3f)
        assertEquals(600f * 0.80f, darkBlooms[1].radius, 1e-3f)
        assertEquals(600f * 0.65f, darkBlooms[2].radius, 1e-3f)

        val lightBlooms = buildBloomSpecs(BackdropRenderSpec(paletteC(), wideGeom))
        assertEquals(0.20f, lightBlooms[0].alpha, 1e-5f)
        assertEquals(0.14f, lightBlooms[1].alpha, 1e-5f)
        assertEquals(0.07f, lightBlooms[2].alpha, 1e-5f)
    }

    @Test
    fun expressivePageBackgroundSubscribesDrawPhaseToSnapshotStates() {
        var root = File(System.getProperty("user.dir") ?: ".")
        if (root.name == "app") root = root.parentFile ?: root
        val bg = File(root, "app/src/main/java/com/podspaw/ui/components/ExpressivePageBackground.kt").readText()
        assertTrue("settledPalette must use mutableStateOf", bg.contains("val settledPalette = remember { mutableStateOf(targetPalette) }"))
        assertTrue("drawBehind must unconditionally read crossfadeProgress.value", bg.contains("val animProgress = crossfadeProgress.value"))
    }

    @Test
    fun modeTintedBackdropShiftsWashPerModeAndPreservesBaseWhenDisabledOrDisconnected() {
        val scheme = darkColorScheme(
            primary = Color(0xFF5B6BC0),
            tertiary = Color(0xFF39A0A8),
            surfaceContainer = Color(0xFF1A1C29),
            surfaceContainerLow = Color(0xFF151620),
            surface = Color(0xFF12131C),
            outline = Color(0xFF8E92AA),
            outlineVariant = Color(0xFF30344A),
        )
        val base = PageBackdrop(
            base = scheme.primary,
            accent = scheme.tertiary,
            surfaceContainer = scheme.surfaceContainer,
            surface = scheme.surface,
            dark = true,
        )

        // Disabled or disconnected returns exact baseBackdrop instance
        assertSame(base, modeTintedBackdrop(base, ListeningMode.ANC, connected = true, ancAuraTint = false, scheme = scheme))
        assertSame(base, modeTintedBackdrop(base, ListeningMode.TRANSPARENCY, connected = false, ancAuraTint = true, scheme = scheme))

        val off = modeTintedBackdrop(base, ListeningMode.OFF, connected = true, ancAuraTint = true, scheme = scheme)
        val trans = modeTintedBackdrop(base, ListeningMode.TRANSPARENCY, connected = true, ancAuraTint = true, scheme = scheme)
        val adapt = modeTintedBackdrop(base, ListeningMode.ADAPTIVE, connected = true, ancAuraTint = true, scheme = scheme)
        val anc = modeTintedBackdrop(base, ListeningMode.ANC, connected = true, ancAuraTint = true, scheme = scheme)

        val unique = setOf(off, trans, adapt, anc)
        assertEquals("Each listening mode should produce a distinct tinted backdrop", 4, unique.size)

        // Stage colors also differentiate all 4 modes when connected & tinted
        val stageColors = ListeningMode.entries.map {
            modeStageColors(it, connected = true, ancAuraTint = true, scheme = scheme, dark = true).first
        }.toSet()
        assertEquals(4, stageColors.size)
    }
}
