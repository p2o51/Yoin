package com.gpo.yoin.ui.nowplaying

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.LayoutDirection
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import hct.Hct
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/*
 * Focus's melting cover (owner 2026-11-28, decision 51: 「我只是说参考这个渐变设计」).
 * Focus keeps its own layout, controls and room; only the cover's inner edge
 * changes. That edge fades out ([focusCoverMelt]) over a solid colour read
 * off the same edge of the cover ([CoverEdges]), and the solid runs on past
 * the cover and thins into the focus room ([drawFocusMeltPool]), so the cover
 * melts into the page instead of sitting on it as a card.
 *
 *  - One column (phone, side panel, enlarged phone): the bottom edge melts.
 *  - Two columns (tablet, phone on its side): the edge facing the lyrics (end).
 *
 * The solid is re-toned (HCT tone only) until the text over it keeps
 * [MeltTextContrast] ([meltReadable]). The fade's reach rides the focus
 * spring; under reduced motion it stands at full length and only crossfades.
 */

/** Which edge of the cover melts into the page. */
enum class FocusMeltEdge {
    /** The one-column player: the lyric line and controls sit under the cover. */
    Bottom,

    /** The two-column player: toward the lyrics column (right, or left in RTL). */
    End,
}

/** The cover's edge colours, read off the strip along each edge ([coverEdgeColor]). */
@Immutable
class CoverEdges(val bottom: Int, val left: Int, val right: Int) {
    /** The colour of the edge that melts, in this layout direction. */
    fun of(edge: FocusMeltEdge, rtl: Boolean): Int = when (edge) {
        FocusMeltEdge.Bottom -> bottom
        FocusMeltEdge.End -> if (rtl) left else right
    }

    companion object {
        /** From a [CoverField]'s grid: its last row / outer columns, averaged (when no pixels were kept). */
        fun fromGrid(grid: IntArray, n: Int): CoverEdges {
            fun mean(indices: IntProgression): Int {
                var r = 0
                var g = 0
                var b = 0
                var count = 0
                for (i in indices) {
                    val c = grid[i]
                    r += (c shr 16) and 0xFF
                    g += (c shr 8) and 0xFF
                    b += c and 0xFF
                    count++
                }
                if (count == 0) return 0xFF000000.toInt()
                return argbOf(r / count, g / count, b / count)
            }
            return CoverEdges(
                bottom = mean((n - 1) * n until n * n),
                left = mean(0 until n * n step n),
                right = mean(n - 1 until n * n step n),
            )
        }
    }
}

/** The solids one cover melts into, ready to draw: one per melting edge. */
@Immutable
class MeltColors(val bottom: Color, val end: Color) {
    fun of(edge: FocusMeltEdge): Color = if (edge == FocusMeltEdge.Bottom) bottom else end
}

/** [field]'s edge colours, toned so [texts] read over them ([meltReadable]). */
fun meltColorsOf(field: CoverField, dark: Boolean, rtl: Boolean, texts: IntArray): MeltColors = MeltColors(
    bottom = Color(meltReadable(field.edges.of(FocusMeltEdge.Bottom, rtl), texts, dark)),
    end = Color(meltReadable(field.edges.of(FocusMeltEdge.End, rtl), texts, dark)),
)

/** The side of a cover a strip is read from. */
enum class CoverSide { Bottom, Left, Right }

/** The three edge colours of a cover's [pixels] (ARGB, [width] × [height]). */
fun coverEdgesOf(pixels: IntArray, width: Int, height: Int): CoverEdges = CoverEdges(
    bottom = coverEdgeColor(pixels, width, height, CoverSide.Bottom),
    left = coverEdgeColor(pixels, width, height, CoverSide.Left),
    right = coverEdgeColor(pixels, width, height, CoverSide.Right),
)

/**
 * The dominant colour of the strip along [side]: its outer [EdgeSampleDepth]
 * (8%), less the last pixel or two (a scan's hairline, a resampling seam).
 * Pixels are binned 4 bits a channel; the fullest bin and its neighbours win
 * and are averaged. A busy strip (the winner under [EdgeBusyShare] of it)
 * leans halfway to the strip's mean, the colour the fade itself blurs to.
 */
