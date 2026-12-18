package com.gpo.yoin.desktop.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.shell.PageScrollbar
import com.gpo.yoin.shared.library.FastScrollMath
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

object FastScrollTags {
    const val TRACK = "library.fastscroll"
    const val HANDLE = "library.fastscroll.handle"
    const val BUBBLE = "library.fastscroll.bubble"
    fun tick(label: String) = "library.fastscroll.tick.$label"
}

/**
 * The Library's fast scroller (Android `YoinFastScroller`, the shared [FastScrollMath]): on the grid's end edge, the
 * sections' ticks (a letter, a year, Today …) and a handle where the list is. Press anywhere on the track or drag the
 * handle to go there; while the pointer is on it a bubble names the section under the handle. Shown only when the list
 * is over three screens long ([FastScrollMath.isWorthShowing]); otherwise the plain scroll bar.
 */
@Composable
fun BoxScope.LibraryFastScroller(grid: LazyGridState, itemCount: Int, sections: List<ScrollSection>) {
    val density = LocalDensity.current
    // Lines and screens, read from what the grid laid out: items per line, a line's height with its gap.
    val metrics by remember(grid) {
        derivedStateOf {
            val info = grid.layoutInfo
            val visible = info.visibleItemsInfo
            val first = visible.firstOrNull() ?: return@derivedStateOf null
            val perLine = visible.count { it.row == first.row }.coerceAtLeast(1)
            val nextRow = visible.firstOrNull { it.row > first.row }
            val line = (nextRow?.offset?.y?.minus(first.offset.y) ?: (first.size.height + info.mainAxisItemSpacing)).toFloat().coerceAtLeast(1f)
            val screen = (info.viewportEndOffset - info.viewportStartOffset).toFloat() / line
            val position = (first.index / perLine) + (-first.offset.y + info.viewportStartOffset).toFloat() / line
            Triple(perLine, screen, position)
        }
    }
    val m = metrics ?: return
    val (perLine, screen, position) = m
    if (!FastScrollMath.isWorthShowing(itemCount, perLine, screen)) {
        PageScrollbar(grid)
        return
    }
    val lines = FastScrollMath.lineCount(itemCount, perLine)
    val starts = remember(sections) { IntArray(sections.size) { sections[it].start } }
    val ticks = remember(sections, perLine) { FastScrollMath.tickSections(starts, sections.map { it.tick }, perLine) }
    val scope = rememberCoroutineScope()
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    var dragging by remember { mutableStateOf<Float?>(null) }
    var heightPx by remember { mutableStateOf(1) }
    val fraction = dragging ?: FastScrollMath.handleFraction(position, lines, screen)
    val handleH = with(density) { 40.dp.toPx() }
    val travel = (heightPx - handleH).coerceAtLeast(1f)
    fun jump(y: Float) {
        val f = ((y - handleH / 2) / travel).coerceIn(0f, 1f)
        dragging = f
        val index = FastScrollMath.jumpIndex(f, itemCount, perLine, screen)
        scope.launch { grid.scrollToItem(index) }
    }
    Box(
        Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(top = 12.dp, bottom = 12.dp).width(36.dp)
            .testTag(FastScrollTags.TRACK)
            .onSizeChanged { heightPx = it.height }
            .hoverable(hover)
            .pointerHoverIcon(PointerIcon.Default)
            .pointerInput(itemCount, perLine, screen, travel) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    jump(down.position.y)
                    while (true) {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull() ?: break
                        if (!c.pressed) break
                        c.consume()
                        jump(c.position.y)
                    }
                    dragging = null
                }
            },
    ) {
        // The ticks: each run's label where the handle first names it, crowded ones moved down or left out.
        val labelGap = with(density) { 16.dp.toPx() }
        val centers = FastScrollMath.tickCenters(IntArray(ticks.size) { starts[ticks[it]] }, itemCount, perLine, travel, handleH / 2)
        val places = FastScrollMath.placeTicks(centers, labelGap)
        val active = FastScrollMath.sectionAt(starts, FastScrollMath.labelIndex(fraction, itemCount, perLine))
        ticks.forEachIndexed { i, s ->
            val y = places[i]
            if (y.isNaN()) return@forEachIndexed
            val label = sections[s].tick
            val on = active >= 0 && sections[active].tick == label
            Text(
                label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (on) FontWeight.Bold else FontWeight.Medium),
                color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.align(Alignment.TopEnd).padding(end = 12.dp)
                    .offset { IntOffset(0, (y - labelGap / 2).roundToInt()) }.testTag(FastScrollTags.tick(label)),
            )
        }
        // The handle: the list's place on the track.
        val top = (fraction * travel).roundToInt()
        Box(
            Modifier.align(Alignment.TopEnd).padding(end = 3.dp).offset { IntOffset(0, top) }
                .size(6.dp, 40.dp).background(
                    if (dragging != null || hovered) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    YoinShapeTokens.Full,
                ).testTag(FastScrollTags.HANDLE),
        )
        if ((dragging != null || hovered) && active >= 0) {
            BubbleLabel(sections[active].label, top + (handleH / 2).roundToInt())
        }
    }
}

/** The bubble beside the handle: the section's full name ("Dec 2026", "This week", "Z"). */
@Composable
private fun BoxScope.BubbleLabel(label: String, centerY: Int) {
    val h = with(LocalDensity.current) { 32.dp.roundToPx() }
    Box(
        Modifier.align(Alignment.TopEnd).offset { IntOffset(-48.dp.roundToPx(), centerY - h / 2) }
            .background(MaterialTheme.colorScheme.inverseSurface, YoinShapeTokens.Full)
            .padding(horizontal = 14.dp, vertical = 6.dp).testTag(FastScrollTags.BUBBLE),
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.inverseOnSurface, maxLines = 1)
    }
}
