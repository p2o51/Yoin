import Foundation

/*
 * A cover printed with white or black bars round its picture (a frame, a letterbox), after Android FocusCoverMatte.kt:
 * dissolving in Focus the bars bled into the pool as white smears, and white became one of its inks. Focus shows the
 * picture inside them. Read once per cover, off the main thread; the app's own cover keeps its bars, so the way in and
 * out eases them off and on again with the melt.
 *
 * Bars are taken only where they are plain: near-uniform white or black from the edge, the same on the opposite side,
 * then a clear step into a picture that isn't that colour itself. A white-paper design, a solid cover, one light side:
 * left as they are.
 */

/// The bars' depths as shares of the cover's width / height, up to where the picture is clean of them.
struct FocusCoverMatte: Equatable, Sendable {
    var left: Float
    var top: Float
    var right: Float
    var bottom: Float

    static let none = FocusCoverMatte(left: 0, top: 0, right: 0, bottom: 0)

    var isNone: Bool { left <= 0 && top <= 0 && right <= 0 && bottom <= 0 }

    /// Too wide to crop away: the cover's edges stand inside the bars instead.
    var wide: Bool { max(left, right, top, bottom) > focusThinMatte }

    /// The picture inside the bars (uv: x, y, w, h).
    var picture: [Float] { [left, top, 1 - left - right, 1 - top - bottom] }

    /// What a settled Focus shows of the cover (uv: x, y, w, h): the picture; past thin bars its middle, undistorted.
    var window: [Float] {
        let p = picture
        if wide { return p }
        let s = min(p[2], p[3])
        return [p[0] + (p[2] - s) / 2, p[1] + (p[3] - s) / 2, s, s]
    }

    /// How far the cover's rect draws in on each side (left, top, right, bottom): wide bars only.
    var inset: [Float] { wide ? [left, top, right, bottom] : [0, 0, 0, 0] }
}

/// Bars up to this share of a side are cropped away, the picture filling the cover's own rect.
let focusThinMatte: Float = 0.06
/// The wide bars' edges dissolve over this share of the picture's shorter side.
let focusMatteFeather: Float = 0.24
/// Deeper than this a side is no bar any more; a frame on all four sides is a design sooner.
private let maxBar: Float = 0.30
private let maxFrame: Float = 0.20
/// An inset this deep has its edge dissolving in full.
private let matteEdgeFull: Float = 0.04

/// `r` (points: x, y, w, h) with `inset`'s share `k` of it taken off each side.
func focusMatteRect(_ r: [Float], _ inset: [Float], _ k: Float) -> [Float] {
    if k <= 0 || inset.allSatisfy({ $0 == 0 }) { return r }
    return [
        r[0] + r[2] * inset[0] * k, r[1] + r[3] * inset[1] * k,
        r[2] * (1 - (inset[0] + inset[2]) * k), r[3] * (1 - (inset[1] + inset[3]) * k),
    ]
}

/// Where the cover pass samples the cover: uv → x + u·w, y + v·h ([0]…[3]), kept inside [4]…[7] (x0, y0, x1, y1).
/// `k`: how far the bars are off (the melt); `inset`: what the shared rect gives up just now (its own cover's bars, or
/// on the way from the last one's), so a picture under a moving edge stays where it is.
func focusMatteSampling(_ matte: FocusCoverMatte, _ inset: [Float], _ k: Float) -> [Float] {
    let r = focusMatteRect([0, 0, 1, 1], inset, k)
    if matte.isNone || k <= 0 { return r + [0, 0, 1, 1] }
    let w = matte.window
    let x0 = w[0] * k, y0 = w[1] * k
    let x1 = 1 - (1 - w[0] - w[2]) * k, y1 = 1 - (1 - w[1] - w[3]) * k
    if matte.wide { return r + [x0, y0, x1, y1] }
    return [x0 + r[0] * (x1 - x0), y0 + r[1] * (y1 - y0), r[2] * (x1 - x0), r[3] * (y1 - y0), x0, y0, x1, y1]
}

