package com.gpo.yoin.ui.inbox.image

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.gpo.yoin.data.inbox.image.ImagePlace
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.WordTile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/*
 * Where the words are on the picture. The recognizer's boxes are kept by the line; a word's place in its line is worked
 * out from how wide its letters are.
 */

/** Part of [line] ([start] until [end] in it). */
internal data class LineSpan(val line: Int, val start: Int, val end: Int)

/** [rect] turned [tilt] degrees clockwise about its middle: the picture was taken at an angle. */
internal data class TiltedBox(val rect: Rect, val tilt: Float = 0f) {
    val center: Offset get() = rect.center
}

/** A word that can be picked: tile [index], in the picture's own px, [corner] its corners' radius, [tilt] as in [TiltedBox]. */
internal data class WordSpot(val index: Int, val text: String, val box: Rect, val corner: Float, val tilt: Float = 0f)

/** How wide [c] is against a full-width one. */
private fun widthOf(c: Char): Float = when {
    c.isWhitespace() -> if (c == '\u3000') 1f else .3f
    c in "iljtfrI.,:;'|!()[]" -> .34f
    c in "mwMW@%" -> .84f
    c.isLowSurrogate() -> 0f
    c.code < 0x2E80 -> if (c.isUpperCase()) .66f else .54f
    c.code in 0xFF61..0xFFDC -> .5f
    else -> 1f
}

/** Whether [line] runs down the picture. */
private fun runsDown(line: OcrLine): Boolean =
    line.text.trim().length > 1 && line.height > line.width * 1.8f && line.text.any { it.isLetter() && widthOf(it) == 1f }

/** How far [line] leans, in degrees; 0 when it hardly does, and when it is not a line across the picture. */
internal fun tiltOf(line: OcrLine): Float = line.angle.takeIf { abs(it) in 1f..30f && !runsDown(line) } ?: 0f

/** How high the letters of [line] are: its box stands upright around it, and is higher when it leans. */
private fun lettersOf(line: OcrLine): Float {
    val tilt = tiltOf(line)
    if (runsDown(line)) return line.width.toFloat()
    if (tilt == 0f) return line.height.toFloat()
    val sin = sin(abs(tilt) * PI.toFloat() / 180)
    val cos = cos(tilt * PI.toFloat() / 180)
    return ((line.height * cos - line.width * sin) / (cos * cos - sin * sin)).coerceIn(line.height * .2f, line.height.toFloat())
}

/** The box from [start] to [end] of [line] (the picture's px), to be turned by [tiltOf] it. */
internal fun boxOf(line: OcrLine, start: Int, end: Int): Rect {
    val all = line.text.sumOf { widthOf(it).toDouble() }.toFloat()
    if (all <= 0f) return Rect(line.left.toFloat(), line.top.toFloat(), line.right.toFloat(), line.bottom.toFloat())
    fun share(until: Int) = line.text.take(until).sumOf { widthOf(it).toDouble() }.toFloat() / all
    val from = share(start.coerceIn(0, line.text.length))
    val to = share(end.coerceIn(0, line.text.length))
    val tilt = tiltOf(line)
    if (tilt != 0f) {
        val sin = sin(tilt * PI.toFloat() / 180)
        val cos = cos(tilt * PI.toFloat() / 180)
        val high = lettersOf(line)
        val long = (line.width - high * abs(sin)) / cos
        val along = ((from + to) / 2 - .5f) * long
        val x = (line.left + line.right) / 2f + along * cos
        val y = line.centerY + along * sin
        val half = (to - from) * long / 2
        return Rect(x - half, y - high / 2, x + half, y + high / 2)
    }
    return if (runsDown(line)) {
        Rect(line.left.toFloat(), line.top + line.height * from, line.right.toFloat(), line.top + line.height * to)
    } else {
        Rect(line.left + line.width * from, line.top.toFloat(), line.left + line.width * to, line.bottom.toFloat())
    }
}

/** Where each line begins in the text (the lines, one after the other). */
private fun starts(lines: List<OcrLine>): IntArray {
    val at = IntArray(lines.size)
    var sum = 0
    lines.forEachIndexed { i, line ->
        at[i] = sum
        sum += line.text.length + 1
    }
    return at
}

