import XCTest

/// The keyboard leaves with Search, by touch (YOI-173): ✕, and a song's menu that leads away from Search.
/// Run on an iPhone simulator showing the software keyboard (no hardware keyboard connected).
final class SearchKeyboardUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = ["-silentAudio", "YES", "-AppleLanguages", "(en)", "-AppleLocale", "en_US",
                               "-screen", "home"]
        app.launch()
    }

    private func openSearch() throws {
        let search = app.buttons["Search"].firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 20))
        search.tap()
        XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 10), "opening Search raises the keyboard")
        Thread.sleep(forTimeInterval: 1)
        guard app.keyboards.firstMatch.frame.minY < app.windows.firstMatch.frame.maxY else {
            throw XCTSkip("a hardware keyboard is connected")
        }
    }

    private func assertKeyboardGone(_ message: String, line: UInt = #line) {
        XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 3), message, line: line)
        // Nothing brings it back once the page has settled.
        Thread.sleep(forTimeInterval: 1.5)
        XCTAssertFalse(app.keyboards.firstMatch.exists, message, line: line)
    }

    func test_should_putTheKeyboardAway_whenSearchIsClosed() throws {
        for query in [nil, "a"] {
            try openSearch()
            if let query { app.typeText(query) }
            app.buttons["Close search"].tap()
            assertKeyboardGone("the keyboard leaves with Search")
        }
        // The bar is back and works.
        try openSearch()
    }

    func test_should_keepTheKeyboardAway_whenASongsMenuLeavesSearch() throws {
        try openSearch()
        app.typeText("a")
        app.buttons["Songs"].firstMatch.tap()
        let song = app.descendants(matching: .any)
            .matching(NSPredicate(format: "label CONTAINS %@", "Late Bus")).firstMatch
        XCTAssertTrue(song.waitForExistence(timeout: 5))
        song.press(forDuration: 1)
        let album = app.buttons["Go to album"].firstMatch
        XCTAssertTrue(album.waitForExistence(timeout: 5))
        album.tap()
        assertKeyboardGone("the sheet doesn't give the keyboard back to a closed Search")
    }
}
