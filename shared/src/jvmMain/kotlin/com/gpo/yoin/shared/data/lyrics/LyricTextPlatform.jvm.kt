package com.gpo.yoin.shared.data.lyrics

import java.text.Normalizer

internal actual fun normalizeNfkc(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC)

internal actual fun normalizeNfd(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)

/**
 * ICU's `Traditional-Simplified`, as Android (android.icu) and iOS (`Hant-Hans`) run it. The JDK has no such
 * transform, and ICU4J is a 15 MB jar for one 54 KB table, so the desktop ships the table instead: the transform's
 * own rules from ICU4J 79.1 ([HantHans.RESOURCE]), run the way ICU runs them. HantHansTableTest checks the result
 * against ICU4J itself for every rule and every Han code point.
 */
internal actual fun traditionalToSimplified(text: String): String {
    if (!containsHan(text)) return text
    return HantHans.apply(text)
}

/**
 * ICU's rule-based transliteration for a rule set of plain `source > target;` rules: at each position the first rule
 * (in the file's order) whose source matches there is applied and the position moves past it; else the character is
 * kept. ICU tries rules in their order too, and the phrase rules come before the characters they start with.
 */
internal object HantHans {
    const val RESOURCE = "/com/gpo/yoin/shared/data/lyrics/hant-hans.txt"

    /** The rules by their source's first code point, in the file's order; empty when the resource can't be read. */
    private val rules: Map<Int, List<Pair<String, String>>> by lazy { parse(readResource()) }

    private fun readResource(): String =
        HantHans::class.java.getResourceAsStream(RESOURCE)?.use { it.readBytes().decodeToString() }.orEmpty()

    fun parse(text: String): Map<Int, List<Pair<String, String>>> {
        val out = LinkedHashMap<Int, MutableList<Pair<String, String>>>()
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            val arrow = line.indexOf(" > ")
            if (arrow <= 0 || !line.endsWith(";")) return@forEach
            val source = line.substring(0, arrow)
            val target = line.substring(arrow + 3, line.length - 1)
            out.getOrPut(source.codePointAt(0)) { mutableListOf() } += source to target
        }
        return out
    }

    fun apply(text: String): String {
        val table = rules
        if (table.isEmpty()) return text
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val rule = table[cp]?.firstOrNull { (source, _) -> text.startsWith(source, i) }
            if (rule != null) {
                out.append(rule.second)
                i += rule.first.length
            } else {
                out.appendCodePoint(cp)
                i += Character.charCount(cp)
            }
        }
        return out.toString()
    }
}
