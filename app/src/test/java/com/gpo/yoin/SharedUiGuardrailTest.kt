package com.gpo.yoin

import java.nio.file.Files
import kotlin.io.path.name
import kotlin.io.path.readLines
import kotlin.io.path.readText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Compose UI that Android, the Mac and Windows share (`ui/`; AGENTS.md, "Shared UI").
 *
 * The fourth rule, "only API Compose Multiplatform 1.12 already has", is a compile check:
 * `./gradlew checkUiCmpFloor -Pyoin.uiCmpFloor=true` (CI's shared UI job). Here only that every module takes part.
 */
class SharedUiGuardrailTest {

    private val root = resolveProjectRoot()

    @Test
    fun should_keepSharedCodePlatformFree_when_scanningCommonSources() {
        val common = sharedUiSourceSets(root).filter { it.name.startsWith("common") }
        assertTrue("No common sources under ui/", common.isNotEmpty())
        val violations = common.flatMap { dir ->
            walkKotlinFiles(dir).flatMap { file ->
                file.readLines().mapIndexedNotNull { idx, line ->
                    platformUseIn(line)?.let { "${file.rel(root)}:${idx + 1}: $it: ${line.trim()}" }
                }
            }
        }
        assertTrue(
            "Shared UI must not know its platform. Put the platform's part behind an expect/actual or a " +
                "CompositionLocal of :ui:core:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun should_tellPlatformUse_when_readingALine() {
        listOf(
            "import android.content.Context",
            "import androidx.compose.ui.platform.LocalContext",
            "import java.util.Locale",
            "import javax.inject.Inject",
            "import coil3.compose.AsyncImage",
            "import com.gpo.yoin.R",
            "import com.gpo.yoin.ui.core.R as CoreR",
            "import androidx.compose.ui.res.stringResource",
            "    val now = java.time.Instant.now()",
            "    Text(stringResource(R.string.home_title))",
            "    painterResource(R.drawable.cover)",
            "    val now = System.currentTimeMillis()",
            "    val label = String.format(\"%d\", 3)",
            "    val label = \"%.1f\".format(score)",
            "    val turn = Math.floorMod(a, b)",
            "    Thread { load() }.start()",
            "    val name = type::class.java.name",
            "    synchronized(lock) { value }",
        ).forEach { assertTrue("Should count as platform: $it", platformUseIn(it) != null) }
        listOf(
            "import androidx.compose.material3.Text",
            "import androidx.graphics.shapes.Morph",
            "import kotlinx.coroutines.flow.Flow",
            "import org.jetbrains.compose.resources.stringResource",
            "import com.gpo.yoin.ui.core.res.Res",
            "    Text(stringResource(Res.string.home_title))",
            " * Same curve as android.view.animation.PathInterpolator.",
            "    // java.time is not used here",
            "    val turn = a.mod(b)",
            "    val system = SystemColors.current",
        ).forEach { assertTrue("Should not count as platform: $it", platformUseIn(it) == null) }
    }

    @Test
    fun should_takeTokensFromUiCore_when_scanningOtherSharedModules() {
        val violations = sharedUiSourceSets(root)
            .filterNot { it.rel(root).startsWith("ui/core/") }
            .flatMap { dir ->
                walkKotlinFiles(dir).flatMap { file ->
                    file.readLines().mapIndexedNotNull { idx, line ->
                        ownTokenIn(line)?.let { "${file.rel(root)}:${idx + 1}: $it: ${line.trim()}" }
                    }
                }
            }
        assertTrue(
            "Colours, type, shapes and motion come from :ui:core (YoinShapeTokens, YoinTypography, MaterialTheme …); " +
                "add the missing token there:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun should_tellAnOwnToken_when_readingALine() {
        listOf(
            "val Accent = Color(0xFF7B3FE4)",
            "val grey = Color.hsl(0f, 0f, 0.5f)",
            "    shape = RoundedCornerShape(12.dp),",
            "    val family = FontFamily(font)",
            "    style = TextStyle(fontSize = 14.sp),",
            "    fontSize = 14.sp,",
            "    animationSpec = spring(stiffness = 300f),",
            "    animationSpec = tween(200),",
        ).forEach { assertTrue("Should count as an own token: $it", ownTokenIn(it) != null) }
        listOf(
            "    color = MaterialTheme.colorScheme.primary,",
            "    background(Color.Transparent)",
            "    val seed = Color(seedArgb)",
            "    shape = YoinShapeTokens.Medium,",
            "    style = MaterialTheme.typography.titleMedium,",
            "fun label(style: TextStyle) {",
        ).forEach { assertTrue("Should not count as an own token: $it", ownTokenIn(it) == null) }
    }

    /** One copy: a token :ui:core has is declared nowhere else. */
    @Test
    fun should_declareTokensOnce_when_scanningTheApps() {
        val declared = Regex(
            """^(?:internal |private )?(?:val|const val|object|fun)\s+(?:TextStyle\.)?""" +
                """(YoinShapes|YoinShapeTokens|YoinArtworkShapes|YoinContainerShapes|ContinuousRoundedCornerShape|""" +
                """(?i:GoogleSansFlex)\w*|(?i:YoinTypography)|YoinSerifTitle|ExpressiveColorSchemeFactory|""" +
                """expressiveScheme|YoinDarkColorScheme|YoinLightColorScheme|YoinSeedArgb|YoinVioletSeed|""" +
                """withTabularFigures|yoinFont|hslToArgb(?=\(hsl: FloatArray)|backdropColorsFrom|toneBackdrop\w+|coverSeedSwatch)\b""",
        )
        val violations = listOf("app/src/main/java", DESKTOP_MAIN).flatMap { dir ->
            walkKotlinFiles(root.resolve(dir)).flatMap { file ->
                file.readLines().mapIndexedNotNull { idx, line ->
                    declared.find(line)?.let { "${file.rel(root)}:${idx + 1}: ${it.groupValues[1]}" }
                }
            }
        }
        assertTrue(
            "These are :ui:core's; use them from there:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    /** An app resource with the same name replaces a library's without a word: Android alone would show another text. */
    @Test
    fun should_nameTextsOnce_when_comparingTheAppWithTheSharedUi() {
        fun names(dir: String) = Files.walk(root.resolve(dir)).use { files ->
            files.toList().filter { it.toString().endsWith(".xml") && "/values" in it.toString() }
                .flatMap { file -> Regex("""<(?:string|plurals) name="(\w+)"""").findAll(file.readText()).map { it.groupValues[1] } }
        }.toSet()
        val shared = names("ui/components/src/sharedRes")
        assertTrue("No shared texts found", shared.isNotEmpty())
        assertTrue("In the app and in ui/: ${shared intersect names("app/src/main/res")}", (shared intersect names("app/src/main/res")).isEmpty())
    }

    /** `ported/` is the desktop's old hand-made copies of Android UI. It empties into `ui/` and then goes. */
    @Test
    fun should_onlyShrinkDesktopCopies_when_scanningPorted() {
        val ported = root.resolve("$DESKTOP_MAIN/com/gpo/yoin/desktop/ported")
        val present = if (Files.exists(ported)) walkKotlinFiles(ported).map { it.rel(ported) }.toSortedSet() else sortedSetOf()
        val baseline = root.resolve(PORTED_BASELINE).readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertEquals(
            "No new desktop copies: put the component in :ui:components and use it from both apps",
            emptyList<String>(),
            (present - baseline.toSet()).toList(),
        )
        assertEquals(
            "These copies are gone: remove them from $PORTED_BASELINE",
            emptyList<String>(),
            baseline.filterNot(present::contains),
        )
    }

    @Test
    fun should_checkEveryModuleAgainstTheComposeFloor_when_readingBuildScripts() {
        val modules = sharedUiModules(root)
        assertTrue("No shared UI modules", modules.isNotEmpty())
        val without = modules.filterNot { module ->
            module.resolve("build.gradle.kts").readLines().any { "apply(" in codeOf(it) && "gradle/ui-cmp-floor.gradle.kts" in it }
        }
        assertEquals("Apply gradle/ui-cmp-floor.gradle.kts in", emptyList<String>(), without.map { it.rel(root) })
        assertTrue(
            "CI no longer runs checkUiCmpFloor",
            "checkUiCmpFloor -Pyoin.uiCmpFloor=true" in root.resolve(".github/workflows/ci.yml").readText(),
        )
    }

    /** `:shared` is logic, and iOS links it: Compose stays out of every one of its source sets and its build script. */
    @Test
    fun should_keepComposeOutOfShared_when_scanningIt() {
        val sources = walkKotlinFiles(root.resolve("shared/src")).flatMap { file ->
            file.readLines().mapIndexedNotNull { idx, line ->
                "${file.rel(root)}:${idx + 1}".takeIf { "androidx.compose." in codeOf(line) || "org.jetbrains.compose." in codeOf(line) }
            }
        }.toList()
        assertEquals("Compose in :shared", emptyList<String>(), sources)
        val script = root.resolve("shared/build.gradle.kts").readLines().map(::codeOf)
        assertTrue("shared/build.gradle.kts applies or depends on Compose", script.none { "compose" in it.lowercase() })
    }

    private fun platformUseIn(line: String): String? {
        val code = codeOf(line)
        return when {
            touchesAndroid(line) -> "Android"
            Regex("""(?<![\w."])javax?\.[a-z]+\.""").containsMatchIn(code) -> "Java"
            jdkByDefault.containsMatchIn(code) -> "Java"
            Regex("""^import coil|(?<![\w."])coil3?\.[a-z]""").containsMatchIn(code) -> "Coil"
            Regex("""^import [\w.]+\.R( as \w+)?$|^import androidx\.compose\.ui\.res\.""").containsMatchIn(code) -> "Android resources"
            Regex("""(?<![\w.])\w*R\.(string|plurals|array|drawable|font|raw|color|dimen)\.""").containsMatchIn(code) -> "Android resources"
            else -> null
        }
    }

    private fun ownTokenIn(line: String): String? {
        val code = codeOf(line)
        if (code.startsWith("import ")) return null
        return when {
            Regex("""\bColor\((0x|red\s*=|\d)|\bColor\.(hsl|hsv|lab|oklab)\(""").containsMatchIn(code) -> "a colour"
            Regex("""\b(RoundedCornerShape|CutCornerShape|ContinuousRoundedCornerShape)\(""").containsMatchIn(code) -> "a shape"
            Regex("""\bFontFamily\(|\bTextStyle\(|\bfontSize\s*=\s*\d|\bTypography\(""").containsMatchIn(code) -> "type"
            Regex("""\b(spring|tween|keyframes|CubicBezierEasing)(<[^>]*>)?\s*[({]""").containsMatchIn(code) -> "motion"
            else -> null
        }
    }

    private companion object {
        /**
         * JDK API that needs no import. The compiler can't tell: every target of `ui/` runs on a JDK, and Kotlin skips
         * the common-only compile when that is so.
         */
        val jdkByDefault = Regex(
            """(?<![\w.])(System|Thread|Runtime|Math|Integer|Character|ThreadLocal|String)\.[a-z]|(?<![\w.])Thread[ ({]|""" +
                """\.format\(|(::class|\.)\.?java(Class)?\b|(?<![\w.])synchronized\(|\.toByteArray\(Charsets""",
        )
        const val DESKTOP_MAIN = "desktopApp/src/main/kotlin"
        const val PORTED_BASELINE = "app/src/test/resources/architecture/desktop-ported-baseline.txt"
    }
}
