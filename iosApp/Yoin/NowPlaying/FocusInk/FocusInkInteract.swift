import Foundation

/// One impulse: a short-lived velocity field in the pool (points, s). Android FocusImpulse.
final class FocusImpulse {
    /// 1 seek, 2 ripple, 3 push.
    let type: Int
    let x: Float
    let y: Float
    let seed: Float
    let life: Double
    // seek
    var a: Float = 0
    var b: Float = 0
    var dist: Float = 0
    var th: Float = 0
    var period: Double = 1
    var pushAt: Double = 0
    // ripple
    var c: Double = 0
    var lam: Double = 0
    var swing: Double = 0
    var damp: Double = 1
    var net: Double = 0
    var carryX: Double = 0
    var carryY: Double = 0
    // push
    var sg: Float = 0
    var total: Double = 0

    var t = 0.0

    init(type: Int, x: Float, y: Float, seed: Float, life: Double) {
        self.type = type
        self.x = x
        self.y = y
        self.seed = seed
        self.life = life
    }
}

/// What a seek did to the lyric lines: where they were, how far they go, and its own clock.
final class FocusSeekGlide {
    let from: [Int: Float]
    let fromCenter: [Int: Float]
    let dist: Float
    let period: Double
    let ghosts: [FocusLineState]
    var t = 0.0
    var done: Bool { t >= period + 0.05 }

    init(from: [Int: Float], fromCenter: [Int: Float], dist: Float, period: Double, ghosts: [FocusLineState]) {
        self.from = from
        self.fromCenter = fromCenter
        self.dist = dist
        self.period = period
        self.ghosts = ghosts
    }
}

/// The interactions (the focus-interact prototype; Android FocusInkInteractions): every one is a short-lived
/// velocity field in the pool; the pool as drawn last frame is carried along it and let go back into the pool's own
/// flow (FocusInk.metal's `impulses`). Plus the pool's pace while paused, and the seek's glide.
final class FocusInkInteractions {
    private var impulses: [FocusImpulse] = []
    /// A small seeded LCG (Android uses java.util.Random(7); the exact seeds don't matter).
    private var rnd: UInt64 = 7

    /// The pool's flow rate: 1 playing, `pauseFlow` paused, eased between.
    private(set) var flowK: Float = 1
    private(set) var seek: FocusSeekGlide?
    /// Reduced motion: the lyrics' fade-in after a seek (1 = shown).
    private(set) var reducedFade: Float = 1

    var active: Bool { !impulses.isEmpty }
    var count: Int { impulses.count }

    private func add(_ m: FocusImpulse) {
        impulses.append(m)
        while impulses.count > FocusInteractParams.maxImpulses { impulses.removeFirst() }
    }

    private func seed() -> Float {
        rnd = rnd &* 6_364_136_223_846_793_005 &+ 1_442_695_040_888_963_407
        return Float(rnd >> 40) / Float(1 << 24) * 50
    }

    func clear() {
        impulses.removeAll()
        seek = nil
    }

    /// A ring from a transport key: "play" pushes outward, "pause" draws in a little, "next" / "prev" sweep the ink
    /// right / left on a faster front.
    func ripple(_ x: Float, _ y: Float, _ kind: String) {
        let p = FocusInteractParams.self
        let sweep = kind == "next" || kind == "prev"
        let dir = kind == "prev" ? -1.0 : 1.0
        let c = p.ripSpeed * (sweep ? p.sweepSpeed : kind == "pause" ? 0.8 : 1.0)
        let d = p.ripAmp * (kind == "pause" ? 0.8 : 1.0)
        let net: Double = kind == "play" ? 1.4 * d : kind == "pause" ? -1.1 * d : 0.6 * d
        let damp = p.ripDamp * (sweep ? 1.5 : 1.0)
        let m = FocusImpulse(type: 2, x: x, y: y, seed: seed(), life: damp * 4 + 3 * p.relax)
        m.c = c
        m.lam = p.ripLen
        m.swing = d
        m.damp = damp
        m.net = net
        m.carryX = sweep ? dir * p.sweep : 0
        add(m)
    }

    /// Ink parted from a point over `period` s (`total` points; negative gathers it in).
    func push(_ x: Float, _ y: Float, total: Double, sg: Float, period: Double) {
        if total == 0 { return }
        let m = FocusImpulse(type: 3, x: x, y: y, seed: seed(), life: period + 4 * FocusInteractParams.relax)
        m.sg = sg
        m.total = total
        m.period = period
        add(m)
    }

