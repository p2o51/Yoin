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

    func test_nowPlayingPresentation_flightChromeReadinessAndInterruptions() {
        let np = NowPlayingPresentation()
        np.pillFrame = CGRect(x: 90, y: 780, width: 220, height: 60)

        // Prewarm keeps chrome and nested controls light while keeping surface glass live
        // so touch-down / long-press never flashes the mini-player pill dark.
        np.prewarm()
        XCTAssertFalse(np.chromeReady)
        XCTAssertTrue(np.glassReady)
        XCTAssertFalse(np.controlsGlassReady)

        // Snap open (e.g. -screen np) makes chrome & glass ready immediately.
        np.snapOpen()
        XCTAssertTrue(np.mounted)
        XCTAssertFalse(np.inFlight)
        XCTAssertTrue(np.chromeReady)
        XCTAssertTrue(np.glassReady)
        XCTAssertTrue(np.controlsGlassReady)

        // Holding / nudging Now Playing in hand (~40 pt) keeps surface glass continuously live
        // so grabbing the card never shifts backdrop color, while dropping nested button glass
        // immediately so dragging never stacks 100+ nested Liquid Glass offscreen passes.
        np.dragChanged(40)
        XCTAssertTrue(np.dragging)
        XCTAssertTrue(np.glassReady)
        XCTAssertFalse(np.controlsGlassReady)
        XCTAssertTrue(np.chromeReady)

        // Pulling down deeply past 0.68 (~80+ pt) drops chrome while keeping the morph's own
        // surface glass continuously live; pulling back up restores chrome (nested button glass
        // returns once the spring settles).
        np.dragChanged(260)
        XCTAssertTrue(np.dragging)
        XCTAssertTrue(np.glassReady)
        XCTAssertFalse(np.controlsGlassReady)
        XCTAssertFalse(np.chromeReady)

        np.dragChanged(0)
        XCTAssertTrue(np.chromeReady)
        XCTAssertTrue(np.glassReady)
        XCTAssertFalse(np.controlsGlassReady)

        // Cancelling a partial pull back open keeps chrome/glass ready.
        let closed = np.dragEnded(40, velocity: 0, predicted: 40)
        XCTAssertFalse(closed)
        XCTAssertTrue(np.chromeReady)
        XCTAssertTrue(np.glassReady)

        // Starting a close clears nested flight chrome/controls while keeping surface glass live
        // all the way down to pill handoff (zero collapse dark→bright jump); immediate reversal re-opens cleanly.
        np.show(false)
        XCTAssertFalse(np.chromeReady)
        XCTAssertTrue(np.glassReady)
        XCTAssertFalse(np.controlsGlassReady)

        np.show(true)
        XCTAssertTrue(np.mounted)
        XCTAssertTrue(np.chromeReady)
        XCTAssertTrue(np.glassReady)

        // iPad panel ⇄ full (`fromPanel`) keeps chrome & glass visible throughout the fold.
        let padNP = NowPlayingPresentation()
        padNP.fromPanel = true
        padNP.show(true)
        XCTAssertTrue(padNP.chromeReady)
        XCTAssertTrue(padNP.glassReady)
        XCTAssertTrue(padNP.controlsGlassReady)
        XCTAssertTrue(padNP.controlsGlassMounted)
        padNP.snapOpen()
        padNP.show(false)
        XCTAssertTrue(padNP.chromeReady)
        XCTAssertTrue(padNP.glassReady)
        XCTAssertTrue(padNP.controlsGlassReady)
        XCTAssertTrue(padNP.controlsGlassMounted)
    }

    func test_nowPlayingPresentation_controlsGlassMountedStaysLiveDuringFadeOutThenUnmounts() async {
        let np = NowPlayingPresentation()
        np.pillFrame = CGRect(x: 90, y: 780, width: 220, height: 60)

        np.prewarm()
        XCTAssertFalse(np.controlsGlassReady)
        XCTAssertFalse(np.controlsGlassMounted)

        np.snapOpen()
        XCTAssertTrue(np.controlsGlassReady)
        XCTAssertTrue(np.controlsGlassMounted)

        // Starting a drag fades the stand-in cover back over the button glass while keeping
        // `controlsGlassMounted` true across the 150 ms fade before switching to `.identity`.
        np.dragChanged(40)
        XCTAssertFalse(np.controlsGlassReady)
        XCTAssertTrue(np.controlsGlassMounted)

        try? await Task.sleep(for: .milliseconds(NowPlayingPresentation.controlsGlassCrossfadeMs + 80))
        XCTAssertFalse(np.controlsGlassReady)
        XCTAssertFalse(np.controlsGlassMounted)

        // Re-opening cancels any pending fade-out unmount.
        np.snapOpen()
        XCTAssertTrue(np.controlsGlassMounted)
        np.show(false)
        XCTAssertFalse(np.controlsGlassReady)
        XCTAssertTrue(np.controlsGlassMounted)
        np.snapOpen()
        try? await Task.sleep(for: .milliseconds(NowPlayingPresentation.controlsGlassCrossfadeMs + 80))
        XCTAssertTrue(np.controlsGlassReady)
        XCTAssertTrue(np.controlsGlassMounted)

        // Two-step open settle: mounts `.yGlassEffect` behind the stand-in cover first,
        // then flips `controlsGlassReady` after the warmup window so the stand-in fades out
        // over already-materialized Liquid Glass.
        let openNP = NowPlayingPresentation()
        openNP.pillFrame = CGRect(x: 90, y: 780, width: 220, height: 60)
        openNP.show(true)
        openNP.stepSpringProgress(NowPlayingPresentation.focusReadyProgress, open: true)
        openNP.finishOpenForFocus()
        XCTAssertFalse(openNP.controlsGlassMounted)
        XCTAssertFalse(openNP.controlsGlassReady)

        try? await Task.sleep(for: .milliseconds(NowPlayingPresentation.controlsGlassStaggerMs + 25))
        XCTAssertTrue(openNP.controlsGlassMounted)
        XCTAssertFalse(openNP.controlsGlassReady)

        try? await Task.sleep(for: .milliseconds(NowPlayingPresentation.controlsGlassMountWarmupMs + 40))
        XCTAssertTrue(openNP.controlsGlassMounted)
        XCTAssertTrue(openNP.controlsGlassReady)
    }

    func test_nowPlayingView_shouldWaitForFocusInkOnlyWhenColdEligibleAndNotDriving() {
        // Cold entry on real player with renderer & eligible layout, not yet driving -> wait for first frame.
        XCTAssertTrue(NowPlayingView.shouldWaitForFocusInk(demo: false, hasRenderer: true, eligible: true, drives: false))
        // Already driving (warm) -> enter immediately.
        XCTAssertFalse(NowPlayingView.shouldWaitForFocusInk(demo: false, hasRenderer: true, eligible: true, drives: true))
        // Demo phone, missing renderer, or ineligible layout -> never wait.
        XCTAssertFalse(NowPlayingView.shouldWaitForFocusInk(demo: true, hasRenderer: true, eligible: true, drives: false))
        XCTAssertFalse(NowPlayingView.shouldWaitForFocusInk(demo: false, hasRenderer: false, eligible: true, drives: false))
        XCTAssertFalse(NowPlayingView.shouldWaitForFocusInk(demo: false, hasRenderer: true, eligible: false, drives: false))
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
