package com.gpo.yoin.ui

import com.gpo.yoin.appAndSharedUiSources
import com.gpo.yoin.rel
import com.gpo.yoin.resolveProjectRoot
import com.gpo.yoin.sharedUiModules
import com.gpo.yoin.sharedUiSourceSets
import com.gpo.yoin.walkKotlinFiles
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.io.path.extension
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.name
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.streams.asSequence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mechanically enforces UI, icon, Predictive Back, adaptive-window, and bilingual copy/glossary
 * invariants that previously lived only as prose in `AGENTS.md`, `.claude/skills/predictive-back`,
 * `docs/adaptive-principles.md`, `docs/handoff/ui-copy-audit-2026-10-08.md`, and `docs/i18n/zh-glossary.md`.
 */
class UiAndCopyGuardrailTest {

    private val allowedArtworkVectorFiles = setOf(
        "app/src/main/java/com/gpo/yoin/ui/settings/ServiceMarks.kt",
        "app/src/main/java/com/gpo/yoin/ui/component/YoinMark.kt",
        "app/src/main/java/com/gpo/yoin/ui/addpanel/AddPanelSymbols.kt",
        "app/src/main/java/com/gpo/yoin/ui/component/doodle/Doodle.kt",
        "app/src/main/java/com/gpo/yoin/ui/landing/LandingMascot.kt",
        "app/src/main/java/com/gpo/yoin/ui/nowplaying/SingControls.kt",
        "wear/src/main/java/com/gpo/yoin/wear/ui/components/ServiceMarks.kt",
    )

    private val allowedPredictiveBackInfraFiles = setOf(
        "app/src/main/java/com/gpo/yoin/ui/detail/DetailPredictiveBackCollapse.kt",
        "app/src/main/java/com/gpo/yoin/ui/navigation/back/AddPanelBackHandlerAndroid.kt",
        "app/src/main/java/com/gpo/yoin/ui/navigation/back/LandingBackHandler.kt",
        "app/src/main/java/com/gpo/yoin/ui/navigation/back/MemoriesBackHandler.kt",
        "app/src/main/java/com/gpo/yoin/ui/navigation/back/MemoryDeckBackHandler.kt",
        "app/src/main/java/com/gpo/yoin/ui/navigation/pane/DetailPaneHost.kt",
        "app/src/main/java/com/gpo/yoin/ui/nowplaying/NowPlayingOverlayHost.kt",
    )

    private val allowedAdaptiveInfraFiles = setOf(
        "app/src/main/java/com/gpo/yoin/ui/experience/WindowAdaptiveRuntime.kt",
        "app/src/main/java/com/gpo/yoin/ui/home/HomeTwoColumnDevice.kt",
    )

    private val allowedStatusBarsFiles = setOf(
        "app/src/main/java/com/gpo/yoin/ui/experience/TopBarInsets.kt",
        "app/src/main/java/com/gpo/yoin/ui/shareelsewhere/ShareElsewhereActivity.kt",
    )

    private val forbiddenTerms = listOf(
        "Nowledge Mem",
        "nmem",
        "手账",
        "内测",
        "公测",
        "国内直连",
        "零追踪",
        "zero tracking",
    )

    private val leakedInternalIdentifiers = listOf(
        "noBackupFilesDir",
        "ai_provider.json",
        "gemini_config",
        "yoin-database",
        "appDataFolder",
        "LiteRT",
        "RoomDatabase",
        "StateFlow",
        "ViewModel",
        "SharedPreferences",
    )

    private val forbiddenCopyBuzzwordsAndImperatives = listOf(
        "一目了然",
        "一站式",
        "全方位",
        "赋能",
        "心智",
        "抓手",
        "点此",
        "点击此处",
        "Tap here",
        "Click here",
        "at a glance",
        "seamlessly",
    )

    /**
     * Copy the owner asked for word for word, so the hand-holding rule above does not apply: the two-column
     * player's About hint (51, YOI-146: 「点击此处以展开关于/笔记」, shown once per open while idle).
     */
    private val ownerWordedStringKeys = setOf("np_shelf_hint")

    private val legacyGlyphSeparatorStringKeys = setOf(
        "detail_scrap_tab_notes",
        "echoes_card_footer",
        "inbox_full_price",
        "inbox_debug_unlimited",
    )

