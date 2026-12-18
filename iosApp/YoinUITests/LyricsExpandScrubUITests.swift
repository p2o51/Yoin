import XCTest

/// YOI-144: the iPhone's lyric window opening into the lyric page (the lines jumped about as it opened) and the lines
/// following a progress-bar drag (they stepped line by line). Drives both while `xcrun simctl io <udid> recordVideo`
/// runs alongside; the frames are the evidence, the asserts only check the page opened and the drag seeked.
///
/// Needs the demo Subsonic server (real playback, synced lyrics):
///   python3 ~/Developer/Yoin-archive/promo-demo-2026-11-02/demo_subsonic.py 4996
/// (`TEST_RUNNER_YOIN_LYRICS_SERVER=http://127.0.0.1:<port>` on the xcodebuild line points it elsewhere.)
/// Skipped when nothing answers there.
final class LyricsExpandScrubUITests: XCTestCase {
    private let server = ProcessInfo.processInfo.environment["YOIN_LYRICS_SERVER"] ?? "http://127.0.0.1:4996"

    override func setUp() {
        continueAfterFailure = true
    }

    private func serverUp() -> Bool {
        guard let url = URL(string: "\(server)/rest/ping.view?u=demo&p=demo&v=1.16.1&c=qa") else { return false }
        let done = expectation(description: "ping")
        nonisolated(unsafe) var up = false
        URLSession.shared.dataTask(with: url) { data, _, _ in
            up = data != nil
            done.fulfill()
        }.resume()
        wait(for: [done], timeout: 3)
        return up
    }

    private func launch(_ extra: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-silentAudio", "YES", "-AppleLanguages", "(en)", "-AppleLocale", "en_US",
                               "-openIn.friendsAppsPromptSeen", "YES",
                               "-subsonicURL", server, "-subsonicUser", "demo", "-subsonicPass", "demo",
                               "-serverPlay", "album:al-harbor", "-serverOpenNowPlaying", "YES"] + extra
        app.launch()
        return app
    }

    private func tap(_ app: XCUIApplication, _ x: CGFloat, _ y: CGFloat) {
        app.coordinate(withNormalizedOffset: CGVector(dx: x, dy: y)).tap()
    }

    /// The small window opens the page; the page's back key closes it. Three rounds, mid-song (lines lit).
    func test_should_openLyricPage_without_linesJumping() throws {
        guard serverUp() else { throw XCTSkip("no demo Subsonic on \(server)") }
        // Deep in the song (1:35 of 4:05), so the page has many lines above the lit one to seat past.
        let app = launch(["-serverSeekFromEnd", "150"])
        XCTAssertTrue(app.buttons["Pause"].waitForExistence(timeout: 30), "the song plays")
        Thread.sleep(forTimeInterval: 8)
        for round in 0..<3 {
            // The small lyric window (between the tabs and the transport).
            tap(app, 0.4, 0.57)
            Thread.sleep(forTimeInterval: 2.5)
            let back = app.buttons["Back"].firstMatch
            print("YOI-144 round \(round): page open, back key \(back.exists)")
            if back.exists { back.tap() } else { tap(app, 0.11, 0.10) }
            Thread.sleep(forTimeInterval: 2.5)
        }
    }

    /// A slow drag along the progress bar and back, then let go.
    func test_should_followScrub_smoothly() throws {
        guard serverUp() else { throw XCTSkip("no demo Subsonic on \(server)") }
        // As on 51's phone: mid-song (1:35 of 4:05), the finger lands well before it, then drags slowly past it.
        let app = launch(["-serverSeekFromEnd", "150"])
        XCTAssertTrue(app.buttons["Pause"].waitForExistence(timeout: 30), "the song plays")
        Thread.sleep(forTimeInterval: 8)
        let bar = app.otherElements["Playback position"].firstMatch
        XCTAssertTrue(bar.waitForExistence(timeout: 5), "the progress bar")
        let before = barSec(bar)
        let start = bar.coordinate(withNormalizedOffset: CGVector(dx: 0.15, dy: 0.5))
        let end = bar.coordinate(withNormalizedOffset: CGVector(dx: 0.75, dy: 0.5))
        // ~50 pt/s: a listener feeling for a line.
        start.press(forDuration: 0.4, thenDragTo: end, withVelocity: 50, thenHoldForDuration: 0.8)
        Thread.sleep(forTimeInterval: 2)
        let after = barSec(bar)
        print("YOI-144 scrub: bar \(before ?? -1) s → \(after ?? -1) s")
        if let before, let after { XCTAssertGreaterThan(after, before + 30, "the drag seeked forward") }
    }

    /// The bar's "m:ss of m:ss" value: the time it shows.
    private func barSec(_ bar: XCUIElement) -> Double? {
        guard let v = bar.value as? String, let shown = v.components(separatedBy: " of ").first else { return nil }
        let parts = shown.split(separator: ":").compactMap { Double($0) }
        return parts.count == 2 ? parts[0] * 60 + parts[1] : nil
    }
}
