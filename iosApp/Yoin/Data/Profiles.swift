import Foundation
import Observation
import SwiftUI
import YoinShared

/// One configured account (Android `data/local/Profile`): a Subsonic server +
/// user, this device's Apple Music, a Spotify account, or a Plex account on one server. Kept in UserDefaults without
/// its password; a Subsonic account's sign-in is its own Keychain item (`ProfileCredentialStore`), a Spotify
/// account's tokens (`SpotifyTokenStore`) and a Plex account's (`PlexCredentialStore`) too.
struct Profile: Codable, Equatable, Identifiable, Sendable {
    /// The services iOS can add.
    enum Service: String, Codable, Sendable, CaseIterable {
        case subsonic, plex, appleMusic, spotify

        var source: ActiveSource {
            switch self {
            case .subsonic: .subsonic
            case .appleMusic: .appleMusic
            case .spotify: .spotify
            case .plex: .plex
            }
        }

        var name: String {
            switch self {
            case .subsonic: "Subsonic"
            case .appleMusic: "Apple Music"
            case .spotify: "Spotify"
            case .plex: "Plex"
            }
        }
    }

    var id: String
    var service: Service
    /// Subsonic only: where and who (not secret; the scope local rows are kept under).
    var baseUrl: String?
    var username: String?
    /// Epoch ms; the avatar shapes go oldest first.
    var createdAt: Int64
    /// The scope its rows were first kept under, when an edit changed only how the address is written
    /// (case, scheme, a trailing slash: the same account fingerprint). Nil: "baseUrl|username".
    var scopeKey: String? = nil
    /// Spotify only: whose account it is (its rows' scope), and the name it shows.
    var spotifyUserId: String? = nil
    var spotifyName: String? = nil
    /// Epoch ms of its last sign-in: a new sign-in (after a revoke) rebuilds the account's source.
    var spotifySignedInAt: Int64? = nil
    /// Spotify only: the account's profile picture, shown in its avatar.
    var spotifyAvatar: String? = nil
    /// Plex only: who, on which server, with which music library (none of it secret).
    var plex: Plex? = nil

    struct Plex: Codable, Equatable, Sendable {
        var serverId: String
        var serverName: String
        var userId: String
        var userName: String?
        var libraryTitle: String
        /// Epoch ms of its last sign-in: a new one rebuilds the account's source.
        var signedInAt: Int64
    }

    /// The scope a Plex account's rows are kept under; nil for the others.
    var plexScope: String? { plex.map { PlexSource.scope(serverId: $0.serverId, userId: $0.userId) } }

    /// `AccountScope`'s key for this account's rows ("baseUrl|username" as first saved); nil for Apple Music.
    var subsonicScope: String? {
        guard service == .subsonic, let baseUrl, let username else { return nil }
        return scopeKey ?? "\(baseUrl)|\(username)"
    }

    /// The account's cloud identity (shared `AccountFingerprints`, as on Android): one server + user
    /// however its address is written. Nil when it can't be parsed.
    static func identity(baseUrl: String, username: String) -> String? {
        AccountFingerprints.shared.subsonic(serverUrl: baseUrl, username: username)
    }

    /// The card's name: the Subsonic username, or the service.
    var title: String {
        if service == .subsonic, let username, !username.isEmpty { return username }
        if service == .spotify, let spotifyName, !spotifyName.isEmpty { return spotifyName }
        if service == .plex, let name = plex?.userName, !name.isEmpty { return name }
        return service.name
    }

    /// The Subsonic server's host (and port, when it names one), or the Plex server's name, under the name.
    var host: String? {
        if service == .plex { return plex?.serverName }
        guard service == .subsonic, let baseUrl else { return nil }
        guard let url = URL(string: baseUrl), let host = url.host() else { return baseUrl }
        return url.port.map { "\(host):\($0)" } ?? host
    }
}

/// The account list on disk and each account's sign-in, without any UI or
/// network: what `ProfileManager` decides, written down. Also the one-time
/// migration from the single-server build (one Keychain item + the
/// `activeSource` setting).
@MainActor
final class ProfileStore {
    /// The account migrated from the single-server build. Also its cloud sync profile id
    /// (`SyncDomainBridge.subsonicProfileId`), so what it synced stays matched to it.
    nonisolated static let legacySubsonicId = "ios-subsonic"
    /// Apple Music has one account per device (`SyncDomainBridge.appleMusicProfileId`).
    nonisolated static let appleMusicId = "ios-applemusic"
    nonisolated static let profilesKey = "profiles.v1"
    nonisolated static let activeKey = "activeProfileId"
    /// Set while the legacy Keychain item is still unread (locked) after the list was written anyway.
    nonisolated static let legacyPendingKey = "profiles.legacyPending"
    /// Android ProfileManager.MAX_PROFILES.
    nonisolated static let maxProfiles = 5

    private(set) var profiles: [Profile] = []
    private(set) var activeId: String?
    /// Accounts in the saved list this build can't read (a service a later build added): not shown, and written back as
    /// they are, so going back to that build finds them again.
    private var unread: [SavedList.Entry] = []

