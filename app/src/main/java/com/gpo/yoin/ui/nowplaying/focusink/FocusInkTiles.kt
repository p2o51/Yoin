package com.gpo.yoin.ui.nowplaying.focusink

import kotlin.math.floor

/*
 * The paper's static texture, baked once instead of hashed per pixel per frame (the composite read
 * ~10 hashes per pixel for it; now two texture reads). Same formulas as the prototype's blit pass,
 * with the value-noise lattice made periodic so the tiles repeat without a seam. Pure Kotlin.
 */

/** Size of the grain tile in device pixels (sampled 1:1, repeated). */
const val GrainTileSize = 128

/** Size of the granulation tile in texels; it covers [GranTileDp] dp and repeats. */
const val GranTileSize = 256

/** 72 dp = 30 cells of the 2.4 dp lattice and 80 of the 0.9 dp one: both repeat inside it. */
const val GranTileDp = 72.0

private fun fract(x: Double) = x - floor(x)

private fun hash12(x: Double, y: Double): Double {
    var a = fract(x * .1031)
    var b = fract(y * .1031)
    var c = fract(x * .1031)
    val d = a * (b + 33.33) + b * (c + 33.33) + c * (a + 33.33)
    a += d
    b += d
    c += d
    return fract((a + b) * c)
}

/** Value noise on a lattice that repeats every [period] cells. */
private fun vnPeriodic(x: Double, y: Double, period: Int): Double {
    val ix = floor(x)
    val iy = floor(y)
    val fx = x - ix
    val fy = y - iy
    val ux = fx * fx * (3 - 2 * fx)
    val uy = fy * fy * (3 - 2 * fy)
    fun h(i: Double, j: Double) = hash12(Math.floorMod(i.toInt(), period).toDouble(), Math.floorMod(j.toInt(), period).toDouble())
    val a = h(ix, iy)
    val b = h(ix + 1, iy)
    val c = h(ix, iy + 1)
    val d = h(ix + 1, iy + 1)
    return (a + (b - a) * ux) + ((c + (d - c) * ux) - (a + (b - a) * ux)) * uy
}

/** Per-pixel paper grain: triangular noise in −1..1, stored as R = (g + 1) / 2 (opaque ARGB). */
fun focusGrainTile(): IntArray = IntArray(GrainTileSize * GrainTileSize) { i ->
    val x = (i % GrainTileSize).toDouble()
    val y = (i / GrainTileSize).toDouble()
    val g = hash12(x, y) + hash12(x + 71.7, y + 71.7) - 1
    val v = ((g + 1) / 2 * 255 + 0.5).toInt().coerceIn(0, 255)
    (0xFF shl 24) or (v shl 16) or (v shl 8) or v
}

/**
 * The granulation pattern T (the paper's valleys) over [GranTileDp] dp: vn(d / 2.4) · .55 +
 * vn(d / .9 + 7) · .45 − .5, stored as R = T + .5.
 */
fun focusGranTile(): IntArray = IntArray(GranTileSize * GranTileSize) { i ->
    val dx = ((i % GranTileSize) + 0.5) / GranTileSize * GranTileDp
    val dy = ((i / GranTileSize) + 0.5) / GranTileSize * GranTileDp
    val t = vnPeriodic(dx / 2.4, dy / 2.4, 30) * .55 + vnPeriodic(dx / .9 + 7, dy / .9 + 7, 80) * .45 - .5
    val v = ((t + .5) * 255 + 0.5).toInt().coerceIn(0, 255)
    (0xFF shl 24) or (v shl 16) or (v shl 8) or v
}
