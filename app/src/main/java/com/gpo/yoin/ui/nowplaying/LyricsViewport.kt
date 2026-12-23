package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * Where the line being sung sits on the expanded lyric page: its row's CENTRE
 * at this share of the clean band, the part of the window between the two edge
 * fades. With the fades equal that is the window's middle, on a ~600dp portrait
 * page and a ~227dp landscape phone page alike.
 */
internal const val LyricsFocusFraction = 0.5f

/** Each edge fade of the expanded lyric page, at most. */
internal val LyricsEdgeFade = 64.dp

/**
 * …and never more than this share of the window per edge, so a short window
 * (a landscape phone's ~227dp page) keeps a clean middle for a wrapped line
 * and its translation.
 */
internal val LyricsEdgeFadeMaxFraction = 0.2f

/** The edge fade a [viewportPx]-tall lyric window draws, for a full fade of [fadePx]. */
internal fun lyricsEdgeFadePx(viewportPx: Int, fadePx: Int): Int =
    minOf(fadePx, (viewportPx * LyricsEdgeFadeMaxFraction).roundToInt()).coerceAtLeast(0)

/**
 * The `scrollOffset` for `LazyListState.scrollToItem` that seats a [rowPx]-tall
 * focus row: its centre at [focusFraction] of the clean band between
 * [fadeTopPx] and the bottom fade, the whole row inside the band. A row taller
 * than the band starts at the band's top, so its first line reads crisp and
 * the rest runs into the bottom fade.
 *
 * Measured from the list's content start, which sits [contentPaddingTopPx]
 * below the window's top (a scroll offset of 0 puts the row's top there).
 */
internal fun lyricsFocusScrollOffsetPx(
    viewportPx: Int,
    contentPaddingTopPx: Int,
    rowPx: Int,
    fadeTopPx: Int,
    fadeBottomPx: Int,
    focusFraction: Float = LyricsFocusFraction
): Int {
    val bandTop = fadeTopPx
    val bandBottom = (viewportPx - fadeBottomPx).coerceAtLeast(bandTop)
    val rowTop = if (rowPx >= bandBottom - bandTop) {
        bandTop
    } else {
        (bandTop + (bandBottom - bandTop) * focusFraction - rowPx / 2f)
            .roundToInt()
            .coerceIn(bandTop, bandBottom - rowPx)
    }
    return contentPaddingTopPx - rowTop
}

/**
 * [lyricsFocusScrollOffsetPx] for item [target] of this layout, with edge fades
 * of [fadePx] at most. A row that isn't laid out yet is sized like the lyric
 * rows that are (their mean), so the caller seats it again once it is
 * ([lyricsFocusSeatRemainderPx]).
 */
internal fun LazyListLayoutInfo.lyricsFocusScrollOffsetPx(
    target: Int,
    fadePx: Int,
    focusFraction: Float = LyricsFocusFraction,
    endItem: Int = -1,
    endTailPx: Int = 0,
): Int {
    val viewport = viewportSize.height
    val fade = lyricsEdgeFadePx(viewport, fadePx)
    val targetInfo = visibleItemsInfo.firstOrNull { it.index == target }
    val rowPx = targetInfo?.size
        ?: visibleItemsInfo.filter { it.key is Int }.takeIf { it.isNotEmpty() }?.let { rows ->
            rows.sumOf { it.size } / rows.size
        }
        ?: 0
    val seated = lyricsFocusScrollOffsetPx(
        viewportPx = viewport,
        contentPaddingTopPx = -viewportStartOffset,
        rowPx = rowPx,
        fadeTopPx = fade,
        fadeBottomPx = fade,
        focusFraction = focusFraction,
    )
    // Once the song's last line is on screen there is nothing left to scroll
    // in from below: the list stops where its natural end would, and the sung
    // line walks on down the screen instead of holding the raised seat over
    // an empty bottom (owner 2026-11-16).
    val end = visibleItemsInfo.firstOrNull { it.index == endItem }
    if (targetInfo == null || end == null || target > endItem) return seated
    return minOf(
        seated,
        lyricsEndClampScrollOffsetPx(
            viewportPx = viewport,
            contentPaddingTopPx = -viewportStartOffset,
            targetToEndBottomPx = end.offset + end.size - targetInfo.offset,
            endTailPx = endTailPx,
        ),
    )
}

