package com.gpo.yoin.ui.nowplaying.focusink

/*
 * Lyric line layout for Focus v15 (the prototype's `buildAtlas` wrap): lines wrap at the CURRENT
 * line's size and weight, so a line keeps the same rows when it shrinks back to the rest size.
 * Pure Kotlin, JVM-tested.
 */

/** Portrait phones keep the same 7:8 rest/current ratio (18.2 / 20.8 sp). */
fun focusActiveSize(columnWidthDp: Float, portraitPhone: Boolean = false): Double = when {
    portraitPhone -> 20.8
    columnWidthDp < FocusPhoneColumnDp -> FocusInkParams.FsActive * FocusPhoneTypeScale
    else -> FocusInkParams.FsActive
}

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
 * The prototype's greedy wrap: words where the text has spaces, else characters. One addition: a
 * single word wider than the column is broken into characters too (the prototype let a long
 * space-free CJK run overflow).
 */
fun focusWrap(text: String, maxWidthDp: Float, measure: FocusTextMeasure): List<String> {
    val hasSpace = text.any { it.isWhitespace() }
    val tokens = if (hasSpace) splitKeepingSpaces(text) else codePoints(text)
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
        if (hasSpace && w.isNotBlank() && measure.widthDp(w) > maxWidthDp) codePoints(w).forEach(::push) else push(w)
    }
    rows += cur.trim()
    // A short word stranded on the last row: break the lines again, evenly, over the same number of rows.
    if (rows.size >= 2 && hasSpace && rows.last().none { it.isWhitespace() } && measure.widthDp(rows.last()) < maxWidthDp * .35f) {
        // only the rows broken at a space: a break inside a word that needed character wrapping stays
        val end = text.trimEnd()
        var from = rows.lastIndex
        var tail = rows.last()
        while (from > 0 && end.endsWith(rows[from - 1] + " " + tail)) tail = rows[--from] + " " + tail
        if (from < rows.lastIndex) {
            val even = evenRows(tail.split(' '), rows.size - from, maxWidthDp, measure)
            for (i in even.indices) rows[from + i] = even[i]
        }
    }
    return rows
}

/**
 * [words] over exactly [count] rows, none wider than [maxWidthDp], as even as they go (the least sum of squared
 * widths). Evening only the last two rows took words from the middle one: a long row, a short one, a long one.
 */
private fun evenRows(words: List<String>, count: Int, maxWidthDp: Float, measure: FocusTextMeasure): List<String> {
    val n = words.size
    val cost = Array(n) { i ->
        FloatArray(n + 1) { j ->
            if (j <= i) {
                Float.POSITIVE_INFINITY
            } else {
                val w = measure.widthDp(words.subList(i, j).joinToString(" "))
                if (w > maxWidthDp) Float.POSITIVE_INFINITY else w * w
            }
        }
    }
    // best[r][j]: the first j words over r rows; cut[r][j]: where the last of them starts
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
    if (best[count][n].isInfinite()) return emptyList()
    val out = ArrayList<String>(count)
    var j = n
    for (r in count downTo 1) {
        val i = cut[r][j]
        out += words.subList(i, j).joinToString(" ")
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

/** Lines that need the bold (current-size) glyphs: the current one, the one just sung, the next. */
fun focusBoldWindow(current: Int, lineCount: Int): IntRange =
    (current - 1).coerceAtLeast(0)..(current + 2).coerceAtMost(lineCount - 1)
