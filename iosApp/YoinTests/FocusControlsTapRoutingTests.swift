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
        // a line every 38 pt from the window top, running on under the transport
        host.lineHits = (0..<9).map { CGRect(x: 24, y: 470 + CGFloat($0) * 38, width: 340, height: 28) }
        host.lineHitIndex = Array(0..<9)
        host.lineHitStart = (0..<9).map { Double($0) * 4 }
        let v = FocusInkTapLayer.TapView(frame: CGRect(x: 0, y: 0, width: 420, height: 912))
        v.host = host
        v.active = true
        return (v, host)
    }

    func test_should_letPauseTakeItsTap_when_aLyricLineRunsUnderIt() {
        let (v, host) = layer()
        let p = CGPoint(x: play.midX, y: play.midY)
        XCTAssertNotNil(host.hitLine(p), "the fixture puts a line's tap rect under PLAY")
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
}
