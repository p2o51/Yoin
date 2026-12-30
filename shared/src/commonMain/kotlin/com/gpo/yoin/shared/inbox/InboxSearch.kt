package com.gpo.yoin.shared.inbox

import com.gpo.yoin.shared.search.FoldedText
import com.gpo.yoin.shared.search.MatchStrength
import com.gpo.yoin.shared.search.SearchFragment
import com.gpo.yoin.shared.search.SearchQuery

/*
 * Searching the Inbox (YOI-97): what was kept (title, artist, album, where it came from) and the words read off its
 * pictures, so a word seen in a screenshot finds the screenshot. Android keeps the words in a full-text index (Room
 * FTS4, `inbox_image_words`) and asks it with [InboxWords.ftsMatch]; the desktop holds its few entries in memory and
 * asks [InboxWords.matches]. Both read the text the same way, so both find the same pictures.
 *
 * The words are folded as Library's search folds them ([FoldedText]: case, width, Latin accents, simplified and
 * traditional Chinese, apostrophes). Android's index holds folded words, so a change of the fold wants its stored ones
 * worked out again (`InboxDao.refreshImageWords`).
 *
 * Chinese, Japanese and Korean are written without spaces between words, so each of their characters is a word of its
 * own and a query in them is a phrase of characters side by side ("晴天" finds "周杰伦的晴天"). Other words are matched
 * from their start ("bohem" finds "Bohemian"; "amour" finds "l'amour"), every word of the query somewhere in the text.
 */
object InboxWords {

    /** The words of [text] as the index keeps them: folded, one space between words, each CJK character a word. */
    fun document(text: String?): String = tokens(text.orEmpty()).joinToString(" ")

    /**
     * An FTS4 `MATCH` for [query] over [document]s: each of its words a quoted phrase (its last Latin word a prefix),
     * all of them required. Null when the query has no words (only marks), which matches nothing.
     */
    fun ftsMatch(query: String): String? {
        val phrases = phrases(query)
        if (phrases.isEmpty()) return null
        return phrases.joinToString(" ") { phrase ->
            phrase.parts.mapIndexed { i, part ->
                if (i == phrase.parts.lastIndex && phrase.prefix) "$part*" else part
            }.joinToString(" ", prefix = "\"", postfix = "\"")
        }
    }

    /** Whether [text] holds every word of [query], as [ftsMatch] would find its [document]. */
    fun matches(query: String, text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val phrases = phrases(query)
        if (phrases.isEmpty()) return false
        val words = tokens(text)
        return phrases.all { it.isIn(words) }
    }

    /** Whether the words of [query] are all found across [fields] together (a title word and an artist word, say). */
    fun matchesAny(query: String, vararg fields: String?): Boolean {
        val phrases = phrases(query)
        if (phrases.isEmpty()) return false
        val each = fields.filterNotNull().filter(String::isNotBlank).map(::tokens)
        return phrases.all { phrase -> each.any(phrase::isIn) }
    }

    /**
     * The line of [text] that [query] was found in, cut to about [maxChars] round the hit, with the hit to highlight
     * (empty when the words met only as separate words). Null when no line holds the query.
     */
    fun snippet(query: String, text: String?, maxChars: Int = SNIPPET_MAX_CHARS): SearchFragment? {
        if (text.isNullOrBlank()) return null
        val lines = text.lines().filter(String::isNotBlank)
        val phrases = phrases(query)
        if (phrases.isEmpty()) return null
        // The whole query inside one line, as typed: the best one to show.
        val whole = SearchQuery(query)
        for (line in lines) {
            val hit = whole.match(line)
            if (hit.strength != MatchStrength.None) return cut(line, hit.originalRange, maxChars)
        }
        // Else the first line holding one of its words, that word lit.
        val line = lines.firstOrNull { l -> tokens(l).let { words -> phrases.any { it.isIn(words) } } } ?: return null
        for (phrase in phrases) {
            val part = SearchQuery(phrase.parts.joinToString(""))
            val hit = part.match(line)
            if (hit.strength != MatchStrength.None) return cut(line, hit.originalRange, maxChars)
        }
        val flat = line.trim()
        return SearchFragment(if (flat.length > maxChars) flat.take(maxChars).trimEnd() + "…" else flat, IntRange.EMPTY)
    }

    /**
     * [line] cut to [maxChars] with the hit [range] near its start (a few characters before it), so the hit shows even
     * when the caption has room for only a line or two; an ellipsis where it was cut.
     */
    private fun cut(line: String, hit: IntRange, maxChars: Int): SearchFragment {
        val pad = line.length - line.trimStart().length
        val flat = line.replace('\t', ' ').trim()
        val range = if (hit.isEmpty()) hit else (hit.first - pad)..(hit.last - pad)
        if (range.isEmpty() || range.first < 0 || range.last >= flat.length) {
            return SearchFragment(if (flat.length > maxChars) flat.take(maxChars).trimEnd() + "…" else flat, IntRange.EMPTY)
        }
        var start = (range.first - SNIPPET_LEAD_CHARS).coerceAtLeast(0)
        if (start > 0 && flat[start].isLowSurrogate()) start--
        // Never in the middle of a spaced word ("…mian Rhapsody"): on to the next word, or back to the hit's own.
        if (start > 0 && isWordChar(flat[start - 1]) && isWordChar(flat[start])) {
            val next = flat.indexOf(' ', start).let { if (it < 0) -1 else it + 1 }
            start = if (next in 1..range.first) next else wordStart(flat, minOf(start, range.first))
        }
        var end = maxOf(range.last + 1, start + maxChars).coerceAtMost(flat.length)
        if (end < flat.length && flat[end - 1].isHighSurrogate()) end--
        // Nor ending in one, where a space before it leaves the hit whole.
        if (end < flat.length && isWordChar(flat[end - 1]) && isWordChar(flat[end])) {
            val space = flat.lastIndexOf(' ', end - 1)
            if (space > range.last) end = space
        }
        val lead = if (start > 0) "…" else ""
        val tail = if (end < flat.length) "…" else ""
        val offset = lead.length - start
        return SearchFragment(lead + flat.substring(start, end) + tail, (range.first + offset)..(range.last + offset))
    }

