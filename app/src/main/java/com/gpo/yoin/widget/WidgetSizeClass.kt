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

/** The 4×2 layout's representative size (the Inbox picker preview's wide one). */
internal object WidgetSizes {
    val Wide = DpSize(320.dp, 176.dp)
}

/**
 * The sizes the picker's generated previews (Android 15+) are composed at. The picker lays a preview into the frame
 * of the widget's default span on that launcher and, from a Responsive set, shows the largest size that fits
 * (RemoteViews' best fit); the layouts are drawn for their exact size (SizeMode.Exact), so a size well short of the
 * frame left them small in a corner of it (YOI-135). Each set is a close grid around its default span's frame on
 * phones and tablets (a Pixel's 4×1 is about 400 × 100dp, its 2×2 about 200 × 220dp), within RemoteViews' limit of
 * 16 sizes; what a frame is short of the size it gets is split around the layout.
 */
internal object WidgetPreviewSizes {
    /** Continue playing's 4×1: the strip, from a narrow phone's row to a tablet's. */
    val Strip: Set<DpSize> = grid(widths = listOf(310f, 390f, 490f, 660f), heights = listOf(76f, 92f, 108f, 124f))

    /**
     * Memories' 2×2: the square (its layout follows the shorter side) in steps of about 7%, then the 4×2 and 4×4
     * layouts a tablet's wider or taller 2×2 cell gets.
     */
    val Square: Set<DpSize> =
        listOf(140f, 152f, 164f, 176f, 190f, 204f, 218f, 234f, 250f).map { DpSize(it.dp, it.dp) }.toSet() +
            listOf(270f to 170f, 300f to 200f, 340f to 230f, 380f to 250f, 270f to 280f, 310f to 320f, 360f to 360f)
                .map { (w, h) -> DpSize(w.dp, h.dp) }

    private fun grid(widths: List<Float>, heights: List<Float>): Set<DpSize> =
        heights.flatMap { h -> widths.map { w -> DpSize(w.dp, h.dp) } }.toSet()
}
