import XCTest
import YoinShared
@testable import Yoin

/// Signing in to Plex (PlexSignIn) against a made-up plex.tv: what is asked, and what is left when it doesn't work out.
@MainActor
final class PlexSignInTests: XCTestCase {
    /// Plex's page: stays open until [sendBack] or [shut].
    private final class Page: PlexSignInPage {
        private var answer: CheckedContinuation<Bool, Never>?
        private(set) var opened: [URL] = []
        private(set) var closed = 0

        func open(_ url: URL) async -> Bool {
            opened.append(url)
            return await withCheckedContinuation { answer = $0 }
        }

        func close() { closed += 1; end(false) }
        func sendBack() { end(true) }
        func shut() { end(false) }
        private func end(_ back: Bool) { answer?.resume(returning: back); answer = nil }
    }

    private var bench: PlexBench!
    private var page: Page!
    private var saved: [PlexCredentials] = []
    private var existing: PlexCredentials?
    private var saveFails: String?
    private var fake: PlexFake { bench.fake }

    override func setUp() async throws {
        (bench, page) = (PlexBench(), Page())
        (saved, existing, saveFails) = ([], nil, nil)
    }

    override func tearDown() async throws { bench.fake.stop() }

    private func signIn(poll: Duration = .milliseconds(20)) -> PlexSignIn {
        PlexSignIn(clients: bench.sessions.clients, page: page, poll: poll, existing: { [unowned self] in existing },
                   save: { [unowned self] in
                       if saveFails == nil { saved.append($0) }
                       return saveFails
                   })
    }

    private func wait(_ what: String = "", _ done: () -> Bool, file: StaticString = #filePath, line: UInt = #line) async {
        for _ in 0..<1000 {
            if done() { return }
            try? await Task.sleep(for: .milliseconds(10))
        }
        XCTFail("timed out \(what)", file: file, line: line)
    }

    private func settled(_ s: PlexSignIn) async -> PlexSignIn.State {
        await wait("in \(s.state)", { !s.isBusy && s.state != .idle })
        return s.state
    }

    private let attic = PlexSignIn.Server(id: PlexFake.serverId, name: "Attic", owned: true)
    private let studio = PlexSignIn.Server(id: PlexFake.otherServerId, name: "Studio", owned: true)

    private func twoServers() {
        fake.edit { $0.servers = [.init(id: PlexFake.serverId, name: "Attic"), .init(id: PlexFake.otherServerId, name: "Studio")] }
    }

    // MARK: Done

    func test_should_askNothing_when_thereIsOneServerAndOneLibrary() async throws {
        let s = signIn()
        s.start()
        let state = await settled(s)
        XCTAssertEqual(state, .done)
        let c = try XCTUnwrap(saved.first)
        XCTAssertEqual(saved.count, 1)
        XCTAssertEqual(c.accountToken, "account-token-1")
        XCTAssertEqual(c.userId, "user-uuid-1")
        XCTAssertEqual(c.userName, "Mira")
        XCTAssertEqual(c.server.id, PlexFake.serverId)
        XCTAssertEqual(c.server.accessToken, "server-token-1")
        XCTAssertEqual([c.libraryId, c.libraryTitle], ["3", "Music"])
        XCTAssertGreaterThan(page.closed, 0, "Plex's page goes away by itself")
        // Plex's page sends the user back over Yoin's web address.
        let url = try XCTUnwrap(page.opened.first?.absoluteString.removingPercentEncoding)
        XCTAssertTrue(url.hasPrefix("https://app.plex.tv/auth"), url)
        XCTAssertTrue(url.contains("https://yoin.gojyuplus.com/plex"), url)
        XCTAssertFalse(url.contains("token"), url)
    }

