package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.nowplaying.focusink.lerpRect
import com.gpo.yoin.ui.theme.YoinMotion
import kotlin.math.abs

/** Two-column Focus without lyrics (window dp): the [cover] (x y w h) and the text column beside it. */
internal class FocusSoloLayout(val cover: FloatArray, val columnX: Float, val columnWidth: Float)

/**
 * Where a two-column Focus without lyrics stands (51): the cover as high as the window, flush against its side edge
 * — the right one, or the left one ([coverLeft]) where the camera cutout is on the right — and everything set in type
 * in one column on the other side, [textLeft] or [textRight] in from the window's edge. A window too narrow for both
 * keeps the column's [columnMin] and gives the cover less than its height: still in the corner, its foot in the ink.
 */
internal fun focusSoloLayout(
    width: Float,
    height: Float,
    textLeft: Float,
    textRight: Float,
    columnMin: Float,
    coverLeft: Boolean,
): FocusSoloLayout {
    val inset = if (coverLeft) textRight else textLeft
    val room = width - inset - FocusSoloGap
    val side = minOf(height, room - columnMin).coerceAtLeast(0f)
    val column = (room - side * (1f + FocusSoloDissolve)).coerceIn(columnMin, FocusSoloColumnMax)
    return FocusSoloLayout(
        cover = floatArrayOf(if (coverLeft) 0f else width - side, 0f, side, side),
        columnX = if (coverLeft) width - inset - column else inset,
        columnWidth = column,
    )
}

/**
 * Between the column and the cover's dissolving side (dp); how far that side's ink runs on past it (a share of the
 * cover: a column with room to spare ends before it); and the widest the column gets.
 */
private const val FocusSoloGap = 24f
private const val FocusSoloDissolve = 0.13f
private const val FocusSoloColumnMax = 440f

/** The least the column keeps (dp): the keys and the wave with its times beside it. */
internal const val FocusSoloColumnMin = 300f
internal const val FocusSoloDenseColumnMin = 272f

/** The cover goes left only where the cutout is on the right side alone (px of this window's own insets). */
internal fun focusSoloCoverLeft(cutoutLeft: Int, cutoutRight: Int): Boolean = cutoutRight > 0 && cutoutLeft == 0

/** [FocusSoloLayout] as it stands now, [side] on the way from cover right (0) to cover left (1). */
internal class FocusSolo(private val right: FocusSoloLayout, private val left: FocusSoloLayout, val side: Float) {
    val cover: FloatArray = lerpRect(right.cover, left.cover, side)
    private val column = if (side < 0.5f) right else left
    val columnX: Dp = column.columnX.dp
    val columnWidth: Dp = column.columnWidth.dp

    /**
     * How far the title and what stands with it are in the column, [solo] into this layout: they slide where the
     * column is on their own side. To the other side they don't cross the cover: gone ([shown]) by half way, they
     * come up in place.
     */
    fun moved(solo: Float): Float = if (side < 0.5f) solo else if (solo < 0.5f) 0f else 1f

    /** How much of the column shows on its way in, or as the window turns over. */
    fun shown(solo: Float): Float =
        (if (side < 0.5f) 1f else abs(2f * solo - 1f)) * (1f - (1f - abs(2f * side - 1f)) * solo)
}

/** The layout for this window; it turns over (a rotation by 180°) on the stage's spring. */
@Composable
internal fun rememberFocusSolo(width: Dp, height: Dp, textLeft: Dp, textRight: Dp, columnMin: Float): FocusSolo {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val cutout = WindowInsets.displayCutout
    val coverLeft = focusSoloCoverLeft(cutout.getLeft(density, direction), cutout.getRight(density, direction))
    val side by animateFloatAsState(if (coverLeft) 1f else 0f, YoinMotion.stageSettleSpring(), label = "focusSoloSide")
    fun at(left: Boolean) = focusSoloLayout(width.value, height.value, textLeft.value, textRight.value, columnMin, left)
    return FocusSolo(right = at(false), left = at(true), side = side.coerceIn(0f, 1f))
}
