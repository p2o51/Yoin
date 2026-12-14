import XCTest
@testable import Yoin

/// Android FocusSecondNotesTest / FocusLikeTest / FocusFirstNotesTest (YOI-47, #499): the like gate, the lyric track
/// change, the long fade to the title, the dimming under the controls, the end of the song, the controls' tap priority.
final class FocusSecondNotesTests: XCTestCase {
    private struct FixedClock: FocusSongClock {
        var lineCount: Int
        var lineSec = 4.6
        func startSec(_ i: Int) -> Double { Double(i) * lineSec }
    }

    /// The prototype's phone (412 × 915): window from 495, PAUSE row at 694, the title at 808.
    private let frame = FocusLyricFrame(winTop: 495, winBottom: 808, row1: 694, lyricX: 28, lyricWidth: 356)

    // MARK: The like

    func test_should_likeOnlyAnUnlikedSong_when_doubleTapped() {
        let gate = FocusLikeGate()
        XCTAssertFalse(gate.shouldLike(songId: "a", starred: true, now: 0))
        XCTAssertTrue(gate.shouldLike(songId: "a", starred: false, now: 0))
    }

    func test_should_holdASecondLike_when_theFirstHasNotLandedYet() {
        let gate = FocusLikeGate()
        XCTAssertTrue(gate.shouldLike(songId: "a", starred: false, now: 10))
        // the state hasn't answered yet: a second double tap must not reach the ♡ toggle (it would unlike)
        XCTAssertFalse(gate.shouldLike(songId: "a", starred: false, now: 11))
        // another song is its own like
        XCTAssertTrue(gate.shouldLike(songId: "b", starred: false, now: 11))
        // long after, a song that is (somehow) still unliked can be liked again
        XCTAssertTrue(gate.shouldLike(songId: "a", starred: false, now: 10 + FocusLikeGate.defaultHoldSec + 0.1))
    }

    // MARK: The lyrics' track change

    func test_should_settleTheSprings_when_readLikeNowPlayingsLyricTransition() {
        let s = FocusLyricSwap.slide
        XCTAssertEqual(0, s.at(0), accuracy: 1e-6)
        XCTAssertEqual(1, s.at(s.sec + 0.01), accuracy: 1e-6)
        XCTAssertGreaterThan(s.sec, 0.2)
        XCTAssertLessThan(s.sec, 2)
        // the leaving lines are under the gate when the coming ones start
        XCTAssertEqual(FocusLyricSwap.inGate, 1 - FocusLyricSwap.fadeOutK.at(FocusLyricSwap.inStartSec), accuracy: 0.01)
    }

    @MainActor func test_should_letTheOldLinesDissolveUpwardFirst_when_theSongChanges() {
        let swap = FocusLyricSwap()
        let old = FocusInkTrackLyrics(key: "old", starts: [0, 4, 8], layouts: [], widthDp: 300)
        swap.start(from: old, fromAtlas: nil, fromSec: 5, toKey: "new", direction: 1)
        // no glyphs for the old song: nothing to dissolve, the new one may come in at once
        XCTAssertNil(swap.old)
        swap.step(0.016, inReady: true)
        swap.step(0.016, inReady: true)
        XCTAssertTrue(swap.entering("new"))
        XCTAssertGreaterThan(swap.inAlpha(), 0)
        XCTAssertGreaterThan(swap.inDrop(), 0.5)
        var t = 0.0
        while t < FocusLyricSwap.inSec + 0.1 {
            swap.step(0.016, inReady: true)
            t += 0.016
        }
        XCTAssertFalse(swap.entering("new"))
        XCTAssertNil(swap.inKey)
    }

    func test_should_keepHalfTheSlotsForTheLeavingBlock_when_bothSongsShow() {
        func line(_ i: Int, op: Float = 1, set: Int = 0) -> FocusLineState {
            FocusLineState(index: i, rel: 0, cur: 0, scale: 1, y: 0, yCenter: 0, soak: 0, start: 0, entry: 0,
                           opacityIn: op, advX: 0, advY: 0, exitOn: false, trackEntry: false, tone: 0, pos: 0,
                           entryOp: 1, set: set)
        }
        let own = (0..<20).map { line($0) }
        let leaving = (0..<20).map { line($0, set: 1) }
        let out = focusSwapLines(own, leaving, max: 16)
        XCTAssertEqual(16, out.count)
        XCTAssertEqual(8, out.filter { $0.set == 1 }.count)
        // unseen coming lines take no slot
        let unseen = (0..<20).map { line($0, op: 0) }
        XCTAssertEqual(16, focusSwapLines(unseen, leaving, max: 16).filter { $0.set == 1 }.count)
    }

    // MARK: The column down to the title

