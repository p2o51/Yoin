import XCTest
@testable import Yoin

/// Android FocusLyricScrollTest: dragging the progress bar in Focus, the stack slides to the line under the finger, has
/// no jump on release, and never runs ahead of its glyphs.
final class FocusLyricScrollTests: XCTestCase {
    private struct Clock: FocusSongClock {
        var lineCount = 60
        func startSec(_ i: Int) -> Double { 2 + Double(i) * 3.2 }
    }

    private static let clock = Clock()
    private static let dt = 1 / 60.0

    /// Plays the finger's or the player's time per frame and keeps each frame's lines.
    private final class Run {
        // one, two and three rows
        let metrics = (0..<60).map { FocusLineMetric(heightDp: 34 * Float(1 + $0 % 3), widthDp: 300) }
        let frame = FocusLyricFrame(winTop: 400, winBottom: 760, row1: 640, lyricX: 28, lyricWidth: 356)
        let scroll = FocusLyricScroll()
        var frames: [[FocusLineState]] = []
        var place: [Float] = []

        func step(_ sec: Double, scrubbing: Bool, jumped: Bool = false, reduced: Bool = false,
                  held: ClosedRange<Int>? = nil, old: Bool = false) {
            let at = old ? .nan : scroll.step(dt, clock, sec, scrubbing: scrubbing, jumped: jumped, reduced: reduced,
                                              held: held, above: 2, below: 3)
            frames.append(focusLineStates(clock, metrics, frame, sec, reducedMotion: reduced, scroll: at,
                                          calmBefore: scroll.calmBefore))
            place.append(at.isNaN ? focusScrollPose(clock, sec, calmBefore: scroll.calmBefore) : at)
        }

        /// The finger reports every other frame.
        func drag(_ from: Double, _ to: Double, _ count: Int, reduced: Bool = false, old: Bool = false) {
            for f in 0..<count {
                step(from + (to - from) * Double((f / 2) * 2) / Double(count - 1), scrubbing: true, reduced: reduced, old: old)
            }
        }

        func play(_ from: Double, _ count: Int, old: Bool = false) {
            for f in 0..<count { step(from + Double(f) * dt, scrubbing: false, old: old) }
        }

        /// The most a line in sight moves between two frames (points).
        func maxStep(_ from: Int = 1) -> Float {
            func seen(_ l: FocusLineState) -> Bool { l.opacityIn * l.entryOp * (1 - l.soak) > 0.05 }
            var most: Float = 0
            for f in from..<frames.count {
                for l in frames[f] where seen(l) {
                    if let was = frames[f - 1].first(where: { $0.index == l.index && seen($0) }) { most = max(most, abs(l.y - was.y)) }
                }
            }
            return most
        }
    }

    private var clock: Clock { Self.clock }

    func test_should_slideWithTheFinger_insteadOfSteppingFromLineToLine() {
        for (from, to) in [(20.0, 90.0), (120.0, 60.0)] {
            let now = Run(), before = Run()
            now.play(from - 1, 60)
            now.drag(from, to, 110)
            before.play(from - 1, 60, old: true)
            before.drag(from, to, 110, old: true)
            XCTAssertGreaterThan(before.maxStep(), 80, "the clock alone")
            XCTAssertLessThan(now.maxStep(), 36, "\(from) to \(to)")
            // and it keeps up: never more than a couple of lines behind
            XCTAssertLessThan(abs(now.place.last! - Float(clock.lineAt(to))), 2.5)
        }
    }

    func test_should_settleWithoutAJump_andPlayOnFromThere() {
        let r = Run()
        r.play(19, 60)
        r.drag(20, 70.3, 90)
        let released = r.frames.count
        r.play(70.3, 240)
        // it goes on slowing down from the drag's own speed
        XCTAssertLessThan(r.maxStep(released), 36)
        XCTAssertFalse(r.scroll.on, "the clock has the lines again")
        // the handover and the next line's own scroll
        XCTAssertLessThan(r.maxStep(r.frames.count - 180), 12)
        XCTAssertEqual(Float(clock.lineAt(70.3 + 239 * Self.dt)), r.place.last!, accuracy: 1)
    }

