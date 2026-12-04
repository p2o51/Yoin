package com.gpo.yoin.desktop

import java.nio.file.Files
import java.nio.file.Paths
import kotlin.io.path.name
import kotlin.test.assertTrue
import org.junit.Test

/**
 * Compose resources show a string's text as written: Android's `\'` escape would appear with its backslash
 * ("Spotify\'s"). Apostrophes in desktopApp's strings are plain.
 */
class StringResourcesTest {
    @Test
    fun should_haveNoBackslashEscapes_when_readingEveryStringsFile() {
        val files = Files.walk(Paths.get("src/main/composeResources")).use { s ->
            s.filter { it.name == "strings.xml" }.toList()
        }
        assertTrue(files.size >= 2, "found $files")
        files.forEach { f ->
            val bad = Files.readAllLines(f).withIndex().filter { (_, line) -> "\\'" in line || "\\\"" in line }
            assertTrue(bad.isEmpty(), "$f: " + bad.joinToString { "line ${it.index + 1}" })
        }
    }
}
