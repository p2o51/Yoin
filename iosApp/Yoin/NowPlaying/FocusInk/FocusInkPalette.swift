import Foundation

/*
 * Focus v15's colours, once per track (Android FocusInkPalette.kt, the prototype's `palette()` and `palTarget()`):
 * k-means (7) on the cover at 40×40 in OKLab; the most chromatic big cluster is the primary, three more inks are
 * picked by share × chroma, at least 22° of hue (or 0.2 of lightness) apart; their lightness ORDER is kept and they
 * are placed in a band the lyrics read on (light .81–.93, dark .33–.50). The accent ink is the cover's primary at
 * the far end of the tone scale. Text, paper and pigment roles come off the primary hue. Same arithmetic, in the
 * same order, as Android (palette parity: FocusInkPaletteTests).
 */

/// What Focus reads off one cover.
struct FocusInkSource: Sendable {
    static let sampleSize = 40
    static let smallSize = 32

    /// 40×40 ARGB, row-major: the cover sampled bilinearly at each cell's centre (the prototype's `drawImage`).
    var sample40: [UInt32]
    /// 32×32 ARGB: the cover at 36² with 2 px cut off each side, Gaussian-blurred (σ 1.2 px).
    var small32: [UInt32]
    /// Mean relative luminance of the cover's top 8 % (the status bar's scrim and icons).
    var topLuminance: Float

    /// Reads `pixels` (ARGB 0xAARRGGBB, `width` × `height`). Nil when there is nothing to read.
    static func from(pixels: [UInt32], width: Int, height: Int) -> FocusInkSource? {
        guard width > 0, height > 0, pixels.count >= width * height else { return nil }
        let w = Float(width), h = Float(height)
        let sample = focusBilinearResample(pixels, width, height, 0, 0, w, h, sampleSize, sampleSize)
        let s36 = focusBilinearResample(pixels, width, height, 0, 0, w, h, 36, 36)
        let blurred = focusGaussianBlur(s36, 36, 36, 1.2)
        let small = (0..<(smallSize * smallSize)).map { i in blurred[(i / smallSize + 2) * 36 + (i % smallSize + 2)] }
        let stripH = max(1, Int(Double(height) * 0.08))
        let top = focusBilinearResample(pixels, width, height, 0, 0, Float(width), Float(stripH), 16, 2)
        let topLum = top.reduce(0.0) { $0 + FocusInkColor.relativeLuminance(FocusInkColor.argbToRgb($1)) } / Double(top.count)
        return FocusInkSource(sample40: sample, small32: small, topLuminance: Float(topLum))
    }
}

/// A cover's palette for one theme (the prototype's `palette(key, dark)` + `palTarget`).
struct FocusInkPalette: Sendable {
    var dark: Bool
    /// No colour worth the name (max cluster chroma < .04).
    var mono: Bool
    var primaryHue: Double
    var primaryChroma: Double
    /// The pool's four inks in OKLab, biggest share first.
    var area: [[Double]]
    /// Cumulative shares of the first three inks (the pool's band edges).
    var cum: [Double]
    /// The accent ink, OKLab.
    var accent: [Double]
    var base: FocusRgb
    var paper: FocusRgb
    var lyricActive: FocusRgb
    var lyricRest: FocusRgb
    var title: FocusRgb
    var dim: FocusRgb
    var pigment: FocusRgb
    var pigmentRim: FocusRgb
    /// 32×32 ARGB: the blurred cover and the same pressed into the band.
    var small: [UInt32]
    var band: [UInt32]
    /// How much the cover is one plain paper (0…1): its print keeps its edges, its pool less grain.
    var solid: Float = 0

    /// The paper the words turn to over deep ink (v14 adapt).
    var inverse: FocusRgb { dark ? base : paper }

    /// Light theme: the pool's mean lightness (whiter paper under a black-and-white cover's black ink).
    var lightMean: Double { 0.872 + (mono ? 0.06 * min(1.0, FocusInkParams.acc * 2) : 0.0) }

    /// Dark theme: the pool's mean lightness.
    var darkMean: Double { FocusInkParams.darkL - (mono ? 0.12 * min(1.0, FocusInkParams.acc * 2) : 0.0) }

