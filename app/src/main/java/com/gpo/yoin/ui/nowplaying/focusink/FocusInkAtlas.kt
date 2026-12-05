package com.gpo.yoin.ui.nowplaying.focusink

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import com.gpo.yoin.R
import kotlin.math.ceil
import kotlin.math.max

/**
 * The glyphs the composite pass reads, rebuilt (off the main thread) whenever the lines on screen
 * move past what it holds — every lyric line change, not every frame. Two opaque bitmaps with
 * three masks each: R the glyphs, G blurred by 1.6 dp, B blurred by 5 dp (the prototype's atlas +
 * blurS + blurL, packed so one read gives all three). [regular] has every line on screen at the
 * rest size, [bold] the current line's neighbours at the current size. Each slot is the line's
 * block padded by [FocusInkParams.Pad] on every side, at the display's density (1:1 at rest).
 */
class FocusInkAtlas(
    val regular: Bitmap,
    val bold: Bitmap?,
    private val regularSlots: Map<Int, Rect>,
    private val boldSlots: Map<Int, Rect>,
    val regularRange: IntRange,
    val boldRange: IntRange,
) {
    fun slot(index: Int): FocusAtlasSlot? {
        val r = regularSlots[index] ?: return null
        return FocusAtlasSlot(r.toUv(), boldSlots[index]?.toUv())
    }

    /** The same slots over other bitmaps (the hardware copies). */
    fun withBitmaps(regular: Bitmap, bold: Bitmap?): FocusInkAtlas =
        FocusInkAtlas(regular, bold, regularSlots, boldSlots, regularRange, boldRange)

    fun holds(regular: IntRange, bold: IntRange): Boolean =
        (regular.isEmpty() || regular.first >= regularRange.first && regular.last <= regularRange.last) &&
            (bold.isEmpty() || bold.first >= boldRange.first && bold.last <= boldRange.last)

    private fun Rect.toUv() = floatArrayOf(left.toFloat(), top.toFloat(), width().toFloat(), height().toFloat())
}

/** Builds [FocusInkAtlas]es for one song's lines; text measured and drawn with Google Sans Flex. */
class FocusInkAtlasBuilder(context: Context, private val density: Float, private val activeSizeDp: Float) {
    private val base: Typeface = runCatching {
        ResourcesCompat.getFont(context, R.font.google_sans_flex_variable)
    }.getOrNull() ?: Typeface.DEFAULT

    private fun paint(weight: Int, sizePx: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) Typeface.create(base, weight, false) else base
        fontVariationSettings = "'wght' $weight"
        textSize = sizePx
        isSubpixelText = true
    }

    private val measurePaint = paint(BoldWeight, activeSizeDp * density)

    /** Width in dp at the current size and weight (for [focusLayoutLines]). */
    val measure = FocusTextMeasure { text -> measurePaint.measureText(text) / density }

    /**
     * An atlas holding [regular] at the rest size and [bold] at the current size, reusing the
     * slots [previous] already rendered.
     */
    fun build(
        layouts: List<FocusLineLayout>,
        lyricWidthDp: Float,
        regular: IntRange,
        bold: IntRange,
        previous: FocusInkAtlas?,
    ): FocusInkAtlas {
        val sR = (FocusInkParams.FsRest / FocusInkParams.FsActive).toFloat()
        val oldRegular = previous?.let { p -> { i: Int -> p.slotRect(i, false) } }
        val oldBold = previous?.let { p -> { i: Int -> p.slotRect(i, true) } }
        val reg = renderColumn(layouts, lyricWidthDp, regular, sR, RegularWeight, previous?.regular, oldRegular)
        val bld = if (bold.isEmpty()) {
            null
        } else {
            renderColumn(layouts, lyricWidthDp, bold, 1f, BoldWeight, previous?.bold, oldBold)
        }
        return FocusInkAtlas(reg.first, bld?.first, reg.second, bld?.second.orEmpty(), regular, bold)
    }

    private fun renderColumn(
        layouts: List<FocusLineLayout>,
        lyricWidthDp: Float,
        range: IntRange,
        scale: Float,
        weight: Int,
        reuse: Bitmap?,
        reuseSlot: ((Int) -> Rect?)?,
    ): Pair<Bitmap, Map<Int, Rect>> {
        val pad = FocusInkParams.Pad.toFloat()
        val k = density * scale
        val slotW = ceil((lyricWidthDp + 2 * pad) * k).toInt()
        val heights = range.associateWith { i -> ceil((layouts[i].metric.heightDp + 2 * pad) * k).toInt() + 2 }
        val total = heights.values.sum().coerceIn(1, MaxAtlasHeight)
        val bitmap = createBitmap(slotW, total)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        val slots = HashMap<Int, Rect>()
        val fs = activeSizeDp * k
        val lh = activeSizeDp * FocusInkParams.LineHeight.toFloat()
        val sharp = paint(weight, fs).apply { color = Color.RED; xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
        val blurS = paint(weight, fs).apply {
            color = Color.GREEN
            xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
            maskFilter = BlurMaskFilter(blurRadius(1.6f * density), BlurMaskFilter.Blur.NORMAL)
        }
        val blurL = paint(weight, fs).apply {
            color = Color.BLUE
            xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
            maskFilter = BlurMaskFilter(blurRadius(5f * density), BlurMaskFilter.Blur.NORMAL)
        }
        val fm = sharp.fontMetrics
        val toMiddle = -(fm.ascent + fm.descent) / 2f
        var y = 0
        for (i in range) {
            val h = heights.getValue(i)
            if (y + h > total) break
            val dst = Rect(0, y, slotW, y + h)
            val old = reuseSlot?.invoke(i)
            if (reuse != null && old != null && old.width() == dst.width() && old.height() == dst.height()) {
                canvas.drawBitmap(reuse, old, dst, null)
            } else {
                val rows = layouts[i].rows
                rows.forEachIndexed { r, row ->
                    if (row.isEmpty()) return@forEachIndexed
                    val x = pad * k
                    val mid = y + (pad + (r + 0.5f) * lh + activeSizeDp * 0.02f) * k
                    for (p in listOf(blurL, blurS, sharp)) canvas.drawText(row, x, mid + toMiddle, p)
                }
            }
            slots[i] = dst
            y += h
        }
        bitmap.prepareToDraw()
        return bitmap to slots
    }

    /** Skia's BlurMaskFilter radius for a Gaussian of [sigma] px. */
    private fun blurRadius(sigma: Float) = max(0.5f, (sigma - 0.5f) / 0.57735f)

    private companion object {
        const val BoldWeight = 700
        const val RegularWeight = 480

        /** A tall song window never asks for a texture past this. */
        const val MaxAtlasHeight = 8000
    }
}

private fun FocusInkAtlas.slotRect(index: Int, bold: Boolean): Rect? {
    val s = slot(index) ?: return null
    val r = (if (bold) s.bold else s.regular) ?: return null
    return Rect(r[0].toInt(), r[1].toInt(), (r[0] + r[2]).toInt(), (r[1] + r[3]).toInt())
}
