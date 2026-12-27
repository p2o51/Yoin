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
            try? image.pngRepresentation.write(to: URL(fileURLWithPath: dir).appendingPathComponent("\(name).png"))
        } else {
            let a = XCTAttachment(screenshot: image)
            a.name = name
            add(a)
        }
    }

    private func launch(_ demo: String = "YES", _ more: [String] = []) {
        app = XCUIApplication()
        app.launchArguments = ["-silentAudio", "YES", "-AppleLanguages", "(en)", "-AppleLocale", "en_US",
                               "-inboxDemo", demo, "-screen", "library-inbox"] + more
            + (env["INBOX_ARGS"]?.split(separator: " ").map(String.init) ?? [])
        app.launch()
        if demo != "empty" { XCTAssertTrue(piece(0).waitForExistence(timeout: 20)) }
        sleep(1)
    }

    private func piece(_ i: Int) -> XCUIElement { app.buttons["inboxPiece-demo-\(i)"] }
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
        XCTAssertTrue(piece(0).waitForExistence(timeout: 4), "back on the wall")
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
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.12)).tap()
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
        let edge = app.coordinate(withNormalizedOffset: CGVector(dx: 0.005, dy: 0.4))
        edge.press(forDuration: 0.02, thenDragTo: edge.withOffset(CGVector(dx: 230, dy: 0)), withVelocity: .default, thenHoldForDuration: 0)
        reopened("back")
        // In the middle of opening.
        piece(0).tap()
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.12)).tap()
        reopened("interrupted")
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
        XCTAssertFalse(piece(0).exists)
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
        XCTAssertTrue(app.buttons["inboxAdd"].exists)
        shot("empty")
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
}
