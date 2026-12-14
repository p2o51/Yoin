import XCTest

/// The Inbox widget on the Home Screen (YOI-63, Android #530's device check), driven through SpringBoard: the gallery
/// offers Yoin's Inbox widget, it goes on the Home Screen, and its Paste link key opens Yoin on the Inbox with the
/// clipboard's link kept (the receipt). Needs an English simulator; slow and tied to SpringBoard's own words, so it
/// is for QA runs rather than CI. Screenshots go to `INBOX_SHOT_DIR` when set (`TEST_RUNNER_INBOX_SHOT_DIR`).
final class InboxWidgetUITests: XCTestCase {
    private var springboard: XCUIApplication { XCUIApplication(bundleIdentifier: "com.apple.springboard") }

    override func setUp() {
        continueAfterFailure = false
    }

    private func shot(_ name: String) {
        let image = XCUIScreen.main.screenshot()
        let a = XCTAttachment(screenshot: image)
        a.name = name
        a.lifetime = .keepAlways
        add(a)
        if let dir = ProcessInfo.processInfo.environment["INBOX_SHOT_DIR"] {
            try? image.pngRepresentation.write(to: URL(fileURLWithPath: dir).appendingPathComponent("\(name).png"))
        }
    }

    /// The first of [labels] SpringBoard shows as a button.
    private func button(_ labels: [String], timeout: TimeInterval = 5) -> XCUIElement? {
        let deadline = Date().addingTimeInterval(timeout)
        repeat {
            for label in labels {
                // SpringBoard's labels carry stray spaces (" Add Widget").
                let b = springboard.buttons.matching(NSPredicate(format: "label ==[c] %@ OR label ==[c] %@", label, " \(label)")).firstMatch
                if b.exists { return b }
            }
            usleep(250_000)
        } while Date() < deadline
        return nil
    }

    func test_should_putTheInboxWidgetOnTheHomeScreen_andPasteFromIt() throws {
        // A demo Inbox to land on, then home.
        let app = XCUIApplication()
        app.launchArguments = ["-silentAudio", "YES", "-inboxDemo", "few", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        sleep(3)
        XCUIDevice.shared.press(.home)
        sleep(2)
        // Edit the Home Screen: hold an empty spot, then Edit › Add Widget.
        springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.62)).press(forDuration: 1.6)
        if let edit = button(["Edit"], timeout: 4) { edit.tap() }
        let add = try XCTUnwrap(button(["Add Widget"], timeout: 6), springboard.debugDescription)
        add.tap()
        let search = springboard.searchFields.firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 8), springboard.debugDescription)
        search.tap()
        search.typeText("Yoin")
        sleep(2)
        let yoin = springboard.cells.containing(NSPredicate(format: "label CONTAINS 'Yoin'")).firstMatch
        if yoin.waitForExistence(timeout: 5) { yoin.tap() } else { springboard.staticTexts["Yoin"].firstMatch.tap() }
        sleep(2)
        // Swipe through Yoin's widgets to Inbox (Play, Memory, Inbox).
        for _ in 0..<6 where !springboard.staticTexts["Inbox"].exists {
            springboard.swipeLeft()
            sleep(1)
        }
        XCTAssertTrue(springboard.staticTexts["Inbox"].waitForExistence(timeout: 4), springboard.debugDescription)
        shot("widget-gallery-small-en")
        springboard.swipeLeft()
        sleep(1)
        shot("widget-gallery-medium-en")
        try XCTUnwrap(button(["Add Widget"], timeout: 4), springboard.debugDescription).tap()
        sleep(2)
        if let done = button(["Done"], timeout: 4) { done.tap() } else { XCUIDevice.shared.press(.home) }
        sleep(2)
        shot("widget-home-en")
        // Scan barcode: Yoin on the Inbox, the sheet on its barcode pane (the simulator has no camera: the digits).
        let scan = springboard.buttons["Scan barcode"].firstMatch
        XCTAssertTrue(scan.waitForExistence(timeout: 5), springboard.debugDescription)
        scan.tap()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 10))
        XCTAssertTrue(app.textFields["Enter barcode digits"].waitForExistence(timeout: 10), "the barcode pane")
        sleep(1)
        shot("widget-scan-opened-en")
        // Identify song: the sheet goes straight to the recognition (the microphone question first).
        XCUIDevice.shared.press(.home)
        sleep(2)
        springboard.buttons["Identify song"].firstMatch.tap()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 10))
        sleep(3)
        shot("widget-identify-opened-en")
        XCTAssertFalse(app.textFields["Enter barcode digits"].exists, "a new launch opens the sheet afresh")
        // Paste link, with a Spotify link on the clipboard: Yoin reads it on arrival, and iOS asks first. (A test's
        // tap can't answer that prompt; on a device Allow Paste shows the receipt, as the sheet's own paste does.)
        XCUIDevice.shared.press(.home)
        sleep(2)
        UIPasteboard.general.string = "https://open.spotify.com/album/4m2880jivSbbyEGAKfITCa"
        let paste = springboard.buttons["Paste link"].firstMatch
        XCTAssertTrue(paste.waitForExistence(timeout: 5), springboard.debugDescription)
        paste.tap()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 10))
        // Yoin's main thread waits on the prompt (a pasteboard read blocks until it is answered): look at the system
        // side only.
        sleep(3)
        sleep(1)
        shot("widget-paste-asks-en")
    }
}
