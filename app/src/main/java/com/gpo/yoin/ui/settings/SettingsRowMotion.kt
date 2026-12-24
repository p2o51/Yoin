package com.gpo.yoin.ui.settings

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidateMeasurement
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.withSteadyFrames
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// How Settings rows come, go and change height (SettingsSegments, SettingsItem). One spring per thing that
// changes: a row's height, its gap and its text's fade are one fraction, so the rows below move once.

/**
 * What a page still loads as it opens, or changed while it was out of sight, is simply there: rows only animate
 * once their group has been in sight this long.
 */
internal const val SettingsRowsSettleMs = 400L

/** About a screen of rows. */
internal const val SettingsRowsMoved = 12

/**
 * What a whole way is to its spring, which ends a hundredth of a unit short: under half a pixel on a row. As 1 the
 * end is a visible step, as 100 the spring runs on for frames nobody sees.
 */
private const val UnfoldUnits = 10f

/** The same for a height, which travels in px. */
private const val HeightUnitPx = 20f

/**
 * Something that opens to its full height and closes to nothing, pinned to its top, fading as it goes. Turned
 * round half-way it carries on from where it is, at the speed it had.
 */
@Stable
internal class Unfold(shown: Boolean) {
    var shown by mutableStateOf(shown)
        private set

    /** On its way in or out. At rest it adds no layer to what it holds. */
    var moving by mutableStateOf(false)
        private set
    private var raw by mutableFloatStateOf(if (shown) 1f else 0f)
    private var velocity = 0f

    val fraction: Float get() = raw.coerceIn(0f, 1f)

    fun turn(toShown: Boolean, animate: Boolean) {
        if (shown == toShown) return
        shown = toShown
        moving = animate
        if (!animate) {
            raw = if (toShown) 1f else 0f
            velocity = 0f
        }
    }

    suspend fun run(spec: FiniteAnimationSpec<Float>) {
        // What takes a row away is often work of its own: a frame that comes late must not swallow the way.
        withSteadyFrames(maxStepNanos = 1_000_000_000L / 60) {
            animate(raw * UnfoldUnits, if (shown) UnfoldUnits else 0f, velocity, spec) { value, speed ->
                raw = value / UnfoldUnits
                velocity = speed
            }
        }
        velocity = 0f
        moving = false
    }
}

/** Runs [unfold] while it moves; [onGone] once it has closed. */
@Composable
internal fun UnfoldEffect(unfold: Unfold, onGone: () -> Unit = {}) {
    if (!unfold.moving) return
    val spec = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Standard)
    LaunchedEffect(unfold, unfold.shown) {
        unfold.run(spec)
        if (!unfold.shown) onGone()
    }
}

/**
 * Draws as much of this as [unfold] has open; on its way out it takes no taps and TalkBack no longer finds it.
 * [line]: this is a line of a row that stays, so a tap on it is still the row's. [clip] false, for a text with
 * nothing under it: it runs on to the edge of the row, not cut in the open. [goneAt]: with so much of it still open
 * it is already out of sight, for a text the closing edge would cut through. [whole]: it only fades, at its full
 * height; what is around it does the opening and closing.
 */
internal fun Modifier.unfolding(
    unfold: Unfold,
    clip: Boolean = true,
    line: SettingsRowLine? = null,
    goneAt: Float = 0f,
    whole: Boolean = false,
): Modifier {
    if (!unfold.moving) return this
    val leaving = when {
        unfold.shown -> Modifier
        line != null -> Modifier.clearAndSetSemantics { }
        else -> Modifier
            .clearAndSetSemantics { }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            }
    }
    return this
        .then(leaving)
        .then(if (clip) Modifier.clipToBounds() else Modifier)
        .graphicsLayer {
            alpha = ((unfold.fraction - goneAt) / (1f - goneAt)).coerceAtLeast(0f)
            // The layer a plain alpha draws into ends at these bounds.
            if (!clip) compositingStrategy = CompositingStrategy.ModulateAlpha
        }
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val height = if (whole) placeable.height else (placeable.height * unfold.fraction).roundToInt()
            // The text inside has just said how far it is from its own height.
            if (line != null && !isLookingAhead) line.ahead = height - if (unfold.shown) placeable.height - line.ahead else 0
            layout(placeable.width, height) { placeable.place(0, 0) }
        }
}

