package com.gpo.yoin.ui.inbox.image

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.inbox.rememberInboxSprings
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.launch

/** One picture's own part of the page, on its way to its [PictureFrame], dp. */
@Stable
internal class LivePicture(frame: PictureFrame) {
    val width = Animatable(frame.width)
    val height = Animatable(frame.height)

    /** How far it is moved up in its window, ≤ 0. */
    val pan = Animatable(0f)

    /** How much larger than its window two fingers have made it, and how far it is then moved to the left, ≤ 0. */
    val zoom = Animatable(1f)
    val shift = Animatable(0f)

    /** The furthest [pan] and [shift] can go. */
    fun leastPan(frame: PictureFrame): Float = minOf(0f, frame.height - frame.imageHeight * zoom.value)

    fun leastShift(frame: PictureFrame): Float = minOf(0f, frame.width * (1f - zoom.value))
}

/** A picture in the row of them: its [place] in it, and how much of it is there. */
@Stable
internal class ImagePictureSlot(picture: ImagePictureUi, place: Int, shown: Float, frame: PictureFrame, var seen: Boolean) {
    var picture by mutableStateOf(picture)
    var leaving by mutableStateOf(false)
    val place = Animatable(place.toFloat())
    val shown = Animatable(shown)
    val live = LivePicture(frame)
}

/** The pictures side by side, and which one is looked at ([at]: 0 the first; between two while one goes on to the next). */
@Stable
internal class ImagePictureRow(state: InboxImageScreenState, plan: ImagePlan) {
    val slots = mutableStateListOf<ImagePictureSlot>()
    val at = Animatable(state.at.toFloat())

    init {
        state.pictures.mapIndexedTo(slots) { i, it -> ImagePictureSlot(it, i, 1f, plan.frame(it.ratio), seen = i != state.at) }
    }
}

/**
 * The pictures ([ImagePicture]), one in view. A pull to the side goes on to the next, under the finger all the way;
 * words being chosen, a stroke that begins on one picks words, and only one that begins beside them turns the picture
 * (what is under the finger is what is meant). Made larger with two fingers, a picture is moved about until its edge is
 * reached. The keyboard's arrows and TalkBack's actions go on as well.
 */