    private let defaults: UserDefaults
    private let credentials: ProfileCredentialStore
    /// Sign-ins read or saved this run. An unsigned simulator build has no Keychain: a sign-in it
    /// couldn't store lasts the run, as before.
    private var signIns: [String: ServerSession.Account] = [:]
    private var spotifyTokens: [String: SpotifyTokens] = [:]
    private let plexStore: PlexCredentialStore
    private var plexSignIns: [String: PlexCredentials] = [:]
    /// The legacy Keychain item couldn't be read at the migration (locked): looked for again before every
    /// write and on later launches, until the Keychain answers found or missing (Codex #7).
    private var legacyPending = false

    init(defaults: UserDefaults = .standard, credentials: ProfileCredentialStore = KeychainCredentials(),
         plex: PlexCredentialStore = KeychainPlexCredentials(), appleMusicAuthorized: Bool, now: Int64 = ProfileStore.nowMs) {
        self.defaults = defaults
        self.credentials = credentials
        self.plexStore = plex
        if let data = defaults.data(forKey: Self.profilesKey),
           let saved = SavedList(data) {
            profiles = saved.profiles
            unread = saved.unread
            activeId = defaults.string(forKey: Self.activeKey).flatMap { id in
                if saved.profiles.contains(where: { $0.id == id }) { return id }
                // In use was one this build can't read: the first it can, as when an account is removed.
                return saved.unread.contains { $0.id == id } ? saved.profiles.first?.id : nil
            }
            legacyPending = defaults.bool(forKey: Self.legacyPendingKey)
            if legacyPending, lookForLegacy() { persist() }
        } else {
            migrate(appleMusicAuthorized: appleMusicAuthorized, now: now)
        }
        for p in profiles where p.service == .subsonic {
            if case .found(let a) = credentials.load(p.id) { signIns[p.id] = a }
        }
        adoptSpotifyClientId()
    }

    /// Builds that shipped a Client ID left it unsaved: an account signed in with it keeps it
    /// (its tokens carry it), so App Remote still has one after the built-in ID went away.
    private func adoptSpotifyClientId() {
        guard defaults === UserDefaults.standard,
              (defaults.string(forKey: SpotifyConfig.clientIdKey) ?? "").trimmingCharacters(in: .whitespaces).isEmpty
        else { return }
        for p in profiles where p.service == .spotify {
            if let id = spotify(p.id)?.clientId, !id.isEmpty { SpotifyConfig.setClientId(id); return }
        }
    }

    static var nowMs: Int64 { Int64((Date().timeIntervalSince1970 * 1000).rounded()) }

    var active: Profile? { activeId.flatMap(profile) }

    func profile(_ id: String) -> Profile? { profiles.first { $0.id == id } }

    /// The account's sign-in (Subsonic), nil when there is none to read (a restore without it, an
    /// unsigned build relaunched).
    func signIn(_ id: String) -> ServerSession.Account? { signIns[id] }

    var canAdd: Bool { profiles.count < Self.maxProfiles }

    // MARK: Migration (the single-server build → the account list)

    /// Once: the old Keychain item becomes the first Subsonic account (its Keychain item and scope as
    /// they were, so its history, notes, memories, downloads and Home layout stay with it); Apple Music
    /// becomes an account when it was in use or is authorized; the old `activeSource` picks the one in
    /// use (unset: the Subsonic server when there is one, as `SourceSelection` did).
    private func migrate(appleMusicAuthorized: Bool, now: Int64) {
        var list: [Profile] = []
        switch credentials.load(Self.legacySubsonicId) {
        case .found(let a):
            list.append(Self.legacyProfile(a, now: now))
        case .missing:
            break
        case .unavailable(let status):
            // No entitlement (unsigned simulator) means nothing could have been stored; anything else may
            // be a locked Keychain, so look again before writing.
            legacyPending = status != errSecMissingEntitlement
        }
        let saved = defaults.string(forKey: SourceSelection.key).flatMap(ActiveSource.init(rawValue:))
        if saved == .appleMusic || appleMusicAuthorized {
            list.append(Profile(id: Self.appleMusicId, service: .appleMusic, createdAt: now + 1))
        }
        profiles = list
        let hasSubsonic = list.contains { $0.id == Self.legacySubsonicId }
        switch saved {
        case .subsonic: activeId = hasSubsonic ? Self.legacySubsonicId : nil
        case .appleMusic: activeId = Self.appleMusicId
        // The single-server build had neither Spotify nor Plex.
        case .mock, .spotify, .plex: activeId = nil
        case nil: activeId = hasSubsonic ? Self.legacySubsonicId : nil
        }
        if !legacyPending { persist() }
    }

    private static func legacyProfile(_ a: ServerSession.Account, now: Int64) -> Profile {
        Profile(id: legacySubsonicId, service: .subsonic, baseUrl: a.baseUrl, username: a.username, createdAt: now)
    }

    // MARK: Changes

    enum SaveFailure: Error, Equatable {
        case full
        case keychain(OSStatus)
    }

