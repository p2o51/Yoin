package com.gpo.yoin.ui.memories.cards

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/*
 * YOI-96 round 3, live (debug only): [MonthDecksProto] driven by real input, for the owner to judge the motion
 * on a device. The list scrolls; a tap on a month opens its deck (t 0 → 1 on a linear clock, the curves are the
 * frames' own: the spatial spring for place and size, emphasized decelerate for colour and fades); the stream
 * snaps one card at a time on the spatial spring; pulled up past the last card the hint arms at [CollapseAt]
 * and letting go folds the cards back into the deck at its place in the list. Back, or the bar's back button,
 * folds too, carrying the finger's speed (back uses a default). A deck sinks under the finger while it is pressed;
 * the arm point gives the app's threshold haptic.
 */

/** The open: long enough to read the lift, the fill and the fan one beat apart. */
private const val OpenMillis = 1150

/**
 * The fold: the cards gather one after another (36 ms apart; the last lands at about half way), the fill
 * shrinking into the deck with them, then the list comes back and the deck settles with a bounce.
 */
private const val FoldMillis = 1100

/** A fold with no finger behind it (back, the bar's back button) still leaves moving up, at this speed (dp/s). */
private const val FoldDefaultVelocity = 700f

/** M3 expressive default spatial spring (YoinMotion's spatial spec). */
private const val SpatialDamping = 0.8f
private const val SpatialStiffness = 380f

private fun spatial() = spring<Float>(SpatialDamping, SpatialStiffness)

