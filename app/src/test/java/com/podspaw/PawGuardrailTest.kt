package com.podspaw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Automated Yoin / PiliPaw design & hygiene guardrails.
 */
class PawGuardrailTest {

    private fun projectRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: ".")
        if (dir.name == "app") dir = dir.parentFile
        return dir
    }

    private fun stringKeys(xmlFile: File): Set<String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xmlFile)
        val nodes = doc.getElementsByTagName("string")
        val keys = mutableSetOf<String>()
        for (i in 0 until nodes.length) {
            val name = nodes.item(i).attributes.getNamedItem("name")?.nodeValue
            if (name != null) keys += name
        }
        return keys
    }

    @Test
    fun stringResourcesHaveFullEnZhParity() {
        val root = projectRoot()
        val en = stringKeys(File(root, "app/src/main/res/values/strings.xml"))
        val zh = stringKeys(File(root, "app/src/main/res/values-zh-rCN/strings.xml"))
        assertTrue("English strings must not be empty", en.isNotEmpty())
        assertEquals("Missing zh-rCN keys: ${en - zh}; extra zh-rCN keys: ${zh - en}", en, zh)
    }

    @Test
    fun zeroHorizontalDividerOrMaterialIcons() {
        val srcRoot = File(projectRoot(), "app/src/main/java/com/podspaw")
        val ktFiles = srcRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(ktFiles.isNotEmpty())

        val violations = mutableListOf<String>()
        for (file in ktFiles) {
            val text = file.readText()
            if (text.contains("HorizontalDivider(")) {
                violations += "${file.name}: HorizontalDivider forbidden by Yoin design language"
            }
            if (text.contains("androidx.compose.material.icons")) {
                violations += "${file.name}: material-icons forbidden; use YoinSymbols"
            }
        }
        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }

    @Test
    fun testsAvoidIgnoreAndThreadSleep() {
        val testRoot = File(projectRoot(), "app/src/test/java/com/podspaw")
        val ktFiles = testRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name != "PawGuardrailTest.kt" }
            .toList()
        for (file in ktFiles) {
            val text = file.readText()
            assertTrue("${file.name} uses @Ignore", !text.contains("@Ignore"))
            assertTrue("${file.name} uses Thread.sleep", !text.contains("Thread.sleep("))
        }
    }
}