    /// Saves a Subsonic sign-in: into [id]'s account when editing, else into the account already
    /// added for that server + user, else a new account. The Keychain first, so a failure keeps the list
    /// (and the old sign-in) as it was. An edit that keeps the account's identity (only the address's
    /// spelling changed) keeps its scope, so its rows stay with it (Codex #1).
    func saveSubsonic(_ account: ServerSession.Account, editing id: String? = nil,
                      now: Int64 = ProfileStore.nowMs) -> Result<Profile, SaveFailure> {
        let scope = AccountScope.subsonicScope(account)
        let identity = Profile.identity(baseUrl: account.baseUrl, username: account.username)
        let existing = id.flatMap(profile) ?? profiles.first { p in
            guard p.service == .subsonic else { return false }
            if p.subsonicScope == scope { return true }
            guard let identity, let url = p.baseUrl, let user = p.username else { return false }
            return Profile.identity(baseUrl: url, username: user) == identity
        }
        let sameIdentity = existing.map { e in
            guard e.service == .subsonic, let url = e.baseUrl, let user = e.username else { return false }
            return identity != nil && Profile.identity(baseUrl: url, username: user) == identity
        } ?? false
        let keptScope = sameIdentity ? existing?.subsonicScope.flatMap { $0 == scope ? nil : $0 } : nil
        if existing == nil, !canAdd { return .failure(.full) }
        let profileId = existing?.id ?? "subsonic-\(UUID().uuidString.lowercased())"
        let status = credentials.save(account, for: profileId)
        // An unsigned simulator build has no Keychain: the sign-in lasts this run only, as before.
        guard status == errSecSuccess || status == errSecMissingEntitlement else { return .failure(.keychain(status)) }
        signIns[profileId] = account
        let updated = Profile(id: profileId, service: .subsonic, baseUrl: account.baseUrl,
                              username: account.username, createdAt: existing?.createdAt ?? now, scopeKey: keptScope)
        if let i = profiles.firstIndex(where: { $0.id == profileId }) { profiles[i] = updated } else { profiles.append(updated) }
        persist()
        return .success(updated)
    }

    /// Saves a Spotify sign-in: into the account already added for that Spotify user, else a new
    /// one. The Keychain first, as for Subsonic.
    func saveSpotify(_ tokens: SpotifyTokens, now: Int64 = ProfileStore.nowMs) -> Result<Profile, SaveFailure> {
        let existing = profiles.first { $0.service == .spotify && $0.spotifyUserId == tokens.userId }
        if existing == nil, !canAdd { return .failure(.full) }
        let profileId = existing?.id ?? "spotify-\(tokens.userId)"
        let status = SpotifyTokenStore.save(tokens, for: profileId)
        guard status == errSecSuccess || status == errSecMissingEntitlement else { return .failure(.keychain(status)) }
        spotifyTokens[profileId] = tokens
        let updated = Profile(id: profileId, service: .spotify, createdAt: existing?.createdAt ?? now,
                              spotifyUserId: tokens.userId, spotifyName: tokens.displayName, spotifySignedInAt: now,
                              spotifyAvatar: tokens.avatarURL ?? existing?.spotifyAvatar)
        if let i = profiles.firstIndex(where: { $0.id == profileId }) { profiles[i] = updated } else { profiles.append(updated) }
        persist()
        return .success(updated)
    }

    /// Saves a Plex sign-in: into the account already added for that user on that server (with the library picked now),
    /// else a new one. The Keychain first, as for Subsonic.
    func savePlex(_ credentials: PlexCredentials, now: Int64 = ProfileStore.nowMs) -> Result<Profile, SaveFailure> {
        let scope = PlexSource.scope(serverId: credentials.server.id, userId: credentials.userId)
        let existing = profiles.first { $0.plexScope == scope }
        if existing == nil, !canAdd { return .failure(.full) }
        let profileId = existing?.id ?? "plex-\(UUID().uuidString.lowercased())"
        let status = plexStore.save(credentials, for: profileId)
        guard status == errSecSuccess || status == errSecMissingEntitlement else { return .failure(.keychain(status)) }
        plexSignIns[profileId] = credentials
        let updated = Profile(id: profileId, service: .plex, createdAt: existing?.createdAt ?? now, plex: .init(
            serverId: credentials.server.id, serverName: credentials.server.name, userId: credentials.userId,
            userName: credentials.userName, libraryTitle: credentials.libraryTitle, signedInAt: now))
        if let i = profiles.firstIndex(where: { $0.id == profileId }) { profiles[i] = updated } else { profiles.append(updated) }
        persist()
        return .success(updated)
    }

    /// A Plex account's sign-in; nil when there is none to read.
    func plex(_ id: String) -> PlexCredentials? {
        if let c = plexSignIns[id] { return c }
        guard profile(id)?.service == .plex else { return nil }
        let c = plexStore.load(id)
        plexSignIns[id] = c
        return c
    }

