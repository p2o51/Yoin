import XCTest

/// The Inbox's wall under a real finger, on `-inboxDemo` (memory only): a pull past the line adds or archives, a short
/// one springs home, Undo beside the "+" calls the piece back; a song opens as a card that goes back by a tap beside
/// it, a pull down, the back gesture and in the middle of opening; a hold opens the menu, and Delete is final once
/// Undo has had its time. Screenshots go to `RECORD_SHOT_DIR` when set (pass `TEST_RUNNER_RECORD_SHOT_DIR` to
/// xcodebuild); `TEST_RUNNER_INBOX_ARGS` adds launch arguments (space separated).
final class InboxWallUITests: XCTestCase {
    private var app: XCUIApplication!
    private var env: [String: String] { ProcessInfo.processInfo.environment }

    override func setUp() { continueAfterFailure = false }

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

    private func launch(_ demo: String = "YES", _ more: [String] = []) {
        XCUIDevice.shared.orientation = .portrait
        app = XCUIApplication()
        app.launchArguments = ["-silentAudio", "YES", "-AppleLanguages", "(en)", "-AppleLocale", "en_US",
                               "-inboxDemo", demo, "-screen", "library-inbox"] + more
            + (env["INBOX_ARGS"]?.split(separator: " ").map(String.init) ?? [])
        app.launch()
        if demo != "empty" { XCTAssertTrue(piece(0).waitForExistence(timeout: 20)) }
        sleep(1)
    }

