@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.library

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.pointerPressPreview
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinMotion
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Text never travels (owner review 2026-12-02: no text on text mid-morph). Mid-morph the cells
 * cross each other's paths, so the labels leave in the first part of the morph and come back in
 * the last, the covers alone carrying the motion between. Both ways: [progress] runs 0 → 1 to the
 * list and 1 → 0 back to the grid.
 */

/** The title: gone within [GridTextLeave] of the grid and [TextLeave] of the list. */
internal fun titleAlpha(progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    return maxOf(1f - p / GridTextLeave, (p - (1f - TextLeave)) / TextLeave).coerceIn(0f, 1f)
}

/** The grid's subtitle, gone with the title. */
internal fun gridOnlyAlpha(progress: Float): Float = (1f - progress / GridTextLeave).coerceIn(0f, 1f)

/** The list's subtitle and end marks, back later than the title. */
internal fun listOnlyAlpha(progress: Float): Float = ((progress - (1f - SubtitleLeave)) / SubtitleLeave).coerceIn(0f, 1f)

/** A cell shrinking to [own] with its cover still [shown] wide: the words are back over the last bit of the way. */
internal fun shrinkingWordsAlpha(shown: Int, own: Int): Float =
    if (own <= 0) 1f else (1f - (shown - own) / (own * ShrinkTextBack)).coerceIn(0f, 1f)

private const val ShrinkTextBack = 0.12f
private const val TextLeave = 0.3f

/** Shorter at the grid's end: there the covers of the row below come over the names at once. */
private const val GridTextLeave = 0.08f
private const val SubtitleLeave = 0.25f

/** Where the title turns from the grid's into the list's (its width, its marquee): inside the hidden middle. */
internal const val TitleSwap = 0.5f

/** A list row's artwork: the row's height. */
internal val LibraryListThumb = 56.dp

/** Grid: artwork to title (AlbumCard's). */
private val GridTextGap = 5.dp

/** List: artwork to text, and text to the row's end marks. */
private val ListTextGap = 12.dp
private val ListTrailingGap = 8.dp

/**
 * The sizes the morph runs between, as the cells last measured them: a grid
 * cell's width and a list row's. A cell knows only the layout it is laid out
 * in now; the other end of the morph comes from here. Plain fields written
 * while measuring, never state: nothing recomposes on them.
 */
@Stable
internal class LibraryMorphMetrics {
    var gridCellPx: Int = 0
    var listRowPx: Int = 0

    /** Another view or order is just being laid out: the names it brings in wait for the old ones to go. */
    var switching: Boolean = false

    /** How many times the same cells were put in another order, and which of them changed their place the last time. */
    var reorders by mutableIntStateOf(0)
    var carried: Set<Any> = emptySet()
}

/** The key of the cell a [LibraryMorphCell] is drawn for. */
internal val LocalLibraryCellKey = staticCompositionLocalOf<Any?> { null }

/**
 * Sets [LibraryMorphMetrics.switching] for the frames in which another [view], or another order of it, is laid out:
 * not for the first cells to load, the next page or a scroll.
 */
@Composable
internal fun LibrarySwitching(metrics: LibraryMorphMetrics, view: Any, cells: List<LibraryCell>) {
    val first = cells.firstOrNull { it !is LibraryCell.Head && it !is LibraryCell.Section }
        ?.takeIf { it !is LibraryCell.Status }?.key
    val last = remember { arrayOfNulls<Any>(2) }
    val seen = remember { SeenCells() }
    // While composing: the cells are composed right after, as the grid is measured.
    val moved = seen.takesInAhead(cells)
    if (seen.carried.isNotEmpty() && last[0] == view && metrics.carried !== seen.carried) {
        metrics.carried = seen.carried
        metrics.reorders++
    }
    if (last[1] != null && first != null && (last[0] != view || last[1] != first || moved)) metrics.switching = true
    last[0] = view
    last[1] = first
    LaunchedEffect(view, first, seen.moves) {
        repeat(SwitchFrames) { withFrameNanos {} }
        metrics.switching = false
    }
}