    /// The pool's colour over a cover that is under water (a track change).
    var water: FocusRgb {
        let l = FocusInkColor.labToLinear(area[0][0], area[0][1], area[0][2])
        return [FocusInkColor.linearToSrgb(l[0]), FocusInkColor.linearToSrgb(l[1]), FocusInkColor.linearToSrgb(l[2])]
    }
}

final class FocusInkCluster {
    let lab: [Double]
    let lch: [Double]
    let n: Double
    init(lab: [Double], lch: [Double], n: Double) {
        self.lab = lab
        self.lch = lch
        self.n = n
    }
}

/// Kotlin's stable `sortedBy` / `sortedByDescending`.
func focusStableSorted<T>(_ xs: [T], descending: Bool = false, by key: (T) -> Double) -> [T] {
    xs.enumerated().sorted { a, b in
        let ka = key(a.element), kb = key(b.element)
        if ka != kb { return descending ? ka > kb : ka < kb }
        return a.offset < b.offset
    }.map(\.element)
}

/// The prototype's k-means: farthest-point seeding from the middle pixel, 10 rounds, clusters over 1 %.
func focusKmeans(_ pts: [[Double]], _ k: Int) -> [FocusInkCluster] {
    func d2(_ p: [Double], _ c: [Double]) -> Double {
        let x = p[0] - c[0], y = p[1] - c[1], z = p[2] - c[2]
        return x * x + y * y + z * z
    }
    var centres = [pts[pts.count / 2]]
    while centres.count < k {
        var best: [Double]?
        var bd = -1.0
        for p in pts {
            var d = Double.infinity
            for c in centres { d = min(d, d2(p, c)) }
            if d > bd {
                bd = d
                best = p
            }
        }
        centres.append(best!)
    }
    var cnt = [Int](repeating: 0, count: k)
    for _ in 0..<10 {
        var s = [[Double]](repeating: [0, 0, 0], count: k)
        cnt = [Int](repeating: 0, count: k)
        for p in pts {
            var bi = 0
            var bd = Double.infinity
            for (i, c) in centres.enumerated() {
                let d = d2(p, c)
                if d < bd {
                    bd = d
                    bi = i
                }
            }
            s[bi][0] += p[0]
            s[bi][1] += p[1]
            s[bi][2] += p[2]
            cnt[bi] += 1
        }
        for i in 0..<k where cnt[i] > 0 {
            centres[i] = [s[i][0] / Double(cnt[i]), s[i][1] / Double(cnt[i]), s[i][2] / Double(cnt[i])]
        }
    }
    return centres.enumerated()
        .map { i, c in FocusInkCluster(lab: c, lch: FocusInkColor.labToLch(c), n: Double(cnt[i]) / Double(pts.count)) }
        .filter { $0.n > 0.01 }
}

private final class FocusInk {
    let lch: [Double]
    let n: Double
    init(_ lch: [Double], _ n: Double) {
        self.lch = lch
        self.n = n
    }
}

/// Kotlin's `maxByOrNull`: the first element with the largest key.
func focusFirstMax<T>(_ xs: [T], _ key: (T) -> Double) -> T? {
    var best: T?
    var bk = -Double.infinity
    for x in xs {
        let k = key(x)
        if best == nil || k > bk {
            best = x
            bk = k
        }
    }
    return best
}

