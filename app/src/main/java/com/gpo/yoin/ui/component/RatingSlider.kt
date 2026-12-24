package com.gpo.yoin.ui.component

import com.gpo.yoin.shared.nowplaying.NowPlayingChrome
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.translate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.theme.withTabularFigures
import kotlin.math.roundToInt
import kotlinx.coroutines.channels.Channel

/**
 * Rating slider. Vertical (default): drag up to increase. Horizontal: drag
 * right to increase. The rating label is displayed inside the bar. Both
 * orientations share the exact same fill spring, label crossfade and rating
 * conversion — only the layout axis + gesture coordinate differ. The bar's
 * form (track, capsule fill, two-tone label slot) is the shared column bar
 * ([columnBarTrack], [ColumnBarFill], [ColumnBarLabel]) that Sing's vocal bar
 * also wears, so the two look the same in the rating column.
 *
 * @param rating current rating 0.0–10.0, or null when not rated: the bar is
 *   empty and shows no number (a 0.0 shows "0.0"). The first tap or drag
 *   sets a score through [onRatingChange], as on any other value. Dragging
 *   past the bottom (start) end gives 0.0, a score — never "not rated".
 * @param onRatingChange called with the new rating (step 0.1)
 * @param orientation track axis; [Orientation.Vertical] fills from the bottom,
 *   [Orientation.Horizontal] fills from the start (left)
 * @param onInteractionChange true when a finger lands on the bar, false when
 *   it lifts — where a caller commits the value (the album rate sheet).
 * @param claimOnDown true (Now Playing): the bar takes the pointer on DOWN, so
 *   a parent's drag can't steal it. False (a sheet that scrolls or drags away):
 *   the bar waits for a drag along its own axis past touch slop, or a tap; a
 *   swipe across it goes to the parent and leaves the rating alone.
 * @param gestureKey the rated item's identity. Changing it cancels the old
 *   press without committing it; callers should reset their draft/held state
 *   for the new item. Fill and label animations keep their existing state.
 * @param unratedHint horizontal only: shown at the track's start while unrated,
 *   so an empty bar reads as a control. Fades out as a first score lands.
 * @param clearTarget the drop zone that takes the rating back to "not rated"
 *   (Now Playing's clear button under the bar, [RatingClearTarget]). A press
 *   held [RatingClearArmDelayMs] or dragged past touch slop arms it; over the
 *   zone the bar previews empty, and lifting there calls [onClear] instead of
 *   writing a value. Null: no drop zone.
 * @param onClear takes the rating back to "not rated" (the drop zone, and the
 *   accessibility action "Clear rating" while the bar holds a score). Null:
 *   the bar offers no clear.
 * @param thickness the bar across (Now Playing's [ColumnBarThickness]; the song sheet's compact bar is thinner).
 * @param labelStyle the number's style.
 * @param startLabel horizontal only: words at the track's start (the song sheet's "4 notes, 2 About"), split
 *   along the fill's edge like the number, so they read over the track and over the fill alike.
 * @param labelEndPadding horizontal only: the number's room from the bar's end, the number set flush to
 *   it (the song sheet's compact bar keeps the whole score inside its end cap). Null: Now Playing's slot.
 */
