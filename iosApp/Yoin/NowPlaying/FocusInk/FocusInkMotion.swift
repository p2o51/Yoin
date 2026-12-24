import Foundation

/*
 * Focus v15's timing (Android FocusInkMotion.kt, the prototype's `frame()` pass 1, `trStep()` and the per-track
 * seeds), with the prototype's fixed 4.6 s lines replaced by the song's own line timestamps. Pure Swift,
 * unit-tested (FocusInkMotionTests). Float where Android uses Float, Double where it uses Double, so the numbers
 * agree to the last bit where the tests pin them.
 */

/// The prototype's `ease`: cubic ease-out on 0…1.
func focusEase(_ x: Double) -> Double { x <= 0 ? 0 : x >= 1 ? 1 : 1 - pow(1 - x, 3) }

/// The prototype's `sstep` (smoothstep).
func sstep(_ a: Double, _ b: Double, _ x: Double) -> Double {
    let t = min(max((x - a) / (b - a), 0), 1)
    return t * t * (3 - 2 * t)
}

/// The prototype's seeded LCG (`rnd`).
struct FocusRandom {
    private var s: UInt64

    init(seed: Int32) { s = UInt64(UInt32(bitPattern: seed)) }

    mutating func next() -> Double {
        s = (s &* 1_664_525 &+ 1_013_904_223) & 0xFFFF_FFFF
        return Double(s) / 4_294_967_296.0
    }
}

/// The prototype's `hashStr` (FNV-1a over code points), as a wrapping 32-bit Int like Kotlin's.
func focusHash(_ s: String) -> Int32 {
    var h = Int32(bitPattern: 2_166_136_261)
    for cp in s.unicodeScalars {
        h ^= Int32(bitPattern: cp.value)
        h = h &* 16_777_619
    }
    return h
}

/// The cover edge's own shape for one track (`edgeVar`), already folded with `FocusInkParams.edgeVar`.
struct FocusEdgeShape: Equatable, Sendable {
    var seedX: Float
    var seedY: Float
    var undulation: Float
    var tendrils: Float
    var depth: Float

    static func of(_ trackKey: String) -> FocusEdgeShape {
        var r = FocusRandom(seed: focusHash("\(trackKey):edge:0"))
        let sx = r.next() * 900
        let sy = r.next() * 900
        let und = 0.55 + r.next() * 1.1
        let ten = 0.5 + r.next() * 1.1
        let depth = 0.8 + r.next() * 0.45
        let v = FocusInkParams.edgeVar
        return FocusEdgeShape(
            seedX: Float(sx), seedY: Float(sy),
            undulation: Float(und * v + (1 - v)),
            tendrils: Float((ten * v + (1 - v)) * FocusInkParams.edgeTen),
            depth: Float(depth * v + (1 - v))
        )
    }
}

/// The pool's own seed: stable across track changes in one focus session (`G.seed.s`).
func focusPoolSeed(_ trackKey: String) -> SIMD2<Float> {
    var r = FocusRandom(seed: focusHash("\(trackKey):0"))
    let a = Float(r.next() * 40)
    let b = Float(r.next() * 40)
    return SIMD2(a, b)
}

/// One lyric block's size in points at the CURRENT line's type size (`FocusInkParams.fsActive`).
struct FocusLineMetric: Equatable, Sendable {
    var heightDp: Float
    var widthDp: Float
}

/// Where the lyric window sits (points, stage coordinates).
struct FocusLyricFrame: Equatable, Sendable {
    /// Top of the window: the line just sung rests here.
    var winTop: Float
    /// Bottom of the window (just above the title).
    var winBottom: Float
    /// Top of the PAUSE row: a line is shown once its top rises above this (+ `emerge`).
    var row1: Float
    var lyricX: Float
    var lyricWidth: Float
    /// +1: the pool turns clockwise (phone), so loose ink drifts right.
    var dir: Float = 1
    /// 0…1: the tall two-column window's soft edges (far lines fade by distance, the window's top edge fades).
    var edgeFade: Float = 0
    /// How many upcoming lines show (beyond the current one); all that fit by default.
    var ahead: Int = Int.max
    /// Where an upcoming line may show down to (its top above this); NaN = the PAUSE row + `emerge`.
    var emergeAt: Float = .nan
    /// The cover's foot (points) where the lyrics run under it: the ink's bed goes no further up. NaN = no edge.
    var topGone: Float = .nan

    static func == (a: FocusLyricFrame, b: FocusLyricFrame) -> Bool {
        a.winTop == b.winTop && a.winBottom == b.winBottom && a.row1 == b.row1 && a.lyricX == b.lyricX
            && a.lyricWidth == b.lyricWidth && a.dir == b.dir && a.edgeFade == b.edgeFade && a.ahead == b.ahead
            && (a.emergeAt == b.emergeAt || (a.emergeAt.isNaN && b.emergeAt.isNaN))
            && (a.topGone == b.topGone || (a.topGone.isNaN && b.topGone.isNaN))
    }
}

/// The song's clock for the lyrics: when every line starts.
protocol FocusSongClock {
    var lineCount: Int { get }
    /// Start of line `i` in seconds on the song clock (lines are sorted by start).
    func startSec(_ i: Int) -> Double
}