    /// The server's new token or addresses, or the sign-in's end, as `PlexSession` learned it.
    func updatePlex(_ credentials: PlexCredentials, for id: String) {
        guard let i = profiles.firstIndex(where: { $0.id == id }), profiles[i].service == .plex else { return }
        plexSignIns[id] = credentials
        // Kept or not (a locked Keychain), it works for as long as the app runs.
        _ = plexStore.save(credentials, for: id)
        guard profiles[i].plex?.serverName != credentials.server.name else { return }
        profiles[i].plex?.serverName = credentials.server.name
        persist()
    }

    /// A Spotify account's profile picture, read from `/me` after it was added.
    func setSpotifyAvatar(_ url: String?, for id: String) {
        guard let i = profiles.firstIndex(where: { $0.id == id }), profiles[i].spotifyAvatar != url else { return }
        profiles[i].spotifyAvatar = url
        persist()
    }

    /// The tokens a refresh wrote to the Keychain, here too (the in-memory copy a switch reuses).
    func updateSpotify(_ tokens: SpotifyTokens, for id: String) {
        guard profile(id) != nil else { return }
        spotifyTokens[id] = tokens
    }

    /// Reads [id]'s server sign-in from the Keychain again (one locked at launch may answer now, Codex #7);
    /// true when there is one to use.
    @discardableResult
    func reloadSignIn(_ id: String) -> Bool {
        if case .found(let a) = credentials.load(id) { signIns[id] = a }
        return signIns[id] != nil
    }

    /// A Spotify account's tokens (read once a run; an unsigned build keeps them for the run).
    func spotify(_ id: String) -> SpotifyTokens? {
        if let t = spotifyTokens[id] { return t }
        let t = SpotifyTokenStore.load(id)
        spotifyTokens[id] = t
        return t
    }

    /// The Apple Music account (one per device), added if it isn't yet.
    func addAppleMusic(now: Int64 = ProfileStore.nowMs) -> Profile? {
        if let p = profile(Self.appleMusicId) { return p }
        guard canAdd else { return nil }
        let p = Profile(id: Self.appleMusicId, service: .appleMusic, createdAt: now)
        profiles.append(p)
        persist()
        return p
    }

    func setActive(_ id: String?) {
        activeId = id.flatMap { profile($0) != nil ? $0 : nil }
        persist()
    }

    /// Removes [id] and its sign-in; its local rows (history, notes, ratings, memories) stay under its
    /// scope, as on Android. Removing the account in use makes the first one left the account in use
    /// (none left: no account). Returns whether the account in use changed.
    @discardableResult
    func remove(_ id: String) -> Bool {
        guard let p = profile(id) else { return false }
        profiles.removeAll { $0.id == id }
        signIns[id] = nil
        if p.service == .subsonic { credentials.delete(id) }
        if p.service == .spotify {
            SpotifyTokenStore.delete(id)
            spotifyTokens[id] = nil
        }
        if p.service == .plex {
            plexStore.delete(id)
            plexSignIns[id] = nil
        }
        let wasActive = activeId == id
        if wasActive { activeId = profiles.first?.id }
        persist()
        return wasActive
    }

    /// Reads the legacy item again; true once the Keychain answered (found: the account joins the list).
    /// Locked again: still pending.
    private func lookForLegacy() -> Bool {
        switch credentials.load(Self.legacySubsonicId) {
        case .found(let a):
            if profile(Self.legacySubsonicId) == nil {
                profiles.insert(Self.legacyProfile(a, now: Self.nowMs), at: 0)
            }
            signIns[Self.legacySubsonicId] = a
        case .missing:
            break
        case .unavailable(let status):
            guard status == errSecMissingEntitlement else { return false }
        }
        legacyPending = false
        return true
    }

    private func persist() {
        if legacyPending { _ = lookForLegacy() }
        if let data = SavedList(profiles: profiles, unread: unread).data { defaults.set(data, forKey: Self.profilesKey) }
        if let activeId { defaults.set(activeId, forKey: Self.activeKey) } else { defaults.removeObject(forKey: Self.activeKey) }
        if legacyPending { defaults.set(true, forKey: Self.legacyPendingKey) } else { defaults.removeObject(forKey: Self.legacyPendingKey) }
    }
}

/// The saved account list, read one account at a time: one this build doesn't know never costs the others.
private struct SavedList {
    /// An account as it was saved, and its id when it has one.
    struct Entry {
        var json: Any
        var id: String? { (json as? [String: Any])?["id"] as? String }
    }

    var profiles: [Profile]
    var unread: [Entry]

    init(profiles: [Profile], unread: [Entry]) {
        self.profiles = profiles
        self.unread = unread
    }

    /// Nil when [data] is no list at all.
    init?(_ data: Data) {
        guard let list = try? JSONSerialization.jsonObject(with: data) as? [Any] else { return nil }
        profiles = []
        unread = []
        for json in list {
            if json is [String: Any], let one = try? JSONSerialization.data(withJSONObject: json),
               let profile = try? JSONDecoder().decode(Profile.self, from: one) {
                profiles.append(profile)
            } else {
                unread.append(Entry(json: json))
            }
        }
    }

