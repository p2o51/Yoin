import XCTest
import YoinShared
@testable import Yoin

/// One Plex account's way to its server (PlexSession): which address, which token, and when the sign-in is over.
@MainActor
final class PlexSessionTests: XCTestCase {
    private var bench: PlexBench!
    private var fake: PlexFake { bench.fake }
    /// Nobody listens there.
    private let dead = "http://127.0.0.1:1"

    override func setUp() async throws { bench = PlexBench() }
    override func tearDown() async throws { bench.fake.stop() }

    private func libraries(_ s: PlexSession) async throws { _ = try await s.call { try await $0.libraries() } }

    /// The cache on disk keeps a request's headers, and so the token.
    func test_should_leaveNothingInTheSystemsCache_when_theServerWasAsked() async throws {
        try await libraries(bench.session())
        XCTAssertEqual(fake.asked("/library/sections/all").count, 1)
        try await Task.sleep(for: .milliseconds(300))
        for path in ["identity", "library/sections/all"] {
            XCTAssertNil(URLCache.shared.cachedResponse(for: URLRequest(url: fake.url.appending(path: path))), path)
        }
    }

    // MARK: Addresses

    func test_should_lookForTheServerOnce_when_manyAskAtTheSameTime() async throws {
        let session = bench.session()
        let all = (0..<12).map { _ in Task { @MainActor in _ = try await session.open() } }
        for one in all { try await one.value }
        XCTAssertEqual(fake.asked("/identity").count, 1)
    }

    func test_should_useTheAddressThatAnswers_when_anotherIsDead() async throws {
        let session = bench.session(fake.credentials().at([(dead, "LOCAL"), (fake.url.absoluteString, "RELAY")]))
        try await libraries(session)
        XCTAssertEqual(session.connection?.uri, fake.url.absoluteString)
        XCTAssertEqual(session.connection?.kind, .relay)
    }

    func test_should_askPlexTvForTheAddress_when_noneOfTheKnownOnesAnswers() async throws {
        let session = bench.session(fake.credentials(uri: dead))
        try await libraries(session)
        XCTAssertEqual(session.connection?.uri, fake.url.absoluteString)
        XCTAssertEqual(bench.renewed.last?.server.connections.map(\.uri), [fake.url.absoluteString], "kept for the next launch")
    }

    func test_should_sayItCantBeReached_when_noAddressAnswers() async {
        fake.edit { $0.servers[0].connections = [(uri: "https://127.0.0.1:1", kind: "local")] }
        let session = bench.session(fake.credentials(uri: "https://127.0.0.1:1"))
        let error = await bench.failure { try await self.libraries(session) }
        XCTAssertEqual(error?.kind, .unreachable)
        XCTAssertEqual(error?.localizedDescription, String(localized: "Couldn't reach the server"))
        // A screen of covers doesn't look anew for each.
        let asked = fake.asked("/api/v2/resources").count
        _ = await bench.failure { try await self.libraries(session) }
        XCTAssertEqual(fake.asked("/api/v2/resources").count, asked)
    }

    func test_should_sendNoToken_when_theOnlyAddressIsPlainHttpOutsideTheHome() async {
        fake.edit { $0.servers[0].connections = [(uri: "http://203.0.113.9:32400", kind: "remote")] }
        let session = bench.session(fake.credentials(uri: "http://203.0.113.9:32400", kind: "REMOTE"))
        let error = await bench.failure { try await self.libraries(session) }
        XCTAssertEqual(error?.kind, .noSecureConnection)
        XCTAssertNil(session.connection)
    }

    func test_should_lookForTheServerAgain_when_theNetworkChanged() async throws {
        let session = bench.session()
        try await libraries(session)
        bench.sessions.networkChanged()
        try await libraries(session)
        XCTAssertEqual(fake.asked("/identity").count, 2)
    }

    func test_should_leaveTheRelay_when_theServerIsHomeAgain() async throws {
        // The home address answers only later.
        let home = PlexFake(library: .small)
        defer { home.stop() }
        home.edit { $0.instead = { $0.path == "/identity" ? .status(503) : nil } }
        let session = bench.session(fake.credentials().at([(home.url.absoluteString, "LOCAL"), (fake.url.absoluteString, "RELAY")]))
        try await libraries(session)
        XCTAssertEqual(session.connection?.kind, .relay)

        home.edit { $0.instead = nil }
        try await libraries(session)
        XCTAssertEqual(session.connection?.kind, .relay, "not looked for on every request")
        bench.now += PlexSession.lookAgain
        try await libraries(session)
        for _ in 0..<100 where session.connection?.kind != .local { try await Task.sleep(for: .milliseconds(20)) }
        XCTAssertEqual(session.connection?.kind, .local)
    }

