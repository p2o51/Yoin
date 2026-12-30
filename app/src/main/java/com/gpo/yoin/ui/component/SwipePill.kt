package com.gpo.yoin.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** How far a row is pulled (of its width) before letting go commits it; the haptic tick sits on the line. */
private const val SwipeCommitFraction = 0.38f

/** A fling this fast commits it whatever the distance (px/s). */
private const val SwipeCommitVelocity = 1_400f

/** How far across the slide is when the fold may begin, and the beat the filled pill holds first. */
private const val FoldStartFraction = 0.97f
private const val FoldHoldMs = 120L

/** This wide, the pill is as tall as its row. */
private val PillRound = 48.dp

/** The beat of a row that comes back: nothing folds, so the words are read before it returns. */
private const val ReadHoldMs = 420L

/**
 * What a row's pull toward one side does, and how its pill looks: tonal until the line ([icon], [container]), then
 * the accent ([armedIcon], [armedContainer]) with [label], and [doneLabel] once let go. [label] is also the
 * TalkBack action. [onCommit] runs after the row has slid off and folded (or, where it [folds] not, turned back). Not [enabled]: the row doesn't pull
 * that way.
 */
@Immutable
internal class SwipePillAction(
    val icon: ImageVector,
    val armedIcon: ImageVector,
    val label: String,
    val doneLabel: String,
    val container: Color,
    val onContainer: Color,
    val armedContainer: Color,
    val onArmedContainer: Color,
    val enabled: Boolean = true,
    /** False: the row says what was done and comes back, instead of folding away. */
    val folds: Boolean = true,
    /** True: it opens something else in the row's place; done as it is let go, the row back at once ([folds] aside). */
    val opens: Boolean = false,
    val onCommit: () -> Unit,
)

/**
 * A row's swipe: [offset] (px; < 0: pulled toward the start, > 0: pulled toward the end, whatever the layout
 * direction) and [collapse] (0 → 1: the row's height folding away once done). One model for the drag, the release
 * and the buttons, so all of them look the same; renders drive it directly.
 */
@Stable
internal class SwipePillState {
    val offset = Animatable(0f)
    val collapse = Animatable(0f)
    var widthPx by mutableFloatStateOf(1f)

    /** Whether the row pulls toward the start, and toward the end. */
    var allowStart by mutableStateOf(true)
    var allowEnd by mutableStateOf(true)

    /** -1 once committed toward the start, +1 toward the end, 0 before. */
    var committed by mutableIntStateOf(0)
        private set

    private val line: Float get() = widthPx * SwipeCommitFraction

    /** The pull is past the line toward the start. */
    val armedStart: Boolean get() = committed < 0 || (committed == 0 && -offset.value >= line)

    /** The pull is past the line toward the end. */
    val armedEnd: Boolean get() = committed > 0 || (committed == 0 && offset.value >= line)

    val armed: Boolean get() = armedStart || armedEnd

    /** The row is on its way out, or folded: anything but its full height at rest or in the hand. */
    val leaving: Boolean get() = committed != 0 || collapse.value > 0f

    /** 0 at rest, 1 at the commit line, either way. */
    val pull: Float get() = (abs(offset.value) / line).coerceIn(0f, 1.6f)

    suspend fun dragBy(delta: Float) {
        if (committed != 0) return
        offset.snapTo(
            (offset.value + delta).coerceIn(if (allowStart) -widthPx else 0f, if (allowEnd) widthPx else 0f),
        )
    }

    /** Where a release at [velocity] goes: -1 the start, +1 the end, 0 springs back (a fling the row can't take). */
    fun releaseDirection(velocity: Float): Int = when {
        committed != 0 -> 0
        allowStart && (armedStart || velocity < -SwipeCommitVelocity && offset.value < 0f) -> -1
        allowEnd && (armedEnd || velocity > SwipeCommitVelocity && offset.value > 0f) -> 1
        else -> 0
    }