/** The cells of the last list, to tell one that came in between them from the next page at their end. */
internal class SeenCells {
    private var cells: List<LibraryCell>? = null
    private var keys: Set<Any> = emptySet()
    private var order: List<Any> = emptyList()

    /** The cells that changed their place in the last change, if that put the list in another order; none otherwise. */
    var carried: Set<Any> = emptySet()
        private set

    /** How many times a cell came in ahead of others. */
    var moves = 0
        private set

    /** Whether [now] has a new cell ahead of one that was there: those behind it move, and it lands on their place. */
    fun takesInAhead(now: List<LibraryCell>): Boolean {
        if (now === cells) return false
        cells = now
        val before = keys
        keys = now.mapTo(HashSet(now.size)) { it.key }
        val placed = now.map { it.key }
        carried = reordered(order, placed)
        order = placed
        var fresh = false
        val ahead = before.isNotEmpty() && now.any { cell ->
            if (cell.key !in before) fresh = true
            fresh && cell.key in before
        }
        if (ahead) moves++
        return ahead
    }
}

/**
 * The keys of [now] that stand elsewhere than in [before], when the ones both have come in another order. None when
 * only one of them moved (a pin, which goes over the others) or cells just came or went.
 */
internal fun reordered(before: List<Any>, now: List<Any>): Set<Any> {
    if (before.isEmpty()) return emptySet()
    val here = now.toHashSet()
    val there = before.toHashSet()
    val old = before.filter { it in here }
    val new = now.filter { it in there }
    val at = old.indices.firstOrNull { old[it] != new[it] } ?: return emptySet()
    if (old - old[at] == new - old[at] || old - new[at] == new - new[at]) return emptySet()
    val places = before.withIndex().associate { (i, key) -> key to i }
    return now.filterIndexedTo(HashSet()) { i, key -> places[key]?.let { it != i } == true }
}

/** The grid lays a view out, puts it back to its own place, and is done. */
private const val SwitchFrames = 3

/** An arriving name starts to show this far into the spring the old ones leave on. */
private const val NameFrom = 0.88f

/** Another order: how soon the words are gone, and how long the covers are left to cross without them. */
private const val CrossingOutMs = 34
private const val CrossingMs = 120L