    @Test
    fun should_useYoinSymbolsOnly_when_renderingUiIcons() {
        val root = resolveProjectRoot()
        val wearMain = root.resolve("wear/src/main/java")
        val vectorPattern = Regex("""\b(?:ImageVector\.Builder|addPathNodes|PathParser)\b""")
        val violations = mutableListOf<String>()

        (appAndSharedUiSources(root) + listOf(wearMain)).filter(Files::exists).forEach { dir ->
            walkKotlinFiles(dir).forEach { file ->
                val rel = file.rel(root)
                file.readLines().forEachIndexed { idx, line ->
                    val code = line.substringBefore("//").trim()
                    if (code.startsWith("*") || code.startsWith("/*")) return@forEachIndexed
                    if (code.startsWith("import androidx.compose.material.icons")) {
                        violations += "$rel:${idx + 1}: use com.gpo.yoin.symbols.YoinSymbols instead of material.icons"
                    }
                    if (rel !in allowedArtworkVectorFiles && vectorPattern.containsMatchIn(code)) {
                        violations += "$rel:${idx + 1}: hand-drawn icon vectors are banned in :app — add symbols to ../yoin-symbols"
                    }
                }
            }
        }

        val launcherIcons = Files.list(root.resolve("app/src/main/res/drawable")).use { paths ->
            paths.asSequence()
                .map { it.name }
                .filter { it.startsWith("ic_yoin_") && it.endsWith(".xml") }
                .toSet()
        }
        assertEquals(
            setOf(
                "ic_yoin_launcher_background.xml",
                "ic_yoin_launcher_foreground.xml",
                "ic_yoin_launcher_monochrome.xml",
            ),
            launcherIcons,
        )

        assertTrue(
            "Icon guardrail violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun should_keepPredictiveBackAndModalSheetsInSharedInfrastructure_when_scanningUi() {
        val root = resolveProjectRoot()
        val uiSources = appAndSharedUiSources(root)
        val rawPredictiveBack = Regex("""\bPredictiveBackHandler\s*\(""")
        val rawModalSheet = Regex("""(?<!Yoin)\bModalBottomSheet\s*\(""")
        val legacyBackOverride = Regex("""\boverride\s+fun\s+onBackPressed\s*\(|\bKEYCODE_BACK\b""")
        val violations = mutableListOf<String>()

        uiSources.asSequence().flatMap(::walkKotlinFiles).forEach { file ->
            val rel = file.rel(root)
            file.readLines().forEachIndexed { idx, line ->
                val code = line.substringBefore("//").trim()
                if (code.startsWith("*") || code.startsWith("/*")) return@forEachIndexed
                if (rel !in allowedPredictiveBackInfraFiles && rawPredictiveBack.containsMatchIn(code)) {
                    violations += "$rel:${idx + 1}: feature screens must use shared back wrappers instead of raw PredictiveBackHandler"
                }
                if (file.name != "YoinModalBottomSheet.kt" && rawModalSheet.containsMatchIn(code)) {
                    violations += "$rel:${idx + 1}: use YoinModalBottomSheet instead of raw ModalBottomSheet so column/window back works"
                }
                if (legacyBackOverride.containsMatchIn(code)) {
                    violations += "$rel:${idx + 1}: never override onBackPressed or intercept KEYCODE_BACK"
                }
            }
        }

        assertTrue(
            "Predictive Back / ModalBottomSheet violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun should_readLocalYoinWindowInfoAndTopBars_when_layingOutAdaptiveScreens() {
        val root = resolveProjectRoot()
        val uiSources = listOf(root.resolve("app/src/main/java/com/gpo/yoin/ui")) + sharedUiSourceSets(root)
        val windowSizeLeak =
            Regex("""\.(?:screenWidthDp|screenHeightDp)\b|\bcurrentWindowAdaptiveInfo\s*\(|\bWindowMetricsCalculator\b""")
        val rawStatusBars = Regex("""\bstatusBarsPadding\s*\(|WindowInsets\.statusBars\b""")
        val violations = mutableListOf<String>()

        uiSources.asSequence().flatMap(::walkKotlinFiles).forEach { file ->
            val rel = file.rel(root)
            file.readLines().forEachIndexed { idx, line ->
                val code = line.substringBefore("//").trim()
                if (code.startsWith("*") || code.startsWith("/*")) return@forEachIndexed
                if (rel !in allowedAdaptiveInfraFiles && windowSizeLeak.containsMatchIn(code)) {
                    violations += "$rel:${idx + 1}: read LocalYoinWindowInfo.current instead of raw screen dimensions / WindowMetricsCalculator"
                }
                if (rel !in allowedStatusBarsFiles && rawStatusBars.containsMatchIn(code)) {
                    violations += "$rel:${idx + 1}: use Modifier.topBarsPadding() / WindowInsets.topBars so Android Desktop caption bars are cleared"
                }
            }
        }

        assertTrue(
            "Adaptive window / topBars inset violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    /**
     * YOI-75: nothing casts a shadow because a pointer hovers it or a finger presses it. M3's
     * filled and tonal buttons, toggle and split buttons and filter chips raise one on hover, and
     * FABs lift further, unless the call says otherwise. Use YoinButton / YoinFilledTonalButton /
     * YoinExtendedFloatingActionButton (no shadow, the press squeeze instead), or pass
     * `elevation =` yourself (null, or a FAB's four values equal).
     */
    @Test
    fun should_passElevation_when_usingMaterialControlsThatLiftOnHover() {
        val root = resolveProjectRoot()
        val uiSources = appAndSharedUiSources(root)
        val wrappers = "app/src/main/java/com/gpo/yoin/ui/component/YoinButtons.kt"
        val liftingNames = listOf(
            "Button", "FilledTonalButton", "ElevatedButton",
            "ToggleButton", "ElevatedToggleButton", "FilledTonalToggleButton",
            "FloatingActionButton", "SmallFloatingActionButton", "MediumFloatingActionButton",
            "LargeFloatingActionButton", "ExtendedFloatingActionButton", "SmallExtendedFloatingActionButton",
            "MediumExtendedFloatingActionButton", "LargeExtendedFloatingActionButton",
            "FilterChip", "ElevatedFilterChip", "ElevatedAssistChip", "ElevatedSuggestionChip", "ElevatedCard",
        )
        val liftingControl = Regex(
            """(?<![\w.])(?:${liftingNames.joinToString("|")})\s*\(|""" +
                """\bSplitButtonDefaults\.(?:Tonal|Elevated)?(?:Leading|Trailing)Button\s*\(""",
        )
        val violations = mutableListOf<String>()

        uiSources.asSequence().flatMap(::walkKotlinFiles).forEach { file ->
            val rel = file.rel(root)
            if (rel == wrappers) return@forEach
            // Comments out, line breaks kept so a match still has its line number.
            val code = file.readLines().joinToString("\n") { line ->
                val trimmed = line.trim()
                if (trimmed.startsWith("*") || trimmed.startsWith("/*") || trimmed.startsWith("import ")) {
                    ""
                } else {
                    line.substringBefore("//")
                }
            }
            liftingControl.findAll(code).forEach { match ->
                val lineStart = code.lastIndexOf('\n', match.range.first) + 1
                if ("fun " in code.substring(lineStart, match.range.first)) return@forEach
                var depth = 1
                var i = match.range.last + 1
                while (depth > 0 && i < code.length) {
                    when (code[i]) {
                        '(' -> depth++
                        ')' -> depth--
                    }
                    i++
                }
                val args = code.substring(match.range.last + 1, i)
                if (!Regex("""\belevation\s*=""").containsMatchIn(args)) {
                    val line = code.substring(0, match.range.first).count { it == '\n' } + 1
                    violations += "$rel:$line: ${match.value.trimEnd('(').trim()} lifts a shadow on hover — " +
                        "use the Yoin wrapper in YoinButtons.kt or pass elevation"
                }
            }
        }

        assertTrue(
            "Hover / press shadow violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    /**
     * YOI-97 (51: "find every shadow and take them all out"): no shadow grows with a press, a hover or a drag (a lift,
     * a held row), and a cover's press never draws a ripple or a hover wash in its square box under the shaped
     * cover; the cover's own squeeze (elasticPress) answers instead.
     */
    @Test
    fun should_castNoShadow_when_pressedHoveredOrDragged() {
        val root = resolveProjectRoot()
        val uiSources = appAndSharedUiSources(root)
        val interaction = """\b(?:lift|lifted|pressed|isPressed|hovered|isHovered|dragging|isDragging|held)\b"""
        val growingShadow = Regex("""(?:shadowElevation\s*=|\.shadow\()[^\n]*$interaction""")
        val shadowWhileDragging = Regex("""if\s*\(\s*(?:dragging|isDragging|lifted|pressed|isPressed)\s*\)\s*\{?\s*\n?\s*Modifier\s*\n?\s*\.shadow\(""")
        val coverRipple = Regex(
            """\.size\(\s*RowCover\s*\)[\s\S]{0,800}?\.clickable\((?![^)]*indication\s*=\s*null)""",
        )
        val violations = mutableListOf<String>()
        uiSources.asSequence().flatMap(::walkKotlinFiles).forEach { file ->
            val rel = file.rel(root)
            val code = file.readLines().joinToString("\n") { line ->
                val trimmed = line.trim()
                if (trimmed.startsWith("*") || trimmed.startsWith("/*") || trimmed.startsWith("import ")) "" else line.substringBefore("//")
            }
            fun lineOf(index: Int) = code.substring(0, index).count { it == '\n' } + 1
            (growingShadow.findAll(code) + shadowWhileDragging.findAll(code)).forEach { match ->
                violations += "$rel:${lineOf(match.range.first)}: a shadow that grows with a press, hover or drag"
            }
            coverRipple.findAll(code).forEach { match ->
                violations += "$rel:${lineOf(match.range.first)}: a cover's clickable with a ripple (indication = null and " +
                    "the cover's interactionSource for its squeeze)"
            }
        }
        assertTrue("Press / drag shadows:\n${violations.joinToString("\n")}", violations.isEmpty())
    }

    @Test
    fun should_enforceBilingualParityAndForbiddenTerms_when_scanningStringResources() {
        val root = resolveProjectRoot()
        val enDir = root.resolve("app/src/main/res/values")
        val zhDir = root.resolve("app/src/main/res/values-zh-rCN")
        val violations = mutableListOf<String>()

        val enKeys = collectTranslatableStringKeys(enDir)
        val zhKeys = collectTranslatableStringKeys(zhDir)

        val missingInZh = enKeys - zhKeys - setOf("app_name")
        val extraInZh = zhKeys - enKeys
        if (missingInZh.isNotEmpty()) {
            violations += "Missing Simplified Chinese translations in values-zh-rCN: ${missingInZh.sorted()}"
        }
        if (extraInZh.isNotEmpty()) {
            violations += "Orphan keys in values-zh-rCN missing from values: ${extraInZh.sorted()}"
        }

        val requiredIosCatalogs = listOf(
            root.resolve("iosApp/Yoin/Localizable.xcstrings"),
            root.resolve("iosApp/YoinShare/Share.xcstrings"),
        )
        requiredIosCatalogs.forEach { iosCatalog ->
            assertTrue(
                "Expected iOS string catalog to exist: ${iosCatalog.rel(root)}",
                Files.isRegularFile(iosCatalog),
            )
        }

        val resourceFiles = buildList {
            Files.list(enDir).use { s -> addAll(s.asSequence().filter { it.name.startsWith("strings") && it.extension == "xml" }) }
            Files.list(zhDir).use { s -> addAll(s.asSequence().filter { it.name.startsWith("strings") && it.extension == "xml" }) }
            addAll(sharedUiStringFiles(root))
            addAll(requiredIosCatalogs)
        }

        resourceFiles.forEach { file ->
            val rel = file.rel(root)
            val text = file.readText()
            forbiddenTerms.forEach { term ->
                if (Regex(Regex.escape(term), RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                    // Check word boundary for short ascii "nmem"
                    if (term != "nmem" || Regex("""\bnmem\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                        violations += "$rel contains forbidden glossary term '$term'"
                    }
                }
            }
        }

        // Also enforce zero hardcoded UI strings via scripts/check-hardcoded-strings.sh
        val script = root.resolve("scripts/check-hardcoded-strings.sh")
        val process = ProcessBuilder("bash", script.toString())
            .directory(root.toFile())
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText().trim()
        val exitCode = process.waitFor()
        if (exitCode != 0) {
            violations += "scripts/check-hardcoded-strings.sh failed:\n$output"
        }

        assertTrue(
            "Localization & glossary guardrail violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun should_notLeakInternalIdentifiersBuzzwordsOrGlyphSeparators_when_writingUserCopy() {
        val root = resolveProjectRoot()
        val enDir = root.resolve("app/src/main/res/values")
        val zhDir = root.resolve("app/src/main/res/values-zh-rCN")
        val violations = mutableListOf<String>()
        val factory = DocumentBuilderFactory.newInstance()

        val xmlFiles = buildList {
            Files.list(enDir).use { s ->
                addAll(s.asSequence().filter { it.name.startsWith("strings") && it.extension == "xml" })
            }
            Files.list(zhDir).use { s ->
                addAll(s.asSequence().filter { it.name.startsWith("strings") && it.extension == "xml" })
            }
            addAll(sharedUiStringFiles(root))
        }

        xmlFiles.forEach { xmlFile ->
            val rel = xmlFile.rel(root)
            val doc = factory.newDocumentBuilder().parse(xmlFile.toFile())
            val nodes = doc.getElementsByTagName("string")
            for (i in 0 until nodes.length) {
                val el = nodes.item(i)
                if (el.attributes?.getNamedItem("translatable")?.nodeValue == "false") continue
                val key = el.attributes?.getNamedItem("name")?.nodeValue.orEmpty()
                val value = el.textContent.orEmpty()

                leakedInternalIdentifiers.forEach { id ->
                    if (Regex(Regex.escape(id), RegexOption.IGNORE_CASE).containsMatchIn(value)) {
                        violations += "$rel [$key]: leaks internal storage/code identifier '$id' into user-facing UI copy"
                    }
                }
                forbiddenCopyBuzzwordsAndImperatives.forEach { term ->
                    if (key !in ownerWordedStringKeys && Regex(Regex.escape(term), RegexOption.IGNORE_CASE).containsMatchIn(value)) {
                        violations += "$rel [$key]: contains imperative hand-holding or buzzword '$term'"
                    }
                }
                if (key !in legacyGlyphSeparatorStringKeys &&
                    (" · " in value || " • " in value || " | " in value)
                ) {
                    violations += "$rel [$key]: joins attributes with inline glyph separator — use MetaLine or spaced Text nodes"
                }
            }
        }

        val playWhatsNewDir = root.resolve("fastlane/metadata/android")
        if (Files.exists(playWhatsNewDir)) {
            Files.walk(playWhatsNewDir).use { paths ->
                paths.asSequence()
                    .filter { Files.isRegularFile(it) && it.invariantSeparatorsPathString.contains("/changelogs/") && it.extension == "txt" }
                    .forEach { txtFile ->
                        val rel = txtFile.rel(root)
                        val body = txtFile.readText().trim()
                        if (body.codePointCount(0, body.length) > 500) {
                            violations += "$rel exceeds Google Play's 500-character release-note limit"
                        }
                        (leakedInternalIdentifiers + forbiddenCopyBuzzwordsAndImperatives).forEach { term ->
                            if (Regex(Regex.escape(term), RegexOption.IGNORE_CASE).containsMatchIn(body)) {
                                violations += "$rel contains leaked identifier or buzzword '$term'"
                            }
                        }
                    }
            }
        }

        assertTrue(
            "User-facing copy hygiene violations (encoded from ablation failure modes):\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    /** The shared UI's texts, both languages. That they match is checked where they are compiled (`yoin.ui-text`). */
    private fun sharedUiStringFiles(root: Path): List<Path> = sharedUiModules(root)
        .map { it.resolve("src/sharedRes") }
        .filter(Files::exists)
        .flatMap { dir ->
            Files.walk(dir).use { files -> files.asSequence().filter { it.name.startsWith("strings") && it.extension == "xml" }.toList() }
        }

    private fun collectTranslatableStringKeys(valuesDir: Path): Set<String> {
        val keys = mutableSetOf<String>()
        val factory = DocumentBuilderFactory.newInstance()
        Files.list(valuesDir).use { stream ->
            stream.asSequence()
                .filter { it.name.startsWith("strings") && it.extension == "xml" }
                .forEach { xmlFile ->
                    val doc = factory.newDocumentBuilder().parse(xmlFile.toFile())
                    listOf("string", "plurals").forEach { tag ->
                        val nodes = doc.getElementsByTagName(tag)
                        for (i in 0 until nodes.length) {
                            val el = nodes.item(i)
                            val translatable = el.attributes?.getNamedItem("translatable")?.nodeValue
                            if (translatable != "false") {
                                val name = el.attributes?.getNamedItem("name")?.nodeValue
                                if (!name.isNullOrBlank()) keys += "$tag:$name"
                            }
                        }
                    }
                }
        }
        return keys
    }
}