@Composable
fun RatingSlider(
    rating: Float?,
    onRatingChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    orientation: Orientation = Orientation.Vertical,
    onInteractionChange: (active: Boolean) -> Unit = {},
    claimOnDown: Boolean = true,
    gestureKey: Any? = null,
    unratedHint: String? = null,
    clearTarget: RatingClearTarget? = null,
    onClear: (() -> Unit)? = null,
    thickness: Dp = ColumnBarThickness,
    labelStyle: TextStyle = MaterialTheme.typography.titleLarge,
    startLabel: String? = null,
    labelEndPadding: Dp? = null,
) {
    val isVertical = orientation == Orientation.Vertical
    val haptics = rememberYoinHaptics()
    // Over the clear button the bar shows what lifting there leaves: nothing.
    val shownRating = if (clearTarget?.over == true) null else rating
    val label = ratingLabel(shownRating)
    val ratingState = label?.let { stringResource(R.string.cmp_rating_state, it) }
        ?: stringResource(R.string.cmp_rating_state_unrated)
    val clearLabel = stringResource(R.string.cmp_rating_clear)
    // An item's gesture outlives recompositions: read the callers' latest
    // lambdas, not the first ones.
    val latestOnRatingChange by rememberUpdatedState(onRatingChange)
    val latestOnInteractionChange by rememberUpdatedState(onInteractionChange)
    val latestOnClear by rememberUpdatedState(onClear)
    val latestGestureKey by rememberUpdatedState(gestureKey)
    val latestClearTarget by rememberUpdatedState(clearTarget)
    // Read in draw: the finger and the fill's spring redraw the bar without recomposing it.
    val ratedFraction = ratingFillFraction(shownRating)
    val fill = remember { RatingFill(ratedFraction) }
    // The fill is a share of the bar: at the default threshold the last 1 % (several pixels) would drop at once.
    val fillSpec = YoinMotion.spatialSpring(visibilityThreshold = 0.001f)
    // While a finger holds the fill, the rating it sets doesn't move it.
    val handHeld = fill.held
    SideEffect { if (!handHeld) fill.rest(ratedFraction) }
    LaunchedEffect(fill, fillSpec) { fill.settle(fillSpec) }

    // The track's length along its fill axis (height when vertical, width when
    // horizontal). One holder; the axis is selected at the gesture/measure sites.
    var trackDimensionPx by remember { mutableIntStateOf(1) }
    // Where the bar is, for the drop zone's root-px hit test. Not state: only the gesture reads it.
    val barCoordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    // A finger on the bar: a short bar shows its number only then (below).
    var held by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    // Too short for the number to sit clear of the fill (a short window's bar
    // at a high score printed 8.4 on the fill itself): the number only shows
    // while the finger sets it.
    // Not measured yet (1): assume room, so a long bar's number doesn't fade in on open.
    // Derived: the bar's length moves on every frame of a stage reshape, whether the number fits flips once.
    val labelRoom by remember(density, isVertical) {
        derivedStateOf {
            trackDimensionPx <= 1 || with(density) { ratingLabelFits(trackDimensionPx.toDp(), isVertical) }
        }
    }
    // Read here, not in draw: whether this composition knew the bar's length.
    val measured = remember { derivedStateOf { trackDimensionPx > 1 } }.value

    fun snap(fraction: Float): Float = (fraction * 100).roundToInt().coerceIn(0, 100) / 10f

    Box(
        modifier = modifier
            .columnBarTrack(isVertical, MaterialTheme.colorScheme.surfaceVariant, thickness)
            .onSizeChanged {
                trackDimensionPx = (if (isVertical) it.height else it.width).coerceAtLeast(1)
            }
            .onGloballyPositioned { barCoordinates[0] = it }
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = (shownRating ?: 0f).coerceIn(0f, 10f),
                    range = 0f..10f,
                    // 0.1-step control: 99 discrete values between the endpoints.
                    steps = 99,
                )
                stateDescription = ratingState
                // The drop zone is a drag: TalkBack and Switch Access get the same clear as an action.
                if (onClear != null && rating != null) {
                    customActions = listOf(
                        CustomAccessibilityAction(clearLabel) {
                            latestOnClear?.invoke()
                            true
                        },
                    )
                }
            }
            // One gesture handler for both tap and drag. We set the rating on the
            // initial DOWN (so a plain tap always registers) and CONSUME the down
            // plus every move — the Now Playing host wraps this whole screen in a
            // vertical `Modifier.draggable` (drag-to-dismiss, active in Compact and
            // on the fold). Two separate tap/drag detectors let that parent steal
            // the slider's vertical drag; claiming the pointer here keeps the
            // gesture local so the slider is actually adjustable.
            .pointerInput(orientation, claimOnDown, gestureKey) {
                val clearSlopPx = RatingClearSlop.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // The first position sets the baseline silently; each 0.1
                    // step the drag crosses afterwards ticks.
                    var lastSnapped = Float.NaN
                    fun applyAt(rawPos: Float) {
                        val raw = ratingFractionFrom(rawPos, trackDimensionPx, orientation)
                        fill.follow(raw.coerceIn(0f, 1f))
                        val snapped = snap(raw)
                        if (!lastSnapped.isNaN() && snapped != lastSnapped) {
                            haptics.performTick()
                        }
                        lastSnapped = snapped
                        latestOnRatingChange(snapped)
                    }
                    fun along(change: PointerInputChange): Float = if (isVertical) change.position.y else change.position.x
                    // The drop zone this press arms (the latest one when it began).
                    val target = latestClearTarget?.takeIf { latestOnClear != null }

                    /** Whether the finger at [local] is over the armed drop zone; ticks in and out. */
                    fun trackOver(local: Offset): Boolean {
                        if (target == null || !target.armed) return false
                        // On the bar is never the clear button: its bottom end is 0.0, a score.
                        val onBar = local.x in 0f..size.width.toFloat() && local.y in 0f..size.height.toFloat()
                        val coords = barCoordinates[0]?.takeIf { it.isAttached } ?: return false
                        val now = !onBar && target.hit(coords.localToRoot(local), clearSlopPx)
                        if (now != target.over) {
                            target.over = now
                            if (now) haptics.performThreshold() else haptics.performLightTick()
                        }
                        return now
                    }
                    if (claimOnDown) {
                        down.consume()
                        held = true
                        latestOnInteractionChange(true)
                        applyAt(along(down))
                    } else {
                        val start = if (isVertical) {
                            awaitVerticalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                        } else {
                            awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                        }
                        if (start == null) {
                            // Lifted before any drag: a tap, which still rates. Taken
                            // by the parent (a scroll, the sheet's drag): not ours.
                            val up = currentEvent.changes.firstOrNull { it.id == down.id }
                            if (up != null && !up.pressed && !up.isConsumed) {
                                up.consume()
                                latestOnInteractionChange(true)
                                try {
                                    applyAt(along(up))
                                } finally {
                                    held = false
                                    fill.release()
                                    latestOnInteractionChange(false)
                                }
                            }
                            return@awaitEachGesture
                        }
                        held = true
                        latestOnInteractionChange(true)
                        applyAt(along(start))
                        // Past slop already: the drag means it.
                        target?.armed = true
                    }
                    // Event times stand in for a clock (the test clock moves them too).
                    var lastEventMs = down.uptimeMillis
                    try {
                        while (true) {
                            // Not armed yet: a still finger arms the drop zone after a beat.
                            val armInMs = if (target != null && !target.armed) {
                                down.uptimeMillis + RatingClearArmDelayMs - lastEventMs
                            } else {
                                null
                            }
                            val event = if (armInMs == null) {
                                awaitPointerEvent()
                            } else {
                                withTimeoutOrNull(armInMs.coerceAtLeast(1L)) { awaitPointerEvent() }
                            }
                            if (event == null) {
                                target?.armed = true
                                lastEventMs = down.uptimeMillis + RatingClearArmDelayMs
                                continue
                            }
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            lastEventMs = change.uptimeMillis
                            if (target != null && !target.armed &&
                                (
                                    (change.position - down.position).getDistance() > viewConfiguration.touchSlop ||
                                        change.uptimeMillis - down.uptimeMillis >= RatingClearArmDelayMs
                                    )
                            ) {
                                target.armed = true
                            }
                            val over = trackOver(change.position)
                            if (!change.pressed) {
                                change.consume()
                                if (over) {
                                    // Lifted on the clear button: not rated, not the value under the finger.
                                    haptics.performConfirm()
                                    latestOnClear?.invoke()
                                } else {
                                    // UP may carry movement that had no preceding MOVE.
                                    applyAt(along(change))
                                }
                                break
                            }
                            // Over the button the value holds; the bar previews empty.
                            if (over) fill.release() else applyAt(along(change))
                            change.consume()
                        }
                    } finally {
                        held = false
                        fill.release()
                        target?.reset()
                        // A replaced item's pointer coroutine is cancelled after
                        // recomposition: the latest callback already belongs to
                        // the new item and must not receive the old press's commit.
                        if (latestGestureKey == gestureKey) latestOnInteractionChange(false)
                    }
                }
            },
        contentAlignment = if (isVertical) Alignment.BottomCenter else Alignment.CenterStart,
    ) {
        val fraction = { fill.fraction }
        ColumnBarFill(fraction = fraction, isVertical = isVertical, color = MaterialTheme.colorScheme.primary)

        // Unrated: no number. The last one fades out (and a first score fades
        // in) on the effects spring instead of popping.
        val lastLabel = remember { mutableStateOf("") }
        SideEffect { if (label != null) lastLabel.value = label }
        val labelAlpha by key(measured) {
            // Anew once the bar has its length: a short bar comes up without its number, it doesn't fade out.
            animateFloatAsState(
                targetValue = if (label != null && (labelRoom || held)) 1f else 0f,
                animationSpec = YoinMotion.defaultEffectsSpec(),
                label = "ratingLabelAlpha",
            )
        }
        // Horizontal and unrated: a hint at the start, so the empty track reads as something to set.
        if (unratedHint != null && !isVertical) {
            Text(
                text = unratedHint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 1f - labelAlpha),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(horizontal = 20.dp)
                    .clearAndSetSemantics {},
            )
        }
        // The number inside the bar: onSurfaceVariant over the track and
        // onPrimary where the fill runs behind it, split along the fill's own
        // edge (rounded end included). Crossing the color by the score alone
        // (80 → 100 %) left 8.6 on a short bar half covered by a fill the
        // number didn't follow.
        if (startLabel != null && !isVertical) {
            ColumnBarLabel(
                fraction = fraction,
                isVertical = false,
                trackContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                fillContentColor = MaterialTheme.colorScheme.onPrimary,
                atStart = true,
            ) { color ->
                Text(
                    text = startLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val shownLabel = label ?: lastLabel.value
        ColumnBarLabel(
            fraction = fraction,
            isVertical = isVertical,
            trackContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = labelAlpha),
            fillContentColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = labelAlpha),
            endPadding = labelEndPadding ?: ColumnBarLabelEndPadding,
        ) { color ->
            Text(
                text = shownLabel,
                style = labelStyle.withTabularFigures(),
                color = color,
                maxLines = 1,
                softWrap = false,
                textAlign = if (labelEndPadding != null) TextAlign.End else TextAlign.Unspecified,
                modifier = Modifier
                    .widthIn(min = 36.dp)
                    // The first frame is composed before the bar has its length and drawn after: ask again.
                    .drawWithContent { if (measured || labelRoom) drawContent() },
            )
        }
    }
}

