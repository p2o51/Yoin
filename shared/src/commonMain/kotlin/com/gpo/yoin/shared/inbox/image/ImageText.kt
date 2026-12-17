package com.gpo.yoin.shared.inbox.image

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/*
 * The text read off an Inbox image on the device (YOI-97): lines, each with where it sits in the picture (pixels of
 * the kept copy) and how tall its letters are. The layout is what tells a player's or share card's title (large)
 * from its artist (a little smaller, just below), and lets the opened image mark where a song was read.
 */

/**
 * One line of text in the picture: [left]..[right] × [top]..[bottom] in the kept copy's pixels. [confidence] is the
 * recognizer's own (0..1), used only while merging the recognizers' readings and never stored.
 */
@Serializable
data class OcrLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    @Transient val confidence: Float = 1f,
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
 * The Chinese, Japanese and Korean recognizers each read the whole picture (one recognizer reads one script well);
 * this keeps one reading of each line. Where they read the same place, the one with kana wins when either has kana (a
 * Japanese title read by the Chinese model loses its kana); then a Korean reading with Hangul over one without, when
 * the Korean model is at least as sure of it (surer, over one with Han or kana) and the others didn't both read the line
 * as Chinese or Japanese; else the Chinese one (it reads simplified Chinese and Latin letters better). Lines only one model saw are kept. The result is in reading order: top to bottom, then left
 * to right for lines on the same row.
 */
object OcrMerge {
    /** Two boxes this much on top of each other are one line read twice. */
    private const val SAME_PLACE = 0.5f

    /**
     * One line list from the recognizers' readings of the same picture. Where two read the same place: the reading
     * with kana over one without (Japanese), then the one with Hangul over one without when the Korean model is as
     * sure (surer, over Han or kana) and the line isn't one the others read as Chinese or Japanese, else the Chinese
     * model's.
     */
    fun merge(chinese: List<OcrLine>, japanese: List<OcrLine>, korean: List<OcrLine> = emptyList()): List<OcrLine> {
        val withJapanese = overlay(chinese, japanese) { zh, ja ->
            when {
                hasKana(ja.text) && !hasKana(zh.text) -> ja
                hasKana(zh.text) -> zh
                // Neither has kana: the Chinese model's, unless it read less of the line.
                zh.text.isBlank() -> ja
                else -> zh
            }
        }
        val withKorean = overlay(withJapanese, korean) { base, ko ->
            // Only the Korean model writes Hangul, but it writes any line as Hangul ("在晴天 - 周杰伦" → "1커 - 몸☆1"). So
            // its reading never replaces a line the others both read as Chinese or Japanese (mostly Han or kana: the
            // script their own recognizers are for), nor a reading with Han or kana it isn't surer than (a tie, as
            // quantized or missing confidences give, keeps the other), nor wins with Hangul glued to digits or symbols.
            // Over Latin-letter shapes (the Chinese model's go at Hangul) as sure is enough.
            val others = listOfNotNull(twin(chinese, base), twin(japanese, base)).ifEmpty { listOf(base) }
            val theirScript = others.all { mostlyHanOrKana(it.text) }
            val surer = if (hasHan(base.text) || hasKana(base.text)) ko.confidence > base.confidence else ko.confidence >= base.confidence
            when {
                base.text.isBlank() -> ko
                hasHangul(ko.text) && !hasHangul(base.text) && !theirScript && surer && !ImageNoise.isGarbledHangul(ko.text) -> ko
                else -> base
            }
        }
        return readingOrder(withKorean.filter { it.text.isNotBlank() })
    }

    /** The line of [lines] read in [line]'s place (the most overlapping one), if any. */
    private fun twin(lines: List<OcrLine>, line: OcrLine): OcrLine? =
        lines.filter { it.overlap(line) >= SAME_PLACE }.maxByOrNull { it.overlap(line) }

    /** More than half of [text]'s letters are Han or kana: what the Chinese and Japanese recognizers read well. */
    fun mostlyHanOrKana(text: String): Boolean {
        val letters = text.filter(Char::isLetter)
        if (letters.isEmpty()) return false
        return letters.count { isHan(it) || hasKana(it.toString()) } * 2 > letters.length
    }

    fun hasHan(text: String): Boolean = text.any(::isHan)

    private fun isHan(c: Char): Boolean = c in '\u4E00'..'\u9FFF' || c in '\u3400'..'\u4DBF' || c in '\uF900'..'\uFAFF'

    /** [base]'s lines, each one [other] also read in the same place settled by [pick]; then [other]'s own. */
    private fun overlay(base: List<OcrLine>, other: List<OcrLine>, pick: (OcrLine, OcrLine) -> OcrLine): List<OcrLine> {
        val taken = BooleanArray(other.size)
        val merged = ArrayList<OcrLine>(base.size + other.size)
        for (line in base) {
            val twin = other.indices
                .filter { !taken[it] && other[it].overlap(line) >= SAME_PLACE }
                .maxByOrNull { other[it].overlap(line) }
            if (twin == null) {
                merged += line
                continue
            }
            taken[twin] = true
            merged += pick(line, other[twin])
        }
        other.indices.filterNot { taken[it] }.forEach { merged += other[it] }
        return merged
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

    fun hasHangul(text: String): Boolean = text.any { it in '가'..'힣' || it in 'ᄀ'..'ᇿ' || it in 'ㄱ'..'ㆎ' }
}
