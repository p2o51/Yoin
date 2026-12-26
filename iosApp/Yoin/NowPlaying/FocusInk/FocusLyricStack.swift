import Foundation

/*
 * Where Focus's lyric lines sit and what each is doing at one moment (Android FocusInkMotion.kt's pass 1): the stack
 * round each current line, the room the current line takes from the title and the controls, and the lines' fades,
 * always as a whole and never through their glyphs. Pure Swift; FocusInkMotionTests and FocusLyricRoomTests.
 */

/// Lines c+12 on Android; iOS draws a few more ahead (c+16), so the iPad's taller windows (1032 pt landscape, 1376 pt
/// portrait) fill down as Android's 800 dp tablet does. The window's bottom still bounds them first.
private let focusAheadLines = 16

/// Where the lines rest around each current line: the window's stack, memoised per current line.
private final class FocusLyricStack {
    let n: Int
    let metrics: [FocusLineMetric]
    let frame: FocusLyricFrame
    let sR = Float(FocusInkParams.fsRest / FocusInkParams.fsActive)
    let g = Float(FocusInkParams.gap)
    /// Slot zero is the line dissolving above the window.
    let currentSlot: Int
    let span: Int
    private var memo: [Int: [Float]] = [:]
    private var shifts: [Int: Float] = [:]

    init(_ n: Int, _ metrics: [FocusLineMetric], _ frame: FocusLyricFrame) {
        self.n = n
        self.metrics = metrics
        self.frame = frame
        currentSlot = frame.history + 1
        span = currentSlot + focusAheadLines + 1
    }

    func hdp(_ i: Int) -> Float { i >= 0 && i < n ? metrics[i].heightDp : frame.rowDp }

    /// Tops of the lines round c when c is current (NaN = not in the window).
    func stackAt(_ c: Int) -> [Float] {
        if let m = memo[c] { return m }
        var out = [Float](repeating: .nan, count: span)
        let y0 = frame.winTop
        func h(_ i: Int) -> Float { hdp(i) * (i == c ? 1 : sR) }
        var y = y0
        // the first lines climb into the extra slots as they are sung
        for slot in 1..<currentSlot {
            let previous = c + slot - currentSlot
            if previous < 0 && slot < frame.history { continue }
            out[slot] = y
            y += h(previous) + g
        }
        // long wrapped history may run into the top fade, never push the current line off the window
        let overflow = min(max(y + h(c) + g - frame.winBottom, 0), y - y0)
        if frame.edgeFade > 0 && overflow > 0 {
            for slot in 1..<currentSlot { out[slot] -= overflow }
            y -= overflow
        }
        var i = c
        // (the current line and the next always have their places, however tall the ones before)
        while i <= c + focusAheadLines && (i <= c + 1 || y < frame.winBottom + 60) {
            out[i - c + currentSlot] = y
            y += h(i) + g
            i += 1
        }
        out[0] = y0 - g - h(c - currentSlot)
        // YOI-47 (51): the end of the song as Now Playing's list ends it: once the last line is in the window the lines
        // stop where it ends, and the sung line walks on down
        let endK = n - 1 - c + currentSlot
        if endK >= currentSlot && endK < span && !out[endK].isNaN && !out[currentSlot].isNaN {
            // (its last row resting where the column's fade begins, and above the controls where they sit over the
            // column: whole whether they show or not)
            let fade = focusLyricFadeLine(frame)
            let aboveControls = frame.edgeFade > 0 ? Float.greatestFiniteMagnitude
                : frame.row1 - Float(FocusInkParams.lyricCutGap + FocusInkParams.lyricCutFade)
            let winEnd = max(min(fade.end - fade.length, frame.winBottom - focusEndTail, aboveControls), frame.winTop + frame.rowDp)
            var shift = focusEndShift(winTop: frame.winTop, winEnd: winEnd, rowTop: out[currentSlot],
                                      endBottom: out[endK] + h(n - 1))
            // and never lower than the song's first line sits at its start (a list can't scroll above its top)
            let firstK = currentSlot - c
            if firstK >= 0 && firstK < span && !out[firstK].isNaN {
                let natural = frame.winTop + frame.rowDp * sR + g
                shift = min(shift, max(natural - out[firstK], 0))
            }
            if shift > 0 { for k in out.indices where !out[k].isNaN { out[k] += shift } }
            shifts[c] = max(shift, 0)
        }
        memo[c] = out
        return out
    }

