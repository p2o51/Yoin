package com.gpo.yoin.ui.inbox.image

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/*
 * Where an opened picture's parts lie, dp: the picture, the keys under it, the list. The list gets what it needs and the
 * picture the rest, so one screen shows every song; what is done most is at the bottom, under the thumb.
 */

internal const val ImageBarHeight = 64f
private const val BarFoot = 8f
private const val Air = 16f

/** Between the picture and its keys. */
private const val ToolsAir = 12f

/** The round buttons' row over the picture. */
private const val Head = 64f
private const val ColumnGap = 32f

/** A portrait's list and picture are no wider than this; a landscape's column. */
private const val PortraitMost = 640f
private const val ColumnMost = 560f

/** The picture keeps this much of the height, however many songs there are; less where the type is large. */
private const val PictureLeast = 240f
private const val PictureLeastLarge = 140f
private const val LargeRow = 80f

/** Its keys are no narrower than this, however slim the picture. */
private const val ToolsLeast = 336f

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
    val toolsLeft: Float,
    val toolsTop: Float,
    val toolsWidth: Float,
    val toolsHeight: Float,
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
 * What the page has to show: [rows] of [rowHeight] with [extra] (the prints) under them, its keys [tools] high (0: none),
 * and whether there is a [bar]. [big]: the picture has all the room the list would take.
 */
internal data class ImageWants(
    val rows: Int,
    val rowHeight: Float,
    val extra: Float = 0f,
    val tools: Float = 56f,
    val bar: Boolean = true,
    val big: Boolean = false,
) {
    val list: Float get() = rows * rowHeight + extra
    val underPicture: Float get() = if (tools > 0f) ToolsAir + tools else 0f
    val pictureLeast: Float get() = if (rowHeight > LargeRow) PictureLeastLarge else PictureLeast
}

/** [ratio]: the picture's height over its width. */
internal fun placeImage(space: ImageSpace, ratio: Float, wants: ImageWants): ImagePlan {
    val r = if (ratio.isFinite() && ratio > 0f) ratio else 1f
    return when {
        space.sideBySide -> beside(space, r, wants)
        space.hinge != null -> folded(space, r, wants, space.hinge)
        else -> under(space, r, wants)
    }
}

private fun ImageSpace.barTop(): Float = height - bottom - ImageBarHeight - BarFoot

/** Where the list has to end. */
private fun ImageSpace.foot(bar: Boolean): Float = if (bar) barTop() - Air else height - bottom - BarFoot

private fun under(space: ImageSpace, ratio: Float, wants: ImageWants): ImagePlan {
    val edge = space.edge()
    val top = space.top + Head
    val most = max(0f, space.foot(wants.bar) - top - wants.underPicture)
    val inner = space.width - space.left - space.right - 2 * edge
    val width = min(PortraitMost, inner)
    val listMost = most - Air - min(width * ratio, wants.pictureLeast)
    val listHeight = if (wants.big) 0f else fit(wants, listMost).coerceAtMost(most)
    val room = max(0f, most - if (listHeight > 0f) listHeight + Air else 0f)
    val pictureWidth = if (space.wide) fitted(width, room, ratio) else width
    val image = pictureWidth * ratio
    val height = min(image, room)
    val middle = space.left + edge + inner / 2
    val tools = if (space.wide) max(pictureWidth, ToolsLeast).coerceAtMost(width) else width
    return ImagePlan(
        pictureLeft = middle - pictureWidth / 2,
        pictureTop = top,
        pictureWidth = pictureWidth,
        pictureHeight = height,
        imageHeight = image,
        toolsLeft = middle - tools / 2,
        toolsTop = top + height + ToolsAir,
        toolsWidth = tools,
        toolsHeight = wants.tools,
        columnLeft = middle - width / 2,
        columnWidth = width,
        rowsTop = top + height + wants.underPicture + Air,
        rowsHeight = listHeight,
        barTop = space.barTop(),
        grows = wants.big || height < image - 1f,
    )
}

