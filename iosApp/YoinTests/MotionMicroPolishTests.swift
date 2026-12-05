import UIKit
import XCTest
@testable import Yoin

@MainActor
final class MotionMicroPolishTests: XCTestCase {
    override func tearDown() {
        AlbumPopGate.release(by: UUID())
        super.tearDown()
    }

    /// Item 1: lifting Memories keeps a tiny non-zero opacity floor on `.safeAreaBar` so iOS's
    /// soft scroll-edge blur turns on while Memories' opaque card still covers the bottom band,
    /// avoiding a binary 0% -> 100% blur pop at q ≈ 0.29.
    func test_memoriesBarRetreat_keepsOpacityFloorOnlyWhileMemoriesLifts() {
        XCTAssertEqual(MemoriesBarRetreat.retreatOpacity(hide: 0.99, memoriesHide: 0.99), 0.02, accuracy: 0.0001)
        XCTAssertEqual(MemoriesBarRetreat.retreatOpacity(hide: 0.75, memoriesHide: 0.75), 0.02, accuracy: 0.0001)
        XCTAssertEqual(MemoriesBarRetreat.retreatOffsetY(hide: 0.80, memoriesHide: 0.80), 112, accuracy: 0.01)

        // Normal scroll-hide (memoriesHide == 0) still fades all the way to 0.
        XCTAssertEqual(MemoriesBarRetreat.retreatOpacity(hide: 0.80, memoriesHide: 0), 0, accuracy: 0.0001)
        XCTAssertEqual(MemoriesBarRetreat.retreatOffsetY(hide: 0.80, memoriesHide: 0), 96, accuracy: 0.01)
    }

    /// Item 3: long-pressing the mini-player pill cancels the touch-down prewarm immediately so
    /// `WorldRecede` hands off straight to `SheetRise` instead of waiting 1.2 s and snapping.
    func test_nowPlayingPresentation_cancelPrewarmUnmountsWhenNotOpen() {
        let np = NowPlayingPresentation()
        np.prewarm()
        XCTAssertTrue(np.mounted)
        XCTAssertTrue(np.warming)

        np.cancelPrewarm()
        XCTAssertFalse(np.warming)
        XCTAssertFalse(np.mounted)
    }

    func test_nowPlayingPresentation_cancelPrewarmDoesNotTearDownOpenPage() {
        let np = NowPlayingPresentation()
        np.show(true)
        XCTAssertTrue(np.mounted)
        XCTAssertFalse(np.warming)

        np.cancelPrewarm()
        XCTAssertTrue(np.mounted)
    }

    /// Item 5: on a VC with a `.zoom` `preferredTransition`, UIKit's parallax nav-pop recognizers
    /// must not begin (letting `ZoomInteractiveDismissLeadingEdgePan` track the finger 1:1 and cancel),
    /// whereas standard pushed VCs still allow both edge and content pop gestures, and page 2 of
    /// an album still routes the left-edge swipe to the album pager.
    func test_navPopDelegate_yieldsToZoomTransitionAndPreservesStandardPush() {
        let root = UIViewController()
        let nav = UINavigationController(rootViewController: root)
        _ = nav.view // triggers viewDidLoad

        let standardChild = UIViewController()
        nav.pushViewController(standardChild, animated: false)

        let gateID = UUID()
        AlbumPopGate.claim(false, by: gateID) { _, _, _ in }
        defer { AlbumPopGate.release(by: gateID) }

        if let edgePop = nav.interactivePopGestureRecognizer {
            XCTAssertTrue(nav.gestureRecognizerShouldBegin(edgePop))
        }
        if let contentPop = nav.interactiveContentPopGestureRecognizer {
            XCTAssertTrue(nav.gestureRecognizerShouldBegin(contentPop))
        }

        let zoomChild = UIViewController()
        zoomChild.preferredTransition = .zoom(sourceViewProvider: { _ in nil })
        nav.pushViewController(zoomChild, animated: false)

        if let edgePop = nav.interactivePopGestureRecognizer {
            XCTAssertFalse(nav.gestureRecognizerShouldBegin(edgePop))
            let other = UIPanGestureRecognizer()
            zoomChild.view.addGestureRecognizer(other)
            XCTAssertFalse(nav.gestureRecognizer(edgePop, shouldBeRequiredToFailBy: other))
        }
        if let contentPop = nav.interactiveContentPopGestureRecognizer {
            XCTAssertFalse(nav.gestureRecognizerShouldBegin(contentPop))
        }

        // Page 2 (blocksPop == true): custom album edge pager still takes the left edge.
        AlbumPopGate.set(true, by: gateID)
        let albumEdge = nav.view.gestureRecognizers?.first { $0.name == "yoin.albumEdgePager" }
        XCTAssertNotNil(albumEdge)
        if let albumEdge {
            XCTAssertTrue(nav.gestureRecognizerShouldBegin(albumEdge))
        }
    }
}
