package com.gpo.yoin.shared.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Searching the Inbox by the words read off its pictures (YOI-97): the index's words, its MATCH, and the same in memory. */
class InboxWordsTest {

    private val weibo = """
        下班路上随机到米津玄師的《さよーならまたいつか！》
        评论 128  转发 32
        Also try “Bohemian Rhapsody” by Queen.
    """.trimIndent()

    @Test
    fun should_cutCjkIntoCharacters_and_keepLatinWords() {
        assertEquals("周 杰 伦 的 晴 天 bohemian rhapsody", InboxWords.document("周杰伦的《晴天》 Bohemian-Rhapsody"))
        // Width and accents folded as Library's search folds them.
        assertEquals("bjork 2024", InboxWords.document("Ｂｊöｒｋ ２０２４"))
        // Traditional characters and split elisions stay as the index already stored on phones has them.
        assertEquals("周 杰 倫 don t", InboxWords.document("周杰倫 don't"))
        // A kana's voicing mark stays with it, so が is not か.
        assertTrue(InboxWords.matches("がとう", "ありがとう"))
        assertFalse(InboxWords.matches("か", "が"))
    }

    @Test
    fun should_findAWordFromThePicture_inEveryScript() {
        assertTrue(InboxWords.matches("晴天", "周杰伦的晴天"))
        assertTrue(InboxWords.matches("さよーなら", weibo))
        assertTrue(InboxWords.matches("米津", weibo))
        assertTrue(InboxWords.matches("bohem", weibo), "a Latin word from its start")
        assertTrue(InboxWords.matches("queen rhapsody", weibo), "every word, anywhere")
        assertTrue(InboxWords.matches("밤편지", "아이유의 ‘밤편지’"))
        assertFalse(InboxWords.matches("hemian", weibo), "not from the middle of a word")
        assertFalse(InboxWords.matches("晴天", "晴朗的天"), "CJK characters side by side")
        assertFalse(InboxWords.matches("queen lemon", weibo))
        assertFalse(InboxWords.matches("《》", weibo), "marks alone match nothing")
    }

    @Test
    fun should_askTheIndexWithPhrases_whereTheLastLatinWordIsAPrefix() {
        assertEquals("\"晴 天\"", InboxWords.ftsMatch("晴天"))
        assertEquals("\"bohem*\" \"queen*\"", InboxWords.ftsMatch("Bohem  QUEEN"))
        assertEquals("\"米 津 lemon*\"", InboxWords.ftsMatch("米津Lemon"))
        assertNull(InboxWords.ftsMatch(" 《》 "))
    }

    @Test
    fun should_matchAcrossFields_whenTheWordsAreSpreadOut() {
        assertTrue(InboxWords.matchesAny("lemon 米津", "Lemon", "米津玄師", null))
        assertFalse(InboxWords.matchesAny("lemon 宇多田", "Lemon", "米津玄師"))
    }

    @Test
    fun should_showTheLineTheWordWasOn_withTheWordLit() {
        val snippet = assertNotNull(InboxWords.snippet("bohemian", weibo))
        assertTrue(snippet.text.contains("Bohemian Rhapsody"), snippet.text)
        assertEquals("Bohemian", snippet.text.substring(snippet.highlight))
        val cjk = assertNotNull(InboxWords.snippet("晴天", "今天\n周杰伦的《晴天》真好听"))
        assertEquals("晴天", cjk.text.substring(cjk.highlight))
        assertNull(InboxWords.snippet("lemon", weibo))
        // A long line: the hit stays near the start (a caption shows a line or two), cut with ellipses.
        val long = "下班路上随机到米津玄師的《さよーならまたいつか！》，前奏一出来直接愣在地铁口。评论区说 YOASOBI 的《アイドル》也要补，今晚就循环这两首。"
        val near = assertNotNull(InboxWords.snippet("循环", long))
        assertEquals("循环", near.text.substring(near.highlight))
        assertTrue(near.text.startsWith("…"), near.text)
        assertTrue(near.highlight.first <= 9, near.text)
        val first = assertNotNull(InboxWords.snippet("米津", "  " + long))
        assertEquals("米津", first.text.substring(first.highlight))
        assertTrue(first.text.endsWith("…"), first.text)
    }

    @Test
    fun should_startAndEndTheSnippetOnAWordBoundary_inLatinText() {
        val line = "Tonight we listened to Bohemian Rhapsody by Queen on repeat until the neighbours knocked twice"
        val snippet = assertNotNull(InboxWords.snippet("queen", line))
        assertEquals("Queen", snippet.text.substring(snippet.highlight))
        assertTrue(snippet.text.startsWith("…"), snippet.text)
        // "…dy by Queen" would start mid-word: it starts on one.
        val afterLead = snippet.text.removePrefix("…")
        val at = line.indexOf(afterLead.removeSuffix("…"))
        assertTrue(at == 0 || line[at - 1] == ' ', snippet.text)
        val shown = afterLead.removeSuffix("…")
        val endAt = at + shown.length
        assertTrue(endAt == line.length || line[endAt] == ' ', snippet.text)
        // CJK has no spaces to snap to: it is cut where it falls.
        val cjk = assertNotNull(InboxWords.snippet("循环", "下班路上随机到米津玄師的歌前奏一出来直接愣在地铁口今晚就循环这两首"))
        assertEquals("循环", cjk.text.substring(cjk.highlight))
    }
}

