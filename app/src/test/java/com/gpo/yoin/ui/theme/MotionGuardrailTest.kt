package com.gpo.yoin.ui.theme

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.io.path.extension
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.streams.asSequence
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * UI motion goes through YoinMotion: no spec made in place, and none of the usual animation calls left to Compose's
 * own default spec ([MotionScan] says what counts, and what it does not see).
 *
 * A clock that is right where it is (a loop, a light fading, an even sweep) says so on the call's line or in
 * the comment right above it: `// motion-allow: why`. Everything else found here before the rule existed is listed in
 * `app/src/test/resources/motion/baseline.txt`, one line per call. That list only shrinks: a new call is not
 * added to it, and a line whose call is gone fails the test until it is taken out, which
 * `YOIN_MOTION_BASELINE=shrink ./gradlew :app:testDebugUnitTest --tests '*MotionGuardrailTest'` does.
 * It knows a call by its first line, so a fixed one and a new one in the same file that start alike pass as one.
 */
class MotionGuardrailTest {

    @Test
    fun business_ui_should_not_use_raw_motion_apis() {
        val root = resolveProjectRoot()
        val uiRoot = root.resolve("app/src/main/java/com/gpo/yoin/ui")
        val hits = Files.walk(uiRoot).use { paths ->
            paths.asSequence()
                .filter { Files.isRegularFile(it) && it.extension == "kt" }
                .map { it to it.relativeTo(root).invariantSeparatorsPathString }
                .filterNot { (_, path) -> path == MOTION_FILE }
                .sortedBy { (_, path) -> path }
                .flatMap { (file, path) ->
                    MotionScan.scan(Files.readString(file))
                        // A Tips demo's scripted finger moves on a clock.
                        .filterNot { it.rule == "tween" && path.startsWith(TIPS_DIR) }
                        .map { Found("$path | ${it.rule} | ${it.code}", "$path:${it.line} ${it.why}") }
                }
                .toList()
        }

        val baselineFile = root.resolve(BASELINE)
        val header = Files.readAllLines(baselineFile).filter { it.startsWith("#") }
        val baseline = Files.readAllLines(baselineFile).filter { it.isNotBlank() && !it.startsWith("#") }
        val unused = baseline.toMutableList()
        val new = hits.filterNot { unused.remove(it.entry) }

        if (System.getenv("YOIN_MOTION_BASELINE") == "shrink") {
            val kept = baseline.toMutableList().apply { unused.forEach { remove(it) } }
            Files.write(baselineFile, header + kept.sorted())
            unused.clear()
        }

        assertTrue(
            "Motion outside YoinMotion (use YoinMotion.*, or say why above it with `// motion-allow: …`):\n" +
                new.joinToString("\n") { it.message },
            new.isEmpty(),
        )
        assertTrue(
            "Fixed, so take them out of $BASELINE (or run once with YOIN_MOTION_BASELINE=shrink):\n" +
                unused.joinToString("\n"),
            unused.isEmpty(),
        )
    }

    private class Found(val entry: String, val message: String)

    /**
     * YOI-151 (51, after YOI-146): Now Playing opens full window only, and on every window — phone,
     * fold, tablet portrait and landscape, desktop windows — it rises from the bottom and goes back
     * down. Nothing may bring it in from, or take it out by, a side edge again.
     */
    @Test
    fun now_playing_should_rise_from_the_bottom_on_every_window() {
        val root = resolveProjectRoot()
        val visibility = Files.readString(
            root.resolve("app/src/main/java/com/gpo/yoin/ui/navigation/back/OverlayVisibility.kt"),
        )
        val player = visibility.substringAfter("fun OverlayPlayerVisibility(")
        assertTrue("OverlayPlayerVisibility not found", player != visibility)
        val horizontal = Regex("""\b(slideInHorizontally|slideOutHorizontally|fromEnd|endTravel)\b""")
        assertTrue(
            "Now Playing must not enter or leave sideways: ${horizontal.findAll(player).map { it.value }.toList()}",
            !horizontal.containsMatchIn(player),
        )
        assertTrue("Now Playing must rise from the bottom", "slideInVertically" in player)
        assertTrue("Now Playing must go back down", "slideOutVertically" in player)

        val host = Files.readString(
            root.resolve("app/src/main/java/com/gpo/yoin/ui/nowplaying/NowPlayingOverlayHost.kt"),
        )
        val sideways = Regex("""\b(slideInHorizontally|slideOutHorizontally|fromEnd|entersFromEnd)\b""")
        assertTrue(
            "NowPlayingOverlayHost must not pick a sideways entrance: ${sideways.findAll(host).map { it.value }.toList()}",
            !sideways.containsMatchIn(host),
        )
    }

    private fun resolveProjectRoot(): Path {
        val userDir = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize()
        return if (Files.exists(userDir.resolve("app/src/main/java"))) {
            userDir
        } else {
            userDir.parent
        }
    }

    private fun Path.relativeTo(root: Path): Path = root.relativize(this.normalize())

    private companion object {
        const val MOTION_FILE = "app/src/main/java/com/gpo/yoin/ui/theme/Motion.kt"
        const val TIPS_DIR = "app/src/main/java/com/gpo/yoin/ui/tips/"
        const val BASELINE = "app/src/test/resources/motion/baseline.txt"
    }
}
