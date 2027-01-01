import UIKit
import XCTest

/// The Inbox's add panel touched through (Inbox v3): the + growing into its panel and back (✕, outside, a pull down, the
/// back gesture, Esc), a photo with its songs added one by one, the results page, a barcode in the viewfinder, listening,
/// a link pasted with the system's Paste control, and Library's 新建. Demo Inbox, camera and recogniser, signed out.
/// Screenshots go to `INBOX_SHOT_DIR` when set (`TEST_RUNNER_INBOX_SHOT_DIR`); `TEST_RUNNER_INBOX_SPEED=0.25` slows it.
final class InboxAddUITests: XCTestCase {
    private var app: XCUIApplication!
    private var env: [String: String] { ProcessInfo.processInfo.environment }

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    /// The Inbox's piece called [title].
    private func onWall(_ title: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'inboxPiece-' AND label BEGINSWITH %@", title)).firstMatch
    }

    private func launch(_ args: [String] = [], screen: String = "library-inbox", demo: String = "few") {
        app.launchArguments = ["-silentAudio", "YES", "-screen", screen, "-inboxDemo", demo] + args
            + (env["INBOX_UI_LANG"] == "zh" ? ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
                : ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"])
            + (env["INBOX_SPEED"].map { ["-animationSpeed", $0] } ?? [])
        app.launch()
        XCTAssertTrue(plus.waitForExistence(timeout: 20) || close.exists, "the floating +")
        sleep(1)
    }

    private var plus: XCUIElement { app.buttons["add-panel-button"] }
    private var close: XCUIElement { app.buttons["add-panel-close"] }
    private var field: XCUIElement { app.descendants(matching: .any)["add-field"].firstMatch }
    private func key(_ name: String) -> XCUIElement { app.buttons["add-key-\(name)"] }
    /// Not the field's own key, which has the same word and lies unseen in the bar (XCUITest lists it all the same).
    private func button(_ label: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label == %@ AND identifier != 'add-field-submit'", label)).firstMatch
    }

    private func shot(_ name: String) {
        let image = XCUIScreen.main.screenshot()
        let a = XCTAttachment(screenshot: image)
        a.name = name
        a.lifetime = .keepAlways
        add(a)
        if let dir = env["INBOX_SHOT_DIR"] {
            try? image.pngRepresentation.write(to: URL(fileURLWithPath: dir).appendingPathComponent("\(name).png"))
        }
    }

    private func open() {
        plus.tap()
        XCTAssertTrue(close.waitForExistence(timeout: 8), "the panel")
        XCTAssertTrue(key("photos").waitForExistence(timeout: 5))
        usleep(700_000)
    }

    private func assertClosed(_ how: String) {
        XCTAssertTrue(close.waitForNonExistence(timeout: 8), "closed by \(how)")
        XCTAssertTrue(plus.waitForExistence(timeout: 3) && plus.isHittable, "the button is back after \(how)")
        // Slowed for a recording, what was added is still in the air.
        if let speed = env["INBOX_SPEED"].flatMap(Double.init) { usleep(UInt32(700_000 / speed)) }
    }

    /// Something else takes the camera for a while (`-inboxCameraDemo interrupted`): the panel says so, and goes back to the
    /// viewfinder by itself.
    func test_should_goBackToTheViewfinder_whenTheCameraIsBack() {
        launch(["-inboxCameraDemo", "interrupted"])
        open()
        key("camera").tap()
        let finder = app.descendants(matching: .any)["inbox-viewfinder"].firstMatch
        XCTAssertTrue(finder.waitForExistence(timeout: 5))
        XCTAssertTrue(finder.waitForNonExistence(timeout: 8), "taken away")
        usleep(700_000)
        shot("add-camera-away")
        XCTAssertTrue(finder.waitForExistence(timeout: 8), "back by itself")
        sleep(1)
        shot("add-camera-back")
        close.tap()
        assertClosed("✕")
    }

    func test_should_growOutOfItsButton_andGoBackIntoIt() {
        launch()
        open()
        for name in ["camera", "photos", "listen", "audio"] { XCTAssertTrue(key(name).exists, name) }
        XCTAssertTrue(field.exists)
        XCTAssertEqual(app.sheets.count, 0)
        shot("add-menu")
        close.tap()
        assertClosed("✕")

        open()
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.12)).tap()
        assertClosed("a tap outside")

