package com.gpo.yoin.desktop.shell

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The bar's long-press-to-rate (bar v3e, owner 2026-12-04, YOI-18; target moved to the score ring after the first
 * acceptance pass, YOI-43: 「长按评分那个圈圈呼出长按条呀，爱心长按应该是 playlist」). The ring never moves. Hold it
 * [HOLD_MS] and a standing rating bar rises above it; for a rated song the ring itself turns into the clear button
 * (an unrated one has nothing to clear). Drag up into the bar = the score under the pointer, live; release there =
 * rate. Release on the ring (the clear button) = clear, with Undo in the snackbar — once the pointer has left the
 * ring and come back onto it (the red cookie shows then): a long click that never moved only cancels, so a stray
 * slow click can't wipe a score. Release anywhere else = cancel.
 * The heart below is no part of it: a click likes, a long press adds the song to a playlist.
 *
 * Geometry in dp, relative to the ring's top-left corner (the heart sits [RING_GAP] below the ring):
 */
object RateGeometry {
    const val HOLD_MS = 320L
    const val HEART = 28f
    const val RING = 28f
    const val RING_GAP = 4f
    /** The bar's foot stands this far above the ring. */
    const val BAR_GAP = 16f
    const val BAR_HEIGHT = 168f
    const val BAR_WIDTH = 48f
    /** Around the clear button, a little slack for the pointer. */
    const val CLEAR_SLOP = 4f
    /** Either side of the bar, how far the pointer may stray and still rate. */
    const val BAR_SIDE_SLOP = 28f
    /** Below the bar's foot, how far the pointer may dip and still rate. */
    const val BAR_FOOT_SLOP = 6f

    /** The heart's top, relative to the ring's top (below it). */
    const val HEART_TOP = RING + RING_GAP
    /** The bar's foot, relative to the ring's top (negative: above it). */
    const val BAR_BOTTOM = -BAR_GAP
}

/** Where the held pointer is: on the clear button, in the bar (with the score it sets), or neither. */
data class RateHit(val clear: Boolean = false, val inBar: Boolean = false, val draft: Float? = null)

/** Whether ([x], [y]) dp from the ring's top-left corner is on the ring (with [RateGeometry.CLEAR_SLOP]). */
fun onRing(x: Float, y: Float): Boolean {
    val g = RateGeometry
    return x > -g.CLEAR_SLOP && x < g.RING + g.CLEAR_SLOP && y > -g.CLEAR_SLOP && y < g.RING + g.CLEAR_SLOP
}

/**
 * Hit test for a pointer at ([x], [y]) dp from the ring's top-left corner. [rated]: only a rated song
 * has a clear button (the ring itself); [armed]: the pointer has left the ring since the hold began, so
 * coming back onto it means "clear".
 */
fun rateHit(x: Float, y: Float, rated: Boolean, armed: Boolean = true): RateHit {
    val g = RateGeometry
    val clear = rated && armed && onRing(x, y)
    val inBar = !clear && abs(x - g.RING / 2) < g.BAR_WIDTH / 2 + g.BAR_SIDE_SLOP && y < g.BAR_BOTTOM + g.BAR_FOOT_SLOP
    val draft = if (inBar) (((g.BAR_BOTTOM - y) / g.BAR_HEIGHT * 10f).coerceIn(0f, 10f) * 10f).roundToInt() / 10f else null
    return RateHit(clear, inBar, draft)
}

/** What a release did. */
sealed interface RateOutcome {
    data class Rated(val score: Float) : RateOutcome
    data object Cleared : RateOutcome
    data object Cancelled : RateOutcome
}

fun RateHit.outcome(): RateOutcome = when {
    clear -> RateOutcome.Cleared
    inBar && draft != null -> RateOutcome.Rated(draft)
    else -> RateOutcome.Cancelled
}

/** The hold's state, read by the ring and the rising bar. */
@Stable
class RateHoldState {
    /** The ring is held: the bar shows (and, for a rated song, the ring is the clear button). */
    var open by mutableStateOf(false)
        private set
    var hit by mutableStateOf(RateHit())
        private set

    /** The pointer has been off the ring since the hold began: the ring takes a release as "clear" now. */
    var leftRing by mutableStateOf(false)
        private set

    fun start(x: Float, y: Float, rated: Boolean) {
        open = true
        leftRing = !onRing(x, y)
        hit = rateHit(x, y, rated, leftRing)
    }

    fun move(x: Float, y: Float, rated: Boolean) {
        if (!open) return
        if (!onRing(x, y)) leftRing = true
        hit = rateHit(x, y, rated, leftRing)
    }

    /** Ends the hold; returns what the release does. */
    fun release(): RateOutcome {
        val o = if (open) hit.outcome() else RateOutcome.Cancelled
        open = false
        leftRing = false
        hit = RateHit()
        return o
    }
}
