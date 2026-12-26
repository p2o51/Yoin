import CoreGraphics
import Vision

/*
 * Where a dissolving right edge stands on wide layouts (Android FocusInkSubjects.kt, YOI-65): the dissolve is a narrow
 * band at the cover's outer edge; the cover's faces (Vision here, read once per cover) and its column detail only shift
 * where that band sits, so a face near the edge is kept whole rather than cut.
 */

/// A face on the cover (uv, 0…1 of the cover's width / height): its centre and half its width.
struct FocusFace: Equatable, Sendable {
    var cx: Float
    var cy: Float
    var halfW: Float
}

/// What the stage knows of a cover's subjects. `columns`: detail per column, mean 1 (empty: unknown).
struct FocusCoverSubjects: Equatable, Sendable {
    var faces: [FocusFace] = []
    var columns: [Float] = []
    static let none = FocusCoverSubjects()
}

/// Where a dissolving right edge stands (`k`, a share of the cover's width), how wide its band and wander are (`f`, ×
/// the layout's), and the bottom edge's dissolve depth (`bottom`, a share of the height; NaN: the layout's own).
struct FocusCoverCut: Equatable, Sendable {
    var k: Float = 1
    var f: Float = 1
    var bottom: Float = .nan
    static let full = FocusCoverCut()
}

/// The wide layouts' dissolve band: this share of the cover's width (right) / height (bottom).
let focusWideBand: Float = 0.11
/// At least this share of the cover stays fully clear (no dissolve at all) on wide layouts.
let focusWideClear: Float = 0.85
/// The band's edge by default (the dissolve runs from here less the band to about the rect's edge).
let focusCutDefault: Float = focusWideClear + focusWideBand

/// Only widen the wash where the enlarged tablet print extends into the lyric column.
func focusRightBand(_ subjects: FocusCoverSubjects, lyricLeft: Float, side: Float, edge: Float) -> Float {
    if !lyricLeft.isFinite || side <= lyricLeft || side <= 0 { return focusWideBand }
    let overlap = 1 - lyricLeft / side
    let faceEnd = subjects.faces.map { $0.cx + $0.halfW }.max() ?? 0
    return min(max(min(focusWideBand + overlap, edge - faceEnd), focusWideBand), 0.36)
}

/// The cover's opacity at `x` (share of its width) for a right edge at `k` with a dissolve `sD` deep (the cover pass's profile).
func focusCutAlpha(_ x: Float, _ k: Float, _ sD: Float) -> Float {
    let v = min(max(((k - x) / sD + 0.5) / 1.5, 0), 1)
    return v * v * (3 - 2 * v)
}

/// Where the narrow band stands for a cover with `subjects`: from the default up to the rect's edge (never left of it:
/// the clear share is kept), shifted off a face that would sit in it and toward a quiet stretch.
func focusCoverCut(_ subjects: FocusCoverSubjects, band: Float = focusWideBand) -> FocusCoverCut {
    if band <= 0 { return .full }
    let faceWeight: Float = 3, detailWeight: Float = 0.6, shiftWeight: Float = 0.4
    let cols = subjects.columns
    let kMin = focusWideClear + band
    var best = kMin, bestCost = Float.greatestFiniteMagnitude
    var k = kMin
    while k <= 1.0001 {
        var cost: Float = 0
        for face in subjects.faces {
            let x0 = face.cx - face.halfW, x1 = face.cx + face.halfW
            var lo: Float = 1, hi: Float = 0
            for s in 0...12 {
                let a = focusCutAlpha(x0 + (x1 - x0) * Float(s) / 12, k, band)
                lo = min(lo, a)
                hi = max(hi, a)
            }
            cost += faceWeight * min(1 - lo, hi) * min(max(face.halfW / 0.06, 0.6), 1.6)
        }
        if !cols.isEmpty {
            var num: Float = 0, den: Float = 0
            for c in cols.indices {
                let a = focusCutAlpha((Float(c) + 0.5) / Float(cols.count), k, band)
                let amb = 4 * a * (1 - a)
                num += cols[c] * amb
                den += amb
            }
            if den > 1e-3 { cost += detailWeight * (num / den - 1) }
        }
        cost += shiftWeight * ((k - kMin) / band) * ((k - kMin) / band)
        if cost < bestCost - 1e-5 {
            bestCost = cost
            best = k
        }
        k += 0.005
    }
    return FocusCoverCut(k: best, f: 1)
}

/// The cover's detail per column (`n` columns, mean 1, lightly smoothed): luminance edge energy over the picture's
/// upper four fifths (its foot dissolves into the pool anyway).
func focusColumnDetail(_ argb: [UInt32], _ w: Int, _ h: Int, _ n: Int = 48) -> [Float] {
    if w < 3 || h < 3 || argb.count < w * h { return [] }
    let lum = argb.prefix(w * h).map { p -> Float in
        (Float(p >> 16 & 0xFF) * 0.299 + Float(p >> 8 & 0xFF) * 0.587 + Float(p & 0xFF) * 0.114) / 255
    }
    var raw = [Float](repeating: 0, count: n)
    for y in 1..<max(Int(Float(h) * 0.8), 2) {
        for x in 1..<w {
            let l = lum[y * w + x]
            raw[min(n - 1, x * n / w)] += abs(l - lum[y * w + x - 1]) + abs(l - lum[(y - 1) * w + x])
        }
    }
    let smooth = (0..<n).map { i -> Float in
        let span = raw[max(0, i - 2)...min(n - 1, i + 2)]
        return span.reduce(0, +) / Float(span.count)
    }
    let mean = smooth.reduce(0, +) / Float(n)
    return mean <= 1e-6 ? [] : smooth.map { $0 / mean }
}

/// The faces Vision finds on `image` (at most 8, the largest first). Slow: call it off the main thread, once per cover.
func focusCoverFaces(_ image: CGImage) -> [FocusFace] {
    let request = VNDetectFaceRectanglesRequest()
    do {
        try VNImageRequestHandler(cgImage: image, options: [:]).perform([request])
    } catch {
        FocusInkLog.log.info("Focus: no faces read, \(error.localizedDescription, privacy: .public)")
        return []
    }
    return (request.results ?? []).sorted { $0.boundingBox.width > $1.boundingBox.width }.prefix(8).map {
        // (Vision counts from the bottom)
        FocusFace(cx: Float($0.boundingBox.midX), cy: Float(1 - $0.boundingBox.midY), halfW: Float($0.boundingBox.width / 2))
    }
}
