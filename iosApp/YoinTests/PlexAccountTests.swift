import XCTest
import Security
import YoinShared
@testable import Yoin

/// Plex accounts in the account list (ProfileStore, ProfileManager): what is kept where, and when one asks to sign in again.
@MainActor
final class PlexAccountTests: XCTestCase {
    private final class NoCredentials: ProfileCredentialStore {
        func load(_ profileId: String) -> CredentialRead { .missing }
        func save(_ account: ServerSession.Account, for profileId: String) -> OSStatus { errSecSuccess }
        func delete(_ profileId: String) {}
    }

    private var suite: String!
    private var defaults: UserDefaults!
    private var kept: FakePlexCredentials!
    private var bench: PlexBench!
    private var fake: PlexFake { bench.fake }

    override func setUp() async throws {
        suite = "PlexAccountTests.\(UUID().uuidString)"
        defaults = UserDefaults(suiteName: suite)
        (kept, bench) = (FakePlexCredentials(), PlexBench())
    }

    override func tearDown() async throws {
        defaults.removePersistentDomain(forName: suite)
        bench.fake.stop()
    }

    private func store() -> ProfileStore {
        ProfileStore(defaults: defaults, credentials: NoCredentials(), plex: kept, appleMusicAuthorized: false)
    }

    private func manager(_ store: ProfileStore) -> ProfileManager {
        ProfileManager(store: store, session: ServerSession(), sources: SourceSelection(subsonicSignedIn: false, defaults: defaults),
                       appleAuthorized: { false }, plexSessions: bench.sessions)
    }

    private func user(_ id: String, _ name: String) -> PlexCredentials {
        var c = fake.credentials()
        (c.userId, c.userName) = (id, name)
        return c
    }

    func test_should_keepTokensOutOfTheList_when_saved() throws {
        let store = store()
        let p = try store.savePlex(fake.credentials()).get()
        XCTAssertEqual(p.title, "Mira")
        XCTAssertEqual(p.host, "Attic")
        XCTAssertEqual(kept.items[p.id]?.accountToken, "account-token-1")
        let list = String(decoding: try XCTUnwrap(defaults.data(forKey: ProfileStore.profilesKey)), as: UTF8.self)
        for secret in ["account-token-1", "server-token-1", "127.0.0.1"] { XCTAssertFalse(list.contains(secret), secret) }
        // The next launch reads both back.
        let next = self.store()
        XCTAssertEqual(next.profiles, [p])
        XCTAssertEqual(next.plex(p.id), fake.credentials())
    }

    func test_should_beTwoAccounts_when_twoUsersShareAServer() throws {
        let store = store()
        let a = try store.savePlex(user("user-1", "Mira")).get(), b = try store.savePlex(user("user-2", "Ana")).get()
        XCTAssertNotEqual(a.id, b.id)
        XCTAssertNotEqual(a.plexScope, b.plexScope)
        XCTAssertNotEqual(a.plexFingerprint, b.plexFingerprint)
        // The same user again, with another library: the same account.
        var again = user("user-1", "Mira")
        (again.libraryId, again.libraryTitle) = ("5", "Vinyl")
        let c = try store.savePlex(again).get()
        XCTAssertEqual(c.id, a.id)
        XCTAssertEqual(store.profiles.map(\.id), [a.id, b.id])
        XCTAssertEqual(store.plex(a.id)?.libraryId, "5")
        store.remove(a.id)
        XCTAssertEqual(Array(kept.items.keys), [b.id])
    }

    func test_should_haveAndroidsIdentity_when_synced() throws {
        let p = try store().savePlex(user("user-1", "Mira")).get()
        XCTAssertEqual(p.plexFingerprint, AccountFingerprints.shared.plex(serverId: PlexFake.serverId, userId: "user-1"))
        XCTAssertEqual(p.plexScope, "plex|\(PlexFake.serverId)|user-1")
    }