    /// The list to save: the accounts, then those not read (but for one added again since under the same id).
    var data: Data? {
        guard let known = try? JSONEncoder().encode(profiles) else { return nil }
        let kept = unread.filter { entry in !profiles.contains { $0.id == entry.id } }
        guard !kept.isEmpty, let list = try? JSONSerialization.jsonObject(with: known) as? [Any] else { return known }
        return try? JSONSerialization.data(withJSONObject: list + kept.map(\.json))
    }
}

/// Owns the account list and the account in use (Android
/// `data/profile/ProfileManager`). A switch asks the target server once and
/// commits as soon as it answers (Android #124: the warm-up never holds the
/// switch); the old account's playback and queue end with it, the Subsonic
/// client is swapped, and `LibraryStore` (which watches the client and the
/// source) starts from scratch, so Home and Library read the new account.
/// `AccountScope` follows the client (`ServerSession.account`), and with it
/// each account's downloads, notes and ratings.
@MainActor
@Observable
final class ProfileManager {
    @ObservationIgnored private let _$observationRegistrar = StoreFirst()
    private(set) var profiles: [Profile] = []
    private(set) var activeId: String?
    /// The account a switch is asking right now.
    private(set) var switchingTo: String?
    /// The last switch or connect that failed, for its card.
    private(set) var failure: Failure?

    struct Failure: Equatable {
        var profileId: String?
        var message: String
    }

    @ObservationIgnored let store: ProfileStore
    @ObservationIgnored private let session: ServerSession
    @ObservationIgnored private let sources: SourceSelection
    @ObservationIgnored private let appleAuthorized: () -> Bool
    /// The old account's playback, queue and callbacks end before its client goes (AppModel stops the engine).
    @ObservationIgnored var endPlayback: () -> Void = {}
    /// Asks a server once (tests answer without a network).
    @ObservationIgnored var probe: (ServerSession.Account) async throws -> ServerSession.Probe = { try await ServerSession.probe($0) }
    /// Subsonic ratings servers are still owed; a removed account's go with it.
    @ObservationIgnored var ratingOutbox: RatingOutbox = .shared
    /// The downloads on this device; a removed account's go with it.
    @ObservationIgnored var downloads: OfflineDownloads = .shared
    /// The Plex accounts' ways to their servers.
    @ObservationIgnored let plexSessions: PlexSessions
    /// Bumps on every switch, connect and removal: an answer for an older one never commits.
    @ObservationIgnored private var generation = 0
    /// A launch argument's source (`-activeSource mock` for screenshots) wins over the account in use.
    @ObservationIgnored private let forcedSource: ActiveSource?

    init(store: ProfileStore, session: ServerSession, sources: SourceSelection,
         appleAuthorized: @escaping () -> Bool, forcedSource: ActiveSource? = nil, plexSessions: PlexSessions? = nil) {
        self.store = store
        self.session = session
        self.sources = sources
        self.appleAuthorized = appleAuthorized
        self.forcedSource = forcedSource
        self.plexSessions = plexSessions ?? .shared
        listenToPlex()
        settle(store.active)
        refresh()
    }

    var active: Profile? { activeId.flatMap(profile) }

    func profile(_ id: String) -> Profile? { profiles.first { $0.id == id } }

    var canAdd: Bool { store.canAdd }

    /// The account can't be used until its owner signs in again (no readable sign-in).
    func needsSignIn(_ p: Profile) -> Bool {
        switch p.service {
        case .subsonic: store.signIn(p.id) == nil
        case .appleMusic: false
        // No tokens, signed in before a required scope, or revoked (Android ProfileState.NeedsReconnect).
        case .spotify: spotifyRevoked.contains(p.id) || (store.spotify(p.id).map(\.missingRequiredScopes) ?? true)
        case .plex: plexRevoked.contains(p.id) || store.plex(p.id)?.revoked != false
        }
    }

    func signIn(_ id: String) -> ServerSession.Account? { store.signIn(id) }

    /// Oldest first, each account its own avatar shape (Android assignAvatarShapes).
    var avatarShapes: [String: Int] {
        AccountIdentity.assignShapes(profiles.map { (id: $0.id, createdAt: $0.createdAt) })
    }

    func clearFailure() { failure = nil }

    /// Spotify accounts whose sign-in was revoked this run (invalid_grant): they ask to sign in again.
    private(set) var spotifyRevoked: Set<String> = []

    func markSpotifyRevoked(_ id: String) { spotifyRevoked.insert(id) }

    /// Plex accounts whose sign-in is over (plex.tv said so): they ask to sign in again.
    private(set) var plexRevoked: Set<String> = []

    /// What the Plex sessions learn on their own goes to the account list.
    private func listenToPlex() {
        plexSessions.credentialsOf = { [weak self] in self?.store.plex($0) }
        plexSessions.onRenewed = { [weak self] id, credentials in
            self?.store.updatePlex(credentials, for: id)
            self?.refresh()
        }
        plexSessions.onSignedOut = { [weak self] id in
            guard let self, var credentials = store.plex(id) else { return }
            credentials.revoked = true
            store.updatePlex(credentials, for: id)
            withAnimation(Yoin.effects) { _ = self.plexRevoked.insert(id) }
        }
    }

