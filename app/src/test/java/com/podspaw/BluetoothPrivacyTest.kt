package com.podspaw

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class BluetoothPrivacyTest {
    private val main = File(if (File("src/main").isDirectory) "src/main" else "app/src/main")
    private val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
    private val manifest = parser.parse(main.resolve("AndroidManifest.xml"))

    @Test fun discoveryAndConnectionDoNotRequireAdvertisingThePhone() {
        val permissions = manifest.getElementsByTagName("uses-permission")
        val bluetooth = (0 until permissions.length)
            .map { (permissions.item(it) as Element).getAttribute("android:name") }
            .filter { it.startsWith("android.permission.BLUETOOTH") }
        assertEquals(setOf("android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_CONNECT"),
            bluetooth.toSet())
    }

    @Test fun proximityCredentialsStayLocalWithoutExcludingOrdinarySettings() {
        val application = manifest.getElementsByTagName("application").item(0) as Element
        val resource = application.getAttribute("android:dataExtractionRules")
        assertEquals("@xml/data_extraction_rules", resource)
        val rules = parser.parse(main.resolve("res/xml/data_extraction_rules.xml"))
        for (mode in listOf("cloud-backup", "device-transfer")) {
            val node = rules.getElementsByTagName(mode).item(0) as Element
            val exclude = node.getElementsByTagName("exclude")
            val paths = (0 until exclude.length).map { exclude.item(it) as Element }
                .filter { it.getAttribute("domain") == "sharedpref" }
                .map { it.getAttribute("path") }
            assertEquals(listOf("podspaw_keys.xml"), paths)
            assertEquals(0, node.getElementsByTagName("include").length)
        }
    }
}