extension FocusInkLayout {
    /// The layout with the edges that drew in off wide bars dissolving too, `share` of the layout's side depth.
    func withMatte(_ inset: [Float], _ k: Float, _ share: Float) -> FocusInkLayout {
        if k <= 0 || inset.allSatisfy({ $0 == 0 }) { return self }
        let on = inset.map { min(max($0 * k / matteEdgeFull, 0), 1) }
        var out = self
        out.edges = (0..<4).map { max(edges[$0], on[$0] * share) }
        out.far = (0..<4).map { far[$0] * (1 - on[$0]) }
        return out
    }
}

/// `argb` with the bars painted over by the picture's nearest pixels: its blurred copies then hold none of them.
func focusMatteFilled(_ argb: [UInt32], _ w: Int, _ h: Int, _ matte: FocusCoverMatte) -> [UInt32] {
    if matte.isNone { return argb }
    let x0 = Int(matte.left * Float(w)), x1 = w - 1 - Int(matte.right * Float(w))
    let y0 = Int(matte.top * Float(h)), y1 = h - 1 - Int(matte.bottom * Float(h))
    var out = argb
    for y in 0..<h {
        let row = min(max(y, y0), y1) * w
        for x in 0..<w { out[y * w + x] = argb[row + min(max(x, x0), x1)] }
    }
    return out
}

/// Reads `argb` (`w` × `h`) for bars. `.none` whenever it isn't plain.
func focusCoverMatte(_ argb: [UInt32], _ w: Int, _ h: Int) -> FocusCoverMatte {
    guard w >= 32, h >= 32, argb.count >= w * h else { return .none }
    return argb.withUnsafeBufferPointer { MatteReader(px: $0, w: w, h: h).read() }
}

/// One side's bar: its colour, its depth, and the depth where the picture is clean of it (shares).
private struct MatteBar {
    var light: Bool
    var rgb: [Int]
    var depth: Float
    var clean: Float

    func like(_ b: MatteBar) -> Bool { light == b.light && (0..<3).allSatisfy { abs(rgb[$0] - b.rgb[$0]) <= 14 } }
    // White takes more noise (and paper is rarely pure); black is quiet, and dark pictures stand close to it.
    var tolerance: Int { light ? 20 : 12 }
    var step: Int { light ? 36 : 24 }
}

private struct MatteReader {
    enum Side: Int, CaseIterable {
        case left, top, right, bottom
        var upright: Bool { self == .left || self == .right }
    }

    let px: UnsafeBufferPointer<UInt32>
    let w: Int
    let h: Int
    static let along = 160
    /// The share of the line inside the bar that must have left its colour: plainly on one side, at least partly on the other.
    static let stepClear: Float = 0.7
    static let stepWeak: Float = 0.35
    /// At most this share of the picture may be the bar's colour itself.
    static let pictureOwn: Float = 0.4

    func read() -> FocusCoverMatte {
        let bars = Side.allCases.map(readBar)
        let steps = Side.allCases.map { s in bars[s.rawValue].map { step(s, $0, bars) } ?? 0 }
        let framed = bars.allSatisfy { b in b.map { $0.like(bars[0] ?? $0) } ?? false } && steps.allSatisfy { $0 >= Self.stepWeak }
        func pair(_ a: Int, _ b: Int) -> Bool {
            guard let p = bars[a], let q = bars[b], p.like(q), max(steps[a], steps[b]) >= Self.stepClear,
                  min(steps[a], steps[b]) >= Self.stepWeak else { return false }
            let lo = min(p.depth, q.depth), hi = max(p.depth, q.depth)
            // a frame may stand deeper at its foot (an instant print); two bars alone are a letterbox's, even
            return hi - lo <= 0.01 || lo >= hi * (framed ? 0.25 : 0.6)
        }
        let sides = pair(0, 2), ends = pair(1, 3)
        if !sides && !ends { return .none }
        let m = FocusCoverMatte(left: sides ? bars[0]!.clean : 0, top: ends ? bars[1]!.clean : 0,
                                right: sides ? bars[2]!.clean : 0, bottom: ends ? bars[3]!.clean : 0)
        if max(m.left, m.right, m.top, m.bottom) > (sides && ends ? maxFrame : maxBar) { return .none }
        return goesOn(m, bars[sides ? 0 : 1]!) ? .none : m
    }

    func off(_ p: UInt32, _ rgb: [Int]) -> Int {
        max(abs(Int(p >> 16 & 0xFF) - rgb[0]), abs(Int(p >> 8 & 0xFF) - rgb[1]), abs(Int(p & 0xFF) - rgb[2]))
    }