@Composable
internal fun MonthDecksLive(deck: CardsDeck) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val l = remember(maxWidth, maxHeight) { deckLayout(maxWidth, maxHeight) }
        val all = remember(deck, l) { months(deck, l) }
        val viewport = with(density) { maxHeight.toPx() }
        val maxScroll = with(density) { (listBottom(all, l) + 64.dp).toPx() - viewport }.coerceAtLeast(0f)

        var listScroll by remember { mutableFloatStateOf(0f) }
        var open by remember { mutableStateOf<Int?>(null) }
        var t by remember { mutableFloatStateOf(0f) }
        var closing by remember { mutableStateOf(false) }
        var position by remember { mutableFloatStateOf(0f) }
        var pull by remember { mutableFloatStateOf(0f) } // dp
        var busy by remember { mutableStateOf(false) }
        var settle by remember { mutableStateOf<Job?>(null) }
        var dragFrom by remember { mutableFloatStateOf(0f) }
        var pressed by remember { mutableStateOf<Int?>(null) }

        val step = with(density) { (l.fh + l.gap).toPx() }
        val pxPerDp = density.density

        fun openMonth(index: Int) {
            if (busy || open != null) return
            open = index
            position = 0f
            pull = 0f
            closing = false
            busy = true
            scope.launch {
                animate(0f, 1f, animationSpec = tween(OpenMillis, easing = LinearEasing)) { v, _ -> t = v }
                busy = false
            }
        }

        /** Folds; [upward] is the finger's speed up the screen as it let go, dp/s (the cards carry it). */
        fun fold(upward: Float = FoldDefaultVelocity) {
            if (open == null || closing) return
            settle?.cancel()
            closing = true
            busy = true
            scope.launch {
                val from = t
                val pulled = pull
                coroutineScope {
                    launch {
                        val clock = tween<Float>((FoldMillis * from).roundToInt(), easing = LinearEasing)
                        animate(from, 0f, animationSpec = clock) { v, _ -> t = v }
                    }
                    // the stretch past the end keeps the finger's momentum: the cards go on up a little on the
                    // spatial spring before it brings them back as they gather (no dead stop)
                    launch {
                        animate(pulled, 0f, initialVelocity = upward.coerceIn(0f, 4000f), animationSpec = spatial()) { v, _ ->
                            pull = v
                        }
                    }
                }
                open = null
                closing = false
                position = 0f
                busy = false
            }
        }

        BackHandler(enabled = open != null) { fold() }

        val n = open?.let { all[it].cards.size } ?: 0
        val haptics = rememberYoinHaptics()
        val streamDrag = rememberDraggableState { delta ->
            if (busy) return@rememberDraggableState
            val wasArmed = pull >= CollapseAt.value
            // finger up (delta < 0) moves the stream forward
            val forward = -delta
            if (pull > 0f || (position >= n - 1 && forward > 0f)) {
                // past the last card: a stretch with some weight to it
                val give = if (forward > 0f) 0.55f * (1f - pull / 220f).coerceAtLeast(0.1f) else 0.55f
                pull = (pull + forward / pxPerDp * give).coerceAtLeast(0f)
                if (pull == 0f && forward < 0f) position += forward / step
            } else {
                var next = position + forward / step
                if (next < 0f) next = position + forward / step * 0.35f // the top gives a little
                position = next.coerceIn(-0.18f, (n - 1).toFloat())
            }
            // the arm point, felt: the app's threshold haptic on the way past it, a light tick taking it back
            val armed = pull >= CollapseAt.value
            if (armed && !wasArmed) haptics.performThreshold()
            if (!armed && wasArmed) haptics.performLightTick()
        }
        val streamModifier = Modifier
            .draggable(
                state = streamDrag,
                orientation = Orientation.Vertical,
                enabled = open != null && !closing,
                onDragStarted = {
                    settle?.cancel()
                    dragFrom = position.roundToInt().toFloat()
                },
                onDragStopped = { velocity ->
                    if (busy) return@draggable
                    if (pull >= CollapseAt.value) {
                        fold(upward = -velocity / pxPerDp)
                        return@draggable
                    }
                    // one card at a time, like a pager: a flick moves one on, a slow drag goes to the nearest
                    val v = -velocity / step // cards per second, forward positive
                    val flick = 360f * pxPerDp // px/s
                    val target = when {
                        -velocity > flick -> dragFrom + 1f
                        -velocity < -flick -> dragFrom - 1f
                        else -> position.roundToInt().toFloat()
                    }.coerceIn(maxOf(0f, dragFrom - 1f), minOf((n - 1).toFloat(), dragFrom + 1f))
                    settle = scope.launch {
                        coroutineScope {
                            launch {
                                animate(position, target, initialVelocity = v, animationSpec = spatial()) { p, _ ->
                                    position = p
                                }
                            }
                            launch {
                                animate(pull, 0f, animationSpec = spatial()) { p, _ -> pull = p }
                            }
                        }
                    }
                },
            )
            .pointerInput(open) {
                detectTapGestures { at ->
                    // the open bar's back button
                    if (open != null && !busy && at.x < 80.dp.toPx() && at.y < l.bar.toPx()) fold()
                }
            }

        val listState = rememberScrollableState { delta ->
            val old = listScroll
            listScroll = (listScroll - delta).coerceIn(0f, maxScroll)
            old - listScroll
        }
        val listModifier = Modifier
            .scrollable(listState, Orientation.Vertical, enabled = open == null)
            .pointerInput(all) {
                fun deckAt(at: androidx.compose.ui.geometry.Offset): Int {
                    val y = at.y + listScroll
                    return all.indexOfFirst { m ->
                        y >= m.y.toPx() && y <= (m.y + l.deckHeight(m.cards.size)).toPx() &&
                            at.x >= m.x.toPx() && at.x <= (m.x + l.cw).toPx()
                    }
                }
                detectTapGestures(
                    // the deck under the finger sinks until it lets go (or the list takes the drag)
                    onPress = { at ->
                        if (open == null && !busy) {
                            pressed = deckAt(at).takeIf { it >= 0 }
                            tryAwaitRelease()
                            pressed = null
                        }
                    },
                    onTap = { at ->
                        if (open != null || busy) return@detectTapGestures
                        val hit = deckAt(at)
                        if (hit >= 0) openMonth(hit)
                    },
                )
            }

        Box(Modifier.fillMaxSize().then(if (open == null) listModifier else streamModifier)) {
            MonthDecksProto(
                deck = deck,
                open = open,
                motion = MonthDeckMotion(t = t, position = position, pull = pull.dp, closing = closing),
                listScroll = { listScroll },
                pressed = pressed,
            )
        }
    }
}