    func test_should_waitForThePage_when_theUserIsStillThere() async {
        fake.edit { $0.signedIn = false }
        let s = signIn()
        s.start()
        await wait { self.fake.asked("/api/v2/pins/77").count > 2 }
        XCTAssertEqual(s.state, .inBrowser)
        XCTAssertTrue(saved.isEmpty)
        fake.edit { $0.signedIn = true }
        let state = await settled(s)
        XCTAssertEqual(state, .done)
    }

    func test_should_lookAtOnce_when_thePageSendsTheUserBack() async {
        fake.edit { $0.signedIn = false }
        let s = signIn(poll: .seconds(60))
        s.start()
        await wait { self.fake.asked("/api/v2/pins/77").count == 1 && !self.page.opened.isEmpty }
        fake.edit { $0.signedIn = true }
        page.sendBack()
        let state = await settled(s)
        XCTAssertEqual(state, .done)
    }

    // MARK: Not done

    func test_should_leaveNothing_when_thePageIsClosed() async {
        fake.edit { $0.signedIn = false }
        let s = signIn()
        s.start()
        await wait { !self.page.opened.isEmpty }
        page.shut()
        await wait { s.state == .idle }
        XCTAssertTrue(saved.isEmpty)
        XCTAssertTrue(fake.asked("/api/v2/user").isEmpty)
    }

    func test_should_stopAsking_when_cancelled() async {
        fake.edit { $0.signedIn = false }
        let s = signIn()
        s.start()
        await wait { !self.page.opened.isEmpty }
        s.cancel()
        XCTAssertEqual(s.state, .idle)
        XCTAssertGreaterThan(page.closed, 0)
        try? await Task.sleep(for: .milliseconds(100))
        let asked = fake.seen.count
        fake.edit { $0.signedIn = true }
        try? await Task.sleep(for: .milliseconds(200))
        XCTAssertEqual(fake.seen.count, asked)
        XCTAssertEqual(s.state, .idle)
        XCTAssertTrue(saved.isEmpty)
    }

    func test_should_leaveTheNewPageOpen_when_startedAgainRightAfterCancelling() async {
        fake.edit { $0.signedIn = false }
        // Slow to look, so that the cancelled one ends as late as it can.
        let s = signIn(poll: .milliseconds(400))
        s.start()
        await wait { self.fake.asked("/api/v2/pins/77").count == 1 && !self.page.opened.isEmpty }
        s.cancel()
        s.start()
        await wait { self.page.opened.count == 2 }
        let closed = page.closed
        try? await Task.sleep(for: .milliseconds(300))
        XCTAssertEqual(page.closed, closed)
        XCTAssertEqual(s.state, .inBrowser)
        fake.edit { $0.signedIn = true }
        let state = await settled(s)
        XCTAssertEqual(state, .done)
    }

    func test_should_sayItExpired_when_thePinIsGone() async {
        fake.edit { ($0.signedIn, $0.pinGone) = (false, true) }
        let s = signIn()
        s.start()
        let state = await settled(s)
        XCTAssertEqual(state, .failed(.expired))
        XCTAssertTrue(saved.isEmpty)
        // And from the start again.
        fake.edit { ($0.signedIn, $0.pinGone) = (true, false) }
        s.start()
        let again = await settled(s)
        XCTAssertEqual(again, .done)
    }

    func test_should_sayItCantReachPlex_when_plexTvIsAway() async {
        fake.edit { $0.instead = { $0.path.hasPrefix("/api/v2/pins") ? .status(503) : nil } }
        let s = signIn()
        s.start()
        guard case .failed(.plex(let error)) = await settled(s) else { return XCTFail("\(s.state)") }
        XCTAssertTrue(error.isTransient)
        XCTAssertTrue(page.opened.isEmpty)
    }

    func test_should_sayWhy_when_theSignInCantBeKept() async {
        saveFails = "Up to 5 accounts"
        let s = signIn()
        s.start()
        let state = await settled(s)
        XCTAssertEqual(state, .failed(.notSaved("Up to 5 accounts")))
    }

    // MARK: Choosing