/** [tiles] on the picture, each with a little air, never into the next one's. */
internal fun wordSpots(lines: List<OcrLine>, tiles: List<WordTile>): List<WordSpot> {
    val starts = starts(lines)
    val boxes = tiles.map { tile -> lines.getOrNull(tile.line)?.let { boxOf(it, tile.start - starts[tile.line], tile.end - starts[tile.line]) } }
    return tiles.mapIndexedNotNull { i, tile ->
        val box = boxes[i] ?: return@mapIndexedNotNull null
        val line = lines[tile.line]
        val down = runsDown(line)
        val letter = lettersOf(line)
        fun gap(other: Int): Float {
            val next = boxes.getOrNull(other)?.takeIf { tiles[other].line == tile.line } ?: return letter * .16f
            val apart = if (down) maxOf(next.top - box.bottom, box.top - next.bottom) else maxOf(next.left - box.right, box.left - next.right)
            // Side by side they part by a hair, so each reads as one.
            return if (apart < letter * .06f) -letter * .03f else minOf(apart / 2 - letter * .03f, letter * .16f)
        }
        val before = gap(i - 1)
        val after = gap(i + 1)
        val across = letter * .08f
        val spot = if (down) {
            Rect(box.left - across, box.top - before, box.right + across, box.bottom + after)
        } else {
            Rect(box.left - before, box.top - across, box.right + after, box.bottom + across)
        }
        WordSpot(tile.index, tile.text, spot, letter * .28f, tiltOf(line))
    }
}

/** The word under ([x], [y]) (the picture's px), or the nearest within [reach]. */
internal fun wordAt(spots: List<WordSpot>, x: Float, y: Float, reach: Float): WordSpot? = spots
    .map { it to distance(TiltedBox(it.box, it.tilt), x, y) }
    .filter { it.second <= reach }
    .minByOrNull { it.second }
    ?.first

/** How far ([x], [y]) is from [box]; 0 inside it. */
internal fun distance(box: TiltedBox, x: Float, y: Float): Float {
    val turned = -box.tilt * PI.toFloat() / 180
    val fromX = x - box.center.x
    val fromY = y - box.center.y
    val dx = maxOf(abs(fromX * cos(turned) - fromY * sin(turned)) - box.rect.width / 2, 0f)
    val dy = maxOf(abs(fromX * sin(turned) + fromY * cos(turned)) - box.rect.height / 2, 0f)
    return hypot(dx, dy)
}

/** Where [name] is in [text], marks, spaces and case aside. */
private fun find(text: String, name: String): IntRange? {
    val at = text.indices.filter { text[it].isLetterOrDigit() }
    val read = at.map { text[it].lowercaseChar() }.joinToString("")
    val want = name.filter(Char::isLetterOrDigit).lowercase()
    if (want.isEmpty()) return null
    val i = read.indexOf(want)
    if (i < 0) return null
    // What a title ends on is part of it ("…！").
    var last = at[i + want.length - 1]
    while (last + 1 < text.length && text[last + 1] in "!！?？…~～") last++
    return at[i]..last
}

/** Between a title and its artist there is no more than this ("title - artist", "title" by artist). */
private const val BetweenNames = 6

/**
 * Where a song's name is written: [title] (with [artist], when it stands beside it) in the lines it was read from
 * ([at]). A word between the two is neither's: they are two places then. A title broken over lines has them all; one the
 * lines don't spell out as it was read, its whole lines. Named at two places, it is marked at both.
 */
internal fun nameSpans(lines: List<OcrLine>, at: List<Int>, title: String, artist: String?): List<LineSpan> =
    writtenSpans(lines, at, title, artist).ifEmpty { at.distinct().filter { it in lines.indices }.map { LineSpan(it, 0, lines[it].text.length) } }

