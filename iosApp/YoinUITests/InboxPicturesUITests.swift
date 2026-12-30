import XCTest

/// The Inbox's pictures under a real finger, on `-inboxDemo pictures` (made up, memory only): the pile on the wall opens,
/// its pictures are swiped, words are picked on one and sent to the list, one song is put right, one picture is taken out
/// and put back, and the entry is archived. Screenshots go to `RECORD_SHOT_DIR` when set (pass
/// `TEST_RUNNER_RECORD_SHOT_DIR` to xcodebuild), their names led by `SHOT_TAG`; `INBOX_ARGS` adds launch arguments.
final class InboxPicturesUITests: XCTestCase {
    private var app: XCUIApplication!
    private var env: [String: String] { ProcessInfo.processInfo.environment }
    private var zh: Bool { env["INBOX_UI_LANG"] == "zh" }

    override func setUp() { continueAfterFailure = false }
    override func tearDown() { XCUIDevice.shared.orientation = .portrait }

    private func shot(_ name: String) {
        let image = XCUIScreen.main.screenshot()
        if let dir = env["RECORD_SHOT_DIR"] {
            try? image.pngRepresentation.write(to: URL(fileURLWithPath: dir).appendingPathComponent("\(env["SHOT_TAG"] ?? "")\(name).png"))
        } else {
            let a = XCTAttachment(screenshot: image)
            a.name = name
            add(a)
        }
    }

