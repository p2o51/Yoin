package com.gpo.yoin.ui.nowplaying.focusink

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import java.text.BreakIterator
import kotlin.math.ceil
import kotlin.math.max

/**
 * The glyphs the composite reads, rebuilt (off the main thread) whenever the lines on screen move past
 * what it holds — every lyric line change, not every frame. Two opaque bitmaps with three masks each:
 * R the glyphs, G blurred by 1.6 dp, B blurred by 5 dp (the prototype's atlas + blurS + blurL, packed
 * so one read gives all three). [regular] has every line on screen at the rest style, [bold] the
 * current line's neighbours at the current style. Each slot is the line's block padded by
 * [FocusInkParams.Pad] on every side, at the display's density (1:1 at rest).
 *
 * The two renders of a line are cross-faded while it becomes (or stops being) the current line, so
 * they are drawn to MATCH: the same rows, the same baselines, the same glyph origins (both styles are
 * placed on the mean of their two advances — each within about 1.5 % of its own spacing in Latin,
 * exactly its own in CJK), and each slot's texture rect is exactly its content box — a point of the
 * line lands on the same spot in both, and the cross-fade is a change of weight in place.
 */
class FocusInkAtlas(
    val regular: Bitmap,
    val bold: Bitmap?,
    private val regularSlots: Map<Int, FloatArray>,
    private val boldSlots: Map<Int, FloatArray>,
    val regularRange: IntRange,
    val boldRange: IntRange,
) {
    fun slot(index: Int): FocusAtlasSlot? {
        val r = regularSlots[index] ?: return null
        return FocusAtlasSlot(r, boldSlots[index])
    }

    /** The same slots over other bitmaps (the hardware copies). */
    fun withBitmaps(regular: Bitmap, bold: Bitmap?): FocusInkAtlas =
        FocusInkAtlas(regular, bold, regularSlots, boldSlots, regularRange, boldRange)

    fun holds(regular: IntRange, bold: IntRange): Boolean =
        (regular.isEmpty() || regular.first >= regularRange.first && regular.last <= regularRange.last) &&
            (bold.isEmpty() || bold.first >= boldRange.first && bold.last <= boldRange.last)
}

/**
 * A line's padded block in an atlas drawn at [pxPerDp]: its texture rect (px), exactly the content box
 * — (lyric width + 2 pad) × (block height + 2 pad) at that scale — starting at [top].
 */
fun focusAtlasContentRect(top: Float, pxPerDp: Float, lyricWidthDp: Float, blockHeightDp: Float): FloatArray {
    val pad = FocusInkParams.Pad.toFloat()
    return floatArrayOf(0f, top, (lyricWidthDp + 2 * pad) * pxPerDp, (blockHeightDp + 2 * pad) * pxPerDp)
}

/**
 * Where each grapheme of a row starts, from per-char advances ([advances] per UTF-16 char, as
 * Paint.getTextWidths gives them) — the rest style is drawn on these, so both renders agree. Pairs
 * of (start index, x).
 */
fun focusGlyphOrigins(row: String, advances: FloatArray): List<Pair<Int, Float>> {
    val it = BreakIterator.getCharacterInstance()
    it.setText(row)
    val out = ArrayList<Pair<Int, Float>>()
    var x = 0f
    var start = it.first()
    var end = it.next()
    while (end != BreakIterator.DONE) {
        out += start to x
        for (k in start until end) x += advances.getOrElse(k) { 0f }
        start = end
        end = it.next()
    }
    return out
}

/**
 * Font features the atlas turns off: ligatures (GoogleSansFlex has t_t, f_i, f_l, f_f_i, t_f … in
 * `liga`, more in `dlig`) and contextual alternates. A ligature reports its whole advance on its first
 * char and 0 on the rest, so per-grapheme drawing put the second glyph on top of the next letter
 * ("Letters" → "Let ẗers"); and the two weights could ligate differently. Not applied to
 * [focusJoinsLetters] rows, which need their shaping and are drawn whole.
 */