/** Side by side: the picture over its keys, which stand on the bar's line; the list and the bar have the column beside them. */
private fun beside(space: ImageSpace, ratio: Float, wants: ImageWants): ImagePlan {
    // On a low window the round buttons stand beside the picture and the column, not over them.
    val edge = space.edge() + if (space.low) Head else 0f
    val top = space.top + if (space.low) BarFoot else Head
    val tall = max(0f, space.height - space.bottom - BarFoot - top - wants.underPicture)
    val inner = space.width - space.left - space.right - 2 * edge
    val pictureWidth = fitted(max(NarrowLeast, inner - ColumnGap - ColumnMost + 80f).coerceAtMost(inner * .6f), tall, ratio)
    val image = pictureWidth * ratio
    val height = min(image, tall)
    val tools = max(pictureWidth, min(ToolsLeast, inner * .5f))
    val column = min(ColumnMost, inner - ColumnGap - tools)
    val left = space.left + edge + (inner - tools - ColumnGap - column) / 2
    val most = max(0f, space.foot(wants.bar) - top)
    return ImagePlan(
        pictureLeft = left + (tools - pictureWidth) / 2,
        pictureTop = top,
        pictureWidth = pictureWidth,
        pictureHeight = height,
        imageHeight = image,
        toolsLeft = left,
        toolsTop = top + height + ToolsAir,
        toolsWidth = tools,
        toolsHeight = wants.tools,
        columnLeft = left + tools + ColumnGap,
        columnWidth = column,
        rowsTop = top,
        rowsHeight = fit(wants, most).coerceAtMost(most),
        barTop = space.barTop(),
        grows = false,
    )
}

/** Half folded, standing on its lower half: the picture on the upper one, what is touched on the lower. */
private fun folded(space: ImageSpace, ratio: Float, wants: ImageWants, hinge: ClosedFloatingPointRange<Float>): ImagePlan {
    val edge = space.edge()
    val top = space.top + Head
    val inner = space.width - space.left - space.right - 2 * edge
    val width = min(PortraitMost, inner)
    val room = max(0f, hinge.start - Air - top)
    val pictureWidth = fitted(width, room, ratio)
    val image = pictureWidth * ratio
    val toolsTop = hinge.endInclusive + Air
    val rowsTop = toolsTop + if (wants.tools > 0f) wants.tools + Air else 0f
    val most = max(0f, space.foot(wants.bar) - rowsTop)
    val middle = space.left + edge + inner / 2
    return ImagePlan(
        pictureLeft = middle - pictureWidth / 2,
        pictureTop = top,
        pictureWidth = pictureWidth,
        pictureHeight = min(image, room),
        imageHeight = image,
        toolsLeft = middle - width / 2,
        toolsTop = toolsTop,
        toolsWidth = width,
        toolsHeight = wants.tools,
        columnLeft = middle - width / 2,
        columnWidth = width,
        rowsTop = rowsTop,
        rowsHeight = fit(wants, most).coerceAtMost(most),
        barTop = space.barTop(),
        grows = false,
    )
}

/** How wide a picture is seen whole in [room], up to [most]; a long one stays readable and scrolls. */
private fun fitted(most: Float, room: Float, ratio: Float): Float = max(min(most, room / ratio), min(most, NarrowLeast))

/**
 * All of the list where there is [most] for it. Else as much as there is, ending in the middle of a row, so it shows there
 * is more (a print cut anywhere shows it by itself).
 */
private fun fit(wants: ImageWants, most: Float): Float {
    val want = wants.list
    val row = wants.rowHeight
    return when {
        want <= 0f -> 0f
        want <= most -> want
        most >= wants.rows * row -> most
        else -> ((floor(most / row - .5f) + .5f) * row).coerceAtLeast(row)
    }
}

/** How far the picture (≤ 0) is moved up in its window so that the lines at [ys] (their middles, dp) are seen; null: [now], within bounds. [zoom]: it is shown that much larger. */
internal fun panFor(plan: ImagePlan, ys: List<Float>?, now: Float, zoom: Float = 1f): Float {
    val least = min(0f, plan.pictureHeight - plan.imageHeight * zoom)
    if (ys.isNullOrEmpty() || zoom != 1f) return now.coerceIn(least, 0f)
    val from = ys.min() - LineAir
    val to = ys.max() + LineAir
    val at = if (to - from > plan.pictureHeight) -from else plan.pictureHeight / 2 - (from + to) / 2
    return at.coerceIn(least, 0f)
}

private const val LineAir = 34f
