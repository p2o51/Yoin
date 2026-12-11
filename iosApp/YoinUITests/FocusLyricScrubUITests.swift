import XCTest

/// YOI-70: hold and drag the lyrics to preview a line, let go to jump there; let go on the × above the hold and
/// nothing changes — in Focus (the ink stage) and on the expanded Lyrics page. Needs a mock Subsonic server with a
/// song of synced lyrics (`YOIN_SCRUB_SERVER`, default 127.0.0.1:4981, album al1); skipped when nothing answers.
/// Run with `xcrun simctl io <udid> screenshot` in a loop alongside to see the preview mid-gesture.
final class FocusLyricScrubUITests: XCTestCase {
    private let server = ProcessInfo.processInfo.environment["YOIN_SCRUB_SERVER"] ?? "http://127.0.0.1:4981"

    override func setUp() {
        continueAfterFailure = true
    }

    private func serverUp() -> Bool {
        guard let url = URL(string: "\(server)/rest/ping.view?u=demo&p=demo&v=1.16.1&c=qa") else { return false }
        let done = expectation(description: "ping")
        var up = false
        URLSession.shared.dataTask(with: url) { data, _, _ in
            up = data != nil
            done.fulfill()
        }.resume()
        wait(for: [done], timeout: 3)
        return up
    }

    private func launch(_ extra: [String]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-silentAudio", "YES", "-AppleLanguages", "(en)", "-AppleLocale", "en_US",
                               "-openIn.friendsAppsPromptSeen", "YES",
                               "-subsonicURL", server, "-subsonicUser", "demo", "-subsonicPass", "demo",
                               "-serverPlay", "album:al1", "-serverOpenNowPlaying", "YES"] + extra
        app.launch()
        return app
    }

    /// The playhead (s) off the progress bar's "m:ss of m:ss", or nil while it doesn't show.
    private func position(_ app: XCUIApplication) -> Double? {
        let bar = app.otherElements["Playback position"].firstMatch
        guard bar.exists, let v = bar.value as? String, let head = v.components(separatedBy: " of ").first else { return nil }
        let parts = head.split(separator: ":").compactMap { Double($0) }
        guard parts.count == 2 else { return nil }
        return parts[0] * 60 + parts[1]
    }

    private func point(_ app: XCUIApplication, _ x: CGFloat, _ y: CGFloat) -> XCUICoordinate {
        app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: x, dy: y))
    }

    /// Focus: wake the controls (a tap at the title row's right end, where nothing is) and read the playhead.
    private func focusPosition(_ app: XCUIApplication) -> Double? {
        let w = app.windows.firstMatch.frame
        point(app, w.maxX - 6, w.maxY - 120).tap()
        Thread.sleep(forTimeInterval: 1.0)
        return position(app)
    }

    // The mock's songs are short (≈ 26 s of audio): the scrubs go back through the song, so the seek stays inside it
    // and a drag down also shows the page's pull-down leaves a scrub alone.

    func test_should_seekToThePreviewedLine_when_aFocusScrubIsLetGo() throws {
        guard serverUp() else { throw XCTSkip("no mock Subsonic on \(server)") }
        let app = launch(["-npFocus", "YES"])
        XCTAssertTrue(app.buttons["Pause"].waitForExistence(timeout: 30), "the song plays")
        // focus comes in and the song gets a few lines in
        Thread.sleep(forTimeInterval: 12)
        let w = app.windows.firstMatch.frame
        // the lyric column, clear of the transport (the controls show after reading the playhead)
        let hold = point(app, w.width * 0.35, w.height * 0.5)
        let before = focusPosition(app)
        print("YOI-70 focus: before \(String(describing: before))")
        // hold, drag down (back through the song), hold there, let go
        hold.press(forDuration: 0.8, thenDragTo: hold.withOffset(CGVector(dx: 0, dy: 110)),
                   withVelocity: 100, thenHoldForDuration: 2.5)
        XCTAssertTrue(app.buttons["Pause"].exists || app.buttons["Play"].exists || app.staticTexts["Paper Lanterns"].exists,
                      "still on the page (the pull-down never saw the drag)")
        let after = focusPosition(app)
        print("YOI-70 focus: after release \(String(describing: after))")
        if let before, let after {
            XCTAssertLessThan(after, before, "the release jumped back to the previewed line")
        } else {
            XCTFail("no playhead to read")
        }

        // hold, drag onto the × (72 pt up), let go: nothing changes
        let before2 = focusPosition(app)
        let t0 = Date()
        hold.press(forDuration: 0.8, thenDragTo: hold.withOffset(CGVector(dx: 0, dy: -72)),
                   withVelocity: 100, thenHoldForDuration: 2.0)
        let after2 = focusPosition(app)
        let elapsed = Date().timeIntervalSince(t0)
        print("YOI-70 focus: cancel \(String(describing: before2)) → \(String(describing: after2)) in \(elapsed) s")
        if let before2, let after2 {
            XCTAssertLessThan(abs(after2 - before2 - elapsed), 2.5, "let go on the ×: the song plays on where it was")
        }
    }

    func test_should_seekToTheLitLine_when_aLyricsPageScrubIsLetGo() throws {
        guard serverUp() else { throw XCTSkip("no mock Subsonic on \(server)") }
        let app = launch(["-npTab", "lyrics-full"])
        XCTAssertTrue(app.buttons["Pause"].waitForExistence(timeout: 30), "the song plays")
        Thread.sleep(forTimeInterval: 12)
        let w = app.windows.firstMatch.frame
        let hold = point(app, w.width * 0.35, w.height * 0.42)
        let before = position(app)
        print("YOI-70 list: before \(String(describing: before))")
        // hold, drag down (the list follows: earlier lines come to the seat), let go on the lit one
        hold.press(forDuration: 0.8, thenDragTo: hold.withOffset(CGVector(dx: 0, dy: 160)),
                   withVelocity: 100, thenHoldForDuration: 2.5)
        Thread.sleep(forTimeInterval: 1.0)
        let after = position(app)
        print("YOI-70 list: after release \(String(describing: after))")
        if let before, let after {
            XCTAssertLessThan(after, before, "the release jumped back to the lit line")
        } else {
            XCTFail("no playhead to read")
        }

        let before2 = position(app)
        let t0 = Date()
        hold.press(forDuration: 0.8, thenDragTo: hold.withOffset(CGVector(dx: 0, dy: -72)),
                   withVelocity: 100, thenHoldForDuration: 2.0)
        Thread.sleep(forTimeInterval: 1.0)
        let after2 = position(app)
        let elapsed = Date().timeIntervalSince(t0)
        print("YOI-70 list: cancel \(String(describing: before2)) → \(String(describing: after2)) in \(elapsed) s")
        if let before2, let after2 {
            XCTAssertLessThan(abs(after2 - before2 - elapsed), 2.5, "let go on the ×: the song plays on where it was")
        }
    }
}
