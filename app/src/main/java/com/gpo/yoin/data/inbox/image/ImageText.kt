package com.gpo.yoin.data.inbox.image

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/*
 * The text read off an Inbox image on the device (YOI-97): lines, each with where it sits in the picture (pixels of
 * the kept copy) and how tall its letters are. The layout is what tells a player's or share card's title (large)
 * from its artist (a little smaller, just below), and lets the opened image mark where a song was read.
 */

/** One line of text in the picture: [left]..[right] × [top]..[bottom] in the kept copy's pixels. */
@Serializable
data class OcrLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val height: Int get() = (bottom - top).coerceAtLeast(1)
    val width: Int get() = (right - left).coerceAtLeast(1)
    val centerY: Float get() = (top + bottom) / 2f

    /** How much of the smaller of the two boxes the other covers (0 apart, 1 one inside the other). */
    fun overlap(other: OcrLine): Float {
        val w = minOf(right, other.right) - maxOf(left, other.left)
        val h = minOf(bottom, other.bottom) - maxOf(top, other.top)
        if (w <= 0 || h <= 0) return 0f
        val smaller = minOf(width.toLong() * height, other.width.toLong() * other.height).coerceAtLeast(1)
        return (w.toLong() * h).toFloat() / smaller
    }
}

/** What was read off one picture: its lines in reading order. */
data class OcrText(val lines: List<OcrLine>) {
    /** The lines as plain text, one per line. */
    val text: String get() = lines.joinToString("\n") { it.text }

    val isEmpty: Boolean get() = lines.none { it.text.isNotBlank() }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val serializer = ListSerializer(OcrLine.serializer())

        fun encode(lines: List<OcrLine>): String = json.encodeToString(serializer, lines)

        fun decode(raw: String?): List<OcrLine> =
            raw?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()
    }
}

/**
 * The Chinese and the Japanese recognizer each read the whole picture (one recognizer reads one script well); this
 * keeps one reading of each line. Where both read the same place, the one with kana wins when either has kana (a
 * Japanese title read by the Chinese model loses its kana), else the Chinese one (it reads simplified Chinese and
 * Latin letters better). Lines only one model saw are kept. The result is in reading order: top to bottom, then left
 * to right for lines on the same row.
 */
object OcrMerge {
    /** Two boxes this much on top of each other are one line read twice. */
    private const val SAME_PLACE = 0.5f

    fun merge(chinese: List<OcrLine>, japanese: List<OcrLine>): List<OcrLine> {
        val taken = BooleanArray(japanese.size)
        val merged = ArrayList<OcrLine>(chinese.size + japanese.size)
        for (zh in chinese) {
            val twin = japanese.indices
                .filter { !taken[it] && japanese[it].overlap(zh) >= SAME_PLACE }
                .maxByOrNull { japanese[it].overlap(zh) }
            if (twin == null) {
                merged += zh
                continue
            }
            taken[twin] = true
            val ja = japanese[twin]
            merged += when {
                hasKana(ja.text) && !hasKana(zh.text) -> ja
                hasKana(zh.text) -> zh
                // Neither has kana: the Chinese model's, unless it read less of the line.
                zh.text.isBlank() -> ja
                else -> zh
            }
        }
        japanese.indices.filterNot { taken[it] }.forEach { merged += japanese[it] }
        return readingOrder(merged.filter { it.text.isNotBlank() })
    }

    /** Top to bottom; lines whose middles share a row, left to right. */
    fun readingOrder(lines: List<OcrLine>): List<OcrLine> {
        val byTop = lines.sortedBy { it.centerY }
        val rows = ArrayList<MutableList<OcrLine>>()
        for (line in byTop) {
            val row = rows.lastOrNull()
            val rowMid = row?.let { r -> r.sumOf { it.centerY.toDouble() } / r.size }
            val rowHeight = row?.let { r -> r.maxOf { it.height } }
            if (row != null && rowMid != null && rowHeight != null &&
                kotlin.math.abs(line.centerY - rowMid) < minOf(line.height, rowHeight) / 2.0
            ) {
                row += line
            } else {
                rows += mutableListOf(line)
            }
        }
        return rows.flatMap { row -> row.sortedBy { it.left } }
    }

    fun hasKana(text: String): Boolean = text.any { it in '぀'..'ヿ' && it != '・' && it != 'ー' }
}