    /// A lyric tap seeks from line `fromIdx` to `toIdx`: the lines glide from where they are (`lines`, this frame) to
    /// their new places; the ink between the tapped line's old place and the current slot is dragged with them.
    /// `settledY` gives line i's top once `toIdx` is current (points).
    func seek(_ lines: [FocusLineState], _ metrics: [FocusLineMetric], _ frame: FocusLyricFrame,
              fromIdx: Int, toIdx: Int, settledY: (Int) -> Float?, reduced: Bool) {
        let p = FocusInteractParams.self
        let n = abs(toIdx - fromIdx)
        if n == 0 { return }
        let period = min(p.seekMaxSec, FocusInkParams.scrollSec + p.seekPerLine * Double(max(0, n - 1)))
        var from: [Int: Float] = [:]
        var fromC: [Int: Float] = [:]
        var ghosts: [FocusLineState] = []
        for l in lines {
            from[l.index] = l.y
            fromC[l.index] = l.yCenter
        }
        let sR = Float(FocusInkParams.fsRest / FocusInkParams.fsActive)
        let y1 = settledY(toIdx) ?? frame.winTop
        let sgn: Float = toIdx > fromIdx ? 1 : -1
        let y0 = from[toIdx] ?? (y1 + 220 * sgn)
        let dist = y1 - y0
        for l in lines where settledY(l.index) == nil && !l.exitOn { ghosts.append(l) }
        if reduced {
            reducedFade = 0
            seek = nil
            return
        }
        seek = FocusSeekGlide(from: from, fromCenter: fromC, dist: dist, period: period, ghosts: ghosts)
        if p.seekStir <= 0 { return }
        let h = toIdx < metrics.count ? metrics[toIdx].heightDp : 38
        let ycF = y0 + h * sR / 2
        let ycT = y1 + h / 2
        let d = ycT - ycF
        let th = (d < 0 ? 1.0 : -1.0) * p.seekStir * min(2.6, max(0.4, Double(abs(d)) / 90))
        let w = min(frame.lyricWidth, toIdx < metrics.count ? metrics[toIdx].widthDp : frame.lyricWidth)
        let m = FocusImpulse(type: 1, x: frame.lyricX + w / 2, y: (ycF + ycT) / 2, seed: seed(),
                             life: period + 0.55 + 4.5 * p.relax)
        m.a = Float(118 * p.seekBand)
        m.b = Float(max(34.0, Double(abs(d)) / 2 + 16) * (0.7 + 0.3 * p.seekBand))
        m.dist = d
        m.th = Float(th)
        m.period = period
        m.pushAt = period + 0.55
        add(m)
    }

    /// A finger takes the song over (the progress bar): a running seek's glide gives way.
    func dropSeek() {
        seek = nil
        reducedFade = 1
    }

    func step(_ dt: Double, playing: Bool) {
        let p = FocusInteractParams.self
        let kT: Float = playing ? 1 : Float(p.pauseFlow)
        flowK += (kT - flowK) * (1 - Float(exp(-dt * 3 / p.pauseEase)))
        if abs(flowK - kT) < 1e-4 { flowK = kT }
        for m in impulses { m.t += dt }
        impulses.removeAll { $0.t >= $0.life }
        if let s = seek {
            s.t += dt
            if s.done { seek = nil }
        }
        if reducedFade < 1 { reducedFade = min(1, reducedFade + Float(dt / p.reducedFade)) }
    }

    /// The impulses' uniforms (prototype impUniforms): A origin x, y, size a, size b (points); B type and this
    /// instant's speeds; C carry x, y (points/s), relax rate (1/s), seed.
    func fill(_ out: inout FocusInkImpulses) {
        for i in 0..<18 { out.values[i] = SIMD4<Float>() }
        let relax = FocusInteractParams.relax
        for (j, m) in impulses.prefix(FocusInkImpulses.count).enumerated() {
            let t = m.t
            switch m.type {
            case 1:
                // the jet follows the lyrics' own ease (cubic out), the eddy turns a little longer
                let u = t / m.period
                let te = m.period + 0.6
                let ue = t / te
                let jet = u < 1 ? Double(m.dist) * FocusInteractParams.seekStir * 3 * (1 - u) * (1 - u) / m.period : 0
                let eddy = ue < 1 ? Double(m.th) * 2 * (1 - ue) / te : 0
                let churn = FocusInteractParams.seekStir * Double(abs(m.dist)) * 0.9 / m.period * exp(-t / (m.period * 0.8))
                let rate = t < m.pushAt ? 0 : sstep(m.pushAt, m.pushAt + 0.35, t) / relax
                out[a: j] = SIMD4(m.x, m.y, m.a, m.b)
                out[b: j] = SIMD4(1, Float(jet), Float(eddy), Float(churn))
                out[c: j] = SIMD4(0, 0, Float(rate), m.seed)
            case 2:
                let r = m.c * t
                let dec = exp(-t / m.damp)
                let amp = m.swing * 2 * Double.pi / m.lam * m.c * dec
                let net = m.net * m.c / (m.lam * Double.pi.squareRoot()) * dec
                let cv = m.c / (m.lam * 1.3 * Double.pi.squareRoot()) * dec.squareRoot()
                out[a: j] = SIMD4(m.x, m.y, Float(r), Float(m.lam))
                out[b: j] = SIMD4(2, Float(amp), Float(net), Float(m.c))
                out[c: j] = SIMD4(Float(m.carryX * cv), Float(m.carryY * cv), Float(1 / relax), m.seed)
            default:
                let u = t / m.period
                let v = u < 1 ? m.total * 2 * (1 - u) / m.period : 0
                let dn = m.total / Double(m.sg) * 1.5 * (u < 1 ? 1 - (1 - u) * (1 - u) : exp(-(t - m.period) / relax))
                out[a: j] = SIMD4(m.x, m.y, m.sg, 0)
                out[b: j] = SIMD4(3, Float(v), Float(dn), 0)
                out[c: j] = SIMD4(0, 0, t < m.period ? 0 : Float(1 / relax), m.seed)
            }
        }
    }
}

