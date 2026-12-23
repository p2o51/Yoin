package com.gpo.yoin.ui.nowplaying.focusink

import kotlin.math.pow

/** A key's fill and the glyph on it. */
class FocusKeyInk(val fill: Rgb, val glyph: Rgb)

/**
 * Focus's keys in the pool's own ink: one hue, told apart by how far each has soaked into the paper. Pause and a lit
 * play mode are the title's ink itself, next and previous half of it, a resting play mode a mere tint. The progress
 * line is the strongest one's fill.
 */
class FocusKeyInks(val strong: FocusKeyInk, val middle: FocusKeyInk, val quiet: FocusKeyInk)

/** The least contrast of a glyph on its key (4.5 : 1, with room for rounding to 8 bits). */
internal const val FocusKeyGlyphContrast = 4.6

/** The least contrast of a key against the paper it stands on. */
internal const val FocusKeyPaperContrast = 1.5

fun focusKeyInks(palette: FocusInkPalette): FocusKeyInks {
    val paper = palette.paper
    val ink = palette.title
    val reach = contrastRatio(ink, paper)
    val middle = steeped(paper, ink, reach.pow(0.5).coerceAtLeast(2.0))
    val quiet = steeped(paper, ink, reach.pow(0.2).coerceAtLeast(FocusKeyPaperContrast))
    return FocusKeyInks(
        strong = FocusKeyInk(ink, legible(ink, paper, ink)),
        middle = FocusKeyInk(middle, legible(middle, paper, ink)),
        quiet = FocusKeyInk(quiet, legible(quiet, paper, ink)),
    )
}

private val white = doubleArrayOf(1.0, 1.0, 1.0)
private val black = doubleArrayOf(0.0, 0.0, 0.0)

private fun toward(a: Rgb, b: Rgb, t: Double) = DoubleArray(3) { a[it] + (b[it] - a[it]) * t }

/** [from] taken toward [to] until it stands out from [from] by [contrast] (or all the way). */
private fun steeped(from: Rgb, to: Rgb, contrast: Double): Rgb = firstOf(from, to) { contrastRatio(it, from) >= contrast }

/** The better of the two inks on [fill], taken on toward its own end of the scale until it reads. */
private fun legible(fill: Rgb, a: Rgb, b: Rgb): Rgb {
    val best = if (contrastRatio(a, fill) >= contrastRatio(b, fill)) a else b
    fun reads(c: Rgb) = contrastRatio(c, fill) >= FocusKeyGlyphContrast
    if (reads(best)) return best
    val ends = listOf(black, white).sortedByDescending { contrastRatio(it, fill) }
    val near = if (relativeLuminance(best) > relativeLuminance(fill)) white else black
    val end = if (reads(near)) near else ends.first()
    return firstOf(best, end, ::reads)
}

/** The first colour on the way from [from] to [to] that [holds] (its far end if none does). */
private fun firstOf(from: Rgb, to: Rgb, holds: (Rgb) -> Boolean): Rgb {
    var low = 0.0
    var high = 1.0
    repeat(16) {
        val mid = (low + high) / 2
        if (holds(toward(from, to, mid))) high = mid else low = mid
    }
    return toward(from, to, high)
}
