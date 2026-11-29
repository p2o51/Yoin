package com.gpo.yoin.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath

/** A rect in a design's own units, or in dp once placed. */
internal data class WidgetRect(val x: Float, val y: Float, val w: Float, val h: Float) {
    val right: Float get() = x + w
    val bottom: Float get() = y + h

    fun scaled(scale: Float, dx: Float = 0f, dy: Float = 0f) = WidgetRect(x * scale + dx, y * scale + dy, w * scale, h * scale)

    fun intersects(other: WidgetRect): Boolean = x < other.right && other.x < right && y < other.bottom && other.y < bottom
}

/**
 * The small Continue playing sizes, as the owner drew them (2026-11-29, widgets-51 3.png / 4.png / 5.png): a Bun
 * backing (MaterialShapes.Bun, stretched to its box), the cover overlapping it, and a pill play key (tertiary
 * container) a little over half the backing's height. Each design is kept in its mock's own units and fitted
 * whole into the widget, inside the launcher's corner clip ([widgetCornerClearance]).
 */
internal data class ContinuePlayingSmallLayout(
    val backing: WidgetRect,
    val cover: WidgetRect,
    val pill: WidgetRect,
    /** 1×4 only: where the words go (from the cover's right to the pill's left, above the pill). */
    val text: WidgetRect? = null,
) {
    companion object {
        // 1×2 (3.png): 932 × 505 units.
        private const val ONE_BY_TWO_W = 932f
        private const val ONE_BY_TWO_H = 505f
        private val OneByTwoBacking = WidgetRect(0f, 130f, 920f, 375f)
        private val OneByTwoCover = WidgetRect(85f, 0f, 412f, 412f)
        private val OneByTwoPill = WidgetRect(570f, 128f, 362f, 189f)

        // 2×2 (4.png): 633 × 524 units.
        private const val SQUARE_W = 633f
        private const val SQUARE_H = 524f
        private val SquareBacking = WidgetRect(0f, 107f, 398f, 417f)
        private val SquareCover = WidgetRect(98f, 0f, 455f, 455f)
        private val SquarePill = WidgetRect(421f, 74f, 212f, 124f)

        // 1×4 (5.png): 480 units tall, as wide as the widget; the backing stops short of the pill's overhang.
        private const val STRIP_H = 480f
        private val StripCover = WidgetRect(100f, 0f, 407f, 407f)
        private const val STRIP_BACKING_TOP = 108f
        private const val STRIP_PILL_W = 357f
        private const val STRIP_PILL_H = 191f
        private const val STRIP_PILL_OVERHANG = 65f
        private const val STRIP_TEXT_GAP = 36f
        private const val STRIP_TEXT_TOP = 150f

        /** The 1×2 in [width] × [height] dp, [inset] dp in from every edge. */
        fun oneByTwo(width: Float, height: Float, inset: Float): ContinuePlayingSmallLayout =
            fitted(width, height, inset, ONE_BY_TWO_W, ONE_BY_TWO_H, OneByTwoBacking, OneByTwoCover, OneByTwoPill)

        /** The 2×2. */
        fun square(width: Float, height: Float, inset: Float): ContinuePlayingSmallLayout =
            fitted(width, height, inset, SQUARE_W, SQUARE_H, SquareBacking, SquareCover, SquarePill)

        /** The 1×4: scaled by height, the backing and the words taking the width. */
        fun strip(width: Float, height: Float, inset: Float): ContinuePlayingSmallLayout {
            val s = (height - 2 * inset) / STRIP_H
            val boxW = (width - 2 * inset) / s
            val cover = StripCover
            val pill = WidgetRect(boxW - STRIP_PILL_W, STRIP_H - STRIP_PILL_H, STRIP_PILL_W, STRIP_PILL_H)
            val backing = WidgetRect(0f, STRIP_BACKING_TOP, boxW - STRIP_PILL_OVERHANG, STRIP_H - STRIP_BACKING_TOP)
            val textX = cover.right + STRIP_TEXT_GAP
            val text = WidgetRect(textX, STRIP_TEXT_TOP, (pill.x - STRIP_TEXT_GAP / 2) - textX, pill.y - STRIP_TEXT_TOP)
            return ContinuePlayingSmallLayout(
                backing = backing.scaled(s, inset, inset),
                cover = cover.scaled(s, inset, inset),
                pill = pill.scaled(s, inset, inset),
                text = text.scaled(s, inset, inset),
            )
        }

        private fun fitted(
            width: Float,
            height: Float,
            inset: Float,
            boxW: Float,
            boxH: Float,
            backing: WidgetRect,
            cover: WidgetRect,
            pill: WidgetRect,
        ): ContinuePlayingSmallLayout {
            val availW = width - 2 * inset
            val availH = height - 2 * inset
            val s = minOf(availW / boxW, availH / boxH)
            val dx = inset + (availW - boxW * s) / 2f
            val dy = inset + (availH - boxH * s) / 2f
            return ContinuePlayingSmallLayout(backing.scaled(s, dx, dy), cover.scaled(s, dx, dy), pill.scaled(s, dx, dy))
        }
    }
}