    suspend fun settle(
        velocity: Float,
        slide: FiniteAnimationSpec<Float>,
        fold: FiniteAnimationSpec<Float>,
        onStart: () -> Unit,
        onEnd: () -> Unit,
        startFolds: Boolean = true,
        endFolds: Boolean = true,
        startOpens: Boolean = false,
        endOpens: Boolean = false,
    ) {
        when (releaseDirection(velocity)) {
            -1 -> if (startOpens) open(slide, onStart) else commit(-1, slide, fold, startFolds, onStart)
            1 -> if (endOpens) open(slide, onEnd) else commit(1, slide, fold, endFolds, onEnd)
            else -> if (committed == 0) offset.animateTo(0f, slide)
        }
    }

    /**
     * The row slides off toward [direction] (-1 the start, +1 the end), its pill filling the row and saying so;
     * the fold starts as the slide lands (not when its spring has fully settled), so the confirmation reads for a
     * beat and no longer. A row that doesn't fold ([folds]) comes back instead, done.
     */
    suspend fun commit(
        direction: Int,
        slide: FiniteAnimationSpec<Float>,
        fold: FiniteAnimationSpec<Float>,
        folds: Boolean = true,
        onDone: () -> Unit,
    ) {
        // Once is enough: a second tap on the row's own button mid-slide does nothing.
        if (committed != 0) return
        committed = direction
        coroutineScope {
            val sliding = launch { offset.animateTo(direction * widthPx, slide) }
            val landing = launch { snapshotFlow { abs(offset.value) >= widthPx * FoldStartFraction }.first { it } }
            // A row that got wider mid-slide lands short of the new width: the slide's end counts too.
            sliding.invokeOnCompletion { landing.cancel() }
            landing.join()
            delay(if (folds) FoldHoldMs else ReadHoldMs)
            if (folds) collapse.animateTo(1f, fold)
        }
        onDone()
        if (folds) return
        offset.animateTo(0f, slide)
        committed = 0
    }

    /** Let go to open something: that comes now, and the row goes back. */
    suspend fun open(slide: FiniteAnimationSpec<Float>, onOpen: () -> Unit) {
        onOpen()
        offset.animateTo(0f, slide)
    }

    /** What was asked for didn't happen: the row is back where it was, unfolding with [fold]. */
    suspend fun restore(fold: FiniteAnimationSpec<Float>) {
        offset.snapTo(0f)
        committed = 0
        collapse.animateTo(0f, fold)
    }
}

/**
 * Swipe states by entry id (so a row keeps its own while the list moves). A row that leaves the list drops its
 * state, so one that comes back (a library write that failed) starts at rest.
 */
@Stable
internal class SwipePillStates {
    private val map = mutableStateMapOf<String, SwipePillState>()

    operator fun get(id: String): SwipePillState = map.getOrPut(id) { SwipePillState() }

    /** [id]'s state if its row has one yet. */
    fun peek(id: String): SwipePillState? = map[id]

    fun retain(ids: Set<String>) {
        map.keys.retainAll(ids)
    }
}

@Composable
internal fun rememberSwipePillStates(): SwipePillStates = remember { SwipePillStates() }

/** The pulls of the row around, as actions; [swipePillActions] puts them where TalkBack lands. */
private val LocalSwipePillActions = compositionLocalOf<List<CustomAccessibilityAction>> { emptyList() }

/**
 * On a swiping row's own clickable: TalkBack's focus lands there, not on the frame around it (a clickable never merges
 * into its parent), and reads the actions of the node it is on.
 */
@Composable
internal fun Modifier.swipePillActions(): Modifier {
    val actions = LocalSwipePillActions.current
    return if (actions.isEmpty()) this else semantics { customActions = actions }
}

/**
 * A row that swipes, as every one in Yoin does (YOI-164): the pills behind it, the pull, the fold once done, and
 * the pulls as TalkBack actions (a clickable row takes them with [swipePillActions]). [toStart] and [toEnd] are what each way does (null: nothing that way). [content]
 * gets both commits to run from its own buttons, so they look the same as the pulls.
 *
 * [gesturesEnabled] false pauses the pull without touching the row's structure (a gesture inside it goes on).
 * [scope] runs the commit: a list whose row may scroll away before it is done passes its own.
 */
