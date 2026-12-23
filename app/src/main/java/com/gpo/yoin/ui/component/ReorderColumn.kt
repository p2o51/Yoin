package com.gpo.yoin.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.zIndex
import com.gpo.yoin.R
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Between two rows: the segmented list's gap. */
private val ReorderRowGap = 2.dp

/**
 * A short list whose rows are dragged into order: the landing's Home step and Settings' lyrics sources. Drag a
 * row by its handle, or long-press it anywhere. The same haptics as Home's edit mode (haptic-feedback.md §F):
 * lift = DRAG_START, every slot passed = SEGMENT_TICK, a drop that changed the order = CONFIRM. The rows make
 * way, and a dropped row settles, on the spatial spring. TalkBack moves a row with Move up / Move down; a
 * keyboard with ↑ / ↓ on its focused handle.
 *
 * [onMove] is every single step, while the row is still held; [onReordered] comes once the order is decided (the
 * drop, or each TalkBack or keyboard step). [row] puts its `modifier` on the row ([ReorderSegment]) and its
 * `handleModifier` on the handle.
 */
@Composable
internal fun <K : Any> ReorderColumn(
    keys: List<K>,
    onMove: (from: Int, to: Int) -> Unit,
    modifier: Modifier = Modifier,
    onReordered: () -> Unit = {},
    row: @Composable (index: Int, lifted: Boolean, modifier: Modifier, handleModifier: Modifier) -> Unit,
) {
    val haptics = rememberYoinHaptics()
    val heights = remember { mutableStateMapOf<K, Int>() }
    var dragging by remember { mutableStateOf<K?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    // The order as the drag sees it: moved here at once, so two moves inside one frame never read a list that
    // hasn't recomposed yet.
    val liveOrder = remember { mutableListOf<K>() }
    var orderAtLift by remember { mutableStateOf<List<K>>(emptyList()) }
    val currentKeys by rememberUpdatedState(keys)
    val currentOnMove by rememberUpdatedState(onMove)
    val currentOnReordered by rememberUpdatedState(onReordered)
    val gapPx = with(LocalDensity.current) { ReorderRowGap.toPx() }

    // The settle of the row dropped last. A new lift ends it, or it would go on moving (and then drop) the row now held.
    var settle by remember { mutableStateOf<Job?>(null) }

    fun lift(key: K) {
        settle?.cancel()
        dragging = key
        dragOffset = 0f
        orderAtLift = currentKeys
        liveOrder.clear()
        liveOrder.addAll(orderAtLift)
        haptics.performDragStart()
    }

    fun move(from: Int, to: Int) {
        liveOrder.add(to, liveOrder.removeAt(from))
        currentOnMove(from, to)
        haptics.performSegmentTick()
    }

    fun dragBy(dy: Float) {
        val held = dragging ?: return
        dragOffset += dy
        val index = liveOrder.indexOf(held)
        if (index < 0) return
        // Pass a neighbour once the dragged row's centre crosses the neighbour's centre.
        if (dragOffset > 0 && index < liveOrder.lastIndex) {
            val step = (heights[liveOrder[index + 1]] ?: 0) + gapPx
            if (dragOffset > step / 2f) {
                move(index, index + 1)
                dragOffset -= step
            }
        } else if (dragOffset < 0 && index > 0) {
            val step = (heights[liveOrder[index - 1]] ?: 0) + gapPx
            if (-dragOffset > step / 2f) {
                move(index, index - 1)
                dragOffset += step
            }
        }
    }

    // The released row settles into its slot on the spatial spring, then lands.
    val scope = rememberCoroutineScope()
    val settleSpec = YoinMotion.defaultSpatialSpec<Float>()
    fun drop() {
        if (dragging == null) return
        if (liveOrder != orderAtLift) {
            haptics.performConfirm()
            currentOnReordered()
        }
        settle = scope.launch {
            animate(dragOffset, 0f, animationSpec = settleSpec) { value, _ -> dragOffset = value }
            dragging = null
        }
    }

    // One step without a drag (TalkBack, keyboard); false at the end of the list.
    fun step(key: K, by: Int): Boolean {
        val from = currentKeys.indexOf(key)
        val to = from + by
        if (dragging != null || from < 0 || to !in currentKeys.indices) return false
        currentOnMove(from, to)
        haptics.performSegmentTick()
        currentOnReordered()
        return true
    }

    val moveUp = stringResource(R.string.home_edit_move_up)
    val moveDown = stringResource(R.string.home_edit_move_down)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(ReorderRowGap)) {
        keys.forEachIndexed { index, item ->
            val lifted = dragging == item
            // Keyed: the row under the finger must stay the same composable (and the same gesture) as it moves.
            key(item) {
                // A finger on the handle is the handle's: the row's own long press leaves it alone.
                val press = remember { HandlePress() }
                val interaction = remember { MutableInteractionSource() }
                row(
                    index,
                    lifted,
                    Modifier
                        .onSizeChanged { heights[item] = it.height }
                        .zIndex(if (lifted) 1f else 0f)
                        .then(if (lifted) Modifier.graphicsLayer { translationY = dragOffset } else Modifier.animatePlacement())
                        .pointerInput(item) {
                            // Not detectDragGesturesAfterLongPress: once its timeout is up it takes every move, so a
                            // finger that rests on the handle first could no longer drag it.
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (press.onHandle) return@awaitEachGesture
                                val held = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                                lift(item)
                                try {
                                    drag(held.id) { change ->
                                        dragBy(change.positionChange().y)
                                        change.consume()
                                    }
                                    // The release belongs to the drag: it isn't a tap on the row.
                                    currentEvent.changes.forEach { if (it.changedToUp()) it.consume() }
                                } finally {
                                    drop()
                                }
                            }
                        }
                        .semantics {
                            customActions = buildList {
                                if (index > 0) add(CustomAccessibilityAction(moveUp) { step(item, -1) })
                                if (index < keys.lastIndex) add(CustomAccessibilityAction(moveDown) { step(item, 1) })
                            }
                        },
                    Modifier
                        .pointerHoverIcon(GrabPointer)
                        .pointerInput(item) {
                            awaitEachGesture {
                                press.onHandle = false
                                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                press.onHandle = true
                                do {
                                    val event = awaitPointerEvent(PointerEventPass.Final)
                                } while (event.changes.any { it.pressed })
                            }
                        }
                        .pointerInput(item) {
                            detectDragGestures(
                                onDragStart = { lift(item) },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragBy(amount.y)
                                },
                                onDragEnd = { drop() },
                                onDragCancel = { drop() },
                            )
                        }
                        .onKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                            when (event.key) {
                                Key.DirectionUp -> step(item, -1)
                                Key.DirectionDown -> step(item, 1)
                                else -> false
                            }
                        }
                        .hoverable(interaction)
                        .focusable(interactionSource = interaction)
                        .indication(interaction, ripple(bounded = false, radius = 20.dp)),
                )
            }
        }
    }
}