    func test_should_fadeLongTowardTheTitle_when_theColumnRunsOnUnderTheControls() {
        let cut = focusLyricCutLine(frame)
        XCTAssertEqual(804, cut[0], accuracy: 1e-4)
        XCTAssertEqual(1, cut[1])
        // 36 % of the window, and starting no higher than the controls' top (the lines above them stay whole)
        XCTAssertEqual(min(313 * focusLyricFadeShare, 804 - (694 - 16)), cut[2], accuracy: 1e-3)
        XCTAssertGreaterThanOrEqual(cut[0] - cut[2], 694 - 16)
        XCTAssertEqual(1, focusLyricCut(600, frame, 0), accuracy: 1e-6)
        XCTAssertEqual(0, focusLyricCut(804, frame, 0), accuracy: 1e-6)
        let mid = focusLyricCut(760, frame, 0)
        XCTAssertGreaterThan(mid, 0.05)
        XCTAssertLessThan(mid, 0.95)
    }

    func test_should_dimTheLinesUnderTheControls_when_theyShow() {
        let shown = focusLyricCut(740, frame, 1)
        let away = focusLyricCut(740, frame, 0)
        XCTAssertEqual(shown, away * (1 - focusControlsDim), accuracy: 1e-5)
        XCTAssertEqual(focusLyricCut(600, frame, 1), 1, accuracy: 1e-6)
    }

    func test_should_keepAShortFade_when_theWindowHoldsTwoLines() {
        let short = FocusLyricFrame(winTop: 600, winBottom: 760, row1: 700, lyricX: 28, lyricWidth: 356, edgeFade: 1)
        XCTAssertEqual(focusLyricFadeMin, focusLyricCutLine(short)[2])
        let tall = FocusLyricFrame(winTop: 100, winBottom: 1100, row1: 1076, lyricX: 600, lyricWidth: 400, edgeFade: 1)
        XCTAssertEqual(focusLyricFadeMax, focusLyricCutLine(tall)[2])
    }

    // MARK: The end of the song

    func test_should_stopTheLinesWhereTheLastEnds_when_theSongNearsItsEnd() {
        XCTAssertEqual(0, focusEndShift(winTop: 495, winEnd: 638, rowTop: 520, endBottom: 900), accuracy: 0.01)
        XCTAssertEqual(38, focusEndShift(winTop: 495, winEnd: 638, rowTop: 520, endBottom: 600), accuracy: 0.01)
        let n = 12
        let clock = FixedClock(lineCount: n)
        let metrics = [FocusLineMetric](repeating: FocusLineMetric(heightDp: 38.4, widthDp: 200), count: n)
        let lines = focusLineStates(clock, metrics, frame, Double(n - 1) * 4.6 + 3, reducedMotion: true)
        let last = lines.first { $0.index == n - 1 }!
        let current = lines.first { $0.rel == 0 }!
        XCTAssertEqual(n - 1, current.index)
        // the sung line walked down: below the window's usual seat
        XCTAssertGreaterThan(current.y, frame.winTop + 40)
        // and the last line ends above the controls, whole
        XCTAssertLessThanOrEqual(last.y + 38.4, frame.row1 - Float(FocusInkParams.lyricCutGap + FocusInkParams.lyricCutFade) + 0.5)
    }

    // MARK: Taps and the pull-down

    func test_should_giveTheControlsTheirTaps_when_theyShow() {
        let r = CGRect(x: 20, y: 700, width: 360, height: 120)
        XCTAssertTrue(focusTapOnControls(CGPoint(x: 100, y: 690), controls: r, margin: 16))
        XCTAssertFalse(focusTapOnControls(CGPoint(x: 100, y: 680), controls: r, margin: 16))
        XCTAssertFalse(focusTapOnControls(CGPoint(x: 100, y: 690), controls: nil, margin: 16))
    }

    func test_should_previewOnlyAFifthOfTheClose_when_pulledInFocus() {
        // YOI-65 (Android #525): 1:1 at first, a rubber band toward a fifth of the close, never past it
        XCTAssertEqual(0, focusPullTravel(0, closeTravel: 874))
        XCTAssertEqual(0, focusPullTravel(-40, closeTravel: 874))
        XCTAssertEqual(10, focusPullTravel(10, closeTravel: 874), accuracy: 0.5)
        let cap = 874 * focusPullPreviewShare
        XCTAssertLessThan(focusPullTravel(140, closeTravel: 874), 140)
        XCTAssertLessThan(focusPullTravel(5000, closeTravel: 874), cap + 1e-3)
        XCTAssertGreaterThan(focusPullTravel(5000, closeTravel: 874), cap * 0.99)
        XCTAssertLessThanOrEqual(focusPullTravel(1e6, closeTravel: 20000), focusPullPreviewMax)
    }

    func test_should_scaleEachEdgesReach_when_anEdgeEasesIn() {
        var lay = FocusInkLayout.phone(412, 915)
        let none = focusCoverReach([0, 0, 412, 412], lay, 0.3, 1)
        lay.edges = [0, 0.5, 0, 1]
        let half = focusCoverReach([0, 0, 412, 412], lay, 0.3, 1)
        XCTAssertLessThan(half[1], none[1])
        XCTAssertEqual(none[3] + (none[1] - half[1]), half[3], accuracy: 1e-3)
    }
}