    func top(_ i: Int, when c: Int) -> Float {
        let k = i - c + currentSlot
        return k >= 0 && k < span ? stackAt(c)[k] : .nan
    }

    func shiftAt(_ c: Int) -> Float {
        _ = stackAt(c)
        return shifts[c] ?? 0
    }

    /// The current line c's top and bottom at rest, or nil before the song's first line.
    private func current(_ c: Int) -> (top: Float, bottom: Float)? {
        guard c >= 0, c < n else { return nil }
        let top = stackAt(c)[currentSlot]
        return top.isNaN ? nil : (top, top + hdp(c))
    }

    func room(_ c: Int, _ controlsShown: Float) -> FocusLineRoom {
        // (two columns: the controls sit beside the lyrics, and the window keeps its own overflow)
        guard frame.edgeFade <= 0, frame.row1.isFinite, let line = current(c) else { return .none }
        // as high as a line goes without running onto the cover
        let highest = frame.topGone.isFinite ? frame.topGone + focusLeaveFade : frame.winTop
        let slack = max(frame.winTop - highest, 0)
        func under(_ limit: Float) -> FocusLineRoom {
            let lift = line.bottom - limit
            if lift <= 0 { return .none }
            let drop = Float(sstep(Double(slack), Double(slack + g), Double(lift)))
            return FocusLineRoom(lift: lift, drop: drop, coverGive: max(highest - (line.top - lift), 0))
        }
        let cut = focusLyricCutLine(frame)
        let foot = cut[0] - cut[2] * (1 - focusCutReach)
        let ease = under(foot)
        if controlsShown <= 0 { return ease }
        let gone = frame.row1 - Float(FocusInkParams.lyricCutGap)
        return ease.toward(under(min(gone - focusDimFade, foot)), focusRoomShare(controlsShown))
    }
}

/// Room for the whole current line in a single column: over the title at ease, over the controls while they show. Where
/// it would run past, the lines go up by `lift`; the line before, by then over the cover, steps away (`drop` 0…1); and
/// where even that leaves no room the cover's foot gives way (`coverGive`, points). All zero where the line is whole.
struct FocusLineRoom: Equatable, Sendable {
    var lift: Float = 0
    var drop: Float = 0
    var coverGive: Float = 0
    static let none = FocusLineRoom()

    func toward(_ other: FocusLineRoom, _ t: Float) -> FocusLineRoom {
        FocusLineRoom(lift: lift + (other.lift - lift) * t, drop: drop + (other.drop - drop) * t,
                      coverGive: coverGive + (other.coverGive - coverGive) * t)
    }

    /// One step of the glide to `target` (the share `k` of what is left), landing on it.
    func glide(_ target: FocusLineRoom, _ k: Float) -> FocusLineRoom {
        let next = toward(target, k)
        let left = max(abs(target.lift - next.lift), abs(target.coverGive - next.coverGive))
        return left < 0.25 && abs(target.drop - next.drop) < 0.01 ? target : next
    }
}

/// The current line keeps this much (points) clear of the shown controls' edge.
let focusDimFade: Float = 6
/// The other lines step out whole as their foot comes this near (points) to it.
private let focusLineClear = 10.0
/// The controls are only this far (share) in when the lines under them are gone.
private let focusControlsGate = 0.2
/// A current line may reach this far (share) into the fade toward the title and still read as whole.
private let focusCutReach: Float = 0.25
/// A line is wholly there this far (points) inside the column's foot.
private let focusEdgeIn = 8.0

/// How far the lines have made room for the controls showing by `shown`: ahead of them, so the current one is clear early.
func focusRoomShare(_ shown: Float) -> Float { Float(sstep(0, 0.6, Double(shown))) }

/// `FocusLineRoom` for the line playing at `nowSec`, with the controls showing by `controlsShown`.
func focusLineRoom(_ clock: FocusSongClock, _ metrics: [FocusLineMetric], _ frame: FocusLyricFrame, _ nowSec: Double,
                   _ controlsShown: Float) -> FocusLineRoom {
    let n = clock.lineCount
    if n == 0 || metrics.count < n { return .none }
    return FocusLyricStack(n, metrics, frame).room(clock.lineAt(nowSec), controlsShown)
}

