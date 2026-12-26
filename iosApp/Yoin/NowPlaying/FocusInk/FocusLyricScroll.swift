import Foundation

/// The lyric stack while the song's clock does not simply run (Android FocusLyricScroll): a finger on the progress bar, a
/// seek. The lines' places come from song time, so a clock that skips seconds between two frames made them skip rows too.
/// Here the stack is carried on the list's own spring toward the line under the finger (`focusLineStates`' `scroll`, in
/// lines), keeping its speed as that line changes, and hands back to the clock once it rests there: the same pose, so
/// nothing moves.
///
/// It only goes where the glyphs are. A long sweep outruns their drawing: the stack then keeps sliding and takes up the
/// new lines a whole number of rows on, instead of leaving the column empty.
final class FocusLyricScroll {
    /// The stack's place (lines) while it is carried.
    private(set) var at = Float.nan
    private(set) var speed: Float = 0
    private(set) var on = false
    /// Lines that started before this (s) take no more part in the ink: the stack was carried past them.
    private(set) var calmBefore = -Double.infinity
    private var pose = Float.nan

    private static let stiffness: Float = 700
    /// (the list never swings past the line either)
    private static let damping: Float = 1
    /// The stack is never further behind the finger than this (lines): past it, it skips whole rows.
    private static let maxLag: Float = 5
    private static let restAt: Float = 0.002
    private static let restSpeed: Float = 0.02

    func reset() {
        on = false
        at = .nan
        speed = 0
        pose = .nan
        calmBefore = -.infinity
    }

    /// A tapped line plays from its start (`FocusSeekGlide` moves the lines): the clock's again from `startSec`.
    func release(_ startSec: Double) {
        on = false
        speed = 0
        calmBefore = startSec
    }

    /// Take the stack where it stands.
    func hold() {
        if on || pose.isNaN { return }
        on = true
        at = pose
        speed = 0
    }

    /// One frame: the place to draw the stack at, or NaN while the clock carries it. `scrubbing`: a finger is on the
    /// progress bar; `jumped`: the song's time just skipped. `held`: the lines whose glyphs are drawn, with `above` and
    /// `below` the lines a current one needs round it.
    func step(_ dt: Double, _ clock: FocusSongClock, _ nowSec: Double, scrubbing: Bool, jumped: Bool, reduced: Bool = false,
              held: ClosedRange<Int>? = nil, above: Int = 0, below: Int = 0) -> Float {
        let n = clock.lineCount
        if n == 0 {
            reset()
            return .nan
        }
        if scrubbing || jumped { hold() }
        if !on {
            pose = reduced ? Float(clock.lineAt(nowSec)) : focusScrollPose(clock, nowSec, calmBefore: calmBefore)
            return .nan
        }
        let target = Float(clock.lineAt(nowSec))
        var lo: Float = -1
        var hi = Float(n - 1)
        if let held {
            let first = held.lowerBound <= 0 ? -1 : Float(held.lowerBound + above)
            let last = held.upperBound >= n - 1 ? Float(n - 1) : Float(held.upperBound - below)
            if first <= last {
                lo = first
                hi = last
            }
        }
        let aim = min(max(target, lo), hi)
        if reduced {
            at = aim
            speed = 0
        } else {
            skip(aim, lo, hi)
            pull(dt, aim)
        }
        if !scrubbing && aim == target && abs(at - target) < Self.restAt && abs(speed) < Self.restSpeed {
            on = false
            at = target
            speed = 0
            pose = target
            calmBefore = nowSec
            return .nan
        }
        return at
    }

    /// Whole rows only: the lines change, their rows' places don't.
    private func skip(_ aim: Float, _ lo: Float, _ hi: Float) {
        let lag = at - aim
        if abs(lag) > Self.maxLag { at -= (lag < 0 ? -1 : 1) * (abs(lag) - Self.maxLag).rounded(.up) }
        if at < lo - 1e-3 { at += (lo - at).rounded(.up) }
        if at > hi + 1e-3 { at -= (at - hi).rounded(.up) }
        if at < lo - 1e-3 { at = lo }
    }

    private func pull(_ dt: Double, _ aim: Float) {
        var left = min(max(Float(dt), 0), 0.1)
        let damp = 2 * Self.damping * Self.stiffness.squareRoot()
        while left > 1e-6 {
            let h = min(left, 0.002)
            speed += (Self.stiffness * (aim - at) - damp * speed) * h
            at += speed * h
            left -= h
        }
    }
}