/**
 * How full the rating bar is drawn. Held by a finger, the fill moves exactly as far as the finger does; the distance
 * left over from before (the press landing away from the fill, the 0.1 step a lift snaps to, a rating set elsewhere)
 * closes on a spring.
 *
 * The spring's clock runs on through a new target. One started anew for each stands still for its first frame, and so
 * for as long as a target moves every frame: what held the fill back in the clear-rating tip (#724).
 */
@Stable
internal class RatingFill(initial: Float) {
    private var target by mutableFloatStateOf(initial)
    private var gap by mutableFloatStateOf(0f)

    /** The spring closing [gap]: from where and how fast it set off, and when (none: the next frame). */
    private var fromGap = 0f
    private var fromVelocity = 0f
    private var fromNanos = UNSET
    private var velocity = 0f
    private var frameNanos = UNSET
    private val moved = Channel<Unit>(Channel.CONFLATED)

    val fraction: Float get() = target + gap

    var held by mutableStateOf(false)
        private set

    /** The finger is at [position]. The first call only takes hold: what is between them closes on the spring. */
    fun follow(position: Float) {
        if (held) {
            target = position
        } else {
            rest(position)
            held = true
        }
    }

    fun release() {
        held = false
    }

    /** Moves the target without moving the fill. */
    fun rest(position: Float) {
        if (position == target) return
        gap = fraction - position
        target = position
        fromGap = gap
        fromVelocity = velocity
        fromNanos = frameNanos
        moved.trySend(Unit)
    }

