package com.podspaw

import com.podspaw.feature.controls.controlsVisibilityFor
import com.podspaw.feature.dashboard.supportedListeningModes
import com.podspaw.feature.dashboard.supportedSmartAudioCapabilities
import com.podspaw.feature.dashboard.supportsAdaptiveStrengthSlider
import com.podspaw.protocol.AirPodsModels
import com.podspaw.protocol.Capability
import com.podspaw.protocol.ListeningMode
import com.podspaw.ui.components.sideRailFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class CapabilityGatingTest {

    private fun projectRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: ".")
        if (dir.name == "app") dir = dir.parentFile ?: return dir
        return dir
    }

    private fun stringEntries(relPath: String): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(projectRoot(), relPath))
        val nodes = doc.getElementsByTagName("string")
        val map = LinkedHashMap<String, String>()
        for (i in 0 until nodes.length) {
            val item = nodes.item(i)
            val name = item.attributes.getNamedItem("name")?.nodeValue ?: continue
            map[name] = item.textContent.orEmpty()
        }
        return map
    }

    @Test
    fun airPods1And2HideListeningModesAndSmartAudio() {
        for (model in listOf(AirPodsModels.AirPods1, AirPodsModels.AirPods2)) {
            assertTrue(
                supportedListeningModes(model.capabilities, allowOff = true, currentMode = ListeningMode.ANC).isEmpty(),
            )
            assertFalse(supportsAdaptiveStrengthSlider(model.capabilities, ListeningMode.ADAPTIVE))
            assertTrue(supportedSmartAudioCapabilities(model.capabilities).isEmpty())
        }
    }

    @Test
    fun airPodsPro1HidesAdaptiveAndSmartAudio() {
        val caps = AirPodsModels.AirPodsPro1.capabilities
        assertEquals(
            listOf(ListeningMode.OFF, ListeningMode.TRANSPARENCY, ListeningMode.ANC),
            supportedListeningModes(caps, allowOff = true, currentMode = ListeningMode.ANC),
        )
        assertFalse(supportsAdaptiveStrengthSlider(caps, ListeningMode.ADAPTIVE))
        assertTrue(supportedSmartAudioCapabilities(caps).isEmpty())
    }

    @Test
    fun airPods4AncExcludesLoudSoundReduction() {
        val caps = AirPodsModels.AirPods4ANC.capabilities
        assertEquals(
            listOf(ListeningMode.OFF, ListeningMode.TRANSPARENCY, ListeningMode.ADAPTIVE, ListeningMode.ANC),
            supportedListeningModes(caps, allowOff = true, currentMode = ListeningMode.ADAPTIVE),
        )
        assertTrue(supportsAdaptiveStrengthSlider(caps, ListeningMode.ADAPTIVE))
        assertEquals(
            listOf(Capability.CONVERSATION_AWARENESS, Capability.ADAPTIVE_VOLUME),
            supportedSmartAudioCapabilities(caps),
        )
    }

    @Test
    fun airPodsPro2SupportsAllListeningModesAndSmartAudio() {
        val caps = AirPodsModels.AirPodsPro2USBC.capabilities
        assertEquals(
            listOf(ListeningMode.OFF, ListeningMode.TRANSPARENCY, ListeningMode.ADAPTIVE, ListeningMode.ANC),
            supportedListeningModes(caps, allowOff = true, currentMode = ListeningMode.ANC),
        )
        assertTrue(supportsAdaptiveStrengthSlider(caps, ListeningMode.ADAPTIVE))
        assertFalse(supportsAdaptiveStrengthSlider(caps, ListeningMode.ANC))
        assertEquals(
            listOf(
                Capability.CONVERSATION_AWARENESS,
                Capability.ADAPTIVE_VOLUME,
            ),
            supportedSmartAudioCapabilities(caps),
        )
    }

    @Test
    fun controlsVisibilityMatchesModelCapabilities() {
        val ap1 = controlsVisibilityFor(AirPodsModels.AirPods1)
        assertFalse(ap1.showCycleMask)
        assertFalse(ap1.showCycleAdaptive)
        assertFalse(ap1.showVolumeSwipe)
        assertFalse(ap1.showHeadTrackingAndGestures)
        assertFalse(ap1.showPauseOnSleep)
        assertFalse(ap1.showAncToggles)
        assertFalse(ap1.showCrownReverse)
        assertFalse(ap1.showCameraControl)
        assertFalse(ap1.showPpeProtection)

        val pro1 = controlsVisibilityFor(AirPodsModels.AirPodsPro1)
        assertTrue(pro1.showCycleMask)
        assertFalse(pro1.showCycleAdaptive)
        assertFalse(pro1.showVolumeSwipe)
        assertFalse(pro1.showHeadTrackingAndGestures)
        assertFalse(pro1.showPauseOnSleep)
        assertTrue(pro1.showAncToggles)
        assertFalse(pro1.showCrownReverse)
        assertEquals(Capability.STEM_CONFIG in AirPodsModels.AirPodsPro1.capabilities, pro1.showCameraControl)
        assertFalse(pro1.showPpeProtection)

        val pro2 = controlsVisibilityFor(AirPodsModels.AirPodsPro2USBC)
        assertTrue(pro2.showCycleMask)
        assertTrue(pro2.showCycleAdaptive)
        assertTrue(pro2.showVolumeSwipe)
        assertTrue(pro2.showHeadTrackingAndGestures)
        assertTrue(pro2.showPauseOnSleep)
        assertTrue(pro2.showAncToggles)
        assertFalse(pro2.showCrownReverse)
        assertTrue(pro2.showCameraControl)
        assertFalse(pro2.showPpeProtection)

        val pro3 = controlsVisibilityFor(AirPodsModels.AirPodsPro3)
        assertTrue(pro3.showPpeProtection)

        val max = controlsVisibilityFor(AirPodsModels.AirPodsMax)
        assertTrue(max.showCycleMask)
        assertFalse(max.showCycleAdaptive)
        assertFalse(max.showVolumeSwipe)
        assertFalse(max.showHeadTrackingAndGestures)
        assertFalse(max.showPauseOnSleep)
        assertTrue(max.showAncToggles)
        assertTrue(max.showCrownReverse)
        assertEquals(Capability.STEM_CONFIG in AirPodsModels.AirPodsMax.capabilities, max.showCameraControl)
        assertFalse(max.showPpeProtection)
    }

    @Test
    fun sideRailPredicateHidesToggleOnCompactPhonesAndShowsOnTablets() {
        assertFalse(sideRailFor(widthDp = 412, heightDp = 915))
        assertFalse(sideRailFor(widthDp = 840, heightDp = 390))
        assertTrue(sideRailFor(widthDp = 1280, heightDp = 800))
    }

    @Test
    fun copyConsistencyForTransparencyAndHoldDurationInEnAndZh() {
        val en = stringEntries("app/src/main/res/values/strings.xml")
        val zh = stringEntries("app/src/main/res/values-zh-rCN/strings.xml")

        assertEquals("Transparency", en["mode_transparency_short"])
        assertEquals("通透", zh["mode_transparency_short"])
        assertEquals("Shorter", en["duration_shorter"])
        assertEquals("Shortest", en["duration_shortest"])
        assertEquals("较短", zh["duration_shorter"])
        assertEquals("最短", zh["duration_shortest"])
        assertEquals("Advanced & diagnostics", en["settings_advanced_diagnostics"])
        assertEquals("高级与诊断", zh["settings_advanced_diagnostics"])
    }
}
