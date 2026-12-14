import XCTest
@testable import Yoin

/// iPad's now-playing pill (Android #505, YOI-52): how wide it gets and when its playback keys show.
@MainActor
final class PadBarKeysTests: XCTestCase {
    func testPlayerTakesFullWidthWhereItFits() {
        // A 13" iPad (1032 wide): nav ~300, room to spare.
        XCTAssertEqual(PadDockMetrics.playerWidth(dockWidth: 1032, navWidth: 300), PadDockMetrics.playerWidth)
    }

    func testPlayerNarrowsBesideTheNavAndNeverBelowTheOldWidth() {
        // 744 (iPad mini portrait): 744 − 48 − 300 − 12 = 384.
        XCTAssertEqual(PadDockMetrics.playerWidth(dockWidth: 744, navWidth: 300), 384)
        XCTAssertEqual(PadDockMetrics.playerWidth(dockWidth: 600, navWidth: 300), PadDockMetrics.playerMinWidth)
    }

    func testKeysNeedTheirRoom() {
        // Android reveals the keys from a 340dp pill; four keys 40 apart.
        XCTAssertEqual(PadDockMetrics.keysMinWidth, 340)
        XCTAssertEqual(BarTransportKeys.width, 160)
        XCTAssertLessThan(PadDockMetrics.playerMinWidth, PadDockMetrics.keysMinWidth,
                          "the narrowest player drops the keys rather than the title")
        // At full width the title keeps the room Android's merged layout keeps (~140).
        let title = PadDockMetrics.playerWidth - 9 - 42 - 10 - BarTransportKeys.width - BarTransportKeys.endInset - 4
        XCTAssertGreaterThanOrEqual(title, 140)
    }

    func testRepeatStepsAllOneOff() {
        XCTAssertEqual(RepeatMode.all.next, .one)
        XCTAssertEqual(RepeatMode.one.next, .off)
        XCTAssertEqual(RepeatMode.off.next, .all)
    }
}