/**
 * A collection cell that is a grid card and a list row at once: [progress] 0
 * draws the card (artwork the cell's width, title and [gridSubtitle] under it,
 * as AlbumCard and Recents' artists do), 1 the row (a [LibraryListThumb]
 * artwork, title and [listSubtitle] beside it, [trailing] at the row's end).
 * Between the two the artwork shrinks or grows in place while the text slides
 * beside or under it, the subtitles cross-fade and the end marks fade; the
 * grid's item placement springs carry the cell to its new slot meanwhile, on
 * the same spring as [progress], so the cover is seen to travel and resize as
 * one thing (Library's grid ↔ list switch).
 *
 * The cell takes the size of the layout it is in ([list]); what lies past it
 * mid-morph draws unclipped. [progress] is read while measuring and drawing
 * only: a morph frame recomposes nothing.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LibraryMorphCell(
    progress: () -> Float,
    list: Boolean,
    metrics: LibraryMorphMetrics,
    interactionSource: MutableInteractionSource,
    onClick: () -> Unit,
    artwork: @Composable () -> Unit,
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    /** The grid card centres its text (an artist under the round portrait). */
    centered: Boolean = false,
    gridSubtitle: (@Composable () -> Unit)? = null,
    listSubtitle: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    contentAlpha: Float = 1f,
) {
    // The layout not shown keeps its subtitle drawn (it fades) but out of the semantics tree.
    val gridSub: @Composable () -> Unit = {
        if (gridSubtitle != null) Box(if (list) Modifier.clearAndSetSemantics {} else Modifier) { gridSubtitle() }
    }
    val listSub: @Composable () -> Unit = {
        if (listSubtitle != null) Box(if (!list) Modifier.clearAndSetSemantics {} else Modifier) { listSubtitle() }
    }
    val end: @Composable () -> Unit = {
        if (trailing != null) Box(if (!list) Modifier.clearAndSetSemantics {} else Modifier) { trailing() }
    }
    // A grid cell whose width changes (a short view's larger cells, LibrarySparseCells, or a new
    // column count) grows or shrinks its cover on the spatial spring, beside the placement spring
    // carrying it, instead of snapping to the new size. 0 until the cell first lays out.
    val reducedMotion = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val shownCell = remember { Animatable(0f) }
    var cellTarget by remember { mutableIntStateOf(0) }
    val cellSpec = YoinMotion.spatialSpring<Float>()
    // The words alone: the cover is simply there.
    val arrival = remember { Animatable(if (metrics.switching) 0f else 1f) }
    val arrivalSpec = YoinMotion.fastEffectsSpec<Float>()
    LaunchedEffect(arrival) { if (arrival.value < 1f) arrival.animateTo(1f, arrivalSpec) }
    // In another order the cells cross each other: their words go first and are back as the covers land.
    val key = LocalLibraryCellKey.current
    val crossing = remember { Animatable(1f) }
    val turn = metrics.reorders
    val turnSeen = remember { intArrayOf(turn) }
    LaunchedEffect(turn) {
        val carried = turn != turnSeen[0] && !reducedMotion && key != null && key in metrics.carried
        turnSeen[0] = turn
        if (carried) {
            // motion-allow: alpha alone, over in two frames, before the covers have gone far.
            crossing.animateTo(0f, tween(CrossingOutMs))
            delay(CrossingMs)
        }
        if (crossing.value < 1f) crossing.animateTo(1f, arrivalSpec)
    }
    val words = { ((arrival.value - NameFrom) / (1f - NameFrom)).coerceIn(0f, 1f) * crossing.value }
    // A cell starting to shrink lets its words go over a few frames, before they wait ([shrinkingWordsAlpha]).
    // [leftFor] is the width they are leaving for: until this effect has run, they still stand.
    val leave = remember { Animatable(0f) }
    var leftFor by remember { mutableIntStateOf(0) }
    LaunchedEffect(cellTarget, reducedMotion) {
        val target = cellTarget.toFloat()
        if (target <= 0f) return@LaunchedEffect
        val shrinks = !reducedMotion && shownCell.value > target
        leave.snapTo(if (shrinks) 1f else 0f)
        leftFor = cellTarget
        if (shrinks) launch { leave.animateTo(0f, arrivalSpec) }
        if (shownCell.value <= 0f || reducedMotion) shownCell.snapTo(target) else shownCell.animateTo(target, cellSpec)
    }
    Layout(
        contents = listOf(artwork, title, gridSub, listSub, end),
        modifier = modifier
            // Growing or shrinking, a cell passes over the others whole.
            .layout { measurable, constraints ->
                val cell = measurable.measure(constraints)
                layout(cell.width, cell.height) {
                    val resizing = !list && shownCell.value > 0f && abs(shownCell.value - cell.width) > 1f
                    cell.place(0, 0, zIndex = if (resizing) 1f else 0f)
                }
            }
            .onSizeChanged { if (!list) cellTarget = it.width }
            // A row's hover wash in the list; a grid tile's cover lifts under the pointer itself (elasticPress), and a
            // wash there filled the tile's rectangle over the shaped cover (YOI-97).
            .then(if (list) Modifier.pointerPressPreview(interactionSource) else Modifier)
            .handPointer()
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .then(if (contentAlpha < 1f) Modifier.graphicsLayer { alpha = contentAlpha } else Modifier),
    ) { (artMeasurables, titleMeasurables, gridSubMeasurables, listSubMeasurables, endMeasurables), constraints ->
        // A bouncy spring may overshoot a little either way: the cell follows it, within reason.
        val p = progress().coerceIn(-0.2f, 1.2f)
        val own = constraints.maxWidth
        val thumb = LibraryListThumb.roundToPx()
        if (list) metrics.listRowPx = own else metrics.gridCellPx = own
        val grid = if (list) {
            metrics.gridCellPx.takeIf { it > 0 } ?: thumb
        } else {
            shownCell.value.roundToInt().takeIf { it > 0 } ?: own
        }
        // Larger than its place, the cell reaches over its neighbours, which are there at once: its words wait.
        val fit = if (list) 1f else shrinkingWordsAlpha(shown = grid, own = own)
        val fits = { if (fit >= 1f) 1f else maxOf(fit, if (leftFor != own) 1f else leave.value) }
        val row = if (list) own else metrics.listRowPx.takeIf { it > 0 } ?: own

        val art = lerp(grid.toFloat(), thumb.toFloat(), p).roundToInt().coerceAtLeast(1)
        val artPlaceable = artMeasurables.firstOrNull()?.measure(Constraints.fixed(art, art))
        val endPlaceable = endMeasurables.firstOrNull()?.measure(Constraints(maxWidth = row / 2))
        val endWidth = endPlaceable?.width?.takeIf { it > 0 }?.let { it + ListTrailingGap.roundToPx() } ?: 0
        val listTextWidth = (row - thumb - ListTextGap.roundToPx() - endWidth).coerceAtLeast(0)
        // Each label keeps the width of the layout it is seen in: following p, every visible cell laid its
        // text out again on each frame and the ellipsis crept while it faded. The title changes over at
        // half way, where it is hidden (titleAlpha).
        val titleWidth = if (p < TitleSwap) grid else listTextWidth
        val titlePlaceable = titleMeasurables.firstOrNull()?.measure(Constraints(maxWidth = titleWidth))
        val gridSubPlaceable = gridSubMeasurables.firstOrNull()?.measure(Constraints(maxWidth = grid))
        val listSubPlaceable = listSubMeasurables.firstOrNull()?.measure(Constraints(maxWidth = listTextWidth))
        val titleHeight = titlePlaceable?.height ?: 0

        val gridTextTop = grid + GridTextGap.roundToPx()
        // The cell's own height is its final one (the lazy grid lays it out once): a growing cover
        // draws past it until it lands.
        val gridHeight = (if (list) grid else own) + GridTextGap.roundToPx() + titleHeight + (gridSubPlaceable?.height ?: 0)
        val listTextHeight = titleHeight + (listSubPlaceable?.height ?: 0)
        val listTextTop = (thumb - listTextHeight) / 2
        // Beside the cover it is a gap away from the cover as it is just now: on a line of its own the first letters
        // came back over a cover still wide. It changes over where it is hidden, as the title's width does.
        val beside = p >= TitleSwap
        val textX = if (beside) art + ListTextGap.roundToPx() else lerp(0f, (thumb + ListTextGap.roundToPx()).toFloat(), p).roundToInt()
        val textY = lerp(gridTextTop.toFloat(), listTextTop.toFloat(), p).roundToInt()
        fun centring(width: Int): Int =
            if (centered && !beside) lerp(((grid - width) / 2).coerceAtLeast(0).toFloat(), 0f, p).roundToInt() else 0

        layout(own, if (list) thumb else gridHeight) {
            artPlaceable?.placeRelative(0, 0)
            titlePlaceable?.let {
                it.placeRelativeWithLayer(textX + centring(it.width), textY) { alpha = titleAlpha(progress()) * words() * fits() }
            }
            val subtitleY = textY + titleHeight
            gridSubPlaceable?.let {
                it.placeRelativeWithLayer(textX + centring(it.width), subtitleY) {
                    alpha = gridOnlyAlpha(progress()) * words() * fits()
                }
            }
            listSubPlaceable?.let {
                it.placeRelativeWithLayer(textX + centring(it.width), subtitleY) {
                    alpha = listOnlyAlpha(progress()) * words()
                }
            }
            endPlaceable?.let {
                it.placeRelativeWithLayer(row - it.width, (thumb - it.height) / 2) {
                    alpha = listOnlyAlpha(progress()) * words()
                }
            }
        }
    }
}
