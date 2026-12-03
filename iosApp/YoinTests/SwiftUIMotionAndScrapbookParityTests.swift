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
