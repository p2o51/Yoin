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
        // Back to the one before: a drag toward the end is the picture's, not the page's way out.
        picture.swipeRight()
        until("the one before") { self.picture.value as? String == place }
        picture.swipeLeft()
        until("the next one again") { self.picture.value as? String != place }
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

    /// Back on the wall the pile is whole again: nothing of it is cut off by the page having grown out of it.
    /// Nothing of a picture goes into the Library from the wall: pulled to the start, or by its menu, its page opens.
    func test_aPicturePulledToTheStart_andItsMenu_openItsPage() {
        launch()
        let piece = button("inboxPiece-demo-pictures-three")
        XCTAssertTrue(piece.waitForExistence(timeout: 30))
        sleep(1)
        let from = piece.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4))
        from.press(forDuration: 0.02, thenDragTo: from.withOffset(CGVector(dx: -piece.frame.width * 0.7, dy: 0)), withVelocity: .slow, thenHoldForDuration: 0.3)
        XCTAssertTrue(picture.waitForExistence(timeout: 10), "its page")
        sleep(1)
        app.buttons[zh ? "返回" : "Back"].firstMatch.tap()
        until("closed") { !picture.exists }
        XCTAssertFalse(button("inboxUndo").exists, "nothing was put anywhere")
        XCTAssertTrue(piece.waitForExistence(timeout: 5))
        sleep(1)
        piece.press(forDuration: 0.8)
        let check = app.buttons[zh ? "核对歌曲" : "Check songs"].firstMatch
        XCTAssertTrue(check.waitForExistence(timeout: 4))
        sleep(1)
        shot("menu-check")
        check.tap()
        XCTAssertTrue(picture.waitForExistence(timeout: 10), "its page")
    }

    /// Copied in another app, the page left and come back to: one press of the system's Paste sorts it in, with no question
    /// from the system, and Undo takes all of it back.
    func test_whatWasCopiedElsewhere_isPastedByOnePress_andTakenBackAtOnce() {
        UIPasteboard.general.string = "before"
        launch("-inboxImageOpen", "three")
        XCTAssertTrue(picture.waitForExistence(timeout: 30))
        sleep(2)
        let clip = any("inboxImageClip")
        XCTAssertFalse(clip.exists)
        XCUIDevice.shared.press(.home)
        sleep(1)
        UIPasteboard.general.string = "Songs in this picture:\n1. Glass Harbour - Half Lantern\n2. Slow Ferry - Marlow Pines\n3. Cedar Smoke - June Alder"
        app.activate()
        XCTAssertTrue(clip.waitForExistence(timeout: 6), "offered")
        sleep(1)
        shot("clip-1-offered")
        let asks = XCUIApplication(bundleIdentifier: "com.apple.springboard").alerts.firstMatch
        XCTAssertFalse(asks.exists)
        clip.descendants(matching: .button).firstMatch.tap()
        let song = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'Glass Harbour'")).firstMatch
        XCTAssertTrue(song.waitForExistence(timeout: 5), "on the list")
        XCTAssertFalse(asks.exists, "the system asks nothing")
        XCTAssertFalse(clip.exists)
        XCTAssertTrue(any("inboxImageCopied").exists)
        shot("clip-2-came")
        app.buttons[zh ? "撤销" : "Undo"].firstMatch.tap()
        until("all of it gone") { !song.exists && !any("inboxImageCopied").exists }
        sleep(1)
        shot("clip-3-undone")
    }

    func test_aTextThatCame_isSplitAnotherWay_andAnAlbumHasItsMenu() {
        launch("-inboxImageOpen", "three", "-inboxImageCopied", "YES")
        let row = any("inboxImageCopied")
        XCTAssertTrue(row.waitForExistence(timeout: 30))
        sleep(2)
        let things = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'inboxImageCopied-'"))
        things.element(boundBy: 0).tap()
        let done = button("inboxTextSave")
        XCTAssertTrue(done.waitForExistence(timeout: 5), "its text")
        let before = done.label
        sleep(1)
        let tick = app.switches["Citron"].firstMatch
        XCTAssertTrue(tick.waitForExistence(timeout: 3))
        tick.tap()
        until("one less") { done.label != before }
        usleep(700_000)
        shot("text-1-less")
        tick.tap()
        until("taken again") { done.label == before }
        usleep(700_000)
        tick.tap()
        sleep(1)
        done.tap()
        until("closed") { !done.exists }
        sleep(1)
        shot("text-2-after")
        things.element(boundBy: 1).press(forDuration: 0.9)
        sleep(1)
        shot("album-menu")
        app.buttons[zh ? "从图片中移除" : "Remove from the picture"].firstMatch.tap()
        let undo = app.buttons[zh ? "撤销" : "Undo"].firstMatch
        XCTAssertTrue(undo.waitForExistence(timeout: 5))
        let left = things.count
        undo.tap()
        until("back") { things.count == left + 1 }
    }

    func test_thePileIsWhole_whenItsPageHasClosed() {
        launch()
        let piece = button("inboxPiece-demo-pictures-three")
        XCTAssertTrue(piece.waitForExistence(timeout: 30))
        sleep(2)
        let was = piece.screenshot().pngRepresentation
        shot("14-before")
        piece.tap()
        XCTAssertTrue(button("inboxImageBack").waitForExistence(timeout: 5))
        sleep(2)
        button("inboxImageBack").tap()
        XCTAssertTrue(picture.waitForNonExistence(timeout: 5))
        usleep(300_000)
        shot("15-back-early")
        sleep(2)
        shot("15-back")
        XCTAssertEqual(piece.screenshot().pngRepresentation.count / 2000, was.count / 2000)
    }

    func test_aSongIsPutRight_byAnother() {
        launch("-inboxImageOpen", "YES")
        let song = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'inboxImageSong-'")).firstMatch
        XCTAssertTrue(song.waitForExistence(timeout: 30))
        sleep(3)
        let was = song.label
        // Pulled to the side: 换一首.
        let from = song.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: 0.5))
        let to = from.withOffset(CGVector(dx: app.frame.width * 0.45, dy: 0))
        from.press(forDuration: 0.02, thenDragTo: to, withVelocity: .slow, thenHoldForDuration: 0.15)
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

    func test_aNameIsTyped_thePlaylistsAreShown_andTheSourceIsChanged() {
        launch("-inboxImageOpen", "YES")
        XCTAssertTrue(picture.waitForExistence(timeout: 30))
        sleep(3)
        button("inboxImageTool-words").tap()
        let field = app.textFields["inboxImageWords"]
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        sleep(1)
        field.tap()
        XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 5))
        let plain = done.label
        field.typeText("Slow Ferry Tidewater")
        sleep(1)
        shot("16-typing")
        field.typeText("\n")
        until("Done counts it") { self.done.label != plain }
        until("over the keyboard, once the bar has come to rest", 3) { self.done.isHittable }
        done.tap()
        let added = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'inboxImageSong-' AND label CONTAINS 'Slow Ferry'")).firstMatch
        XCTAssertTrue(added.waitForExistence(timeout: 5), "on top of the list")
        until("found", 8) { added.label.contains("Tidewater") }
        sleep(1)
        shot("17-typed")

        let lists = button("inboxImageBar-toPlaylist")
        lists.tap()
        XCTAssertTrue(button("inboxImageListsClose").waitForExistence(timeout: 5))
        let list = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'inboxImageList-'")).firstMatch
        XCTAssertTrue(list.waitForExistence(timeout: 8), "the playlists, in the songs' place")
        sleep(1)
        shot("20-playlists")
        button("inboxImageListsClose").tap()
        XCTAssertTrue(button("inboxImageBar-play").waitForExistence(timeout: 5))

        let source = button("inboxImageBar-source")
        let was = source.value as? String
        source.tap()
        let others = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'inboxImageSource-'"))
        until("the accounts") { others.count >= 2 }
        sleep(2)
        shot("18-sources")
        others.element(boundBy: 1).tap()
        until("as the other one has them", 8) { source.value as? String != was }
        sleep(3)
        shot("19-other-source")
    }

    func test_aSongsMenu_offersAnotherSong_andToRemoveIt() {
        launch("-inboxImageOpen", "YES")
        let song = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'inboxImageSong-'")).firstMatch
        XCTAssertTrue(song.waitForExistence(timeout: 30))
        sleep(3)
        let title = song.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).withOffset(CGVector(dx: 90, dy: 0))
        let play = button("inboxImageBar-play"), word = play.label
        title.tap()
        until("a tap plays it") { play.label != word }
        title.press(forDuration: 0.9)
        sleep(2)
        shot("21-song-menu")
        let remove = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", zh ? "从图片中移除" : "Remove from the picture")).firstMatch
        XCTAssertTrue(remove.waitForExistence(timeout: 3))
        let gone = song.identifier
        remove.tap()
        XCTAssertTrue(app.descendants(matching: .any)[gone].firstMatch.waitForNonExistence(timeout: 5))
        sleep(1)
        shot("22-removed")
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

    /// An iPad's window made small by its corner while the page is up: everything has its place again. Only for looking at.
    func test_stills_ofASmallWindow() throws {
        guard env["RECORD_SHOT_DIR"] != nil, UIDevice.current.userInterfaceIdiom == .pad else { throw XCTSkip("an iPad's") }
        XCUIDevice.shared.orientation = .landscapeLeft
        launch("-inboxImageOpen", "YES")
        XCTAssertTrue(picture.waitForExistence(timeout: 30))
        sleep(3)
        let corner = app.coordinate(withNormalizedOffset: CGVector(dx: 1, dy: 1)).withOffset(CGVector(dx: -7, dy: -7))
        corner.press(forDuration: 0.3, thenDragTo: corner.withOffset(CGVector(dx: -app.frame.width * 0.62, dy: -20)), withVelocity: .slow, thenHoldForDuration: 0.3)
        sleep(2)
        shot("30-small")
        button("inboxImageTool-words").tap()
        sleep(2)
        shot("31-small-words")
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