    /** Runs the spring whenever there is a [gap] to close, for as long as it is collected. */
    suspend fun settle(spec: FiniteAnimationSpec<Float>) {
        val spring = spec.vectorize(Float.VectorConverter)
        val zero = AnimationVector1D(0f)
        // Left mid-way by a new spec: goes on.
        moved.trySend(Unit)
        for (signal in moved) {
            while (gap != 0f) {
                withFrameNanos { now ->
                    if (fromNanos == UNSET) fromNanos = now
                    frameNanos = now
                    val from = AnimationVector1D(fromGap)
                    val speed = AnimationVector1D(fromVelocity)
                    val played = now - fromNanos
                    if (played >= spring.getDurationNanos(from, zero, speed)) {
                        gap = 0f
                        velocity = 0f
                    } else {
                        gap = spring.getValueFromNanos(played, from, zero, speed).value
                        velocity = spring.getVelocityFromNanos(played, from, zero, speed).value
                    }
                }
            }
            frameNanos = UNSET
        }
    }

    private companion object {
        const val UNSET = Long.MIN_VALUE
    }
}

// ── The column bar: one form for the rating bar and Sing's vocal bar ────────

/**
 * The bar's thickness: 48dp across, the full length of its slot along. The rating bar and Sing's
 * vocal bar (which takes its place in the rating column) are the same bar (owner 2026-11-28:
 * 「这两个东西应该是长得一模一样的」): same track, capsule fill, label slot and two-tone split.
 */