const val FocusAtlasFeatures = "'liga' 0, 'clig' 0, 'dlig' 0, 'calt' 0"

/** The font features for drawing or measuring [text] in the atlas. */
fun focusAtlasFeatures(text: CharSequence): String? = if (focusJoinsLetters(text)) null else FocusAtlasFeatures

/**
 * The sharp mask's grapheme origins for a row: the mean of the current ([advances]) and rest
 * ([restAdvances]) styles' per-char advances, or null when they can't be trusted — a grapheme with ink
 * ([inkWidth] of it alone > 0) whose chars got no advance in either style means the shaper merged it
 * into a neighbour (a ligature or cluster across graphemes). The row is then drawn whole.
 */
fun focusSharpOrigins(
    row: String,
    advances: FloatArray,
    restAdvances: FloatArray,
    inkWidth: (start: Int, end: Int) -> Float,
): List<Pair<Int, Float>>? {
    val mean = FloatArray(row.length) { c -> (advances.getOrElse(c) { 0f } + restAdvances.getOrElse(c) { 0f }) / 2f }
    val origins = focusGlyphOrigins(row, mean)
    for ((g, origin) in origins.withIndex()) {
        val start = origin.first
        val end = origins.getOrNull(g + 1)?.first ?: row.length
        var own = 0f
        var restOwn = 0f
        for (c in start until end) {
            own += advances.getOrElse(c) { 0f }
            restOwn += restAdvances.getOrElse(c) { 0f }
        }
        if ((own <= 0f || restOwn <= 0f) && inkWidth(start, end) > 0f) return null
    }
    return origins
}

/** Scripts whose shaping joins letters (Arabic, Hebrew, Indic, Thai …): drawn whole, not per grapheme. */
internal fun focusJoinsLetters(row: CharSequence): Boolean = row.any { c ->
    val u = c.code
    u in 0x0590..0x08FF || u in 0x0900..0x0DFF || u in 0x0E00..0x0EFF || u in 0x1000..0x109F ||
        u in 0xFB1D..0xFDFF || u in 0xFE70..0xFEFF
}

/**
 * Builds [FocusInkAtlas]es for one song's lines in the original Focus lyric type: [currentFace] for the
 * current line (the app's GoogleSansFlexRounded SemiBold), [restFace] for the others (GoogleSansFlex
 * Normal), both as the app resolves them (CJK falls back to the system CJK font at that weight).
 */