    private func piece(_ i: Int) -> XCUIElement { app.buttons["inboxPiece-demo-\(i)"] }
    /// The page beside an open card, in its own column on a wide iPad.
    private func beside() {
        app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: 60, dy: 90)).tap()
    }
    private var undo: XCUIElement { app.buttons["inboxUndo"] }
    private var card: XCUIElement { app.descendants(matching: .any)["inboxCard"].firstMatch }

    /// Pulls [element] sideways by [share] of its width, slowly enough not to be a fling.
    private func pull(_ element: XCUIElement, _ share: CGFloat) {
        let from = element.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4))
        let to = from.withOffset(CGVector(dx: element.frame.width * share, dy: 0))
        from.press(forDuration: 0.02, thenDragTo: to, withVelocity: .slow, thenHoldForDuration: 0.15)
    }

    func test_pullLeft_addsToLibrary_andUndoCallsItBack() {
        launch()
        let home = piece(0).frame
        pull(piece(0), -0.7)
        XCTAssertTrue(undo.waitForExistence(timeout: 3), "Undo beside the add button")
        XCTAssertTrue(piece(0).waitForNonExistence(timeout: 4), "it has left the wall")
        shot("undo-added")
        undo.tap()
        XCTAssertTrue(piece(0).waitForExistence(timeout: 2), "back on the wall at once")
        sleep(2)
        XCTAssertEqual(piece(0).frame.minX, home.minX, accuracy: 1)
        XCTAssertEqual(piece(0).frame.minY, home.minY, accuracy: 1)
    }

    func test_pullRight_archives_andUndoGoesWithItsTime() {
        launch()
        pull(piece(1), 0.7)
        XCTAssertTrue(undo.waitForExistence(timeout: 3))
        XCTAssertTrue(piece(1).waitForNonExistence(timeout: 4))
        XCTAssertTrue(undo.waitForNonExistence(timeout: 9), "Undo's time is over")
        XCTAssertFalse(piece(1).exists)
    }

    func test_aShortPull_springsHome() {
        launch()
        let home = piece(0).frame
        pull(piece(0), -0.2)
        sleep(2)
        XCTAssertEqual(piece(0).frame.minX, home.minX, accuracy: 1)
        XCTAssertFalse(undo.exists)
    }

    func test_aVerticalDrag_onAPiece_scrollsThePage() {
        launch()
        let top = piece(0).frame.minY
        let from = piece(1).coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.9))
        from.press(forDuration: 0.02, thenDragTo: from.withOffset(CGVector(dx: 6, dy: -160)), withVelocity: .default, thenHoldForDuration: 0.1)
        XCTAssertLessThan(piece(0).frame.minY, top - 80)
        XCTAssertFalse(card.exists)
        XCTAssertFalse(undo.exists)
    }

    func test_aSong_opensAsACard_andGoesBackEveryWay() {
        launch()
        let home = piece(0).frame
        func reopened(_ way: String) {
            XCTAssertTrue(card.waitForNonExistence(timeout: 4), "\(way): the card has gone")
            sleep(1)
            XCTAssertTrue(piece(0).isHittable, way)
            XCTAssertEqual(piece(0).frame.minY, home.minY, accuracy: 1, way)
        }
        piece(0).tap()
        XCTAssertTrue(card.waitForExistence(timeout: 3))
        sleep(2)
        shot("card")
        // Beside it.
        beside()
        reopened("beside")
        // Down.
        piece(0).tap()
        XCTAssertTrue(card.waitForExistence(timeout: 3))
        sleep(1)
        let hold = card.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3))
        hold.press(forDuration: 0.02, thenDragTo: hold.withOffset(CGVector(dx: 0, dy: 220)), withVelocity: .default, thenHoldForDuration: 0)
        reopened("down")
        // The back gesture.
        piece(0).tap()
        XCTAssertTrue(card.waitForExistence(timeout: 3))
        sleep(1)
        let edge = app.coordinate(withNormalizedOffset: CGVector(dx: 0, dy: 0.4)).withOffset(CGVector(dx: 12, dy: 0))
        edge.press(forDuration: 0.02, thenDragTo: edge.withOffset(CGVector(dx: 230, dy: 0)), withVelocity: .default, thenHoldForDuration: 0)
        reopened("back")
        // In the middle of opening.
        piece(0).tap()
        beside()
        reopened("interrupted")
    }

    /// Both ways up: the card stays inside the window and finds its piece again after the window has turned.
    func test_aCard_fitsTheWindow_alsoAfterATurn() {
        launch()
        defer { XCUIDevice.shared.orientation = .portrait }
        func fits(_ name: String) {
            sleep(2)
            shot(name)
            XCTAssertTrue(card.exists, name)
            let window = app.windows.firstMatch.frame
            XCTAssertTrue(window.insetBy(dx: -1, dy: -1).contains(card.frame), "\(name): \(card.frame) in \(window)")
        }
        piece(0).tap()
        fits("card-portrait")
        XCUIDevice.shared.orientation = .landscapeLeft
        fits("card-turned")
        beside()
        XCTAssertTrue(card.waitForNonExistence(timeout: 4))
        sleep(1)
        shot("wall-landscape")
        XCTAssertTrue(piece(1).isHittable)
        piece(1).tap()
        fits("card-landscape")
        beside()
        XCTAssertTrue(card.waitForNonExistence(timeout: 4))
        XCUIDevice.shared.orientation = .portrait
        sleep(2)
        shot("wall-portrait")
        // (An iPad shows its album over the one column.)
        if UIDevice.current.userInterfaceIdiom == .phone { XCTAssertTrue(piece(0).isHittable && piece(1).isHittable) }
    }

    func test_cardMore_turnsItOver_andArchiveLeavesFromTheWall() {
        launch()
        piece(0).tap()
        let more = app.buttons["inboxCardMore"].firstMatch
        XCTAssertTrue(more.waitForExistence(timeout: 3))
        sleep(1)
        more.tap()
        sleep(2)
        shot("card-over")
        XCTAssertTrue(app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS '3 min ago'")).firstMatch.exists, "where it is from")
        more.tap()
        sleep(1)
        app.buttons["Archive"].firstMatch.tap()
        XCTAssertTrue(undo.waitForExistence(timeout: 5))
        XCTAssertTrue(piece(0).waitForNonExistence(timeout: 4))
    }

    func test_hold_opensTheMenu_andDeleteCanBeTakenBack_thenIsFinal() {
        launch()
        piece(1).press(forDuration: 0.8)
        let delete = app.buttons["Delete"].firstMatch
        XCTAssertTrue(delete.waitForExistence(timeout: 3))
        sleep(1)
        shot("menu")
        delete.tap()
        XCTAssertTrue(undo.waitForExistence(timeout: 4))
        XCTAssertFalse(card.exists, "the hold is no tap")
        undo.tap()
        XCTAssertTrue(piece(1).waitForExistence(timeout: 4))
        sleep(2)
        piece(1).press(forDuration: 0.8)
        XCTAssertTrue(delete.waitForExistence(timeout: 3))
        sleep(1)
        delete.tap()
        XCTAssertTrue(undo.waitForExistence(timeout: 4))
        XCTAssertTrue(undo.waitForNonExistence(timeout: 9))
        XCTAssertFalse(piece(1).exists)
    }

    func test_empty_isOneDrawing_withTheAddButton() {
        launch("empty")
        XCTAssertTrue(app.descendants(matching: .any)["inboxEmpty"].firstMatch.waitForExistence(timeout: 20))
        XCTAssertTrue(app.buttons["add-panel-button"].exists)
        shot("empty")
    }

    func test_theLastPiece_leavesTheDrawing_andUndoBringsItBack() {
        launch("few")
        for i in 0..<3 {
            pull(piece(i), 0.7)
            XCTAssertTrue(piece(i).waitForNonExistence(timeout: 5))
        }
        let drawing = app.descendants(matching: .any)["inboxEmpty"].firstMatch
        XCTAssertTrue(drawing.waitForExistence(timeout: 5))
        undo.tap()
        XCTAssertTrue(piece(2).waitForExistence(timeout: 2), "at once")
        XCTAssertTrue(drawing.waitForNonExistence(timeout: 5))
        sleep(1)
        shot("first-again")
    }

    func test_theArchiveTool_goesToWhatIsArchived_andItComesBack() {
        launch("unlimited")
        app.buttons["inboxArchiveTool"].tap()
        sleep(2)
        shot("archive")
        let back = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'inboxUnarchive'")).firstMatch
        XCTAssertTrue(back.waitForExistence(timeout: 3))
        XCTAssertTrue(back.isHittable, "the page has gone to it")
        back.tap()
        XCTAssertTrue(back.waitForNonExistence(timeout: 5))
        sleep(1)
        shot("archive-back")
    }

    func test_aPicture_opensItsPage_andArchivingThereLeavesFromTheWall() {
        launch("pictures")
        let picture = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'inboxPiece-demo-image' OR identifier BEGINSWITH 'inboxPiece-demo-pic'")).firstMatch
        XCTAssertTrue(picture.waitForExistence(timeout: 5))
        shot("pictures")
        let id = picture.identifier
        picture.tap()
        let back = app.buttons["Back"].firstMatch
        XCTAssertTrue(back.waitForExistence(timeout: 5), "its page")
        sleep(1)
        shot("picture-page")
        app.buttons["More"].firstMatch.tap()
        sleep(1)
        shot("picture-menu")
        // The menu's items have no names for XCUITest (their labels hold the app's own icons): Archive is the last.
        app.collectionViews.cells.element(boundBy: 3).tap()
        XCTAssertTrue(undo.waitForExistence(timeout: 6), "Undo on the wall")
        XCTAssertFalse(app.buttons[id].exists)
        undo.tap()
        XCTAssertTrue(app.buttons[id].waitForExistence(timeout: 4))
    }

    // MARK: A playlist's page

    private func until(_ seconds: TimeInterval, _ holds: () -> Bool) -> Bool {
        let end = Date().addingTimeInterval(seconds)
        while Date() < end {
            if holds() { return true }
            usleep(200_000)
        }
        return holds()
    }

    private func openPlaylist() {
        launch("playlist")
        let playlist = app.buttons["inboxPiece-demo-playlist"]
        XCTAssertTrue(playlist.waitForExistence(timeout: 5))
        playlist.tap()
        XCTAssertTrue(app.buttons["inboxPlaylistPlay"].waitForExistence(timeout: 5))
        sleep(1)
    }

    func test_playlist_searchAgain_findsTheMissing_andSavesOnce() {
        openPlaylist()
        XCTAssertTrue(app.buttons["inboxMissing-3"].exists)
        shot("playlist")
        app.buttons["inboxPlaylistMenu"].tap()
        let again = app.collectionViews.cells.firstMatch
        XCTAssertTrue(again.waitForExistence(timeout: 3))
        shot("playlist-menu")
        again.tap()
        XCTAssertTrue(app.buttons["inboxMissing-3"].waitForNonExistence(timeout: 12), "found this time")
        XCTAssertTrue(app.buttons["inboxMissing-9"].exists, "one is still missing")
        XCTAssertFalse(app.buttons["inboxMissing-6"].exists, "the unsure one is sure now")
        shot("playlist-again")
        let save = app.buttons["inboxPlaylistSave"]
        save.tap()
        XCTAssertTrue(until(6) { save.label == "Added to Library" })
        XCTAssertFalse(save.isEnabled)
    }

    func test_playlist_bothWaysUp() {
        openPlaylist()
        defer { XCUIDevice.shared.orientation = .portrait }
        shot("playlist-portrait")
        XCUIDevice.shared.orientation = .landscapeLeft
        sleep(2)
        shot("playlist-landscape")
        XCTAssertTrue(app.buttons["inboxPlaylistPlay"].isHittable)
    }

    func test_playlist_missing_takenRemovedOrLookedForByHand() {
        openPlaylist()
        app.buttons["inboxTake-6"].tap()
        XCTAssertTrue(app.buttons["inboxMissing-6"].waitForNonExistence(timeout: 3), "the offered song is taken")
        app.buttons["inboxRemove-3"].tap()
        XCTAssertTrue(app.buttons["inboxMissing-3"].waitForNonExistence(timeout: 3), "taken out of the list")
        app.buttons["inboxMissing-9"].tap()
        let field = app.descendants(matching: .any)["inboxReplaceField"].firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 3))
        sleep(2)
        shot("playlist-replace")
        app.scrollViews.buttons.matching(NSPredicate(format: "label CONTAINS ','")).allElementsBoundByIndex.last { $0.isHittable }?.tap()
        XCTAssertTrue(app.buttons["inboxMissing-9"].waitForNonExistence(timeout: 4), "the picked song stands in for it")
    }

    func test_playlist_aSongPulledLeft_isAdded_andStays() {
        openPlaylist()
        app.swipeUp()
        sleep(1)
        let song = app.buttons["inboxSong-1"]
        XCTAssertTrue(song.waitForExistence(timeout: 3))
        let from = song.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.5))
        from.press(forDuration: 0.02, thenDragTo: from.withOffset(CGVector(dx: -song.frame.width * 0.6, dy: 0)),
                   withVelocity: .slow, thenHoldForDuration: 0.2)
        XCTAssertTrue(until(5) { song.value as? String == "In Library" })
        sleep(1)
        XCTAssertTrue(song.isHittable, "back in its place")
        shot("playlist-song-added")
    }

    func test_playlist_anotherAccount_isLookedInWhileThePageIsOpen() {
        openPlaylist()
        app.buttons["inboxPlaylistAccount-demo-spotify"].tap()
        sleep(1)
        shot("playlist-waiting")
        XCTAssertTrue(app.buttons["inboxMissing-2"].waitForExistence(timeout: 12))
        sleep(1)
        shot("playlist-other")
    }

    /// The queue's rows are pulled away the same way.
    func test_queue_aSongPulledLeft_isTakenOut() {
        XCUIDevice.shared.orientation = .portrait
        app = XCUIApplication()
        app.launchArguments = ["-silentAudio", "YES", "-AppleLanguages", "(en)", "-screen", "np-queue", "-queueDemo", "YES"]
        app.launch()
        let queue = app.buttons["Queue"].firstMatch
        XCTAssertTrue(queue.waitForExistence(timeout: 20))
        let row = app.collectionViews.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Saltwater Hymn'")).firstMatch
        if !row.waitForExistence(timeout: 2) { queue.tap() }
        XCTAssertTrue(row.waitForExistence(timeout: 20))
        sleep(1)
        shot("queue")
        let from = row.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.5))
        from.press(forDuration: 0.02, thenDragTo: from.withOffset(CGVector(dx: -row.frame.width * 0.6, dy: 0)),
                   withVelocity: .slow, thenHoldForDuration: 0.2)
        XCTAssertTrue(row.waitForNonExistence(timeout: 5), "it has left the queue")
        shot("queue-after")
        // A row held still is still picked up to change places.
        let rows = app.collectionViews.buttons.matching(NSPredicate(format: "label != ''"))
        func order() -> [String] { rows.allElementsBoundByIndex.map { $0.label } }
        let before = order()
        let carried = rows.element(boundBy: 2)
        let hand = carried.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        hand.press(forDuration: 1, thenDragTo: hand.withOffset(CGVector(dx: 0, dy: carried.frame.height * 2.2)),
                   withVelocity: .slow, thenHoldForDuration: 0.4)
        sleep(1)
        shot("queue-moved")
        let after = order()
        XCTAssertGreaterThan(after.firstIndex(of: before[2]) ?? 0, 2, "\(before) \(after)")
    }
}