extension FocusSongClock {
    /// Seconds since line `k` started; a line that started before `calmBefore` did so long ago.
    fileprivate func since(_ k: Int, _ nowSec: Double, _ calmBefore: Double) -> Double {
        if k < 0 || lineCount == 0 { return nowSec + 1e3 }
        let start = startSec(min(k, lineCount - 1))
        return start < calmBefore ? 1e3 : nowSec - start
    }

    /// How far (0…1) the stack has scrolled on to the line playing at `nowSec`.
    fileprivate func scrolled(_ nowSec: Double, _ calmBefore: Double) -> Double {
        let idx = lineAt(nowSec)
        let span = interval(idx)
        let progress = min(max(since(idx, nowSec, calmBefore), 0) / min(span, FocusInkParams.scrollSec), 1)
        // each move ends before the next line starts; dense passages come close to an even scroll
        return progress + (focusEase(progress) - progress) * sstep(0.45, 1.3, span)
    }
}

/// Where the stack stands at `nowSec`, in lines: i = line i rests as the current one, i − 0.4 = it has 40 % of its scroll
/// to go. `FocusLyricScroll` takes over from here.
func focusScrollPose(_ clock: FocusSongClock, _ nowSec: Double, calmBefore: Double = -.infinity) -> Float {
    Float(Double(clock.lineAt(nowSec) - 1) + clock.scrolled(nowSec, calmBefore))
}