/** Whether the finger down now landed on the row's handle. Plain: only the gestures read it. */
private class HandlePress {
    var onHandle = false
}

/**
 * One row of a [ReorderColumn]: a segment of the list, [first] and [last] rounding its ends. Held ([lifted]), it
 * rounds all its corners, takes the lifted container and grows a little; never a shadow (YOI-97).
 */
@Composable
internal fun ReorderSegment(
    first: Boolean,
    last: Boolean,
    lifted: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val top by animateDpAsState(if (first || lifted) 20.dp else 4.dp, YoinMotion.defaultSpatialSpec(), label = "rowTop")
    val bottom by animateDpAsState(if (last || lifted) 20.dp else 4.dp, YoinMotion.defaultSpatialSpec(), label = "rowBottom")
    val color by animateColorAsState(if (lifted) scheme.surfaceContainerHighest else scheme.surfaceBright, YoinMotion.defaultEffectsSpec(), label = "rowColor")
    val scale by animateFloatAsState(if (lifted) 1.02f else 1f, YoinMotion.fastSpatialSpec(), label = "rowScale")
    Surface(
        shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom),
        color = color,
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        content = content,
    )
}

/**
 * Moves a row to its new slot on the spatial spring whenever the list reorders under it (a Column has no item
 * animation of its own). The offset is applied in placement, never in composition.
 */
private fun Modifier.animatePlacement(): Modifier = composed {
    val scope = rememberCoroutineScope()
    var target by remember { mutableStateOf(IntOffset.Zero) }
    var animatable by remember { mutableStateOf<Animatable<IntOffset, AnimationVector2D>?>(null) }
    val spec = YoinMotion.defaultSpatialSpec<IntOffset>()
    this
        .onPlaced { target = it.positionInParent().round() }
        .offset {
            val anim = animatable ?: Animatable(target, IntOffset.VectorConverter).also { animatable = it }
            if (anim.targetValue != target) scope.launch { anim.animateTo(target, spec) }
            anim.value - target
        }
}