/// Focus v15's palette of `source` for the dark or light theme.
func focusInkPalette(_ source: FocusInkSource, dark: Bool) -> FocusInkPalette {
    typealias C = FocusInkColor
    let pts = source.sample40.map { C.toLab(C.argbToRgb($0)) }
    let cl = focusKmeans(pts, 7)
    let maxC = cl.map { $0.lch[1] * ($0.n > 0.02 ? 1.0 : 0.0) }.max() ?? 0
    let mono = maxC < 0.04
    let prim = focusFirstMax(cl.filter { $0.n > 0.04 }) { $0.lch[1] } ?? cl[0]
    let ranked = focusStableSorted(cl, descending: true) { $0.n * (0.25 + $0.lch[1] * 6) }
    var inks = [FocusInk(prim.lch, prim.n)]
    var picked = [prim]
    for q in ranked {
        if inks.count >= 4 { break }
        if picked.contains(where: { $0 === q }) { continue }
        let ok: Bool
        if mono {
            ok = inks.allSatisfy { abs($0.lch[0] - q.lch[0]) > 0.06 }
        } else {
            ok = inks.allSatisfy { C.hueDistance($0.lch[2], q.lch[2]) > 22 || abs($0.lch[0] - q.lch[0]) > 0.2 }
        }
        if ok {
            inks.append(FocusInk(q.lch, q.n))
            picked.append(q)
        }
    }
    let ph = prim.lch[2]
    let pc = prim.lch[1]
    let fill: [[Double]] = [[ph + 40, pc * 0.7], [ph - 35, pc * 0.6], [ph + 15, pc * 0.9]]
    while inks.count < 4 {
        let idx = inks.count - 1
        let f = idx >= 0 && idx < fill.count ? fill[idx] : fill[0]
        inks.append(FocusInk([prim.lch[0], mono ? pc : f[1], (f[0] + 360).truncatingRemainder(dividingBy: 360)], 0))
    }
    let byL = focusStableSorted(inks) { $0.lch[0] }
    let slots: [Double] = dark ? [0.33, 0.39, 0.44, 0.50] : [0.81, 0.85, 0.89, 0.93]
    let cMax = dark ? 0.13 : 0.10
    let cMin = mono ? 0.0 : (dark ? 0.05 : 0.04)
    let toned = byL.enumerated().map { i, q in C.lch(slots[i], min(cMax, max(cMin, q.lch[1])), q.lch[2]) }
    let base = dark ? C.lch(0.16, min(0.03, pc * 0.3), ph) : C.lch(0.965, min(0.014, pc * 0.15), ph)
    // The band version of the blurred cover (the cover's edge colours pressed into the readable band).
    let band = source.small32.map { px -> UInt32 in
        let l = C.labToLch(C.toLab(C.argbToRgb(px)))
        let lb = dark ? min(0.46, max(0.28, l[0] * 0.55)) : min(0.92, max(0.80, 0.78 + l[0] * 0.14))
        return C.toArgb(C.lch(lb, min(cMax * 0.8, l[1]), l[2]))
    }
    // Watercolour pigment: the most chromatic ink, yellow / olive held back (mud at mid lightness).
    let pg = focusFirstMax(inks.filter { $0.lch[1] > 0.03 }) {
        $0.lch[1] * ($0.lch[2] > 70 && $0.lch[2] < 118 ? 0.35 : 1.0) * (0.4 + min(1.0, $0.n * 4))
    }
    let pgH = pg?.lch[2] ?? ph
    let pgC = pg?.lch[1] ?? pc
    let lyrA, lyrR, title, dim, paper, pig, pigRim: FocusRgb
    if dark {
        lyrA = C.lch(0.93, min(0.10, pc * 0.9), ph)
        lyrR = C.lch(0.95, min(0.02, pc * 0.2), ph)
        title = C.lch(0.96, min(0.03, pc * 0.3), ph)
        dim = C.lch(0.84, min(0.03, pc * 0.3), ph)
        paper = C.lch(0.15, min(0.03, pc * 0.3), ph)
        pig = C.lch(0.72, min(0.15, max(0.07, pgC * 1.2)), pgH)
        pigRim = C.lch(0.84, min(0.12, max(0.06, pgC)), pgH)
    } else {
        lyrA = C.lch(0.37, min(0.15, pc * 1.2), ph)
        lyrR = C.lch(0.35, min(0.07, pc * 0.5), ph)
        title = C.lch(0.22, min(0.05, pc * 0.4), ph)
        dim = C.lch(0.36, min(0.04, pc * 0.3), ph)
        paper = C.lch(0.972, min(0.012, pc * 0.1), ph)
        pig = C.lch(0.66, min(0.16, max(0.08, pgC * 1.3)), pgH)
        pigRim = C.lch(0.50, min(0.15, max(0.07, pgC * 1.2)), pgH)
    }
    // v3: the toned inks by the share of the cover they cover (the pool keeps that balance).
    let byArea = focusStableSorted(inks.map { q in (toned[byL.firstIndex { $0 === q }!], max(0.1, q.n)) },
                                   descending: true) { $0.1 }
    let tot = byArea.reduce(0.0) { $0 + $1.1 }
    var acc = 0.0
    let cum = byArea.map { e -> Double in
        acc += e.1 / tot
        return acc
    }
    // v12 accent ink.
    func yellow(_ h: Double) -> Bool { h > 60 && h < 128 }
    let candA = focusFirstMax(cl.filter { $0.n > 0.03 && $0.lch[1] > 0.04 }) {
        $0.lch[1] * (0.4 + min(1.0, $0.n * 4)) * (yellow($0.lch[2]) ? 0.3 : 1.0)
    }
    let aH = candA?.lch[2] ?? ph
    let aC = candA?.lch[1] ?? pc
    let accInk = dark
        ? C.lch(mono ? 0.94 : 0.80, mono ? min(0.012, pc) : min(0.16, max(0.09, aC * 1.2)), aH)
        : C.lch(mono ? 0.20 : (yellow(aH) ? 0.66 : 0.40), mono ? min(0.012, pc) : min(0.17, max(0.10, aC * 1.3)), aH)
    return FocusInkPalette(
        dark: dark, mono: mono, primaryHue: ph, primaryChroma: pc,
        area: byArea.map { C.toLab($0.0) }, cum: [cum[0], cum[1], cum[2]], accent: C.toLab(accInk),
        base: base, paper: paper, lyricActive: lyrA, lyricRest: lyrR, title: title, dim: dim,
        pigment: pig, pigmentRim: pigRim, small: source.small32, band: band
    )
}

