import XCTest
@testable import Yoin

/// YOI-70 (Android FocusLyricScrubTest): Focus's hold-and-drag preview of a lyric line, its ×, and the hand back to
/// the live lyrics.
final class FocusLyricScrubTests: XCTestCase {
    private struct FixedClock: FocusSongClock {
        var lineCount: Int
        var lineSec = 4.6
        func startSec(_ i: Int) -> Double { Double(i) * lineSec }
    }

    private let clock = FixedClock(lineCount: 20)
    private let metrics = [FocusLineMetric](repeating: FocusLineMetric(heightDp: 27 * 1.24, widthDp: 200), count: 20)
    private let frame = FocusLyricFrame(winTop: 495, winBottom: 808, row1: 694, lyricX: 28, lyricWidth: 356)

    private func still(_ i: Int) -> [FocusLineState] {
        focusLineStates(clock, metrics, frame, clock.startSec(i) + 1e-3, reducedMotion: true)
    }

    func test_should_moveOnThroughTheSong_when_theFingerGoesUp() {
        let step = FocusScrubParams.stepDp
        XCTAssertEqual(5, focusScrubPosition(anchor: 5, dyDp: 0, lineCount: 20), accuracy: 1e-4)
        XCTAssertEqual(7, focusScrubPosition(anchor: 5, dyDp: -2 * step, lineCount: 20), accuracy: 1e-4)
        XCTAssertEqual(3.5, focusScrubPosition(anchor: 5, dyDp: 1.5 * step, lineCount: 20), accuracy: 1e-4)
        // the stage's own pitch (the phone's smaller type) moves a line per its own rest row
        XCTAssertEqual(6, focusScrubPosition(anchor: 5, dyDp: -40, lineCount: 20, stepDp: 40), accuracy: 1e-4)
    }

    func test_should_stopAtTheSongsEnds_when_dragFarther() {
        XCTAssertEqual(0, focusScrubPosition(anchor: 2, dyDp: 10_000, lineCount: 20))
        XCTAssertEqual(19, focusScrubPosition(anchor: 2, dyDp: -10_000, lineCount: 20))
        XCTAssertEqual(0, focusScrubPosition(anchor: 2, dyDp: -100, lineCount: 0))
    }

    func test_should_showTheLinesStillFrame_when_thePositionIsWhole() {
        let lines = focusScrubLines(7, lineCount: 20, stillAt: still)
        let current = lines.filter { $0.cur > 0.99 }
        XCTAssertEqual(1, current.count)
        XCTAssertEqual(7, current[0].index)
        XCTAssertEqual(still(7).first { $0.index == 7 }!.y, current[0].y, accuracy: 1e-3)
        XCTAssertTrue(lines.allSatisfy(\.moving))
    }

    func test_should_joinTwoStillFrames_when_thePositionIsBetweenLines() {
        let half = focusScrubLines(7.5, lineCount: 20, stillAt: still)
        let a = Dictionary(uniqueKeysWithValues: still(7).map { ($0.index, $0) })
        let b = Dictionary(uniqueKeysWithValues: still(8).map { ($0.index, $0) })
        let line8 = half.first { $0.index == 8 }!
        XCTAssertEqual((a[8]!.y + b[8]!.y) / 2, line8.y, accuracy: 1e-3)
        XCTAssertEqual(0.5, line8.cur, accuracy: 1e-3)
        XCTAssertTrue(half.allSatisfy(\.moving))
    }

    func test_should_fadeALineInOnlyOneFrame_when_joining() {
        let from = Array(still(7).prefix(2))
        let to = Array(still(7).dropFirst(1))
        let joined = focusJoinLines(from, to, 0.25)
        let first = joined.first { $0.index == from[0].index }!
        let last = joined.first { $0.index == to.last!.index }!
        XCTAssertEqual(from[0].entryOp * 0.75, first.entryOp, accuracy: 1e-5)
        XCTAssertEqual(to.last!.entryOp * 0.25, last.entryOp, accuracy: 1e-5)
        XCTAssertEqual(Set(from.map(\.index)).union(to.map(\.index)).count, joined.count)
        // the ends are the frames themselves
        XCTAssertEqual(from, focusJoinLines(from, to, 0))
        XCTAssertEqual(to, focusJoinLines(from, to, 1))
    }

    func test_should_beOnTheCancelMark_when_theFingerIsAboveTheHold() {
        let lift = FocusScrubParams.cancelLift
        XCTAssertTrue(focusScrubOnCancel(100, 200 - lift, startX: 100, startY: 200))
        XCTAssertTrue(focusScrubOnCancel(120, 200 - lift + 20, startX: 100, startY: 200))
        XCTAssertFalse(focusScrubOnCancel(100, 200, startX: 100, startY: 200))
        XCTAssertFalse(focusScrubOnCancel(100, 200 - 2 * lift, startX: 100, startY: 200))
    }

    func test_should_handBackToTheLiveLines_when_theyMatchTheHeldFrame() {
        // the held still frame of line 7 (starts 32.2 s, next 36.8 s) holds while the scroll into it runs
        XCTAssertFalse(focusScrubHandedOver(songSec: 32.2, targetStartSec: 32.2, nextStartSec: 36.8))
        XCTAssertFalse(focusScrubHandedOver(songSec: 32.2 + FocusInkParams.leaveGlideSec - 0.01, targetStartSec: 32.2,
                                            nextStartSec: 36.8))
        XCTAssertTrue(focusScrubHandedOver(songSec: 32.2 + FocusInkParams.leaveGlideSec, targetStartSec: 32.2,
                                           nextStartSec: 36.8))
        // a short line: the next one began first
        XCTAssertTrue(focusScrubHandedOver(songSec: 33.0, targetStartSec: 32.2, nextStartSec: 33.0))
        // the song went somewhere else (a skip, a seek from the bar)
        XCTAssertTrue(focusScrubHandedOver(songSec: 10.0, targetStartSec: 32.2, nextStartSec: 36.8))
        // the last line: only the glide ends it
        XCTAssertFalse(focusScrubHandedOver(songSec: 32.5, targetStartSec: 32.2, nextStartSec: nil))
    }

    func test_should_matchTheStillFrame_when_theLiveLinesHaveScrolledIn() {
        // what makes the hand-back seamless: past the scroll and the glide, the live lines sit where the still ones do
        let live = focusLineStates(clock, metrics, frame, 32.2 + FocusInkParams.leaveGlideSec + 0.01)
        let held = Dictionary(uniqueKeysWithValues: still(7).map { ($0.index, $0) })
        for l in live {
            if let h = held[l.index] { XCTAssertEqual(h.y, l.y, accuracy: 0.5) }
        }
    }
}