fun coverEdgeColor(pixels: IntArray, width: Int, height: Int, side: CoverSide): Int {
    if (width <= 0 || height <= 0 || pixels.size < width * height) return 0xFF000000.toInt()
    val extent = if (side == CoverSide.Bottom) height else width
    val skip = when {
        extent >= 64 -> 2
        extent >= 8 -> 1
        else -> 0
    }
    val depth = max(skip + 1, ceil(extent * EdgeSampleDepth).toInt()).coerceAtMost(extent)
    // The strip's rows (bottom) or columns (sides), outermost `skip` left out.
    val from: Int
    val to: Int
    when (side) {
        CoverSide.Bottom, CoverSide.Right -> {
            from = extent - depth
            to = extent - skip
        }
        CoverSide.Left -> {
            from = skip
            to = depth
        }
    }
    val count = IntArray(EdgeBins)
    val sumR = LongArray(EdgeBins)
    val sumG = LongArray(EdgeBins)
    val sumB = LongArray(EdgeBins)
    var total = 0
    var allR = 0L
    var allG = 0L
    var allB = 0L
    fun add(p: Int) {
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        val k = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
        count[k]++
        sumR[k] += r.toLong()
        sumG[k] += g.toLong()
        sumB[k] += b.toLong()
        allR += r.toLong()
        allG += g.toLong()
        allB += b.toLong()
        total++
    }
    if (side == CoverSide.Bottom) {
        for (y in from until to) for (x in 0 until width) add(pixels[y * width + x])
    } else {
        for (y in 0 until height) for (x in from until to) add(pixels[y * width + x])
    }
    if (total == 0) return 0xFF000000.toInt()
    // The fullest neighbourhood (a 3×3×3 block of bins), so a colour split
    // across a bin boundary still counts as one.
    var best = -1
    var bestCount = -1
    for (k in 0 until EdgeBins) {
        if (count[k] == 0) continue
        val c = neighbourhood(k) { count[it].toLong() }.toInt()
        if (c > bestCount) {
            bestCount = c
            best = k
        }
    }
    val n = bestCount.coerceAtLeast(1)
    val dominant = argbOf(
        (neighbourhood(best) { sumR[it] } / n).toInt(),
        (neighbourhood(best) { sumG[it] } / n).toInt(),
        (neighbourhood(best) { sumB[it] } / n).toInt(),
    )
    if (bestCount.toFloat() / total >= EdgeBusyShare) return dominant
    val mean = argbOf((allR / total).toInt(), (allG / total).toInt(), (allB / total).toInt())
    return mixArgb(dominant, mean, 0.5f)
}

private inline fun neighbourhood(k: Int, value: (Int) -> Long): Long {
    val r = k shr 8
    val g = (k shr 4) and 0xF
    val b = k and 0xF
    var sum = 0L
    for (dr in -1..1) {
        val rr = r + dr
        if (rr !in 0..15) continue
        for (dg in -1..1) {
            val gg = g + dg
            if (gg !in 0..15) continue
            for (db in -1..1) {
                val bb = b + db
                if (bb !in 0..15) continue
                sum += value((rr shl 8) or (gg shl 4) or bb)
            }
        }
    }
    return sum
}

/**
 * [color] with only its HCT tone moved (lighter in light theme, deeper in
 * dark) until every colour in [texts] keeps [minContrast] over it. Hue and
 * chroma stay as far as the gamut lets them. Already readable: unchanged.
 */
fun meltReadable(color: Int, texts: IntArray, dark: Boolean, minContrast: Float = MeltTextContrast): Int {
    fun readable(c: Int) = texts.all { contrastRatio(it, c) >= minContrast }
    if (readable(color)) return color
    val hct = Hct.fromInt(color)
    fun at(tone: Double) = Hct.from(hct.hue, hct.chroma, tone).toInt()
    var bad = hct.tone
    var good = if (dark) 0.0 else 100.0
    if (!readable(at(good))) return at(good)
    // Contrast against the text grows monotonically toward `good`: bisect.
    repeat(18) {
        val mid = (bad + good) / 2.0
        if (readable(at(mid))) good = mid else bad = mid
    }
    return at(good)
}

/** WCAG contrast ratio of two opaque ARGB colours. */
fun contrastRatio(a: Int, b: Int): Float {
    val la = luminanceOf(a)
    val lb = luminanceOf(b)
    return (max(la, lb) + 0.05f) / (min(la, lb) + 0.05f)
}

private fun luminanceOf(color: Int): Float {
    fun channel(c: Int): Float {
        val v = c / 255f
        return if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()
    }
    return 0.2126f * channel((color shr 16) and 0xFF) +
        0.7152f * channel((color shr 8) and 0xFF) +
        0.0722f * channel(color and 0xFF)
}

