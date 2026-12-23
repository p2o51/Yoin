package com.gpo.yoin.ui.inbox

import kotlin.math.max
import kotlin.math.roundToInt

/*
 * Where every piece of the Inbox's wall lies (Inbox v3.1): each day's covers in columns of equal squares, the newest
 * of today four squares large on a window with room for it. Pure numbers in px, so the page, the flights and the
 * tests read the same places.
 */

/** The wall's measures for one page: its columns, a square's side ([cell]), and the spaces between. */
internal data class InboxWallMetrics(
    val width: Float,
    val edge: Float,
    val lane: Float,
    val columns: Int,
    val cell: Float,
    /** The words under a square: the air above them and their two lines. */
    val words: Float,
    val rowGap: Float,
    val dayGap: Float,
    val dayHeading: Float,
    val top: Float,
    /** The newest piece of today may be two squares by two. */
    val hero: Boolean,
    val rtl: Boolean = false,
    /** Reading from the right, the wall lies at the right of what it leaves free for an opened piece. */
    val shift: Float = 0f,
) {
    val row: Float get() = cell + words + rowGap
    val heroSide: Float get() = cell * 2 + lane
}

/**
 * The number of columns for [width] dp of wall: two on a phone, three on a fold or a tablet
 * held upright, then by the width (five at 1280). A
 * short window ([viewportHeight] under 480) keeps its squares small enough for a whole row to be seen.
 */
internal fun inboxWallColumns(width: Float, lane: Float, viewportHeight: Float, words: Float, compactHeight: Boolean): Int {
    if (compactHeight) {
        val side = max(96f, viewportHeight - words - 40f)
        return max(2, kotlin.math.ceil((width + lane) / (side + lane)).toInt())
    }
    if (width < 600f) return 2
    return max(3, ((width + lane) / WideCell).roundToInt())
}

/** A wide page's square and the lane after it, in dp: about what a 1280 dp window's five columns come to. */
private const val WideCell = 248f

/** A piece's place: its square's top left ([x], [y]) and side ([k]); [day] its day, [row] and [column] in it. */
internal data class InboxSlot(
    val id: String,
    val x: Float,
    val y: Float,
    val k: Float,
    val hero: Boolean,
    val day: Long,
    val row: Int,
    val column: Int,
)

internal data class InboxHeading(val day: Long, val y: Float)

internal data class InboxWallPlan(
    val metrics: InboxWallMetrics,
    val slots: List<InboxSlot>,
    val headings: List<InboxHeading>,
    val height: Float,
) {
    val byId: Map<String, InboxSlot> = slots.associateBy { it.id }
}

/**
 * The columns remember their pieces: one that comes in pushes its own column down, one that leaves lets its own close
 * up, and nothing jumps from a row to another. Kept per number of columns, and apart for a wall with a large piece, so
 * turning a tablet or opening a piece and coming back finds every piece where it was.
 */
internal class InboxShelves {
    private val columns = HashMap<Pair<Int, Boolean>, HashMap<String, Int>>()

    fun forget(id: String) = columns.values.forEach { it.remove(id) }

    /** Column and row of each of [ids]; with [hero], the first takes the first two columns' first two rows. */
    fun place(ids: List<String>, count: Int, hero: Boolean): List<Pair<Int, Int>> {
        val memory = columns.getOrPut(count to hero) { HashMap() }
        val taken = { c: Int -> if (hero && c < 2) 2 else 0 }
        val length = IntArray(count, taken)
        val column = IntArray(ids.size) { i ->
            if (hero && i == 0) {
                memory.remove(ids[i])
                0
            } else {
                val c = memory[ids[i]] ?: -1
                if (c in 0 until count) {
                    length[c]++
                    c
                } else {
                    -1
                }
            }
        }
        for (i in ids.indices) {
            if (column[i] >= 0) continue
            val c = length.indices.minBy { length[it] }
            column[i] = c
            length[c]++
        }
        // No column more than one piece longer than another: the last of the longest moves over.
        while (true) {
            val high = length.indices.reversed().maxBy { length[it] }
            val low = length.indices.minBy { length[it] }
            if (length[high] - length[low] <= 1) break
            val i = column.lastIndexOf(high)
            if (i < (if (hero) 1 else 0)) break
            column[i] = low
            length[high]--
            length[low]++
        }
        val next = IntArray(count, taken)
        return ids.indices.map { i ->
            if (hero && i == 0) {
                0 to 0
            } else {
                memory[ids[i]] = column[i]
                column[i] to next[column[i]]++
            }
        }
    }
}

/**
 * The plan for [days] (newest first; a day with nothing left is not among them). [today] is the day whose newest
 * piece may be large. x is physical (mirrored in a right-to-left layout).
 */
internal fun inboxWallPlan(
    metrics: InboxWallMetrics,
    days: List<Pair<Long, List<String>>>,
    today: Long,
    shelves: InboxShelves,
): InboxWallPlan {
    val slots = ArrayList<InboxSlot>()
    val headings = ArrayList<InboxHeading>()
    var y = metrics.top
    for ((day, ids) in days) {
        if (ids.isEmpty()) continue
        headings += InboxHeading(day, y)
        y += metrics.dayHeading
        val hero = metrics.hero && day == today && ids.size > 2 && metrics.columns > 2
        val cells = shelves.place(ids, metrics.columns, hero)
        var last = 0
        ids.forEachIndexed { i, id ->
            val (column, row) = cells[i]
            val big = hero && i == 0
            val k = if (big) metrics.heroSide else metrics.cell
            val left = metrics.edge + column * (metrics.cell + metrics.lane)
            slots += InboxSlot(
                id = id,
                x = if (metrics.rtl) metrics.shift + metrics.width - left - k else left,
                y = y + row * metrics.row,
                k = k,
                hero = big,
                day = day,
                row = row,
                column = column,
            )
            last = max(last, row + if (big) 1 else 0)
        }
        y += (last + 1) * metrics.row - metrics.rowGap + metrics.dayGap
    }
    return InboxWallPlan(metrics, slots, headings, if (slots.isEmpty()) 0f else y)
}
