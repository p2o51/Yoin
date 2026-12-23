package com.gpo.yoin.ui.memories.decks

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.navigation.back.MemoryDeckPredictiveBack
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/*
 * YOI-96: All Memories, live: [MemoryDecksFrame] driven by real input. The list scrolls; a tap on a month opens its deck (t 0 → 1 on a linear clock, the curves are the
 * frames' own: the spatial spring for place and size, emphasized decelerate for colour and fades); the stream
 * snaps one card at a time on the spatial spring; pulled up past the last card the hint arms at [CollapseAt]
 * and letting go folds the cards back into the deck at its place in the list. Back, or the bar's back button,
 * folds too, carrying the finger's speed (the button uses a default). System back previews the fold: over the
 * first half of the gesture the cards around the one in view draw in toward it (MemoryDeckPredictiveBack); let go,
 * the fold leaves from there; called off, they spring back. Back while the deck is still opening runs the opening
 * back from where it is. With reduced motion a deck is open or folded at once. A deck sinks under the finger while it is pressed;
 * the arm point gives the app's threshold haptic.
 */

/** The open: long enough to read the lift, the fill and the fan one beat apart. */
private const val OpenMillis = 1150

/**
 * The fold: the cards gather one after another (36 ms apart; the last lands at about half way), the fill
 * shrinking into the deck with them, then the list comes back and the deck settles with a bounce.
 */
private const val FoldMillis = 1100

/** From here on the opening's clock has nothing left to move: back folds as from the open deck. */
private const val OpenLandsAt = 0.85f

/** A fold with no finger behind it (back, the bar's back button) still leaves moving up, at this speed (dp/s). */
private const val FoldDefaultVelocity = 700f

/**
 * The page. [onBack] leaves it (from the list; with a deck open, back folds the deck). [onOpenCard] opens what a
 * card is of. [focusKey], a card's [MemoryCard.key]: the page opens on it, see [OpenFocusedDeckExpanded].
 */