/** [nameSpans], only where the lines do spell it out. */
private fun writtenSpans(lines: List<OcrLine>, at: List<Int>, title: String, artist: String?): List<LineSpan> {
    val own = at.distinct().filter { it in lines.indices }
    val broken = brokenSpans(lines, own.sorted(), title)
    val whole = title.filter(Char::isLetterOrDigit).lowercase()
    val written = (own.filter { i -> broken.none { it.line == i } }.ifEmpty { if (own.isEmpty()) lines.indices.toList() else emptyList() }).map { i ->
        val text = lines[i].text
        val name = find(text, title)
        if (name == null) {
            val part = text.filter(Char::isLetterOrDigit).lowercase()
            return@map if (own.isNotEmpty() && part.length > 1 && part in whole) listOf(LineSpan(i, 0, text.length)) else emptyList()
        }
        val by = artist?.let { find(text, it) }
        val between = when {
            by == null -> null
            by.first > name.last -> name.last + 1..<by.first
            name.first > by.last -> by.last + 1..<name.first
            else -> null
        }?.takeIf { it.count() <= BetweenNames }
        val spans = when {
            by == null || between == null -> listOf(name)
            between.none { text[it].isLetterOrDigit() } -> listOf(minOf(name.first, by.first)..maxOf(name.last, by.last))
            else -> listOf(name, by).sortedBy { it.first }
        }
        spans.map { LineSpan(i, it.first, it.last + 1) }
    }.filter { it.isNotEmpty() }
    // Named once: a word that is also said elsewhere in the text is not the song's name there.
    if (own.isEmpty()) return written.firstOrNull().orEmpty()
    return (broken + written.flatten()).sortedBy { it.line }
}

/** [title] begun in one of the lines [own] and gone on with in the next ("…《また明日の駅" / "で》…"). */
private fun brokenSpans(lines: List<OcrLine>, own: List<Int>, title: String): List<LineSpan> =
    own.zipWithNext().filter { (a, b) -> b == a + 1 && find(lines[a].text, title) == null && find(lines[b].text, title) == null }.flatMap { (a, b) ->
        val first = lines[a].text
        val name = find(first + "\n" + lines[b].text, title) ?: return@flatMap emptyList()
        listOf(LineSpan(a, name.first, first.length), LineSpan(b, 0, name.last - first.length))
    }

/**
 * Where a song's words stand on a picture that has it at [places]: as the listener chose them, or as its name was read; at
 * each of them, once.
 */
internal fun spansOf(lines: List<OcrLine>, places: List<ImagePlace>): List<LineSpan> {
    val spans = ArrayList<LineSpan>()
    places.forEachIndexed { i, place ->
        // Words typed, not on the picture anywhere: nothing to mark.
        val there = chosenSpans(lines, place).ifEmpty { if (i > 0 && place.lines.isEmpty()) emptyList() else nameSpans(lines, place.lines, place.title, place.artist) }
        spans += there.filter { new -> spans.none { it.line == new.line && it.start < new.end && it.end > new.start } }
    }
    return spans
}

/** [spansOf] only where the picture spells the name out: what may stand for it as words. */
internal fun ownSpans(lines: List<OcrLine>, places: List<ImagePlace>): List<LineSpan> {
    val place = places.firstOrNull() ?: return emptyList()
    return chosenSpans(lines, place).ifEmpty { writtenSpans(lines, place.lines, place.title, place.artist) }
}

private fun chosenSpans(lines: List<OcrLine>, place: ImagePlace): List<LineSpan> =
    place.spans.map { LineSpan(it.line, it.start, it.end) }.filter { it.line in lines.indices && it.end <= lines[it.line].text.length }

/** The words [spans] are made of. */
internal fun tilesIn(lines: List<OcrLine>, tiles: List<WordTile>, spans: List<LineSpan>): Set<Int> {
    val starts = starts(lines)
    return tiles.filter { tile ->
        spans.any { it.line == tile.line && tile.start - starts[tile.line] < it.end && tile.end - starts[tile.line] > it.start }
    }.mapTo(LinkedHashSet()) { it.index }
}

/** The marker's stroke over [span]: past the letters on every side. */
internal fun markBox(line: OcrLine, span: LineSpan): Rect {
    val box = boxOf(line, span.start, span.end)
    val letter = lettersOf(line)
    return if (runsDown(line)) {
        Rect(box.left - letter * .16f, box.top - letter * .24f, box.right + letter * .16f, box.bottom + letter * .24f)
    } else {
        Rect(box.left - letter * .24f, box.top - letter * .16f, box.right + letter * .24f, box.bottom + letter * .16f)
    }
}