/// The seek's glide over the lines of this frame: each line goes from where it was at the tap to its new place on
/// the scroll's ease (cubic out); a line that wasn't there comes in from the side the lyrics come from, gathering out
/// of the ink; lines the seek pushed out of the window go with the lyrics, fading.
func focusSeekLines(_ lines: [FocusLineState], _ glide: FocusSeekGlide?,
                    enDur: Double = FocusInkParams.enDur) -> [FocusLineState] {
    guard let glide else { return lines }
    let u = min(max(glide.t / glide.period, 0), 1)
    let eS = Float(1 - (1 - u) * (1 - u) * (1 - u))
    var present = Set<Int>()
    var out: [FocusLineState] = []
    out.reserveCapacity(lines.count + glide.ghosts.count)
    for l in lines {
        present.insert(l.index)
        var c = l
        if let y0 = glide.from[l.index] {
            let y = y0 + (l.y - y0) * eS
            c.y = y
            c.yCenter = y + (l.yCenter - l.y)
            c.moving = true
        } else {
            let y = l.y - glide.dist * (1 - eS)
            let a = glide.t / enDur
            let enP = Float(pow(1 - sstep(0, 1, a), 1.3))
            c.y = y
            c.yCenter = y + (l.yCenter - l.y)
            c.entry = max(l.entry, enP)
            c.opacityIn = min(l.opacityIn, Float(sstep(0, 0.25, a)))
            c.moving = true
        }
        out.append(c)
    }
    let fade = 1 - Float(u)
    for g in glide.ghosts where !present.contains(g.index) {
        var c = g
        let y = g.y + glide.dist * eS
        c.y = y
        c.yCenter = y + (g.yCenter - g.y)
        c.entryOp = g.entryOp * fade
        c.moving = true
        out.append(c)
    }
    return out
}

/// The lyric line under a finger: which, when it starts (s), the tap (points), and whether it was on the words.
struct FocusLyricTap: Equatable {
    var line: Int
    var startSec: Double
    var x: Float
    var y: Float
    var onText: Bool
}

/// The column takes taps this far (points) beside its lines.
let focusLyricMargin: Float = 12
/// A tap under the last line (or over the first) still goes to it from this far (points).
private let focusTapReach: Float = 24
/// A line less there than this takes no taps.
private let focusTapSeen: Float = 0.35

/// The lyric line at x, y (points), as the lines stand on this frame. A line's band is the whole width of the column,
/// every row, and the gaps between lines (each half belongs to the line beside it), so the column has no dead spots. Nil
/// where no line shows: outside the column, or on a line that has faded into the ink, the edge or the controls.
func focusLyricTap(_ lines: [FocusLineState], _ metrics: [FocusLineMetric], _ frame: FocusLyricFrame, x: Float, y: Float,
                   start: (Int) -> Double) -> FocusLyricTap? {
    if x < frame.lyricX - focusLyricMargin || x > frame.lyricX + frame.lyricWidth + focusLyricMargin { return nil }
    func bottom(_ l: FocusLineState) -> Float { l.y + metrics[l.index].heightDp * l.scale }
    func gap(_ l: FocusLineState) -> Float { max(l.y - y, y - bottom(l), 0) }
    func seen(_ l: FocusLineState) -> Bool {
        l.shown * (1 - l.soak) * focusLyricCut(min(max(y, l.y), bottom(l)), frame) >= focusTapSeen
    }
    let here = lines.filter { $0.set == 0 && metrics.indices.contains($0.index) }
    guard let nearest = here.filter(seen).min(by: { gap($0) < gap($1) }) else { return nil }
    let onGone = here.contains { !seen($0) && gap($0) == 0 }
    if gap(nearest) > (onGone ? 0 : focusTapReach) { return nil }
    let onText = gap(nearest) == 0 && x >= frame.lyricX
        && x <= frame.lyricX + metrics[nearest.index].widthDp * nearest.scale
    return FocusLyricTap(line: nearest.index, startSec: start(nearest.index), x: x, y: y, onText: onText)
}
