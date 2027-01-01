import Foundation
import Observation
import SwiftUI
import YoinShared

/// An account the ledger has memories from: what an entry's "From …" line and the account chips show.
struct LedgerProfile: Hashable, Sendable, Identifiable {
    var id: String
    var account: LedgerAccount
    var name: String
    var service: Profile.Service
    var isActive: Bool
}

/// Everything Home's Memories grid and the All Memories page show (Android MemoryLedgerState).
struct LedgerState: Sendable {
    /// Newest first, as the accounts read together: a transfer's original is left out, its copy stands for both.
    var entries: [LedgerEntry]
    /// Every account's own, the originals ([originals]) too: what an account looked at alone has.
    var all: [LedgerEntry]
    var originals: Set<String>
    var stats: LedgerStats
    var grid: MemoryGrid
    /// Album key → its cover (palette and server image).
    var covers: [String: CoverPalette]
    /// The accounts with any memory, the one in use first.
    var profiles: [LedgerProfile]
    var activeAccount: LedgerAccount?
    var today: Date

    var isEmpty: Bool { entries.isEmpty }

    init(entries: [LedgerEntry], all: [LedgerEntry]? = nil, originals: Set<String> = [], stats: LedgerStats, grid: MemoryGrid,
         covers: [String: CoverPalette], profiles: [LedgerProfile], activeAccount: LedgerAccount?, today: Date) {
        self.entries = entries
        self.all = all ?? entries
        self.originals = originals
        self.stats = stats
        self.grid = grid
        self.covers = covers
        self.profiles = profiles
        self.activeAccount = activeAccount
        self.today = today
    }

    func profile(_ account: LedgerAccount) -> LedgerProfile? { profiles.first { $0.account == account } }
    /// A mark from an account other than the one in use (shown "From …"; its album opens after a switch).
    func isOther(_ account: LedgerAccount) -> Bool { activeAccount != nil && account != activeAccount }
}

/// Gathers the ledger from the local stores, every account's (Android MemoryLedgerViewModel). Reloaded when
/// Home or All Memories appears and after a write; reads only.
@MainActor
@Observable
final class MemoryLedgerSource {
    static let shared = MemoryLedgerSource()

    private(set) var state: LedgerState?
    /// Bumps on every read (回响 reads its day again from it).
    private(set) var revision = 0

    /// The ledger account a profile's rows are kept under.
    static func account(of p: Profile) -> LedgerAccount? {
        switch p.service {
        case .subsonic: p.subsonicScope.map { LedgerAccount(provider: AccountScope.subsonicProvider, scope: $0) }
        case .spotify: p.spotifyUserId.map { LedgerAccount(provider: AccountScope.spotifyProvider, scope: AccountScope.spotifyScope(userId: $0)) }
        case .plex: p.plexScope.map { LedgerAccount(provider: PlexSource.provider, scope: $0) }
        case .appleMusic: LedgerAccount(provider: AppleMusicMapping.provider, scope: nil)
        }
    }

    /// The history scope a ledger account's plays are kept under (`LibraryStore.historyScope`).
    nonisolated static func historyScope(_ a: LedgerAccount) -> String { a.scope ?? a.provider }

