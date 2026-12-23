package com.gpo.yoin.ui.nowplaying.focusink

/*
 * Lyric line layout for Focus v15 (the prototype's `buildAtlas` wrap): lines wrap at the CURRENT
 * line's size and weight, so a line keeps the same rows when it shrinks back to the rest size.
 * Pure Kotlin, JVM-tested.
 */

/**
 * The current line's type size (sp); the rest keep 7:8 of it (a portrait phone: 18.2 / 20.8 sp). Beside a cover
 * the lyrics have only the window's height: in a short window ([twoColumnHeightDp], NaN = one column) the type
 * follows it, and comes up to its usual size by [FocusShortWindowDp], so a window dragged across it never jumps.
 */
fun focusActiveSize(columnWidthDp: Float, portraitPhone: Boolean = false, twoColumnHeightDp: Float = Float.NaN): Double {
    val usual = when {
        portraitPhone -> 20.8
        columnWidthDp < FocusPhoneColumnDp -> FocusInkParams.FsActive * FocusPhoneTypeScale
        else -> FocusInkParams.FsActive
    }
    if (twoColumnHeightDp.isNaN() || twoColumnHeightDp >= FocusShortWindowDp) return usual
    val short = maxOf(twoColumnHeightDp * FocusShortTypeShare, FocusShortTypeMin)
    val up = usual - (FocusShortWindowDp - twoColumnHeightDp) * FocusShortTypeRise
    return maxOf(short, up).coerceAtMost(usual)
}

/**
 * The song title's size (dp) over the lyrics of a short window, where it is set at [usualDp]: a touch under
 * [lyricDp], the line being sung, so the lyrics lead. Like them it is back to its usual size by [FocusShortWindowDp].
 */
fun focusShortTitleSize(usualDp: Float, lyricDp: Float, windowHeightDp: Float): Float {
    if (lyricDp.isNaN() || windowHeightDp >= FocusShortWindowDp) return usualDp
    val up = usualDp - (FocusShortWindowDp - windowHeightDp) * FocusShortTypeRise.toFloat()
    return maxOf(lyricDp * FocusShortTitleShare, up).coerceAtMost(usualDp)
}

private const val FocusShortTitleShare = 0.95f

/** Below this height (dp) a two-column window's lyrics are set smaller. */
const val FocusShortWindowDp = 480f

/** …to this share of the height (sp per dp), and no smaller than [FocusShortTypeMin] sp. */
private const val FocusShortTypeShare = 0.05
private const val FocusShortTypeMin = 17.0

/** The last stretch up to the usual size, sp per dp of height (the widest column's 25.6 sp from 440 dp on). */
private const val FocusShortTypeRise = 0.09

/** Narrower lyric columns than this (dp) are a phone's. */
const val FocusPhoneColumnDp = 420f

/** A phone column's type scale (iOS `FocusInkAtlasBuilder.activeSize`). */
const val FocusPhoneTypeScale = 0.875

/** Width of [text] in dp at the current line's size and weight. */
fun interface FocusTextMeasure {
    fun widthDp(text: String): Float
}

/** One lyric line laid out: its rows and its block size at the current size. */
data class FocusLineLayout(val rows: List<String>, val metric: FocusLineMetric)

/**
 * The prototype's greedy wrap: words where the text has spaces, else characters. Additions: a single word
 * wider than the column is broken into characters too (the prototype let a long space-free CJK run overflow);
 * between CJK characters a row neither starts with closing punctuation nor ends on an opening mark, and a
 * Latin word among them stays whole; and a short last row is evened out with the rows before it.
 */