/**
 * A gap or a label that comes and goes with the rows next to it. Not for a card: this cuts straight across, a row
 * of [SettingsSegments] keeps its corners. [goneAt] as in [unfolding].
 */
@Composable
internal fun SettingsFold(visible: Boolean, modifier: Modifier = Modifier, goneAt: Float = 0f, content: @Composable () -> Unit) {
    val rows = rememberSettingsRows()
    val unfold = remember { Unfold(visible) }
    unfold.turn(visible, animate = rows.animates)
    UnfoldEffect(unfold)
    if (unfold.shown || unfold.moving) Box(modifier = modifier.unfolding(unfold, goneAt = goneAt)) { content() }
}

/** One row of a [SettingsSegments]: what it shows, kept while it leaves. */
@Stable
internal class SettingsRowState(val key: Any, item: SettingsGroupScope.Row) {
    var item = item
        private set
    var index = 0
        private set
    var count = 1
        private set
    val unfold = Unfold(shown = false)

    /** The row's own moving corners, as last composed: a card shared with another row takes them over. */
    var shape: Shape? = null

    /** Nothing that stays is above it, or nothing below: [endFade]. */
    var atEnd = false
        private set

    /** In the middle of its [endFade] it keeps what it had, or its card would jump to or from opaque. */
    fun stand(atEnd: Boolean) {
        if (unfold.fraction == 0f || unfold.fraction >= EndFade) this.atEnd = atEnd
    }

    fun set(item: SettingsGroupScope.Row, index: Int, count: Int) {
        this.item = item
        this.index = index
        this.count = count
    }
}

/** With so much still open, the text of a row that gives way to another is gone, and the other's comes. */
internal const val SwapGoneAt = 0.7f
internal const val SwapComesAt = 0.4f

/** The last bit of a row's way. */
private const val EndFade = 0.2f

/**
 * A row at the group's end closes against a neighbour's round corners: over the last bit of its way its card
 * fades too, or a bare strip is left beside them. One between two others stays a card.
 */
internal fun Modifier.endFade(row: SettingsRowState): Modifier = if (!row.unfold.moving) {
    this
} else {
    graphicsLayer { alpha = if (row.atEnd) (row.unfold.fraction / EndFade).coerceAtMost(1f) else 1f }
}

/** A [SettingsSegments]' rows, the ones on their way out among them. */
@Stable
internal class SettingsRowsState {
    var reduced = false
    var settled = false

    /** False for a list that is another list each time (a search field's matches): nothing in it travels. */
    var move = true
    val animates: Boolean get() = settled && move && !reduced

    private var rows: List<SettingsRowState> = emptyList()

    /** Counts the rows that have finished leaving, so the group drops them. */
    var gone by mutableIntStateOf(0)

    /** The last [update] put the rows in another order: they stand there at once, their corners with them. */
    var reordered = false
        private set

    /**
     * What there was gives way to one other row (the last download to the line that says there are none). The two lie
     * on one card that goes from the one's height to the other's, one text and then the other, not two cards. Of
     * several that go at once it is the first; the others, and any already closing, close beside it as ever.
     */
    var oneCard: List<SettingsRowState> = emptyList()
        private set

    /** Of [oneCard], the row whose place the card has: the one that stays, else the last. */
    val cardStands: SettingsRowState get() = oneCard.firstOrNull { it.unfold.shown } ?: oneCard.last()