    // MARK: Tokens

    func test_should_readTheServersAgainAndGoOn_when_theServersTokenChanged() async throws {
        let session = bench.session()
        try await libraries(session)
        fake.edit { ($0.serverToken, $0.listedToken) = ("server-token-2", "server-token-2") }
        try await libraries(session)
        XCTAssertEqual(session.credentials.server.accessToken, "server-token-2")
        XCTAssertEqual(bench.renewed.map(\.server.accessToken), ["server-token-2"])
        XCTAssertTrue(bench.signedOut.isEmpty)
    }

    func test_should_askPlexTvOnce_when_manyAreRefusedAtTheSameTime() async throws {
        let session = bench.session()
        try await libraries(session)
        fake.edit { ($0.serverToken, $0.listedToken) = ("server-token-2", "server-token-2") }
        let all = (0..<8).map { _ in Task { @MainActor in _ = try await session.call { try await $0.libraries() } } }
        for one in all { try await one.value }
        XCTAssertEqual(fake.asked("/api/v2/resources").count, 1)
    }

    func test_should_waitForTheServer_when_itRefusesTheTokenPlexTvStillGives() async {
        fake.edit { $0.serverToken = "not yet read" }
        let session = bench.session(fake.credentials(token: "server-token-1"))
        let error = await bench.failure { try await self.libraries(session) }
        XCTAssertEqual(error?.kind, .http)
        XCTAssertTrue(bench.signedOut.isEmpty, "signing in again would bring the same token")
        fake.edit { $0.serverToken = "server-token-1" }
        let later = await bench.failure { try await self.libraries(session) }
        XCTAssertNil(later)
    }

    func test_should_endTheSignIn_when_plexTvTurnsTheAccountDown() async {
        let session = bench.session()
        fake.edit { ($0.serverToken, $0.accountToken) = ("other", "other") }
        let error = await bench.failure { try await self.libraries(session) }
        XCTAssertEqual(error?.kind, .unauthorized)
        XCTAssertEqual(bench.signedOut, ["plex-a"])
        // Nothing more is sent for it.
        let sent = fake.seen.count
        _ = await bench.failure { try await self.libraries(session) }
        XCTAssertEqual(fake.seen.count, sent)
    }

    func test_should_endTheSignIn_when_theServerIsNoLongerTheAccounts() async {
        let session = bench.session()
        fake.edit {
            $0.serverToken = "other"
            $0.servers = [.init(id: PlexFake.otherServerId, name: "Studio")]
        }
        _ = await bench.failure { try await self.libraries(session) }
        XCTAssertEqual(bench.signedOut, ["plex-a"])
    }

    func test_should_keepTheSignIn_when_plexTvCannotBeAsked() async {
        let session = bench.session()
        fake.edit {
            $0.serverToken = "other"
            $0.instead = { $0.path.hasPrefix("/api/v2/") ? .status(503) : nil }
        }
        let error = await bench.failure { try await self.libraries(session) }
        XCTAssertEqual(error?.kind, .unauthorized)
        XCTAssertTrue(bench.signedOut.isEmpty)
        XCTAssertFalse(session.credentials.revoked)
    }

    // MARK: Repeating

    func test_should_notRepeatAPlay_when_onlyItsAnswerWasLost() async {
        fake.edit { $0.instead = { $0.path == "/:/scrobble" ? PlexFake.Reply(body: Data("x".utf8), cutAfter: 0) : nil } }
        let source = bench.source()
        let error = await bench.failure { try await source.scrobble(PlexFake.rawId("301")) }
        XCTAssertNotNil(error)
        XCTAssertEqual(fake.asked("/:/scrobble").count, 1)
    }

    func test_should_keepOneSession_untilTheSignInIsAnother() {
        let first = bench.session()
        XCTAssertTrue(bench.session() === first)
        XCTAssertFalse(bench.session(fake.credentials(token: "x", uri: "http://127.0.0.1:2")) !== first, "a renewed server is the same sign-in")
        var other = fake.credentials()
        other.accountToken = "account-token-2"
        XCTAssertFalse(bench.session(other) === first)
    }
}
