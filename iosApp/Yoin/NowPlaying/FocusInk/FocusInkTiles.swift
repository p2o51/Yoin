import Foundation

/*
 * The paper's static texture, baked once instead of hashed per pixel per frame (Android FocusInkTiles.kt): the same
 * formulas as the prototype's blit pass, the value-noise lattice made periodic so the tiles repeat without a seam.
 * Single channel (R8): the renderer uploads them as r8Unorm textures.
 */

/// Size of the grain tile in device pixels (read 1:1, repeated).
let focusGrainTileSize = 128
/// Size of the granulation tile in texels; it covers `focusGranTileDp` points and repeats.
let focusGranTileSize = 256
/// 72 pt = 30 cells of the 2.4 pt lattice and 80 of the 0.9 pt one: both repeat inside it.
let focusGranTileDp = 72.0

private func fract(_ x: Double) -> Double { x - floor(x) }

private func hash12(_ x: Double, _ y: Double) -> Double {
    var a = fract(x * 0.1031)
    var b = fract(y * 0.1031)
    var c = fract(x * 0.1031)
    let d = a * (b + 33.33) + b * (c + 33.33) + c * (a + 33.33)
    a += d
    b += d
    c += d
    return fract((a + b) * c)
}

/// Value noise on a lattice that repeats every `period` cells.
private func vnPeriodic(_ x: Double, _ y: Double, _ period: Int) -> Double {
    let ix = floor(x), iy = floor(y)
    let fx = x - ix, fy = y - iy
    let ux = fx * fx * (3 - 2 * fx)
    let uy = fy * fy * (3 - 2 * fy)
    func mod(_ v: Double) -> Double {
        let i = Int(v) % period
        return Double(i < 0 ? i + period : i)
    }
    func h(_ i: Double, _ j: Double) -> Double { hash12(mod(i), mod(j)) }
    let a = h(ix, iy), b = h(ix + 1, iy), c = h(ix, iy + 1), d = h(ix + 1, iy + 1)
    return (a + (b - a) * ux) + ((c + (d - c) * ux) - (a + (b - a) * ux)) * uy
}

/// Per-pixel paper grain: triangular noise in −1…1, stored as (g + 1) / 2.
func focusGrainTile() -> [UInt8] {
    let n = focusGrainTileSize
    return (0..<(n * n)).map { i in
        let x = Double(i % n), y = Double(i / n)
        let g = hash12(x, y) + hash12(x + 71.7, y + 71.7) - 1
        return UInt8(min(max(Int((g + 1) / 2 * 255 + 0.5), 0), 255))
    }
}

/// The granulation pattern T (the paper's valleys) over `focusGranTileDp` points: vn(d / 2.4) · .55 +
/// vn(d / .9 + 7) · .45 − .5, stored as T + .5.
func focusGranTile() -> [UInt8] {
    let n = focusGranTileSize
    return (0..<(n * n)).map { i in
        let dx = (Double(i % n) + 0.5) / Double(n) * focusGranTileDp
        let dy = (Double(i / n) + 0.5) / Double(n) * focusGranTileDp
        let t = vnPeriodic(dx / 2.4, dy / 2.4, 30) * 0.55 + vnPeriodic(dx / 0.9 + 7, dy / 0.9 + 7, 80) * 0.45 - 0.5
        return UInt8(min(max(Int((t + 0.5) * 255 + 0.5), 0), 255))
    }
}