    /// Reconnect on the account card (Android ProfileManager.retryActiveSource): one more try at the account
    /// in use without a switch. A server account's sign-in is read from the Keychain again and, found, put
    /// back in use as at launch; Spotify's tokens are read again whenever they are asked for. True when the
    /// account needs nothing from its owner afterwards; false: its page is the way on.
    func retryActive() async -> Bool {
        guard let p = active, switchingTo == nil else { return false }
        if p.service == .subsonic, store.signIn(p.id) == nil, store.reloadSignIn(p.id) {
            settle(p)
        }
        return !needsSignIn(p)
    }

    // MARK: Switching

    /// Switches to [id] from somewhere other than its card: a switch that doesn't land (the server doesn't answer, its
    /// sign-in is gone, another switch is running) says so (Android's switchFailures snackbar). True once it is in use.
    @discardableResult
    func switchOrSay(_ id: String) async -> Bool {
        await switchTo(id)
        guard AccountCardLogic.switchFailed(picked: id, activeAfter: activeId) else { return true }
        PlaylistActions.shared.show(String(localized: "Couldn't switch account"))
        return false
    }

    /// Makes [id] the account in use. Subsonic: its server is asked once and the switch commits when
    /// it answers; a server that doesn't keeps the old account (its card says why).
    func switchTo(_ id: String) async {
        guard switchingTo == nil, id != activeId, let target = profile(id) else { return }
        generation += 1
        let gen = generation
        failure = nil
        switch target.service {
        case .subsonic:
            guard let account = store.signIn(id) else {
                failure = Failure(profileId: id, message: String(localized: "Sign in again"))
                return
            }
            withAnimation(Yoin.effects) { switchingTo = id }
            do {
                #if DEBUG
                // `-profileSwitchDelayMs 1500`: a slow server, for the switch-in-progress screenshot.
                let delay = UserDefaults.standard.integer(forKey: "profileSwitchDelayMs")
                if delay > 0 { try? await Task.sleep(for: .milliseconds(delay)) }
                #endif
                let answered = try await probe(account)
                guard gen == generation else {
                    answered.client.close()
                    if switchingTo == id { switchingTo = nil }
                    return
                }
                commit(target, probe: answered, account: account)
            } catch {
                guard gen == generation else {
                    if switchingTo == id { switchingTo = nil }
                    return
                }
                withAnimation(Yoin.effects) {
                    switchingTo = nil
                    failure = Failure(profileId: id, message: Self.short(error))
                }
            }
        case .appleMusic:
            guard appleAuthorized() else {
                failure = Failure(profileId: id, message: String(localized: "Apple Music access is off for Yoin"))
                return
            }
            commit(target, probe: nil, account: nil)
        case .spotify:
            guard !needsSignIn(target) else {
                failure = Failure(profileId: id, message: String(localized: "Sign in again"))
                return
            }
            commit(target, probe: nil, account: nil)
        case .plex:
            guard !needsSignIn(target), let session = plexSessions.of(id) else {
                failure = Failure(profileId: id, message: String(localized: "Sign in again"))
                return
            }
            withAnimation(Yoin.effects) { switchingTo = id }
            do {
                try await PlexSource(session: session).ping()
                guard gen == generation else {
                    if switchingTo == id { switchingTo = nil }
                    return
                }
                commit(target, probe: nil, account: nil)
            } catch {
                guard gen == generation else {
                    if switchingTo == id { switchingTo = nil }
                    return
                }
                withAnimation(Yoin.effects) {
                    switchingTo = nil
                    failure = Failure(profileId: id, message: Self.short(error))
                }
            }
        }
    }

    /// Spotify accounts added before their picture was kept: read once a launch from `/me` with a token
    /// still good (an expired one waits for the account's own refresh).
    func fillSpotifyAvatars() async {
        for p in profiles where p.service == .spotify && p.spotifyAvatar == nil {
            guard let t = store.spotify(p.id), !t.expiresSoon,
                  let me = try? await SpotifyAuth.fetchMe(t.accessToken), let url = me.avatar else { continue }
            store.setSpotifyAvatar(url, for: p.id)
            refresh()
        }
    }

    /// The switch itself, in one animated step.
    private func commit(_ target: Profile, probe: ServerSession.Probe?, account: ServerSession.Account?) {
        withAnimation(Yoin.spatial) {
            if target.id != activeId || session.scope != target.subsonicScope {
                endPlayback()
            }
            if let probe, let account {
                session.install(probe, account: account, scope: target.subsonicScope)
            } else {
                session.signOut()
            }
            use(target.service.source)
            store.setActive(target.id)
            switchingTo = nil
            failure = nil
            refresh()
        }
    }

    // MARK: Adding and editing

