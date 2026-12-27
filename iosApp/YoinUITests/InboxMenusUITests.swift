import UIKit
import XCTest

/// 加入收件箱 in the menus (YOI-63 part 3, Android #531) on the signed-out demo library: the song sheet's row, the album
/// page's ▾, a hold on a Library album, and the Inbox listing what came in ("Added in Yoin"). Each add shows the toast
/// with Undo. Screenshots go to `RECORD_SHOT_DIR` when set (pass `TEST_RUNNER_RECORD_SHOT_DIR` to xcodebuild);
/// `TEST_RUNNER_INBOX_UI_LANG=zh` runs it in Chinese.
final class InboxMenusUITests: XCTestCase {
    private var app: XCUIApplication!
    private var zh: Bool { ProcessInfo.processInfo.environment["INBOX_UI_LANG"] == "zh" }
    private var addLabel: String { zh ? "加入收件箱" : "Add to Inbox" }
    private var addedToast: String { zh ? "已加入收件箱" : "Added to Inbox" }
    private var movedToast: String { zh ? "已在收件箱，移到了最前面" : "Already in your Inbox, moved to the top" }

    override func setUp() {
        continueAfterFailure = false
    }

    private func launch(_ args: [String]) {
        app = XCUIApplication()
        let language = zh ? ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
            : ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launchArguments = ["-silentAudio", "YES"] + language + args
        app.launch()
    }

    private func shot(_ name: String) {
        let image = XCUIScreen.main.screenshot()
        let a = XCTAttachment(screenshot: image)
        a.name = name
        a.lifetime = .keepAlways
        add(a)
        if let dir = ProcessInfo.processInfo.environment["RECORD_SHOT_DIR"] {
            let suffix = zh ? "-zh" : "-en"
            try? image.pngRepresentation.write(to: URL(fileURLWithPath: dir).appendingPathComponent("\(name)\(suffix).png"))
        }
    }

    private func toast(_ text: String) -> XCUIElement { app.staticTexts[text].firstMatch }

    func test_1_songSheet_addsTheSong_andSaysSo() {
        launch(["-screen", "song-menu"])
        let row = app.buttons[addLabel].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 15), "the song sheet has 加入收件箱")
        sleep(1)
        shot("menus-1-song-sheet")
        row.tap()
        XCTAssertTrue(toast(addedToast).waitForExistence(timeout: 5) || toast(movedToast).exists, "the toast says so")
        XCTAssertTrue(app.buttons[zh ? "撤销" : "Undo"].exists, "with Undo")
        shot("menus-2-song-added-toast")
        sleep(1)
    }

    func test_2_albumPage_splitMenu_addsTheAlbum() {
        launch(["-screen", "album"])
        let more = app.buttons[zh ? "更多播放选项" : "More play options"].firstMatch
        let found = more.waitForExistence(timeout: 15)
        sleep(2)
        if found { more.tap() } else {
            // The ▾ by its place: the split's right end in the bar.
            app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'play options' OR label CONTAINS '播放'")).firstMatch.tap()
        }
        let row = app.buttons[addLabel].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 5), "the ▾ menu has 加入收件箱")
        sleep(1)
        shot("menus-3-album-split-menu")
        row.tap()
        XCTAssertTrue(toast(addedToast).waitForExistence(timeout: 5) || toast(movedToast).exists)
        shot("menus-4-album-added-toast")
        // Again: it's in the list already, so it only moves to the top.
        more.tap()
        XCTAssertTrue(app.buttons[addLabel].firstMatch.waitForExistence(timeout: 5))
        app.buttons[addLabel].firstMatch.tap()
        XCTAssertTrue(toast(movedToast).waitForExistence(timeout: 5), "the same album again: moved to the top")
        shot("menus-5-album-moved-toast")
        sleep(1)
    }

    func test_3_libraryAlbum_hold_opensTheMenu() throws {
        try XCTSkipIf(UIDevice.current.userInterfaceIdiom == .pad, "On an iPad a hold lifts the album to drag it")
        launch(["-screen", "library-albums"])
        sleep(4)
        let window = app.windows.firstMatch.frame
        // The first album cell, under the header and the chips.
        let cell = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: window.width * 0.27, dy: window.height * 0.42))
        cell.press(forDuration: 0.9)
        let row = app.buttons[addLabel].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 5), "the hold opens the album's menu")
        sleep(1)
        shot("menus-6-library-album-hold")
        row.tap()
        XCTAssertTrue(toast(addedToast).waitForExistence(timeout: 5) || toast(movedToast).exists)
        shot("menus-7-library-album-added-toast")
        sleep(1)
    }

    func test_4_inbox_listsWhatCameIn() {
        launch(["-screen", "library-inbox"])
        sleep(4)
        // The song of test_1, on the wall; it opens as a card.
        let song = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'inboxPiece-' AND label CONTAINS '余韻'")).firstMatch
        XCTAssertTrue(song.waitForExistence(timeout: 10))
        song.tap()
        XCTAssertTrue(app.descendants(matching: .any)["inboxCard"].firstMatch.waitForExistence(timeout: 5))
        sleep(1)
        shot("menus-8-inbox-card")
    }
}