/**
 * Where along the melting axis (0 = the cover's far edge, 1 = the melting
 * edge) the fade starts at focus progress [progress]. It reaches in from the
 * edge with the focus spring; under reduced motion it stands at full length
 * from the start and only its strength crossfades.
 */
fun meltFadeStart(progress: Float, reduced: Boolean): Float {
    val p = progress.coerceIn(0f, 1f)
    return if (reduced) MeltFadeStart else 1f - (1f - MeltFadeStart) * p
}

/** The cover's opacity [t] of the way through its fade (0 → 1): eased at both ends, no visible start or end. */
fun meltCoverAlpha(t: Float): Float = 1f - smootherstep(t)

/**
 * The solid's opacity behind the cover [t] of the way through the fade: in
 * early, so the cover thins over the solid, never over the room.
 */
fun meltPoolRampIn(t: Float): Float = smootherstep((t / MeltPoolRampIn).coerceIn(0f, 1f))

private fun smootherstep(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * x * (x * (x * 6f - 15f) + 10f)
}

/**
 * The cover's fade: an alpha mask laid over the artwork with [BlendMode.DstIn]
 * in its own offscreen layer ([CompositingStrategy.Offscreen]), only while
 * focus shows. [progress] is read in the layer and draw phases only, so the
 * focus spring never recomposes the cover. No cover colours ([field] null:
 * nothing behind to melt into): the cover stays as it is.
 */
@Composable
fun Modifier.focusCoverMelt(
    edge: FocusMeltEdge,
    field: CoverField? = LocalCoverField.current,
    progress: () -> Float,
): Modifier {
    if (field == null) return this
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    return this
        .graphicsLayer {
            compositingStrategy = if (progress() > MeltVisible) CompositingStrategy.Offscreen else CompositingStrategy.Auto
        }
        .drawWithContent {
            drawContent()
            val p = progress().coerceIn(0f, 1f)
            if (p <= MeltVisible) return@drawWithContent
            drawRect(
                brush = meltMaskBrush(edge, size, layoutDirection == LayoutDirection.Rtl, p, reduced),
                blendMode = BlendMode.DstIn,
            )
        }
}

private fun meltMaskBrush(edge: FocusMeltEdge, size: Size, rtl: Boolean, p: Float, reduced: Boolean): Brush {
    val start = meltFadeStart(p, reduced)
    val stops = ArrayList<Pair<Float, Color>>(MeltSteps + 2)
    stops += 0f to Color.Black
    stops += start to Color.Black
    for (i in 1..MeltSteps) {
        val t = i / MeltSteps.toFloat()
        // Strength = progress: reduced motion's crossfade, and the spring's own fade-in.
        val alpha = 1f - p * (1f - meltCoverAlpha(t))
        stops += (start + (1f - start) * t) to Color.Black.copy(alpha = alpha)
    }
    val array = stops.toTypedArray()
    return when {
        edge == FocusMeltEdge.Bottom -> Brush.verticalGradient(*array, startY = 0f, endY = size.height)
        rtl -> Brush.horizontalGradient(*array, startX = size.width, endX = 0f)
        else -> Brush.horizontalGradient(*array, startX = 0f, endX = size.width)
    }
}

/**
 * The solid the cover melts into, drawn in the room under it: opaque behind
 * the cover's fade (ramping in from where it starts), then thinning over
 * [MeltPoolReach] of the cover past its edge into the room, and spilling
 * [MeltPoolSpill] of its breadth past its sides on soft shoulders, so no
 * edge of it is a line. [cover] is in this draw scope's coordinates.
 */
