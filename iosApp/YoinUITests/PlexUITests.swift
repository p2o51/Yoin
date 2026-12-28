import XCTest

/// Plex touched through, against the made-up server (`-plexFake`): signing in with two servers and two libraries, what a
/// song's menu offers, and a song played on, sought and left for the Home Screen. Screenshots go to `PLEX_SHOT_DIR` when set
/// (`TEST_RUNNER_PLEX_SHOT_DIR`); `TEST_RUNNER_PLEX_UI_LANG=zh` takes them in Chinese, `TEST_RUNNER_PLEX_LANDSCAPE=1` lying.
final class PlexUITests: XCTestCase {
    private var app: XCUIApplication!
    private var env: [String: String] { ProcessInfo.processInfo.environment }
    private var chinese: Bool { env["PLEX_UI_LANG"] == "zh" }
    private let server = "0123456789abcdef0123456789abcdef01234567"

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        XCUIDevice.shared.orientation = env["PLEX_LANDSCAPE"] == "1" ? .landscapeLeft : .portrait
    }

    override func tearDown() { XCUIDevice.shared.orientation = .portrait }

    private func launch(_ args: [String]) {
        app.launchArguments = ["-silentAudio", "YES", "-plexFake", "YES"] + args
            + (chinese ? ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"] : ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"])
        app.launch()
    }

    private func shot(_ name: String) {
        sleep(1)
        let image = XCUIScreen.main.screenshot()
        let a = XCTAttachment(screenshot: image)
        a.name = name
        a.lifetime = .keepAlways
        add(a)
        if let dir = env["PLEX_SHOT_DIR"] {
            try? image.pngRepresentation.write(to: URL(fileURLWithPath: dir).appendingPathComponent("\(name).png"))
        }
    }

    private func button(_ start: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", start)).firstMatch
    }

    private func tap(_ e: XCUIElement, _ what: String) {
        XCTAssertTrue(e.waitForExistence(timeout: 15), what)
        e.tap()
    }

    func test_should_askForServerAndLibrary_when_thereAreSeveral() {
        launch(["-plexFakeSignIn", "YES", "-plexFakeTwo", "YES", "-profilesScript", "remove:0;remove:0", "-screen", "settings"])
        sleep(3)
        tap(button(chinese ? "添加" : "Add"), "Add account")
        tap(button("Plex"), "Plex among the services")
        shot("plex-signin")
        tap(button(chinese ? "登录 Plex" : "Sign in to Plex"), "the sign-in button")
        XCTAssertTrue(button("Attic").waitForExistence(timeout: 15), "the first server")
        XCTAssertTrue(button("Studio").exists, "the second server")
        shot("plex-servers")
        tap(button("Attic"), "a server")
        XCTAssertTrue(button("Vinyl").waitForExistence(timeout: 15), "the second library")
        shot("plex-libraries")
        tap(button("Music"), "a library")
        sleep(4)
        shot("plex-account")
        XCTAssertTrue(app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'Mira' AND label CONTAINS 'Attic'"))
            .firstMatch.waitForExistence(timeout: 15), "the new account's card")
    }

    func test_should_offerWhatPlexCanDo_when_aSongsMenuOpens() {
        launch(["-serverRoute", "album:\(server)_300"])
        let song = app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH 'Slow Lamp'")).firstMatch
        XCTAssertTrue(app.staticTexts["Harbour"].firstMatch.waitForExistence(timeout: 20), "the album")
        sleep(2)
        app.swipeUp()
        XCTAssertTrue(song.waitForExistence(timeout: 10), "the album's songs")
        song.press(forDuration: 1)
        XCTAssertTrue(button(chinese ? "下一首播放" : "Play next").waitForExistence(timeout: 10), "the song's menu")
        shot("plex-song-menu")
        for word in chinese ? ["下载", "添加到播放列表", "收藏"] : ["Download", "Add to playlist", "Favorite"] {
            XCTAssertFalse(button(word).exists, "\(word) isn't Plex's")
        }
    }

    func test_should_playOn_when_theAppIsInTheBackground() {
        launch(["-serverPlay", "album:\(server)_300", "-serverOpenNowPlaying", "YES"])
        let words = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'The harbour lights'")).firstMatch
        XCTAssertTrue(words.waitForExistence(timeout: 20), "the server's own lyrics")
        shot("plex-playing")
        let before = position()
        XCUIDevice.shared.press(.home)
        sleep(8)
        app.activate()
        sleep(2)
        XCTAssertGreaterThan(position(), before + 6, "it played on meanwhile")
        shot("plex-back")
    }

    /// The real separation, on this device: turned on in the playing song's menu, and played on.
    func test_should_sing_when_turnedOnInThePlayingSongsMenu() { sing([], "") }

    func test_should_sing_when_theServerConvertsTheSong() { sing(["-plexFakeConverts", "YES"], "-mp3") }

    private func sing(_ args: [String], _ name: String) {
        launch(["-serverPlay", "album:\(server)_300", "-serverOpenNowPlaying", "YES"] + args)
        let words = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'The harbour lights'")).firstMatch
        XCTAssertTrue(words.waitForExistence(timeout: 20), "the server's own lyrics")
        let level = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", chinese ? "人声音量" : "Vocal volume")).firstMatch
        XCTAssertFalse(level.exists)
        let cover = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", chinese ? "聚焦封面" : "Focus artwork")).firstMatch
        // Lying, an iPad's cover does nothing when tapped and has no name.
        if cover.waitForExistence(timeout: 5) {
            cover.press(forDuration: 1)
        } else {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: 0.4)).press(forDuration: 1)
        }
        let row = app.switches[chinese ? "唱歌" : "Sing"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 10), "Sing in the menu")
        shot("plex-sing-menu\(name)")
        row.coordinate(withNormalizedOffset: CGVector(dx: 0.92, dy: 0.5)).tap()
        sleep(2)
        shot("plex-sing-preparing\(name)")
        XCTAssertTrue(level.waitForExistence(timeout: 120), "the vocals' level")
        let before = position()
        sleep(4)
        XCTAssertGreaterThan(position(), before + 1, "it plays on")
        shot("plex-sing\(name)")
    }

    /// Every page a Plex account shows, for looking at (`PLEX_SHOT_DIR`; `PLEX_SHOT_PREFIX` before the names).
    func test_should_showItsPages_when_picturesAreAskedFor() throws {
        guard env["PLEX_SHOT_DIR"] != nil else { throw XCTSkip("no folder for the pictures") }
        let pages: [(String, [String])] = [
            ("home", []), ("library", ["-screen", "library"]), ("album", ["-serverRoute", "album:\(server)_300"]),
            ("artist", ["-serverRoute", "artist:\(server)_201"]), ("playlist", ["-serverRoute", "playlist:\(server)_900"]),
            ("search", ["-screen", "search-results", "-searchQuery", "la"]),
            ("playing", ["-serverPlay", "album:\(server)_300", "-serverOpenNowPlaying", "YES"]),
            ("account", ["-screen", "settings", "-settingsOpenSetup", "active", "-settingsPick", "active"]),
            ("about", ["-screen", "settings", "-settingsPick", "about"]),
        ]
        for (name, args) in pages {
            launch(args)
            sleep(7)
            shot((env["PLEX_SHOT_PREFIX"] ?? "") + name)
            app.terminate()
        }
    }

    /// The elapsed time as Now Playing writes it.
    private func position() -> Int {
        for t in app.staticTexts.allElementsBoundByIndex.prefix(80) {
            let parts = t.label.split(separator: ":")
            if parts.count == 2, let m = Int(parts[0]), m >= 0, let s = Int(parts[1]), !t.label.hasPrefix("-") { return m * 60 + s }
        }
        return -1
    }
}