@Composable
internal fun BoxScope.ImagePictures(
    state: InboxImageScreenState,
    plan: ImagePlan,
    live: LivePlan,
    space: ImageSpace,
    row: ImagePictureRow,
    big: Boolean,
    looked: Float,
    onTurn: (Int) -> Unit,
    onSwap: (String) -> Unit,
    onBig: (Float) -> Unit,
    onPick: (Set<Int>, Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val springs = rememberInboxSprings()
    val haptics = rememberYoinHaptics()
    val density = LocalDensity.current
    val planNow by rememberUpdatedState(plan)
    val stateNow by rememberUpdatedState(state)
    val slots = row.slots
    LaunchedEffect(state.pictures) {
        val here = slots.filterNot { it.leaving }.associateBy { it.picture.id }
        state.pictures.forEachIndexed { i, picture ->
            val old = here[picture.id]
            if (old != null) {
                old.picture = picture
                if (old.place.targetValue != i.toFloat()) scope.launch { old.place.animateTo(i.toFloat(), springs.place) }
            } else {
                val slot = ImagePictureSlot(picture, i, 0f, plan.frame(picture.ratio), seen = true)
                slots += slot
                scope.launch { slot.shown.animateTo(1f, springs.place) }
            }
        }
        val ids = state.pictures.mapTo(HashSet()) { it.id }
        here.values.filter { it.picture.id !in ids }.forEach { slot ->
            slot.leaving = true
            scope.launch {
                slot.shown.animateTo(0f, springs.close)
                slots.remove(slot)
            }
        }
    }
    LaunchedEffect(state.at, state.pictures.size) { if (row.at.targetValue != state.at.toFloat()) row.at.animateTo(state.at.toFloat(), springs.place) }

    fun turn(to: Int, velocity: Float = 0f) {
        val target = to.coerceIn(0, stateNow.pictures.lastIndex.coerceAtLeast(0))
        if (target != stateNow.at) {
            haptics.performTick()
            onTurn(target)
        }
        scope.launch { row.at.animateTo(target.toFloat(), springs.place, velocity) }
    }
    val several = state.pictures.size > 1
    val inView = slots.firstOrNull { it.picture.id == state.picture?.id }
    val zoomed by remember(inView) { derivedStateOf { (inView?.live?.zoom?.value ?: 1f) > 1.01f } }
    // The finger's own way, before it holds back past an end; whether it moves the picture about, or goes on to another.
    var held by remember { mutableFloatStateOf(0f) }
    val moves = remember { arrayOfNulls<Boolean>(1) }
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    // Beside the list they stop short of it.
    val beside = space.sideBySide && !plan.folds
    Box(
        Modifier
            .align(AbsoluteAlignment.TopLeft)
            .at({ 0f }, { live.top.value }, { if (beside) live.columnLeft.value - StageAir else space.width }, { live.height.value })
            .then(if (beside) Modifier.goneBy(StageFade) { row.at.value != row.at.targetValue || row.at.value % 1f != 0f } else Modifier)
            .onKeyEvent { event ->
                val by = when (event.key) {
                    Key.DirectionLeft -> -1
                    Key.DirectionRight -> 1
                    else -> 0
                }
                if (by == 0 || !several) return@onKeyEvent false
                if (event.type == KeyEventType.KeyDown) turn(stateNow.at + by)
                true
            }
            .focusable(enabled = several, interactionSource = source)
            .pointerInput(several) {
                if (!several) return@pointerInput
                var last = 0L
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type != PointerEventType.Scroll) continue
                        val change = event.changes.first()
                        val by = change.scrollDelta
                        if (abs(by.x) <= abs(by.y)) continue
                        event.changes.forEach { it.consume() }
                        // One flick of a trackpad is one picture.
                        if (change.uptimeMillis - last > WheelRestMs) turn(stateNow.at + sign(by.x).toInt())
                        last = change.uptimeMillis
                    }
                }
            }
            .draggable(
                orientation = Orientation.Horizontal,
                enabled = several || zoomed,
                state = rememberDraggableState { delta ->
                    val by = delta / density.density
                    val slot = slots.firstOrNull { it.picture.id == stateNow.picture?.id }
                    if (moves[0] == null) {
                        val least = slot?.live?.leastShift(planNow.frame(slot.picture.ratio)) ?: 0f
                        moves[0] = slot != null && least < 0f && (if (by > 0f) slot.live.shift.value < 0f else slot.live.shift.value > least)
                        held = if (moves[0] == true) slot!!.live.shift.value else row.at.value
                    }
                    if (moves[0] == true && slot != null) {
                        held = (held + by).coerceIn(slot.live.leastShift(planNow.frame(slot.picture.ratio)), 0f)
                        val to = held
                        scope.launch { slot.live.shift.snapTo(to) }
                    } else {
                        held -= by / planNow.step
                        val last = stateNow.pictures.lastIndex.coerceAtLeast(0).toFloat()
                        val to = when {
                            held < 0f -> held * HoldBack
                            held > last -> last + (held - last) * HoldBack
                            else -> held
                        }
                        scope.launch { row.at.snapTo(to) }
                    }
                },
                onDragStarted = { moves[0] = null },
                onDragStopped = { velocity ->
                    if (moves[0] == false) {
                        val by = velocity / density.density
                        val from = stateNow.at
                        val gone = held - from
                        // A flick, or a good part of the way; never past the next one.
                        val to = when {
                            abs(by) > FlickSpeed -> from - (if (by * gone <= 0f) sign(by).toInt() else 0)
                            abs(gone) > TurnFrom -> from + sign(gone).toInt()
                            else -> from
                        }
                        turn(to, -by / planNow.step)
                    }
                    moves[0] = null
                },
            ),
    ) {
        slots.forEach { slot ->
            key(slot) {
                val near by remember(slot) { derivedStateOf { slot.leaving || abs(slot.place.value - row.at.value) < 1f } }
                val current = !slot.leaving && slot.picture.id == state.picture?.id
                if (near || current) {
                    ImagePicture(
                        state = state,
                        slot = slot,
                        current = current,
                        // The wall's piece is the first of them: the page grows out of it.
                        face = slot.picture.id == state.pictures.firstOrNull()?.id,
                        plan = plan,
                        live = live,
                        space = space,
                        turned = { slot.place.value - row.at.value },
                        fades = space.wide,
                        ringed = focused && current,
                        big = big,
                        looked = looked,
                        onTurn = ::turn,
                        onSwap = onSwap,
                        onBig = onBig,
                        onPick = onPick,
                    )
                }
            }
        }
    }
    PicturesBeside(state, plan)
    if (several) ImageDots(state.pictures.size, live) { row.at.value }
}

