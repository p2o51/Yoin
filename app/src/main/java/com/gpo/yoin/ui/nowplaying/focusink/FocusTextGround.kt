package com.gpo.yoin.ui.nowplaying.focusink

import kotlin.math.max

/**
 * The type the app sets over the ink (the title, the artist, the About facts; dp), how much of its ground shows, and
 * its faintest [ink]. The shader's textGround brings the paper's ink up under it where a cover's foot is too dark.
 */
class FocusTextGround(val left: Float, val top: Float, val right: Float, val bottom: Float, val shown: Float, val ink: Rgb)

internal fun FocusTextGround?.signature(): Int =
    if (this == null) 0 else (((left.toBits() * 31 + top.toBits()) * 31 + right.toBits()) * 31 + bottom.toBits()) * 31 + shown.toBits()

/**
 * The ground for a title's block at [left], [top], [bottom] (dp, stage-local) whose type is [width] wide, with the
 * About facts ([about]: their top and width, showing by [aboutShown]) over it. It runs on past the window's foot and
 * the side it stands at, so no end of it shows there.
 */
internal fun focusTextGround(
    left: Float,
    top: Float,
    bottom: Float,
    width: Float,
    about: Pair<Float, Float>?,
    aboutShown: Float,
    windowWidth: Float,
    shown: Float,
    ink: Rgb,
): FocusTextGround? {
    if (!(left + top + bottom + width).isFinite() || width <= 0f) return null
    val k = if (about == null) 0f else aboutShown.coerceIn(0f, 1f)
    val first = if (about == null) top else top + (minOf(about.first, top) - top) * k
    val wide = if (about == null) width else max(width, width + (about.second - width) * k)
    val right = left + wide
    val near = left <= windowWidth - right
    return FocusTextGround(
        left = if (near) -FocusTextGroundOff else left,
        top = first,
        right = if (near) right else windowWidth + FocusTextGroundOff,
        bottom = bottom + FocusTextGroundOff,
        shown = shown,
        ink = ink,
    )
}

/** [focusTextGround] from what the layout last reported. [dp] takes a root px and its origin to stage dp. */
internal fun FocusInkHost.textGround(ink: Rgb, windowWidth: Float, dp: (Float, Float) -> Float, originX: Float, originY: Float, density: Float): FocusTextGround? {
    val facts = aboutInk?.let { set -> aboutBlock?.let { it[3] - set[1] to set[0] } }
    return focusTextGround(
        left = dp(titleLeft, originX),
        top = dp(titleTop, originY),
        bottom = dp(titleBottom, originY),
        width = titleInkWidth / density,
        about = facts,
        aboutShown = aboutInkShown,
        windowWidth = windowWidth,
        shown = columnShown,
        ink = ink,
    )
}

private const val FocusTextGroundOff = 1000f