class FocusInkAtlasBuilder(
    private val currentFace: Typeface,
    private val restFace: Typeface,
    private val density: Float,
    /** The current line's type size (dp): what [measure] measures at and [build] draws at. */
    val activeSizeDp: Float,
) {
    private fun paint(face: Typeface, sizePx: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = face
        textSize = sizePx
        isSubpixelText = true
        isLinearText = true
    }

    private val measurePaint = paint(currentFace, activeSizeDp * density)

    /** Width in dp at the current size and style (for [focusLayoutLines]), shaped as the atlas draws it. */
    val measure = FocusTextMeasure { text ->
        measurePaint.fontFeatureSettings = focusAtlasFeatures(text)
        measurePaint.measureText(text) / density
    }

    /** An atlas holding [regular] at the rest style and [bold] at the current style. */
    fun build(layouts: List<FocusLineLayout>, lyricWidthDp: Float, regular: IntRange, bold: IntRange): FocusInkAtlas {
        val sR = (FocusInkParams.FsRest / FocusInkParams.FsActive).toFloat()
        val reg = renderColumn(layouts, lyricWidthDp, regular, sR, restFace)
        val bld = if (bold.isEmpty()) null else renderColumn(layouts, lyricWidthDp, bold, 1f, currentFace)
        // the ranges it really holds (a column past MaxAtlasHeight stops early): a line it dropped is
        // asked for again instead of silently never drawn
        fun held(slots: Map<Int, FloatArray>?, asked: IntRange): IntRange =
            if (slots.isNullOrEmpty()) asked else asked.first..(slots.keys.maxOrNull() ?: asked.last)
        return FocusInkAtlas(reg.first, bld?.first, reg.second, bld?.second.orEmpty(), held(reg.second, regular), held(bld?.second, bold))
    }

    private fun renderColumn(
        layouts: List<FocusLineLayout>,
        lyricWidthDp: Float,
        range: IntRange,
        scale: Float,
        face: Typeface,
    ): Pair<Bitmap, Map<Int, FloatArray>> {
        val pad = FocusInkParams.Pad.toFloat()
        val k = density * scale
        val slotW = ceil((lyricWidthDp + 2 * pad) * k).toInt() + 1
        val heights = range.associateWith { i -> ceil((layouts[i].metric.heightDp + 2 * pad) * k).toInt() + 2 }
        val total = heights.values.sum().coerceIn(1, MaxAtlasHeight)
        val bitmap = createBitmap(slotW, total)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        val slots = HashMap<Int, FloatArray>()
        val fs = activeSizeDp * k
        val lh = activeSizeDp * FocusInkParams.LineHeight.toFloat()
        val sharp = paint(face, fs).apply { color = Color.RED; xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
        val blurS = paint(face, fs).apply {
            color = Color.GREEN
            xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
            maskFilter = BlurMaskFilter(blurRadius(1.6f * density), BlurMaskFilter.Blur.NORMAL)
        }
        val blurL = paint(face, fs).apply {
            color = Color.BLUE
            xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
            maskFilter = BlurMaskFilter(blurRadius(5f * density), BlurMaskFilter.Blur.NORMAL)
        }
        // the current style's metrics and both styles' mean advances at this column's size: baselines and
        // glyph origins match between the two renders of a line
        val ref = paint(currentFace, fs)
        val restRef = paint(restFace, fs)
        val fm = ref.fontMetrics
        val toMiddle = -(fm.ascent + fm.descent) / 2f
        var y = 0
        for (i in range) {
            val h = heights.getValue(i)
            if (y + h > total) break
            layouts[i].rows.forEachIndexed { r, row ->
                if (row.isEmpty()) return@forEachIndexed
                val x0 = pad * k
                val baseline = y + (pad + (r + 0.5f) * lh + activeSizeDp * 0.02f) * k + toMiddle
                val features = focusAtlasFeatures(row)
                for (p in arrayOf(sharp, blurS, blurL, ref, restRef)) p.fontFeatureSettings = features
                // the soft masks don't need grapheme-exact origins (σ 1.6 / 5 dp); the sharp one does
                canvas.drawText(row, x0, baseline, blurL)
                canvas.drawText(row, x0, baseline, blurS)
                val origins = if (features == null) {
                    null
                } else {
                    val adv = FloatArray(row.length)
                    val restAdv = FloatArray(row.length)
                    ref.getTextWidths(row, adv)
                    restRef.getTextWidths(row, restAdv)
                    focusSharpOrigins(row, adv, restAdv) { a, b -> ref.measureText(row, a, b) }
                }
                if (origins != null) {
                    origins.forEachIndexed { g, (start, x) ->
                        val end = origins.getOrNull(g + 1)?.first ?: row.length
                        canvas.drawText(row, start, end, x0 + x, baseline, sharp)
                    }
                } else {
                    canvas.drawText(row, x0, baseline, sharp)
                }
            }
            slots[i] = focusAtlasContentRect(y.toFloat(), k, lyricWidthDp, layouts[i].metric.heightDp)
            y += h
        }
        bitmap.prepareToDraw()
        return bitmap to slots
    }

    /** Skia's BlurMaskFilter radius for a Gaussian of [sigma] px. */
    private fun blurRadius(sigma: Float) = max(0.5f, (sigma - 0.5f) / 0.57735f)

    private companion object {
        /** A tall song window never asks for a texture past this. */
        const val MaxAtlasHeight = 8000
    }
}
