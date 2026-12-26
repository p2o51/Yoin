import XCTest
@testable import Yoin

/// The app's side of Focus v15 runs on the stage's clock (FocusInkClock): its e(t) is the handoff's own, and its
/// phases are the entry's, so the layout, the chrome and the list move with the cover (Android round 7c).
@MainActor
final class FocusInkClockTests: XCTestCase {
    /// FocusInkHandoff stepped at 120 Hz from rest toward `target`, e after `t` seconds.
    private func handoffE(after t: Double, entering: Bool) -> Float {
        let h = FocusInkHandoff()
        if !entering { for _ in 0..<240 { h.step(1, 1.0 / 120, reduced: false, appCover: nil, appLyricsTop: .nan) } }
        var e: Float = h.e
        for _ in 0..<Int((t * 120).rounded()) {
            e = h.step(entering ? 1 : 0, 1.0 / 120, reduced: false, appCover: nil, appLyricsTop: .nan)
        }
        return e
    }

    func test_should_matchTheHandoffsOwnProgress_when_entering() {
        for t in stride(from: 0.05, through: 0.6, by: 0.05) {
            let clock = FocusInkClock.progress(t, entering: true)
            XCTAssertEqual(clock, Double(handoffE(after: t, entering: true)), accuracy: 0.02, "t \(t)")
        }
    }

    func test_should_matchTheHandoffsOwnProgress_when_leaving() {
        for t in stride(from: 0.05, through: 0.3, by: 0.05) {
            let clock = FocusInkClock.progress(t, entering: false)
            XCTAssertEqual(clock, Double(handoffE(after: t, entering: false)), accuracy: 0.03, "t \(t)")
        }
    }

    func test_should_settleWithinTheScriptsDurations_when_entering_orLeaving() {
        XCTAssertEqual(FocusInkClock.progress(FocusInkClock.duration(entering: true, reduced: false), entering: true), 1, accuracy: 1e-9)
        XCTAssertLessThan(FocusInkClock.progress(0.5, entering: true), 1)
        let out = FocusInkClock.duration(entering: false, reduced: false)
        XCTAssertEqual(FocusInkClock.progress(0, entering: false), 1, accuracy: 1e-9)
        XCTAssertEqual(FocusInkClock.progress(out, entering: false), 0, accuracy: 1e-9)
        XCTAssertTrue((0.15...0.30).contains(out), "\(out)")
    }

    func test_should_followThePhaseCurves_when_animatingTheApp() {
        // the pose is the cover's sink (entry geo, exit x²(2 − x)); the chrome is gone by e .33; the list leaves by e .50
        for e in stride(from: 0.0, through: 1.0, by: 0.05) {
            let en = focusEntry(Float(e))
            XCTAssertEqual(FocusInkClock.fraction(.pose, e: e, entering: true), Double(en.geo), accuracy: 1e-6)
            XCTAssertEqual(FocusInkClock.fraction(.pose, e: e, entering: false), e * e * (2 - e), accuracy: 1e-5)
        }
        XCTAssertEqual(FocusInkClock.fraction(.chrome, e: 0.33, entering: true), 1, accuracy: 1e-6)
        XCTAssertEqual(FocusInkClock.fraction(.list, e: 0.5, entering: true), 1, accuracy: 1e-6)
        XCTAssertEqual(FocusInkClock.fraction(.list, e: 0.12, entering: true), 0, accuracy: 1e-6)
    }

    func test_should_runEveryPhaseMonotonically_when_entering_orLeaving() {
        for phase in [FocusInkClock.Phase.pose, .chrome, .list, .tones] {
            for entering in [true, false] {
                let dur = FocusInkClock.duration(entering: entering, reduced: false)
                var last = -1.0
                for i in 0...120 {
                    let e = FocusInkClock.progress(Double(i) / 120 * dur, entering: entering)
                    // the change done so far (what FocusInkPhaseAnimation scales the value by)
                    let f = entering ? FocusInkClock.fraction(phase, e: e, entering: true)
                                     : 1 - FocusInkClock.fraction(phase, e: e, entering: false)
                    XCTAssertGreaterThanOrEqual(f, last - 1e-9, "\(phase) \(entering)")
                    last = f
                }
                XCTAssertEqual(last, 1, accuracy: 1e-6, "\(phase) \(entering)")
            }
        }
    }
}