fun DrawScope.drawFocusMeltPool(
    cover: Rect,
    edge: FocusMeltEdge,
    color: Color,
    progress: Float,
    reduced: Boolean,
    layerPaint: Paint,
) {
    val p = progress.coerceIn(0f, 1f)
    if (p <= MeltVisible || cover.isEmpty) return
    val start = meltFadeStart(p, reduced)
    val bottom = edge == FocusMeltEdge.Bottom
    val rtl = layoutDirection == LayoutDirection.Rtl
    val length = if (bottom) cover.height else cover.width
    val breadth = if (bottom) cover.width else cover.height
    val reach = length * MeltPoolReach
    val spill = breadth * MeltPoolSpill
    // Along the melting axis: the fade's start, the cover's edge, the pool's end.
    val sign = if (!bottom && rtl) -1f else 1f
    val origin = when {
        bottom -> cover.top
        rtl -> cover.right
        else -> cover.left
    }
    val a0 = origin + sign * length * start
    val a1 = origin + sign * length
    val a2 = a1 + sign * reach
    val inside = (length * (1f - start)) / (length * (1f - start) + reach)
    val along = ArrayList<Pair<Float, Color>>(MeltSteps * 2 + 1)
    for (i in 0..MeltSteps) {
        val t = i / MeltSteps.toFloat()
        along += inside * t to color.copy(alpha = color.alpha * meltPoolRampIn(t))
    }
    for (i in 1..MeltSteps) {
        val u = i / MeltSteps.toFloat()
        along += (inside + (1f - inside) * u) to color.copy(alpha = color.alpha * meltCoverAlpha(u))
    }
    // Across: soft shoulders over the cover's sides, starting a little inside them (the cover's
    // corners are round and already thin there) so the pool never reads as a box behind it.
    val tuck = spill * MeltPoolTuck
    val c0 = (if (bottom) cover.left else cover.top) - spill
    val c3 = (if (bottom) cover.right else cover.bottom) + spill
    val shoulder = (spill + tuck) / (c3 - c0)
    val across = ArrayList<Pair<Float, Color>>(MeltSteps * 2 + 2)
    for (i in 0..MeltSteps) {
        val t = i / MeltSteps.toFloat()
        across += shoulder * t to Color.Black.copy(alpha = smootherstep(t))
    }
    for (i in 0..MeltSteps) {
        val t = i / MeltSteps.toFloat()
        across += (1f - shoulder + shoulder * t) to Color.Black.copy(alpha = 1f - smootherstep(t))
    }
    val bounds = if (bottom) {
        Rect(c0, a0, c3, a2)
    } else {
        Rect(min(a0, a2), c0, max(a0, a2), c3)
    }
    val alongBrush = if (bottom) {
        Brush.verticalGradient(*along.toTypedArray(), startY = a0, endY = a2)
    } else {
        Brush.horizontalGradient(*along.toTypedArray(), startX = a0, endX = a2)
    }
    val acrossBrush = if (bottom) {
        Brush.horizontalGradient(*across.toTypedArray(), startX = c0, endX = c3)
    } else {
        Brush.verticalGradient(*across.toTypedArray(), startY = c0, endY = c3)
    }
    // The mask overreaches the pool by a few px: its anti-aliased edge must not let the pool's rim through.
    val masked = bounds.inflate(MeltMaskBleedPx)
    layerPaint.alpha = p
    // Never past the room (a window edge, not a line in the page).
    clipRect(0f, 0f, size.width, size.height) {
        drawContext.canvas.saveLayer(masked, layerPaint)
        drawRect(alongBrush, topLeft = bounds.topLeft, size = bounds.size)
        drawRect(acrossBrush, topLeft = masked.topLeft, size = masked.size, blendMode = BlendMode.DstIn)
        drawContext.canvas.restore()
    }
}

private fun argbOf(r: Int, g: Int, b: Int): Int =
    (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

private fun mixArgb(a: Int, b: Int, t: Float): Int {
    fun ch(shift: Int) = (((a shr shift) and 0xFF) * (1f - t) + ((b shr shift) and 0xFF) * t).toInt()
    return argbOf(ch(16), ch(8), ch(0))
}

/** The strip an edge colour is read from: the outer 8% of the cover. */
internal const val EdgeSampleDepth = 0.08f

/** Under this share of the strip, the dominant colour is a busy edge's: lean to the mean. */
internal const val EdgeBusyShare = 0.3f

private const val EdgeBins = 4096

/**
 * The fade starts this far along the cover (0.6 = the last 40% melts): long
 * enough not to band (the reference's 52–100%), short of the art's middle.
 */
internal const val MeltFadeStart = 0.6f

/** The solid behind the fade is fully in by this share of it. */
internal const val MeltPoolRampIn = 0.6f

/** The solid runs on past the cover's edge for this share of the cover, thinning into the room. */
internal const val MeltPoolReach = 0.45f

/** …and past the cover's sides for this share of its breadth. */
internal const val MeltPoolSpill = 0.2f

/** The side shoulders start this share of the spill inside the cover's sides. */
internal const val MeltPoolTuck = 0.3f

/** Body text over the solid (WCAG AA): the current lyric line, the title, the artist. */
internal const val MeltTextContrast = 4.5f

private const val MeltMaskBleedPx = 2f

/** Gradient steps per eased ramp: smooth enough not to show a kink. */
private const val MeltSteps = 8

/** Below this focus progress nothing melts (the cover renders as at rest, no offscreen layer). */
private const val MeltVisible = 0.001f