        open()
        let from = key("photos").coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        from.press(forDuration: 0.05, thenDragTo: from.withOffset(CGVector(dx: 0, dy: 260)))
        assertClosed("a pull down")

        open()
        let edge = app.coordinate(withNormalizedOffset: CGVector(dx: 0.004, dy: 0.5))
        edge.press(forDuration: 0.05, thenDragTo: edge.withOffset(CGVector(dx: 220, dy: 0)))
        assertClosed("the back gesture")

        // Let go early, it stays.
        open()
        edge.press(forDuration: 0.05, thenDragTo: edge.withOffset(CGVector(dx: 40, dy: 0)), withVelocity: .slow, thenHoldForDuration: 0.4)
        sleep(1)
        XCTAssertTrue(close.exists && close.isHittable)
        // Turned back mid-way, and again.
        close.tap()
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.12)).tap()
        assertClosed("✕ again")
    }

    /// The Inbox opened by hand from Library's chips, not launched into.
    func test_should_bringTheButton_whenTheInboxIsOpened() {
        app.launchArguments = ["-silentAudio", "YES", "-screen", "library", "-inboxDemo", "few", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        let inbox = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Inbox'")).firstMatch
        XCTAssertTrue(inbox.waitForExistence(timeout: 20))
        XCTAssertFalse(plus.exists && plus.isHittable, "All has no button")
        inbox.tap()
        XCTAssertTrue(app.buttons["inboxPiece-demo-0"].waitForExistence(timeout: 8))
        sleep(1)
        shot("opened-by-hand")
        XCTAssertTrue(plus.exists && plus.isHittable)
        open()
        close.tap()
        assertClosed("✕")
    }

    func test_should_addAPhotosSongsOneByOne_thenClose() {
        launch(["-inboxCameraDemo", "page", "-inboxSongsDemo", "found"])
        open()
        key("camera").tap()
        let shutter = app.buttons["inbox-shutter"]
        XCTAssertTrue(shutter.waitForExistence(timeout: 5))
        sleep(1)
        shot("camera")
        shutter.tap()
        XCTAssertTrue(button("Save").waitForExistence(timeout: 5), "save is there without waiting")
        XCTAssertTrue(button("Results").exists)
        let first = app.buttons["Add to Inbox, Low Tide Static"]
        XCTAssertTrue(first.waitForExistence(timeout: 15), app.debugDescription)
        sleep(1)
        shot("photo-found")
        button("Results").tap()
        sleep(1)
        shot("photo-results")
        // Back steps back to the photo.
        let edge = app.coordinate(withNormalizedOffset: CGVector(dx: 0.004, dy: 0.3))
        edge.press(forDuration: 0.05, thenDragTo: edge.withOffset(CGVector(dx: 220, dy: 0)))
        XCTAssertTrue(button("Save").waitForExistence(timeout: 5), "back to the photo")
        sleep(1)
        button("Results").tap()
        sleep(1)
        for title in ["Low Tide Static", "Paper Lanterns", "Night Ferry"] {
            let plus = app.buttons["Add to Inbox, \(title)"].firstMatch
            XCTAssertTrue(plus.waitForExistence(timeout: 5), title)
            plus.tap()
        }
        assertClosed("its last song")
        XCTAssertTrue(onWall("Night Ferry").waitForExistence(timeout: 5), "in the Inbox")
        sleep(1)
        shot("photo-all-in")
    }

    func test_should_saveAPhoto_andLetItFlyToItsPlace() {
        launch(["-inboxCameraDemo", "page", "-inboxSongsDemo", "none"])
        open()
        key("camera").tap()
        let shutter = app.buttons["inbox-shutter"]
        XCTAssertTrue(shutter.waitForExistence(timeout: 5))
        sleep(1)
        shutter.tap()
        XCTAssertTrue(app.staticTexts["No song found"].waitForExistence(timeout: 15) || button("Save").exists)
        sleep(3)
        shot("photo-none")
        button("Save").tap()
        assertClosed("save")
        sleep(1)
        shot("photo-saved")
    }

    func test_should_addAnAlbum_withTheShutter() {
        launch(["-inboxCameraDemo", "album"])
        open()
        key("camera").tap()
        let shutter = app.buttons["inbox-shutter"]
        XCTAssertTrue(shutter.waitForExistence(timeout: 5))
        let named = app.buttons["Add to Inbox OK Computer"]
        XCTAssertTrue(named.waitForExistence(timeout: 10), "the shutter is the album's now")
        sleep(1)
        shot("barcode")
        named.tap()
        assertClosed("the album")
        XCTAssertTrue(onWall("OK Computer").waitForExistence(timeout: 5))
    }

    /// A share card on a phone: its tide code's song is the shutter's, as an album's barcode is.
    func test_should_addATideCodesSong_withTheShutter() {
        launch(["-inboxCameraDemo", "tide"])
        open()
        key("camera").tap()
        let named = app.buttons["Add to Inbox Low Tide Static"]
        XCTAssertTrue(named.waitForExistence(timeout: 10), "the shutter is the song's now")
        sleep(1)
        shot("tide")
        named.tap()
        assertClosed("the song")
    }

    func test_should_listen_andAddTheSong() {
        launch(["-recognizeDemo", "found"])
        open()
        key("listen").tap()
        sleep(2)
        shot("listening")
        let add = button("Add to Inbox")
        XCTAssertTrue(add.waitForExistence(timeout: 15))
        sleep(3)
        shot("listen-found")
        add.tap()
        assertClosed("the song")
        XCTAssertTrue(onWall("Get Lucky").waitForExistence(timeout: 8))
    }

    /// From far down the wall: the page goes to its top, and the song lands there. It opens as any other.
    func test_should_landOnTop_whenThePageIsScrolledDown() {
        launch(["-recognizeDemo", "found"], demo: "YES")
        app.swipeUp()
        sleep(1)
        open()
        key("listen").tap()
        let add = button("Add to Inbox")
        XCTAssertTrue(add.waitForExistence(timeout: 15))
        sleep(3)
        add.tap()
        assertClosed("the song")
        let song = onWall("Get Lucky")
        XCTAssertTrue(song.waitForExistence(timeout: 8))
        sleep(2)
        shot("landed-from-below")
        XCTAssertTrue(song.isHittable, "seen, whole")
        song.tap()
        XCTAssertTrue(app.descendants(matching: .any)["inboxCard"].firstMatch.waitForExistence(timeout: 4))
        XCTAssertFalse(plus.isHittable, "the card has the page to itself")
    }

    /// Undo lies beside the +, not under it, the other way round where the language reads so, and with large text.
    func test_should_keepUndoBesideTheButton_mirroredAndWithLargeText() {
        let large = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        let mirrored = ["-AppleTextDirection", "YES", "-NSForceRightToLeftWritingDirection", "YES"]
        for (name, args) in [("large", large), ("rtl", mirrored)] {
            launch(args)
            let piece = app.buttons["inboxPiece-demo-0"]
            XCTAssertTrue(piece.waitForExistence(timeout: 5))
            let from = piece.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4))
            from.press(forDuration: 0.02, thenDragTo: from.withOffset(CGVector(dx: piece.frame.width * (name == "rtl" ? -0.7 : 0.7), dy: 0)),
                       withVelocity: .slow, thenHoldForDuration: 0.15)
            let undo = app.buttons["inboxUndo"]
            XCTAssertTrue(undo.waitForExistence(timeout: 4), name)
            sleep(1)
            shot("undo-\(name)")
            XCTAssertFalse(undo.frame.intersects(plus.frame), "\(name): \(undo.frame) \(plus.frame)")
            XCTAssertTrue(undo.isHittable && plus.isHittable, name)
            XCTAssertEqual(undo.frame.midX < plus.frame.midX, name != "rtl", name)
            let window = app.windows.firstMatch.frame
            XCTAssertTrue(window.contains(undo.frame) && window.contains(plus.frame), name)
            undo.tap()
            XCTAssertTrue(piece.waitForExistence(timeout: 4), name)
        }
    }

    func test_should_pasteALink_withoutBeingAsked() {
        UIPasteboard.general.string = "Listen to this https://open.spotify.com/album/4m2880jivSbbyEGAKfITCa?si=ui"
        launch()
        open()
        let paste = app.buttons["Paste"].firstMatch
        XCTAssertTrue(paste.waitForExistence(timeout: 5), app.debugDescription)
        paste.tap()
        assertClosed("the pasted link")
        shot("pasted")
    }

    func test_should_typeWords_andBarcodeDigits() {
        launch(["-inboxSongsDemo", "found"])
        open()
        field.tap()
        field.typeText("Low Tide Static - Kiri Ono")
        sleep(1)
        shot("field-typed")
        app.buttons["add-field-submit"].tap()
        XCTAssertTrue(app.buttons["Add to Inbox, Low Tide Static"].waitForExistence(timeout: 15))
        sleep(1)
        shot("words-found")
        close.tap()
        assertClosed("✕")
        open()
        field.tap()
        field.typeText("0724385522925\n")
        XCTAssertTrue(app.buttons["Add to Inbox, OK Computer"].waitForExistence(timeout: 10), "digits are a barcode")
    }

    /// Search opens holding what was typed, also on an iPad held upright, where it is built twice as it first opens.
    func test_should_openSearchHoldingTheWords() {
        launch(["-inboxSongsDemo", "found"])
        open()
        field.tap()
        field.typeText("Low Tide Static - Kiri Ono")
        app.buttons["add-field-submit"].tap()
        let search = button("Search in Yoin")
        XCTAssertTrue(search.waitForExistence(timeout: 15))
        sleep(1)
        search.tap()
        let words = app.textFields.matching(NSPredicate(format: "value == 'Low Tide Static - Kiri Ono' AND identifier != 'add-field'"))
        XCTAssertTrue(words.firstMatch.waitForExistence(timeout: 8), "Search opens holding the words")
        XCTAssertTrue(app.buttons["Close search"].waitForExistence(timeout: 3))
        sleep(1)
        shot("search-from-panel")
    }

    func test_should_nameANewPlaylist_inThePanel() {
        launch(["-newPlaylistDemo", "YES"], screen: "library-playlists")
        plus.tap()
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        sleep(1)
        shot("playlist-new")
        field.typeText("Night walk")
        sleep(1)
        shot("playlist-named")
        app.buttons["add-field-submit"].tap()
        assertClosed("Create")
    }

    /// On its side as upright, with the keyboard up too, every key of the panel is in the window and can be touched.
    func test_should_fitTheWindow_turnedOnItsSide() {
        defer { XCUIDevice.shared.orientation = .portrait }
        for (name, side) in [("portrait", UIDeviceOrientation.portrait), ("landscape", .landscapeLeft)] {
            XCUIDevice.shared.orientation = side
            launch()
            open()
            shot("fit-\(name)-menu")
            let window = app.windows.firstMatch.frame
            for piece in [key("photos"), key("camera"), key("audio"), key("listen"), field, close] {
                XCTAssertTrue(window.contains(piece.frame), "\(name): \(piece) in \(window)")
                XCTAssertTrue(piece.isHittable, "\(name): \(piece)")
            }
            field.tap()
            sleep(1)
            shot("fit-\(name)-typing")
            XCTAssertTrue(field.isHittable && close.isHittable, "\(name): over the keyboard")
            close.tap()
            assertClosed("✕")
            for (way, args) in [("camera", ["-inboxCameraDemo", "album"]), ("photo", ["-inboxSongsDemo", "found"]),
                                ("identify", ["-recognizeDemo", "found"]), ("pastelist", [])] {
                launch(["-inboxSheetDemo", way] + args)
                sleep(way == "photo" || way == "identify" ? 6 : 3)
                XCTAssertTrue(close.isHittable, "\(name): \(way)")
                shot("fit-\(name)-\(way)")
            }
        }
    }
}
