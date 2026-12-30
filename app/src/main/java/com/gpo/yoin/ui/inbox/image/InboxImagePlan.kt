package com.gpo.yoin.ui.inbox.image

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/*
 * Where an opened picture's parts lie, dp: the picture, the keys under it, what came back from another app, the list. The list gets what it needs and the
 * picture the rest, so one screen shows every song; what is done most is at the bottom, under the thumb. While words are
 * chosen it is the other way round: the pictures have the room, whole, and the list is there only where it takes none.
 */

internal const val ImageBarHeight = 64f
private const val BarFoot = 8f
private const val Air = 16f

/** Between the picture and its keys; where the dots stand between them, too. */
private const val ToolsAir = 12f
private const val DotsAir = 24f

/** Between the texts and links and the list. */
private const val CopiedAir = 8f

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
private const val ToolsLeast = 400f

/** A long screenshot is no narrower than this where it could be shown whole: it scrolls instead. */
private const val NarrowLeast = 280f

/** One too long for that, its words to be picked: it scrolls anyway, so it is as wide as the phone it was taken on. */
private const val LongWidth = 412f

/** 完成 beside the keys, in one line under the picture. */
private const val DoneWidth = 224f
private const val LineMost = 720f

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

/** A picture seen through a window [height] tall; whole it is [imageHeight]. */
internal data class PictureFrame(val width: Float, val height: Float, val imageHeight: Float) {
    val cropped: Boolean get() = height < imageHeight - 1f
}

/** How wide a picture is shown: [most], or ([whole]) as wide as it is seen whole, a longer one [long] and scrolled. */
internal data class PictureFit(val most: Float, val whole: Boolean, val long: Float) {
    fun width(ratio: Float, room: Float): Float = if (whole) fitted(most, room, ratio, long) else most
}

/**
 * [placeImage]'s answer. The pictures stand side by side in one place, round [middle], from [pictureTop] and
 * [pictureHeight] high: what the tallest ([ratio]) needs, so nothing moves as one goes on to the next; each has its
 * [frame] in the middle of it.
 */
internal data class ImagePlan(
    val middle: Float,
    val pictureTop: Float,
    val pictureHeight: Float,
    val fit: PictureFit,
    val ratio: Float,
    val toolsLeft: Float,
    val toolsTop: Float,
    val toolsWidth: Float,
    val toolsHeight: Float,
    val columnLeft: Float,
    val columnWidth: Float,
    /** The texts and links stand at the head of the list's column. */
    val copiedTop: Float,
    val copiedHeight: Float,
    val rowsTop: Float,
    val rowsHeight: Float,
    val barTop: Float,
    /** From one picture to the next. */
    val step: Float,
    /** The dots' middle; they stand under the pictures. */
    val dotsY: Float,
    /** Null where a picture never gets more room; else whether it has it all now. */
    val big: Boolean? = null,
    /** The list has made room for the pictures: a song sent to it goes into the bar's key. */
    val folds: Boolean = false,
) {
    fun frame(ratio: Float): PictureFrame {
        val r = sane(ratio)
        val width = fit.width(r, pictureHeight)
        return PictureFrame(width, min(width * r, pictureHeight), width * r)
    }

    /** A tap on the picture gives it all the room, or takes it back. */
    fun grows(ratio: Float): Boolean = big != null && (big || frame(ratio).cropped)

    private val lead: PictureFrame get() = frame(ratio)

    /** The tallest picture's. */
    val pictureWidth: Float get() = lead.width
    val pictureLeft: Float get() = middle - lead.width / 2
    val imageHeight: Float get() = lead.imageHeight
    val grows: Boolean get() = grows(ratio)
}

private fun sane(ratio: Float): Float = if (ratio.isFinite() && ratio > 0f) ratio else 1f

/** The page's side margin. */
internal fun ImageSpace.edge(): Float = if (wide) 24f else 16f

/**
 * What the page has to show: [rows] of [rowHeight] with [extra] (the prints) under them, its keys [tools] high (0: none),
 * the texts and links over it [copied] high (0: none), and whether there is a [bar]. [big]: the picture has all the room the list would take; [words]: so it has while its words
 * are chosen, and it is whole. [dots]: there are several pictures.
 */
internal data class ImageWants(
    val rows: Int,
    val rowHeight: Float,
    val extra: Float = 0f,
    val tools: Float = 56f,
    val bar: Boolean = true,
    val big: Boolean = false,
    val words: Boolean = false,
    val dots: Boolean = false,
    val copied: Float = 0f,
) {
    val overList: Float get() = if (copied > 0f) copied + CopiedAir else 0f
    val list: Float get() = rows * rowHeight + extra
    val air: Float get() = if (dots) DotsAir else ToolsAir
    val underPicture: Float get() = if (tools > 0f) air + tools else if (dots) DotsAir else 0f
    val pictureLeast: Float get() = if (rowHeight > LargeRow) PictureLeastLarge else PictureLeast
}

