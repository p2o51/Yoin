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
import com.gpo.yoin.ui.component.YoinSnackbarVisuals
import com.gpo.yoin.ui.component.showYoinSnackbar
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The playback bar's hold-to-rate (bar v3f, owner 2026-12-05, YOI-43: "长按评分那个圈圈呼出长按条，爱心长按应该是
 * playlist"). The score ring never moves. Hold it [HOLD_MS] (finger or mouse) and a standing rating
 * bar rises above it while the ring itself turns into the clear button (a rated song only: an unrated
 * one has nothing to clear). Drag up into the bar = the score under the pointer, live; release there =
 * rate. Release on the ring = clear (Undo in the snackbar). Release anywhere else = cancel.
 *
 * The clear button goes live only once the pointer has left the ring after the hold opened: the
 * press starts on the ring, and a hold let go where it began — a look at the bar, a change of mind —
 * must not wipe the score.
 *
 * Geometry in dp, relative to the ring's top-left corner as laid out — never a scaled layer's, so a
 * press or hover scale can't skew the score (the Mac's tests caught 8.6 read as 10 that way). The
 * heart sits [RING_GAP] below the ring.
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

    /** The bar's foot, relative to the ring's top (negative: above it). */
    const val BAR_BOTTOM = -BAR_GAP

    /** The heart's top, relative to the ring's top. */
    const val HEART_TOP = RING + RING_GAP
}

/** Where the held pointer is: on the clear button, in the bar (with the score it sets), or neither. */
@Immutable
internal data class DesktopRateHit(val clear: Boolean = false, val inBar: Boolean = false, val draft: Float? = null)

/** The pointer at ([x], [y]) dp from the ring's top-left corner is on the ring (with its slop). */
internal fun desktopOnRing(x: Float, y: Float): Boolean {
    val g = DesktopRateGeometry
    return x > -g.CLEAR_SLOP && x < g.RING + g.CLEAR_SLOP && y > -g.CLEAR_SLOP && y < g.RING + g.CLEAR_SLOP
}

/**
 * Hit test for a pointer at ([x], [y]) dp from the ring's top-left corner. [clearable]: the ring is a
 * live clear button (a rated song, and the pointer has left the ring since the hold opened). The
 * score is the bar's height under the pointer, in 0.1 steps, 0…10.
 */
internal fun desktopRateHit(x: Float, y: Float, clearable: Boolean): DesktopRateHit {
    val g = DesktopRateGeometry
    val clear = clearable && desktopOnRing(x, y)
    val inBar = !clear &&
        abs(x - g.RING / 2) < g.BAR_WIDTH / 2 + g.BAR_SIDE_SLOP &&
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

/** The hold's state, read by the ring and the rising bar. */
@Stable
internal class DesktopRateHoldState {
    /** The ring is held: the bar shows (and, for a rated song, the ring is the clear button). */
    var open by mutableStateOf(false)
        private set
    var hit by mutableStateOf(DesktopRateHit())
        private set
    private var rated = false

    /** The pointer has been off the ring since the hold opened: the clear button is live. */
    private var leftRing = false

    fun start(x: Float, y: Float, rated: Boolean) {
        open = true
        this.rated = rated
        leftRing = !desktopOnRing(x, y)
        hit = desktopRateHit(x, y, clearable = rated && leftRing)
    }

    fun move(x: Float, y: Float) {
        if (!open) return
        if (!desktopOnRing(x, y)) leftRing = true
        hit = desktopRateHit(x, y, clearable = rated && leftRing)
    }

    /** Ends the hold; returns what the release does. */
    fun release(): DesktopRateOutcome {
        val o = if (open) hit.outcome() else DesktopRateOutcome.Cancelled
        cancel()
        return o
    }

    /** Ends the hold without a release (the pointer was taken away, the song changed). */
    fun cancel() {
        open = false
        rated = false
        leftRing = false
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

/**
 * The bar's rating toast (D8, owner 2026-12-16: 「已评 8.6：歌名」 read oddly): the score badge, then the song's
 * [title]; a null [score] shows the empty badge. Read aloud as the badge's "Rated 8.6 out of 10" and the title.
 */
internal suspend fun SnackbarHostState.showDesktopRated(score: Float?, title: String) {
    showSnackbar(
        YoinSnackbarVisuals(
            message = title,
            duration = SnackbarDuration.Short,
            leading = { ScoreRingBadge(score = score, colors = ScoreRingColors.inverse()) },
        ),
    )
}