    /**
     * The rows to show for [items], in order: one no longer asked for stays where it was until it has closed. More
     * than [SettingsRowsMoved] in one go (a long list emptied) are not a move to follow, mostly off screen: they are
     * swapped, while rows already on their way finish it.
     */
    fun update(items: List<SettingsGroupScope.Row>, animate: Boolean): List<SettingsRowState> {
        val old = rows.associateBy { it.key }
        val seen = HashMap<Any, Int>()
        val next = items.mapIndexed { index, item ->
            val copies = seen[item.key] ?: 0
            seen[item.key] = copies + 1
            val key = if (copies == 0) item.key else item.key to copies
            (old[key] ?: SettingsRowState(key, item)).also { it.set(item, index, items.size) }
        }
        val asked = next.toHashSet()
        val changed = next.count { it.key !in old } + rows.count { it !in asked && it.unfold.shown }
        val moves = animate && changed <= SettingsRowsMoved
        val givesWay = rows.firstOrNull { it !in asked && it.unfold.shown }
        next.forEach { it.unfold.turn(true, moves) }
        reordered = rows.filter { it in asked } != next.filter { it.key in old }
        val result = next.toMutableList()
        var above: SettingsRowState? = null
        rows.forEach { row ->
            if (row !in asked) {
                row.unfold.turn(false, moves)
                if (!animate || !row.unfold.moving) return@forEach
                result.add(above?.let { result.indexOf(it) + 1 } ?: 0, row)
            }
            above = row
        }
        val first = result.indexOfFirst { it in asked }
        val last = result.indexOfLast { it in asked }
        result.forEachIndexed { i, row -> row.stand(atEnd = i <= first || i >= last) }
        val comes = next.singleOrNull()?.takeIf { it.key !in old }
        val sharing = when {
            comes == null || !moves -> oneCard
            oneCard.any { it in result } -> oneCard + comes
            givesWay != null -> listOf(givesWay, comes)
            else -> emptyList()
        }.filter { it in result }
        oneCard = sharing.takeIf { it.size > 1 && it.count(asked::contains) <= 1 && it.none { row -> row.item.paintsOwnSegment } }.orEmpty()
        rows = result
        return result
    }
}

/** The rows around a [SettingsItem]: whether what changes in it may animate yet. */
internal val LocalSettingsRows = staticCompositionLocalOf<SettingsRowsState?> { null }

@Composable
internal fun rememberSettingsRows(): SettingsRowsState {
    val rows = remember { SettingsRowsState() }
    rows.reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    SettleEffect(rows)
    return rows
}

/** Its own composable, so counting a start does not recompose the rows. */
@Composable
private fun SettleEffect(rows: SettingsRowsState) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var starts by remember { mutableIntStateOf(0) }
    LifecycleStartEffect(rows) {
        starts++
        onStopOrDispose { rows.settled = false }
    }
    LaunchedEffect(rows, starts) {
        delay(SettingsRowsSettleMs)
        rows.settled = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    }
}

/** One line of a row's text: how much taller it stands, px, than it will once it is still. */
internal class SettingsRowLine {
    var ahead = 0
}

/**
 * A [SettingsItem]'s height while its lines move. They take the row with them, but it ends at its least height,
 * or its trailing control's, where they do not: so the whole way from the old height to the new is shared out
 * over theirs, and row and lines stand still together.
 */
@Stable
internal class SettingsRowHeight {
    /** The width the row was last laid out at, so its texts can tell a changed text from a changed window. */
    var width = -1
    val title = SettingsRowLine()
    val summary = SettingsRowLine()
    val detail = SettingsRowLine()

    /** The text's height as it stands, and the trailing control's. */
    var text = 0
    var trailing = 0

    private var shown = 0f
    private var shownText = 0
    private var goal = 0
    private var goalText = 0
    private var from = 0f
    private var textWay = 0

    /** The height to show for a row that measures [measured]; [least] and [padding] are the row's own. */
    fun follow(measured: Int, least: Int, padding: Int): Float {
        val ahead = title.ahead + summary.ahead + detail.ahead
        val toText = text - ahead
        val to = if (ahead == 0) measured else maxOf(least, maxOf(toText, trailing) + padding)
        if (toText != goalText || to != goal) {
            from = shown
            textWay = shownText - toText
            goalText = toText
            goal = to
        }
        shown = if (ahead == 0 || textWay == 0) {
            measured.toFloat()
        } else {
            (to + (from - to) * (ahead.toFloat() / textWay).coerceAtLeast(0f)).coerceAtLeast(measured.toFloat())
        }
        shownText = text
        return shown
    }
}