    private func launch(_ more: String...) {
        app = XCUIApplication()
        app.launchArguments = ["-silentAudio", "YES", "-inboxDemo", "pictures", "-screen", "library-inbox"]
            + (zh ? ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"] : ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"])
            + more + (env["INBOX_ARGS"]?.split(separator: " ").map(String.init) ?? [])
        app.launch()
    }

    private func any(_ id: String) -> XCUIElement { app.descendants(matching: .any)[id].firstMatch }
    private func button(_ id: String) -> XCUIElement { app.buttons[id].firstMatch }
    private var picture: XCUIElement { any("inboxImagePicture") }
    private var done: XCUIElement { button("inboxImageBar-done") }

    /// The words of the picture in view that [name] is made of.
    private func words(_ name: String) -> [XCUIElement] {
        app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'word-'")).allElementsBoundByIndex
            .filter { name.contains($0.label) && app.frame.contains(CGPoint(x: $0.frame.midX, y: $0.frame.midY)) }
    }

    /// A finger on a word, or over several from the first to the last.
    private func pick(_ name: String, file: StaticString = #filePath, line: UInt = #line) {
        let words = words(name)
        guard let first = words.first, let last = words.last else { return XCTFail("no \(name) on the picture", file: file, line: line) }
        if words.count == 1 { return first.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap() }
        let from = first.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.5))
        from.press(forDuration: 0.05, thenDragTo: last.coordinate(withNormalizedOffset: CGVector(dx: 0.7, dy: 0.5)), withVelocity: .slow, thenHoldForDuration: 0.1)
    }

    private func until(_ what: String, _ seconds: TimeInterval = 5, file: StaticString = #filePath, line: UInt = #line, _ holds: () -> Bool) {
        let end = Date().addingTimeInterval(seconds)
        while Date() < end { if holds() { return }; usleep(100_000) }
        XCTAssertTrue(holds(), what, file: file, line: line)
    }

    func test_picturesOfOneEntry_fromTheWall_andTheirSongs() {
        launch()
        let piece = button("inboxPiece-demo-pictures-three")
        XCTAssertTrue(piece.waitForExistence(timeout: 30))
        sleep(1)
        shot("01-wall")
        piece.tap()
        XCTAssertTrue(picture.waitForExistence(timeout: 10), "its page")
        XCTAssertTrue(button("inboxImageTool-words").waitForExistence(timeout: 5))
        sleep(2)
        shot("02-page")

        // Listening to what was found, one after another.
        let play = button("inboxImageBar-play")
        let word = play.label
        play.tap()
        until("it plays") { play.label != word }
        shot("03-playing")
        play.tap()
        until("and stands") { play.label == word }

        // The next picture; the list stays.
        let place = picture.value as? String
        let songs = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'inboxImageSong-'")).count
        XCTAssertGreaterThan(songs, 3)
        picture.swipeLeft()
        until("the next one") { self.picture.value as? String != place }
        sleep(1)
        shot("04-second")

        // Words are picked on it, and go to the list.
        button("inboxImageTool-words").tap()
        XCTAssertTrue(button("inboxImageTool-drop").waitForExistence(timeout: 5))
        sleep(1)
        shot("05-words")
        let plain = done.label
        pick("Lumen")
        let field = app.textFields["inboxImageWords"]
        until("the words chosen") { (field.value as? String)?.contains("Lumen") == true }
        shot("06-chosen")
        button("inboxImageTool-drop").tap()
        usleep(350_000)
        shot("07-falling")
        until("Done counts it") { self.done.label != plain }
        sleep(1)
        shot("08-counted")
        done.tap()
        XCTAssertTrue(button("inboxImageBar-play").waitForExistence(timeout: 5))
        XCTAssertTrue(any("inboxImageRows").exists)
        sleep(2)
        shot("09-list")

        // The entry goes into the archive, and is called back.
        button("inboxImageArchive").tap()
        XCTAssertTrue(picture.waitForNonExistence(timeout: 5), "the page goes")
        let undo = button("inboxUndo")
        XCTAssertTrue(undo.waitForExistence(timeout: 6), "Undo on the wall")
        undo.tap()
        XCTAssertTrue(piece.waitForExistence(timeout: 5))
    }

    func test_aSongIsPutRight_byAnother() {
        launch("-inboxImageOpen", "YES")
        let song = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'inboxImageSong-'")).firstMatch
        XCTAssertTrue(song.waitForExistence(timeout: 30))
        sleep(3)
        let was = song.label
        // Pulled to the side: 换一首.
        let from = song.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).withOffset(CGVector(dx: 50, dy: 0))
        from.press(forDuration: 0.02, thenDragTo: from.withOffset(CGVector(dx: 240, dy: 0)), withVelocity: .slow, thenHoldForDuration: 0.15)
        usleep(200_000)
        shot("09b-pulled")
        let hits = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'inboxImageHit-'"))
        until("others for it", 8) { hits.count >= 2 }
        sleep(1)
        shot("10-others")
        hits.element(boundBy: 1).tap()
        XCTAssertTrue(button("inboxImageBar-play").waitForExistence(timeout: 5))
        until("in its place") { song.label != was }
        sleep(1)
        shot("11-put-right")
    }

    func test_aPictureIsTakenOut_andPutBack() {
        launch("-inboxImageOpen", "YES")
        XCTAssertTrue(picture.waitForExistence(timeout: 30))
        sleep(3)
        let three = picture.value as? String
        button("inboxImageMore").tap()
        sleep(1)
        shot("12-menu")
        let out = app.buttons[zh ? "移除这张图片" : "Remove this picture"].firstMatch
        XCTAssertTrue(out.waitForExistence(timeout: 3), app.debugDescription)
        out.tap()
        until("two are left") { self.picture.value as? String != three }
        shot("13-out")
        let undo = app.buttons[zh ? "撤销" : "Undo"].firstMatch
        XCTAssertTrue(undo.waitForExistence(timeout: 3))
        undo.tap()
        until("three again") { self.picture.value as? String == three }
    }

    /// The pages as they stand, for looking at: each in the ways a window can be. Only with a folder for them.
    func test_stills() throws {
        guard env["RECORD_SHOT_DIR"] != nil else { throw XCTSkip("no folder for the stills") }
        let ways: [(String, UIDeviceOrientation)] = [("portrait", .portrait), ("landscape", .landscapeLeft)]
        // An iPhone's window doesn't turn.
        for (name, way) in ways where way == .portrait || UIDevice.current.userInterfaceIdiom == .pad {
            XCUIDevice.shared.orientation = way
            launch()
            _ = button("inboxPiece-demo-pictures-three").waitForExistence(timeout: 30)
            sleep(2)
            shot("\(name)-wall")
            for id in ["three", "long", "wide", "photo"] {
                launch("-inboxImageOpen", id)
                XCTAssertTrue(picture.waitForExistence(timeout: 30))
                sleep(4)
                shot("\(name)-\(id)")
                guard id != "photo" else { continue }
                button("inboxImageTool-words").tap()
                sleep(2)
                shot("\(name)-\(id)-words")
            }
        }
    }
}
