import XCTest

/// The "Continue playing" widget's tap, by its own address: on a start of the app with a song loaded (as after the
/// widget's Play woke it in the background) and on an app just opened, Now Playing comes up in front (YOI-230: with
/// `-screen np` the shell stepped back and dimmed for a page that never came).
final class NowPlayingLinkUITests: XCTestCase {
    private let link = URL(string: "yoin://widget/now-playing")!

    private func app() -> XCUIApplication {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["-screen", "home", "-silentAudio", "YES", "-queueDemo", "YES", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        return app
    }

    private func assertOpen(_ app: XCUIApplication, _ when: String, line: UInt = #line) {
        let close = app.buttons["Collapse Now Playing"].firstMatch
        XCTAssertTrue(close.waitForExistence(timeout: 20), "\(when): no Now Playing", line: line)
        let deadline = Date().addingTimeInterval(5)
        while !close.isHittable, Date() < deadline { usleep(100_000) }
        XCTAssertTrue(close.isHittable, "\(when): Now Playing isn't in front", line: line)
        let a = XCTAttachment(screenshot: app.screenshot())
        a.name = when
        a.lifetime = .keepAlways
        add(a)
    }

    func test_should_openNowPlaying_when_theWidgetsTapStartsTheApp() {
        let app = app()
        app.terminate()
        app.open(link)
        assertOpen(app, "started by the link")
    }

    func test_should_openNowPlaying_when_theWidgetIsTappedAsTheAppComesUp() {
        let app = app()
        app.launch()
        app.open(link)
        assertOpen(app, "just opened")
    }
}
