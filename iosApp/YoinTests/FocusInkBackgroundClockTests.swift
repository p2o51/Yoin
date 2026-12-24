import XCTest
@testable import Yoin

/// Android FocusInkBackgroundClockTest and FocusInkGovernorTest: the ink and the paper at 30 Hz of frame time while
/// the lines take every refresh, and what counts as a missed one.
final class FocusInkBackgroundClockTests: XCTestCase {
    /// A frame on every refresh of a `hz` display; the background's draw times.
    private func backgroundFrames(_ hz: Double, seconds: Double = 2, jitter: Double = 0) -> [Double] {
        var clock = FocusInkBackgroundClock()
        var out: [Double] = []
        for i in 0..<Int((seconds * hz).rounded()) {
            // alternate early / late landings, as a display link's timestamps do
            let now = 5 + Double(i) / hz + (i % 2 == 0 ? -jitter : jitter)
            let due = clock.due(now)
            if due { out.append(now) }
            clock.drew(now, background: due)
        }
        return out
    }

    func test_should_drawTheBackgroundAt30Hz_onAnyDisplay() {
        for hz in [60.0, 90, 120] { XCTAssertEqual(60, backgroundFrames(hz).count, "\(hz) Hz") }
        // 144 Hz: every fifth refresh (34.7 ms), never every fourth (27.8 ms)
        XCTAssertEqual(58, backgroundFrames(144).count)
    }

    func test_should_stayAt30Hz_when_refreshesLandEarlyOrLate() {
        XCTAssertEqual(60, backgroundFrames(60, jitter: 0.0005).count)
        XCTAssertEqual(60, backgroundFrames(120, jitter: 0.0005).count)
    }

    func test_should_neverRedrawTheBackgroundSoonerThanThePeriodLessItsSlack() {
        for hz in [60.0, 90, 120, 144] {
            let frames = backgroundFrames(hz, jitter: 0.0003)
            let shortest = zip(frames, frames.dropFirst()).map { $1 - $0 }.min()!
            XCTAssertGreaterThanOrEqual(shortest, focusBackgroundFrame - focusBackgroundSlack, "\(hz) Hz")
        }
    }

    func test_should_beDueAtOnce_beforeAnyDrawAndAfterAReset() {
        var clock = FocusInkBackgroundClock()
        XCTAssertTrue(clock.due(1))
        clock.drew(1, background: true)
        XCTAssertFalse(clock.due(1 + 1.0 / 120))
        clock.reset()
        XCTAssertTrue(clock.due(1 + 1.0 / 120))
    }

    func test_should_oweTheBackground_untilADrawTakesIt() {
        var clock = FocusInkBackgroundClock()
        clock.drew(0.001, background: true)
        XCTAssertFalse(clock.owed)
        clock.drew(0.009, background: false)
        XCTAssertTrue(clock.owed)
        clock.drew(0.035, background: true)
        XCTAssertFalse(clock.owed)
    }

    func test_should_countTimeNotFrames() {
        XCTAssertTrue(focusBackgroundDue(now: 0.05, last: 0))
        XCTAssertFalse(focusBackgroundDue(now: 0.025, last: 0))
    }

    func test_should_judgeAMissAgainst60HzAtMost() {
        let v120 = 1.0 / 120, v60 = 1.0 / 60
        XCTAssertFalse(focusVsyncMissed(gap: v60, shortest: v120), "a 60 Hz refresh after the screen ran at 120")
        XCTAssertTrue(focusVsyncMissed(gap: 2 * v60, shortest: v120))
        XCTAssertTrue(focusVsyncMissed(gap: 2 * v60, shortest: v60))
        XCTAssertFalse(focusVsyncMissed(gap: v60 + 0.001, shortest: v60))
        XCTAssertTrue(focusVsyncMissed(gap: v60 * 1.7, shortest: v60))
        XCTAssertFalse(focusVsyncMissed(gap: 0.1, shortest: .infinity), "nothing seen yet")
    }
}
