import SwiftUI
import XCTest
@testable import Yoin

/// Now Playing opened by something other than a finger on the bar, before the phone's shell has it warmed up (its first
/// two seconds): the "Continue playing" widget's tap and a song handed off from another device. Asked for before the
/// shell was there at all, the shell stepped back and dimmed for a page that never came (YOI-230).
@MainActor
final class NowPlayingLinkTests: XCTestCase {
    private var windows: [UIWindow] = []

    override func tearDown() async throws {
        for w in windows {
            w.isHidden = true
            w.rootViewController = nil
        }
        windows = []
    }

    private func model() -> AppModel {
        let model = AppModel()
        model.isPad = false
        model.path = []
        model.npExpanded = false
        return model
    }

    private func load(_ model: AppModel) {
        let song = PlayableTrack(id: "s", provider: "mock", title: "Paper", artist: "Mina", album: "Letters", albumId: nil,
                                 durationSec: 200, streamURL: URL(fileURLWithPath: "/dev/null"))
        model.player.play(queue: [song], startAt: 0, paused: true)
        XCTAssertNotNil(model.player.currentTrack)
    }

    /// The phone's shell in a window of its own, as a launch builds it.
    private func show(_ model: AppModel) throws {
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.windowLevel = .alert + 1
        window.rootViewController = UIHostingController(rootView: PhoneShell().environment(model).font(.gsf(17)))
        window.isHidden = false
        windows.append(window)
    }

    /// The widget's own address, through what the app does with an address it is opened by.
    private func tapWidget(_ model: AppModel) throws {
        let url = try XCTUnwrap(URL(string: "yoin://widget/now-playing"))
        XCTAssertEqual(WidgetLink.nowPlaying.url, url, "what the widget opens")
        model.handleWidget(try XCTUnwrap(WidgetLink(url: url)))
        XCTAssertTrue(model.npExpanded)
    }

    /// The page is up at full size, not only the shell stepped back for it.
    private func assertPageComes(_ model: AppModel, _ when: String, line: UInt = #line) async throws {
        let deadline = Date().addingTimeInterval(1.6)
        while !(model.np.mounted && model.np.progress > 0.99), Date() < deadline { try await Task.sleep(for: .milliseconds(20)) }
        XCTAssertTrue(model.np.mounted, "\(when): the page never came", line: line)
        XCTAssertGreaterThan(model.np.progress, 0.99, when, line: line)
    }

    /// Asked for before the first window, as `-screen np` does. SwiftUI hands an address over only once the shell is up
    /// (NowPlayingLinkUITests), so no tap comes this way today.
    func test_should_openThePage_when_itIsAskedForBeforeTheShell() async throws {
        let model = model()
        load(model)
        try tapWidget(model)
        try show(model)
        try await assertPageComes(model, "before the shell")
    }

    func test_should_openThePage_when_theWidgetIsTappedJustAfterTheShellCameUp() async throws {
        let model = model()
        load(model)
        try show(model)
        try await Task.sleep(for: .milliseconds(300))
        try tapWidget(model)
        try await assertPageComes(model, "just after the shell")
    }

    /// A cold start with a song handed off (`continueHandoff`): nothing plays, then the song and the page in one go.
    func test_should_openThePage_when_aSongIsHandedOffToAnIdleApp() async throws {
        let model = model()
        model.isIdle = true
        try show(model)
        try await Task.sleep(for: .milliseconds(300))
        model.isIdle = false
        load(model)
        model.setNowPlaying(expanded: true)
        try await assertPageComes(model, "handed off")
    }

    /// Opened that way it still closes, and opens again.
    func test_should_closeAndOpenAgain_when_openedByTheWidget() async throws {
        let model = model()
        load(model)
        try show(model)
        try await Task.sleep(for: .milliseconds(300))
        try tapWidget(model)
        try await assertPageComes(model, "opened")
        model.setNowPlaying(expanded: false)
        let deadline = Date().addingTimeInterval(4)
        while model.np.mounted, Date() < deadline { try await Task.sleep(for: .milliseconds(20)) }
        XCTAssertFalse(model.np.mounted, "folded away")
        try tapWidget(model)
        try await assertPageComes(model, "again")
    }

    /// A widget left over from a song that is gone (a cold start): Home as it is, not stepped back for nothing.
    func test_should_leaveHomeAlone_when_nothingIsLoaded() throws {
        let model = model()
        model.handleWidget(try XCTUnwrap(WidgetLink(url: XCTUnwrap(URL(string: "yoin://widget/now-playing")))))
        XCTAssertFalse(model.npExpanded)
    }
}
