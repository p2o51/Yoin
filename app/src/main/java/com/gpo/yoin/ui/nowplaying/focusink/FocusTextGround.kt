package com.gpo.yoin.ui.nowplaying.focusink

import kotlin.math.max

/**
 * The type the app sets over the ink (the title, the artist, the About facts; dp), how much of its ground shows, and
 * its faintest [ink]; [aside] is the fact set up the side of a cover (left, top, right, bottom), showing by [asideShown]. The shader's textGround brings the paper's ink
 * up under it where the ground is too dark for dark type, or too bright for light type.
 */
class FocusTextGround(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val shown: Float,
    val ink: Rgb,
    val aside: FloatArray? = null,
    val asideShown: Float = 0f,
    val thinning: Float = FocusTextGroundUnder,
)

internal fun FocusTextGround?.signature(): Int =
    if (this == null) 0 else (((left.toBits() * 31 + top.toBits()) * 31 + right.toBits()) * 31 + bottom.toBits()) * 31 +
        shown.toBits() + ((aside.contentHashCode() * 31 + asideShown.toBits()) * 31 + thinning.toBits()) * 31

/**
 * The ground for a title's block at [left], [top], [bottom] (dp, stage-local) whose type is [width] wide, with the
 * About facts ([about]: their top and width, showing by [aboutShown]) or, with the controls, the song's times
 * ([times], by [timesShown]) over it. By [beside] (0..1) the cover stands next to it, not over it: the ground then
 * ends short of the picture. It runs on past the window's foot and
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
    aside: FloatArray? = null,
    asideShown: Float = 0f,
    times: Pair<Float, Float>? = null,
    timesShown: Float = 0f,
    beside: Float = 0f,
): FocusTextGround? {
    if (!(left + top + bottom + width).isFinite() || width <= 0f) return null
    val k = if (about == null) 0f else aboutShown.coerceIn(0f, 1f)
    val t = if (times == null) 0f else timesShown.coerceIn(0f, 1f)
    fun up(edge: Float?, by: Float) = if (edge == null) top else top + (minOf(edge, top) - top) * by
    fun out(length: Float?, by: Float) = if (length == null) width else max(width, width + (length - width) * by)
    val first = minOf(up(about?.first, k), up(times?.first, t))
    val wide = max(out(about?.second, k), out(times?.second, t))
    val right = left + wide
    val near = left <= windowWidth - right
    return FocusTextGround(
        left = if (near) -FocusTextGroundOff else left,
        top = first,
        right = if (near) right else windowWidth + FocusTextGroundOff,
        bottom = bottom + FocusTextGroundOff,
        shown = shown,
        ink = ink,
        aside = aside,
        asideShown = if (aside == null) 0f else asideShown,
        thinning = FocusTextGroundUnder + (FocusTextGroundBeside - FocusTextGroundUnder) * beside.coerceIn(0f, 1f),
    )
}

/** [focusTextGround] from what the layout last reported. [dp] takes a root px and its origin to stage dp; [turned]: how far the type is this song's. */
internal fun FocusInkHost.textGround(ink: Rgb, windowWidth: Float, dp: (Float, Float) -> Float, originX: Float, originY: Float, density: Float, turned: Float = 1f): FocusTextGround? {
    val facts = aboutInk?.let { set -> aboutBlock?.let { it[3] - set[1] to set[0] } }
    return focusTextGround(
        left = dp(titleLeft, originX),
        top = dp(titleTop, originY),
        bottom = dp(titleBottom, originY),
        width = titleInkWidth / density,
        about = facts,
        aboutShown = aboutInkShown,
        windowWidth = windowWidth,
        shown = columnShown * turned,
        ink = ink,
        aside = spine?.let { focusSpineInk(it, spineInkLength) },
        asideShown = spineInkShown * turned,
        // (its letters stand in the row's lower half, beside the bar or under it)
        times = timesRect?.let { dp(it.center.y, originY) to dp(it.right, originX) - dp(titleLeft, originX) },
        timesShown = controlsShown,
        beside = if (soloCover == null) 0f else 1f - lyricsLaid,
    )
}

/** Where a fact [length] long stands in the strip [spine] (x y w h): up its middle from its foot, inside its end fades. */
internal fun focusSpineInk(spine: FloatArray, length: Float): FloatArray {
    val mid = spine[0] + spine[2] / 2f
    val foot = spine[1] + spine[3] - FocusSpineEnd
    return floatArrayOf(mid - FocusSpineHalfLine, maxOf(foot - length, spine[1] + FocusSpineEnd), mid + FocusSpineHalfLine, foot)
}

private const val FocusSpineEnd = 20f
private const val FocusSpineHalfLine = 9f

private const val FocusTextGroundOff = 1000f
private const val FocusTextGroundUnder = 0.34f
private const val FocusTextGroundBeside = 1.5f
