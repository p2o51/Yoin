package com.gpo.yoin

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.io.path.extension
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.name
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.streams.asSequence
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mechanically enforces test-suite determinism and hygiene rules that previously lived as prose
 * in `AGENTS.md` and `docs/TESTING.md`.
 */
class TestHygieneGuardrailTest {

    private val allowedSleepOptInFiles = setOf(
        "app/src/test/java/com/gpo/yoin/ui/home/EchoesHomeRenders.kt",
        "app/src/test/java/com/gpo/yoin/ui/inbox/InboxRenders.kt",
        "app/src/test/java/com/gpo/yoin/ui/library/LibraryCollectionRenders.kt",
        "app/src/test/java/com/gpo/yoin/ui/library/LibraryPaletteGateTest.kt",
        "app/src/test/java/com/gpo/yoin/ui/shareelsewhere/MagicSharingRenders.kt",
        "app/src/test/java/com/gpo/yoin/ui/shareelsewhere/ShareElsewhereRenders.kt",
    )

    private val allowedReflectionTestFiles = setOf(
        "app/src/test/java/com/gpo/yoin/ui/component/WaveProgressBarAmplitudeTest.kt",
        "app/src/test/java/com/gpo/yoin/TestHygieneGuardrailTest.kt",
    )

    @Test
    fun should_forbidIgnoredTests_when_scanningAllTestSuites() {
        val root = resolveProjectRoot()
        val testRoots = listOf(
            root.resolve("app/src/test"),
            root.resolve("shared/src/commonTest"),
            root.resolve("shared/src/androidHostTest"),
            root.resolve("wear/src/test"),
        )
        val ignoreAnnotation = Regex("""^\s*@Ignore\b""")
        val violations = mutableListOf<String>()

        testRoots.filter(Files::exists).forEach { dir ->
            walkKotlinFiles(dir).forEach { file ->
                file.readLines().forEachIndexed { idx, line ->
                    if (ignoreAnnotation.containsMatchIn(line)) {
                        violations += "${file.rel(root)}:${idx + 1}: use Assume.assumeTrue for opt-in suites instead of @Ignore"
                    }
                }
            }
        }

        assertTrue(
            "@Ignore annotations are banned:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun should_forbidThreadSleep_when_outsideOptInRenderAndBenchmarkSuites() {
        val root = resolveProjectRoot()
        val testRoots = listOf(
            root.resolve("app/src/test"),
            root.resolve("shared/src/commonTest"),
            root.resolve("shared/src/androidHostTest"),
            root.resolve("wear/src/test"),
        )
        val sleepCall = Regex("""\bThread\.sleep\s*\(""")
        val violations = mutableListOf<String>()

        testRoots.filter(Files::exists).forEach { dir ->
            walkKotlinFiles(dir).forEach { file ->
                val rel = file.rel(root)
                if (rel in allowedSleepOptInFiles || file.name == "TestHygieneGuardrailTest.kt") return@forEach
                file.readLines().forEachIndexed { idx, line ->
                    val code = line.substringBefore("//")
                    if (!code.trim().startsWith("*") && sleepCall.containsMatchIn(code)) {
                        violations += "$rel:${idx + 1}: use kotlinx.coroutines.test.runTest virtual time or CompletableDeferred instead of Thread.sleep"
                    }
                }
            }
        }

        assertTrue(
            "Wall-clock Thread.sleep found in deterministic unit tests:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun should_forbidJavaReflectionHacks_when_testingProductionClasses() {
        val root = resolveProjectRoot()
        val appTests = root.resolve("app/src/test")
        val reflectionPattern = Regex("""\b(?:getDeclaredField|getDeclaredMethod)\s*\(""")
        val violations = mutableListOf<String>()

        walkKotlinFiles(appTests).forEach { file ->
            val rel = file.rel(root)
            if (rel in allowedReflectionTestFiles) return@forEach
            val text = file.readText()
            if ("getDeclared" !in text) return@forEach
            file.readLines().forEachIndexed { idx, line ->
                val code = line.substringBefore("//")
                if (!code.trim().startsWith("*") && reflectionPattern.containsMatchIn(code)) {
                    violations += "$rel:${idx + 1}: expose narrow `internal` test seams instead of private Java reflection"
                }
            }
        }

        assertTrue(
            "Private Java reflection found in unit tests:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    private fun walkKotlinFiles(dir: Path): Sequence<Path> =
        Files.walk(dir).asSequence().filter { Files.isRegularFile(it) && it.extension == "kt" }

    private fun resolveProjectRoot(): Path {
        val userDir = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize()
        return if (Files.exists(userDir.resolve("app/src/main/java"))) userDir else userDir.parent
    }

    private fun Path.rel(root: Path): String = root.relativize(this.normalize()).invariantSeparatorsPathString
}