    func reload(model: AppModel = .shared, now: Date = Date(), calendar: Calendar = .current) {
        let profiles = model.profiles.profiles
        let active = model.profiles.active
        var accounts: [LedgerAccount: Profile] = [:]
        for p in profiles { if let a = Self.account(of: p) { accounts[a] = p } }
        let rows = Self.rows(notes: NotesStore.shared, ratings: LocalRatings.shared, albums: AlbumMemoryStore.shared)
        var lookup = Self.lookup(history: HistoryStore.shared, active: active.flatMap(Self.account(of:)),
                                 details: model.store.albumDetails)
        // Songs asked of their own server (a scored song never played here): their album and name.
        let known = LedgerTrackResolver.shared.known
        lookup.track = { account, id in known[LedgerTrackResolver.Wanted.key(account, id)] }
        // Signed out entirely: nothing counts (a removed account's rows aren't anyone's memories now).
        let all = MemoryLedger.build(rows, accounts: Set(accounts.keys), lookup: lookup)
        let originals = self.originals(all, albumNotes: AlbumNotesStore.shared.everyAccount, album: lookup.album)
        let entries = originals.isEmpty ? all : all.filter { !originals.contains($0.id) }
        var covers: [String: CoverPalette] = [:]
        var mappings: [String: SubsonicMapping] = [:]
        for album in Set(all.compactMap(\.album)) {
            covers[album.key] = cover(album, profile: accounts[album.account], mappings: &mappings, model: model)
        }
        let withMemories = Set(all.map(\.account))
        let activeAccount = active.flatMap(Self.account(of:))
        let ledgerProfiles = accounts.compactMap { a, p -> LedgerProfile? in
            guard withMemories.contains(a) else { return nil }
            return LedgerProfile(id: p.id, account: a, name: p.title, service: p.service, isActive: a == activeAccount)
        }.sorted { $0.isActive != $1.isActive ? $0.isActive : $0.name < $1.name }
        // Album links: a linked group counts as one album in the stats (every account's links).
        let linked = MemoryLedger.linkedKeys(AlbumLinkStore.shared.everyAccount)
        state = LedgerState(entries: entries, all: all, originals: originals, stats: MemoryLedger.stats(entries) { linked[$0.key] ?? $0.key },
                            grid: MemoryGrid.build(entries, today: now, calendar: calendar),
                            covers: covers, profiles: ledgerProfiles, activeAccount: activeAccount, today: now)
        revision &+= 1
    }

    /// What a transfer made among them (`TransferCopies`), worked out again only when they changed.
    @ObservationIgnored private var copies: (key: Int, originals: Set<String>)?

    private func originals(_ entries: [LedgerEntry], albumNotes: [AlbumNote],
                           album: (LedgerAccount, String) -> LedgerAlbum?) -> Set<String> {
        var hasher = Hasher()
        hasher.combine(entries)
        hasher.combine(albumNotes)
        let key = hasher.finalize()
        if let copies, copies.key == key { return copies.originals }
        let found = TransferCopies(entries: entries, albumNotes: albumNotes, album: album).originals
        copies = (key, found)
        return found
    }

    /// Songs nothing on the device names the album of, asked of their own server (Subsonic, Plex) or, for the
    /// streaming account in use, of that service (Android #202 LedgerTrackResolver): passes go on while they
    /// bring answers (each answered song leaves the pending ones, so this ends), and what a pass named shows
    /// at once. Home runs it when its feed loads (its Memories grid reads the same ledger), the page when it opens.
    func resolveSongs(model: AppModel = .shared) async {
        let resolver = LedgerTrackResolver.shared
        while let state, !Task.isCancelled {
            let wanted = LedgerTrackResolver.pending(state.all, asked: resolver.asked, service: Self.serviceAccount(model))
            guard !wanted.isEmpty else { return }
            let pass = await resolver.resolve(wanted) { [weak self] want in
                if want.account.provider == AccountScope.subsonicProvider {
                    guard let self, let client = self.client(for: want.account, model: model) else {
                        throw CancellationError()
                    }
                    return try await Self.song(want.songId, client: client)
                }
                if want.account.provider == PlexSource.provider {
                    guard let p = model.profiles.profiles.first(where: { Self.account(of: $0) == want.account }),
                          !model.profiles.needsSignIn(p), let plex = model.profiles.plexSource(p.id) else {
                        throw CancellationError()
                    }
                    return try await plex.track(want.songId).map(Self.ledgerTrack)
                }
                // Only the account in use, through its own source: another account's would answer for the wrong one.
                guard want.account == Self.serviceAccount(model), let spotify = model.store.spotify else {
                    throw CancellationError()
                }
                return try await spotify.track(want.songId).map(Self.ledgerTrack)
            }
            if Task.isCancelled { return }
            if pass.found { reload(model: model) }
            if pass.answered == 0 { return }
        }
    }

