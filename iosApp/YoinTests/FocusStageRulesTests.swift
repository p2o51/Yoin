import XCTest
@testable import Yoin

/// The rules between Focus's stage and the page round it: who shows, whose clock moves what, and what a finger meant.
@MainActor
final class FocusStageRulesTests: XCTestCase {
    private struct Clock: FocusSongClock {
        var starts: [Double]
        var lineCount: Int { starts.count }
        func startSec(_ i: Int) -> Double { starts[i] }
    }

    // MARK: the song's clock

    func test_should_notSingTheNextLine_when_thePlayerHasStalled() {
        let c = Clock(starts: [0, 10, 14])
        XCTAssertEqual(9.95, c.interpolatedTime(reported: 9.9, estimate: 9.95), accuracy: 1e-9)
        XCTAssertLessThan(c.interpolatedTime(reported: 9.9, estimate: 10.1), 10)
        XCTAssertEqual(5.35, c.interpolatedTime(reported: 5, estimate: 7), accuracy: 1e-9)
        XCTAssertEqual(20.35, c.interpolatedTime(reported: 20, estimate: 30), accuracy: 1e-9)
    }

    // MARK: who shows

    func test_should_hideTheAppsLyrics_when_theyCarryNoTimes() {
        XCTAssertTrue(focusHidesList(inkDraws: false, none: false, synced: false))
        XCTAssertTrue(focusHidesList(inkDraws: true, none: false, synced: true))
        XCTAssertTrue(focusHidesList(inkDraws: false, none: true, synced: nil))
        // timed, and the ink not ready to take them: the app's list stays
        XCTAssertFalse(focusHidesList(inkDraws: false, none: false, synced: true))
    }

    func test_should_nameTheStatusBar_onlyWhileThePictureIsUnderIt() {
        XCTAssertFalse(focusOwnsStatusBar(0.1, outward: false))
        XCTAssertTrue(focusOwnsStatusBar(0.6, outward: false))
        XCTAssertTrue(focusOwnsStatusBar(1, outward: true))
        XCTAssertFalse(focusOwnsStatusBar(0.5, outward: true))
    }

    func test_should_giveTheTitleItsInkBackAtOnce_when_leaving() {
        // the paper has gone from under it by half-way
        XCTAssertEqual(0, FocusInkClock.fraction(.tones, e: 0.8, entering: false), accuracy: 1e-6)
        XCTAssertEqual(1, FocusInkClock.fraction(.tones, e: 1, entering: false), accuracy: 1e-6)
    }

    func test_should_easeIntoTheWayOut_when_thePageIsAFewFramesBehind() {
        XCTAssertLessThan(focusLeavePace(1 / 60, since: 1 / 60), 1 / 240)
        XCTAssertEqual(1 / 60, focusLeavePace(1 / 60, since: 0.1), accuracy: 1e-9)
        // a long first frame (the page laid out anew) is no leap
        XCTAssertLessThan(focusLeavePace(0.1, since: 0.05), 1 / 30)
    }

    func test_should_standWithoutTheLyrics_onlyBesideTheBigCover() {
        XCTAssertEqual(1, focusTextBeside(twoColumn: true, laid: 0))
        XCTAssertEqual(0, focusTextBeside(twoColumn: true, laid: 1))
        XCTAssertEqual(0, focusTextBeside(twoColumn: false, laid: 0))
    }

    func test_should_forgetTheTitle_when_theBarCarriesIt() {
        let host = FocusInkHost()
        host.titleInk = CGRect(x: 1, y: 2, width: 3, height: 4)
        host.artistInk = host.titleInk
        host.titleTop = 5
        host.titleLeft = 6
        host.titleGone()
        XCTAssertNil(host.titleRect)
        XCTAssertTrue(host.titleTop.isNaN && host.titleLeft.isNaN)
    }

    // MARK: the keys

    func test_should_haveNoKeysOverTheFirstLine_when_entering() {
        XCTAssertEqual(1, focusKeysCap(0))
        XCTAssertEqual(0, focusKeysCap(0.28), accuracy: 1e-6)
        var last: Float = 1
        for i in 0...20 {
            let k = focusKeysCap(Float(i) / 20)
            XCTAssertLessThanOrEqual(k, last)
            last = k
        }
    }

    func test_should_noticeAShorterCount_when_itIsSetWhileWaiting() {
        XCTAssertLessThanOrEqual(LyricToolsIdleRules.nextLook(left: 3), 0.2)
        XCTAssertEqual(0.05, LyricToolsIdleRules.nextLook(left: 0.05), accuracy: 1e-9)
        XCTAssertGreaterThan(LyricToolsIdleRules.nextLook(left: -1), 0)
    }

    // MARK: the cover on its way

    func test_should_softenOnlyTheSidesInTheOpen_when_theCoverTravels() {
        let edges: [Float] = [0, 0.3, 0, 1]
        // half-way: 20 off the left, 60 off the right
        XCTAssertEqual([30, 0, 66, 0], focusCoverSideReach([20, 50, 320, 320], edges, 400, 800, melt: 1))
        // home on the window's edges, and the card before it melts: nothing
        XCTAssertEqual([0, 0, 0, 0], focusCoverSideReach([0, 0, 400, 400], edges, 400, 800, melt: 1))
        XCTAssertEqual([0, 0, 0, 0], focusCoverSideReach([20, 50, 320, 320], edges, 400, 800, melt: 0))
    }

