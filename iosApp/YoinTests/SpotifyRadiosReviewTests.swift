import XCTest
@preconcurrency import SpotifyiOS
@testable import Yoin

/// Rebecca's review of #495: the radio heard playing is the account's (an account switch or a sign-out leaves
/// none on the next account's shelf), and App Remote's content reads resume their caller exactly once, whether
/// Spotify answers, fails, never answers, or drops the connection while it waits.
@MainActor
final class SpotifyRadiosReviewTests: XCTestCase {
    private let radioURI = "spotify:playlist:37i9dQZF1E4ve3cX73IjxB"

    private var home: [SpotifyContentContainer] {
        [SpotifyContentContainer(title: "Recommended Stations", subtitle: "", uri: "spotify:section:s", items: [
            SpotifyContentItem(title: "Kim Petras Radio", subtitle: "Troye Sivan", uri: "spotify:playlist:37i9dQZF1E4AmdoYf3abXY",
                               imageIdentifier: nil, isPlayable: true, isContainer: false),
        ])]
    }

    // MARK: The radio playing is the account's

    func test_should_not_carry_account_As_playing_radio_onto_account_Bs_shelf() {
        let shelf = SpotifyRadioShelf(defaults: UserDefaults(suiteName: "radios-\(UUID())")!)
        shelf.bind(account: "spA")
        _ = shelf.read(account: "spA", own: [], containers: home)
        shelf.heard(contextURI: radioURI, title: "Yves Radio", account: "spA")
        XCTAssertEqual(shelf.current(account: "spA")?.first?.title, "Yves Radio")

        // The app switches to account B: the read and the radio heard for A are gone.
        shelf.bind(account: "spB")
        XCTAssertNil(shelf.playing)
        XCTAssertNil(shelf.current(account: "spB"), "no read for B yet: nothing of A's shows")
        let b = shelf.read(account: "spB", own: [], containers: home)
        XCTAssertEqual(b.map(\.title), ["Kim Petras Radio"], "A's playing radio isn't on B's shelf")
        XCTAssertEqual(shelf.remembered("spB"), [])
        XCTAssertEqual(shelf.remembered("spA").map(\.title), ["Yves Radio"], "A's remembered radios stay A's")

        // Binding the same account again keeps what it read.
        shelf.bind(account: "spB")
        XCTAssertNotNil(shelf.current(account: "spB"))
    }

    func test_should_keep_the_playing_radio_off_another_accounts_shelf_even_without_a_reset() {
        let shelf = SpotifyRadioShelf(defaults: UserDefaults(suiteName: "radios-\(UUID())")!)
        shelf.heard(contextURI: radioURI, title: "Yves Radio", account: "spA")
        XCTAssertEqual(shelf.read(account: "spB", own: [], containers: home).map(\.title), ["Kim Petras Radio"])
        // Heard again for B (the Spotify app plays on), it is B's now.
        shelf.heard(contextURI: radioURI, title: "Yves Radio", account: "spB")
        XCTAssertEqual(shelf.current(account: "spB")?.first?.title, "Yves Radio")
    }

    func test_should_forget_the_playing_radio_when_the_spotify_session_is_cleared() {
        let shared = SpotifyRadioShelf.shared
        let account = "radios-signout-\(UUID())"
        defer { shared.defaults.removeObject(forKey: "yoin_spotify_radios.\(account)"); shared.bind(account: nil) }
        shared.bind(account: account)
        _ = shared.read(account: account, own: [], containers: home)
        shared.heard(contextURI: radioURI, title: "Yves Radio", account: account)
        XCTAssertNotNil(shared.playing)

        // Sign-out / revoke / switching to another service's account all clear the Spotify session.
        AppModel().clearSpotifySessionState()
        XCTAssertNil(shared.playing)
        XCTAssertNil(shared.account)
        XCTAssertNil(shared.current(account: account))
    }

    // MARK: Content reads resume exactly once

    private var link: ContentFakeLink!
    private var remote: SpotifyRemote!

    private func connected() async {
        let link = ContentFakeLink()
        self.link = link
        remote = SpotifyRemote(makeLink: { _, _ in link }, clientId: { "cid" }, enabled: { true })
        remote.bind(account: "spA")
        let ok = await remote.connect(timeout: 2)
        XCTAssertTrue(ok)
    }

    override func tearDown() async throws {
        remote?.disconnect()
        remote = nil
        link = nil
    }

    private let song = SpotifyContentItem(title: "More", subtitle: "ILLIT", uri: "spotify:track:43qlhwe1QGcr1T7eeXcRqn",
                                          imageIdentifier: nil, isPlayable: true, isContainer: false)

    func test_should_return_the_answer_once_and_drop_a_second_callback() async {
        await connected()
        let read = Task { await remote.fetchContentChildren(radioURI) }
        await waitForRead()
        link.answer([song])
        link.answer(nil)
        let items = await read.value
        XCTAssertEqual(items, [song])
        XCTAssertEqual(remote.pendingReadCount, 0)
    }

    func test_should_return_nil_when_app_remote_fails_the_read() async {
        await connected()
        let read = Task { await remote.fetchContentChildren(radioURI) }
        await waitForRead()
        link.answer(nil)
        let items = await read.value
        XCTAssertNil(items)
    }

