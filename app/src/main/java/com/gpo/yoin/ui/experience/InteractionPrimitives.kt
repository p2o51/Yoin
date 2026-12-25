package com.gpo.yoin.ui.experience

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

enum class EdgeAdvanceDirection {
    Backward,
    Forward,
}

@Stable
class EdgeAdvanceState internal constructor(
    private val triggerPx: Float,
    private val maxPullPx: Float,
    private val resistance: Float,
) {
    var pullPx by mutableFloatStateOf(0f)
        private set

    var direction by mutableStateOf<EdgeAdvanceDirection?>(null)
        private set

    val progress: Float
        get() = (pullPx / triggerPx).coerceIn(0f, 1f)

    /**
     * The pull as drawn, in triggers: + is a pull to the right (Backward), − to the left, never past ±1. It
     * goes with the finger, both ways, and [reset] leaves it where it is for [settleHint] to bring home.
     */
    var hint by mutableFloatStateOf(0f)
        private set

    /** Nothing pulls any more, but the drawn pull is still out. */
    val isHintLoose: Boolean
        get() = direction == null && hint != 0f

    fun registerPull(
        direction: EdgeAdvanceDirection,
        deltaPx: Float,
        onTriggered: (EdgeAdvanceDirection) -> Unit,
    ) {
        if (this.direction != direction) {
            pullPx = 0f
        }
        this.direction = direction
        pullPx = (pullPx + deltaPx * resistance).coerceAtMost(maxPullPx)
        val sign = if (direction == EdgeAdvanceDirection.Backward) 1f else -1f
        hint = (hint + sign * deltaPx * resistance / triggerPx).coerceIn(-1f, 1f)
        if (pullPx >= triggerPx) {
            reset()
            onTriggered(direction)
        }
    }

    /** The finger went back by [deltaPx] (signed): the drawn pull goes back with it, down to nothing. */
    fun relaxHint(deltaPx: Float) {
        val back = deltaPx * resistance / triggerPx
        if (hint > 0f && back < 0f) hint = (hint + back).coerceAtLeast(0f)
        if (hint < 0f && back > 0f) hint = (hint + back).coerceAtMost(0f)
    }

    /** Springs the drawn pull back to nothing from where it was let go. A new pull cancels it (the caller). */
    suspend fun settleHint(spec: AnimationSpec<Float>) {
        animate(initialValue = hint, targetValue = 0f, animationSpec = spec) { value, _ ->
            if (direction == null) hint = value
        }
    }

    fun reset() {
        pullPx = 0f
        direction = null
    }
}

@Composable
fun rememberEdgeAdvanceState(
    triggerPx: Float,
    maxPullPx: Float = triggerPx * 1.4f,
    resistance: Float = 0.52f,
): EdgeAdvanceState = remember(triggerPx, maxPullPx, resistance) {
    EdgeAdvanceState(
        triggerPx = triggerPx,
        maxPullPx = maxPullPx,
        resistance = resistance,
    )
}

/** How far a whole pull moves the page dots, in px: they lean the way the page is being pulled. */
@Composable
fun rememberEdgeHintShiftPx(): Float {
    val shift = if (LocalMotionProfile.current == MotionProfile.Full) 10.dp else 5.dp
    return with(LocalDensity.current) { shift.toPx() }
}
