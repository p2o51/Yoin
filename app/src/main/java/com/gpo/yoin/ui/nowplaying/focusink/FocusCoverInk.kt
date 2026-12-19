package com.gpo.yoin.ui.nowplaying.focusink

import kotlin.math.max
import kotlin.math.sqrt

/**
 * The paper and two washes of the ink-extension study. Read once per artwork, off
 * the render thread. A colour spread along several sides wins over a large object
 * touching just one side. Keep continuous confidence for almost-solid photos.
 */
internal fun focusCoverInk(source: FocusInkSource): FocusInkPalette {
    val size = FocusInkSource.SampleSize
    val pixels = source.sample40.map(::argbToRgb)
    val rim = Array(4) { ArrayList<Rgb>() }
    val depths = intArrayOf(0, 2, 4)
    for (i in 0 until size) {
        for (j in depths) {
            rim[0] += pixels[j * size + i]
            rim[1] += pixels[i * size + size - 1 - j]
            rim[2] += pixels[(size - 1 - j) * size + i]
            rim[3] += pixels[i * size + j]
        }
    }
    val border = rim.flatMap { it }
    val weights = doubleArrayOf(1.18, 1.12, .85, .85)
    val seed = border.indices.step(7).maxBy { i ->
        rim.indices.sumOf { side ->
            val support = rim[side].sumOf { smooth(1 - distance2(it, border[i]) / 5800) }
            weights[side] * sqrt(support)
        }
    }
    fun center(key: Rgb, radius: Double): Rgb {
        val sum = DoubleArray(3)
        var total = 0.0
        for (p in border) {
            val weight = smooth(1 - distance2(p, key) / (radius * radius))
            total += weight
            for (c in sum.indices) sum[c] += p[c] * weight
        }
        return if (total == 0.0) key else DoubleArray(3) { sum[it] / total }
    }
    val key = center(center(border[seed], 76.0), 67.0)
    val matte = center(key, 28.0)
    val edgeFit = border.count { distance2(it, matte) < 900 } / border.size.toDouble()
    val areaFit = pixels.count { distance2(it, matte) < 1024 } / pixels.size.toDouble()
    val solid = smooth((edgeFit - .61) / .27) * smooth((areaFit - .20) / .24)
    val coloured = pixels.count { distance2(it, matte) > 4900 && saturation(it) > 50 } / pixels.size.toDouble()
    // A wordmark on green is not black pigment. Flowers on black, however, supply the ink.
    val simple = solid * max(smooth((areaFit - .68) / .18), 1 - smooth((coloured - .012) / .09))

    val groups = kmeans(pixels.map { it.toLab() }, 7).map { labToRgb(it.lab) }
    val subject = groups.maxBy { saturation(it) * distance2(it, key) }
    // Extend the quieter colour of the open upper-right edge, even if the
    // foreground shares its luminance (e.g. red light against a violet sky).
    val open = (rim[1] + rim[1] + rim[0]).filter { distance2(it, key) < 69 * 69 }
        .sortedByDescending { saturation(it) + .93 * chromatic(it, subject) - .22 * sqrt(distance2(it, key)) }
    val related = open.take(max(1, open.size * 16 / 100))
    val sky = if (related.isEmpty()) key else DoubleArray(3) { c -> related.sumOf { it[c] } / related.size }
    val paper = mix(boost(mix(key, sky, .82), 1.18), matte, solid)
    val first = groups.maxBy { sqrt(distance2(it, paper)) * (.085 + saturation(it) / 190) }
    val second = groups.maxBy { saturation(it) * chromatic(it, first) }
    fun family(dir: Double) = DoubleArray(3) { c ->
        val shift = paper[(c + 1) % 3] - paper[(c + 2) % 3]
        (paper[c] + dir * .135 * shift).coerceIn(0.0, 1.0)
    }
    val richness = smooth((saturation(paper) - 14) / 64)
    val lighter = mix(mix(paper, white, .25), family(1.0), .72 * richness)
    val deeper = mix(mix(paper, black, .19), family(-1.0), .69 * richness)
    val accent = mix(boost(first, 1.23 + .15 * solid), lighter, simple)
    val sibling = mix(mix(mix(paper, second, .32), boost(second, 1.9), solid), deeper, simple)
    val wash = .22 + .28 * simple
    val colours = listOf(paper, mix(paper, sibling, wash), mix(paper, accent, .09), mix(paper, accent, wash))
    val dark = relativeLuminance(paper) < .18
    val text = if (dark) mix(white, paper, .045) else mix(black, paper, .085)
    val primary = labToLch(paper.toLab())
    return FocusInkPalette(
        dark = dark,
        mono = groups.all { saturation(it) < 14 },
        primaryHue = primary[2],
        primaryChroma = primary[1],
        area = colours.map { it.toLab() },
        cum = doubleArrayOf(.28, .53, .76),
        accent = accent.toLab(),
        base = paper,
        paper = paper,
        lyricActive = text,
        lyricRest = mix(text, paper, .12),
        title = text,
        dim = mix(text, paper, .16),
        pigment = accent,
        pigmentRim = sibling,
        small = source.small32,
        band = gaussianBlur(source.small32, 32, 32, 3.0),
        solid = solid.toFloat(),
    )
}

private val white = doubleArrayOf(1.0, .99, .965)
private val black = doubleArrayOf(.025, .035, .055)

private fun smooth(t: Double) = sstep(0.0, 1.0, t)
private fun mix(a: Rgb, b: Rgb, t: Double) = DoubleArray(3) { a[it] + (b[it] - a[it]) * t }
private fun saturation(a: Rgb) = (a.max() - a.min()) * 255
private fun luma(a: Rgb) = .28 * a[0] + .61 * a[1] + .11 * a[2]

private fun boost(a: Rgb, scale: Double): Rgb {
    val l = luma(a)
    return DoubleArray(3) { (l + (a[it] - l) * scale).coerceIn(0.0, 1.0) }
}

private fun distance2(a: Rgb, b: Rgb, bias: Double = 0.0): Double {
    val r = a[0] - b[0] - bias
    val g = a[1] - b[1] - bias
    val blue = a[2] - b[2] - bias
    return (r * r + g * g + blue * blue) * 255 * 255
}

private fun chromatic(a: Rgb, b: Rgb) = sqrt(distance2(a, b, luma(a) - luma(b)))
