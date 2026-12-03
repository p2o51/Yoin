import SwiftUI
import XCTest
@testable import Yoin

@MainActor
final class SwiftUIMotionAndScrapbookParityTests: XCTestCase {
    func test_nowPlayingPresentation_hasFlightRequiresBothPillAndPageFrames() {
        let np = NowPlayingPresentation()
        XCTAssertFalse(np.hasFlight(.cover))
        XCTAssertFalse(np.hasFlight(.title))

        np.pillCoverFrame = CGRect(x: 20, y: 800, width: 40, height: 40)
        XCTAssertFalse(np.hasFlight(.cover), "page cover frame not measured yet")

        np.pageCoverFrame = CGRect(x: 32, y: 120, width: 320, height: 320)
        XCTAssertTrue(np.hasFlight(.cover))

        np.pillTitleFrame = CGRect(x: 70, y: 806, width: 120, height: 18)
        XCTAssertFalse(np.hasFlight(.title), "page title frame not measured yet")

        np.pageTitleFrame = CGRect(x: 24, y: 470, width: 300, height: 42)
        XCTAssertTrue(np.hasFlight(.title))
    }

    func test_memoriesPresentation_prewarmMountsWithoutOpeningAndClearsOnPull() {
        let p = MemoriesPresentation()
        var openChanges: [Bool] = []
        p.onOpenChange = { openChanges.append($0) }

        XCTAssertFalse(p.mounted)
        XCTAssertFalse(p.isOpen)

        p.prewarm()
        XCTAssertTrue(p.mounted)
        XCTAssertTrue(p.warming)
        XCTAssertFalse(p.isOpen)
        XCTAssertEqual(p.fraction, 1, accuracy: 0.0001)
        XCTAssertTrue(openChanges.isEmpty, "prewarm must not emit open state changes")

        p.pull(80)
        XCTAssertFalse(p.warming)
        XCTAssertTrue(p.mounted)
        XCTAssertTrue(p.dragging)
        XCTAssertLessThan(p.fraction, 1)

        p.snapClosed()
        XCTAssertFalse(p.mounted)
        XCTAssertFalse(p.warming)
        XCTAssertFalse(p.dragging)
    }

    func test_memoriesPresentation_pullDealsOnceAcrossPrewarmPullAndCommit() {
        let p = MemoriesPresentation()
        p.containerHeight = 800
        p.open(focus: "stale-album")
        p.snapClosed()
        let beforePull = p.openCount

        p.prewarm()
        XCTAssertNil(p.focusAlbumId, "prewarm must clear stale focusAlbumId before MemoriesView deals")
        XCTAssertEqual(p.openCount, beforePull + 1)

        p.pull(500)
        XCTAssertEqual(p.openCount, beforePull + 1)

        let opened = p.pullEnded(velocity: 400)
        XCTAssertTrue(opened)
        XCTAssertEqual(p.openCount, beforePull + 1, "committing a pull must not re-shuffle the already-visible deck")
        p.snapClosed()
    }

    func test_memoriesPresentation_coldPullDealsOnceWithoutPrewarm() {
        let p = MemoriesPresentation()
        p.containerHeight = 800
        let beforePull = p.openCount

        p.pull(480)
        XCTAssertEqual(p.openCount, beforePull + 1)

        let opened = p.pullEnded(velocity: 500)
        XCTAssertTrue(opened)
        XCTAssertEqual(p.openCount, beforePull + 1)
        p.snapClosed()
    }

    func test_memoriesPageShape_returnsPureRectAtZeroRadiusAndRoundedWhenRetreating() {
        let bleed = EdgeInsets(top: 50, leading: 0, bottom: 34, trailing: 0)
        let rect = CGRect(x: 0, y: 0, width: 400, height: 700)
        let expectedFull = CGRect(x: 0, y: -50, width: 400, height: 784)

        let flat = MemoriesPageShape(bottomRadius: 0, bleed: bleed).path(in: rect)
        XCTAssertEqual(flat.boundingRect, expectedFull)
        XCTAssertEqual(flat.cgPath.boundingBoxOfPath, expectedFull)

        let rounded = MemoriesPageShape(bottomRadius: 28, bleed: bleed, minHeight: 800).path(in: rect)
        XCTAssertEqual(rounded.boundingRect.width, expectedFull.width, accuracy: 0.5)
        XCTAssertEqual(rounded.boundingRect.height, 800, accuracy: 0.5)
        XCTAssertNotEqual(flat, rounded)
    }

    func test_memoriesView_cardHeightIgnoresBottomSafeAreaExpansionDuringUpwardDrag() {
        // Simulates iPhone Air (`containerHeight = 912`, `safeTop = 68`, `geoHeight = 748`)
        // while `MemoriesPagePose` offsets upward through the bottom safe-area band.
        XCTAssertEqual(MemoriesView.cardHeight(geoHeight: 748, containerHeight: 912, safeTop: 68), 844)
        // Compact/split window where `geoHeight` is already larger than `containerHeight - safeTop`.
        XCTAssertEqual(MemoriesView.cardHeight(geoHeight: 600, containerHeight: 620, safeTop: 40), 600)
    }

    func test_memoriesPresentation_settleSpringDoesNotOvershootOpenClamp() {
        let spring = MemoriesPresentation.settleSpring
        var minValue: CGFloat = 1
        for step in 0...80 {
            let t = Double(step) * 0.01
            let delta: CGFloat = spring.value(target: CGFloat(-1), initialVelocity: CGFloat(0), time: t)
            let v: CGFloat = 1 + delta
            minValue = min(minValue, v)
        }
        XCTAssertGreaterThanOrEqual(minValue, -0.005, "settleSpring must not slam past 0 clamp and bounce back")
    }
}
