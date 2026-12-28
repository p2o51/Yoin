import Foundation
import Security
import UIKit
import YoinShared

/// A signed-in Plex account and the one server and music library its profile plays from (Android
/// `ProfileCredentials.Plex`). [server] is as plex.tv last listed it: its token and addresses change, and
/// `PlexSession` writes the new ones back without a sign-in.
struct PlexCredentials: Codable, Equatable, Sendable {
    struct Server: Codable, Equatable, Sendable {
        /// The server's `machineIdentifier`.
        var id: String
        var name: String
        var owned: Bool = true
        /// The server's own token, not the account's.
        var accessToken: String
        var connections: [Connection] = []
    }

    /// [kind] is a shared `PlexConnectionKind` name.
    struct Connection: Codable, Equatable, Sendable {
        var uri: String
        var kind: String
    }

    var accountToken: String
    /// plex.tv's id of the user, which stays the same when the account is renamed.
    var userId: String
    var userName: String?
    var server: Server
    var libraryId: String
    var libraryTitle: String
    /// plex.tv no longer takes [accountToken], or no longer lists the server; signing in again clears it.
    var revoked: Bool = false
}

// No token in a log, a crash report or a failed test, however this gets there.
extension PlexCredentials: CustomStringConvertible, CustomDebugStringConvertible, CustomReflectable {
    var description: String { "PlexCredentials(server: \(server.id), library: \(libraryId), revoked: \(revoked))" }
    var debugDescription: String { description }
    var customMirror: Mirror { Mirror(self, children: ["server": server.id, "library": libraryId, "revoked": revoked]) }
}

extension PlexCredentials.Server: CustomStringConvertible, CustomDebugStringConvertible, CustomReflectable {
    var description: String { "Server(id: \(id), connections: \(connections.count))" }
    var debugDescription: String { description }
    var customMirror: Mirror { Mirror(self, children: ["id": id, "connections": connections.count]) }
}

extension PlexCredentials.Server {
    init(_ s: PlexServer) {
        self.init(id: s.id, name: s.name, owned: s.owned, accessToken: s.accessToken.value,
                  connections: s.connections.map { .init(uri: $0.uri, kind: $0.kind.name) })
    }

    var shared: PlexServer {
        PlexServer(id: id, name: name, owned: owned, version: nil, accessToken: PlexToken(value: accessToken),
                   connections: connections.compactMap { c in
                       PlexConnectionKind.entries.first { $0.name == c.kind }.map { PlexConnection(uri: c.uri, kind: $0) }
                   })
    }
}

/// Each Plex account's sign-in, one Keychain item apiece (this device only), as for the other services.
protocol PlexCredentialStore: Sendable {
    func load(_ profileId: String) -> PlexCredentials?
    func save(_ credentials: PlexCredentials, for profileId: String) -> OSStatus
    func delete(_ profileId: String)
}

struct KeychainPlexCredentials: PlexCredentialStore {
    static let service = "com.gpo.yoin.plex"

    private static func query(_ profileId: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword,
         kSecAttrService as String: service,
         kSecAttrAccount as String: profileId]
    }

    func load(_ profileId: String) -> PlexCredentials? {
        Self.read(profileId).flatMap { try? JSONDecoder().decode(PlexCredentials.self, from: $0) }
    }

    func save(_ credentials: PlexCredentials, for profileId: String) -> OSStatus {
        guard let data = try? JSONEncoder().encode(credentials) else { return errSecParam }
        return KeychainItem.upsert(query: Self.query(profileId), data: data)
    }

    func delete(_ profileId: String) { SecItemDelete(Self.query(profileId) as CFDictionary) }

    fileprivate static func read(_ account: String) -> Data? {
        var q = query(account)
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var out: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess else { return nil }
        return out as? Data
    }

    /// This install, as plex.tv lists it under Authorized Devices: made once and kept out of backups, since a second
    /// device that restored it would share this one's sign-in.
    static let clientIdentifier: String = {
        let account = "client-id"
        if let data = read(account), let id = String(data: data, encoding: .utf8), !id.isEmpty { return id }
        let made = UUID().uuidString.lowercased()
        _ = KeychainItem.upsert(query: query(account), data: Data(made.utf8))
        return made
    }()
}

extension PlexIdentity {
    /// The device's model, never the name its owner gave it.
    @MainActor
    static var yoin: PlexIdentity {
        let device = UIDevice.current
        return PlexIdentity(clientIdentifier: KeychainPlexCredentials.clientIdentifier,
                            version: Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0",
                            platform: device.userInterfaceIdiom == .pad ? "iPadOS" : "iOS",
                            platformVersion: device.systemVersion, device: device.model, deviceName: device.model)
    }
}