extension FocusSongClock {
    /// Index of the line playing at `nowSec` (−1 before the first).
    func lineAt(_ nowSec: Double) -> Int {
        var lo = 0
        var hi = lineCount - 1
        var ans = -1
        while lo <= hi {
            let mid = (lo + hi) / 2
            if startSec(mid) <= nowSec {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }

    /// Seconds from line `i` to the next one (endless before the first and after the last).
    func interval(_ i: Int) -> Double {
        i >= 0 && i + 1 < lineCount ? max(startSec(i + 1) - startSec(i), 1e-3) : .infinity
    }
}

/// One line's state for this frame — everything its shader pass needs.
struct FocusLineState: Equatable, Sendable {
    var index: Int
    var rel: Int
    /// 0 rest … 1 current (bold, size, colour).
    var cur: Float
    /// Draw scale relative to the current size: fsRest / fsActive … 1.
    var scale: Float
    var y: Float
    var yCenter: Float
    var soak: Float
    var start: Float
    var entry: Float
    var opacityIn: Float
    var advX: Float
    var advY: Float
    var exitOn: Bool
    var trackEntry: Bool
    /// R3 flat: how far the ink takes the field's colour (distance hierarchy).
    var tone: Float
    var pos: Float
    /// Between two places (a scroll, its exit glide, its entry): not snapped to device pixels.
    var moving: Bool = false
    /// How strongly it stirs the pool: dense lines stir it less.
    var stirStrength: Float = 1
    /// The line being sung: how far its arrival's swell has run (0 … 1).
    var arrival: Float = 0
    /// Entering Focus: how far this line has surfaced out of the ink (1 = settled; `focusEntryLines`).
    var entryOp: Float = 1
    /// 0: the song's own lines (its glyph atlas); 1: the song before's, leaving in a track change (`FocusLyricSwap`).
    var set: Int = 0

    /// How much of the line shows, but for its drying (`soak`).
    var shown: Float { opacityIn * entryOp }
}

/// Where `focusTone`'s far fade ends (tone) and over how many lines past the third it gets there.
let focusFarTone: Float = 0.78
let focusFarToneSpan: Float = 4

/// R3's tone by distance `d` from the line after the current one (.05 up to one line away, .09 at two, .30 from
/// three, joined linearly), faded out as the line becomes current.
func focusTone(_ d: Float, _ cur: Float, _ farFade: Float = 0) -> Float {
    let t: Float
    if d <= 1 {
        t = 0.05
    } else if d <= 2 {
        t = 0.05 + (0.09 - 0.05) * (d - 1)
    } else if d <= 3 {
        t = 0.09 + (0.30 - 0.09) * (d - 2)
    } else {
        t = 0.30 + (focusFarTone - 0.30) * farFade * min((d - 3) / focusFarToneSpan, 1)
    }
    return t * (1 - min(max(cur, 0), 1))
}

/// A leaving line's swell in the pool (`uStir`), in points.
struct FocusStir: Equatable, Sendable {
    var cx: Float
    var cy: Float
    var rx: Float
    var ry: Float
    var amp: Float
    var soak: Float
    var seed: Float
}

/// What a track change contributes to the line pass (`trOld` / `trNew` / `trM`).
struct FocusTrackPhase: Equatable, Sendable {
    var old = false
    var new = false
    var m: Float = 0
    static let none = FocusTrackPhase()
}

/// Slots in one stack: lines c−2 … c+12.
/// Lines c+12 on Android; iOS draws a few more ahead (c+16), so the iPad's taller windows (1032 pt landscape,
/// 1376 pt portrait) fill down as Android's 800 dp tablet does — the window's bottom still bounds them first.
private let focusAheadLines = 16
private let focusStackSpan = focusAheadLines + 3

/// The prototype's pass 1: where every lyric line sits and what it is doing at song time `nowSec`.
/// `reducedMotion` = a static frame (no glides, every exit already gone).
func focusLineStates(
    _ clock: FocusSongClock,
    _ metrics: [FocusLineMetric],
    _ frame: FocusLyricFrame,
    _ nowSec: Double,
    reducedMotion: Bool = false,
    track: FocusTrackPhase = .none
) -> [FocusLineState] {
    let n = clock.lineCount
    if n == 0 || metrics.count < n { return [] }
    let sR = Float(FocusInkParams.fsRest / FocusInkParams.fsActive)
    let g = Float(FocusInkParams.gap)
    let oneRow = Float(FocusInkParams.fsActive * FocusInkParams.lineHeight)
    func hdp(_ i: Int) -> Float { i >= 0 && i < n ? metrics[i].heightDp : oneRow }
    var memo: [Int: [Float]] = [:]
    var shifts: [Int: Float] = [:]
    // tops of lines c−2 … c+12 when line c is current (NaN = not in the window), memoised per c
    func stackAt(_ c: Int) -> [Float] {
        if let m = memo[c] { return m }
        var out = [Float](repeating: .nan, count: focusStackSpan)
        let y0 = frame.winTop
        func h(_ i: Int) -> Float { hdp(i) * (i == c ? 1 : sR) }
        var y = y0
        out[1] = y
        y += h(c - 1) + g
        var i = c
        while i <= c + focusAheadLines && y < frame.winBottom + 60 {
            out[i - c + 2] = y
            y += h(i) + g
            i += 1
        }
        out[0] = y0 - g - h(c - 2)
        // YOI-47 (51, Android #499): the end of the song as Now Playing's list ends it (its end clamp): once the last
        // line is in the window the lines stop where it ends, and the sung line walks on down
        let endK = n - 1 - c + 2
        if endK >= 2 && endK < focusStackSpan && !out[endK].isNaN && !out[2].isNaN {
            // (its last row resting where the column's fade begins: whole, as Now Playing's last line rests above its
            // list's bottom fade; and where the controls sit over the column, above them, whether they show or not)
            let cutLine = focusLyricCutLine(frame)
            let fadeAt = cutLine[0] - cutLine[2]
            let aboveControls = frame.edgeFade > 0 ? Float.greatestFiniteMagnitude
                : frame.row1 - Float(FocusInkParams.lyricCutGap + FocusInkParams.lyricCutFade)
            let winEnd = max(min(fadeAt, frame.winBottom - focusEndTail, aboveControls), frame.winTop + oneRow)
            var shift = focusEndShift(winTop: frame.winTop, winEnd: winEnd, rowTop: out[2], endBottom: out[endK] + h(n - 1))
            // and never lower than the song's first line sits at its start (a list can't scroll above its top)
            let firstK = 0 - c + 2
            if firstK >= 0 && firstK < focusStackSpan && !out[firstK].isNaN {
                let natural = frame.winTop + oneRow * sR + g
                shift = min(shift, max(natural - out[firstK], 0))
            }
            if shift > 0 { for k in out.indices where !out[k].isNaN { out[k] += shift } }
            shifts[c] = max(shift, 0)
        }
        memo[c] = out
        return out
    }
    func shiftAt(_ c: Int) -> Float {
        _ = stackAt(c)
        return shifts[c] ?? 0
    }
    func at(_ s: [Float], _ c: Int, _ i: Int) -> Float {
        let k = i - c + 2
        return k >= 0 && k < focusStackSpan ? s[k] : .nan
    }
    let idx = clock.lineAt(nowSec)
    func since(_ k: Int) -> Double { k < 0 ? nowSec + 1e3 : nowSec - clock.startSec(min(k, n - 1)) }
    let into = max(0.0, since(idx))
    let e = reducedMotion ? 1.0 : focusEase(into / FocusInkParams.scrollSec)
    let span = clock.interval(idx)
    let cadence = sstep(0.45, 1.3, span)
    let a = stackAt(idx - 1)
    let b = stackAt(idx)
    let ca = idx - 1
    let xd = FocusInkParams.exitDur
    let emerge = frame.emergeAt.isNaN ? frame.row1 + Float(FocusInkParams.emerge) : frame.emergeAt
    var out: [FocusLineState] = []
    out.reserveCapacity(16)
    // the oldest line still soaking: lines leave when the line two after them starts
    var first = idx - 2
    while first - 1 >= 0 && since(first + 1) < xd && idx - first < 12 { first -= 1 }
    if first > idx + focusAheadLines { return out }
    for i in first...(idx + focusAheadLines) {
        if i < 0 || i >= n { continue }
        let rel = i - idx
        var ya = at(a, ca, i)
        var yb = at(b, idx, i)
        let tsince = rel <= -2 ? since(i + 2) : 0.0
        if rel <= -3 {
            if tsince >= xd { continue }
            // (above the window's lines as they sit — lower at the song's end, where they have stopped)
            let glide = reducedMotion ? 1.0 : sstep(0, 1, into / FocusInkParams.leaveGlideSec)
            let sh = shiftAt(idx - 1) + (shiftAt(idx) - shiftAt(idx - 1)) * Float(glide)
            let rest = frame.winTop + sh - g - hdp(i) * sR
            ya = rest
            yb = rest
        }
        if ya.isNaN && yb.isNaN { continue }
        let cur: Double = rel == 0 ? e : rel == -1 ? 1 - e : 0
        let sc = Double(sR) + (1 - Double(sR)) * cur
        var y: Float
        if ya.isNaN {
            y = Float(Double(yb) + 30 * (1 - e))
        } else if yb.isNaN {
            y = Float(Double(ya) - 30 * e)
        } else {
            y = Float(Double(ya) + Double(yb - ya) * e)
        }
        if rel == -2 && !ya.isNaN && !yb.isNaN {
            let x = reducedMotion ? 1.0 : min(1.0, into / FocusInkParams.leaveGlideSec)
            y = Float(Double(ya) + Double(yb - ya) * (1 - (1 - x) * (1 - x)))
        }
        var enP = 0.0
        var opIn = 1.0
        if rel > frame.ahead { continue }
        if rel >= 1 {
            let inNow = !yb.isNaN && yb < emerge
            let wasIn = !ya.isNaN && ya < emerge
            if !inNow { continue }
            var age = Double.infinity
            if !wasIn {
                age = into
            } else {
                for m in 1...2 {
                    let sb = at(stackAt(idx - m), idx - m, i)
                    let sa = at(stackAt(idx - m - 1), idx - m - 1, i)
                    if !sb.isNaN && sb < emerge && !(!sa.isNaN && sa < emerge) {
                        age = since(idx - m)
                        break
                    }
                }
            }
            if !reducedMotion && age < FocusInkParams.enDur {
                let x = age / FocusInkParams.enDur
                enP = pow(1 - sstep(0, 1, x), 1.3)
                opIn = sstep(0, 0.25, x)
            }
        } else if rel == 0 && frame.ahead == 0 && idx >= 1 && !reducedMotion && into < FocusInkParams.enDur {
            // no line waits below: the new current one gathers out of the pool as it becomes current
            let x = into / FocusInkParams.enDur
            enP = pow(1 - sstep(0, 1, x), 1.3)
            opIn = sstep(0, 0.25, x)
        }
        var soak = rel <= -2 ? (reducedMotion ? 1.0 : min(1.0, tsince / xd)) : 0.0
        var start = rel <= -2 ? (reducedMotion ? 1.0 : sstep(0, 0.16, tsince)) : 0.0
        var exitOn = rel <= -2
        var trEn = false
        let stg = min(max(Double(rel + 1) * 0.09, 0), 0.45)
        let trM = Double(track.m)
        if track.old && trM > 0 {
            soak = max(soak, sstep(stg, stg + 0.55, trM))
            start = max(start, sstep(0, 0.12, trM))
            exitOn = true
        } else if track.new && rel >= -1 {
            enP = max(enP, pow(sstep(0, 1 - stg, trM), 1.2))
            opIn = min(opIn, 1 - sstep(0.3, 1, trM))
            trEn = true
        }
        var advX = 0.0
        var advY = 0.0
        if exitOn && !reducedMotion {
            advX = Double(frame.dir) * FocusInkParams.exitDrift * (1 - (1 - soak) * (1 - soak))
            advY = 10 * soak
        }
        if enP > 0 {
            advX = Double(frame.dir) * FocusInkParams.enDrift * enP
            advY = 16 * enP
        }
        let yc = y + hdp(i) * Float(sc) / 2
        let pos = Float(Double(i) - (Double(idx - 1) + e))
        let tone = focusTone(abs(pos - 1), Float(cur), frame.edgeFade)
        let moving = e < 1.0 || (rel == -2 && into < FocusInkParams.leaveGlideSec) || enP > 0 || ya.isNaN != yb.isNaN
        if y > frame.winBottom + 10 { continue }
        out.append(FocusLineState(
            index: i, rel: rel, cur: Float(cur), scale: Float(sc), y: y, yCenter: yc,
            soak: Float(soak), start: Float(start), entry: Float(enP), opacityIn: Float(opIn),
            advX: Float(advX), advY: Float(advY), exitOn: exitOn, trackEntry: trEn, tone: tone, pos: pos,
            moving: moving && !reducedMotion,
            stirStrength: Float(exitOn ? sstep(0.5, 1.5, clock.interval(i + 2)) : cadence),
            arrival: rel == 0 && !reducedMotion ? Float(min(1, into / min(span, 1.65))) : 0
        ))
    }
    return out
}

/// How far down (points) the window's lines go so the song's last row ends at `winEnd` — Now Playing's end clamp
/// (Android lyricsEndClampScrollOffsetPx) in the stage's terms: the current row's top `rowTop` seated below `winTop`,
/// the last row's bottom at `endBottom`. 0 while the song runs on below.
func focusEndShift(winTop: Float, winEnd: Float, rowTop: Float, endBottom: Float) -> Float {
    let k: Float = 100
    let seat = -Int(((rowTop - winTop) * k).rounded())
    // lyricsEndClampScrollOffsetPx(viewport, contentPaddingTop 0, targetToEndBottom, endTail 0)
    let viewport = Int(((winEnd - winTop) * k).rounded())
    let toEnd = Int(((endBottom - rowTop) * k).rounded())
    let clamp = 0 - (viewport - 0 - toEnd)
    return Float(seat - min(seat, clamp)) / k
}

/// The swells the lines stir in the pool (up to three; two while a track change stirs the third). The new line is the
/// main disturbance; older ink diffuses more gently above it.
func focusStirs(_ lines: [FocusLineState], _ metrics: [FocusLineMetric], _ frame: FocusLyricFrame,
                trackOn: Bool) -> [FocusStir] {
    let sR = Float(FocusInkParams.fsRest / FocusInkParams.fsActive)
    let current = lines.first { $0.rel == 0 }
    // A wrapped block may reveal several phrases together. Give only the lowest one a swell.
    let incoming = lines.last { $0.rel > 0 && $0.entry > 0 && !$0.trackEntry && $0.opacityIn > 0 }
    let budget = trackOn || (current.map { $0.stirStrength < 0.5 } ?? false) ? 2 : 3
    let size = Float(FocusInkParams.stirSize)
    func seed(_ i: Int) -> Float { Float(((i % 97) + 97) % 97) * 3.7 }
    var stirs: [FocusStir] = []
    if let l = current, l.arrival > 0, l.arrival < 1 {
        let metric = metrics[l.index]
        let width = max(metric.widthDp, 64)
        let phase = Double(l.arrival)
        let envelope = sstep(0, 0.24, phase) * (1 - sstep(0.24, 1, phase))
        // A stable origin per phrase, including when seeking back into the same line.
        let origin = (Float(l.index) * 0.618034 + 0.19).truncatingRemainder(dividingBy: 1)
        let drift = (0.5 - origin) * 0.6 * l.arrival
        let lift = Float(sin(Double(l.index) * 2.17))
        stirs.append(FocusStir(
            cx: frame.lyricX + width * (0.08 + origin * 0.84 + drift),
            cy: l.yCenter + (lift * 32 - 18 * l.arrival) * frame.dir,
            rx: width * (0.55 + 0.14 * origin) + 32,
            ry: metric.heightDp * 0.6 + 58 + lift * 12,
            amp: Float(envelope * (0.34 + 1.4 * Double(l.stirStrength))),
            soak: l.arrival, seed: seed(l.index)
        ))
    }
    if let l = incoming, l.stirStrength >= 0.5 {
        let metric = metrics[l.index]
        let progress = 1 - l.entry
        let width = metric.widthDp * l.scale
        let origin = (Float(l.index) * 0.381966 + 0.31).truncatingRemainder(dividingBy: 1)
        let envelope = l.opacityIn * 4 * progress * (1 - progress)
        stirs.append(FocusStir(
            cx: frame.lyricX + width * (0.15 + 0.7 * origin) + l.advX * 0.35,
            cy: l.yCenter + 18 * l.entry,
            rx: width * 0.42 + 24,
            ry: metric.heightDp * l.scale * 0.45 + 32,
            amp: 0.68 * envelope * l.stirStrength,
            soak: progress, seed: seed(l.index) + 1.8
        ))
    }
    for l in lines.filter({ $0.exitOn && $0.soak < 1 }).suffix(budget - stirs.count) {
        let m = metrics[l.index]
        let hw = max(60, m.widthDp * sR / 2)
        let swell = FocusInkParams.stir * 0.32 * sstep(0, 0.12, Double(l.soak)) * pow(1 - Double(l.soak), 1.4)
        stirs.append(FocusStir(
            cx: frame.lyricX + hw + l.advX * 0.6,
            cy: l.yCenter + l.advY,
            rx: (hw + 30) * size,
            ry: (m.heightDp * sR / 2 + 34) * size,
            amp: Float(Double(l.stirStrength) * swell), soak: l.soak, seed: seed(l.index)
        ))
    }
    return stirs
}

/// Java's Math.round for a Float (half up).
@inline(__always) private func focusRound(_ x: Float) -> Float { (x + 0.5).rounded(.down) }

/// R3's line box (points, stage): the glyph block padded by `pad`. A line at rest sits on whole device pixels; a
/// moving one is not snapped, so it glides without one-pixel steps.
func focusLineBox(_ line: FocusLineState, _ metric: FocusLineMetric, _ frame: FocusLyricFrame, _ density: Float) -> [Float] {
    let pad = Float(FocusInkParams.pad)
    let s = line.scale
    let x = frame.lyricX - pad * s
    let y = line.yCenter - metric.heightDp * s / 2 - pad * s
    let bx = line.moving ? x : focusRound(x * density) / density
    let by = line.moving ? y : focusRound(y * density) / density
    return [bx, by, (frame.lyricWidth + 2 * pad) * s, (metric.heightDp + 2 * pad) * s]
}

/// The quad a line draws in. A wet line: its padded box grown on the side its loose ink drifts to. A still line:
/// just its text (a few points of margin).
func focusLineQuad(_ box: [Float], _ line: FocusLineState, _ metric: FocusLineMetric? = nil,
                   _ frame: FocusLyricFrame? = nil) -> [Float] {
    if !(line.exitOn || line.entry > 0) {
        guard let metric, let frame else { return box }
        let s = line.scale
        let pad = Float(FocusInkParams.pad) * s
        let w = (min(metric.widthDp, frame.lyricWidth) + 8) * s
        return [box[0] + pad - 4 * s, box[1] + pad - 6 * s, w, metric.heightDp * s + 12 * s]
    }
    let advL = max(0, -line.advX) * 1.55 + (line.advX < 0 ? 48 : 0)
    let advR = max(0, line.advX) * 1.55
    return [box[0] - 10 - advL, box[1] - 26, box[2] + 10 + advL + advR + 48, box[3] + 56]
}

/// A track change in focus (`TR`, `trStep`): the covers sink / rise over `trDur` (the words and the inks change
/// hands at `swapAt`); the old cover's colours linger for `trLinger`; the pool is stirred by a damped spin.
final class FocusTrackChange {
    private(set) var on = false
    private(set) var m = 0.0
    private(set) var swapped = false
    /// Seconds since the inks changed hands (the old colours' linger clock).
    private(set) var linger = 0.0
    private(set) var lingerOn = false
    private(set) var spin = 0.0
    private var spinTarget = 0.0
    private var spinV = 0.0
    private var queued = false
    private var slow = false

    /// A change toward a new track was asked for (`dir` +1 next, −1 previous).
    func request(_ dir: Int) {
        spinTarget += Double(min(max(dir, -1), 1)) * FocusInkParams.trSpin
    }

    /// The new track is ready: start (or hurry the running change and follow it). Reduced motion cuts.
    @discardableResult
    func begin(reducedMotion: Bool, slowly: Bool = false) -> Bool {
        if on {
            queued = true
            return false
        }
        slow = slowly
        if reducedMotion {
            on = false
            swapped = false
            m = 0
            return true
        }
        on = true
        m = 0
        swapped = false
        return true
    }

    /// Advances `dt` seconds; true on the frame the words and inks change hands.
    @discardableResult
    func step(_ dt: Double) -> Bool {
        var swappedNow = false
        if lingerOn {
            linger += dt
            if linger >= FocusInkParams.trLinger { lingerOn = false }
        }
        if on {
            m += dt / (FocusInkParams.trDur * (slow ? 2.4 : 1.0) * (queued ? 0.35 : 1.0))
            if !swapped && m >= FocusInkParams.swapAt {
                swapped = true
                swappedNow = true
                linger = 0
                lingerOn = true
            }
            if m >= 1 {
                on = false
                m = 0
                swapped = false
                queued = false
            }
        }
        let k = 12.0
        spinV += (k * (spinTarget - spin) - 2 * k.squareRoot() * spinV) * dt
        spin += spinV * dt
        return swappedNow
    }

    /// Cut straight to the end (reduced motion, or leaving focus).
    func settle() {
        on = false
        m = 0
        swapped = false
        queued = false
        lingerOn = false
    }

    /// The phase the line pass reads.
    var phase: FocusTrackPhase {
        if !on { return .none }
        if !swapped { return FocusTrackPhase(old: true, m: Float(min(1.0, m / FocusInkParams.swapAt))) }
        let rest = (m - FocusInkParams.swapAt) / (1 - FocusInkParams.swapAt)
        return FocusTrackPhase(new: true, m: Float(1 - rest))
    }

    /// How far the new inks have spread through the pool (`uPalMix.x`); 2 = done.
    var paletteSpread: Float {
        if !lingerOn { return 2 }
        let x = min(1.0, linger / FocusInkParams.trLinger)
        return Float(-0.15 + 1.3 * (x < 0.16 ? x / 0.16 * 0.66 : 0.66 + (x - 0.16) / 0.84 * 0.34))
    }

    /// How far the type has turned with the pool, where a dark paper follows a light one or the other way round: it
    /// stays the old song's until the new inks have come up under it (0…1; the lines a little before the title).
    var typeTurn: Float { lingerOn ? Float(sstep(0.45, 0.6, Double(paletteSpread))) : 1 }
    var lineTurn: Float { lingerOn ? Float(sstep(0.3, 0.45, Double(paletteSpread))) : 1 }

    /// The cover's sinking stir in the pool (`uStirK[2].x`).
    var waveAmp: Float { on ? Float(FocusInkParams.trWave * sin(Double.pi * m)) : 0 }
}

/// The layers' turn so far (`uNatA`), wrapped to 2π: first warp, second warp, bands, lightness.
func focusNaturalAngles(_ fieldTimeSec: Double, _ spin: Double, _ dir: Float) -> SIMD4<Float> {
    let th = ((2 * Double.pi / FocusInkParams.natRev) * fieldTimeSec + spin) * Double(dir)
    let d = FocusInkParams.natDiff
    func w(_ x: Double) -> Float { Float(x.truncatingRemainder(dividingBy: 2 * Double.pi)) }
    return SIMD4(w(th * (1 - 0.45 * d)), w(th * (1 + 0.35 * d)), w(th), w(th * (1 - 0.25 * d)))
}

/// Exponential chase toward a target over `tau` seconds.
func chase(_ dt: Double, _ tau: Double) -> Double { 1 - exp(-dt / tau) }

/// Entering Focus (focus-entry script A): every phase a function of the one reversible progress e. `outward`: leaving (its own curve: no press, fray or soak).
struct FocusEntry: Equatable, Sendable {
    var e: Float
    var tau: Float
    var reduced: Bool
    var chrome: Float
    var oldLyrics: Float
    var sink: Float
    var fray: Float
    var melt: Float
    var damp: Float
    var geo: Float
    var soak: Float
    var ink: Float
    var spin: Float
    var stir: Float
    var outward: Bool = false

    /// Under way (the settled Focus and the app at rest draw nothing of it).
    var on: Bool { e < 0.9999 }

    /// How far line `rank` (|rel|) has condensed: current first, then its neighbours.
    func lyr(_ rank: Int) -> Float { Float(sstep(0.18 + 0.06 * Double(rank), 0.66 + 0.06 * Double(rank), Double(e))) }
}

/// The script's own time scale (s): `FocusEntry.tau` is e × this.
let focusEntryRefSec = 0.9
/// Entry / reduced-motion durations (s); the exit runs on a spring (`FocusExitSpring`).
let focusEntrySec = 0.52
let focusReducedSec = 0.35
/// How long the entry takes to reach its pace (s).
let focusEntryEase = 0.04

/// The exit's spring, the one Now Playing's own stages settle on, from Focus (1) to rest (0).
enum FocusExitSpring {
    static let stiffness = 700.0
    static let damping = 0.85
    /// Closer to rest than this it is home (the cover is within a pixel of its place).
    static let rest = 0.004

    /// Where a settled Focus is, `t` seconds after it was asked to leave.
    static func progress(_ t: Double) -> Double {
        let w = stiffness.squareRoot()
        let wd = w * (1 - damping * damping).squareRoot()
        let x = exp(-damping * w * t) * (cos(wd * t) + damping * w / wd * sin(wd * t))
        return t >= duration || x <= rest ? 0 : min(x, 1)
    }

    /// When it is home (s).
    static let duration: Double = {
        let w = stiffness.squareRoot()
        let wd = w * (1 - damping * damping).squareRoot()
        var t = 0.0
        while exp(-damping * w * t) * (cos(wd * t) + damping * w / wd * sin(wd * t)) > rest { t += 0.0005 }
        return t
    }()
}

/// The cover starts home at the exit's own speed and eases to a stop on the resting card.
func focusExitPose(_ x: Float) -> Float { x * x * (2 - x) }

/// Quintic smootherstep.
func smoother(_ x: Float) -> Float { x * x * x * (x * (x * 6 - 15) + 10) }

/// The phases for progress `e` (Android focusEntry).
func focusEntry(_ e: Float, reduced: Bool = false, outward: Bool = false) -> FocusEntry {
    let x = min(max(e, 0), 1)
    func s(_ a: Double, _ b: Double) -> Float { Float(sstep(a, b, Double(x))) }
    return FocusEntry(
        e: x,
        tau: Float(Double(x) * focusEntryRefSec),
        reduced: reduced,
        chrome: s(0, 0.33),
        oldLyrics: s(0.12, 0.50),
        sink: outward ? 0 : s(0, 0.12) * (1 - s(0.14, 0.45)),
        fray: outward ? 0 : s(0.02, 0.35),
        melt: s(0.03, 0.55),
        damp: s(0.03, 0.75),
        geo: outward ? focusExitPose(x) : s(0.08, 0.82),
        soak: outward ? 0 : Float(sin(Double.pi * Double(s(0.10, 0.60)))),
        ink: s(0.10, 0.92),
        spin: Float(0.22 * Double(s(0.15, 0.95) - 1)),
        stir: Float(sin(Double.pi * Double(s(0.20, 0.95)))),
        outward: outward
    )
}

/// The cover's rect now (points, x y w h): the card, pressed in a little, then sinking along its ease.
func focusEntryRect(_ rest: [Float], _ full: [Float], _ en: FocusEntry) -> [Float] {
    let g = en.reduced ? 1 : en.geo
    var x = rest[0] + (full[0] - rest[0]) * g
    var y = rest[1] + (full[1] - rest[1]) * g
    var w = rest[2] + (full[2] - rest[2]) * g
    var h = rest[3] + (full[3] - rest[3]) * g
    if !en.reduced {
        // touching the water: it yields inward and down — it never scales up first
        let k: Float = 1 - 0.018 * en.sink
        x += w * (1 - k) / 2
        y += h * (1 - k) / 2 + 3.5 * en.sink
        w *= k
        h *= k
    }
    return [x, y, w, h]
}

/// The two fronts (points from the cover's rect): the damp one and the colour ink behind it, each going as far as
/// the farthest screen corner. `poolIn` holds the ink back while the pool's first texture is on its way.
func focusEntryFronts(_ en: FocusEntry, _ coverNow: [Float], _ widthDp: Float, _ heightDp: Float,
                      poolIn: Float = 1) -> [Float] {
    let cx = coverNow[0] + coverNow[2] / 2
    let cy = coverNow[1] + coverNow[3] / 2
    var dMax: Float = 0
    for (px, py) in [(Float(0), Float(0)), (widthDp, 0), (0, heightDp), (widthDp, heightDp)] {
        let dx = max(coverNow[0] - px, 0, px - coverNow[0] - coverNow[2])
        let dy = max(coverNow[1] - py, 0, py - coverNow[1] - coverNow[3])
        let qRect = hypot(dx, dy)
        let qRound = hypot(px - cx, py - cy) - 0.5 * max(coverNow[2], coverNow[3])
        dMax = max(dMax, qRect + (max(qRect, qRound) - qRect) * 0.65)
    }
    dMax += 120 + 190
    return [-40 + en.damp * dMax, -80 + en.ink * poolIn * (dMax + 40)]
}

/// Entering Focus, the lines: each condenses out of the ink, the current line first, its neighbours after; lines
/// already leaving come in late. Nothing surfaces before the colour ink has reached it (`inkFront`, points below
/// the cover's foot) — or past e .25–.42, wherever it is. Reduced motion: all with e.
func focusEntryLines(_ lines: [FocusLineState], _ en: FocusEntry, _ coverNow: [Float], inkFront: Float,
                     dir: Float) -> [FocusLineState] {
    // Leaving never runs the staggered reveal in reverse: rows would vanish and pop back on a turn.
    if !en.on || en.outward { return lines }
    let foot = coverNow[1] + coverNow[3]
    return lines.map { l in
        var c = l
        if en.reduced {
            c.entryOp = en.e
        } else if l.exitOn {
            c.entryOp = Float(sstep(0.55, 0.9, Double(en.e)))
        } else {
            let g = en.lyr(abs(l.rel))
            let gather = Float(pow(Double(1 - g), 1.2))
            let dl = max(0, l.yCenter - foot)
            let reached = Float(max(sstep(Double(dl - 90), Double(dl + 40), Double(inkFront)),
                                    sstep(0.25, 0.42, Double(en.e))))
            let op = Float(sstep(0, 0.3, Double(g))) * reached
            if gather > l.entry {
                c.entry = gather
                c.advX = dir * Float(FocusInkParams.enDrift) * gather
                c.advY = 16 * gather
                c.trackEntry = true
                c.moving = true
            }
            c.entryOp = op
        }
        return c
    }
}

/// The stage's own progress: it follows the DIRECTION of the app's focus request at the script's own pace (0.52 s in,
/// 0.35 s with reduced motion), out on the spring the player's other stages settle on. An interrupted move goes back
/// along its own path: entry and exit paths change only at their common ends. It latches the app cover's resting rect
/// (at rest) and the focus list's top (in focus).
final class FocusInkHandoff {
    private(set) var e: Float = 0
    private var v: Float = 0
    private var target: Float = 0
    private var lastApp: Float = 0
    private var exitPath = false

    /// The app cover's rect at rest (points, x y w h), the stage's start and end.
    private(set) var restCover: [Float]?

    /// The app list's top in focus (points), where the ink lyrics hand off.
    private(set) var focusLyricsTop: Float = .nan

    var active: Bool { e > 0.001 || target > 0 }

    /// Heading into Focus (or staying there).
    var inward: Bool { target >= 1 }

    func entry(reduced: Bool) -> FocusEntry { focusEntry(e, reduced: reduced, outward: exitPath) }

    /// The window changed under the stage: its latched places are the old window's. The progress goes on.
    func relayout() {
        restCover = nil
        focusLyricsTop = .nan
    }

    /// One frame: `appFocus` the app's focus request / progress; returns the stage's.
    @discardableResult
    func step(_ appFocus: Float, _ dt: Double, reduced: Bool, appCover: [Float]?, appLyricsTop: Float) -> Float {
        let a = min(max(appFocus, 0), 1)
        if e == 1 { exitPath = true }
        if e == 0 { exitPath = false }
        // the newest resting cover, also on the very frame an entry starts (the stage may have slept until now)
        if e <= 0, a <= 0.001 || (a >= 0.999 && lastApp <= 0.001), let appCover { restCover = appCover }
        if a >= 0.999 {
            target = 1
        } else if a <= 0.001 {
            target = 0
        } else if a > lastApp + 1e-4 {
            target = 1
        } else if a < lastApp - 1e-4 {
            target = 0
        }
        lastApp = a
        if a >= 0.999 && e >= 1 && !appLyricsTop.isNaN { focusLyricsTop = appLyricsTop }
        // Keep the ink and type on the same clock, carrying velocity across a reversal.
        let h = min(max(Float(dt), 0), 0.05)
        if target <= 0 && !reduced {
            leave(h)
        } else {
            let sign: Float = target > e ? 1 : target < e ? -1 : 0
            let rate = sign / Float(reduced ? focusReducedSec : focusEntrySec)
            v += (rate - v) * (1 - exp(-h / Float(focusEntryEase)))
            e += v * h
        }
        if e >= 1 && target >= 1 {
            e = 1
            v = 0
        } else if e <= Float(FocusExitSpring.rest) && target <= 0 {
            // home; the stage lets go once the app's own cover has arrived under it
            e = a > 0.004 && !reduced ? 1e-4 : 0
            v = 0
        }
        e = min(max(e, 0), 1)
        return e
    }

    /// The exit's spring over `dt` s, from the speed it has (an entry caught half-way turns round).
    private func leave(_ dt: Float) {
        let k = Float(FocusExitSpring.stiffness)
        let damp = 2 * Float(FocusExitSpring.damping) * k.squareRoot()
        var left = dt
        while left > 1e-6 {
            let h = min(left, 0.001)
            v += (-k * e - damp * v) * h
            e += v * h
            left -= h
        }
    }
}

extension FocusEntry {
    /// Leaving, the lyrics go home with the cover from the first frame, and are there before the list takes over.
    var lyricReturnProgress: Float { !outward || reduced ? 0 : 1 - Float(sstep(0.40, 1, Double(e))) }
}

/// Leaving, each line lands on its row in the list. A line the list has no row for goes with its neighbour toward the
/// current one (following the current line, it was run over by it). `center`: a row's middle by its distance from the
/// current line, NaN where the list has none.
func focusReturnLines(_ lines: [FocusLineState], _ progress: Float, _ center: (Int) -> Float) -> [FocusLineState] {
    guard progress > 0, lines.contains(where: { $0.rel == 0 }), center(0).isFinite else { return lines }
    var moves: [Int: Float] = [:]
    for l in lines { moves[l.rel] = center(l.rel) - l.yCenter }
    return lines.map { l in
        var rel = l.rel
        while rel != 0, !(moves[rel]?.isFinite ?? false) { rel += rel > 0 ? -1 : 1 }
        let dy = (moves[rel] ?? 0) * progress
        var c = l
        c.y += dy
        c.yCenter += dy
        c.moving = true
        return c
    }
}

/// Leaving, the ink's share of the lyrics: the list takes over once the lines have landed on its rows.
func focusReturnInkShare(_ e: Float) -> Float { Float(sstep(0.15, 0.40, Double(e))) }

/// Who draws what on one frame: the stage, or the app's own cover and lyric list.
struct FocusHandover: Equatable, Sendable {
    var drawing: Bool
    var coverOwned: Float
    var lyricsOwned: Float
    var poolActive: Bool
}

/// The hand-over for stage progress `e`: from the first frame the stage moves it draws, and owns the cover (if its
/// art is ready) and the lyric list (as the transition says); at rest the app draws its own.
func focusHandover(_ e: Float, artReady: Bool, hasLyrics: Bool, glyphsFailed: Bool, poolReady: Bool,
                   reduced: Bool = false, outward: Bool = false) -> FocusHandover {
    let drawing = e > 1e-5 && artReady
    let ink = reduced ? min(max(e, 0), 1) : outward ? focusReturnInkShare(e) : focusEntry(e).oldLyrics
    return FocusHandover(
        drawing: drawing,
        coverOwned: drawing ? 1 : 0,
        lyricsOwned: drawing && hasLyrics && !glyphsFailed ? ink : 0,
        poolActive: drawing && poolReady
    )
}

/// The art of song `key` if the stage has it already: the wanted one (`pending`) or the one still `shown`; nil: load it.
/// Skipped away and back before the covers changed hands, the shown one must be wanted again.
func focusHeldArt<A>(_ key: String, pending: A?, shown: A?, keyOf: (A) -> String) -> A? {
    [pending, shown].compactMap { $0 }.first { keyOf($0) == key }
}
