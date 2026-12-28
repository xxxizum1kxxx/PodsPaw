package com.podspaw

import com.podspaw.protocol.BatteryComponent
import com.podspaw.protocol.BatteryReading
import com.podspaw.protocol.BatteryStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Verifies Quick Settings sheet, Quick Settings tile, PodsService mode handling,
 * and Light/Dark Material You widget resources.
 */
class QuickSettingsAndWidgetsTest {

    private fun projectRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: ".")
        if (dir.name == "app") dir = dir.parentFile ?: return dir
        return dir
    }

    private fun colorEntries(xmlFile: File): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xmlFile)
        val nodes = doc.getElementsByTagName("color")
        val map = LinkedHashMap<String, String>()
        for (i in 0 until nodes.length) {
            val item = nodes.item(i)
            val name = item.attributes.getNamedItem("name")?.nodeValue ?: continue
            map[name] = item.textContent.orEmpty().trim()
        }
        return map
    }

    @Test
    fun widgetColorsHaveLightAndNightParityWithSystemTokens() {
        val root = projectRoot()
        val light = colorEntries(File(root, "app/src/main/res/values/colors.xml"))
        val night = colorEntries(File(root, "app/src/main/res/values-night/colors.xml"))

        assertTrue("Light widget colors must not be empty", light.isNotEmpty())
        assertEquals("values/colors.xml and values-night/colors.xml keys must match", light.keys, night.keys)

        val requiredTokens = setOf(
            "widget_surface",
            "widget_text_primary",
            "widget_text_secondary",
            "widget_text_muted",
            "widget_accent_text",
            "widget_pill_inactive_bg",
            "widget_pill_inactive_text",
            "widget_pill_active_bg",
            "widget_pill_active_text",
        )
        assertTrue("Missing required widget color tokens", light.keys.containsAll(requiredTokens))

        for ((k, v) in light) {
            assertTrue("Light token $k should reference Material You system token, got $v", v.startsWith("@android:color/system_"))
        }
        for ((k, v) in night) {
            assertTrue("Night token $k should reference Material You system token, got $v", v.startsWith("@android:color/system_"))
        }

        assertNotEquals("Surface color must adapt between Light and Dark Mode", light["widget_surface"], night["widget_surface"])
        assertNotEquals("Primary text color must adapt between Light and Dark Mode", light["widget_text_primary"], night["widget_text_primary"])
        assertNotEquals("Inactive pill color must adapt between Light and Dark Mode", light["widget_pill_inactive_bg"], night["widget_pill_inactive_bg"])
    }

    @Test
    fun widgetLayoutsAndDrawablesAvoidHardcodedSystemColors() {
        val root = projectRoot()
        val files = listOf(
            "app/src/main/res/drawable/widget_surface_bg.xml",
            "app/src/main/res/drawable/widget_pill_bg.xml",
            "app/src/main/res/drawable/widget_pill_active_bg.xml",
            "app/src/main/res/layout/widget_battery.xml",
            "app/src/main/res/layout/widget_noise_control.xml",
        )
        for (rel in files) {
            val content = File(root, rel).readText()
            assertFalse(
                "$rel must use semantic @color/* resources instead of hardcoded @android:color/system_*",
                content.contains("@android:color/system_"),
            )
            assertTrue("$rel must reference semantic @color/widget_* resources", content.contains("@color/widget_"))
        }
    }

    @Test
    fun batteryWidgetLayoutIncludesLocalizedLabelsAndChargingViews() {
        val xml = File(projectRoot(), "app/src/main/res/layout/widget_battery.xml").readText()
        assertTrue(xml.contains("@string/battery_left"))
        assertTrue(xml.contains("@string/battery_right"))
        assertTrue(xml.contains("@string/battery_case"))
        assertTrue(xml.contains("widget_left_charging"))
        assertTrue(xml.contains("widget_right_charging"))
        assertTrue(xml.contains("widget_case_charging"))
    }

    @Test
    fun aHeadsetWidgetCanHideEveryElementOfBothUnusedSlots() {
        val layout = File(projectRoot(), "app/src/main/res/layout/widget_battery.xml")
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(layout)
        val groups = doc.getElementsByTagName("LinearLayout")
        for (slot in listOf("case", "right")) {
            val group = (0 until groups.length).map { groups.item(it) as org.w3c.dom.Element }
                .single { it.getAttribute("android:id") == "@+id/widget_${slot}_slot" }
            val views = group.getElementsByTagName("*")
            val ids = (0 until views.length).map { (views.item(it) as org.w3c.dom.Element).getAttribute("android:id") }
            for (field in listOf("label", "pct", "charging", "bar")) assertTrue("@+id/widget_${slot}_$field" in ids)
            assertFalse(ids.any { "widget_left" in it })
        }
    }

    @Test
    fun chargingMarkersCannotReduceTheWidthOfBatteryPercentages() {
        val layout = File(projectRoot(), "app/src/main/res/layout/widget_battery.xml")
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(layout).getElementsByTagName("TextView")
        val views = (0 until nodes.length).map { nodes.item(it) as org.w3c.dom.Element }
            .associateBy { it.getAttribute("android:id") }
        for (slot in listOf("left", "right", "case")) {
            val pct = views.getValue("@+id/widget_${slot}_pct")
            val marker = views.getValue("@+id/widget_${slot}_charging")
            assertEquals("match_parent", pct.getAttribute("android:layout_width"))
            assertNotEquals(marker.parentNode, pct.parentNode)
            assertEquals(views.getValue("@+id/widget_${slot}_label").parentNode, marker.parentNode)
        }
    }

    @Test
    fun batteryReadingChargingFlagsMatchWidgetVisibilityLogic() {
        val charging = BatteryReading(BatteryComponent.LEFT, 75, BatteryStatus.CHARGING)
        val optimized = BatteryReading(BatteryComponent.CASE, 80, BatteryStatus.OPTIMIZED_CHARGING)
        val discharging = BatteryReading(BatteryComponent.RIGHT, 60, BatteryStatus.NOT_CHARGING)
        val disconnected = BatteryReading(BatteryComponent.LEFT, 0, BatteryStatus.DISCONNECTED)

        assertTrue(charging.isAvailable && charging.isCharging)
        assertTrue(optimized.isAvailable && optimized.isCharging)
        assertFalse(discharging.isCharging)
        assertFalse(disconnected.isAvailable)
    }

    @Test
    fun noiseWidgetDispatchesForegroundServiceIntentsAndOpensSheet() {
        val src = File(projectRoot(), "app/src/main/java/com/podspaw/feature/widgets/PodsWidgets.kt").readText()
        assertTrue("NoiseControlWidget must use PendingIntent.getForegroundService", src.contains("PendingIntent.getForegroundService"))
        assertFalse("NoiseControlWidget must not use PendingIntent.getBroadcast for mode taps", src.contains("PendingIntent.getBroadcast"))
        assertTrue("NoiseControlWidget header must launch QuickSettingsSheetActivity", src.contains("QuickSettingsSheetActivity::class.java"))
        assertTrue("PendingIntents must set FLAG_IMMUTABLE", src.contains("PendingIntent.FLAG_IMMUTABLE"))
    }

    @Test
    fun quickSettingsTileRemainsInteractiveAndWakesServiceWhenDisconnected() {
        val src = File(projectRoot(), "app/src/main/java/com/podspaw/service/PodsQuickSettingsService.kt").readText()
        assertFalse("Tile must not use Tile.STATE_UNAVAILABLE when disconnected", src.contains("Tile.STATE_UNAVAILABLE"))
        assertTrue("Tile must use Tile.STATE_INACTIVE when disconnected", src.contains("Tile.STATE_INACTIVE"))
        assertTrue("Tile must wake PodsService when disconnected", src.contains("PodsService.startIfNeeded(this)"))
        assertTrue("Tile opens the quick sheet", src.contains("launchQuickSettingsSheet()"))
        assertFalse("Opening the sheet must not claim a manual connection", src.contains("requestReconnect"))
        assertTrue("Tile must guard API 34+ startActivityAndCollapse(PendingIntent)", src.contains("Build.VERSION_CODES.UPSIDE_DOWN_CAKE"))
    }

    @Test
    fun onlyConnectionButtonsMayBypassAutomaticAudioGating() {
        val root = File(projectRoot(), "app/src/main/java/com/podspaw")
        val call = "PodsService.requestReconnect("
        val callers = root.walkTopDown().filter { it.extension == "kt" }
            .flatMap { file -> file.readLines().filter { call in it }.map { file.name } }
            .toList().sorted()
        assertEquals(listOf("DashboardScreen.kt", "QuickSettingsSheetActivity.kt"), callers)
        val home = File(root, "feature/dashboard/DashboardScreen.kt").readText()
        assertTrue(home.contains("PodsService.startIfNeeded(context)"))
        assertFalse(home.substringBefore("R.string.action_reconnect").contains(call))
        val onboarding = File(root, "feature/onboarding/OnboardingScreen.kt").readText()
        assertTrue(onboarding.contains("PodsService.startIfNeeded(context)"))
    }

    @Test
    fun quickSettingsSheetHasNavBarPaddingAndDisconnectedState() {
        val src = File(projectRoot(), "app/src/main/java/com/podspaw/QuickSettingsSheetActivity.kt").readText()
        assertTrue("Sheet must apply navigationBarsPadding()", src.contains("navigationBarsPadding()"))
        assertTrue("Sheet must render a disconnected state when !state.isConnected", src.contains("!state.isConnected"))
        assertTrue("Sheet disconnected state must be able to open MainActivity", src.contains("MainActivity::class.java"))
        assertTrue("Sheet disconnected state must be able to wake PodsService", src.contains("PodsService.requestReconnect"))
    }

    @Test
    fun podsServiceHandlesActionSetModeInOnStartCommand() {
        val src = File(projectRoot(), "app/src/main/java/com/podspaw/service/PodsService.kt").readText()
        val onStartIdx = src.indexOf("override fun onStartCommand")
        assertTrue("PodsService must override onStartCommand", onStartIdx >= 0)
        val onStartBody = src.substring(onStartIdx, minOf(src.length, onStartIdx + 500))
        assertTrue("onStartCommand must handle ACTION_SET_MODE", onStartBody.contains("ACTION_SET_MODE"))
        assertTrue("onStartCommand must promote to foreground before handling mode command", onStartBody.contains("promoteToForegroundIfNeeded"))
    }
}
