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
    /** The folder's string files: strings.xml and any strings_<area>.xml beside it. */
    private fun stringFiles(folder: String) = Files.list(Paths.get("src/main/composeResources", folder)).use { s ->
        s.filter { it.name.startsWith("strings") && it.name.endsWith(".xml") }.sorted().toList()
    }

    /** name → texts (a string's one text, a plural's items), per locale folder (every strings*.xml in it). */
    private fun entries(folder: String): Map<String, List<String>> {
        val out = LinkedHashMap<String, List<String>>()
        stringFiles(folder).forEach { file ->
            val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file.toFile())
            val root = doc.documentElement
            for (i in 0 until root.childNodes.length) {
                val n = root.childNodes.item(i) as? org.w3c.dom.Element ?: continue
                val name = n.getAttribute("name")
                assertTrue(name !in out, "$folder: $name is defined twice")
                out[name] = when (n.tagName) {
                    "plurals" -> (0 until n.getElementsByTagName("item").length).map { n.getElementsByTagName("item").item(it).textContent }
                    else -> listOf(n.textContent)
                }
            }
        }
        return out
    }

    /** Mac 0.8 WP9: every string the Mac shows exists in English and Chinese, none of them empty, with the same placeholders. */
    @Test
    fun should_haveTheSameKeysWithTextAndPlaceholders_when_comparingEnglishAndChinese() {
        val en = entries("values")
        val zh = entries("values-zh")
        assertTrue(en.size > 400, "${en.size} English strings")
        val missingZh = en.keys - zh.keys
        val extraZh = zh.keys - en.keys
        assertTrue(missingZh.isEmpty() && extraZh.isEmpty(), "missing in zh: $missingZh; only in zh: $extraZh")
        listOf("en" to en, "zh" to zh).forEach { (lang, m) ->
            m.forEach { (k, texts) ->
                assertTrue(texts.isNotEmpty() && texts.all { it.isNotBlank() }, "$lang $k is empty")
            }
        }
        val placeholder = Regex("%\\d\\$[sd]")
        en.forEach { (k, texts) ->
            val e = texts.flatMap { t -> placeholder.findAll(t).map { it.value } }.toSet()
            val z = zh.getValue(k).flatMap { t -> placeholder.findAll(t).map { it.value } }.toSet()
            assertTrue(e == z, "$k placeholders differ: en $e, zh $z")
        }
    }

    @Test
    fun should_haveNoBackslashEscapes_when_readingEveryStringsFile() {
        val files = Files.walk(Paths.get("src/main/composeResources")).use { s ->
            s.filter { it.name.startsWith("strings") && it.name.endsWith(".xml") }.toList()
        }
        assertTrue(files.size >= 2, "found $files")
        files.forEach { f ->
            val bad = Files.readAllLines(f).withIndex().filter { (_, line) -> "\\'" in line || "\\\"" in line }
            assertTrue(bad.isEmpty(), "$f: " + bad.joinToString { "line ${it.index + 1}" })
        }
    }
}