internal val ColumnBarThickness = 48.dp

/** The bar's track: [thickness] across (it fills the slot along), a full capsule in [color]. */
internal fun Modifier.columnBarTrack(isVertical: Boolean, color: Color, thickness: Dp = ColumnBarThickness): Modifier =
    then(if (isVertical) Modifier.width(thickness) else Modifier.fillMaxWidth().height(thickness))
        .clip(YoinShapeTokens.Full)
        .background(color)

/**
 * The bar's fill: a full capsule of its own, from the bottom (vertical) or the start (horizontal), at
 * [fraction] (0..1) of the track. [fraction] is read in draw, so a spring moves the fill without
 * recomposing; the track's clip trims the capsule's end where it is shorter than the bar is wide.
 */
@Composable
internal fun BoxScope.ColumnBarFill(fraction: () -> Float, isVertical: Boolean, color: Color) {
    Box(
        modifier = Modifier
            .matchParentSize()
            .drawBehind {
                val outline = columnBarFillOutline(fraction(), isVertical) ?: return@drawBehind
                drawOutline(outline, color)
            },
    )
}

/**
 * The bar's label slot (the rating's number, Sing's microphone): at the top of a standing bar, the end
 * of a lying one, drawn twice — [trackContentColor] over the track, [fillContentColor] where the fill
 * runs behind it, split along the fill's own edge. [atStart]: a lying bar's start instead (the song
 * sheet's counts), leaving the end to the number.
 */
@Composable
internal fun BoxScope.ColumnBarLabel(
    fraction: () -> Float,
    isVertical: Boolean,
    trackContentColor: Color,
    fillContentColor: Color,
    atStart: Boolean = false,
    endPadding: Dp = ColumnBarLabelEndPadding,
    ridesFill: Boolean = false,
    content: @Composable (Color) -> Unit,
) {
    val rides = if (ridesFill && isVertical) fraction else null
    ColumnBarLabelLayer(isVertical, atStart = atStart, endPadding = endPadding, ridesFill = rides) {
        content(trackContentColor)
    }
    ColumnBarLabelLayer(
        isVertical = isVertical,
        atStart = atStart,
        endPadding = endPadding,
        ridesFill = rides,
        // The same label again: one is enough for TalkBack.
        modifier = Modifier.clearAndSetSemantics {}.drawWithContent {
            // Read in draw: the fill's spring redraws the split, no recomposition.
            val outline = columnBarFillOutline(fraction(), isVertical) ?: return@drawWithContent
            val path = Path().apply { addOutline(outline) }
            clipPath(path) { this@drawWithContent.drawContent() }
        },
    ) { content(fillContentColor) }
}

/** One copy of the label, laid out over the whole bar so both copies share the bar's coordinates. */
@Composable
private fun BoxScope.ColumnBarLabelLayer(
    isVertical: Boolean,
    modifier: Modifier = Modifier,
    atStart: Boolean = false,
    endPadding: Dp = ColumnBarLabelEndPadding,
    ridesFill: (() -> Float)? = null,
    content: @Composable () -> Unit,
) {
    if (ridesFill != null) {
        Box(modifier = Modifier.matchParentSize().then(modifier)) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.labelRidingFill(ridesFill)) { content() }
        }
        return
    }
    Box(modifier = Modifier.matchParentSize().then(modifier)) {
        Box(
            contentAlignment = if (atStart) Alignment.CenterStart else Alignment.Center,
            modifier = Modifier
                .align(
                    when {
                        isVertical -> Alignment.TopCenter
                        atStart -> Alignment.CenterStart
                        else -> Alignment.CenterEnd
                    },
                )
                .then(
                    when {
                        isVertical -> Modifier.padding(top = 8.dp)
                        // Clear of the number at the end (its 36dp slot and padding).
                        atStart -> Modifier.padding(start = 16.dp, end = StartLabelEndReserve)
                        else -> Modifier.padding(end = endPadding)
                    },
                ),
        ) { content() }
    }
}

