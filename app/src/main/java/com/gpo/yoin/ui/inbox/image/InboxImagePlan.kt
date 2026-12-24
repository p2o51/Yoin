package com.gpo.yoin.ui.inbox.image

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/*
 * Where an opened picture's parts lie, dp. The rows get what they need and the picture the rest, so one screen shows
 * every song found; what is done most is at the bottom, under the thumb.
 */

internal const val ImageBarHeight = 64f
private const val BarFoot = 8f
private const val Air = 16f

/** The round buttons' row over the picture. */
private const val Head = 64f
private const val ColumnGap = 32f

/** A portrait's list and picture are no wider than this; a landscape's column. */
private const val PortraitMost = 640f
private const val ColumnMost = 560f

/** The picture keeps this much of the height, however many songs there are. */
private const val PictureLeast = 240f

/** A long screenshot is no narrower than this where it could be shown whole: it scrolls instead. */
private const val NarrowLeast = 280f

/** The window as the page has it: what the system's bars and the keyboard ([bottom]) take off each side, the fold lying across it. */
internal data class ImageSpace(
    val width: Float,
    val height: Float,
    val top: Float = 0f,
    val bottom: Float = 0f,
    val left: Float = 0f,
    val right: Float = 0f,
    /** Shorter than a tablet's: a phone on its side. */
    val low: Boolean = false,
    /** A half-folded screen's hinge, from top to bottom; null where there is none. */
    val hinge: ClosedFloatingPointRange<Float>? = null,
) {
    val wide: Boolean get() = width >= 600f

    /** Picture and list side by side. */
    val sideBySide: Boolean get() = hinge == null && (low && width > height || width >= 840f && width > height)
}

/** [placeImage]'s answer. The picture is seen through a window [pictureHeight] tall; whole it is [imageHeight]. */
internal data class ImagePlan(
    val pictureLeft: Float,
    val pictureTop: Float,
    val pictureWidth: Float,
    val pictureHeight: Float,
    val imageHeight: Float,
    val columnLeft: Float,
    val columnWidth: Float,
    val rowsTop: Float,
    val rowsHeight: Float,
    val barTop: Float,
    /** A tap on the picture gives it all the room, or takes it back. */
    val grows: Boolean,
)

/** The page's side margin. */
internal fun ImageSpace.edge(): Float = if (wide) 24f else 16f

/**
 * [ratio]: the picture's height over its width. [rows] of [rowHeight] lie under it ([resting]), or, while something is
 * being chosen, just over the bar. [big]: the picture has all the room.
 */
internal fun placeImage(space: ImageSpace, ratio: Float, rows: Int, rowHeight: Float, big: Boolean, resting: Boolean): ImagePlan {
    val r = if (ratio.isFinite() && ratio > 0f) ratio else 1f
    val barTop = space.height - space.bottom - ImageBarHeight - BarFoot
    val want = rows * rowHeight
    return when {
        space.sideBySide -> beside(space, r, want, rowHeight, barTop, resting)
        space.hinge != null -> folded(space, r, want, rowHeight, barTop, space.hinge, resting)
        else -> under(space, r, want, rowHeight, barTop, big, resting)
    }
}

private fun under(space: ImageSpace, ratio: Float, want: Float, rowHeight: Float, barTop: Float, big: Boolean, resting: Boolean): ImagePlan {
    val edge = space.edge()
    val top = space.top + Head
    val most = max(0f, barTop - Air - top)
    val inner = space.width - space.left - space.right - 2 * edge
    val width = min(PortraitMost, inner)
    val rowsMost = most - Air - min(width * ratio, PictureLeast)
    val rowsHeight = if (big) 0f else rowsIn(want, rowsMost, rowHeight).coerceAtMost(most)
    val room = max(0f, most - if (rowsHeight > 0f) rowsHeight + Air else 0f)
    val pictureWidth = if (space.wide) fitted(width, room, ratio) else width
    val image = pictureWidth * ratio
    val height = min(image, room)
    val middle = space.left + edge + inner / 2
    return ImagePlan(
        pictureLeft = middle - pictureWidth / 2,
        pictureTop = top,
        pictureWidth = pictureWidth,
        pictureHeight = height,
        imageHeight = image,
        columnLeft = middle - width / 2,
        columnWidth = width,
        rowsTop = if (resting || rowsHeight == 0f) top + height + Air else barTop - Air - rowsHeight,
        rowsHeight = rowsHeight,
        barTop = barTop,
        grows = big || height < image - 1f,
    )
}