    /// The streaming account in use whose songs the ledger may ask about: Spotify, once the library reads from
    /// it (Apple Music's songs keep what the device knows).
    static func serviceAccount(_ model: AppModel) -> LedgerAccount? {
        guard let p = model.profiles.active, p.service == .spotify, let a = account(of: p),
              model.store.isReal, model.store.spotify != nil, model.store.historyScope == a.scope else { return nil }
        return a
    }

    /// A Spotify song as the ledger names it: its album (none for a song Spotify files under no album).
    nonisolated static func ledgerTrack(_ e: PlaylistEntry) -> LedgerTrack {
        let albumId = e.album.id.rawId
        return LedgerTrack(title: e.track.title, albumId: albumId.isEmpty || albumId.hasPrefix("song:") ? nil : albumId,
                           albumName: e.album.title.isEmpty ? nil : e.album.title, artist: e.track.artist ?? e.album.artist,
                           coverKey: e.album.coverURL?.absoluteString)
    }

    /// A server's song as the ledger names it.
    nonisolated static func ledgerTrack(_ s: SongInfo) -> LedgerTrack {
        LedgerTrack(title: s.title, albumId: s.albumId, albumName: s.album, artist: s.artist, coverKey: s.coverArtId)
    }

    /// A Subsonic account's own server, kept for the process (any account, not only the one in use), with the
    /// sign-in it was made from: an edited sign-in (a new password) gets a new client and the old one closes.
    @ObservationIgnored private var clients: [String: (signIn: ServerSession.Account, client: SubsonicClient)] = [:]

    private func client(for account: LedgerAccount, model: AppModel) -> SubsonicClient? {
        guard account.provider == AccountScope.subsonicProvider,
              let p = model.profiles.profiles.first(where: { Self.account(of: $0) == account }),
              let signIn = model.profiles.signIn(p.id) else { return nil }
        if let kept = clients[p.id] {
            if kept.signIn == signIn { return kept.client }
            kept.client.close()
        }
        let c = SubsonicClient(baseUrl: signIn.baseUrl, username: signIn.username, password: signIn.password)
        clients[p.id] = (signIn, c)
        return c
    }

    /// One song from its server; nil when the server doesn't have it (error 70 is "gone", not a failed lookup).
    private static func song(_ id: String, client: SubsonicClient) async throws -> LedgerTrack? {
        do {
            return try await client.getSong(id: id).map(ledgerTrack)
        } catch {
            if let k = (error as NSError).userInfo["KotlinException"] as? SubsonicException, k.kind == .notFound {
                return nil
            }
            throw error
        }
    }

    nonisolated static func rows(notes: [SongNote], ratings: [LocalRatings.Row],
                                 albums: [AlbumMemoryStore.AlbumRecord], titles: [AlbumMemoryStore.TitleRecord]) -> LedgerRows {
        LedgerRows(
            notes: notes.map { .init(id: $0.id, account: .init(provider: $0.provider, scope: $0.scope), trackId: $0.trackId,
                                     content: $0.content, createdAt: $0.createdAt, title: $0.title, positionMs: $0.positionMs,
                                     updatedAt: $0.updatedAt) },
            trackRatings: ratings.map { .init(account: .init(provider: $0.provider, scope: $0.scope), songId: $0.songId,
                                              rating: $0.rating, updatedAt: $0.updatedAt ?? 0) },
            albums: albums.map { .init(account: .init(provider: $0.provider, scope: $0.scope), albumId: $0.albumId,
                                       rating: $0.rating, review: $0.review, reviewUpdatedAt: $0.reviewUpdatedAt,
                                       updatedAt: $0.updatedAt) },
            titles: titles.map { .init(account: .init(provider: $0.provider, scope: $0.scope), albumId: $0.albumId,
                                       title: $0.title, updatedAt: $0.updatedAt) })
    }

    static func rows(notes: NotesStore, ratings: LocalRatings, albums: AlbumMemoryStore) -> LedgerRows {
        rows(notes: notes.everyAccount, ratings: ratings.everyAccount, albums: albums.everyAlbum, titles: albums.everyTitle)
    }

