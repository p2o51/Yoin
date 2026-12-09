import XCTest

/// YOI-67: full recognition flow (no top-left title -> listening -> converging dots -> Add to Inbox spring).
final class InboxRecognizeUITests: XCTestCase {
    func test_should_recognizeSongWithoutHeader_andAddToInbox() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = [
            "-silentAudio", "YES",
            "-screen", "library-inbox",
            "-inboxDemo", "few",
            "-inboxSheetDemo", "identify",
            "-recognizeDemo", "found",
            "-AppleLanguages", "(en)",
            "-AppleLocale", "en_US",
        ]
        app.launch()

        // Wait for the listening pane to appear and confirm the top-left header is gone.
        let listening = app.staticTexts["Listening…"]
        XCTAssertTrue(listening.waitForExistence(timeout: 15), "listening pane should open")
        XCTAssertFalse(app.staticTexts["Identify song"].exists, "top-left header should be omitted")

        // DemoSongRecognizer listens for ~4 s, then converges into the cover and reveals Add to Inbox.
        let add = app.buttons["Add to Inbox"]
        XCTAssertTrue(add.waitForExistence(timeout: 15), "Add to Inbox button should appear once cover gathers")
        // Pause briefly so recordings show the settled photographic cover before filing into Inbox.
        Thread.sleep(forTimeInterval: 1.5)
        add.tap()

        // The sheet dismisses and the recognized song springs into the top of the Inbox list.
        let landed = app.staticTexts["Get Lucky"]
        XCTAssertTrue(landed.waitForExistence(timeout: 10), "recognized song should appear in Inbox")
        Thread.sleep(forTimeInterval: 1.4)
    }
}
