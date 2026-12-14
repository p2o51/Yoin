package com.gpo.yoin.ui.nowplaying.focusink

/*
 * Lyric line layout for Focus v15 (the prototype's `buildAtlas` wrap): lines wrap at the CURRENT
 * line's size and weight, so a line keeps the same rows when it shrinks back to the rest size.
 * Pure Kotlin, JVM-tested.
 */

/**
 * The current line's size (dp, before the font scale) for a lyric column [columnWidthDp]: [FocusInkParams.FsActive]
 * on a tablet's column; on a phone's (< 420 dp) × 0.875 (22.4 / 19.6), as iOS has it. YOI-70 (51): at 25.6 the
 * current line often wrapped to two rows on a phone while the next fit on one, and the lyrics jumped between them.
 */
fun focusActiveSize(columnWidthDp: Float): Double =
    FocusInkParams.FsActive * if (columnWidthDp < FocusPhoneColumnDp) FocusPhoneTypeScale else 1.0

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
    return rows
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