/// Samples the `sw` × `sh` window at (`sx`, `sy`) of `pixels` bilinearly at the centres of a `dw` × `dh` grid.
func focusBilinearResample(_ pixels: [UInt32], _ width: Int, _ height: Int, _ sx: Float, _ sy: Float,
                           _ sw: Float, _ sh: Float, _ dw: Int, _ dh: Int) -> [UInt32] {
    var out = [UInt32](repeating: 0, count: dw * dh)
    func px(_ x: Int, _ y: Int) -> UInt32 { pixels[min(max(y, 0), height - 1) * width + min(max(x, 0), width - 1)] }
    for gy in 0..<dh {
        let fy = sy + (Float(gy) + 0.5) * sh / Float(dh) - 0.5
        let y0 = Int(floor(fy))
        let ty = fy - Float(y0)
        for gx in 0..<dw {
            let fx = sx + (Float(gx) + 0.5) * sw / Float(dw) - 0.5
            let x0 = Int(floor(fx))
            let tx = fx - Float(x0)
            let a = px(x0, y0), b = px(x0 + 1, y0), c = px(x0, y0 + 1), d = px(x0 + 1, y0 + 1)
            func ch(_ shift: UInt32) -> UInt32 {
                let top = Float((a >> shift) & 0xFF) * (1 - tx) + Float((b >> shift) & 0xFF) * tx
                let bottom = Float((c >> shift) & 0xFF) * (1 - tx) + Float((d >> shift) & 0xFF) * tx
                return UInt32(min(max(Int(top * (1 - ty) + bottom * ty + 0.5), 0), 255))
            }
            out[gy * dw + gx] = 0xFF00_0000 | (ch(16) << 16) | (ch(8) << 8) | ch(0)
        }
    }
    return out
}

/// A separable Gaussian blur of `pixels` (`w` × `h` ARGB, opaque), edges clamped.
func focusGaussianBlur(_ pixels: [UInt32], _ w: Int, _ h: Int, _ sigma: Double) -> [UInt32] {
    let r = Int(ceil(sigma * 3))
    let k = (0...(2 * r)).map { exp(-Double(($0 - r) * ($0 - r)) / (2 * sigma * sigma)) }
    let ks = k.reduce(0, +)
    func pass(_ src: [UInt32], _ horizontal: Bool) -> [UInt32] {
        (0..<(w * h)).map { i in
            let x = i % w, y = i / w
            var cr = 0.0, cg = 0.0, cb = 0.0
            for j in -r...r {
                let p = horizontal ? src[y * w + min(max(x + j, 0), w - 1)] : src[min(max(y + j, 0), h - 1) * w + x]
                let wt = k[j + r]
                cr += Double((p >> 16) & 0xFF) * wt
                cg += Double((p >> 8) & 0xFF) * wt
                cb += Double(p & 0xFF) * wt
            }
            func q(_ v: Double) -> UInt32 { UInt32(min(max(Int(v / ks + 0.5), 0), 255)) }
            return 0xFF00_0000 | (q(cr) << 16) | (q(cg) << 8) | q(cb)
        }
    }
    return pass(pass(pixels, true), false)
}
