package com.gpo.yoin.ui.component

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import com.gpo.yoin.ui.theme.YoinMotion
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * A list shorter than its sheet changes height on the spring its rows glide on. Unlike animateContentSize, the
 * list keeps the room it had while it shrinks: cut to its new height at once, its last rows would vanish and
 * slide back in from under the edge. [glides] false, or the room itself changed (a rotation, a resized window):
 * the height follows the list as it is.
 */
@Composable
internal fun Modifier.listHeightGlide(state: LazyListState, glides: Boolean): Modifier {
    val scope = rememberCoroutineScope()
    val height = remember(state, scope) { ListHeight(scope) }
    val spec = YoinMotion.spatialSpring<Float>()
    return this.clipToBounds().layout { measurable, constraints ->
        val last = if (glides) height.shown else NoHeight
        val now = if (height.newRoom(constraints)) NoHeight else last
        val held = if (now == NoHeight) constraints.minHeight else now.coerceIn(constraints.minHeight, constraints.maxHeight)
        val list = measurable.measure(constraints.copy(minHeight = held))
        // Not observed: the list writes it as it is measured, just above.
        val rest = Snapshot.withoutReadObservation { state.layoutInfo.contentHeight() }
            ?.coerceIn(constraints.minHeight, constraints.maxHeight)
            ?: list.height
        if (now == NoHeight) height.set(rest) else height.goTo(rest, spec)
        val shown = if (now == NoHeight) list.height else held
        layout(list.width, shown) { list.place(0, 0) }
    }
}

/** The height all rows take with the list's padding; null when some are off screen (the list fills its room). */
private fun LazyListLayoutInfo.contentHeight(): Int? {
    if (totalItemsCount == 0) return beforeContentPadding + afterContentPadding
    val first = visibleItemsInfo.firstOrNull() ?: return null
    val last = visibleItemsInfo.last()
    if (first.index != 0 || last.index != totalItemsCount - 1) return null
    return beforeContentPadding + (last.offset + last.size - first.offset) + afterContentPadding
}

/** Not measured yet. */
private const val NoHeight = -1

/** Springs over px count in steps of this many, so they rest once nothing visible moves. */
internal const val GlideUnitPx = 20f

@Stable
private class ListHeight(private val scope: CoroutineScope) {
    /** Whole px: a frame that moves the height by less measures nothing again. */
    var shown by mutableIntStateOf(NoHeight)
        private set
    private var px = 0f
    private var goal = NoHeight
    private var speed = 0f
    private var run: Job? = null
    private var maxWidth = -1
    private var maxHeight = -1

    /** Whether the list is given another room than when it was last measured. */
    fun newRoom(constraints: Constraints): Boolean {
        val new = maxWidth != constraints.maxWidth || maxHeight != constraints.maxHeight
        maxWidth = constraints.maxWidth
        maxHeight = constraints.maxHeight
        return new
    }

    fun set(height: Int) {
        run?.cancel()
        goal = height
        speed = 0f
        px = height.toFloat()
        shown = height
    }

    fun goTo(height: Int, spec: FiniteAnimationSpec<Float>) {
        if (goal == height) return
        goal = height
        run?.cancel()
        run = scope.launch {
            animate(px / GlideUnitPx, height / GlideUnitPx, speed, spec) { value, velocity ->
                px = value * GlideUnitPx
                speed = velocity
                shown = px.roundToInt()
            }
            speed = 0f
        }
    }
}