@Composable
internal fun SwipePillFrame(
    swipe: SwipePillState,
    toStart: SwipePillAction?,
    toEnd: SwipePillAction?,
    modifier: Modifier = Modifier,
    gesturesEnabled: Boolean = true,
    scope: CoroutineScope = rememberCoroutineScope(),
    // What the row does that isn't a pull, after them (TalkBack reads one list of actions for a row).
    moreActions: List<CustomAccessibilityAction> = emptyList(),
    content: @Composable (commitStart: () -> Unit, commitEnd: () -> Unit) -> Unit,
) {
    val haptics = rememberYoinHaptics()
    val slide = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Expressive)
    val fold = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Standard)
    val canStart = toStart?.enabled == true
    val canEnd = toEnd?.enabled == true
    val gestures by rememberUpdatedState(gesturesEnabled)
    SideEffect {
        swipe.allowStart = canStart
        swipe.allowEnd = canEnd
    }
    LaunchedEffect(swipe) {
        // A tick as the pull crosses the line, either way, in either direction.
        var was = swipe.armed
        snapshotFlow { swipe.armed }.collect { now ->
            if (now != was && swipe.committed == 0) haptics.performTick()
            was = now
        }
    }
    // The pull was paused with the row in the hand: it goes back, whatever the gesture reports.
    LaunchedEffect(swipe, gesturesEnabled) {
        if (!gesturesEnabled && swipe.committed == 0 && swipe.offset.value != 0f) {
            scope.launch { swipe.offset.animateTo(0f, slide) }
        }
    }
    // Scrolled away in the hand: the drag never says it ended.
    val currentScope by rememberUpdatedState(scope)
    DisposableEffect(swipe) {
        onDispose {
            if (swipe.committed == 0 && swipe.offset.value != 0f) currentScope.launch { swipe.offset.animateTo(0f, slide) }
        }
    }
    val commitStart: () -> Unit = {
        haptics.performConfirm()
        if (toStart?.opens == true) {
            toStart.onCommit()
        } else {
            scope.launch { swipe.commit(-1, slide, fold, toStart?.folds != false) { toStart?.onCommit?.invoke() } }
        }
    }
    val commitEnd: () -> Unit = {
        haptics.performConfirm()
        if (toEnd?.opens == true) {
            toEnd.onCommit()
        } else {
            scope.launch { swipe.commit(1, slide, fold, toEnd?.folds != false) { toEnd?.onCommit?.invoke() } }
        }
    }
    // The pulls, as actions for TalkBack and switch access.
    val pullActions = listOfNotNull(
        toStart?.takeIf { canStart }?.let { action ->
            CustomAccessibilityAction(action.label) {
                commitStart()
                true
            }
        },
        toEnd?.takeIf { canEnd }?.let { action ->
            CustomAccessibilityAction(action.label) {
                commitEnd()
                true
            }
        },
    ) + moreActions
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                // Here, not onSizeChanged: a row given a fresh state at the same size needs its width too.
                swipe.widthPx = placeable.width.toFloat().coerceAtLeast(1f)
                val height = (placeable.height * (1f - swipe.collapse.value)).roundToInt().coerceAtLeast(0)
                layout(placeable.width, height) { placeable.place(0, 0) }
            },
    ) {
        toStart?.let { SwipePill(swipe, it, toStart = true, modifier = Modifier.matchParentSize()) }
        toEnd?.let { SwipePill(swipe, it, toStart = false, modifier = Modifier.matchParentSize()) }
        Box(
            modifier = Modifier
                .offset { IntOffset(swipe.offset.value.roundToInt(), 0) }
                .semantics { customActions = pullActions }
                .draggable(
                    orientation = Orientation.Horizontal,
                    enabled = gesturesEnabled && (canStart || canEnd),
                    // [SwipePillState.offset] counts toward the end; so does the finger, in either direction.
                    reverseDirection = LocalLayoutDirection.current == LayoutDirection.Rtl,
                    state = rememberDraggableState { delta -> scope.launch { swipe.dragBy(delta) } },
                    onDragStopped = { velocity ->
                        scope.launch {
                            if (!gestures) {
                                if (swipe.committed == 0) swipe.offset.animateTo(0f, slide)
                                return@launch
                            }
                            // The confirm only for a release that goes through (a fling the row can't take
                            // springs back, silent).
                            if (swipe.releaseDirection(velocity) != 0) haptics.performConfirm()
                            swipe.settle(
                                velocity = velocity,
                                slide = slide,
                                fold = fold,
                                onStart = { toStart?.onCommit?.invoke() },
                                onEnd = { toEnd?.onCommit?.invoke() },
                                startFolds = toStart?.folds != false,
                                endFolds = toEnd?.folds != false,
                                startOpens = toStart?.opens == true,
                                endOpens = toEnd?.opens == true,
                            )
                        }
                    },
                ),
        ) {
            CompositionLocalProvider(LocalSwipePillActions provides pullActions) { content(commitStart, commitEnd) }
        }
    }
}