    func test_should_restInExactlyTheClocksPose_when_itHandsBack() {
        let sec = clock.startSec(20) + 1.4
        let r = Run()
        r.drag(30, sec, 40)
        var f = 0
        while r.scroll.on && f < 300 {
            r.step(sec, scrubbing: false)
            f += 1
        }
        XCTAssertFalse(r.scroll.on)
        func seen(_ l: [FocusLineState]) -> [FocusLineState] { l.filter { $0.opacityIn * $0.entryOp * (1 - $0.soak) > 0.02 } }
        let carried = seen(r.frames[r.frames.count - 2]), own = seen(r.frames.last!)
        XCTAssertEqual(own.map(\.index), carried.map(\.index))
        for (a, b) in zip(own, carried) {
            XCTAssertEqual(a.y, b.y, accuracy: 0.5, "line \(a.index)")
            XCTAssertEqual(a.cur, b.cur, accuracy: 0.02)
        }
        // a line it was carried past has no exit left to play in the ink
        XCTAssertTrue(r.frames.last!.allSatisfy { !($0.exitOn && $0.soak < 1) })
    }

    func test_should_makeNoInkOfTheLinesItPasses() {
        let r = Run()
        r.drag(20, 90, 80)
        XCTAssertTrue(r.frames.dropFirst().allSatisfy { $0.allSatisfy { !$0.exitOn && $0.entry <= 0 } })
    }

    func test_should_neverLeaveTheLinesWhoseGlyphsAreDrawn_onASweepAcrossTheSong() {
        // the drawing is twelve frames behind the finger
        for (from, to) in [(3.0, 190.0), (190.0, 3.0)] {
            let r = Run()
            var asked: [ClosedRange<Int>] = []
            let k = clock.lineAt(from)
            var held = max(k - 4, 0)...min(k + 5, 59)
            for f in 0..<60 {
                let sec = from + (to - from) * min(Double(f) / 21, 1)
                asked.append(focusCarriedWindow(clock.lineAt(sec), above: 2, below: 3, 60)!)
                if asked.count > 12 { held = asked.removeFirst() }
                r.step(sec, scrubbing: f < 22, held: held)
                let shown = r.frames.last!.filter { $0.opacityIn * $0.entryOp > 0.05 && (-1...2).contains($0.rel) }
                XCTAssertFalse(shown.isEmpty, "frame \(f): no lyric")
                XCTAssertTrue(shown.allSatisfy { held.contains($0.index) }, "frame \(f): \(shown.map(\.index)) of \(held)")
            }
            XCTAssertEqual(Float(clock.lineAt(to)), r.place.last!, accuracy: 0.6)
        }
    }

    func test_should_keepTheRowsInPlace_when_itSkipsAhead() {
        let r = Run()
        r.step(3, scrubbing: false)
        r.step(170, scrubbing: true)
        // whole rows: the fraction of a line it was at is still there, so no line sits between two rows
        let moved = r.place[1] - r.place[0]
        XCTAssertEqual(0, moved - moved.rounded(), accuracy: 0.35)
        XCTAssertLessThanOrEqual(Float(clock.lineAt(170)) - r.place[1], 5.01)
    }

    func test_should_cutToTheLine_withReducedMotion() {
        let r = Run()
        r.drag(20, 60, 30, reduced: true)
        for f in r.frames { XCTAssertEqual(1, f.first { $0.rel == 0 }!.cur) }
        XCTAssertEqual(Float(clock.lineAt(60 - 40.0 / 29)), r.place.last!, accuracy: 1)
    }

    func test_should_slideToASeekToo_when_theSongJumps() {
        let r = Run()
        r.play(30, 60)
        let at = r.frames.count
        r.step(80, scrubbing: false, jumped: true)
        XCTAssertTrue(r.scroll.on)
        r.play(80 + Self.dt, 90)
        XCTAssertFalse(r.scroll.on)
        // (the first frame may skip whole rows; from then on it is a slide over the last five lines, ~340 pt)
        XCTAssertLessThan(r.maxStep(at + 1), 80)
    }
}
