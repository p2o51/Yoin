package com.gpo.yoin.shared.nowplaying

/**
 * Now Playing and Focus: side by side (the cover's column beside the lyrics) or stacked in one column
 * (layout v4, team 12-01). Now Playing reads its own container — the whole window when it fills it, the
 * 360–420 side panel is always stacked — and Focus always reads the whole window. Lengths are dp.
 */
object NowPlayingStage {

    /** Under this height a window is a phone on its side. */
    const val SHORT_HEIGHT = 480f

    /** A short window this wide goes side by side (the dense two columns). */
    const val SHORT_SIDE_MIN_WIDTH = 560f

    /** A taller window goes side by side from this width… */
    const val SIDE_MIN_WIDTH = 680f

    /** …once its width is at least this share of its height: every foldable inner screen, both ways up. */
    const val NEAR_SQUARE = 0.85f

    /** From this width the background stays full-bleed and the two columns keep [WIDE_MAX_CONTENT], centred. */
    const val WIDE_MIN_WIDTH = 1104f
    const val WIDE_MAX_CONTENT = 1320f

    /** The enlarged single column's two side margins together: [ENLARGED_MARGINS_MIN] at 600 … */
    const val ENLARGED_MARGINS_MIN = 80f

    /** … growing half as fast as the width to [ENLARGED_MARGINS_MAX] at 760. */
    const val ENLARGED_MARGINS_MAX = 160f
    private const val ENLARGED_FROM = 600f

    fun sideBySide(width: Float, height: Float): Boolean =
        (height < SHORT_HEIGHT && width >= SHORT_SIDE_MIN_WIDTH) ||
            (width >= SIDE_MIN_WIDTH && width / height >= NEAR_SQUARE)

    fun isWide(width: Float): Boolean = width >= WIDE_MIN_WIDTH

    fun enlargedMargins(width: Float): Float =
        (ENLARGED_MARGINS_MIN + (width - ENLARGED_FROM) / 2f).coerceIn(ENLARGED_MARGINS_MIN, ENLARGED_MARGINS_MAX)
}
