package com.podspaw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Yoin / PiliPaw mechanized architectural, motion, typography, copy, dead-code, and test-hygiene guardrails.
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
    fun zeroHollowUiCallbacksOrTodos() {
        val srcRoot = File(projectRoot(), "app/src/main/java/com/podspaw")
        val roots = listOf(File(srcRoot, "ui"), File(srcRoot, "feature"))
        val hollowRegex = Regex("""(onClick|onCheckedChange|onValueChange|onDismissRequest)\s*=\s*\{\s*\}""")
        val todoRegex = Regex("""\bTODO\s*\(|/\*\s*TODO\b|//\s*TODO\b""")
        val violations = mutableListOf<String>()
        roots.forEach { dir ->
            dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
                file.readLines().forEachIndexed { idx, line ->
                    val trimmed = line.trim()
                    if (hollowRegex.containsMatchIn(line)) {
                        violations += "${file.relativeTo(srcRoot)}:${idx + 1}: hollow no-op UI callback: $trimmed"
                    }
                    if (todoRegex.containsMatchIn(line)) {
                        violations += "${file.relativeTo(srcRoot)}:${idx + 1}: unresolved TODO marker: $trimmed"
                    }
                }
            }
        }
        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }

    @Test
    fun zeroUnreferencedFilesInUiAndFeature() {
        val srcRoot = File(projectRoot(), "app/src/main/java/com/podspaw")
        val allKt = srcRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        val blockComment = Regex("""/\*[\s\S]*?\*/""")
        val lineComment = Regex("""//.*$""", RegexOption.MULTILINE)
        val allCode = allKt.associateWith { file ->
            file.readText().replace(blockComment, "").replace(lineComment, "")
        }
        val topLevelDecl = Regex(
            """^(?:@[A-Za-z0-9_().\s]+\n)?(?:public\s+|internal\s+)?(?:abstract\s+|open\s+|data\s+|sealed\s+|enum\s+|inline\s+|value\s+)?(?:class|object|interface|fun|val)\s+(?:[A-Za-z0-9_<>?,.\s]+\.)?([A-Za-z_][A-Za-z0-9_]*)""",
            RegexOption.MULTILINE,
        )
        val symToFiles = HashMap<String, MutableSet<File>>()
        for ((file, code) in allCode) {
            topLevelDecl.findAll(code).forEach { m ->
                val sym = m.groupValues[1]
                if (sym.length >= 3) symToFiles.getOrPut(sym) { mutableSetOf() }.add(file)
            }
        }
        val adj = HashMap<File, MutableSet<File>>()
        for ((file, code) in allCode) {
            val neighbors = adj.getOrPut(file) { mutableSetOf() }
            for ((sym, defs) in symToFiles) {
                if (defs.size == 1 && defs.first() == file) continue
                if (Regex("""\b${Regex.escape(sym)}\b""").containsMatchIn(code)) {
                    defs.filter { it != file }.forEach { neighbors.add(it) }
                }
            }
        }
        val entryNames = setOf(
            "MainActivity.kt",
            "PodsPawApplication.kt",
            "QuickSettingsSheetActivity.kt",
            "PodsService.kt",
            "PodsWidgets.kt",
            "BootReceiver.kt",
            "PodsQuickSettingsService.kt",
        )
        val visited = allKt.filter { it.name in entryNames }.toMutableSet()
        val queue = ArrayDeque(visited)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            for (nxt in adj[cur].orEmpty()) {
                if (visited.add(nxt)) queue.addLast(nxt)
            }
        }
        val dead = allKt
            .filter { file ->
                val rel = file.relativeTo(srcRoot).path
                (rel.startsWith("ui/") || rel.startsWith("feature/")) &&
                    !file.name.endsWith("Previews.kt") &&
                    file !in visited
            }
            .map { it.relativeTo(srcRoot).path }
            .sorted()
        assertTrue("Unreferenced UI/feature files:\n${dead.joinToString("\n")}", dead.isEmpty())
    }

    @Test
    fun breathingModeStageMemoizesShapesAndDefersAnimatedReads() {
        val stageFile = File(projectRoot(), "app/src/main/java/com/podspaw/ui/components/BreathingModeStage.kt")
        val blockComment = Regex("""/\*[\s\S]*?\*/""")
        val lineComment = Regex("""//.*$""", RegexOption.MULTILINE)
        val code = stageFile.readText().replace(blockComment, "").replace(lineComment, "")
        val violations = mutableListOf<String>()

        if (code.contains("MaterialShapes.Circle.toShape(")) {
            violations += "BreathingModeStage.kt must not call MaterialShapes.Circle.toShape()"
        }
        if (Regex("""\.toShape\s*\(""").containsMatchIn(code)) {
            violations += "BreathingModeStage.kt must draw memoized Morph paths instead of un-memoized toShape()"
        }
        val delegatedAnimRegex = Regex("""\bby\s+animate(?:Color|Float|Dp)AsState\s*\(""")
        if (delegatedAnimRegex.containsMatchIn(code)) {
            violations += "BreathingModeStage.kt must hold State references instead of delegating animated states in composition"
        }
        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }

    @Test
    fun zeroDoubleStatusBarSeamInset() {
        val srcRoot = File(projectRoot(), "app/src/main/java/com/podspaw")
        val roots = listOf(File(srcRoot, "ui"), File(srcRoot, "feature"))
        val doubleInsetRegex = Regex(
            """\.statusBarsPadding\s*\(\s*\)(?:[^;{}]*?)\.seamViewport\s*\([^)]*underStatusBar\s*=\s*true""",
            RegexOption.DOT_MATCHES_ALL,
        )
        val violations = mutableListOf<String>()
        roots.forEach { dir ->
            dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
                val text = file.readText()
                if (doubleInsetRegex.containsMatchIn(text)) {
                    violations += "${file.relativeTo(srcRoot)}: combines .statusBarsPadding() with .seamViewport(..., underStatusBar = true)"
                }
            }
        }
        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }

    @Test
    fun scrollableScreensPinHeadersOutsideLazyColumn() {
        val srcRoot = File(projectRoot(), "app/src/main/java/com/podspaw")
        val files = listOf(
            "feature/dashboard/DashboardScreen.kt",
            "feature/eq/AutoEqScreen.kt",
            "feature/settings/SettingsScreen.kt",
            "feature/controls/ControlsScreen.kt",
            "feature/controls/ControlsSubScreens.kt",
            "feature/settings/SettingsSubScreens.kt",
            "feature/settings/AdvancedDiagnosticsScreen.kt",
        )
        val scrollingHeaderRegex = Regex(
            """item\s*\(\s*key\s*=\s*"header"\s*\)|item\s*\{\s*(?:CalmSubPageHeader|AutoEqHeader|SettingsHeader|CalmHomeHeader)\s*\(""",
        )
        val verticalScrollHeaderRegex = Regex(
            """\.verticalScroll\s*\([^)]*\)[^{]*\{[^}]*\b(?:CalmSubPageHeader|AutoEqHeader|SettingsHeader|CalmHomeHeader)\s*\(""",
            RegexOption.DOT_MATCHES_ALL,
        )
        val violations = mutableListOf<String>()
        files.forEach { rel ->
            val file = File(srcRoot, rel)
            val text = file.readText()
            if (scrollingHeaderRegex.containsMatchIn(text)) {
                violations += "$rel: places top page header inside a scrolling LazyColumn item"
            }
            if (verticalScrollHeaderRegex.containsMatchIn(text)) {
                violations += "$rel: places top page header inside a verticalScroll container"
            }
        }
        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }

    @Test
    fun zeroXposedReferencesInMainSources() {
        val root = projectRoot()
        val mainDir = File(root, "app/src/main")
        assertTrue(
            "app/src/main/resources/META-INF/xposed must not exist",
            !File(mainDir, "resources/META-INF/xposed").exists(),
        )
        val forbidden = listOf("io.github.libxposed", "l2c_fcr_hook")
        val exts = setOf("kt", "xml", "cpp", "h", "txt")
        val violations = mutableListOf<String>()
        mainDir.walkTopDown()
            .filter { it.isFile && it.extension in exts }
            .forEach { file ->
                val text = file.readText()
                for (token in forbidden) {
                    if (text.contains(token)) {
                        violations += "${file.relativeTo(root)}: contains forbidden Xposed reference '$token'"
                    }
                }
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