/**
 * The largest `scrollOffset` for the focus row that still leaves the song's
 * last row ending [endTailPx] above the window's bottom — where the list rests
 * when nothing follows it. [targetToEndBottomPx]: the focus row's top → the
 * last row's bottom.
 */
internal fun lyricsEndClampScrollOffsetPx(
    viewportPx: Int,
    contentPaddingTopPx: Int,
    targetToEndBottomPx: Int,
    endTailPx: Int,
): Int = contentPaddingTopPx - (viewportPx - endTailPx - targetToEndBottomPx)

/**
 * How far item [target] still has to scroll (px, + = forward) to sit on its
 * focus seat, by its laid-out size; null while it isn't laid out.
 */
internal fun LazyListLayoutInfo.lyricsFocusSeatRemainderPx(
    target: Int,
    fadePx: Int,
    focusFraction: Float = LyricsFocusFraction,
    endItem: Int = -1,
    endTailPx: Int = 0,
): Int? {
    val row = visibleItemsInfo.firstOrNull { it.index == target } ?: return null
    // A scroll offset of s leaves the row's offset at -s.
    return lyricsFocusScrollOffsetPx(target, fadePx, focusFraction, endItem, endTailPx) + row.offset
}

/**
 * Where on the SCREEN the line being sung sits, wherever the lyric page is
 * laid out (owner 2026-11-08 「不管在什么地方播放，歌词高亮都应该在屏幕中间靠上的
 * 位置」): its centre at this share of the window's height.
 */
internal const val LyricsScreenSeat = 0.4f

/** The seat never climbs above this share of the clean band, so sung lines still show above it. */
internal const val LyricsSeatMinFraction = 0.2f

/**
 * The [LyricsFocusFraction]-style share of the clean band that puts the focus
 * row's centre at [LyricsScreenSeat] of a [screenPx]-tall window, for a lyric
 * window [windowPx] tall whose top sits [windowTopPx] below the screen's top.
 * Held between [LyricsSeatMinFraction] and the band's middle: a window that
 * starts below the seat keeps a few lines above the row, and one that ends
 * above it (the top half of a hinge) never sinks it past the middle.
 * Stepped to 2% so a pixel of drift never re-seats the list.
 */
internal fun lyricsScreenSeatFraction(
    windowTopPx: Float,
    windowPx: Int,
    screenPx: Int,
    fadePx: Int,
    stepped: Boolean = true,
): Float {
    val fade = lyricsEdgeFadePx(windowPx, fadePx)
    val band = windowPx - fade * 2
    if (band <= 0 || screenPx <= 0) return LyricsFocusFraction
    val raw = (screenPx * LyricsScreenSeat - windowTopPx - fade) / band
    val held = raw.coerceIn(LyricsSeatMinFraction, LyricsFocusFraction)
    return if (stepped) (held * 50f).roundToInt() / 50f else held
}

/**
 * The seat a settled window takes: [next] (its screen seat), unless the sung
 * row already sits within [slopPx] of it — then [actual], the row's own place
 * (both as shares of a [bandPx] clean band), so a window that ends a few
 * pixels off its estimate does not glide the line for nothing, and later
 * lines keep the same place. [actual] null: the row isn't laid out / followed.
 */
internal fun lyricsSettledSeat(actual: Float?, next: Float, bandPx: Int, slopPx: Float): Float =
    if (actual != null && bandPx > 0 && kotlin.math.abs(next - actual) * bandPx <= slopPx) actual else next

/**
 * Apply to a wrapper around the list, so the changing measure policy does not
 * invalidate the list node itself. Measure at the expanded height throughout
 * the stage reshape. Only
 * its visible window and placement change. This avoids remeasuring/recentering
 * the lazy list after every animation frame, while keeping the active line at
 * [focusFraction] of the visible window. Pass the share of the window the
 * focus seat sits at: with equal edge fades and a seat in the middle of the
 * band between them ([lyricsFocusScrollOffsetPx]), that is
 * [LyricsFocusFraction] at any window height.
 */
internal fun Modifier.lyricsViewport(
    growthPx: () -> Int,
    focusFraction: Float = LyricsFocusFraction,
): Modifier =
    clipToBounds().layout { measurable, constraints ->
        if (!constraints.hasBoundedHeight) {
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        } else {
            val height = constraints.maxHeight
            val expandedHeight = (height + growthPx()).coerceAtLeast(height)
            val placeable = measurable.measure(
                constraints.copy(minHeight = expandedHeight, maxHeight = expandedHeight),
            )
            layout(placeable.width, height) {
                placeable.placeWithLayer(
                    x = 0,
                    y = ((height - expandedHeight) * focusFraction).roundToInt(),
                )
            }
        }
    }