/**
 * The pill a row's pull opens behind it: as wide as the pull, tonal until the line, then the accent with the
 * done mark (an effects spring for the colour, the icon popping on the expressive spring). Committed, it fills
 * the row and says so, and fades as the row folds. [toStart]: the pull toward the start, the pill at the end;
 * otherwise the pull toward the end, the pill at the start.
 */
@Composable
private fun SwipePill(
    swipe: SwipePillState,
    action: SwipePillAction,
    toStart: Boolean,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val armed = if (toStart) swipe.armedStart else swipe.armedEnd
    val container by animateColorAsState(
        targetValue = if (armed) action.armedContainer else action.container,
        animationSpec = YoinMotion.effectsSpring(),
        label = "swipePill",
    )
    val content by animateColorAsState(
        targetValue = if (armed) action.onArmedContainer else action.onContainer,
        animationSpec = YoinMotion.effectsSpring(),
        label = "swipePillContent",
    )
    val pulled = if (toStart) -swipe.offset.value else swipe.offset.value
    val widthDp = with(density) { (pulled - 8.dp.toPx()).coerceAtLeast(0f).toDp() }
    // How far the label is in: the icon glides aside for it instead of jumping as it appears.
    val labelled = armed && widthDp > LabelMinPill
    val said = animateFloatAsState(
        targetValue = if (labelled) 1f else 0f,
        animationSpec = YoinMotion.fastEffectsSpec(),
        label = "swipePillLabel",
    )
    val saying by remember { derivedStateOf { said.value > 0f } }
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    Box(modifier, contentAlignment = if (toStart) Alignment.CenterEnd else Alignment.CenterStart) {
        if (pulled <= 0.5f) return@Box
        val wide = with(density) { widthDp.toPx() }
        val round = with(density) { PillRound.toPx() }
        Box(
            modifier = Modifier
                .padding(vertical = 6.dp)
                .padding(start = if (toStart) 0.dp else 8.dp, end = if (toStart) 8.dp else 0.dp)
                .width(widthDp)
                // A drop that grows into the pill, never a line; and no taller than the folding row has room for, so it stays
                // a whole capsule and the row never cuts it.
                .layout { measurable, constraints ->
                    val full = constraints.maxHeight
                    val margins = 12.dp.roundToPx()
                    val room = (((full + margins) * (1f - swipe.collapse.value)).roundToInt() - margins).coerceIn(0, full)
                    val open = (wide / round).coerceIn(0f, 1f)
                    val drop = (wide + (full - wide) * open * open * (3f - 2f * open)).roundToInt()
                    val tall = drop.coerceIn(0, room)
                    val pill = measurable.measure(constraints.copy(minHeight = tall, maxHeight = tall))
                    layout(pill.width, full) { pill.place(0, (room - tall) / 2) }
                }
                .graphicsLayer { alpha = (1f - swipe.collapse.value) * (wide / 2.dp.toPx()).coerceAtMost(1f) }
                .background(container, YoinShapeTokens.Full),
            contentAlignment = Alignment.Center,
        ) {
            // Whole in a drop still smaller than it is.
            val iconScale = (0.6f + 0.4f * swipe.pull).coerceAtMost(1.15f) * (widthDp / 32.dp).coerceIn(0f, 1f)
            val committed = if (toStart) swipe.committed < 0 else swipe.committed > 0
            Row(
                verticalAlignment = Alignment.CenterVertically,
                // Gone while the pill is still taller than its words.
                modifier = Modifier.graphicsLayer { alpha = (1f - swipe.collapse.value * 2.5f).coerceIn(0f, 1f) },
            ) {
                AnimatedContent(
                    targetState = armed,
                    transitionSpec = {
                        YoinMotion.scaleIn(role = YoinMotionRole.Expressive, initialScale = 0.4f) +
                            YoinMotion.fadeIn(role = YoinMotionRole.Expressive) togetherWith
                            YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                    },
                    label = "swipePillIcon",
                ) { on ->
                    Icon(
                        imageVector = if (on) action.armedIcon else action.icon,
                        contentDescription = null,
                        tint = content,
                        modifier = Modifier.size(24.dp).graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        },
                    )
                }
                if (labelled || saying) {
                    val wordRoom = YoinMotion.spatialSpring(IntSize.VisibilityThreshold)
                    val room = ((widthDp - LabelMinPill) / 60.dp).coerceIn(0f, 1f)
                    Row(
                        modifier = Modifier
                            // Seen once most of its place is there, so it never runs past the pill.
                            .graphicsLayer {
                                alpha = room * ((said.value - LabelUnseen) / (1f - LabelUnseen)).coerceIn(0f, 1f)
                                compositingStrategy = CompositingStrategy.ModulateAlpha
                            }
                            .layout { measurable, constraints ->
                                val label = measurable.measure(constraints)
                                val share = if (reduced) (if (labelled) 1f else 0f) else said.value.coerceIn(0f, 1f)
                                layout((label.width * share).roundToInt(), label.height) { label.placeRelative(0, 0) }
                            },
                    ) {
                        Spacer(Modifier.width(8.dp))
                        // On release: one word after the other, the room between them gliding, so the icon does too.
                        AnimatedContent(
                            targetState = committed,
                            transitionSpec = {
                                if (reduced) {
                                    ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
                                } else {
                                    YoinMotion.outThenIn(LabelSwapMs) using SizeTransform(clip = false) { _, _ ->
                                        wordRoom
                                    }
                                }
                            },
                            label = "swipePillWord",
                        ) { done ->
                            Text(
                                text = if (done) action.doneLabel else action.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = content,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The label shows only in a pill wider than this. */
private val LabelMinPill = 150.dp

/** How far the label's place opens before its words begin to show. */
private const val LabelUnseen = 0.15f

private const val LabelSwapMs = 120

@Preview(showBackground = true, widthDp = 412)
@Composable
private fun SwipePillFramePreview() {
    YoinTheme {
        val swipe = remember { SwipePillState() }
        LaunchedEffect(Unit) { swipe.offset.snapTo(-600f) }
        val scheme = MaterialTheme.colorScheme
        SwipePillFrame(
            swipe = swipe,
            toStart = SwipePillAction(
                icon = YoinSymbols.Delete,
                armedIcon = YoinSymbols.Delete,
                label = "Remove",
                doneLabel = "Removed",
                container = scheme.errorContainer,
                onContainer = scheme.onErrorContainer,
                armedContainer = scheme.error,
                onArmedContainer = scheme.onError,
                onCommit = {},
            ),
            toEnd = null,
        ) { _, _ ->
            Text("Ajala", modifier = Modifier.fillMaxWidth().background(scheme.surface).padding(24.dp))
        }
    }
}
