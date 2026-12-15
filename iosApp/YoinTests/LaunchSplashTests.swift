import CoreGraphics
import Foundation
import XCTest
@testable import Yoin

@MainActor
final class LaunchSplashTests: XCTestCase {
    func testStateMachineWaitingToLanded() {
        let splash = LaunchSplash()
        XCTAssertEqual(splash.phase, .idle)
        XCTAssertFalse(splash.coversHome)
        XCTAssertFalse(splash.overlayVisible)

        splash.begin(now: 100)
        XCTAssertEqual(splash.phase, .waiting)
        XCTAssertTrue(splash.coversHome)
        XCTAssertTrue(splash.overlayVisible)
        XCTAssertEqual(splash.sinceLaunch(now: 100.35), 0.35, accuracy: 0.0001)

        splash.onHomeShown()
        splash.onHomeReady()
        XCTAssertTrue(splash.homeShown)
        XCTAssertTrue(splash.homeReady)

        let target = LaunchSplash.MarkTarget(
            box: CGRect(x: 16, y: 72, width: 56, height: 56),
            armRGBA: LaunchSplash.brandRGBA,
            lineRGBA: LaunchSplash.whiteRGBA
        )
        splash.reportMark(target)
        XCTAssertEqual(splash.markTarget, target)

        splash.land()
        XCTAssertEqual(splash.phase, .landed)
        XCTAssertFalse(splash.coversHome)
        XCTAssertNil(splash.markTarget)

        // Late mark reports or duplicate transitions are ignored once landed.
        splash.reportMark(target)
        XCTAssertNil(splash.markTarget)
        splash.skip()
        XCTAssertEqual(splash.phase, .landed)

        splash.finishOverlay()
        XCTAssertFalse(splash.overlayVisible)
    }

    func testStateMachineSkipAndAwaitHandoff() async {
        let splash = LaunchSplash()
        splash.begin(now: 10)
        splash.onHomeCovered()
        XCTAssertTrue(splash.homeCovered)

        let waiter = Task { @MainActor in
            await splash.awaitHandoff(timeout: 2.0)
        }
        try? await Task.sleep(for: .milliseconds(20))
        splash.skip()
        let resolved = await waiter.value
        XCTAssertEqual(resolved, .skipped)
        XCTAssertEqual(splash.phase, .skipped)
    }

    func testStartMarkRectOpticallyCentresPivotOnEveryScreenSize() {
        let sizes = [
            CGSize(width: 402, height: 874),    // iPhone 17 Pro portrait
            CGSize(width: 1032, height: 1376),  // iPad Pro 13" portrait
            CGSize(width: 1376, height: 1032),  // iPad Pro 13" landscape
        ]
        for size in sizes {
            let rect = LaunchSplash.startMarkRect(in: size)
            XCTAssertEqual(rect.width, LaunchSplash.markSide, accuracy: 0.001)
            XCTAssertEqual(rect.height, LaunchSplash.markSide, accuracy: 0.001)

            // The mark's optical pivot (492, 496) in 1024 space must land on the exact screen centre.
            let pivotX = rect.minX + (LaunchSplash.markPivot.x / YoinMarkPaths.viewBox) * rect.width
            let pivotY = rect.minY + (LaunchSplash.markPivot.y / YoinMarkPaths.viewBox) * rect.height
            XCTAssertEqual(pivotX, size.width / 2, accuracy: 0.001)
            XCTAssertEqual(pivotY, size.height / 2, accuracy: 0.001)
        }
    }

    func testFlightEasingAndSmoothstep() {
        XCTAssertEqual(LaunchSplash.flightEasing(-0.2), 0, accuracy: 0.0001)
        XCTAssertEqual(LaunchSplash.flightEasing(0), 0, accuracy: 0.0001)
        XCTAssertEqual(LaunchSplash.flightEasing(1), 1, accuracy: 0.0001)
        XCTAssertEqual(LaunchSplash.flightEasing(1.5), 1, accuracy: 0.0001)

        // Material 3 emphasized (0.2, 0, 0, 1) passes analytically through (0.2, 0.5) at u = 0.5 and settles gently.
        let e20 = LaunchSplash.flightEasing(0.2)
        let e50 = LaunchSplash.flightEasing(0.5)
        let e80 = LaunchSplash.flightEasing(0.8)
        XCTAssertEqual(e20, 0.5, accuracy: 0.001)
        XCTAssertGreaterThan(e50, 0.8)
        XCTAssertGreaterThan(e80, e50)
        XCTAssertLessThan(e80, 1.0)

        XCTAssertEqual(LaunchSplash.smoothstep(0.15, 0.85, 0.0), 0, accuracy: 0.0001)
        XCTAssertEqual(LaunchSplash.smoothstep(0.15, 0.85, 0.5), 0.5, accuracy: 0.0001)
        XCTAssertEqual(LaunchSplash.smoothstep(0.15, 0.85, 1.0), 1, accuracy: 0.0001)
    }

    func testShouldRunAtLaunchRules() {
        XCTAssertTrue(LaunchSplash.shouldRunAtLaunch(baseScreen: "home", doodleGallery: false, isUnitTestHost: false))
        XCTAssertTrue(LaunchSplash.shouldRunAtLaunch(baseScreen: "home-bottom", doodleGallery: false, isUnitTestHost: false))
        XCTAssertFalse(LaunchSplash.shouldRunAtLaunch(baseScreen: "home", doodleGallery: false, isUnitTestHost: true))
        XCTAssertFalse(LaunchSplash.shouldRunAtLaunch(baseScreen: "home", doodleGallery: true, isUnitTestHost: false))
        XCTAssertFalse(LaunchSplash.shouldRunAtLaunch(baseScreen: "np", doodleGallery: false, isUnitTestHost: false))
        XCTAssertFalse(LaunchSplash.shouldRunAtLaunch(baseScreen: "album", doodleGallery: false, isUnitTestHost: false))
        XCTAssertFalse(LaunchSplash.shouldRunAtLaunch(baseScreen: "library", doodleGallery: false, isUnitTestHost: false))
    }
}
