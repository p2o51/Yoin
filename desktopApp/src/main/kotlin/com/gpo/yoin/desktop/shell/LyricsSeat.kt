package com.gpo.yoin.desktop.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The measures of a lyrics list that moves (YOI-250; the HarmonyOS twin reads the same rules). One line is held: its own
 * words' middle stands on the seat, whatever the rows around it do. Everything that moves the list says where that line
 * stands in the same frame, so a row above that grows pushes its neighbours up and never the line being sung.
 */
internal object LyricsSeatRule {
    /** The list's scroll offset that puts a row's words, [half] down the row, [off] px from the seat (the row's top is the list's origin). */
    fun scrollOffset(half: Float, off: Float): Int = (half - off).roundToInt()

    /** The height a translation [full] px tall takes: [room] is the list's opening, [arrival] the row's own (words that came later). */
    fun roomHeight(full: Int, room: Float, arrival: Float): Int = (full * (room * arrival).coerceIn(0f, 1f)).roundToInt()

    /** How strongly the words show in their room: from [INK_FROM] of the way, so they come in where the line has made room. */
    fun ink(room: Float): Float = ((room - INK_FROM) / (1f - INK_FROM)).coerceIn(0f, 1f)

    const val INK_FROM = 0.35f

    /** The line to hold when the list isn't following the song: the one whose row reaches nearest the seat. */
    fun heldRow(rows: List<Triple<Int, Int, Int>>): Int? = rows.minByOrNull { (_, top, size) -> if (0 in top until top + size) 0 else minOf(abs(top), abs(top + size)) }?.first
}

/** The list's moving parts: the held line, how far it still is from its seat, and the room translations have. */
internal class LyricsSeat(val list: LazyListState, open: Boolean, known: Set<Int>) {
    /** The held line's distance from the seat, px. */
    val off = Animatable(0f)

    /** The room translations take: 0 closed, 1 open; one value for every row, so they all move as one. */
    val room = Animatable(if (open) 1f else 0f)

    /** The words' own fade under Reduce motion (rows take their room at once). */
    val fade = Animatable(1f)

    /** How far a translation that came after the list was open has made its room (by line). */
    private val arrivals = mutableStateMapOf<Int, Animatable<Float, *>>().apply { known.forEach { put(it, Animatable(1f)) } }

    var line = 0
        private set
    private var half = 0f
    var following = true

    fun arrival(i: Int): Float = arrivals[i]?.value ?: 0f

    /** Translations new to the list: with the list open they make their room together; closed, they wait in place. */
    suspend fun arrive(lines: Set<Int>) {
        val fresh = lines.filter { it !in arrivals }
        if (fresh.isEmpty()) return
        val a = Animatable(if (room.value > 0f && !YoinMotion.reduced) 0f else 1f)
        fresh.forEach { arrivals[it] = a }
        if (a.value < 1f) a.animateTo(1f, YoinMotion.swapSpec()) { hold() }
    }

    /** [line] is the one to hold, its words' middle [half] px down its row. */
    fun seat(line: Int, half: Float) {
        this.line = line
        this.half = half
    }

    /** Says where the held line stands, for the layout of this very frame. */
    fun hold() {
        if (following) {
            list.requestScrollToItem(line, LyricsSeatRule.scrollOffset(half, off.value))
            return
        }
        // Scrolled by hand: the row at the seat stays where the hand left it.
        val rows = list.layoutInfo.visibleItemsInfo
        val held = LyricsSeatRule.heldRow(rows.map { Triple(it.index, it.offset, it.size) }) ?: return
        list.requestScrollToItem(held, -rows.first { it.index == held }.offset)
    }

    /** The song moves on to the held line: it glides from where it is on screen to the seat; one out of sight is there at once. */
    suspend fun glide() {
        val row = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == line }
        val from = row?.let { it.offset + half } ?: 0f
        val speed = off.velocity
        off.snapTo(from)
        hold()
        if (from != 0f) off.animateTo(0f, YoinMotion.ambientSpring(), initialVelocity = speed) { hold() }
    }

    /** Translations open or close, from wherever they are. */
    suspend fun open(show: Boolean) {
        val to = if (show) 1f else 0f
        if (room.value == to && !room.isRunning) return
        if (!YoinMotion.reduced) {
            fade.snapTo(1f)
            room.animateTo(to, YoinMotion.swapSpec()) { hold() }
        } else if (show) {
            fade.snapTo(0f)
            room.snapTo(1f)
            hold()
            fade.animateTo(1f, YoinMotion.defaultEffectsSpec())
        } else {
            fade.animateTo(0f, YoinMotion.defaultEffectsSpec())
            room.snapTo(0f)
            hold()
        }
    }
}

/**
 * Where lyric lines break: as their widest cut does (the sung line's), so a line keeps its rows when it becomes the
 * current one. Each text is measured once.
 */
internal class LyricsWrap(private val measurer: TextMeasurer, private val widest: TextStyle, private val width: Int) {
    class Wrapped(val text: String, val height: Int)

    private val cache = HashMap<String, Wrapped>()

    fun of(text: String): Wrapped = cache.getOrPut(text) {
        val r: TextLayoutResult = measurer.measure(text, widest, constraints = Constraints(maxWidth = width.coerceAtLeast(1)))
        Wrapped((0 until r.lineCount).joinToString("\n") { text.substring(r.getLineStart(it), r.getLineEnd(it, visibleEnd = true)) }, r.size.height)
    }
}
