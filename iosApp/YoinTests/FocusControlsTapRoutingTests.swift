import UIKit
import XCTest
@testable import Yoin

/// YOI-66: Focus's tap layer lies over the whole page; the controls must keep their taps even where the ink lyric
/// lines (and their tap rects) run on under the transport.
@MainActor
final class FocusControlsTapRoutingTests: XCTestCase {
    /// An iPhone column: the lyric lines from 470 down past the transport (PLAY at 24…137 × 644…700).
    private let play = CGRect(x: 24, y: 644, width: 113, height: 56)
    private let transport = CGRect(x: 24, y: 644, width: 372, height: 130)

    /// The view holds its host weakly: callers keep the returned host alive.
    private func layer(controlsAway: Bool = false) -> (FocusInkTapLayer.TapView, FocusInkHost) {
        let host = FocusInkHost()
        host.ownsLyrics = true
        host.ownsCover = true
        host.stageProgress = 1
        host.stageCover = CGRect(x: 0, y: 0, width: 420, height: 420)
        host.controlsRect = transport
        host.controlsAway = controlsAway
        // the lyric column from the window top down to the title, under the transport
        host.lyricArea = CGRect(x: 12, y: 446, width: 380, height: 400)
        let v = FocusInkTapLayer.TapView(frame: CGRect(x: 0, y: 0, width: 420, height: 912))
        v.host = host
        v.active = true
        return (v, host)
    }

    func test_should_letPauseTakeItsTap_when_aLyricLineRunsUnderIt() {
        let (v, host) = layer()
        let p = CGPoint(x: play.midX, y: play.midY)
        XCTAssertTrue(host.onLyrics(p), "the fixture puts the lyric column under PLAY")
        XCTAssertFalse(v.point(inside: p, with: nil), "PLAY / PAUSE keeps its tap (YOI-66)")
        // and round it, within the margin
        XCTAssertFalse(v.point(inside: CGPoint(x: play.midX, y: play.minY - 12), with: nil))
    }

    func test_should_stillAnswerTheLyrics_when_tappedAboveTheControls() {
        let (v, host) = layer()
        defer { withExtendedLifetime(host) {} }
        XCTAssertTrue(v.point(inside: CGPoint(x: 100, y: 480), with: nil))
    }

    func test_should_summonTheControls_when_theyHaveSteppedAway() {
        // at ease the transport is hidden and takes no taps: the first tap there only brings it back
        let (v, host) = layer(controlsAway: true)
        defer { withExtendedLifetime(host) {} }
        XCTAssertTrue(v.point(inside: CGPoint(x: play.midX, y: play.midY), with: nil))
    }

    // MARK: Android FocusLyricTapTest: a tapped line plays from its start

    private func line(onText: Bool) -> FocusLyricTap { FocusLyricTap(line: 3, startSec: 12.5, x: 80, y: 34, onText: onText) }

    func test_should_playFromTheLine_when_aLyricIsTapped() {
        for away in [false, true] {
            let (v, host) = layer(controlsAway: away)
            var went: Double?, exits = 0, summons = 0
            v.onLyric = { went = $0 }
            v.onCover = { exits += 1 }
            v.onSummon = { summons += 1 }
            host.lyricTapAt = { _ in self.line(onText: false) }
            XCTAssertTrue(v.point(inside: CGPoint(x: 100, y: 480), with: nil))
            v.tap(at: CGPoint(x: 100, y: 480))
            XCTAssertEqual(12.5, went, "controls away: \(away)")
            XCTAssertEqual(3, host.seekRequest?.line)
            XCTAssertNil(host.summonRequest)
            XCTAssertEqual(0, exits + summons)
        }
    }

    func test_should_leaveTheCoverItsTap_exceptOnTheWordsOverItsFoot() {
        let (v, host) = layer()
        var went: Double?, exits = 0
        v.onLyric = { went = $0 }
        v.onCover = { exits += 1 }
        host.lyricTapAt = { _ in self.line(onText: false) }
        v.tap(at: CGPoint(x: 100, y: 410))
        XCTAssertEqual(1, exits)
        XCTAssertNil(went)
        host.lyricTapAt = { _ in self.line(onText: true) }
        v.tap(at: CGPoint(x: 100, y: 410))
        XCTAssertEqual(1, exits)
        XCTAssertEqual(12.5, went)
    }

    func test_should_onlyStir_when_noLineStandsUnderTheFinger() {
        let (v, host) = layer()
        var went: Double?
        v.onLyric = { went = $0 }
        v.tap(at: CGPoint(x: 100, y: 480))
        XCTAssertNil(went)
        XCTAssertNotNil(host.stirRequest)
        XCTAssertNil(host.seekRequest)
    }
}
