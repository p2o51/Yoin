package com.gpo.yoin.strings

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node

/** The texts of a `values` folder's `strings*.xml`, by name, as Android's `getString` would return them. */
data class AndroidStrings(val texts: Map<String, String>, val plurals: Map<String, Map<String, String>>)

/**
 * Reads Android string resources the way aapt compiles them: escapes, quotes, collapsed whitespace, and markup
 * (`xliff:g`, `<b>`) dropped to its text. AndroidStringsTest in :app reads every string of the app with it and compares
 * with what Android itself returns.
 */
fun readAndroidStrings(valuesDir: File): AndroidStrings {
    val texts = sortedMapOf<String, String>()
    val plurals = sortedMapOf<String, Map<String, String>>()
    valuesDir.listFiles { file -> file.name.startsWith("strings") && file.extension == "xml" }.orEmpty().sorted().forEach { file ->
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
        root.children("string").forEach { texts[it.getAttribute("name")] = resourceText(it.textContent) }
        root.children("plurals").forEach { plural ->
            plurals[plural.getAttribute("name")] =
                plural.children("item").associate { it.getAttribute("quantity") to resourceText(it.textContent) }
        }
    }
    return AndroidStrings(texts, plurals)
}

private fun Element.children(tag: String): List<Element> =
    (0 until childNodes.length).map(childNodes::item).filter { it.nodeType == Node.ELEMENT_NODE && it.nodeName == tag }.map { it as Element }

private fun resourceText(raw: String): String {
    val out = StringBuilder()
    var quoted = false
    // Whitespace seen outside quotes (the full-width space too), written as one space once more text follows it.
    var gap = false
    var i = 0
    fun put(char: Char) {
        if (gap && out.isNotEmpty()) out.append(' ')
        gap = false
        out.append(char)
    }
    while (i < raw.length) {
        val c = raw[i++]
        when {
            c == '"' -> {
                if (gap && out.isNotEmpty()) out.append(' ')
                gap = false
                quoted = !quoted
            }
            c == '\\' && i < raw.length -> when (val escaped = raw[i++]) {
                'n' -> put('\n')
                't' -> put('\t')
                'u' -> {
                    put(raw.substring(i, i + 4).toInt(16).toChar())
                    i += 4
                }
                else -> put(escaped)
            }
            !quoted && Character.isWhitespace(c) -> gap = true
            else -> put(c)
        }
    }
    return out.toString()
}

private val placeholder = Regex("""%(?:(\d+)\$)?[-#+ 0,(]*\d*(?:\.\d+)?([a-zA-Z%])""")

/** The arguments a text takes, as "1:s": what every language must agree on. `%%` is no argument. */
fun placeholdersOf(text: String): Set<String> {
    var next = 1
    return placeholder.findAll(text).filter { it.groupValues[2] != "%" }
        .map { "${it.groupValues[1].ifEmpty { "${next++}" }}:${it.groupValues[2]}" }.toSet()
}

/** What is wrong with a translation: missing or extra names, empty texts, other placeholders. */
fun translationProblems(english: AndroidStrings, chinese: AndroidStrings): List<String> = buildList {
    val en = english.texts.keys + english.plurals.keys
    val zh = chinese.texts.keys + chinese.plurals.keys
    (en - zh).forEach { add("$it: no Chinese") }
    (zh - en).forEach { add("$it: no English") }
    listOf("English" to english, "Chinese" to chinese).forEach { (language, strings) ->
        strings.texts.filterValues(String::isBlank).keys.forEach { add("$it: empty in $language") }
        strings.plurals.forEach { (name, items) ->
            if ("other" !in items) add("$name: no \"other\" in $language")
            if (items.values.any(String::isBlank)) add("$name: empty in $language")
        }
    }
    english.texts.forEach { (name, text) ->
        val translated = chinese.texts[name] ?: return@forEach
        if (placeholdersOf(text) != placeholdersOf(translated)) add("$name: other placeholders in Chinese")
    }
    // "1 song" may leave the number out; no form may ask for an argument the English "other" doesn't take.
    english.plurals.forEach { (name, items) ->
        val expected = placeholdersOf(items["other"] ?: return@forEach)
        val translated = chinese.plurals[name].orEmpty()
        if (translated["other"]?.let { placeholdersOf(it) != expected } == true) add("$name: other placeholders in Chinese")
        if (((items + translated.mapKeys { "zh ${it.key}" }) - "zh other").values.any { !expected.containsAll(placeholdersOf(it)) }) {
            add("$name: a form with a placeholder that \"other\" lacks")
        }
    }
}
