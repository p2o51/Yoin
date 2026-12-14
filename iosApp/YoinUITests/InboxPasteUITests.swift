import UIKit
import XCTest

/// The Inbox "+" sheet's 粘贴链接 tapped through (YOI-63, Android #528's device check): the sheet offers Paste link,
/// the sources line, Identify song and Scan album barcode; a copied link pasted with the system Paste control is kept
/// and the receipt shows, then leaves; plain text opens the field. Demo Inbox (`-inboxDemo few`), signed out.
/// Screenshots go to `INBOX_SHOT_DIR` when set (pass `TEST_RUNNER_INBOX_SHOT_DIR` to xcodebuild), and are attached.
final class InboxPasteUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    private func launch(_ args: [String] = [], zh: Bool = false) {
        app.launchArguments = ["-silentAudio", "YES", "-screen", "library-inbox", "-inboxDemo", "few",
                               "-inboxSheetDemo", "pick"] + args
            + (zh ? ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"] : ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"])
        app.launch()
    }

    private func shot(_ name: String) {
        let image = XCUIScreen.main.screenshot()
        let a = XCTAttachment(screenshot: image)
        a.name = name
        a.lifetime = .keepAlways
        add(a)
        if let dir = ProcessInfo.processInfo.environment["INBOX_SHOT_DIR"] {
            try? image.pngRepresentation.write(to: URL(fileURLWithPath: dir).appendingPathComponent("\(name).png"))
        }
    }

    private func text(containing words: String) -> XCUIElement {
        app.staticTexts.containing(NSPredicate(format: "label CONTAINS %@", words)).firstMatch
    }

    func test_should_keepACopiedLink_andShowTheReceipt() {
        UIPasteboard.general.string = "Listen to this https://open.spotify.com/album/4m2880jivSbbyEGAKfITCa?si=ui"
        launch()
        XCTAssertTrue(app.staticTexts["Paste link"].waitForExistence(timeout: 20), "the sheet offers Paste link")
        XCTAssertTrue(text(containing: "Works with links from Spotify, Apple Music, QQ Music, NetEase Cloud Music").exists)
        XCTAssertTrue(app.staticTexts["Scan album barcode"].exists)
        XCTAssertFalse(app.textFields["Song, album or artist"].exists, "no search in the sheet")
        sleep(1)
        shot("paste-pick-en")
        let paste = app.buttons["Paste"]
        XCTAssertTrue(paste.waitForExistence(timeout: 5), "the system Paste control")
        paste.tap()
        XCTAssertTrue(text(containing: "Saved to Inbox").waitForExistence(timeout: 8), "the receipt")
        shot("paste-receipt-en")
        XCTAssertTrue(app.buttons["Done"].exists)
        // It leaves by itself once the link is read (or the read has waited long enough).
        XCTAssertTrue(app.buttons["Done"].waitForNonExistence(timeout: 20), "the receipt leaves on its own")
        sleep(1)
        shot("paste-row-en")
    }

    func test_should_openTheField_when_theClipboardHasNoLink() {
        UIPasteboard.general.string = "see you at the show tonight"
        launch()
        let paste = app.buttons["Paste"]
        XCTAssertTrue(paste.waitForExistence(timeout: 20))
        sleep(1)
        paste.tap()
        sleep(2)
        shot("paste-field-clipboard-en")
        XCTAssertTrue(text(containing: "No music link on the clipboard").waitForExistence(timeout: 5))
        let field = app.textFields["Paste a music link"]
        XCTAssertTrue(field.exists, "the pill became a field")
        field.typeText("still no link")
        app.keyboards.buttons["done"].firstMatch.tap()
        XCTAssertTrue(text(containing: "No music link found").waitForExistence(timeout: 5))
        shot("paste-field-en")
    }

    func test_should_readInChinese() {
        launch(zh: true)
        XCTAssertTrue(app.staticTexts["粘贴链接"].waitForExistence(timeout: 20))
        XCTAssertTrue(text(containing: "支持 Spotify、Apple Music、QQ 音乐、网易云音乐等").exists)
        sleep(1)
        shot("paste-pick-zh")
    }
}
