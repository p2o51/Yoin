package com.gpo.yoin.shared.data.lyrics

import com.ibm.icu.text.Transliterator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The desktop's Traditional → Simplified ([traditionalToSimplified] on the JVM: ICU's rules shipped as a table) gives what
 * ICU4J's own `Traditional-Simplified` gives — the transform Android runs through android.icu. Every rule's source, every
 * Han code point one at a time, and running text. When ICU changes the transform, regenerate the table from
 * `Transliterator.getInstance("Traditional-Simplified").toRules(false)` (the resource's header says how it was made).
 */
class HantHansTableTest {
    private val icu = Transliterator.getInstance("Traditional-Simplified")

    private fun icu(text: String): String = synchronized(icu) { icu.transliterate(text) }

    @Test
    fun theTableIsTheTransformsOwnRules() {
        val shipped = HantHans.parse(
            HantHans::class.java.getResourceAsStream(HantHans.RESOURCE)!!.use { it.readBytes().decodeToString() },
        ).values.flatten()
        val current = HantHans.parse(icu.toRules(false)).values.flatten()
        assertEquals(current.size, shipped.size, "the table has as many rules as ICU4J's transform")
        assertEquals(current.toSet(), shipped.toSet())
    }

    @Test
    fun everyRuleAndEveryHanCharacterComeOutAsIcusDo() {
        val rules = HantHans.parse(icu.toRules(false)).values.flatten()
        val misses = rules.map { it.first }.filter { traditionalToSimplified(it) != icu(it) }
        assertTrue(misses.isEmpty(), "rules that differ from ICU4J: ${misses.take(10)}")
        val ranges = listOf(0x3400..0x4DBF, 0x4E00..0x9FFF, 0xF900..0xFAFF, 0x20000..0x2A6DF, 0x2A700..0x2EBEF)
        val chars = ranges.flatMap { r -> r.map { String(Character.toChars(it)) } }
        val differ = chars.filter { traditionalToSimplified(it) != icu(it) }
        assertTrue(differ.isEmpty(), "characters that differ from ICU4J: ${differ.take(10)}")
    }

    @Test
    fun runningTextComesOutAsIcusDoes() {
        val lines = listOf(
            "後來 臺灣 頭髮 乾燥 發現 著名 瞭解 鍾 鐘 麵包 裏 衝",
            "單于與鮮于在于飛 生薑 薑片",
            "雨愛 — 楊丞琳 (Live) feat. 周杰倫",
            "Ordinary words, no Han at all",
            "𠮷野家の歌詞と愛",
        )
        lines.forEach { assertEquals(icu(it), traditionalToSimplified(it), it) }
        assertEquals("雨爱", traditionalToSimplified("雨愛"))
    }
}