    /// Connects a Subsonic account: the server is asked first, and only one that answers is saved
    /// (Android ServiceSetup). [editing] saves into that account; otherwise it is a new account, or the
    /// one already added for the same server + user. It becomes the account in use when [activate],
    /// when it already was, or when there is none. Returns the error to show, nil when it is saved.
    func connectSubsonic(baseUrl: String, username: String, password: String, editing: String? = nil,
                         activate: Bool) async -> String? {
        let account = ServerSession.Account(baseUrl: ServerSession.normalized(baseUrl), username: username,
                                            password: password)
        generation += 1
        let gen = generation
        failure = nil
        let answered: ServerSession.Probe
        do {
            answered = try await probe(account)
        } catch {
            return gen == generation ? Self.short(error) : String(localized: "Cancelled")
        }
        guard gen == generation else {
            answered.client.close()
            return String(localized: "Cancelled")
        }
        switch store.saveSubsonic(account, editing: editing) {
        case .failure(.full):
            answered.client.close()
            return String(localized: "Up to \(ProfileStore.maxProfiles) accounts")
        case .failure(.keychain(let status)):
            answered.client.close()
            return String(localized: "Couldn't save the sign-in (Keychain error \(status))")
        case .success(let saved):
            if activate || saved.id == activeId || activeId == nil {
                commit(saved, probe: answered, account: account)
            } else {
                answered.client.close()
                withAnimation(Yoin.spatial) { refresh() }
            }
            return nil
        }
    }

    /// Asks the server once with the entered sign-in and says how it went, saving and switching
    /// nothing (Android ServiceSetup Test). Returns nil when the server answered, else the error to show.
    func testSubsonic(baseUrl: String, username: String, password: String) async -> String? {
        let account = ServerSession.Account(baseUrl: ServerSession.normalized(baseUrl), username: username,
                                            password: password)
        do {
            try await probe(account).client.close()
            // The server in use answers after all: its "can't connect" goes too.
            if account == session.account { session.recheck() }
            return nil
        } catch {
            return Self.short(error)
        }
    }

    /// Signs in to Spotify (its consent page) and saves the account; it becomes the account in use
    /// with [activate] or when there is none. Returns the error to show, nil when it is saved (or
    /// the sign-in was cancelled: nothing to say).
    func connectSpotify(activate: Bool) async -> String? {
        generation += 1
        let gen = generation
        failure = nil
        let tokens: SpotifyTokens
        do {
            tokens = try await SpotifyAuth.signIn()
        } catch SpotifyAuthError.cancelled {
            return nil
        } catch {
            return error.localizedDescription
        }
        guard gen == generation else { return String(localized: "Cancelled") }
        switch store.saveSpotify(tokens) {
        case .failure(.full):
            return String(localized: "Up to \(ProfileStore.maxProfiles) accounts")
        case .failure(.keychain(let status)):
            return String(localized: "Couldn't save the sign-in (Keychain error \(status))")
        case .success(let saved):
            spotifyRevoked.remove(saved.id)
            // A new sign-in may be another subscription: what Spotify refused before no longer counts.
            SpotifyIssues.shared.forget(saved.id)
            if activate || saved.id == activeId || activeId == nil {
                commit(saved, probe: nil, account: nil)
            } else {
                withAnimation(Yoin.spatial) { refresh() }
            }
            return nil
        }
    }

    /// Saves a finished Plex sign-in (`PlexSignIn`); it becomes the account in use with [activate], when it already was,
    /// or when there is none. Returns the error to show, nil when it is saved.
    func connectPlex(_ credentials: PlexCredentials, activate: Bool) -> String? {
        generation += 1
        failure = nil
        switch store.savePlex(credentials) {
        case .failure(.full):
            return String(localized: "Up to \(ProfileStore.maxProfiles) accounts")
        case .failure(.keychain(let status)):
            return String(localized: "Couldn't save the sign-in (Keychain error \(status))")
        case .success(let saved):
            plexRevoked.remove(saved.id)
            _ = plexSessions.open(saved.id, credentials)
            if activate || saved.id == activeId || activeId == nil {
                commit(saved, probe: nil, account: nil)
            } else {
                withAnimation(Yoin.spatial) { refresh() }
            }
            return nil
        }
    }

    /// Adds this device's Apple Music (authorized already) and, with [activate] or no account in use,
    /// uses it. False when the list is full.
    @discardableResult
    func addAppleMusic(activate: Bool) -> Bool {
        guard let p = store.addAppleMusic() else { return false }
        if (activate || activeId == nil), p.id != activeId, appleAuthorized() {
            commit(p, probe: nil, account: nil)
        } else {
            withAnimation(Yoin.spatial) { refresh() }
        }
        return true
    }

    /// Whether removing the account deletes songs it downloaded: it has some, and no other saved account is the
    /// same server and user.
    func removalDeletesDownloads(_ id: String) -> Bool {
        guard let scope = store.profile(id)?.subsonicScope, downloads.holds(scope: scope) else { return false }
        return !store.profiles.contains { $0.id != id && $0.subsonicScope == scope }
    }

    /// What Settings says before removing [p]: its downloads go too, when it has some.
    func removalMessage(_ p: Profile?) -> String {
        let title = p?.title ?? ""
        if let p, removalDeletesDownloads(p.id) {
            return String(localized: "“\(title)” and the songs it downloaded will be removed from Yoin. Your ratings, notes and history stay.")
        }
        return String(localized: "“\(title)” will be removed from Yoin. Your ratings, notes and history stay.")
    }

