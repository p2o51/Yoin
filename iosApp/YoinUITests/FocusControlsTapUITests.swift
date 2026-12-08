import XCTest

/// YOI-66: in Focus (the ink stage), PAUSE / PLAY must take its own taps — not the lyric lines the stage draws under
/// (or near) the transport. Needs the demo Subsonic server (real playback, synced lyrics):
///   python3 ~/Developer/Yoin-archive/promo-demo-2026-11-02/demo_subsonic.py 4996
/// Skipped when nothing answers there. Run with `xcrun simctl io <udid> recordVideo` alongside to see it.
final class FocusControlsTapUITests: XCTestCase {
    private let server = "http://127.0.0.1:4996"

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

    func test_should_togglePlayback_when_pauseIsTappedInFocus() throws {
        guard serverUp() else { throw XCTSkip("no demo Subsonic on \(server)") }
        let app = XCUIApplication()
        app.launchArguments = ["-silentAudio", "YES", "-AppleLanguages", "(en)", "-AppleLocale", "en_US",
                               "-subsonicURL", server, "-subsonicUser", "demo", "-subsonicPass", "demo",
                               "-serverPlay", "album:al-harbor", "-serverOpenNowPlaying", "YES", "-npFocus", "YES"]
        app.launch()
        // the page opens, the song plays, its lyrics load, focus comes in (4 s after the page) and settles
        let pause = app.buttons["Pause"]
        XCTAssertTrue(pause.waitForExistence(timeout: 30), "the song plays")
        Thread.sleep(forTimeInterval: 12)
        let window = app.windows.firstMatch.frame

        func tap(_ p: CGPoint) {
            app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: p.x, dy: p.y)).tap()
        }
        func playing() -> Bool { app.buttons["Pause"].exists }

        var toggles = 0
        var playFrame = CGRect.zero
        for round in 0..<4 {
            // the controls may have stepped away at ease: a tap at the right end of the title row (nothing there)
            // brings them back
            tap(CGPoint(x: window.maxX - 6, y: window.maxY - 120))
            Thread.sleep(forTimeInterval: 1.2)
            let key = playing() ? app.buttons["Pause"] : app.buttons["Play"]
            guard key.exists else { continue }
            playFrame = key.frame
            let was = playing()
            tap(CGPoint(x: playFrame.midX, y: playFrame.midY))
            Thread.sleep(forTimeInterval: 1.5)
            let now = playing()
            if now != was { toggles += 1 }
            print("YOI-66 round \(round): PLAY/PAUSE at \(playFrame) playing \(was) → \(now)")
        }
        XCTAssertEqual(toggles, 4, "every tap on PAUSE / PLAY toggles playback (YOI-66: the lyrics under it took it)")

        // a tap on the lyrics, well above the transport, never touches playback
        if !playing() { tap(CGPoint(x: playFrame.midX, y: playFrame.midY)); Thread.sleep(forTimeInterval: 1.5) }
        let before = playing()
        tap(CGPoint(x: playFrame.minX + 60, y: playFrame.minY - 150))
        Thread.sleep(forTimeInterval: 1.5)
        XCTAssertEqual(before, playing(), "a tap on the lyrics leaves playback alone")
    }
}
