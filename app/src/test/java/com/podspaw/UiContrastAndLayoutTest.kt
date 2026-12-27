package com.podspaw

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.podspaw.feature.dashboard.ADAPTIVE_STRENGTH_DEFAULT
import com.podspaw.feature.dashboard.listeningModeButtonWeight
import com.podspaw.feature.dashboard.snapAdaptiveStrength
import com.podspaw.feature.dashboard.verticalModeButtonShapes
import com.podspaw.feature.dashboard.verticalModeColumnWidth
import com.podspaw.protocol.ListeningMode
import com.podspaw.ui.shell.navButtonHorizontalPadding
import com.podspaw.ui.theme.ExpressiveColorSchemeFactory
import com.podspaw.ui.theme.PageBackdrop
import com.podspaw.ui.theme.cardContainerColor
import com.podspaw.ui.theme.modeActivePillColors
import com.podspaw.ui.theme.modeStageColors
import com.podspaw.ui.theme.modeTintedBackdrop
import com.podspaw.ui.theme.nestedControlContainerColor
import com.podspaw.ui.theme.subPageBackgroundColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class UiContrastAndLayoutTest {

    private fun contrastRatio(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        val lighter = max(la, lb)
        val darker = min(la, lb)
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    @Test
    fun modeActivePillAndStageMaintainStrongContrastAcrossModesAndThemes() {
        val seed = 0xFF5B6BC0.toInt()
        val accent = 0xFF39A0A8.toInt()
        for (dark in listOf(false, true)) {
            val expressive = ExpressiveColorSchemeFactory.fromSeeds(seed, accent, isDark = dark)
            val system = ExpressiveColorSchemeFactory.fromSeedSystem(seed, isDark = dark)
            for (scheme in listOf(expressive, system)) {
                val base = PageBackdrop(
                    base = scheme.primary,
                    accent = scheme.tertiary,
                    surfaceContainer = scheme.surfaceContainer,
                    surface = scheme.surface,
                    dark = dark,
                )
                for (aura in listOf(true, false)) {
                    for (mode in ListeningMode.entries) {
                        val backdrop = modeTintedBackdrop(base, mode, connected = true, ancAuraTint = aura, scheme = scheme)
                        val washTop = lerp(backdrop.surfaceContainer, backdrop.accent, 0.18f)
                        val midBackdrop = lerp(washTop, backdrop.surface, 0.5f)

                        val (pillBg, pillFg) = modeActivePillColors(mode, connected = true, ancAuraTint = aura, scheme = scheme, dark = dark)
                        val pillTextContrast = contrastRatio(pillBg, pillFg)
                        assertTrue(
                            "Pill text contrast too low ($pillTextContrast) for mode=$mode dark=$dark aura=$aura",
                            pillTextContrast >= 4.5f,
                        )
                        val pillVsBackdrop = contrastRatio(pillBg, midBackdrop)
                        assertTrue(
                            "Pill vs backdrop contrast too low ($pillVsBackdrop) for mode=$mode dark=$dark aura=$aura",
                            pillVsBackdrop >= 3.0f,
                        )

                        val (stageBg, stageFg) = modeStageColors(mode, connected = true, ancAuraTint = aura, scheme = scheme, dark = dark)
                        val stageTextContrast = contrastRatio(stageBg, stageFg)
                        assertTrue(
                            "Stage text contrast too low ($stageTextContrast) for mode=$mode dark=$dark aura=$aura",
                            stageTextContrast >= 4.5f,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun expressiveAndSystemCustomSeedSchemesAreDistinctAndSurfaceStepsAreClear() {
        val seed = 0xFF5B6BC0.toInt()
        val accent = 0xFF39A0A8.toInt()
        for (dark in listOf(false, true)) {
            val expressive = ExpressiveColorSchemeFactory.fromSeeds(seed, accent, isDark = dark)
            val system = ExpressiveColorSchemeFactory.fromSeedSystem(seed, isDark = dark)
            assertNotEquals("Expressive and System schemes should differ for dark=$dark", expressive.primary, system.primary)

            for (scheme in listOf(expressive, system)) {
                assertNotEquals(
                    "Card container should differ from subPageBackground for dark=$dark",
                    scheme.cardContainerColor(dark),
                    scheme.subPageBackgroundColor(dark),
                )
                assertNotEquals(
                    "Nested control container should differ from card container for dark=$dark",
                    scheme.nestedControlContainerColor(dark),
                    scheme.cardContainerColor(dark),
                )
            }
        }
    }

    @Test
    fun listeningModeButtonWeightBalancesChineseAndExpandsLongEnglishLabels() {
        assertEquals(1f, listeningModeButtonWeight("关闭"), 1e-4f)
        assertEquals(1f, listeningModeButtonWeight("通透"), 1e-4f)
        assertEquals(1f, listeningModeButtonWeight("自适应"), 1e-4f)
        assertEquals(1f, listeningModeButtonWeight("降噪"), 1e-4f)

        val enOff = listeningModeButtonWeight("Off")
        val enAnc = listeningModeButtonWeight("ANC")
        val enAdaptive = listeningModeButtonWeight("Adaptive")
        val enTransparency = listeningModeButtonWeight("Transparency")
        assertEquals(1f, enOff, 1e-4f)
        assertEquals(1f, enAnc, 1e-4f)
        assertTrue("Adaptive should widen slightly over Off", enAdaptive > enOff)
        assertTrue("Transparency should widen cleanly over Adaptive", enTransparency > enAdaptive)
        assertTrue("Transparency weight should stay bounded", enTransparency <= 1.50f)
    }

    @Test
    fun verticalModeButtonShapesProduceContinuousStackAndPillCheckedState() {
        val single = verticalModeButtonShapes(0, 1)
        assertEquals(CircleShape, single.checkedShape)
        assertNotEquals(single.shape, single.pressedShape)

        val four = (0 until 4).map { verticalModeButtonShapes(it, 4) }
        four.forEach { shapes ->
            assertEquals("Checked vertical mode button should morph to pill", CircleShape, shapes.checkedShape)
        }
        assertNotEquals("Top and bottom vertical buttons should have distinct outer corners", four[0].shape, four[3].shape)
        assertEquals("Middle vertical buttons should share uniform inner corners", four[1].shape, four[2].shape)
        assertNotEquals("Top button should differ from middle buttons", four[0].shape, four[1].shape)
    }

    @Test
    fun verticalModeColumnWidthStaysSleekForCjkAndExpandsForLongEnglish() {
        val cjkStandard = verticalModeColumnWidth(maxLabelLength = 3, compact = false)
        val enStandard = verticalModeColumnWidth(maxLabelLength = 12, compact = false)
        val cjkCompact = verticalModeColumnWidth(maxLabelLength = 3, compact = true)
        assertTrue("CJK mode column should be narrower than English column", cjkStandard < enStandard)
        assertTrue("Compact mode column should stay narrower than standard", cjkCompact < cjkStandard)
        assertTrue("CJK mode column should stay sleek (<= 110dp)", cjkStandard.value <= 110f)
    }

    @Test
    fun adaptiveStrengthSnapsToFiftyWithinCenterDetent() {
        listOf(47.5f, 48.2f, 49.9f, 50f, 50.4f, 52.5f).forEach { raw ->
            assertEquals(
                "Expected $raw to snap to $ADAPTIVE_STRENGTH_DEFAULT",
                ADAPTIVE_STRENGTH_DEFAULT,
                snapAdaptiveStrength(raw),
            )
        }
        assertEquals(47, snapAdaptiveStrength(47.4f))
        assertEquals(53, snapAdaptiveStrength(52.6f))
        assertEquals(0, snapAdaptiveStrength(-5f))
        assertEquals(0, snapAdaptiveStrength(0f))
        assertEquals(0, snapAdaptiveStrength(0.4f))
        assertEquals(100, snapAdaptiveStrength(99.6f))
        assertEquals(100, snapAdaptiveStrength(105f))
    }

    @Test
    fun navButtonHorizontalPaddingBalancesSelectedPillOptically() {
        val (unselectedStart, unselectedEnd) = navButtonHorizontalPadding(selected = false)
        val (selectedStart, selectedEnd) = navButtonHorizontalPadding(selected = true)

        assertEquals(unselectedStart, unselectedEnd)
        assertTrue("Selected start padding should be tighter than end padding", selectedStart < selectedEnd)
        assertEquals(unselectedStart + unselectedEnd, selectedStart + selectedEnd)
    }
}
