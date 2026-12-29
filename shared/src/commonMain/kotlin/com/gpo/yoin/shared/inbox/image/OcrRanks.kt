package com.gpo.yoin.shared.inbox.image

import kotlin.math.abs

/*
 * A chart's places read as part of its songs' names ("1 Paper Moonrise", "2踊る影法師"; YOI-226). A number alone says
 * nothing ("7 rings", "99 Luftballons"), so it is a place only where a column counts up: three of its rows or more
 * begin with consecutive numbers, from top to bottom.
 */
internal object OcrRanks {

    /** So many rows count up before their numbers are places. */
    private const val ROWS = 3

    /** A row's number, and where its name begins (null: the number stands alone). */
    private class Place(val number: Int, val nameAt: Int?)

    /** "1 …", "1…", "01. …", "#1 …", "1位 …"; not "1:02", "1.5万", "1st". */
    private val PLACE = Regex("""^\s*(?:#|＃|No\.?\s?)?([0-9０-９]{1,3})(?:\s*[.．、)）](?![0-9０-９])|[位위](?=\s|$))?\s*""", RegexOption.IGNORE_CASE)
    private val NOT_A_NAME = Regex("""^(?:[0-9０-９:：,，%/\-]|\.\d|(?:st|nd|rd|th)\b)""", RegexOption.IGNORE_CASE)

    /** [lines] without their places; the same lines, in the same order. */
    fun dropped(lines: List<OcrLine>): List<OcrLine> {
        val cut = HashMap<Int, Int>()
        val taken = HashSet<Int>()
        for (first in lines.indices) {
            if (first in taken) continue
            val start = placeOf(lines[first].text) ?: continue
            val run = arrayListOf(first to start)
            while (true) {
                val (at, place) = run.last()
                run += next(lines, first, at, place.number + 1) ?: break
            }
            if (run.size < ROWS) continue
            run.forEach { (i, place) ->
                taken += i
                place.nameAt?.let { cut[i] = it }
            }
        }
        if (cut.isEmpty()) return lines
        return lines.mapIndexed { i, line -> cut[i]?.let { line.copy(text = line.text.substring(it)) } ?: line }
    }

    /** The row under [above] in [first]'s column that is in place [number]. */
    private fun next(lines: List<OcrLine>, first: Int, above: Int, number: Int): Pair<Int, Place>? {
        val below = (above + 1..lines.lastIndex).filter { lines[it].top > lines[above].centerY && inColumn(lines[first], lines[it]) }
        below.forEach { i -> placeOf(lines[i].text)?.takeIf { it.number == number }?.let { return i to it } }
        // "37 rings": third, "7 rings". Only where the next place comes after it.
        val i = below.firstOrNull() ?: return null
        val glued = lines[i].text.trimStart()
        val digits = number.toString()
        val follows = below.drop(1).any { placeOf(lines[it].text)?.number == number + 1 }
        if (!follows || !glued.startsWith(digits) || glued.getOrNull(digits.length)?.isDigit() != true) return null
        return i to Place(number, lines[i].text.length - glued.length + digits.length)
    }

    private fun inColumn(a: OcrLine, b: OcrLine): Boolean = abs(a.left - b.left) <= maxOf(a.height, b.height)

    private fun placeOf(text: String): Place? {
        val m = PLACE.find(text) ?: return null
        val number = m.groupValues[1].map { it.digitToInt() }.fold(0) { n, d -> n * 10 + d }
        if (m.range.last == text.lastIndex) return Place(number, null)
        val name = text.substring(m.range.last + 1)
        // "3 7 rings" is a place and a name; "1:02" and "128 000" are neither.
        val apart = m.value.last().isWhitespace()
        if (!apart && NOT_A_NAME.containsMatchIn(name) || name.none(Char::isLetterOrDigit)) return null
        return Place(number, m.range.last + 1)
    }
}