/** [ratios]: the pictures' heights over their widths. */
internal fun placeImage(space: ImageSpace, ratios: List<Float>, wants: ImageWants): ImagePlan {
    val each = ratios.map(::sane).ifEmpty { listOf(1f) }
    return when {
        space.sideBySide -> beside(space, each, wants)
        space.hinge != null -> folded(space, each, wants, space.hinge)
        else -> under(space, each, wants)
    }
}

internal fun placeImage(space: ImageSpace, ratio: Float, wants: ImageWants): ImagePlan = placeImage(space, listOf(ratio), wants)

private fun ImageWants.fit(most: Float, whole: Boolean = true) = PictureFit(most, whole || words, if (words) LongWidth else NarrowLeast)

/** The widest of the pictures in [room]. */
private fun PictureFit.widest(ratios: List<Float>, room: Float): Float = ratios.maxOf { width(it, room) }

private fun ImageSpace.barTop(): Float = height - bottom - ImageBarHeight - BarFoot

/** Where the list has to end. */
private fun ImageSpace.foot(bar: Boolean): Float = if (bar) barTop() - Air else height - bottom - BarFoot

private fun under(space: ImageSpace, ratios: List<Float>, wants: ImageWants): ImagePlan {
    val edge = space.edge()
    val top = space.top + Head
    val copied = if (wants.copied > 0f) Air + wants.copied - if (wants.list > 0f && !wants.big && !wants.words) Air - CopiedAir else 0f else 0f
    val most = max(0f, space.foot(wants.bar) - top - wants.underPicture - copied)
    val inner = space.width - space.left - space.right - 2 * edge
    val width = min(PortraitMost, inner)
    val tallest = ratios.max()
    val listMost = most - Air - min(width * tallest, wants.pictureLeast)
    val listHeight = if (wants.big || wants.words) 0f else fit(wants, listMost).coerceAtMost(most)
    val room = max(0f, most - if (listHeight > 0f) listHeight + Air else 0f)
    val fit = wants.fit(width, whole = space.wide)
    // While words are chosen the keys stay right over 完成, whatever picture is above them.
    val height = if (wants.words) room else min(fit.width(tallest, room) * tallest, room)
    val middle = space.left + edge + inner / 2
    // With 完成 alone under them the keys are as wide as it.
    val tools = if (space.wide && !wants.words) max(fit.widest(ratios, height), ToolsLeast).coerceAtMost(width) else width
    return ImagePlan(
        middle = middle,
        pictureTop = top,
        pictureHeight = height,
        fit = fit,
        ratio = tallest,
        toolsLeft = middle - tools / 2,
        toolsTop = top + height + wants.air,
        toolsWidth = tools,
        toolsHeight = wants.tools,
        columnLeft = middle - width / 2,
        columnWidth = width,
        copiedTop = top + height + wants.underPicture + Air,
        copiedHeight = wants.copied,
        // Folded away, it goes down into the bar.
        rowsTop = if (wants.words) space.barTop() - Air else top + height + wants.underPicture + Air + wants.overList,
        rowsHeight = listHeight,
        barTop = space.barTop(),
        step = tools + edge,
        dotsY = top + height + DotsAir / 2,
        big = wants.big,
        folds = wants.words,
    )
}

/** Side by side: the picture over its keys, which stand on the bar's line; the list and the bar have the column beside them. */
private fun beside(space: ImageSpace, ratios: List<Float>, wants: ImageWants): ImagePlan {
    // On a low window the round buttons stand beside the picture and the column, not over them.
    val edge = space.edge() + if (space.low) Head else 0f
    val top = space.top + if (space.low) BarFoot else Head
    val tall = max(0f, space.height - space.bottom - BarFoot - top - wants.underPicture)
    val inner = space.width - space.left - space.right - 2 * edge
    val fit = wants.fit(max(NarrowLeast, inner - ColumnGap - ColumnMost + 80f).coerceAtMost(inner * .6f))
    val tallest = ratios.max()
    if (wants.words) {
        val alone = wants.fit(inner)
        // The list stays only if the pictures are no smaller for it.
        if (ratios.any { fit.width(it, tall) < alone.width(it, tall) - 1f }) return overLine(space, edge, top, inner, alone, ratios, wants)
    }
    val height = min(fit.width(tallest, tall) * tallest, tall)
    val tools = max(fit.widest(ratios, height), min(ToolsLeast, inner * .5f))
    val column = min(ColumnMost, inner - ColumnGap - tools)
    val left = space.left + edge + (inner - tools - ColumnGap - column) / 2
    val rowsTop = top + wants.overList
    val most = max(0f, space.foot(wants.bar) - rowsTop)
    return ImagePlan(
        middle = left + tools / 2,
        pictureTop = top,
        pictureHeight = height,
        fit = fit,
        ratio = tallest,
        toolsLeft = left,
        toolsTop = top + height + wants.air,
        toolsWidth = tools,
        toolsHeight = wants.tools,
        columnLeft = left + tools + ColumnGap,
        columnWidth = column,
        copiedTop = top,
        copiedHeight = wants.copied,
        rowsTop = rowsTop,
        rowsHeight = fit(wants, most).coerceAtMost(most),
        barTop = space.barTop(),
        step = tools + ColumnGap,
        dotsY = top + height + DotsAir / 2,
    )
}

