package com.gpo.yoin.ui.nowplaying.focusink

import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * OKLab / OKLCH, as the Focus v15 prototype does it (yoin-focus-v15.html, "colour"):
 * the same matrices as its shaders, so a colour picked here lands in the AGSL pool unchanged.
 * Pure Kotlin, JVM-tested (FocusInkPaletteTest).
 */

internal fun srgbToLinear(c: Double): Double = if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)

internal fun linearToSrgb(c: Double): Double {
    val v = c.coerceIn(0.0, 1.0)
    return if (v <= 0.0031308) 12.92 * v else 1.055 * v.pow(1 / 2.4) - 0.055
}

/** sRGB 0..1 → OKLab (L, a, b). */
internal fun rgbToLab(r: Double, g: Double, b: Double): DoubleArray {
    val lr = srgbToLinear(r)
    val lg = srgbToLinear(g)
    val lb = srgbToLinear(b)
    val l = cbrt(0.4122214708 * lr + 0.5363325363 * lg + 0.0514459929 * lb)
    val m = cbrt(0.2119034982 * lr + 0.6806995451 * lg + 0.1073969566 * lb)
    val s = cbrt(0.0883024619 * lr + 0.2817188376 * lg + 0.6299787005 * lb)
    return doubleArrayOf(
        0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
        1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
        0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
    )
}

/** OKLab → linear sRGB (may fall outside 0..1). */
internal fun labToLinear(L: Double, a: Double, b: Double): DoubleArray {
    val l = (L + 0.3963377774 * a + 0.2158037573 * b).pow(3)
    val m = (L - 0.1055613458 * a - 0.0638541728 * b).pow(3)
    val s = (L - 0.0894841775 * a - 1.2914855480 * b).pow(3)
    return doubleArrayOf(
        4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
        -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
        -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s,
    )
}

/** OKLab → OKLCH (L, C, h in degrees 0..360). */
internal fun labToLch(lab: DoubleArray): DoubleArray =
    doubleArrayOf(lab[0], hypot(lab[1], lab[2]), (Math.toDegrees(atan2(lab[2], lab[1])) + 360.0) % 360.0)

/** An sRGB colour (0..1 each) as a 3-vector; the prototype's `[r, g, b]`. */
typealias Rgb = DoubleArray

/**
 * The prototype's `lch(L, C, h)`: the colour at that lightness and hue with its chroma bisected
 * down until it fits sRGB, then gamma-encoded.
 */
internal fun lch(L: Double, C: Double, h: Double): Rgb {
    val hr = Math.toRadians(h)
    fun inGamut(c: Double) = labToLinear(L, c * cos(hr), c * sin(hr)).all { it >= -0.0005 && it <= 1.0005 }
    var chroma = C
    if (!inGamut(chroma)) {
        var lo = 0.0
        var hi = chroma
        repeat(18) {
            val mid = (lo + hi) / 2
            if (inGamut(mid)) lo = mid else hi = mid
        }
        chroma = lo
    }
    val lin = labToLinear(L, chroma * cos(hr), chroma * sin(hr))
    return doubleArrayOf(linearToSrgb(lin[0]), linearToSrgb(lin[1]), linearToSrgb(lin[2]))
}

internal fun Rgb.toLab(): DoubleArray = rgbToLab(this[0], this[1], this[2])

/** OKLab → sRGB keeping L and giving up chroma until it fits (the shader's lab2srgb). */
internal fun labToRgb(lab: DoubleArray): Rgb {
    var a = lab[1]
    var b = lab[2]
    var c = labToLinear(lab[0], a, b)
    for (i in 0 until 7) {
        if (c.all { it >= -0.003 && it <= 1.003 }) break
        a *= 0.8
        b *= 0.8
        c = labToLinear(lab[0], a, b)
    }
    return doubleArrayOf(linearToSrgb(c[0]), linearToSrgb(c[1]), linearToSrgb(c[2]))
}

internal fun hueDistance(a: Double, b: Double): Double {
    val d = kotlin.math.abs(a - b) % 360.0
    return if (d > 180.0) 360.0 - d else d
}

internal fun relativeLuminance(c: Rgb): Double =
    0.2126 * srgbToLinear(c[0]) + 0.7152 * srgbToLinear(c[1]) + 0.0722 * srgbToLinear(c[2])

/** WCAG contrast between two sRGB colours. */
internal fun contrastRatio(a: Rgb, b: Rgb): Double {
    val x = relativeLuminance(a)
    val y = relativeLuminance(b)
    return (max(x, y) + 0.05) / (min(x, y) + 0.05)
}

internal fun Rgb.toArgb(): Int {
    fun ch(v: Double) = (v.coerceIn(0.0, 1.0) * 255.0 + 0.5).toInt()
    return (0xFF shl 24) or (ch(this[0]) shl 16) or (ch(this[1]) shl 8) or ch(this[2])
}

internal fun argbToRgb(c: Int): Rgb =
    doubleArrayOf(((c shr 16) and 0xFF) / 255.0, ((c shr 8) and 0xFF) / 255.0, (c and 0xFF) / 255.0)
