import XCTest

/// The song sheet's record row on the mock song (Android TrackMenuRecordRow, owner 2026-12-03): a tap on the bar
/// rates where it lands, a sideways drag rates along it, a vertical swipe from the bar still takes the sheet down,
/// and the note button leaves for the Scrapbook. Screenshots go to `RECORD_SHOT_DIR` when set.
final class SongSheetRecordUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = ["-silentAudio", "YES", "-screen", "song-menu", "-AppleLanguages", "(en)",
                               "-AppleLocale", "en_US"]
        app.launch()
    }

    private func shot(_ name: String) {
        let image = XCUIScreen.main.screenshot()
        let a = XCTAttachment(screenshot: image)
        a.name = name
        a.lifetime = .keepAlways
        add(a)
        if let dir = ProcessInfo.processInfo.environment["RECORD_SHOT_DIR"] {
            try? image.pngRepresentation.write(to: URL(fileURLWithPath: dir).appendingPathComponent("\(name).png"))
        }
    }

    private var bar: XCUIElement { app.descendants(matching: .any)["Rating"].firstMatch }

    private func score(_ element: XCUIElement) -> Double? {
        (element.value as? String)?.split(separator: ",").first.flatMap { Double($0.trimmingCharacters(in: .whitespaces)) }
    }

    func test_should_rateOnATapAndASidewaysDrag_andLetAVerticalSwipeTakeTheSheet() {
        XCTAssertTrue(bar.waitForExistence(timeout: 15), "the record row is on the sheet")
        sleep(1)
        bar.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        sleep(1)
        XCTAssertEqual(score(bar) ?? -1, 5, accuracy: 0.11, "a tap rates where it lands")
        shot("record-tap")

        let from = bar.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.5))
        from.press(forDuration: 0.05, thenDragTo: bar.coordinate(withNormalizedOffset: CGVector(dx: 0.86, dy: 0.5)))
        sleep(1)
        XCTAssertEqual(score(bar) ?? -1, 8.6, accuracy: 0.31, "a sideways drag rates along the bar")
        XCTAssertTrue(bar.exists, "the sheet stayed up")
        shot("record-drag")

        let start = bar.coordinate(withNormalizedOffset: CGVector(dx: 0.4, dy: 0.5))
        start.press(forDuration: 0.05, thenDragTo: start.withOffset(CGVector(dx: 0, dy: 500)),
                    withVelocity: .fast, thenHoldForDuration: 0)
        XCTAssertTrue(bar.waitForNonExistence(timeout: 5), "a vertical swipe from the bar takes the sheet down")
    }

    func test_should_leaveForTheScrapbook_when_theNoteButtonIsTapped() {
        let note = app.buttons["View in Scrapbook"]
        XCTAssertTrue(note.waitForExistence(timeout: 15))
        sleep(1)
        note.tap()
        XCTAssertTrue(bar.waitForNonExistence(timeout: 5), "the sheet went down")
        sleep(3)
        shot("record-scrapbook")
    }
}
