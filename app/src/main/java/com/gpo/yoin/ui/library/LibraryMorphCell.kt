@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.library

import androidx.compose.animation.core.Animatable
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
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
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/** The title's opacity at morph [progress]: whole at either end, down to a fifth halfway. */
private fun travellingTextAlpha(progress: Float): Float =
    1f - TravellingTextDip * sin(PI.toFloat() * progress.coerceIn(0f, 1f))

private const val TravellingTextDip = 0.8f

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
}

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
    LaunchedEffect(cellTarget, reducedMotion) {
        val target = cellTarget.toFloat()
        if (target <= 0f) return@LaunchedEffect
        if (shownCell.value <= 0f || reducedMotion) shownCell.snapTo(target) else shownCell.animateTo(target, cellSpec)
    }
    Layout(
        contents = listOf(artwork, title, gridSub, listSub, end),
        modifier = modifier
            .onSizeChanged { if (!list) cellTarget = it.width }
            .pointerPressPreview(interactionSource)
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
        val row = if (list) own else metrics.listRowPx.takeIf { it > 0 } ?: own

        val art = lerp(grid.toFloat(), thumb.toFloat(), p).roundToInt().coerceAtLeast(1)
        val artPlaceable = artMeasurables.firstOrNull()?.measure(Constraints.fixed(art, art))
        val endPlaceable = endMeasurables.firstOrNull()?.measure(Constraints(maxWidth = row / 2))
        val endWidth = endPlaceable?.width?.takeIf { it > 0 }?.let { it + ListTrailingGap.roundToPx() } ?: 0
        val listTextWidth = (row - thumb - ListTextGap.roundToPx() - endWidth).coerceAtLeast(0)
        val textWidth = lerp(grid.toFloat(), listTextWidth.toFloat(), p).roundToInt().coerceAtLeast(0)
        val textConstraints = Constraints(maxWidth = textWidth)
        val titlePlaceable = titleMeasurables.firstOrNull()?.measure(textConstraints)
        val gridSubPlaceable = gridSubMeasurables.firstOrNull()?.measure(textConstraints)
        val listSubPlaceable = listSubMeasurables.firstOrNull()?.measure(textConstraints)
        val titleHeight = titlePlaceable?.height ?: 0

        val gridTextTop = grid + GridTextGap.roundToPx()
        // The cell's own height is its final one (the lazy grid lays it out once): a growing cover
        // draws past it until it lands.
        val gridHeight = (if (list) grid else own) + GridTextGap.roundToPx() + titleHeight + (gridSubPlaceable?.height ?: 0)
        val listTextHeight = titleHeight + (listSubPlaceable?.height ?: 0)
        val listTextTop = (thumb - listTextHeight) / 2
        val textX = lerp(0f, (thumb + ListTextGap.roundToPx()).toFloat(), p).roundToInt()
        val textY = lerp(gridTextTop.toFloat(), listTextTop.toFloat(), p).roundToInt()
        fun centring(width: Int): Int =
            if (centered) lerp(((textWidth - width) / 2).toFloat(), 0f, p).roundToInt() else 0

        layout(own, if (list) thumb else gridHeight) {
            artPlaceable?.placeRelative(0, 0)
            // The title stays, dimmed while it travels: mid-morph the cells cross each other's
            // paths, and the covers carry the motion.
            titlePlaceable?.let {
                it.placeRelativeWithLayer(textX + centring(it.width), textY) { alpha = travellingTextAlpha(progress()) }
            }
            // The subtitles take turns, never both at once: the old one out in the first half, the
            // new one in over the second.
            val subtitleY = textY + titleHeight
            gridSubPlaceable?.let {
                it.placeRelativeWithLayer(textX + centring(it.width), subtitleY) {
                    alpha = (1f - 2f * progress()).coerceIn(0f, 1f)
                }
            }
            listSubPlaceable?.let {
                it.placeRelativeWithLayer(textX + centring(it.width), subtitleY) {
                    alpha = (2f * progress() - 1f).coerceIn(0f, 1f)
                }
            }
            endPlaceable?.let {
                it.placeRelativeWithLayer(row - it.width, (thumb - it.height) / 2) {
                    alpha = (2f * progress() - 1f).coerceIn(0f, 1f)
                }
            }
        }
    }
}
