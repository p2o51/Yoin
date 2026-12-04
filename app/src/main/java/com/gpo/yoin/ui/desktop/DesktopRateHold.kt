package com.gpo.yoin.ui.desktop

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.showYoinSnackbar
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The playback bar's hold-to-rate (bar v3e, owner 2026-12-04, YOI-18; the prototype's dkRateHit /
 * dkRateWire and the Mac app's RateHold). The heart never moves. Hold it [HOLD_MS] and the score ring
 * above it turns into the clear button (a rated song only: an unrated one has nothing to clear) while
 * a standing rating bar rises above the ring. Drag up into the bar = the score under the pointer,
 * live; release there = rate. Release on the clear button = clear (Undo in the snackbar). Release
 * anywhere else = cancel, the ring comes back.
 *
 * Geometry in dp, relative to the heart's top-left corner as laid out — never a scaled layer's, so a
 * press scale can't skew the score (the Mac's tests caught 8.6 read as 10 that way). The ring sits
 * [RING_GAP] above the heart.
 */
internal object DesktopRateGeometry {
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
@Immutable
internal data class DesktopRateHit(val clear: Boolean = false, val inBar: Boolean = false, val draft: Float? = null)

/**
 * Hit test for a pointer at ([x], [y]) dp from the heart's top-left corner. [rated]: only a rated song
 * has a clear button. The score is the bar's height under the pointer, in 0.1 steps, 0…10.
 */
internal fun desktopRateHit(x: Float, y: Float, rated: Boolean): DesktopRateHit {
    val g = DesktopRateGeometry
    val ringLeft = (g.HEART - g.RING) / 2
    val clear = rated &&
        x > ringLeft - g.CLEAR_SLOP && x < ringLeft + g.RING + g.CLEAR_SLOP &&
        y > g.RING_TOP - g.CLEAR_SLOP && y < g.RING_TOP + g.RING + g.CLEAR_SLOP
    val inBar = !clear &&
        abs(x - g.HEART / 2) < g.BAR_WIDTH / 2 + g.BAR_SIDE_SLOP &&
        y < g.BAR_BOTTOM + g.BAR_FOOT_SLOP
    val draft = if (inBar) {
        (((g.BAR_BOTTOM - y) / g.BAR_HEIGHT * 10f).coerceIn(0f, 10f) * 10f).roundToInt() / 10f
    } else {
        null
    }
    return DesktopRateHit(clear, inBar, draft)
}

/** What a release did. */
internal sealed interface DesktopRateOutcome {
    data class Rated(val score: Float) : DesktopRateOutcome

    data object Cleared : DesktopRateOutcome

    data object Cancelled : DesktopRateOutcome
}

internal fun DesktopRateHit.outcome(): DesktopRateOutcome = when {
    clear -> DesktopRateOutcome.Cleared
    inBar && draft != null -> DesktopRateOutcome.Rated(draft)
    else -> DesktopRateOutcome.Cancelled
}

/** The hold's state, read by the ring, the heart and the rising bar. */
@Stable
internal class DesktopRateHoldState {
    /** The heart is held: the bar shows (and, for a rated song, the ring is the clear button). */
    var open by mutableStateOf(false)
        private set
    var hit by mutableStateOf(DesktopRateHit())
        private set

    fun start(x: Float, y: Float, rated: Boolean) {
        open = true
        hit = desktopRateHit(x, y, rated)
    }

    fun move(x: Float, y: Float, rated: Boolean) {
        if (open) hit = desktopRateHit(x, y, rated)
    }

    /** Ends the hold; returns what the release does. */
    fun release(): DesktopRateOutcome {
        val o = if (open) hit.outcome() else DesktopRateOutcome.Cancelled
        open = false
        hit = DesktopRateHit()
        return o
    }

    /** Ends the hold without a release (the pointer was taken away, the song changed). */
    fun cancel() {
        open = false
        hit = DesktopRateHit()
    }
}

/** How long the bar's "Rating cleared" snackbar offers Undo (prototype dkSnack, the Mac app's 5 s). */
internal const val DesktopUndoSnackbarMs = 5_000L

/**
 * Shows [message] with an Undo [action] for [DesktopUndoSnackbarMs] (the bar's clear, and anything
 * else the bar takes back); true when Undo was pressed in time.
 */
internal suspend fun SnackbarHostState.showDesktopUndo(message: String, action: String): Boolean {
    val result = withTimeoutOrNull(DesktopUndoSnackbarMs) {
        showYoinSnackbar(
            message = message,
            actionLabel = action,
            icon = YoinSymbols.Delete,
            duration = SnackbarDuration.Indefinite,
        )
    }
    return result == SnackbarResult.ActionPerformed
}