    func test_should_askWhichServerAndLibrary_when_thereAreSeveral() async {
        twoServers()
        fake.edit { $0.libraries = [("3", "Music"), ("5", "Vinyl")] }
        let s = signIn()
        s.start()
        let servers = await settled(s)
        XCTAssertEqual(servers, .pickServer([attic, studio], problem: nil))
        s.pickServer(studio.id)
        let libraries = await settled(s)
        XCTAssertEqual(libraries, .pickLibrary([.init(id: "3", title: "Music"), .init(id: "5", title: "Vinyl")], otherServers: true))
        XCTAssertTrue(saved.isEmpty)
        s.otherServers()
        XCTAssertEqual(s.state, .pickServer([attic, studio], problem: nil))
        s.pickServer(attic.id)
        _ = await settled(s)
        s.pickLibrary("5")
        XCTAssertEqual(s.state, .done)
        XCTAssertEqual(saved.map(\.server.id), [attic.id])
        XCTAssertEqual(saved.map(\.libraryId), ["5"])
    }

    func test_should_offerTheOtherServer_when_oneHasNoMusicOrIsAway() async {
        twoServers()
        fake.edit { $0.instead = { $0.path == "/library/sections/all" ? .json(#"{"MediaContainer":{"Directory":[]}}"#) : nil } }
        let s = signIn()
        s.start()
        _ = await settled(s)
        s.pickServer(attic.id)
        let empty = await settled(s)
        XCTAssertEqual(empty, .pickServer([attic, studio], problem: .noMusic("Attic")))
        fake.edit { $0.instead = { $0.path == "/identity" ? .status(503) : nil } }
        s.pickServer(attic.id)
        guard case .pickServer(_, problem: .plex(let error)?) = await settled(s) else { return XCTFail("\(s.state)") }
        XCTAssertEqual(error.localizedDescription, String(localized: "Couldn't reach the server"))
        s.pickServer(studio.id)
        let state = await settled(s)
        XCTAssertEqual(state, .done)
        XCTAssertEqual(saved.map(\.server.id), [studio.id])
    }

    func test_should_sayWhatIsMissing_when_thereIsNoServerOrMusic() async {
        fake.edit { $0.servers = [] }
        let s = signIn()
        s.start()
        let none = await settled(s)
        XCTAssertEqual(none, .failed(.noServer))
        fake.edit { $0.servers = [.init(id: PlexFake.serverId, name: "Attic")]; $0.libraries = [] }
        s.start()
        let empty = await settled(s)
        XCTAssertEqual(empty, .failed(.noMusic("Attic")))
        XCTAssertTrue(saved.isEmpty)
    }

    // MARK: Again

    func test_should_keepTheServerAndLibrary_when_signedInAgain() async {
        twoServers()
        fake.edit { $0.libraries = [("3", "Music"), ("5", "Vinyl")] }
        existing = fake.credentials()
        existing?.libraryId = "5"
        let s = signIn()
        s.start()
        let state = await settled(s)
        XCTAssertEqual(state, .done)
        XCTAssertEqual(saved.map(\.libraryTitle), ["Vinyl"])
        // The library is gone: which one is asked, on the same server.
        existing?.libraryId = "9"
        s.start()
        guard case .pickLibrary(_, otherServers: false) = await settled(s) else { return XCTFail("\(s.state)") }
    }

    func test_should_refuseAnotherUserOrServer_when_signedInAgain() async {
        existing = fake.credentials()
        existing?.userId = "someone-else"
        let s = signIn()
        s.start()
        let user = await settled(s)
        XCTAssertEqual(user, .failed(.otherAccount))
        existing = fake.credentials()
        existing?.server.id = "gone"
        existing?.server.name = "Cellar"
        s.start()
        let server = await settled(s)
        XCTAssertEqual(server, .failed(.serverGone("Cellar")))
        XCTAssertTrue(saved.isEmpty)
    }
}