    func test_should_holdTheCoverOnItsPlace_until_theAppsOwnArrives() {
        let h = FocusInkHandoff()
        let rest: [Float] = [24, 110, 300, 300]
        h.step(0, 1 / 60, reduced: false, appCover: rest, appLyricsTop: 440)
        for _ in 0..<120 { h.step(1, 1 / 60, reduced: false, appCover: rest, appLyricsTop: 440) }
        var late = rest
        late[1] += 6
        var held = 0
        for _ in 0..<120 where h.step(0, 1 / 60, reduced: false, appCover: late, appLyricsTop: 440) > 0 { held += 1 }
        // …but not for ever
        XCTAssertEqual(0, h.e)
        let g = FocusInkHandoff()
        g.step(0, 1 / 60, reduced: false, appCover: rest, appLyricsTop: 440)
        for _ in 0..<120 { g.step(1, 1 / 60, reduced: false, appCover: rest, appLyricsTop: 440) }
        var plain = 0
        for _ in 0..<120 where g.step(0, 1 / 60, reduced: false, appCover: rest, appLyricsTop: 440) > 0 { plain += 1 }
        XCTAssertTrue((10...17).contains(held - plain), "held \(held - plain) frames")
    }

    // MARK: About

    func test_should_leaveTheFactsShowing_when_theirNumberChangesHalfWay() async {
        struct Stop: Error {}
        var shows: [Bool] = [], turns = 0, waits = 0
        // the wait for the next page is cut short
        await FocusInkAbout.turnPages(sleep: { _ in
            waits += 1
            if waits > 2 { throw Stop() }
        }, next: { turns += 1 }) { shows.append($0) }
        XCTAssertEqual([false, true], shows)
        XCTAssertEqual(1, turns)
    }

    // MARK: a finger on a line

    private func stage(_ line: @escaping @MainActor (CGPoint) -> FocusLyricTap?) -> (FocusInkTapLayer.TapView, FocusInkHost) {
        let host = FocusInkHost()
        host.ownsLyrics = true
        host.ownsCover = true
        host.stageProgress = 1
        host.controlsAway = true
        host.lyricArea = CGRect(x: 12, y: 446, width: 380, height: 400)
        host.lyricTapAt = line
        let v = FocusInkTapLayer.TapView(frame: CGRect(x: 0, y: 0, width: 420, height: 912))
        v.host = host
        v.active = true
        return (v, host)
    }

    func test_should_playTheLineUnderTheFinger_when_theLinesMakeWayBeforeItLifts() {
        var moved = false
        let (v, host) = stage { _ in moved ? nil : FocusLyricTap(line: 4, startSec: 21, x: 0, y: 0, onText: true) }
        var went: Double?, summons = 0
        v.onLyric = { went = $0 }
        v.onSummon = { summons += 1 }
        let p = CGPoint(x: 100, y: 600)
        XCTAssertTrue(v.point(inside: p, with: nil))
        v.touchDown(at: p)
        // the touch wakes the controls, the lines glide up
        host.controlsAway = false
        moved = true
        v.tap(at: CGPoint(x: 102, y: 601))
        XCTAssertEqual(21, went)
        XCTAssertEqual(4, host.seekRequest?.line)
        XCTAssertEqual(0, summons)
    }

    func test_should_offerEachLineToVoiceOver_when_theInkDrawsThem() throws {
        let (v, host) = stage { _ in nil }
        host.lyricRows = {
            [FocusLyricRow(line: 2, startSec: 8, text: "One", frame: CGRect(x: 0, y: 500, width: 300, height: 30), current: true),
             FocusLyricRow(line: 3, startSec: 12, text: "Two", frame: CGRect(x: 0, y: 540, width: 300, height: 30), current: false)]
        }
        var went: Double?
        v.onLyric = { went = $0 }
        let lines = try XCTUnwrap(v.accessibilityElements as? [UIAccessibilityElement])
        XCTAssertEqual(["One", "Two"], lines.map(\.accessibilityLabel))
        XCTAssertTrue(lines[0].accessibilityTraits.contains(.selected))
        XCTAssertTrue(lines[1].accessibilityActivate())
        XCTAssertEqual(12, went)
        host.ownsLyrics = false
        XCTAssertEqual(0, v.accessibilityElements?.count)
    }

    func test_should_stopGrowing_when_theTextSizeOutgrowsARowOfFixedHeight() {
        XCTAssertEqual(YoinFont.rowSize(36, limit: 1.15, scale: 1), 36)
        XCTAssertEqual(YoinFont.rowSize(36, limit: 1.15, scale: 1.1), 36)
        // the largest text size: 3x; asked for smaller, it lands at 1.15x
        XCTAssertEqual(YoinFont.rowSize(36, limit: 1.15, scale: 3) * 3, 36 * 1.15, accuracy: 0.001)
    }

    func test_should_stopTitlesAtSixtyPoints_when_theTextSizeIsTheLargest() {
        XCTAssertEqual(YoinFont.growth(32, limit: nil), 60.0 / 32)
        XCTAssertEqual(YoinFont.growth(72, limit: nil), 1)
        // what is read, not headed, grows as far as the system goes
        XCTAssertNil(YoinFont.growth(16, limit: nil))
        // a row's own limit counts when it is the smaller
        XCTAssertEqual(YoinFont.growth(32, limit: 1.1), 1.1)
        XCTAssertEqual(YoinFont.growth(16, limit: 1.4), 1.4)
    }
}
