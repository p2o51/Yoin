import XCTest

/// Verifies Memories' full pull-down + first-attempt swipe-up dismiss cycle.
/// Regression guard for the `MemoriesPagePose` structural-identity bug where
/// crossing `radius > 0.1` tore down `MemoriesView` mid-drag, killing the
/// first upward swipe and flashing a freshly re-dealt deck.
final class MemoriesSwipeDismissUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = ["-demo", "YES", "-silentAudio", "YES",
                               "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
    }

    private var homeAccount: XCUIElement { app.buttons["Account"].firstMatch }
    private var closeMemoriesPill: XCUIElement { app.buttons["Close Memories, back to Home"].firstMatch }

    private func pullDownMemories() {
        XCTAssertTrue(homeAccount.waitForExistence(timeout: 15), "Home should load in demo mode")
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.25))
        let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.85))
        start.press(forDuration: 0.05, thenDragTo: end)
        XCTAssertTrue(closeMemoriesPill.waitForExistence(timeout: 6), "Pulling down from Home should open Memories")
        // Wait for the settle spring to land at q == 0 (radius == 0) before swiping up.
        Thread.sleep(forTimeInterval: 0.9)
    }

    func test_should_dismissMemoriesOnFirstSwipeUp_fromCardAndFromTopBar() {
        // 1. Pull down to open, then dismiss on the VERY FIRST upward drag on the card body.
        pullDownMemories()

        let cardStart = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.62))
        let cardEnd = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.15))
        cardStart.press(forDuration: 0.02, thenDragTo: cardEnd, withVelocity: .fast, thenHoldForDuration: 0)

        XCTAssertTrue(closeMemoriesPill.waitForNonExistence(timeout: 4),
                      "Memories should dismiss back to Home on the very first upward swipe from the card")
        XCTAssertTrue(homeAccount.waitForExistence(timeout: 4), "Home should be interactive after first swipe-up dismiss")

        // 2. Pull down a second time, then dismiss on the VERY FIRST upward drag from the top bar.
        pullDownMemories()

        let barStart = closeMemoriesPill.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        let barEnd = barStart.withOffset(CGVector(dx: 0, dy: -160))
        barStart.press(forDuration: 0.02, thenDragTo: barEnd, withVelocity: .fast, thenHoldForDuration: 0)

        XCTAssertTrue(closeMemoriesPill.waitForNonExistence(timeout: 4),
                      "Memories should dismiss back to Home on the very first upward swipe from the top bar")
        XCTAssertTrue(homeAccount.waitForExistence(timeout: 4), "Home should be interactive after bar swipe-up dismiss")
    }
}
