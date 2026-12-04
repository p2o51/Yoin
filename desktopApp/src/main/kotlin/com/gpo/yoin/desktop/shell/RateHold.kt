package com.gpo.yoin.desktop.shell

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The bar's long-press-to-rate (bar v3e, owner 2026-12-04, YOI-18; prototype dkRateHit / dkRateWire).
 * The heart never moves. Hold it [HOLD_MS] and the score ring above it turns into the clear button (a
 * rated song only: an unrated one has nothing to clear) while a standing rating bar rises above the
 * ring. Drag up into the bar = the score under the pointer, live; release there = rate. Release on the
 * clear button = clear (Undo in the snackbar). Release anywhere else = cancel, the ring comes back.
 *
 * Geometry in dp, relative to the heart's top-left corner (the ring sits [RING_GAP] above the heart):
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

    /** The ring's top, relative to the heart's top (negative: above it). */
    const val RING_TOP = -(RING + RING_GAP)
    /** The bar's foot, relative to the heart's top. */
    const val BAR_BOTTOM = RING_TOP - BAR_GAP
}

/** Where the held pointer is: on the clear button, in the bar (with the score it sets), or neither. */
data class RateHit(val clear: Boolean = false, val inBar: Boolean = false, val draft: Float? = null)

/**
 * Hit test for a pointer at ([x], [y]) dp from the heart's top-left corner. [rated]: only a rated song
 * has a clear button.
 */
fun rateHit(x: Float, y: Float, rated: Boolean): RateHit {
    val g = RateGeometry
    val ringLeft = (g.HEART - g.RING) / 2
    val clear = rated &&
        x > ringLeft - g.CLEAR_SLOP && x < ringLeft + g.RING + g.CLEAR_SLOP &&
        y > g.RING_TOP - g.CLEAR_SLOP && y < g.RING_TOP + g.RING + g.CLEAR_SLOP
    val inBar = !clear && abs(x - g.HEART / 2) < g.BAR_WIDTH / 2 + g.BAR_SIDE_SLOP && y < g.BAR_BOTTOM + g.BAR_FOOT_SLOP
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

/** The hold's state, read by the ring, the heart and the rising bar. */
@Stable
class RateHoldState {
    /** The heart is held: the bar shows (and, for a rated song, the ring is the clear button). */
    var open by mutableStateOf(false)
        private set
    var hit by mutableStateOf(RateHit())
        private set

    fun start(x: Float, y: Float, rated: Boolean) {
        open = true
        hit = rateHit(x, y, rated)
    }

    fun move(x: Float, y: Float, rated: Boolean) {
        if (open) hit = rateHit(x, y, rated)
    }

    /** Ends the hold; returns what the release does. */
    fun release(): RateOutcome {
        val o = if (open) hit.outcome() else RateOutcome.Cancelled
        open = false
        hit = RateHit()
        return o
    }
}