@Composable
internal fun MemoryDecksPage(
    deck: MemoryCardSet,
    onBack: () -> Unit,
    onOpenCard: (MemoryCard) -> Unit,
    focusKey: String? = null,
    /** The status bar's height: the page lays out under it; an open deck's fill runs up behind it. */
    topInset: Dp = 0.dp,
    /** The tips' demo plays the page's gestures through it; null in the app. */
    hands: MemoryDecksHands? = null,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val spatial = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Expressive)
    // The profile flips at runtime, and the tap handlers below outlive a composition: they read it as it is then.
    val reduced by rememberUpdatedState(LocalMotionProfile.current == MotionProfile.AdaptiveReduced)
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    BoxWithConstraints(Modifier.fillMaxSize().padding(top = topInset)) {
        val l = remember(maxWidth, maxHeight) { deckLayout(maxWidth, maxHeight) }
        val locale = LocalConfiguration.current.locales[0]
        val all = remember(deck, l, locale) { months(deck, l, locale) }
        val viewport = with(density) { maxHeight.toPx() }
        val maxScroll = if (all.isEmpty()) {
            0f
        } else {
            with(density) { (listBottom(all, l) + 64.dp).toPx() - viewport }.coerceAtLeast(0f)
        }

        var listScroll by rememberSaveable { mutableFloatStateOf(0f) }
        var open by rememberSaveable { mutableStateOf<Int?>(null) }
        var t by rememberSaveable { mutableFloatStateOf(0f) }
        var closing by remember { mutableStateOf(false) }
        var position by rememberSaveable { mutableFloatStateOf(0f) }
        var pull by remember { mutableFloatStateOf(0f) } // dp
        var busy by remember { mutableStateOf(false) }
        var opening by remember { mutableStateOf<Job?>(null) }
        var folding by remember { mutableStateOf(false) }
        var settle by remember { mutableStateOf<Job?>(null) }
        var dragFrom by remember { mutableFloatStateOf(0f) }
        var pressed by remember { mutableStateOf<Int?>(null) }
        // system back's preview of the fold, 0..1 (held through the fold it starts)
        val backShrink = remember { Animatable(0f) }

        // the cards changed under an open deck (a write elsewhere, an account gone): back to the list. (The snap's
        // spring overshoots the last card by a hair: that is not a card gone.)
        val cardGone by remember(all) {
            derivedStateOf { open?.let { it >= all.size || position.roundToInt() > all[it].cards.lastIndex } == true }
        }
        if (cardGone) {
            open = null
            t = 0f
            position = 0f
        }

        // opened on a card (the widget's memory): its deck open at it, or the list scrolled to its deck
        var focused by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(focusKey, all) {
            if (focused || focusKey == null || all.isEmpty()) return@LaunchedEffect
            val (index, card) = focusedCard(all, focusKey) ?: return@LaunchedEffect
            focused = true
            listScroll = with(density) { (all[index].y - l.listTop).toPx() }.coerceIn(0f, maxScroll)
            if (OpenFocusedDeckExpanded) {
                open = index
                position = card.toFloat()
                t = 1f
            }
        }

        val step = with(density) { (l.fh + l.gap).toPx() }
        val pxPerDp = density.density
        // the position counts cards: half a pixel of one is where its snap has landed
        val snap = YoinMotion.spatialSpring(visibilityThreshold = 0.5f / step, role = YoinMotionRole.Expressive)

        fun openMonth(index: Int) {
            if (busy || open != null) return
            open = index
            position = 0f
            pull = 0f
            closing = false
            if (reduced) {
                t = 1f
                return
            }
            busy = true
            opening = scope.launch {
                backShrink.snapTo(0f)
                animate(0f, 1f, animationSpec = tween(OpenMillis, easing = LinearEasing)) { v, _ -> t = v }
                busy = false
            }
        }

        fun folded() {
            open = null
            closing = false
            folding = false
            position = 0f
            busy = false
        }

        /** Folds; [upward] is the finger's speed up the screen as it let go, dp/s (the cards carry it). */
        fun fold(upward: Float = FoldDefaultVelocity) {
            if (open == null || folding) return
            settle?.cancel()
            opening?.cancel()
            if (reduced) {
                t = 0f
                pull = 0f
                folded()
                scope.launch { backShrink.snapTo(0f) }
                return
            }
            folding = true
            busy = true
            // the fold's own two beats start from the open deck; an opening not there yet runs back the way it came
            closing = t >= OpenLandsAt
            if (closing) t = 1f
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
                    if (closing) {
                        launch {
                            animate(pulled, 0f, initialVelocity = upward.coerceIn(0f, 4000f), animationSpec = spatial) { v, _ ->
                                pull = v
                            }
                        }
                    }
                }
                folded()
                backShrink.snapTo(0f)
            }
        }

        /** Snaps the stream to card [target] on the spatial spring, starting at [velocity] cards a second. */
        fun settleTo(target: Float, velocity: Float = 0f) {
            settle?.cancel()
            if (reduced) {
                position = target
                pull = 0f
                return
            }
            settle = scope.launch {
                coroutineScope {
                    launch {
                        animate(position, target, initialVelocity = velocity, animationSpec = snap) { p, _ ->
                            position = p
                        }
                    }
                    launch { animate(pull, 0f, animationSpec = spatial) { p, _ -> pull = p } }
                }
            }
        }

        // back's own fold leaves from the preview's pose, which already moves down the page: no upward kick
        MemoryDeckPredictiveBack(
            enabled = open != null,
            shrink = backShrink,
            canPreview = !folding,
        ) { gesture -> if (gesture) fold(upward = 0f) else fold() }

        val n = open?.let { all.getOrNull(it)?.cards?.size } ?: 0
        val haptics = rememberYoinHaptics()
        fun dragStream(delta: Float, buzz: Boolean = true) {
            if (busy) return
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
            if (!buzz) return
            val armed = pull >= CollapseAt.value
            if (armed && !wasArmed) haptics.performThreshold()
            if (!armed && wasArmed) haptics.performLightTick()
        }

        fun startStreamDrag() {
            settle?.cancel()
            dragFrom = position.roundToInt().toFloat()
        }

        fun endStreamDrag(velocity: Float) {
            if (busy) return
            if (pull >= CollapseAt.value) {
                fold(upward = -velocity / pxPerDp)
                return
            }
            // one card at a time, like a pager: a flick moves one on, a slow drag goes to the nearest
            val flick = 360f * pxPerDp // px/s
            val target = when {
                -velocity > flick -> dragFrom + 1f
                -velocity < -flick -> dragFrom - 1f
                else -> position.roundToInt().toFloat()
            }.coerceIn(maxOf(0f, dragFrom - 1f), minOf((n - 1).toFloat(), dragFrom + 1f))
            settleTo(target, velocity = -velocity / step)
        }

        val streamDrag = rememberDraggableState { delta -> dragStream(delta) }
        val streamModifier = Modifier
            .draggable(
                state = streamDrag,
                orientation = Orientation.Vertical,
                enabled = open != null && !folding,
                onDragStarted = { startStreamDrag() },
                onDragStopped = { velocity -> endStreamDrag(velocity) },
            )
            .pointerInput(open, l) {
                detectTapGestures { at ->
                    val month = open?.let(all::getOrNull) ?: return@detectTapGestures
                    if (busy) return@detectTapGestures
                    // the card in focus opens; a neighbour peeking at the edge comes into focus
                    val focus = position.roundToInt()
                    val rel = (at.y - l.top.toPx()) / step
                    val hit = focus + kotlin.math.floor(rel).toInt()
                    val inCard = at.x in l.fx.toPx()..(l.fx + l.fw).toPx() &&
                        (at.y - l.top.toPx()) - kotlin.math.floor(rel) * step <= l.fh.toPx()
                    when {
                        !inCard || hit !in month.cards.indices -> Unit
                        hit == focus -> onOpenCard(month.cards[hit])
                        else -> settleTo(hit.toFloat())
                    }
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

        if (hands != null) {
            SideEffect {
                hands.press = { index -> pressed = index }
                hands.tapDeck = { index -> openMonth(index) }
                hands.startDrag = { startStreamDrag() }
                hands.dragBy = { delta -> dragStream(delta, buzz = false) }
                hands.endDrag = { velocity -> endStreamDrag(velocity) }
            }
        }

        // read where it is used, in the layout and draw passes: a frame of the flight composes nothing
        val motion = remember {
            { MemoryDeckMotion(t = t, position = position, pull = pull.dp, closing = closing, back = backShrink.value) }
        }
        val lifted by remember { derivedStateOf { t > 0f } }
        val actions = remember(all, onBack, onOpenCard) {
            MemoryDecksActions(
                back = onBack,
                openDeck = { openMonth(it) },
                fold = { fold() },
                openCard = onOpenCard,
            )
        }
        Box(Modifier.fillMaxSize().then(if (open == null) listModifier else streamModifier)) {
            // the open deck's fill runs on up behind the status bar (the frame draws the rest of it)
            open?.let(all::getOrNull)?.takeIf { lifted }?.let { m ->
                val fill = stageColors(deck.art(m.cards.first()).palette, dark, MaterialTheme.colorScheme).page
                Box(
                    Modifier
                        .offset(y = -topInset)
                        .fillMaxWidth()
                        .height(topInset)
                        .graphicsLayer { alpha = fillGrow(motion(), m.cards.size) }
                        .background(fill),
                )
            }
            MemoryDecksFrame(
                deck = deck,
                open = open,
                motion = motion,
                listScroll = { listScroll },
                pressed = pressed,
                actions = actions,
            )
        }
    }
}