    /// Albums and songs as plays, album visits and (for the account in use) loaded track lists know them.
    static func lookup(history: HistoryStore, active: LedgerAccount?, details: [String: Album]) -> LedgerLookup {
        lookup(plays: history.plays, activities: history.activities, active: active, details: details)
    }

    nonisolated static func lookup(plays: [PlayEvent], activities: [ActivityRecord], active: LedgerAccount?,
                                   details: [String: Album]) -> LedgerLookup {
        struct Key: Hashable { var scope: String; var provider: String; var id: String }
        var albums: [Key: LedgerAlbum] = [:]
        var songs: [Key: (String?, String?)] = [:]
        // Oldest first, so the newest snapshot of a name wins.
        for p in plays.sorted(by: { $0.startedAt < $1.startedAt }) {
            let k = Key(scope: p.scope, provider: p.provider, id: p.songId)
            songs[k] = (p.albumId ?? songs[k]?.0, p.title.nonBlank ?? songs[k]?.1)
            guard let albumId = p.albumId, let name = (p.album.nonBlank ?? albums[.init(scope: p.scope, provider: p.provider, id: albumId)]?.name) else { continue }
            albums[.init(scope: p.scope, provider: p.provider, id: albumId)] = LedgerAlbum(
                account: .init(provider: p.provider, scope: nil), albumId: albumId, name: name, artist: p.artist,
                coverKey: p.coverKey)
        }
        for a in activities.sorted(by: { $0.timestamp < $1.timestamp }) where a.entity == .album {
            guard let name = a.title.nonBlank else { continue }
            let k = Key(scope: a.scope, provider: a.provider, id: a.entityId)
            let known = albums[k]
            albums[k] = LedgerAlbum(account: .init(provider: a.provider, scope: nil), albumId: a.entityId, name: name,
                                    artist: a.subtitle, coverKey: a.coverKey ?? known?.coverKey)
        }
        let activeScope = active.map(historyScope)
        let activeDetails = details
        let albumIndex = albums
        let songIndex = songs
        @Sendable func coverKey(_ url: URL?, _ provider: String) -> String? {
            guard let url else { return nil }
            return OwnServer.has(provider) ? ServerCover.id(in: url) : url.absoluteString
        }
        return LedgerLookup(
            album: { account, id in
                if account == active, let d = activeDetails[id] {
                    return LedgerAlbum(account: account, albumId: id, name: d.title, artist: d.artist,
                                       coverKey: coverKey(d.palette.cover?.url, account.provider))
                }
                guard var a = albumIndex[.init(scope: historyScope(account), provider: account.provider, id: id)] else { return nil }
                a.account = account
                return a
            },
            song: { account, id in
                let scope = historyScope(account)
                if let s = songIndex[.init(scope: scope, provider: account.provider, id: id)] { return (s.0, s.1) }
                if scope == activeScope {
                    for (albumId, d) in activeDetails {
                        if let t = d.tracks.first(where: { $0.id.rawId == id }) { return (albumId, t.title) }
                    }
                }
                return nil
            })
    }

    /// The cover an album is drawn with: the account in use's own copy when loaded, else its snapshot's cover
    /// key read through that account's server (Subsonic, Plex) or as the artwork URL.
    private func cover(_ album: LedgerAlbum, profile: Profile?, mappings: inout [String: SubsonicMapping],
                       model: AppModel) -> CoverPalette {
        if album.account == model.profiles.active.flatMap(Self.account(of:)), let d = model.store.albumDetails[album.albumId] {
            return d.palette
        }
        if album.account.provider == AccountScope.subsonicProvider, let profile {
            if mappings[profile.id] == nil, let signIn = model.profiles.signIn(profile.id) {
                mappings[profile.id] = SubsonicMapping(client: SubsonicClient(baseUrl: signIn.baseUrl, username: signIn.username,
                                                                              password: signIn.password))
            }
            if let m = mappings[profile.id] { return m.palette(coverId: album.coverKey ?? album.albumId) }
        }
        if let plex = profile?.plexMapping { return plex.palette(coverId: album.coverKey) }
        return AppleMusicMapping.palette(album.coverKey.flatMap(URL.init(string:)), key: album.key)
    }
}