/// The prototype's pass 1: where every lyric line sits and what it is doing at song time `nowSec`. `reducedMotion` = a
/// static frame (no glides, every exit already gone); `controlsShown` 0…1 = how much the controls show over the column
/// (`FocusLineRoom`). A finite `scroll` (`focusScrollPose`'s lines) carries the stack instead of the clock: it slides,
/// lines come and go at its ends by fading, and none of the ink's own entries and exits run. Lines that started before
/// `calmBefore` (s) have finished theirs. `whole` = false: the caller still moves the lines, and then runs
/// `focusWholeLines` itself.
func focusLineStates(
    _ clock: FocusSongClock,
    _ metrics: [FocusLineMetric],
    _ frame: FocusLyricFrame,
    _ nowSec: Double,
    reducedMotion: Bool = false,
    track: FocusTrackPhase = .none,
    controlsShown: Float = 0,
    scroll: Float = .nan,
    calmBefore: Double = -.infinity,
    whole: Bool = true
) -> [FocusLineState] {
    let n = clock.lineCount
    if n == 0 || metrics.count < n { return [] }
    let carried = !scroll.isNaN
    let stack = FocusLyricStack(n, metrics, frame)
    let sR = stack.sR
    let g = stack.g
    let currentSlot = stack.currentSlot
    func hdp(_ i: Int) -> Float { stack.hdp(i) }
    let idx = carried ? min(max(Int((scroll - 1e-4).rounded(.up)), -1), n - 1) : clock.lineAt(nowSec)
    func since(_ k: Int) -> Double { carried ? 1e3 : clock.since(k, nowSec, calmBefore) }
    let into = max(0.0, since(idx))
    let span = clock.interval(idx)
    let glideSec = min(span, FocusInkParams.leaveGlideSec)
    let cadence = sstep(0.45, 1.3, span)
    let e: Double = carried ? min(max(Double(scroll) - Double(idx - 1), 0), 1)
        : reducedMotion ? 1 : clock.scrolled(nowSec, calmBefore)
    let ca = idx - 1
    // the whole current line keeps its room, moving over with the scroll
    let room = stack.room(ca, controlsShown).toward(stack.room(idx, controlsShown), Float(e))
    let xd = FocusInkParams.exitDur
    let emerge = frame.emergeAt.isNaN ? frame.row1 + Float(FocusInkParams.emerge) : frame.emergeAt
    var out: [FocusLineState] = []
    out.reserveCapacity(16)
    // the oldest line still soaking: the next line pushes it out of the history
    var first = idx - currentSlot
    while first - 1 >= 0 && since(first + currentSlot - 1) < xd && idx - first < 12 { first -= 1 }
    for i in max(first, 0)..<max(min(idx + focusAheadLines + 1, n), max(first, 0)) {
        let rel = i - idx
        if rel > frame.ahead { continue }
        var ya = stack.top(i, when: ca)
        var yb = stack.top(i, when: idx)
        let tsince = rel <= -currentSlot ? since(i + currentSlot) : 0
        // an exit keeps to its own start, even after another line becomes current
        let exitDuration = rel <= -currentSlot ? min(xd, clock.interval(i + currentSlot) * 1.5) : xd
        if rel < -currentSlot {
            if tsince >= exitDuration { continue }
            // (above the window's lines as they sit — lower at the song's end, where they have stopped)
            let glide = reducedMotion ? 1.0 : sstep(0, 1, into / glideSec)
            let sh = stack.shiftAt(ca) + (stack.shiftAt(idx) - stack.shiftAt(ca)) * Float(glide)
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
        if rel == -currentSlot && !carried && !ya.isNaN && !yb.isNaN {
            let x = reducedMotion ? 1.0 : min(1.0, into / glideSec)
            y = Float(Double(ya) + Double(yb - ya) * (1 - (1 - x) * (1 - x)))
        }
        let restH = hdp(i) * sR
        var enP = 0.0
        var opIn = 1.0
        if rel >= 1 {
            let limit = frame.wholePhraseEntry ? emerge - restH : emerge
            let wasIn = ya < limit
            if !(yb < limit) { continue }
            var age = Double.infinity
            if carried {
                if !wasIn { opIn = e }
            } else if !wasIn {
                age = into
            } else {
                for m in 1...2 where stack.top(i, when: idx - m) < limit && !(stack.top(i, when: idx - m - 1) < limit) {
                    age = since(idx - m)
                    break
                }
            }
            if !reducedMotion && age < FocusInkParams.enDur {
                let x = age / FocusInkParams.enDur
                enP = pow(1 - sstep(0, 1, x), 1.3)
                opIn = sstep(0, 0.25, x)
            }
            if frame.wholePhraseEntry {
                // while it scrolls, the incoming block keeps together until all of it clears the title
                opIn *= sstep(0, Double(focusTitleRunOn), Double(frame.winBottom - y - restH))
            }
        } else if rel == 0 && frame.ahead == 0 && idx >= 1 && !reducedMotion && into < FocusInkParams.enDur {
            // no line waits below: the new current one gathers out of the pool as it becomes current
            let x = into / FocusInkParams.enDur
            enP = pow(1 - sstep(0, 1, x), 1.3)
            opIn = sstep(0, 0.25, x)
        } else if rel == 0 && frame.wholePhraseEntry && !(ya < emerge - restH) {
            // a line too tall to wait above the title becomes the current one from out of sight: it shows as it clears
            // the title on its way up, never across it (and in any case once it has come to rest)
            let clear = frame.winBottom - (y - room.lift) - hdp(i) * Float(sc)
            opIn = max(sstep(0, Double(focusTitleRunOn), Double(clear)), sstep(0.9, 1, e))
        }
        let leaves = rel <= -currentSlot && !carried
        var soak = leaves ? (reducedMotion ? 1.0 : min(1.0, tsince / exitDuration)) : 0.0
        var start = leaves ? (reducedMotion ? 1.0 : sstep(0, 0.16, tsince)) : 0.0
        var exitOn = leaves
        // carried, the topmost line fades as it goes: at the end of its slide it is as gone as an exit
        if carried && rel == -currentSlot { opIn *= 1 - e }
        var trEn = false
        let stg = min(max(Double(rel + 1) * 0.09, 0), 0.45)
        let trM = Double(track.m)
        if track.old && trM > 0 {
            soak = max(soak, sstep(stg, stg + 0.55, trM))
            start = max(start, sstep(0, 0.12, trM))
            exitOn = true
        } else if track.new && rel >= -frame.history {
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
        if rel < 0 { opIn *= 1 - Double(stack.room(i + 1, controlsShown).drop) * (rel == -1 ? e : 1) }
        y -= room.lift
        if y > frame.winBottom + 10 { continue }
        let pos = Float(Double(i) - (Double(idx - 1) + e))
        let moving = e < 1.0 || (rel == -currentSlot && into < glideSec) || enP > 0 || ya.isNaN != yb.isNaN
        out.append(FocusLineState(
            index: i, rel: rel, cur: Float(cur), scale: Float(sc), y: y, yCenter: y + hdp(i) * Float(sc) / 2,
            soak: Float(soak), start: Float(start), entry: Float(enP), opacityIn: Float(opIn),
            advX: Float(advX), advY: Float(advY), exitOn: exitOn, trackEntry: trEn,
            tone: focusTone(abs(pos - 1), Float(cur), frame.edgeFade), pos: pos,
            moving: moving && !reducedMotion,
            stirStrength: Float(exitOn ? sstep(0.5, 1.5, clock.interval(i + currentSlot)) : cadence),
            arrival: rel == 0 && !reducedMotion ? Float(min(1, into / min(span, 1.65))) : 0
        ))
    }
    return whole ? focusWholeLines(out, metrics, frame.withRoom(room), controlsShown) : out
}

/// The lines where they are drawn, after every move (the scroll, a seek's glide, a track change). In a single column a
/// line that would cross the shown controls' edge, or run up onto the cover, fades as a whole and is never sliced through
/// its glyphs. It is gone before the controls have come in over it, and back only as they leave. Beside a cover the
/// column's own ends do the same (`focusColumnEdge`).
func focusWholeLines(_ lines: [FocusLineState], _ metrics: [FocusLineMetric], _ frame: FocusLyricFrame,
                     _ controlsShown: Float) -> [FocusLineState] {
    if frame.edgeFade > 0 {
        return lines.map { l in
            guard l.index < metrics.count else { return l }
            var c = l
            c.edge = focusColumnEdge(l, metrics[l.index], frame)
            return c
        }
    }
    let limit = frame.row1 - Float(FocusInkParams.lyricCutGap)
    func gateTo(_ end: Double) -> Double { limit.isFinite ? sstep(0, end, Double(controlsShown)) : 0 }
    let gate = gateTo(focusControlsGate)
    // (the current line is on its way clear by then: it thins as it passes, and is never away)
    let sungGate = gateTo(0.7)
    let highest = frame.topGone.isFinite ? min(frame.winTop, frame.topGone + focusLeaveFade) : .nan
    return lines.map { l in
        guard l.index < metrics.count else { return l }
        let cur = Double(l.cur)
        var k = 1.0
        if gate > 0 {
            let spare = Double(limit - (l.y + metrics[l.index].heightDp * l.scale))
            // the one sung comes up (or stays) as soon as it is off the keys, the others once well clear of them
            let sung = sstep(-FocusInkParams.lyricCutGap * 0.7, 0, spare)
            let other = sstep(0, focusLineClear, spare)
            k = 1 - (gate + (sungGate - gate) * cur) * (1 - (other + (sung - other) * cur))
        }
        // (the current one has its room, the cover's foot gives way — not once its song is leaving; a leaving line goes
        // with its own first row)
        if (l.rel != 0 || l.set == 1) && highest.isFinite {
            let from = l.exitOn ? frame.topGone : highest - focusLeaveFade
            let to = l.exitOn ? frame.winTop : highest
            k *= sstep(Double(from), Double(to), Double(l.y))
        }
        if k >= 1 { return l }
        var c = l
        c.opacityIn = Float(Double(l.opacityIn) * k)
        return c
    }
}

/// How much of `line` the two-column window's ends leave: its long fade toward the foot, taken where the last row stands
/// and laid over the whole line, so a wrapped line whose last row has no room goes with it; and at the top the same by
/// the first row. The current line keeps out of the long fades: it is there once all of it is in the window, whose top it
/// may stand a gap over (the stack lifts it for its last row's sake).
private func focusColumnEdge(_ line: FocusLineState, _ metric: FocusLineMetric, _ frame: FocusLyricFrame) -> Float {
    let height = metric.heightDp * line.scale
    let foot = line.y + height
    let inside = sstep(0, focusEdgeIn, Double(frame.winBottom - foot))
    let fade = focusLyricFadeLine(frame)
    let lastRow = foot - min(height, frame.rowDp * line.scale) / 2
    let down = 1 - sstep(Double(fade.end - fade.length), Double(fade.end), Double(lastRow))
    let top = max(frame.winTop - focusLyricTopFadeGap, 0)
    let up = sstep(Double(top), Double(min(top + focusLyricTopFade, frame.winTop)), Double(line.y))
    let other = down * inside * up
    // (one taller than the window has nowhere to be whole: it stays)
    var sung = 1.0
    if metric.heightDp <= frame.winBottom - frame.winTop {
        let whole = max(frame.winTop - Float(FocusInkParams.gap) - 2, top + 1)
        sung = inside * sstep(Double(top), Double(whole), Double(line.y))
    }
    return Float(other + (sung - other) * Double(line.cur))
}