    /// Removes the account (Settings asks first). Removing the one in use ends its playback and uses
    /// the first account left, without waiting for its server (as a launch does); none left, the mock.
    func remove(_ id: String) {
        generation += 1
        // The ratings its server is still owed go with it (I10), unless another saved account is the same
        // server and user.
        if let scope = store.profile(id)?.subsonicScope,
           !store.profiles.contains(where: { $0.id != id && $0.subsonicScope == scope }) {
            ratingOutbox.forget(scope: scope)
            downloads.forget(scope: scope)
        }
        if let scope = store.profile(id)?.plexScope { ratingOutbox.forget(scope: scope) }
        withAnimation(Yoin.spatial) {
            if switchingTo == id { switchingTo = nil }
            if failure?.profileId == id { failure = nil }
            SpotifyIssues.shared.forget(id)
            plexSessions.close(id)
            plexRevoked.remove(id)
            AppleMusicNameRegionStore.shared.remove(id)
            if store.remove(id) {
                endPlayback()
                settle(store.active)
            }
            refresh()
        }
    }

    #if DEBUG
    /// `-subsonicSignOut YES`: every Subsonic account goes (the single-server build's sign-out).
    func removeAllSubsonic() {
        for p in profiles where p.service == .subsonic { remove(p.id) }
    }

    /// `-spotifyFake <url>`: the stand-in Spotify account (SpotifyFake) is saved and put in use.
    func useFakeSpotify() {
        guard SpotifyFake.isOn, case .success(let saved) = store.saveSpotify(SpotifyFake.tokens) else { return }
        spotifyRevoked.remove(saved.id)
        commit(saved, probe: nil, account: nil)
    }

    /// `-plexFake YES`: an account on the made-up Plex server (PlexFake) is saved and put in use. With
    /// `-plexFakeSignIn YES` it is left to be signed in to.
    func useFakePlex() {
        guard let fake = PlexFake.launched, !UserDefaults.standard.bool(forKey: "plexFakeSignIn") else { return }
        _ = connectPlex(fake.credentials(), activate: true)
    }
    #endif

    // MARK: Cloud sync

    /// Every account cloud sync can bind (Data/Sync/SyncDomainBridge).
    var syncAccounts: SyncDomainBridge.Accounts {
        let subsonic = profiles.compactMap { p -> SyncDomainBridge.Accounts.Subsonic? in
            guard p.service == .subsonic, let url = p.baseUrl, let user = p.username else { return nil }
            return .init(profileId: p.id, url: url, username: user, scope: p.subsonicScope ?? "\(url)|\(user)")
        }
        let apple = profiles.contains { $0.service == .appleMusic } && appleAuthorized()
        // Spotify accounts sync as their Spotify user (Codex N08); rows already carry "spotify|<user id>".
        let spotify = profiles.compactMap { p -> SyncDomainBridge.Accounts.Spotify? in
            guard p.service == .spotify else { return nil }
            let tokens = store.spotify(p.id)
            guard let user = p.spotifyUserId ?? tokens?.userId, !user.isEmpty else { return nil }
            return .init(profileId: p.id, userId: user, displayName: p.title, createdAt: p.createdAt,
                         credentialsReadable: tokens != nil)
        }
        let plex = profiles.compactMap { p in
            p.plex.map {
                SyncDomainBridge.Accounts.Plex(profileId: p.id, serverId: $0.serverId, userId: $0.userId, displayName: p.title,
                                               createdAt: p.createdAt, credentialsReadable: store.plex(p.id) != nil)
            }
        }
        return SyncDomainBridge.Accounts(subsonic: subsonic, appleMusic: apple, storefront: nil, spotify: spotify, plex: plex)
    }

    // MARK: Pieces

    /// The account in use, at rest (launch, or after a removal): its client at once, no waiting.
    private func settle(_ p: Profile?) {
        switch p?.service {
        case .subsonic:
            if let p, let account = store.signIn(p.id) { session.restore(account, scope: p.subsonicScope) } else { session.signOut() }
            use(.subsonic)
        case .appleMusic:
            session.signOut()
            use(.appleMusic)
        case .spotify:
            session.signOut()
            use(.spotify)
        case .plex:
            session.signOut()
            use(.plex)
        case nil:
            session.signOut()
            use(.mock)
        }
    }

    private func use(_ source: ActiveSource) {
        sources.use(forcedSource ?? source)
    }

    private func refresh() {
        if profiles != store.profiles { profiles = store.profiles }
        if activeId != store.activeId { activeId = store.activeId }
    }

    /// A transport error arrives as the whole NSError dump: one line is enough on a card.
    static func short(_ error: Error) -> String {
        if let plex = PlexError(error) { return plex.localizedDescription }
        let message = ServerSession.message(for: error)
        return message.contains("Domain=") || message.count > 90 ? String(localized: "Couldn't reach the server") : message
    }
}