/** A white mask of [shape] stretched to fill [widthPx] × [heightPx] (the Bun backing is drawn wider than tall). */
internal fun stretchedShapeMask(shape: RoundedPolygon, widthPx: Int, heightPx: Int): Bitmap {
    val bounds = shape.calculateBounds()
    val matrix = Matrix().apply {
        setTranslate(-bounds[0], -bounds[1])
        postScale(widthPx / (bounds[2] - bounds[0]), heightPx / (bounds[3] - bounds[1]))
    }
    val path = shape.toPath().apply { transform(matrix) }
    val out = createBitmap(widthPx.coerceAtLeast(1), heightPx.coerceAtLeast(1), Bitmap.Config.ALPHA_8)
    Canvas(out).drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
    return out
}

/**
 * A white mask of [shape] widened to [widthPx] × [heightPx] the way the owner's Bun is drawn wide (3.png, 5.png):
 * the shape at its own proportions for that height, its left and right halves kept whole at the two ends and its
 * full-height middle column carried across, so the lobes stay round instead of being squashed into ellipses.
 * Narrower than the shape's own proportions, it is stretched ([stretchedShapeMask]).
 */
internal fun extendedShapeMask(shape: RoundedPolygon, widthPx: Int, heightPx: Int): Bitmap {
    val bounds = shape.calculateBounds()
    val bw = bounds[2] - bounds[0]
    val bh = bounds[3] - bounds[1]
    val scale = heightPx / bh
    val natural = bw * scale
    if (widthPx <= natural) return stretchedShapeMask(shape, widthPx, heightPx)
    val path = shape.toPath().apply {
        transform(Matrix().apply { setTranslate(-bounds[0], -bounds[1]); postScale(scale, scale) })
    }
    val out = createBitmap(widthPx, heightPx.coerceAtLeast(1), Bitmap.Config.ALPHA_8)
    val canvas = Canvas(out)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    val half = natural / 2f
    canvas.withClip(0f, 0f, half, heightPx.toFloat()) { drawPath(path, paint) }
    canvas.withClip(widthPx - half, 0f, widthPx.toFloat(), heightPx.toFloat()) {
        translate(widthPx - natural, 0f)
        drawPath(path, paint)
    }
    // The middle column: the shape's own extent through its centre line, carried across (1px overlap each side).
    val probe = android.graphics.RectF()
    val column = android.graphics.Path().apply { addRect(half - 1f, 0f, half + 1f, heightPx.toFloat(), android.graphics.Path.Direction.CW) }
    android.graphics.Path(path).apply { op(column, android.graphics.Path.Op.INTERSECT) }.computeBounds(probe, true)
    canvas.drawRect(half - 1f, probe.top, widthPx - half + 1f, probe.bottom, Paint().apply { color = Color.WHITE })
    return out
}
