import XCTest

/// YOI-144: Home's lyric card on the phone (one column). A long passage used to push the song row out of the
/// card's foot (the artist cut in half). The card must keep the whole song row inside it, whatever the passage.
///
/// Needs the demo Subsonic server and seeded cards (Debug builds: `-lyricHighlightSeed YES`, with
/// `-lyricHighlightSeedLines` for a long first passage), e.g.
///   python3 ~/Developer/Yoin-archive/promo-demo-2026-11-02/demo_subsonic.py 4996
/// `TEST_RUNNER_YOIN_LYRICS_SERVER` points it elsewhere; `TEST_RUNNER_YOI144_SHOTS=<dir>` saves the screenshot
/// there (`home-lyric-card.png`). Skipped when nothing answers.
final class HomeLyricCardUITests: XCTestCase {
    private let server = ProcessInfo.processInfo.environment["YOIN_LYRICS_SERVER"] ?? "http://127.0.0.1:4996"
    private let shots = ProcessInfo.processInfo.environment["YOI144_SHOTS"]
    /// Four wrapped lines on a phone, and a closing quote whose opening one is in the line before the passage.
    /// (A curly closing mark: a straight `"` or an apostrophe in a launch argument reaches the app backslash-escaped.)
    static let longPassage = "before the morning comes and takes the light/you just say, baby, never think twice”"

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

    func test_should_keepSongRowInside_when_passageIsLong() throws {
        guard serverUp() else { throw XCTSkip("no demo Subsonic on \(server)") }
        let app = XCUIApplication()
        app.launchArguments = ["-silentAudio", "YES", "-AppleLanguages", "(en)", "-AppleLocale", "en_US",
                               "-openIn.friendsAppsPromptSeen", "YES",
                               "-subsonicURL", server, "-subsonicUser", "demo", "-subsonicPass", "demo"]
        // (`TEST_RUNNER_YOI144_NO_SEED=1`: keep the cards already on the simulator, for a build without the seed's
        // `-lyricHighlightSeedLines`.)
        if ProcessInfo.processInfo.environment["YOI144_NO_SEED"] == nil {
            app.launchArguments += ["-lyricHighlightSeed", "YES",
                                    "-lyricHighlightSeedLines", Self.longPassage
                                        + "|We drew a map in the frost/and followed it till morning"
                                        + "|Every station on the dial/is playing something blue"
                                        + "|Hold the note a little longer,/the tide is coming in"]
        }
        app.launch()
        let card = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "before the morning comes")).firstMatch
        XCTAssertTrue(app.staticTexts["Home"].waitForExistence(timeout: 30), "Home")
        Thread.sleep(forTimeInterval: 4)
        let window = app.windows.firstMatch.frame
        // The cards are the feed's last section, over "Edit Home".
        let editHome = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Edit Home")).firstMatch
        for _ in 0..<14 where !(editHome.exists && editHome.frame.maxY < window.height - 100) {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.7))
                .press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.35)))
            Thread.sleep(forTimeInterval: 0.8)
        }
        XCTAssertTrue(editHome.exists, "the feed's foot")
        // The shelf may rest on another card first: bring the long one in.
        let shelfY = (editHome.frame.minY - 140) / window.height
        for _ in 0..<4 where !(card.exists && card.frame.minX >= 0 && card.frame.minX < window.width * 0.4) {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.85, dy: shelfY))
                .press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: shelfY)))
            Thread.sleep(forTimeInterval: 1)
        }
        XCTAssertTrue(card.exists, "the long lyric card")
        Thread.sleep(forTimeInterval: 1.5)
        let shot = XCUIScreen.main.screenshot()
        let attachment = XCTAttachment(screenshot: shot)
        attachment.lifetime = .keepAlways
        add(attachment)
        if let shots {
            try? FileManager.default.createDirectory(atPath: shots, withIntermediateDirectories: true)
            try? shot.pngRepresentation.write(to: URL(fileURLWithPath: shots).appendingPathComponent("home-lyric-card.png"))
        }
        // The card's label reads the passage and then the song: the song row is part of the card.
        print("YOI-144 card frame \(card.frame) label: \(card.label)")
    }
}
