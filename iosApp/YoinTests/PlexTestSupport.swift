import Foundation
import Security
import YoinShared
@testable import Yoin

/// Sign-ins in memory, standing in for the Keychain.
final class FakePlexCredentials: PlexCredentialStore, @unchecked Sendable {
    private let lock = NSLock()
    private var kept: [String: PlexCredentials] = [:]
    var status: OSStatus = errSecSuccess
    var items: [String: PlexCredentials] { lock.withLock { kept } }

    func load(_ profileId: String) -> PlexCredentials? { items[profileId] }

    func save(_ credentials: PlexCredentials, for profileId: String) -> OSStatus {
        lock.withLock { if status == errSecSuccess { kept[profileId] = credentials } }
        return status
    }

    func delete(_ profileId: String) { lock.withLock { kept[profileId] = nil } }
}

/// The app's Plex code against a made-up server.
@MainActor
final class PlexBench {
    let fake: PlexFake
    let net: PlexNet
    let sessions: PlexSessions
    var now = Date(timeIntervalSince1970: 1_800_000_000)
    private(set) var renewed: [PlexCredentials] = []
    private(set) var signedOut: [String] = []

    init(_ library: PlexFakeLibrary = .small) {
        let fake = PlexFake(library: library)
        self.fake = fake
        net = PlexNet(plexTv: fake.url)
        var clock: () -> Date = { Date() }
        sessions = PlexSessions(net: net, identity: PlexBench.identity, clock: { clock() })
        clock = { [unowned self] in now }
        sessions.onRenewed = { [unowned self] _, c in renewed.append(c) }
        sessions.onSignedOut = { [unowned self] in signedOut.append($0) }
    }

    static let identity = PlexIdentity(clientIdentifier: "test-client", version: "1.0", platform: "iOS", platformVersion: nil,
                                       device: nil, deviceName: nil)

    func session(_ credentials: PlexCredentials? = nil, id: String = "plex-a") -> PlexSession {
        sessions.open(id, credentials ?? fake.credentials())
    }

    func source(_ credentials: PlexCredentials? = nil) -> PlexSource { PlexSource(session: session(credentials)) }

    func failure(_ body: () async throws -> Void) async -> PlexError? {
        do { try await body(); return nil } catch { return PlexError(error) }
    }
}

extension PlexCredentials {
    func at(_ connections: [(String, String)]) -> PlexCredentials {
        var c = self
        c.server.connections = connections.map { .init(uri: $0.0, kind: $0.1) }
        return c
    }
}