    func test_should_give_up_when_app_remote_never_answers() async {
        await connected()
        remote.contentReadTimeoutSec = 0.2
        let started = Date()
        let items = await remote.fetchContentChildren(radioURI)
        XCTAssertNil(items)
        XCTAssertLessThan(Date().timeIntervalSince(started), 3)
        XCTAssertEqual(remote.pendingReadCount, 0)
        // Its answer coming after all is dropped (resuming twice would trap).
        link.answer([song])
    }

    func test_should_end_the_read_when_spotify_drops_the_connection_mid_call() async {
        await connected()
        remote.contentReadTimeoutSec = 30
        let read = Task { await remote.fetchContentChildren(radioURI) }
        await waitForRead()
        let started = Date()
        link.dropBySpotify()
        let items = await read.value
        XCTAssertNil(items)
        XCTAssertLessThan(Date().timeIntervalSince(started), 3, "not left waiting for the timeout")
        link.answer([song])
        XCTAssertEqual(remote.pendingReadCount, 0)
    }

    func test_should_end_reads_when_yoin_closes_the_connection_mid_call() async {
        await connected()
        remote.contentReadTimeoutSec = 30
        let children = Task { await remote.fetchContentChildren(radioURI) }
        let containers = Task { await remote.fetchMadeForYouContainers() }
        await waitForRead(count: 2)
        remote.bind(account: "spB")
        let items = await children.value
        let sections = await containers.value
        XCTAssertNil(items)
        XCTAssertEqual(sections, [])
        link.answer([song])
        link.answerContainers(home)
    }

    func test_should_read_nothing_when_not_connected() async {
        let remote = SpotifyRemote(makeLink: { _, _ in ContentFakeLink() }, clientId: { "cid" }, enabled: { true })
        let items = await remote.fetchContentChildren(radioURI)
        XCTAssertNil(items)
        let sections = await remote.fetchMadeForYouContainers()
        XCTAssertEqual(sections, [])
    }

    private func waitForRead(count: Int = 1) async {
        let end = Date().addingTimeInterval(3)
        while remote.pendingReadCount < count, Date() < end {
            try? await Task.sleep(for: .milliseconds(10))
        }
        XCTAssertEqual(remote.pendingReadCount, count)
    }
}

/// An App Remote connection that holds each content read until the test answers it (or never does).
@MainActor
private final class ContentFakeLink: AppRemoteLink {
    private(set) var isConnected = false
    var accessToken: String?
    var onEstablished: (() -> Void)?
    var onConnectFailed: ((String) -> Void)?
    var onDisconnected: ((String) -> Void)?
    var onPlayerState: ((RemotePlayerState) -> Void)?
    private var children: [@MainActor ([SpotifyContentItem]?) -> Void] = []
    private var containers: [@MainActor ([SpotifyContentContainer]) -> Void] = []

    func connect() {
        Task { @MainActor in
            self.isConnected = true
            self.onEstablished?()
        }
    }

    func disconnect() {
        guard isConnected else { return }
        isConnected = false
        Task { @MainActor in self.onDisconnected?("Connection terminated.") }
    }

    /// Spotify ends the connection from its side; the SDK never answers the reads on it.
    func dropBySpotify() {
        isConnected = false
        onDisconnected?("Connection terminated.")
    }

    /// Answers every children read held so far (an answer after the read ended is what a late SDK does).
    func answer(_ items: [SpotifyContentItem]?) {
        children.forEach { $0(items) }
    }

    func answerContainers(_ c: [SpotifyContentContainer]) {
        containers.forEach { $0(c) }
    }

    func fetchContentChildren(_ uri: String, _ completion: @escaping @MainActor ([SpotifyContentItem]?) -> Void) {
        children.append(completion)
    }

    func fetchRecommendedContainers(_ completion: @escaping @MainActor ([SpotifyContentContainer]) -> Void) {
        containers.append(completion)
    }

    func authorizeAndPlay(_ uri: String, opened: @escaping @MainActor (Bool) -> Void) { opened(false) }
    func handback(_ url: URL) -> (token: String?, error: String?) { (nil, nil) }
    func subscribe(_ done: @escaping (Error?) -> Void) { done(nil) }
    func getPlayerState(_ done: @escaping (RemotePlayerState?, Error?) -> Void) { done(nil, nil) }
    func play(_ uri: String, _ done: @escaping (Error?) -> Void) { done(nil) }
    func playContext(_ uri: String, index: Int, while still: @escaping @MainActor () -> Bool,
                     _ done: @escaping (Error?) -> Void) { done(nil) }
    func resume(_ done: @escaping (Error?) -> Void) { done(nil) }
    func pause(_ done: @escaping (Error?) -> Void) { done(nil) }
    func seek(toMs ms: Int, _ done: @escaping (Error?) -> Void) { done(nil) }
    func skip(forward: Bool, _ done: @escaping (Error?) -> Void) { done(nil) }
    func enqueue(_ uri: String, _ done: @escaping (Error?) -> Void) { done(nil) }
    func setShuffle(_ on: Bool) {}
    func setRepeat(_ mode: SPTAppRemotePlaybackOptionsRepeatMode) {}
}