/**
 * The page's own gestures without a finger, for the tips' demo: what a press, a tap on a deck and a vertical drag
 * through the open one do (px down the screen, px/s). The page fills them in; the app passes none.
 */
internal class MemoryDecksHands {
    var press: (deck: Int?) -> Unit = {}
    var tapDeck: (deck: Int) -> Unit = {}
    var startDrag: () -> Unit = {}
    var dragBy: (delta: Float) -> Unit = {}
    var endDrag: (velocity: Float) -> Unit = {}
}

/**
 * Opened on a card (the Memories widget's memory): true opens its deck at that card; false shows the list
 * collapsed, scrolled to its deck. Owner 2026-12-18: open (option A).
 */
internal const val OpenFocusedDeckExpanded = true

/**
 * The deck and the card in it that [focusKey] names: a card's own [MemoryCard.key], else the newest card of that
 * album (the widget sends an album's ledger key, and an album with only song scores is a card per song). Null when
 * no card is of it.
 */
internal fun focusedCard(all: List<Month>, focusKey: String): Pair<Int, Int>? {
    fun find(match: (MemoryCard) -> Boolean): Pair<Int, Int>? {
        all.forEachIndexed { i, m ->
            val k = m.cards.indexOfFirst(match)
            if (k >= 0) return i to k
        }
        return null
    }
    return find { it.key == focusKey } ?: find { it.album.key == focusKey }
}
