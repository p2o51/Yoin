import XCTest

/// The Inbox widget on the Home Screen (YOI-63, Android #530's device check), driven through SpringBoard: the gallery
/// offers Yoin's Inbox widget, it goes on the Home Screen, and its three keys (Image, Identify song, Links and
/// text) open Yoin on the Inbox with the add panel at their place. On an English or a Chinese simulator; slow and tied to SpringBoard's own words, so it
/// is for QA runs rather than CI. Screenshots go to `INBOX_SHOT_DIR` when set (`TEST_RUNNER_INBOX_SHOT_DIR`).
final class InboxWidgetUITests: XCTestCase {
    private var springboard: XCUIApplication { XCUIApplication(bundleIdentifier: "com.apple.springboard") }

    override func setUp() {
        continueAfterFailure = false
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

    /// The first of [labels] SpringBoard shows as a button.
    private func button(_ labels: [String], timeout: TimeInterval = 5) -> XCUIElement? {
        let deadline = Date().addingTimeInterval(timeout)
        repeat {
            for label in labels {
                // SpringBoard's labels carry stray spaces (" Add Widget").
                let b = springboard.buttons.matching(NSPredicate(format: "label ==[c] %@ OR label ==[c] %@", label, " \(label)")).firstMatch
                if b.exists { return b }
            }
            usleep(250_000)
        } while Date() < deadline
        return nil
    }

    private func key(_ labels: String...) -> XCUIElement {
        springboard.buttons.matching(NSPredicate(format: "label IN %@", labels)).firstMatch
    }

    private func putOnTheHomeScreen() throws {
        // Edit the Home Screen: hold an empty spot, then Edit › Add Widget.
        springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.62)).press(forDuration: 1.6)
        if let edit = button(["Edit", "编辑"], timeout: 4) { edit.tap() }
        let add = try XCTUnwrap(button(["Add Widget", "添加小组件"], timeout: 6), springboard.debugDescription)
        add.tap()
        let search = springboard.searchFields.firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 8), springboard.debugDescription)
        search.tap()
        search.typeText("Yoin")
        sleep(2)
        let yoin = springboard.cells.containing(NSPredicate(format: "label CONTAINS 'Yoin'")).firstMatch
        if yoin.waitForExistence(timeout: 5) { yoin.tap() } else { springboard.staticTexts["Yoin"].firstMatch.tap() }
        sleep(2)
        // Swipe through Yoin's widgets to Inbox (Play, Memory, Inbox).
        let named = springboard.staticTexts.matching(NSPredicate(format: "label IN %@", ["Inbox", "收件箱"])).firstMatch
        for _ in 0..<6 where !named.exists {
            springboard.swipeLeft()
            sleep(1)
        }
        XCTAssertTrue(named.waitForExistence(timeout: 4), springboard.debugDescription)
        shot("widget-gallery-small-en")
        springboard.swipeLeft()
        sleep(1)
        shot("widget-gallery-medium-en")
        try XCTUnwrap(button(["Add Widget", "添加小组件"], timeout: 4), springboard.debugDescription).tap()
        sleep(2)
        if let done = button(["Done", "完成"], timeout: 4) { done.tap() } else { XCUIDevice.shared.press(.home) }
        sleep(2)
    }

    func test_should_putTheInboxWidgetOnTheHomeScreen_andOpenThePanelFromIt() throws {
        // A demo Inbox to land on, then home.
        let app = XCUIApplication()
        app.launchArguments = ["-silentAudio", "YES", "-screen", "library-inbox", "-inboxDemo", "few", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        sleep(3)
        XCUIDevice.shared.press(.home)
        sleep(2)
        // There from an earlier run already, or put there now.
        if !key("Image", "图像").exists { try putOnTheHomeScreen() }
        shot("widget-home-en")
        // Image: the camera's place (the simulator has none: the panel says so, or asks first).
        let image = key("Image", "图像")
        XCTAssertTrue(image.waitForExistence(timeout: 5), springboard.debugDescription)
        image.tap()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 10))
        // The very first time, the system's own question.
        if let allow = button(["Allow", "OK", "允许", "好"], timeout: 4) { allow.tap() }
        XCTAssertTrue(app.buttons["add-panel-close"].waitForExistence(timeout: 10), "the panel")
        sleep(2)
        shot("widget-image-opened-en")
        // Identify song: straight to listening (the microphone question first).
        XCUIDevice.shared.press(.home)
        sleep(2)
        key("Identify song", "听歌识曲").tap()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 10))
        sleep(3)
        shot("widget-identify-opened-en")
        // Links and text: the field, ready to type or paste into; nothing reads the clipboard by itself.
        XCUIDevice.shared.press(.home)
        sleep(2)
        UIPasteboard.general.string = "https://open.spotify.com/album/4m2880jivSbbyEGAKfITCa"
        let text = key("Links and text", "链接和文本")
        XCTAssertTrue(text.waitForExistence(timeout: 5), springboard.debugDescription)
        text.tap()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 10))
        XCTAssertTrue(app.descendants(matching: .any)["add-field"].firstMatch.waitForExistence(timeout: 5))
        sleep(1)
        shot("widget-text-opened-en")
    }
}
