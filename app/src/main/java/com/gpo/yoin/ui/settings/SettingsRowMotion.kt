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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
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
        animate(raw * UnfoldUnits, if (shown) UnfoldUnits else 0f, velocity, spec) { value, speed ->
            raw = value / UnfoldUnits
            velocity = speed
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
 * [clip] false, for a text with nothing under it: it runs on to the edge of the row, not cut in the open.
 */
internal fun Modifier.unfolding(unfold: Unfold, clip: Boolean = true): Modifier {
    if (!unfold.moving) return this
    val leaving = if (unfold.shown) {
        Modifier
    } else {
        Modifier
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
            alpha = unfold.fraction
            // The layer a plain alpha draws into ends at these bounds.
            if (!clip) compositingStrategy = CompositingStrategy.ModulateAlpha
        }
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, (placeable.height * unfold.fraction).roundToInt()) { placeable.place(0, 0) }
        }
}

/** A part of a Settings page that comes and goes whole, its gap to what is above included. */
@Composable
internal fun SettingsFold(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val rows = rememberSettingsRows()
    val unfold = remember { Unfold(visible) }
    unfold.turn(visible, animate = rows.animates)
    UnfoldEffect(unfold)
    if (unfold.shown || unfold.moving) Box(modifier = modifier.unfolding(unfold)) { content() }
}

/** One row of a [SettingsSegments]: what it shows, kept while it leaves, and where it is. */
@Stable
internal class SettingsRowState(val key: Any, item: SettingsGroupScope.Row) {
    var item = item
        private set
    var index = 0
        private set
    var count = 1
        private set
    val unfold = Unfold(shown = false)

    /** Where the row was last placed, px from the group's top. */
    var top = 0f

    /** The way from [glideFrom] to the row's place in a new order: 1 as it starts, 0 there. */
    var glide by mutableFloatStateOf(0f)
        private set
    var glides by mutableIntStateOf(0)
        private set
    private var glideFrom = 0f

    fun set(item: SettingsGroupScope.Row, index: Int, count: Int) {
        this.item = item
        this.index = index
        this.count = count
    }

    fun startGlide() {
        glideFrom = top
        glide = 1f
        glides++
    }

    suspend fun runGlide(spec: FiniteAnimationSpec<Float>) =
        animate(glide * UnfoldUnits, 0f, animationSpec = spec) { value, _ -> glide = value / UnfoldUnits }

    fun placeAt(place: Float): Float = (place + (glideFrom - place) * glide).also { top = it }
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

    /**
     * The rows to show for [items], in order: one no longer asked for stays where it was until it has closed. More
     * than [SettingsRowsMoved] at once (Downloads' Remove all) are not a move to follow, mostly off screen and all
     * composed: they are swapped.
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
        val moves = animate && next.count { it.key !in old } + rows.count { it !in asked } <= SettingsRowsMoved
        next.forEach { it.unfold.turn(true, moves) }
        if (moves && next.size <= SettingsRowsMoved && rows.filter { it in asked } != next.filter { it.key in old }) {
            next.forEach { if (it.key in old) it.startGlide() }
        }
        val result = next.toMutableList()
        var above: SettingsRowState? = null
        rows.forEach { row ->
            if (row !in asked) {
                row.unfold.turn(false, moves)
                if (!moves || !row.unfold.moving) return@forEach
                result.add(above?.let { result.indexOf(it) + 1 } ?: 0, row)
            }
            above = row
        }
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

/** The width a row was last laid out at, so its texts can tell a changed text from a changed window. */
@Stable
internal class SettingsRowWidth {
    var px = -1
}

internal fun Modifier.reportRowWidth(width: SettingsRowWidth): Modifier = layout { measurable, constraints ->
    width.px = constraints.maxWidth
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/**
 * A text's height, travelling on [spec] when the text takes more or fewer lines. Not when the row itself got
 * wider or narrower (a rotation, a pane being dragged): the lines follow the window at once. [clip] as in
 * [unfolding].
 */
internal fun Modifier.glideHeight(
    row: SettingsRowWidth,
    spec: FiniteAnimationSpec<Float>,
    clip: Boolean,
    animates: () -> Boolean,
): Modifier = this then GlideHeightElement(row, spec, clip, animates)

private data class GlideHeightElement(
    private val row: SettingsRowWidth,
    private val spec: FiniteAnimationSpec<Float>,
    private val clip: Boolean,
    private val animates: () -> Boolean,
) : ModifierNodeElement<GlideHeightNode>() {
    override fun create() = GlideHeightNode(row, spec, clip, animates)

    override fun update(node: GlideHeightNode) {
        node.row = row
        node.spec = spec
        node.clip = clip
        node.animates = animates
    }
}

private class GlideHeightNode(
    var row: SettingsRowWidth,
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
            val from = if (gliding) height else goal.toFloat()
            val glide = goal >= 0 && rowPx == row.px && animates()
            goal = placeable.height
            job?.cancel()
            if (glide) start(from) else stop()
        }
        rowPx = row.px
        val shown = if (gliding) height.roundToInt() else goal
        return layout(placeable.width, shown) { placeable.place(0, 0) }
    }

    private fun start(from: Float) {
        val to = goal.toFloat()
        val range = minOf(from, to)..maxOf(from, to)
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