fun focusWrap(text: String, maxWidthDp: Float, measure: FocusTextMeasure): List<String> {
    val hasSpace = text.any { it.isWhitespace() }
    fun pieces(word: String) = cjkUnits(word).flatMap { if (measure.widthDp(it) > maxWidthDp) codePoints(it) else listOf(it) }
    val tokens = if (hasSpace) splitKeepingSpaces(text) else pieces(text)
    val rows = ArrayList<String>()
    var cur = ""
    fun push(t: String) {
        val tr = cur + t
        if (measure.widthDp(tr.trim()) > maxWidthDp && cur.isNotBlank()) {
            rows += cur.trim()
            cur = t.trimStart()
        } else {
            cur = tr
        }
    }
    for (w in tokens) {
        if (hasSpace && w.isNotBlank() && measure.widthDp(w) > maxWidthDp) pieces(w).forEach(::push) else push(w)
    }
    rows += cur.trim()
    // A short word (or a character or two) stranded on the last row: break the lines again, evenly, over the
    // same number of rows.
    if (rows.size >= 2 && rows.last().none { it.isWhitespace() } && measure.widthDp(rows.last()) < maxWidthDp * .35f) {
        // only the rows broken at a space or between CJK characters: a break inside a word that needed
        // character wrapping stays
        val end = text.trimEnd()
        var from = rows.lastIndex
        var tail = rows.last()
        while (from > 0) {
            val before = rows[from - 1]
            tail = when {
                end.endsWith("$before $tail") -> "$before $tail"
                end.endsWith(before + tail) && (before.last().isCjk() || tail.first().isCjk()) -> before + tail
                else -> break
            }
            from--
        }
        if (from < rows.lastIndex) {
            val even = evenRows(tail, rows.size - from, maxWidthDp, measure)
            for (i in even.indices) rows[from + i] = even[i]
        }
    }
    return rows
}

/** Han, kana and their full-width punctuation: a row may break beside one. (Hangul breaks at its spaces.) */
private fun Char.isCjk(): Boolean = when (Character.UnicodeScript.of(code)) {
    Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> true
    else -> this in '\u3000'..'\u303F' || this in '\uFF00'..'\uFFEF' || this == 'ー' || isSurrogate()
}

/** No row starts with these: closing marks, and in Japanese the small kana and the long-vowel mark. */
private const val NoRowStart = "、。，．！？；：）」』】》〉〕］｝”’…‥・ー々ぁぃぅぇぉっゃゅょゎァィゥェォッャュョヮヵヶ,.!?;:)]}%~～"

/** No row ends on these. */
private const val NoRowEnd = "（「『【《〈〔［｛“‘([{"

/** A row may end here as a phrase does. */
private const val PhraseEnd = "、。，．！？；：）」』】》…,.!?;:"

/** [word] at the places a row may break in it: beside CJK characters, their punctuation kept to them. */
private fun cjkUnits(word: String): List<String> {
    if (word.none { it.isCjk() }) return if (word.isEmpty()) emptyList() else listOf(word)
    val out = ArrayList<String>()
    for (c in codePoints(word)) {
        val last = out.lastOrNull()
        val joins = last != null && (
            c[0] in NoRowStart || last.last() in NoRowEnd || (!c[0].isCjk() && !last.last().isCjk())
            )
        if (joins) out[out.lastIndex] = last + c else out += c
    }
    return out
}

/** How much a break inside a CJK phrase costs, as a share of the column: a comma close to the middle wins. */
private const val InnerBreak = 0.2f

/**
 * [text] over exactly [count] rows, none wider than [maxWidthDp], as even as they go (the least sum of squared
 * widths). Evening only the last two rows took words from the middle one: a long row, a short one, a long one.
 */