/**
 * A standing bar's number that rides the fill (the desktop bar's rising rating bar, prototype
 * ratingBar): 12dp from the top until the fill reaches 80 %, then just inside the fill's top, so a
 * high score is never cut by the fill's edge. Read in layout: the fill's spring moves it without
 * recomposing.
 */
private fun Modifier.labelRidingFill(fraction: () -> Float): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val height = constraints.maxHeight
    val f = fraction().coerceIn(0f, 1f)
    val top = if (f >= 0.8f) ((1f - f) * height + 10.dp.toPx()).roundToInt() else 12.dp.roundToPx()
    layout(constraints.maxWidth, height) { placeable.place((constraints.maxWidth - placeable.width) / 2, top) }
}

/** The fill's capsule in the bar's own coordinates at [fraction], or null when there is none. */
private fun DrawScope.columnBarFillOutline(fraction: Float, isVertical: Boolean): Outline? {
    val f = fraction.coerceIn(0f, 1f)
    if (f <= 0f) return null
    val fillSize = if (isVertical) Size(size.width, size.height * f) else Size(size.width * f, size.height)
    val origin = when {
        isVertical -> Offset(0f, size.height - fillSize.height)
        layoutDirection == LayoutDirection.Rtl -> Offset(size.width - fillSize.width, 0f)
        else -> Offset.Zero
    }
    return when (val outline = YoinShapeTokens.Full.createOutline(fillSize, layoutDirection, this)) {
        is Outline.Rounded -> Outline.Rounded(outline.roundRect.translate(origin))
        is Outline.Rectangle -> Outline.Rectangle(outline.rect.translate(origin))
        is Outline.Generic -> Outline.Generic(Path().apply { addPath(outline.path, origin) })
    }
}

/** A lying bar's number from its end (Now Playing's). */
private val ColumnBarLabelEndPadding = 12.dp

/** A lying bar's start words stop this far before the end, where the number sits. */
private val StartLabelEndReserve = 64.dp

/** How far around the clear button a finger still counts as on it. */
private val RatingClearSlop = 12.dp

/**
 * Whether a bar [length] long along its fill axis has room for its number at rest: at least
 * [NowPlayingChrome.RATING_LABEL_MIN_VERTICAL] tall standing, [RatingLabelMinHorizontal] wide lying.
 * Shorter bars show the number only while a finger is on them.
 */
internal fun ratingLabelFits(length: Dp, vertical: Boolean): Boolean =
    NowPlayingChrome.ratingLabelFits(length.value, vertical)

// :shared NowPlayingChrome (golden now-playing-chrome.json, replayed by iOS and HarmonyOS).
internal val RatingLabelMinHorizontal = NowPlayingChrome.RATING_LABEL_MIN_HORIZONTAL.dp

/**
 * Map a gesture coordinate to a 0..1 fill fraction. Vertical tracks fill from
 * the BOTTOM so the y position is inverted; horizontal tracks fill from the
 * START (left) so the x position is used directly.
 */
private fun ratingFractionFrom(position: Float, dimensionPx: Int, orientation: Orientation): Float =
    when (orientation) {
        Orientation.Vertical -> 1f - (position / dimensionPx)
        Orientation.Horizontal -> position / dimensionPx
    }

// ── Previews ────────────────────────────────────────────────────────────

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun RatingSliderPreview() {
    YoinTheme {
        RatingSlider(
            rating = 3.7f,
            onRatingChange = {},
            modifier = Modifier.height(200.dp),
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun RatingSliderZeroPreview() {
    YoinTheme {
        RatingSlider(
            rating = 0f,
            onRatingChange = {},
            modifier = Modifier.height(200.dp),
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun RatingSliderUnratedPreview() {
    YoinTheme {
        RatingSlider(
            rating = null,
            onRatingChange = {},
            modifier = Modifier.height(200.dp),
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F, widthDp = 320)
@Composable
private fun RatingSliderHorizontalPreview() {
    YoinTheme {
        RatingSlider(
            rating = 3.7f,
            onRatingChange = {},
            modifier = Modifier.width(280.dp),
            orientation = Orientation.Horizontal,
        )
    }
}
