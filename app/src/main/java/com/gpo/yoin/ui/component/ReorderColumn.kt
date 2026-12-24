package com.gpo.yoin.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker1D
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Between two rows: the segmented list's gap. */
private val ReorderRowGap = 2.dp

/** The fastest a let-go row leaves the finger: the most its spring turns round without swinging far past the slot. */
private val MaxReleaseSpeed = 1000.dp

/** A finger still for this long before it lifts lets go without speed (as VelocityTracker has it). */
private const val FingerRestedMs = 40L

/** Shifts glide in units of this many px, so the spring's own threshold (.01) ends them under half a pixel. */
private const val ReorderUnitPx = 50f

/**
 * A short list whose rows are dragged into order: the landing's Home step and Settings' lyrics sources. Drag a
 * row by its handle, or long-press it anywhere. The same haptics as Home's edit mode (haptic-feedback.md §F):
 * lift = DRAG_START, every slot passed = SEGMENT_TICK, a drop that changed the order = CONFIRM. The rows make
 * way, and a dropped row settles from the finger's speed, on the spatial spring. TalkBack moves a row with
 * Move up / Move down; a keyboard with ↑ / ↓ on its focused handle.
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
    // The row under the finger: it alone is lifted. The row let go last stays above the others until it is in its slot.
    var held by remember { mutableStateOf<RowShift?>(null) }
    var landing by remember { mutableStateOf<RowShift?>(null) }
    // The order as the drag sees it: moved here at once, so two moves inside one frame never read a list that
    // hasn't recomposed yet.
    val liveOrder = remember { mutableListOf<K>() }
    var orderAtLift by remember { mutableStateOf<List<K>>(emptyList()) }
    val currentKeys by rememberUpdatedState(keys)
    val currentOnMove by rememberUpdatedState(onMove)
    val currentOnReordered by rememberUpdatedState(onReordered)

    val scope = rememberCoroutineScope()
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val glideSpec by rememberUpdatedState(if (reduced) snap<Float>() else YoinMotion.defaultSpatialSpec<Float>())

    /** Takes a row to its slot from where it is drawn, at the speed it has. */
    fun glide(shift: RowShift) {
        shift.job?.cancel()
        shift.job = scope.launch {
            animate(shift.px / ReorderUnitPx, 0f, shift.speed / ReorderUnitPx, glideSpec) { value, speed ->
                shift.px = value * ReorderUnitPx
                shift.speed = speed * ReorderUnitPx
            }
            shift.speed = 0f
            if (landing === shift) landing = null
        }
    }

    /** Picks a row up where it is drawn, in its slot or still on its way there. False: another finger holds one. */
    fun lift(shift: RowShift): Boolean {
        if (held != null) return false
        shift.job?.cancel()
        shift.speed = 0f
        if (landing === shift) landing = null
        held = shift
        orderAtLift = currentKeys
        liveOrder.clear()
        liveOrder.addAll(orderAtLift)
        haptics.performDragStart()
        return true
    }

    fun move(from: Int, to: Int) {
        liveOrder.add(to, liveOrder.removeAt(from))
        currentOnMove(from, to)
        haptics.performSegmentTick()
    }

    /** Passes one neighbour: the row's slot moves [by] and the row itself stays under the finger. */
    fun pass(shift: RowShift, from: Int, to: Int, by: Float) {
        move(from, to)
        shift.px -= by
        shift.slot += by
    }

    fun dragBy(key: K, shift: RowShift, dy: Float, gapPx: Int) {
        shift.px += dy
        val index = liveOrder.indexOf(key)
        if (index < 0) return
        // Pass a neighbour once the dragged row's centre crosses the neighbour's centre.
        if (shift.px > 0 && index < liveOrder.lastIndex) {
            val step = ((heights[liveOrder[index + 1]] ?: 0) + gapPx).toFloat()
            if (shift.px > step / 2f) pass(shift, index, index + 1, step)
        } else if (shift.px < 0 && index > 0) {
            val step = ((heights[liveOrder[index - 1]] ?: 0) + gapPx).toFloat()
            if (-shift.px > step / 2f) pass(shift, index, index - 1, -step)
        }
    }

    fun drop(shift: RowShift, speed: Float) {
        if (liveOrder != orderAtLift) {
            haptics.performConfirm()
            currentOnReordered()
        }
        shift.speed = speed
        landing = shift
        held = null
        glide(shift)
    }

    /** Holds the row from now until [pointer] lifts; [over]: what the finger moved past the touch slop. */
    suspend fun AwaitPointerEventScope.dragRow(key: K, shift: RowShift, pointer: PointerId, over: Float = 0f) {
        if (!lift(shift)) return
        val gapPx = ReorderRowGap.roundToPx()
        val tracker = VelocityTracker1D(isDataDifferential = true)
        var movedAt = 0L
        try {
            if (over != 0f) dragBy(key, shift, over, gapPx)
            drag(pointer) { change ->
                val dy = change.positionChange().y
                movedAt = change.uptimeMillis
                tracker.addDataPoint(movedAt, dy)
                dragBy(key, shift, dy, gapPx)
                change.consume()
            }
            // The release belongs to the drag: it isn't a tap on the row.
            currentEvent.changes.forEach { if (it.changedToUp()) it.consume() }
        } finally {
            val now = currentEvent.changes.firstOrNull { it.id == pointer }?.uptimeMillis ?: movedAt
            val limit = MaxReleaseSpeed.toPx()
            drop(shift, if (now - movedAt > FingerRestedMs) 0f else tracker.calculateVelocity().coerceIn(-limit, limit))
        }
    }

    // One step without a drag (TalkBack, keyboard); false at the end of the list.
    fun step(key: K, by: Int): Boolean {
        val from = currentKeys.indexOf(key)
        val to = from + by
        if (held != null || from < 0 || to !in currentKeys.indices) return false
        currentOnMove(from, to)
        haptics.performSegmentTick()
        currentOnReordered()
        return true
    }

    val moveUp = stringResource(R.string.home_edit_move_up)
    val moveDown = stringResource(R.string.home_edit_move_down)
    val rows = @Composable {
        keys.forEachIndexed { index, item ->
            // Keyed: the row under the finger must stay the same composable (and the same gesture) as it moves.
            key(item) {
                // A finger on the handle is the handle's: the row's own long press leaves it alone.
                val press = remember { HandlePress() }
                val interaction = remember { MutableInteractionSource() }
                val shift = remember { RowShift() }
                row(
                    index,
                    held === shift,
                    Modifier
                        .layoutId(shift)
                        .onSizeChanged { heights[item] = it.height }
                        .pointerInput(item) {
                            // Not detectDragGesturesAfterLongPress: once its timeout is up it takes every move, so a
                            // finger that rests on the handle first could no longer drag it.
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (press.onHandle) return@awaitEachGesture
                                val pressed = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                                dragRow(item, shift, pressed.id)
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
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                var over = 0f
                                val start = awaitTouchSlopOrCancellation(down.id) { change, overSlop ->
                                    change.consume()
                                    over = overSlop.y
                                } ?: return@awaitEachGesture
                                dragRow(item, shift, start.id, over)
                            }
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
    // A Column, but one that knows when it gives a row another slot: the row is drawn where it was in that same frame.
    Layout(content = rows, modifier = modifier) { measurables, constraints ->
        val gap = ReorderRowGap.roundToPx()
        var used = 0
        val placeables = measurables.map { segment ->
            val left = (constraints.maxHeight - used).coerceAtLeast(0)
            val room = if (constraints.hasBoundedHeight) left else Constraints.Infinity
            segment
                .measure(Constraints(maxWidth = constraints.maxWidth, maxHeight = room))
                .also { used += it.height + gap }
        }
        val width = constraints.constrainWidth(placeables.maxOfOrNull { it.width } ?: 0)
        layout(width, constraints.constrainHeight((used - gap).coerceAtLeast(0))) {
            var y = 0
            placeables.forEachIndexed { index, segment ->
                val shift = measurables[index].layoutId as RowShift
                if (shift.placeAt(y) && shift !== held) glide(shift)
                segment.placeWithLayer(0, y, zIndex = if (shift === held) 1f else if (shift === landing) 0.5f else 0f) {
                    translationY = shift.px
                }
                y += segment.height + gap
            }
        }
    }
}

/**
 * How far off its slot a row is drawn ([px], read by its layer alone), and the spring that takes it there. The
 * finger moves [px] of the row it holds; every other row gets it from a change of slot.
 */
private class RowShift {
    var px by mutableFloatStateOf(0f)

    /** Where the row's slot is, from the list's top; NaN before it is first placed. */
    var slot = Float.NaN

    /** px per second. */
    var speed = 0f
    var job: Job? = null

    /** The row's slot is at [y] now: it stays where it is drawn. True when the slot moved. */
    fun placeAt(y: Int): Boolean {
        val moved = if (slot.isNaN()) 0f else slot - y
        slot = y.toFloat()
        // Unobserved: [px] is the layer's, a glide must not place the rows again.
        if (moved != 0f) Snapshot.withoutReadObservation { px += moved }
        return moved != 0f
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
    // Let go, the lifted colour stays as long as the glide: sooner, the row is one block with the one it still covers.
    // Under reduced motion there is no glide to wait for.
    val glides = LocalMotionProfile.current != MotionProfile.AdaptiveReduced
    val color by animateColorAsState(
        if (lifted) scheme.surfaceContainerHighest else scheme.surfaceBright,
        if (lifted || !glides) YoinMotion.defaultEffectsSpec() else YoinMotion.slowEffectsSpec(),
        label = "rowColor",
    )
    val scale by animateFloatAsState(if (lifted) 1.02f else 1f, YoinMotion.fastSpatialSpec(), label = "rowScale")
    Surface(
        shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom),
        color = color,
        // Named, or it would be looked up by a colour on its way between two: black for as long as that lasts.
        contentColor = scheme.onSurface,
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        content = content,
    )
}
