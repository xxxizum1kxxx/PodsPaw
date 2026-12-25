package com.podspaw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Yoin / PiliPaw mechanized architectural, motion, typography, copy, and test-hygiene guardrails.
 */
class PawGuardrailTest {

    private fun projectRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: ".")
        if (dir.name == "app") dir = dir.parentFile ?: return dir
        return dir
    }

    private fun stringEntries(xmlFile: File): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xmlFile)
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
    fun stringResourcesHaveFullEnZhParity() {
        val root = projectRoot()
        val en = stringEntries(File(root, "app/src/main/res/values/strings.xml"))
        val zh = stringEntries(File(root, "app/src/main/res/values-zh-rCN/strings.xml"))
        assertTrue("English strings must not be empty", en.isNotEmpty())
        assertEquals("Missing zh-rCN keys: ${en.keys - zh.keys}; extra: ${zh.keys - en.keys}", en.keys, zh.keys)
    }

    @Test
    fun stringResourcesAvoidMetadataSeparators() {
        val root = projectRoot()
        val bad = listOf("·", "•", "|")
        val violations = mutableListOf<String>()
        for (rel in listOf("app/src/main/res/values/strings.xml", "app/src/main/res/values-zh-rCN/strings.xml")) {
            for ((k, v) in stringEntries(File(root, rel))) {
                bad.forEach { sep ->
                    if (v.contains(sep)) violations += "$rel:$k contains forbidden separator '$sep'"
                }
            }
        }
        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }

    @Test
    fun zeroHorizontalDividerOrMaterialIcons() {
        val srcRoot = File(projectRoot(), "app/src/main/java/com/podspaw")
        val violations = mutableListOf<String>()
        srcRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            if (text.contains("HorizontalDivider(")) violations += "${file.name}: HorizontalDivider forbidden"
            if (text.contains("androidx.compose.material.icons")) violations += "${file.name}: material-icons forbidden"
        }
        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }

    @Test
    fun featureScreensUseModalBottomSheetAndSpringsOnly() {
        val featureRoot = File(projectRoot(), "app/src/main/java/com/podspaw/feature")
        val violations = mutableListOf<String>()
        featureRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            if (text.contains("AlertDialog(")) violations += "${file.name}: AlertDialog forbidden; use ModalBottomSheet"
            if (text.contains("tween(")) violations += "${file.name}: raw tween() forbidden; use YoinMotion springs"
            if (text.contains("TextStyle(")) violations += "${file.name}: bare TextStyle() forbidden; use MaterialTheme.typography"
            if (text.contains("letterSpacing =")) violations += "${file.name}: manual letterSpacing forbidden"
        }
        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }

    @Test
    fun testsAvoidIgnoreAndThreadSleep() {
        val testRoot = File(projectRoot(), "app/src/test/java/com/podspaw")
        testRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name != "PawGuardrailTest.kt" }
            .forEach { file ->
                val text = file.readText()
                assertTrue("${file.name} uses @Ignore", !text.contains("@Ignore"))
                assertTrue("${file.name} uses Thread.sleep", !text.contains("Thread.sleep("))
            }
    }
}
