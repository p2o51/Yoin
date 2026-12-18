import XCTest

/// The Inbox picture's searches go to Yoin's one Search (YOI-97, 51 2026-12-18): on the `-inboxDemo pictures` chat,
/// 选词 open with 夜航星 不才 picked, 「Yoin 搜索」 closes the page and Search opens holding the words, searched; the
/// dock's words go the same way (a mock library song, so Search shows it).
/// Screenshots go to `RECORD_SHOT_DIR` when set (pass `TEST_RUNNER_RECORD_SHOT_DIR` to xcodebuild);
/// `TEST_RUNNER_INBOX_UI_LANG=zh` runs it in Chinese.
final class InboxImageSearchUITests: XCTestCase {
    private var app: XCUIApplication!
    private var zh: Bool { ProcessInfo.processInfo.environment["INBOX_UI_LANG"] == "zh" }

    override func setUp() {
        continueAfterFailure = false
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

    private func launch(words: Bool) {
        app = XCUIApplication()
        let language = zh ? ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
            : ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launchArguments = ["-silentAudio", "YES"] + language
            + ["-inboxDemo", "pictures", "-screen", "library-inbox", "-inboxImageOpen", "YES"]
            + (words ? ["-inboxImageWords", "YES"] : [])
        app.launch()
    }

    func test_yoinSearch_fromPickedWords_opensSearchWithThem() {
        launch(words: true)
        let yoinSearch = app.buttons[zh ? "Yoin 搜索" : "Search in Yoin"].firstMatch
        XCTAssertTrue(yoinSearch.waitForExistence(timeout: 20), "选词 is open on the picture's page")
        // The demo opens the page again for a while if it isn't up; wait that out before it goes.
        sleep(14)
        XCTAssertTrue(yoinSearch.exists)
        shot("unisearch-1-word-picker")
        yoinSearch.tap()
        XCTAssertTrue(yoinSearch.waitForNonExistence(timeout: 5), "the page goes")
        let field = app.textFields.matching(NSPredicate(format: "value CONTAINS '夜航星'")).firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 5), "Search opens holding the words")
        sleep(2)
        shot("unisearch-2-search")
    }

    func test_dock_sendsItsWordsToSearch() {
        launch(words: false)
        let dock = app.textFields[zh ? "搜一首歌" : "Search for a song"].firstMatch
        XCTAssertTrue(dock.waitForExistence(timeout: 20), "the picture's page with its search field")
        // The demo opens the page again for a while if it isn't up; wait that out before it goes.
        sleep(14)
        dock.tap()
        dock.typeText("Night Market\n")
        XCTAssertTrue(dock.waitForNonExistence(timeout: 5), "the page goes")
        let field = app.textFields.matching(NSPredicate(format: "value == 'Night Market'")).firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 5), "Search opens holding the words")
        XCTAssertTrue(app.staticTexts["Night Market"].firstMatch.waitForExistence(timeout: 5)
            || app.buttons.matching(NSPredicate(format: "label CONTAINS 'Night Market'")).firstMatch.exists,
                      "and has searched them")
        sleep(2)
        shot("unisearch-3-dock-search")
    }
}