/**
 * The stage reshape around the small lyric list (the resting page's, fading as the page expands). While
 * [active], the list is laid out ONCE at the height its window ends at ([growthPx] more than now) and only moves
 * in the live window: laid out at every height in between, it composed rows, measured twice (lookahead) and was
 * scrolled to its anchor again on every frame (YOI-160).
 */
@Stable
internal class LyricsWindowReshape(
    val active: () -> Boolean,
    val growthPx: () -> Int,
)

/** Where the small list anchors the line being sung: its row's top at this share of the window. */
internal const val LyricsListAnchorFraction = 0.22f

/**
 * Where a [viewportPx]-tall lyric list puts its anchored row's top (from the viewport's top): on [anchorPx],
 * unless the list ends first. It never scrolls past its start ([startPx], the row's top with the list at rest)
 * nor leaves a gap under its end ([tailPx], the row's top → the list's end, padding included).
 */
internal fun lyricsAnchoredRowTopPx(viewportPx: Int, anchorPx: Int, startPx: Int?, tailPx: Int?): Int {
    val aboveEnd = if (tailPx == null) anchorPx else maxOf(anchorPx, viewportPx - tailPx)
    return if (startPx == null) aboveEnd else minOf(aboveEnd, startPx)
}

/**
 * How far the small list laid out for a [laidPx] window moves to show in a [windowPx] one exactly what a list
 * laid out at [windowPx] would: the anchored row [target] on the same place, list ends included.
 */
internal fun LazyListLayoutInfo.lyricsReshapeShiftPx(target: Int, windowPx: Int, laidPx: Int): Int {
    if (target < 0 || windowPx == laidPx) return 0
    val row = visibleItemsInfo.firstOrNull { it.index == target }
    val first = visibleItemsInfo.firstOrNull()?.takeIf { it.index == 0 }
    val last = visibleItemsInfo.lastOrNull()?.takeIf { it.index == totalItemsCount - 1 }
    val start = if (row != null && first != null) row.offset - first.offset + beforeContentPadding else null
    val tail = if (row != null && last != null) last.offset + last.size - row.offset + afterContentPadding else null
    fun top(viewport: Int) = lyricsAnchoredRowTopPx(
        viewportPx = viewport,
        anchorPx = (viewport * LyricsListAnchorFraction).toInt() + beforeContentPadding,
        startPx = start,
        tailPx = tail,
    )
    return top(windowPx) - top(laidPx)
}

/**
 * Opens a band of [bandPx] at the top of the lyrics window WITHOUT moving a
 * line: this node's content window (and whatever rides on it, e.g. the edge
 * fade) starts below the band, while [lyricsWindowContentAboveBand] keeps the
 * list inside at its full height and screen position. The list's measured
 * size never changes, so nothing re-centres. Pair them, outer → inner:
 * `lyricsWindowBelowBand(b).<fade>.clipToBounds().lyricsWindowContentAboveBand(b)`.
 */
internal fun Modifier.lyricsWindowBelowBand(bandPx: () -> Int): Modifier = layout { measurable, constraints ->
    if (!constraints.hasBoundedHeight) {
        val placeable = measurable.measure(constraints)
        return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
    val height = constraints.maxHeight
    val band = bandPx().coerceIn(0, height)
    val placeable = measurable.measure(
        constraints.copy(minHeight = height - band, maxHeight = height - band),
    )
    layout(placeable.width, height) { placeable.place(0, band) }
}

/** Inner half of [lyricsWindowBelowBand]: content at the full height, drawn from above the window. */
internal fun Modifier.lyricsWindowContentAboveBand(bandPx: () -> Int): Modifier = layout { measurable, constraints ->
    if (!constraints.hasBoundedHeight) {
        val placeable = measurable.measure(constraints)
        return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
    val window = constraints.maxHeight
    val band = bandPx().coerceAtLeast(0)
    val placeable = measurable.measure(
        constraints.copy(minHeight = window + band, maxHeight = window + band),
    )
    layout(placeable.width, window) { placeable.place(0, -band) }
}