/** The pictures alone, words being chosen, on a window wider than it is tall: under them one line, the keys and 完成. */
private fun overLine(space: ImageSpace, edge: Float, top: Float, inner: Float, fit: PictureFit, ratios: List<Float>, wants: ImageWants): ImagePlan {
    val bar = space.barTop()
    val foot = minOf(bar, bar + ImageBarHeight - wants.tools)
    val height = max(0f, foot - wants.air - top)
    val line = max(min(fit.widest(ratios, height), LineMost), ToolsLeast + Air + DoneWidth).coerceAtMost(inner)
    val done = min(DoneWidth, line * .4f)
    val middle = space.left + edge + inner / 2
    val tools = line - Air - done
    return ImagePlan(
        middle = middle,
        pictureTop = top,
        pictureHeight = height,
        fit = fit,
        ratio = ratios.max(),
        toolsLeft = middle - line / 2,
        toolsTop = min(bar + (ImageBarHeight - wants.tools) / 2, bar + ImageBarHeight - wants.tools),
        toolsWidth = tools,
        toolsHeight = wants.tools,
        columnLeft = middle + line / 2 - done,
        columnWidth = done,
        copiedTop = top,
        copiedHeight = 0f,
        rowsTop = bar - Air,
        rowsHeight = 0f,
        barTop = bar,
        step = max(line, fit.widest(ratios, height)) + ColumnGap,
        dotsY = top + height + DotsAir / 2,
        folds = true,
    )
}

/** Half folded, standing on its lower half: the picture on the upper one, what is touched on the lower. */
private fun folded(space: ImageSpace, ratios: List<Float>, wants: ImageWants, hinge: ClosedFloatingPointRange<Float>): ImagePlan {
    val edge = space.edge()
    val top = space.top + Head
    val inner = space.width - space.left - space.right - 2 * edge
    val width = min(PortraitMost, inner)
    val room = max(0f, hinge.start - Air - top)
    val fit = wants.fit(width)
    val tallest = ratios.max()
    val toolsTop = hinge.endInclusive + Air
    val copiedTop = toolsTop + if (wants.tools > 0f) wants.tools + Air else 0f
    val rowsTop = copiedTop + wants.overList
    val most = max(0f, space.foot(wants.bar) - rowsTop)
    val middle = space.left + edge + inner / 2
    val height = min(fit.width(tallest, room) * tallest, room)
    return ImagePlan(
        middle = middle,
        pictureTop = top,
        pictureHeight = height,
        fit = fit,
        ratio = tallest,
        toolsLeft = middle - width / 2,
        toolsTop = toolsTop,
        toolsWidth = width,
        toolsHeight = wants.tools,
        columnLeft = middle - width / 2,
        columnWidth = width,
        copiedTop = copiedTop,
        copiedHeight = wants.copied,
        rowsTop = rowsTop,
        rowsHeight = fit(wants, most).coerceAtMost(most),
        barTop = space.barTop(),
        step = width + edge,
        dotsY = top + height + Air / 2,
    )
}

/** How wide a picture is seen whole in [room], up to [most]; a long one stays readable and scrolls. */
private fun fitted(most: Float, room: Float, ratio: Float, long: Float): Float {
    val whole = min(most, room / ratio)
    // A hair's breadth less is rounding.
    return if (whole >= min(most, NarrowLeast) - .5f) whole else min(most, long)
}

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

/** How far a picture (≤ 0) is moved up in its window so that the lines at [ys] (their middles, dp) are seen; null: [now], within bounds. [zoom]: it is shown that much larger. */
internal fun panFor(frame: PictureFrame, ys: List<Float>?, now: Float, zoom: Float = 1f): Float {
    val least = min(0f, frame.height - frame.imageHeight * zoom)
    if (ys.isNullOrEmpty() || zoom != 1f) return now.coerceIn(least, 0f)
    val from = ys.min() - LineAir
    val to = ys.max() + LineAir
    val at = if (to - from > frame.height) -from else frame.height / 2 - (from + to) / 2
    return at.coerceIn(least, 0f)
}

private const val LineAir = 34f
