package com.gpo.yoin.ui.component

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned

/**
 * Drag a rating onto the button under the bar to take it back to "not rated" (owner 2026-11-28, after
 * a listener's "dragging back gives 0.0"). An empty bar is not rated; 0.0 is a score. While a finger
 * holds the bar ([armed]), the heart under it turns into a clear button; the bar reports whether the
 * finger is over that button ([over]) and, when the finger lifts there, clears instead of writing
 * the value under the finger.
 *
 * One instance per rated item, shared by the bar ([RatingSlider]'s `clearTarget`) and the button
 * (which reports where it is with [Modifier.ratingClearDropZone]). [armed] and [over] change at most
 * a few times a press, so readers recompose only then; the bounds are plain fields (no state).
 */
@Stable
class RatingClearTarget {
    /** A finger has held or dragged the bar long enough to mean it: show the clear button. */
    var armed by mutableStateOf(false)
        internal set

    /** The held finger is over the clear button: lifting it there clears the rating. */
    var over by mutableStateOf(false)
        internal set

    /** The clear button's bounds in root px (empty until it is laid out). */
    internal var boundsInRoot: Rect = Rect.Zero

    /** Whether [pointInRoot] lands on the button, give or take [slopPx] around it. */
    internal fun hit(pointInRoot: Offset, slopPx: Float): Boolean = ratingClearHit(boundsInRoot, pointInRoot, slopPx)

    internal fun reset() {
        armed = false
        over = false
    }
}

/** Reports this element's bounds as [target]'s drop zone (the clear button under the rating bar). */
fun Modifier.ratingClearDropZone(target: RatingClearTarget): Modifier =
    onGloballyPositioned { target.boundsInRoot = it.boundsInRoot() }

/**
 * Whether a finger at [point] is on a drop zone laid out at [bounds] (root px), counting a margin of
 * [slopPx] around it: a 44dp button under a moving thumb is a small target.
 */
internal fun ratingClearHit(bounds: Rect, point: Offset, slopPx: Float): Boolean {
    if (bounds.isEmpty) return false
    return bounds.inflate(slopPx).contains(point)
}

/** How long a still finger holds the bar before the clear button shows (a plain tap never shows it). */
internal const val RatingClearArmDelayMs = 220L