    /// The pixel `d` in from `side`, at `t` (0…1) along it.
    func at(_ side: Side, _ d: Int, _ t: Float) -> UInt32 {
        let along = side.upright ? h : w
        let i = min(max(Int(t * Float(along)), 0), along - 1)
        switch side {
        case .left: return px[i * w + d]
        case .right: return px[i * w + w - 1 - d]
        case .top: return px[d * w + i]
        case .bottom: return px[(h - 1 - d) * w + i]
        }
    }

    func shareAlong(_ from: Float = 0, _ to: Float = 1, _ hit: (Float) -> Bool) -> Float {
        var n = 0
        for i in 0..<Self.along where hit(from + (to - from) * (Float(i) + 0.5) / Float(Self.along)) { n += 1 }
        return Float(n) / Float(Self.along)
    }

    func readBar(_ side: Side) -> MatteBar? {
        let size = side.upright ? w : h
        let n = Self.along
        let rim = (0..<(3 * n)).map { at(side, $0 / n, (Float($0 % n) + 0.5) / Float(n)) }
        let rgb = [16, 8, 0].map { s in rim.map { Int($0 >> UInt32(s) & 0xFF) }.sorted()[rim.count / 2] }
        let light = rgb.min()! >= 200 && rgb.max()! - rgb.min()! <= 28
        if !light && rgb.max()! > 44 { return nil }
        var bar = MatteBar(light: light, rgb: rgb, depth: 0, clean: 0)
        let limit = Int(Float(size) * maxBar) + 1
        var d = 0
        while d <= limit, shareAlong(0, 1, { off(at(side, d, $0), rgb) <= bar.tolerance }) >= 0.97 { d += 1 }
        if d < 2 || d > limit { return nil }
        // The picture is clean once most of the line has left the bar's colour for good: past a soft edge, and past
        // the ringing a JPEG block leaves on both sides of it.
        let reach = d + max(8, Int(Float(size) * 0.015))
        var clean = d
        while clean < reach, shareAlong(0, 1, { off(at(side, clean, $0), rgb) > bar.step }) < Self.stepWeak { clean += 1 }
        if clean >= reach { return nil }
        // A soft edge (a scaled cover's) carries the bar's colour a few pixels on, thinner and thinner: past those too.
        func far(_ i: Int) -> Float {
            var sum = 0
            for j in 0..<n { sum += off(at(side, i, (Float(j) + 0.5) / Float(n)), rgb) }
            return Float(sum) / Float(n)
        }
        let soft = clean + max(6, size / 100)
        while clean < soft, far(clean) < 0.96 * (1...4).map({ far(clean + $0) }).max()! { clean += 1 }
        bar.depth = Float(d) / Float(size)
        bar.clean = Float(clean + 2) / Float(size)
        return bar
    }

    /// How much of the line just inside `bar` has left its colour, and still has a little further in (0…1).
    func step(_ side: Side, _ bar: MatteBar, _ bars: [MatteBar?]) -> Float {
        let size = side.upright ? w : h
        // along the picture only: the frame's other sides cross this line at its ends
        let first = side.upright ? 1 : 0
        let a = bars[first]?.clean ?? 0
        let b = 1 - (bars[first + 2]?.clean ?? 0)
        return [Float(0), 0.02, 0.05].map { further in
            let d = min(Int((bar.clean + further) * Float(size)), size / 2)
            return shareAlong(a, b) { off(at(side, d, $0), bar.rgb) > bar.step }
        }.min()!
    }

    /// The bars' colour goes on inside: paper, not a matte.
    func goesOn(_ m: FocusCoverMatte, _ bar: MatteBar) -> Bool {
        let p = m.picture
        var own = 0
        for i in 0..<(48 * 48) {
            let x = min(max(Int((p[0] + p[2] * (Float(i % 48) + 0.5) / 48) * Float(w)), 0), w - 1)
            let y = min(max(Int((p[1] + p[3] * (Float(i / 48) + 0.5) / 48) * Float(h)), 0), h - 1)
            if off(px[y * w + x], bar.rgb) <= bar.tolerance { own += 1 }
        }
        return Float(own) > Self.pictureOwn * 48 * 48
    }
}