    /** A letter or digit of a spaced script (Latin, Cyrillic…): a word goes on across it. */
    private fun isWordChar(c: Char): Boolean = c.isLetterOrDigit() && !isSpaceless(c.code)

    /** Where the spaced word holding [at] starts. */
    private fun wordStart(text: String, at: Int): Int {
        var i = at
        while (i > 0 && isWordChar(text[i - 1])) i--
        return i
    }

    /** How much of a line a snippet keeps before the hit. */
    private const val SNIPPET_LEAD_CHARS = 8

    /** A snippet's longest text: a line under a picture in the scrapbook. */
    const val SNIPPET_MAX_CHARS = 36

    // ── Words ──────────────────────────────────────────────────────────────────────────────────────

    /** A query word: its [parts] side by side, the last one a prefix when it is a Latin (spaced) word. */
    private class Phrase(val parts: List<String>, val prefix: Boolean) {
        fun isIn(words: List<String>): Boolean {
            if (parts.isEmpty() || words.size < parts.size) return false
            for (start in 0..words.size - parts.size) {
                var all = true
                for (j in parts.indices) {
                    val word = words[start + j]
                    val part = parts[j]
                    val ok = if (j == parts.lastIndex && prefix) word.startsWith(part) else word == part
                    if (!ok) {
                        all = false
                        break
                    }
                }
                if (all) return true
            }
            return false
        }
    }

    private fun phrases(query: String): List<Phrase> =
        FoldedText.of(query).text.split(' ').mapNotNull { piece ->
            val parts = words(piece)
            if (parts.isEmpty()) return@mapNotNull null
            Phrase(parts, prefix = !isSpaceless(parts.last().codePointAtStart()))
        }

    /** The words of [text] to be found: its own, then what follows an apostrophe inside one (l'amour: lamour, amour). */
    internal fun tokens(text: String): List<String> {
        val own = words(FoldedText.of(text).text)
        val after = ArrayList<String>()
        for (i in 1 until text.length - 1) {
            if (!FoldedText.isApostrophe(text[i]) || !isWordChar(text[i - 1]) || !isWordChar(text[i + 1])) continue
            var end = i + 1
            while (end < text.length && !text[end].isWhitespace()) end++
            after += words(FoldedText.of(text.substring(i + 1, end)).text)
        }
        return if (after.isEmpty()) own else own + after
    }

    /**
     * [folded] text cut into words: a run of letters and digits is one word, a CJK character is a word of its own
     * (its combining marks with it: か + ゛), anything else between words. What SQLite's simple tokenizer then reads
     * back word for word.
     */
    private fun words(folded: String): List<String> {
        val words = ArrayList<String>()
        val word = StringBuilder()
        var lastWasSpaceless = false
        var i = 0
        while (i < folded.length) {
            val cp = codePointAt(folded, i)
            val width = if (cp > 0xFFFF) 2 else 1
            val piece = folded.substring(i, i + width)
            when {
                isMark(cp) -> when {
                    word.isNotEmpty() -> word.append(piece)
                    lastWasSpaceless && words.isNotEmpty() -> words[words.lastIndex] = words.last() + piece
                }
                isSpaceless(cp) -> {
                    if (word.isNotEmpty()) words += word.toString().also { word.clear() }
                    words += piece
                    lastWasSpaceless = true
                }
                isWordChar(cp, piece) -> {
                    word.append(piece)
                    lastWasSpaceless = false
                }
                else -> {
                    if (word.isNotEmpty()) words += word.toString().also { word.clear() }
                    lastWasSpaceless = false
                }
            }
            i += width
        }
        if (word.isNotEmpty()) words += word.toString()
        return words
    }

    private fun String.codePointAtStart(): Int = codePointAt(this, 0)

    private fun codePointAt(text: String, index: Int): Int {
        val high = text[index]
        if (high.isHighSurrogate() && index + 1 < text.length) {
            val low = text[index + 1]
            if (low.isLowSurrogate()) return ((high.code - 0xD800) shl 10) + (low.code - 0xDC00) + 0x10000
        }
        return high.code
    }

    private fun isMark(cp: Int): Boolean =
        cp <= 0xFFFF && cp.toChar().category.let { it == CharCategory.NON_SPACING_MARK || it == CharCategory.COMBINING_SPACING_MARK }

    private fun isWordChar(cp: Int, piece: String): Boolean =
        if (cp > 0xFFFF) true else piece[0].isLetterOrDigit()

    /** Han, kana and Hangul: scripts written without spaces between words. */
    internal fun isSpaceless(cp: Int): Boolean =
        cp in 0x3040..0x30FF && cp != 0x30FB || // Hiragana, Katakana (the middle dot ・ only separates)
            cp in 0x31F0..0x31FF || // Katakana extensions
            cp in 0x3400..0x4DBF || // CJK Extension A
            cp in 0x4E00..0x9FFF || // CJK Unified Ideographs
            cp in 0xF900..0xFAFF || // CJK Compatibility Ideographs
            cp in 0x1100..0x11FF || // Hangul Jamo
            cp in 0x3130..0x318F || // Hangul Compatibility Jamo
            cp in 0xAC00..0xD7A3 || // Hangul syllables
            cp in 0x20000..0x3FFFF // CJK Extensions B…
}