private fun evenRows(text: String, count: Int, maxWidthDp: Float, measure: FocusTextMeasure): List<String> {
    // each unit with the offset it starts at; a row is the text between two of them, trimmed
    val starts = ArrayList<Int>()
    var at = 0
    for (word in splitKeepingSpaces(text)) {
        if (word.isNotBlank()) {
            var o = at
            for (u in cjkUnits(word)) {
                starts += o
                o += u.length
            }
        }
        at += word.length
    }
    val n = starts.size
    fun row(i: Int, j: Int) = text.substring(starts[i], if (j < n) starts[j] else text.length).trim()
    val inner = (InnerBreak * maxWidthDp).let { it * it }
    val cost = Array(n) { i ->
        FloatArray(n + 1) { j ->
            if (j <= i) {
                Float.POSITIVE_INFINITY
            } else {
                val w = measure.widthDp(row(i, j))
                val before = if (j < n) text[starts[j] - 1] else ' '
                if (w > maxWidthDp) Float.POSITIVE_INFINITY else w * w + if (before.isWhitespace() || before in PhraseEnd) 0f else inner
            }
        }
    }
    // best[r][j]: the first j units over r rows; cut[r][j]: where the last of them starts
    val best = Array(count + 1) { FloatArray(n + 1) { Float.POSITIVE_INFINITY } }
    val cut = Array(count + 1) { IntArray(n + 1) }
    best[0][0] = 0f
    for (r in 1..count) {
        for (j in r..n) {
            for (i in r - 1 until j) {
                val c = best[r - 1][i] + cost[i][j]
                if (c < best[r][j]) {
                    best[r][j] = c
                    cut[r][j] = i
                }
            }
        }
    }
    if (n == 0 || best[count][n].isInfinite()) return emptyList()
    val out = ArrayList<String>(count)
    var j = n
    for (r in count downTo 1) {
        val i = cut[r][j]
        out += row(i, j)
        j = i
    }
    return out.asReversed()
}

private fun codePoints(s: String): List<String> {
    val out = ArrayList<String>(s.length)
    var i = 0
    while (i < s.length) {
        val n = Character.charCount(s.codePointAt(i))
        out += s.substring(i, i + n)
        i += n
    }
    return out
}

/** `text.split(/(\s+)/)`: words and the runs of space between them, in order. */
private fun splitKeepingSpaces(s: String): List<String> {
    val out = ArrayList<String>()
    val sb = StringBuilder()
    var space: Boolean? = null
    for (ch in s) {
        val isSpace = ch.isWhitespace()
        if (space != null && isSpace != space) {
            out += sb.toString()
            sb.setLength(0)
        }
        sb.append(ch)
        space = isSpace
    }
    if (sb.isNotEmpty()) out += sb.toString()
    return out
}

/** Lays out every line: rows at [maxWidthDp], block height rows × [activeSizeDp] × line height. */
fun focusLayoutLines(
    texts: List<String>,
    maxWidthDp: Float,
    activeSizeDp: Float,
    measure: FocusTextMeasure,
): List<FocusLineLayout> {
    val lh = activeSizeDp * FocusInkParams.LineHeight.toFloat()
    return texts.map { t ->
        val rows = focusWrap(t, maxWidthDp, measure)
        FocusLineLayout(rows, FocusLineMetric(heightDp = rows.size * lh, widthDp = rows.maxOf { measure.widthDp(it) }))
    }
}

/**
 * The lines the atlas must hold for a frame: everything drawn, plus the next line (it may glide in
 * before the rebuild lands).
 */
fun focusAtlasWindow(lines: List<FocusLineState>, lineCount: Int): IntRange {
    if (lines.isEmpty() || lineCount == 0) return IntRange.EMPTY
    val lo = lines.minOf { it.index }
    val hi = lines.maxOf { it.index } + 1
    return lo.coerceAtLeast(0)..hi.coerceAtMost(lineCount - 1)
}

/** The lines to have ready while the stack is carried to line [current]: those round it, and some to go on. */
fun focusCarriedWindow(current: Int, above: Int, below: Int, lineCount: Int): IntRange {
    val c = current.coerceIn(0, maxOf(0, lineCount - 1))
    return (c - above - CarriedMargin).coerceAtLeast(0)..(c + below + CarriedMargin).coerceAtMost(lineCount - 1)
}

private const val CarriedMargin = 2

/** Lines that need the bold (current-size) glyphs: the current one, the one just sung, the next. */
fun focusBoldWindow(current: Int, lineCount: Int): IntRange =
    (current - 1).coerceAtLeast(0)..(current + 2).coerceAtMost(lineCount - 1)