/** Around a row, its least height ([least]) and [padding] included: lays it out at [SettingsRowHeight.follow]. */
internal fun Modifier.followLines(row: SettingsRowHeight, least: Dp, padding: Dp): Modifier = layout { measurable, constraints ->
    row.width = constraints.maxWidth
    val placeable = measurable.measure(constraints)
    val height = if (isLookingAhead) {
        placeable.height.toFloat()
    } else {
        row.follow(placeable.height, least.roundToPx(), padding.roundToPx() * 2)
    }
    // The row centres what is in it, so it stays centred in what shows of it.
    layout(placeable.width, height.roundToInt()) { placeable.place(0, ((height - placeable.height) / 2f).roundToInt()) }
}

internal fun Modifier.reportHeight(onHeight: (Int) -> Unit): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    if (!isLookingAhead) onHeight(placeable.height)
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/**
 * A [line]'s height, travelling on [spec] when the text takes more or fewer lines. Not when the row itself got
 * wider or narrower (a rotation, a pane being dragged): the lines follow the window at once. [clip] as in
 * [unfolding].
 */
internal fun Modifier.glideHeight(
    row: SettingsRowHeight,
    line: SettingsRowLine,
    spec: FiniteAnimationSpec<Float>,
    clip: Boolean,
    animates: () -> Boolean,
): Modifier = this then GlideHeightElement(row, line, spec, clip, animates)

private data class GlideHeightElement(
    private val row: SettingsRowHeight,
    private val line: SettingsRowLine,
    private val spec: FiniteAnimationSpec<Float>,
    private val clip: Boolean,
    private val animates: () -> Boolean,
) : ModifierNodeElement<GlideHeightNode>() {
    override fun create() = GlideHeightNode(row, line, spec, clip, animates)

    override fun update(node: GlideHeightNode) {
        node.row = row
        node.line = line
        node.spec = spec
        node.clip = clip
        node.animates = animates
    }
}

private class GlideHeightNode(
    var row: SettingsRowHeight,
    var line: SettingsRowLine,
    var spec: FiniteAnimationSpec<Float>,
    var clip: Boolean,
    var animates: () -> Boolean,
) : Modifier.Node(), LayoutModifierNode, DrawModifierNode {
    private var rowPx = -1
    private var goal = -1
    private var gliding = false
    private var height by mutableFloatStateOf(0f)
    private var velocity = 0f
    private var job: Job? = null

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        if (isLookingAhead) return layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        if (placeable.height != goal) {
            val was = goal.toFloat()
            val glide = goal >= 0 && rowPx == row.width && animates()
            goal = placeable.height
            job?.cancel()
            if (glide) start(from = if (gliding) height else was, was) else stop()
        }
        rowPx = row.width
        val shown = if (gliding) height.roundToInt() else goal
        line.ahead = shown - goal
        return layout(placeable.width, shown) { placeable.place(0, 0) }
    }

    /** [was]: where it was heading. Turned round, it may run on that way until its speed is used up. */
    private fun start(from: Float, was: Float) {
        val to = goal.toFloat()
        val range = minOf(from, to, was)..maxOf(from, to, was)
        gliding = true
        height = from
        job = coroutineScope.launch {
            animate(from / HeightUnitPx, to / HeightUnitPx, velocity, spec) { value, speed ->
                height = (value * HeightUnitPx).coerceIn(range)
                velocity = speed
            }
            stop()
            invalidateMeasurement()
            invalidateDraw()
        }
    }

    private fun stop() {
        gliding = false
        velocity = 0f
    }

    override fun ContentDrawScope.draw() {
        if (!gliding || !clip) {
            drawContent()
        } else {
            clipRect(bottom = height) { this@draw.drawContent() }
        }
    }

    // Asking how tall the text would be is not the text changing.
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) =
        measurable.minIntrinsicHeight(width)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) =
        measurable.maxIntrinsicHeight(width)

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) =
        measurable.minIntrinsicWidth(height)

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) =
        measurable.maxIntrinsicWidth(height)

    override fun onReset() = forget()

    override fun onDetach() = forget()

    private fun forget() {
        job?.cancel()
        stop()
        goal = -1
    }
}
