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

    /** So many rows part title and artist with a bar before another's 1 is one, too. */
    private const val BARRED = 2
    private const val BARS = "|｜"

    /** A bar read as a 1: a word begins right behind it, and it goes with nothing before it ("白い昼1Grey Heron", "Citron 1水野ハル"). */
    private val BAR_AS_ONE = Regex("""(?:(?<=\s)|(?<=[\u3041-\u30FF\u3400-\u9FFF\uAC00-\uD7AF]))1(?=[A-Z\u3041-\u30FF\u3400-\u9FFF\uAC00-\uD7AF])""")

    /** A row's number, and where its name begins (null: the number stands alone). */
    private class Place(val number: Int, val nameAt: Int?)

    /** "1 …", "1…", "01. …", "#1 …", "1位 …"; not "1:02", "1.5万", "1st". */
    private val PLACE = Regex("""^\s*(?:#|＃|No\.?\s?)?([0-9０-９]{1,3})(?:\s*[.．、)）](?![0-9０-９])|[位위](?=\s|$))?\s*""", RegexOption.IGNORE_CASE)
    private val NOT_A_NAME = Regex("""^(?:[0-9０-９:：,，%/\-]|\.\d|(?:st|nd|rd|th)\b)""", RegexOption.IGNORE_CASE)

    /** A chart's rows: which of its lines hold their titles, and who sings each when it says so on a line of its own. */
    class Chart(val lines: List<OcrLine>, val rows: Map<Int, Int?>)

    /** [lines] without their places; the same lines, in the same order. */
    fun dropped(lines: List<OcrLine>): List<OcrLine> = chart(lines).lines

    /** [dropped], and the rows the places stood at. */
    fun chart(lines: List<OcrLine>): Chart {
        val cut = HashMap<Int, Int>()
        val rows = LinkedHashMap<Int, Int?>()
        val barred = HashMap<Int, String>()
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
            run.forEachIndexed { n, (i, place) ->
                val (title, artist) = rowOf(lines, i, place, above = run.getOrNull(n - 1)?.first, below = run.getOrNull(n + 1)?.first) ?: return@forEachIndexed
                rows[title] = artist
            }
            val names = run.mapNotNull { (i, place) -> place.nameAt?.let { i to lines[i].text.substring(it) } }
            if (names.count { (_, text) -> text.any { it in BARS } } >= BARRED) {
                names.forEach { (i, text) -> if (text.none { it in BARS }) BAR_AS_ONE.find(text)?.let { barred[i] = text.replaceRange(it.range, " | ") } }
            }
        }
        if (cut.isEmpty()) return Chart(lines, rows)
        return Chart(lines.mapIndexed { i, line -> cut[i]?.let { line.copy(text = barred[i] ?: line.text.substring(it)) } ?: line }, rows)
    }

    /**
     * The title's line of the row whose place is on line [at], and its artist's, if one stands under the title: beside a
     * place that stands alone, or behind one on the same line.
     */
    private fun rowOf(lines: List<OcrLine>, at: Int, place: Place, above: Int?, below: Int?): Pair<Int, Int?>? {
        val here = lines[at]
        val from = above?.let { (lines[it].centerY + here.centerY) / 2 } ?: (here.top - here.height * 1.5f)
        val height = below?.let { lines[it].centerY - here.centerY } ?: above?.let { here.centerY - lines[it].centerY } ?: return null
        val beside = lines.indices.filter { it != at && lines[it].centerY >= from && lines[it].left >= here.right && lines[it].centerY < here.centerY + height * .6f }
        val title = if (place.nameAt != null) at else beside.minWithOrNull(compareBy({ lines[it].top }, { lines[it].left })) ?: return null
        val big = lines[title]
        val artist = lines.indices.filter { i ->
            val l = lines[i]
            i != title && i != at && l.top >= big.centerY && l.centerY < here.centerY + height * .8f && l.left <= big.left + big.height * 3 && l.right > big.left &&
                l.height <= big.height * 1.05f && !ImageNoise.isNoise(l.text)
        }.minByOrNull { lines[it].top }
        return title to artist
    }

    /** The row under [above] in [first]'s column that is in place [number]. */
    private fun next(lines: List<OcrLine>, first: Int, above: Int, number: Int): Pair<Int, Place>? {
        val below = (above + 1..lines.lastIndex).filter { lines[it].top > lines[above].centerY && inColumn(lines[first], lines[it]) }
        below.forEach { i -> placeOf(lines[i].text)?.takeIf { it.number == number }?.let { return i to it } }
        // "37 rings": third, "7 rings". Only where the next place comes after it.
        val digits = number.toString()
        val after = below.indexOfFirst { placeOf(lines[it].text)?.number == number + 1 }
        val i = below.take(maxOf(after, 0)).firstOrNull { i ->
            lines[i].text.trimStart().let { it.startsWith(digits) && it.getOrNull(digits.length)?.isDigit() == true }
        } ?: return null
        return i to Place(number, lines[i].text.indexOf(digits) + digits.length)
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