    func test_should_notAddTheAccount_when_theKeychainRefuses() {
        kept.status = errSecInteractionNotAllowed
        let store = store()
        guard case .failure(.keychain(errSecInteractionNotAllowed)) = store.savePlex(fake.credentials()) else { return XCTFail() }
        XCTAssertTrue(store.profiles.isEmpty)
    }

    func test_should_askToSignInAgain_when_plexTvEndsTheSignIn() async throws {
        let store = store(), manager = manager(store)
        XCTAssertNil(manager.connectPlex(fake.credentials(), activate: true))
        let p = try XCTUnwrap(manager.active)
        XCTAssertEqual(p.service, .plex)
        XCTAssertFalse(manager.needsSignIn(p))
        fake.edit { ($0.serverToken, $0.accountToken) = ("other", "other") }
        let source = try XCTUnwrap(manager.plexSource(p.id))
        _ = await bench.failure { _ = try await source.playlists() }
        XCTAssertTrue(manager.needsSignIn(p))
        XCTAssertEqual(kept.items[p.id]?.revoked, true, "the next launch knows too")
        XCTAssertEqual(manager.active?.id, p.id, "its music on this device stays")
        // Signed in again: the same account goes on.
        XCTAssertNil(manager.connectPlex(fake.credentials(), activate: false))
        XCTAssertFalse(manager.needsSignIn(p))
        let back = try XCTUnwrap(manager.plexSource(p.id))
        let lists = try await back.playlists()
        XCTAssertEqual(lists.count, 1)
    }

    func test_should_keepTheNewToken_when_theServersChanged() async throws {
        let store = store(), manager = manager(store)
        XCTAssertNil(manager.connectPlex(fake.credentials(), activate: true))
        let id = try XCTUnwrap(manager.activeId)
        fake.edit { ($0.serverToken, $0.listedToken) = ("server-token-2", "server-token-2"); $0.servers[0].name = "Cellar" }
        _ = try await manager.plexSource(id)?.playlists()
        XCTAssertEqual(kept.items[id]?.server.accessToken, "server-token-2")
        XCTAssertEqual(manager.active?.host, "Cellar")
    }

    func test_should_forgetTheSignIn_when_theAccountIsRemoved() throws {
        let store = store(), manager = manager(store)
        XCTAssertNil(manager.connectPlex(fake.credentials(), activate: true))
        let id = try XCTUnwrap(manager.activeId)
        manager.remove(id)
        XCTAssertTrue(kept.items.isEmpty)
        XCTAssertNil(manager.plexSource(id))
        XCTAssertNil(manager.activeId)
    }

    func test_should_stayWhereItIs_when_theServerDoesntAnswerASwitch() async throws {
        let store = store(), manager = manager(store)
        XCTAssertNil(manager.connectPlex(user("user-1", "Mira"), activate: true))
        XCTAssertNil(manager.connectPlex(user("user-2", "Ana"), activate: false))
        let first = manager.activeId, second = try XCTUnwrap(manager.profiles.last?.id)
        fake.edit { $0.instead = { _ in .status(503) } }
        await manager.switchTo(second)
        XCTAssertEqual(manager.activeId, first)
        XCTAssertEqual(manager.failure?.profileId, second)
        fake.edit { $0.instead = nil }
        bench.sessions.networkChanged()
        await manager.switchTo(second)
        XCTAssertEqual(manager.activeId, second)
    }

    func test_should_useTheKeychain_when_itIsThere() throws {
        let store = KeychainPlexCredentials(), id = "plex-test-\(UUID().uuidString)"
        let c = fake.credentials()
        let status = store.save(c, for: id)
        try XCTSkipIf(status == errSecMissingEntitlement, "no Keychain in an unsigned build")
        defer { store.delete(id) }
        XCTAssertEqual(status, errSecSuccess)
        XCTAssertEqual(store.load(id), c)
        store.delete(id)
        XCTAssertNil(store.load(id))
    }
}
