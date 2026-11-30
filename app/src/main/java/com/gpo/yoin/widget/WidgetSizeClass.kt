package com.gpo.yoin.widget

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp

/**
 * The layouts both widgets have, picked from the real size the launcher gives (SizeMode.Exact), so a size between
 * two cells gets the nearer layout instead of a stretched one. Cells differ per launcher; the thresholds sit between
 * the common cell sizes (a cell is about 57–110dp wide and 50–110dp tall).
 */
internal enum class WidgetSizeClass {
    /** 2×1 and narrower strips: the cover and the one action. */
    StripCompact,

    /** 3×1 and wider one-row strips: cover, words, actions. */
    Strip,

    /** 2×2 (and 2×3 / 3×3 that stay narrow). */
    Square,

    /** 4×2 / 5×2: wide but short. */
    Wide,

    /** 4×3 and up: wide and tall (the 4×4). */
    Large,
}

internal const val WIDGET_STRIP_MAX_HEIGHT_DP = 130f
internal const val WIDGET_STRIP_TEXT_MIN_WIDTH_DP = 220f
internal const val WIDGET_SQUARE_MAX_WIDTH_DP = 260f
internal const val WIDGET_LARGE_MIN_HEIGHT_DP = 270f

internal fun widgetSizeClass(size: DpSize): WidgetSizeClass {
    val w = size.width.value
    val h = size.height.value
    return when {
        h < WIDGET_STRIP_MAX_HEIGHT_DP ->
            if (w < WIDGET_STRIP_TEXT_MIN_WIDTH_DP) WidgetSizeClass.StripCompact else WidgetSizeClass.Strip
        w < WIDGET_SQUARE_MAX_WIDTH_DP -> WidgetSizeClass.Square
        h < WIDGET_LARGE_MIN_HEIGHT_DP -> WidgetSizeClass.Wide
        else -> WidgetSizeClass.Large
    }
}

/**
 * One representative size per layout: the picker previews (Android 15+ generated previews) are composed at these,
 * and the review renders use them too, so the picker shows what the home screen will.
 */
internal object WidgetSizes {
    val StripCompact = DpSize(130.dp, 72.dp)
    val Strip = DpSize(320.dp, 84.dp)
    val Square = DpSize(176.dp, 176.dp)
    val Wide = DpSize(320.dp, 176.dp)
    val Large = DpSize(320.dp, 360.dp)

    val all: List<DpSize> = listOf(StripCompact, Strip, Square, Wide, Large)
}