/** Side by side: the picture's foot is the bar's, and the list and the bar have the column beside it. */
private fun beside(space: ImageSpace, ratio: Float, want: Float, rowHeight: Float, barTop: Float, resting: Boolean): ImagePlan {
    // On a low window the round buttons stand beside the picture and the column, not over them.
    val edge = space.edge() + if (space.low) Head else 0f
    val top = space.top + if (space.low) BarFoot else Head
    val most = max(0f, barTop - Air - top)
    val tall = most + Air + ImageBarHeight
    val inner = space.width - space.left - space.right - 2 * edge
    val pictureWidth = fitted(max(NarrowLeast, inner - ColumnGap - ColumnMost + 80f).coerceAtMost(inner * .6f), tall, ratio)
    val image = pictureWidth * ratio
    val column = min(ColumnMost, inner - ColumnGap - pictureWidth)
    val left = space.left + edge + (inner - pictureWidth - ColumnGap - column) / 2
    val rowsHeight = rowsIn(want, most, rowHeight).coerceAtMost(most)
    return ImagePlan(
        pictureLeft = left,
        pictureTop = top,
        pictureWidth = pictureWidth,
        pictureHeight = min(image, tall),
        imageHeight = image,
        columnLeft = left + pictureWidth + ColumnGap,
        columnWidth = column,
        rowsTop = if (resting) top else barTop - Air - rowsHeight,
        rowsHeight = rowsHeight,
        barTop = barTop,
        grows = false,
    )
}

/** Half folded, standing on its lower half: the picture on the upper one, what is touched on the lower. */
private fun folded(
    space: ImageSpace,
    ratio: Float,
    want: Float,
    rowHeight: Float,
    barTop: Float,
    hinge: ClosedFloatingPointRange<Float>,
    resting: Boolean,
): ImagePlan {
    val edge = space.edge()
    val top = space.top + Head
    val inner = space.width - space.left - space.right - 2 * edge
    val width = min(PortraitMost, inner)
    val room = max(0f, hinge.start - Air - top)
    val pictureWidth = fitted(width, room, ratio)
    val image = pictureWidth * ratio
    val rowsTop = hinge.endInclusive + Air
    val most = max(0f, barTop - Air - rowsTop)
    val rowsHeight = rowsIn(want, most, rowHeight).coerceAtMost(most)
    val middle = space.left + edge + inner / 2
    return ImagePlan(
        pictureLeft = middle - pictureWidth / 2,
        pictureTop = top,
        pictureWidth = pictureWidth,
        pictureHeight = min(image, room),
        imageHeight = image,
        columnLeft = middle - width / 2,
        columnWidth = width,
        rowsTop = if (resting) rowsTop else barTop - Air - rowsHeight,
        rowsHeight = rowsHeight,
        barTop = barTop,
        grows = false,
    )
}

/** How wide a picture is seen whole in [room], up to [most]; a long one stays readable and scrolls. */
private fun fitted(most: Float, room: Float, ratio: Float): Float = max(min(most, room / ratio), min(most, NarrowLeast))

/** All of [want] where there is [most] for it; else whole rows and half of one more, so it shows there is more. */
private fun rowsIn(want: Float, most: Float, row: Float): Float = when {
    want <= 0f -> 0f
    want <= most -> want
    else -> ((floor(most / row - .5f) + .5f) * row).coerceAtLeast(row)
}

/** How far the picture (≤ 0) is moved up in its window so that the lines at [ys] (their middles, dp) are seen; null: [now], within bounds. */
internal fun panFor(plan: ImagePlan, ys: List<Float>?, now: Float): Float {
    val least = min(0f, plan.pictureHeight - plan.imageHeight)
    if (ys.isNullOrEmpty()) return now.coerceIn(least, 0f)
    val from = ys.min() - LineAir
    val to = ys.max() + LineAir
    val at = if (to - from > plan.pictureHeight) -from else plan.pictureHeight / 2 - (from + to) / 2
    return at.coerceIn(least, 0f)
}

private const val LineAir = 34f