/** Ends where the list begins; [moving], what goes past there is gone by the last [fade] of it. */
private fun Modifier.goneBy(fade: Dp, moving: () -> Boolean): Modifier = clipToBounds()
    .graphicsLayer { compositingStrategy = if (moving()) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
    .drawWithContent {
        drawContent()
        if (!moving()) return@drawWithContent
        val wide = fade.toPx()
        drawRect(
            Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - wide, endX = size.width),
            topLeft = Offset(size.width - wide, 0f),
            size = Size(wide, size.height),
            blendMode = BlendMode.DstIn,
        )
    }

/** Where one is among the pictures: a dot for each, the one in view a little longer. Many of them go by at the ends. */
@Composable
private fun BoxScope.ImageDots(count: Int, live: LivePlan, at: () -> Float) {
    val scheme = MaterialTheme.colorScheme
    val rest = scheme.onSurfaceVariant.copy(alpha = .32f)
    val on = scheme.onSurfaceVariant
    Canvas(
        Modifier
            .align(AbsoluteAlignment.TopLeft)
            .at({ live.middle.value - DotsMost * DotStep / 2 }, { live.dotsY.value - DotStep / 2 }, { DotsMost * DotStep }, { DotStep }),
    ) {
        val now = at().coerceIn(0f, count - 1f)
        val half = (minOf(count, DotsMost) - 1) / 2f
        val middle = now.coerceIn(half, count - 1f - half)
        for (i in 0 until count) {
            val away = abs(i - middle)
            // The last ones in sight are smaller while there are more beyond them.
            val size = if (count <= DotsMost) 1f else (half + 1f - away).coerceIn(0f, 1f)
            if (size <= 0f) continue
            val lit = (1f - abs(i - now)).coerceIn(0f, 1f)
            // The longer one pushes those after it on.
            val pushed = DotLong * ((now - i).coerceIn(-1f, 1f) / -2f)
            val x = this.size.width / 2 + ((i - middle) * DotStep + pushed).dp.toPx()
            val high = (Dot * (.5f + .5f * size)).dp.toPx()
            val wide = high + (DotLong * lit).dp.toPx()
            drawRoundRect(
                color = lerp(rest, on, lit),
                topLeft = Offset(x - wide / 2, center.y - high / 2),
                size = Size(wide, high),
                cornerRadius = CornerRadius(high / 2),
            )
        }
    }
}

private const val StageAir = 8f
private val StageFade = 32.dp
private const val HoldBack = .2f
private const val FlickSpeed = 400f
private const val TurnFrom = .35f
private const val WheelRestMs = 220L
private const val Dot = 6f
private const val DotLong = 8f
private const val DotStep = 12f
private const val DotsMost = 9
