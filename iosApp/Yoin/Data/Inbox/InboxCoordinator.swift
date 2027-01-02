import Foundation
import Observation
import YoinShared

/// One of the listener's accounts as the Inbox reaches it.
struct InboxAccount: Hashable, Sendable, Identifiable {
    var id: String
    var provider: String
    var name: String
}

/// One account's search for one entry, while it runs.
struct InboxSearchKey: Hashable, Sendable {
    var entryId: String
    var profileId: String
}

/// What a search in one account found: the match, and a public cover the entry can borrow if it has none.
struct InboxFound: Hashable, Sendable {
    var match: InboxMatch
    var artworkUrl: String? = nil
}

/// How 加入资料库 lands in one service (Android inboxLibraryRoute, owner 2026-12-04: a song is favorited, an album
/// saved): a song is favorited (Spotify's Liked Songs, Subsonic's star) or, on Apple Music, added to the library;
/// an album is saved whole (Spotify, Apple Music) or starred (Subsonic).
enum InboxLibraryRoute: Equatable, Sendable {
    case favorite, addToLibrary, saveAlbum, unsupported

    static func of(_ kind: InboxKind, provider: String) -> InboxLibraryRoute {
        switch (kind, provider) {
        case (.song, SpotifyMapping.provider), (.song, MediaRef.companion.PROVIDER_SUBSONIC): .favorite
        case (.song, AppleMusicMapping.provider): .addToLibrary
        case (.album, SpotifyMapping.provider), (.album, AppleMusicMapping.provider): .saveAlbum
        case (.album, MediaRef.companion.PROVIDER_SUBSONIC): .favorite
        default: .unsupported
        }
    }
}

struct InboxWriteError: LocalizedError {
    var message: String
    var errorDescription: String? { message }
}

/// The Inbox's app-wide work (Android InboxCoordinator): adding (then finding the new entry in every account, in
/// the background, so the row's per-account lines fill in on their own), searching an account again on a tap,
/// searching accounts an entry has no answer from yet (one added since), and 加入资料库.
///
/// Lives for the app: a search or a library write started from a row outlives the page that started it.
@MainActor
@Observable
final class InboxCoordinator {
    @ObservationIgnored private let _$observationRegistrar = StoreFirst()
    static let shared: InboxCoordinator = {
        let c = InboxCoordinator(store: .shared)
        InboxDemo.install(c)
        return c
    }()

    let store: InboxStore
    /// The (entry, account) searches running now: those lines read 正在搜索….
    private(set) var searching: Set<InboxSearchKey> = []
    /// Entries whose library write is under way (already out of the list).
    private(set) var adding: Set<String> = []

    /// Every configured account, the one in use first.
    @ObservationIgnored var accounts: @MainActor () -> [InboxAccount] = { InboxCoordinator.appAccounts() }
    @ObservationIgnored var activeId: @MainActor () -> String? = { AppModel.shared.profiles.activeId }
    /// Finds [entry] in one account; throws when the service can't be reached, nil when there is no catalog.
    @ObservationIgnored var find: @MainActor (InboxEntry, InboxAccount) async throws -> InboxFound? = { entry, account in
        try await InboxCoordinator.appFind(entry, account)
    }
    /// Puts a found entry into one account's library.
    @ObservationIgnored var write: @MainActor (_ profileId: String, _ kind: InboxKind, _ provider: String,
                                               _ mediaId: String) async throws -> Void = { profileId, kind, provider, id in
        try await InboxCoordinator.appWrite(profileId: profileId, kind: kind, provider: provider, mediaId: id)
    }

    init(store: InboxStore) {
        self.store = store
    }

    // MARK: Adds

    @discardableResult
    func add(_ draft: InboxDraft) -> InboxAddResult {
        let result = store.add(draft)
        matchMissing(result.entryId)
        return result
    }

    func undo(_ result: InboxAddResult) { store.undo(result) }

    /// A playlist's songs came in: they are looked for in every account (`InboxPlaylistMatcher`).
    @ObservationIgnored var onPlaylistKept: @MainActor (String) -> Void = { InboxPlaylistMatcher.shared.enqueue($0) }

    /// A song list split from text (Inbox phase 1, #yoin:#120): its ticked songs kept as one playlist entry named
    /// [name] on top, then matched in each account in the background like a shared NetEase / QQ Music playlist.
    @discardableResult
    func keepTextPlaylist(name: String, artistLine: String, tracks: [InboxPlaylistTrack]) -> InboxAddResult? {
        guard !tracks.isEmpty else { return nil }
        let result = store.keepTextPlaylist(name: name, artistLine: artistLine, tracks: tracks)
        onPlaylistKept(result.entryId)
        return result
    }

    /// Searches every account [entryId] has no answer from yet (a song or an album that has been read; a playlist,
    /// an artist or a link not read yet is never matched).
    func matchMissing(_ entryId: String) {
        guard let entry = store.entry(entryId), entry.kind.matchable, !entry.pending else { return }
        let known = store.matches(entryId)
        for account in accounts() where known[account.id] == nil { search(entryId, account.id) }
    }

    /// Searches the accounts each listed entry has no answer from yet and isn't already being searched in.
    func matchMissing() {
        let all = accounts()
        for item in store.items where item.entry.kind.matchable && !item.entry.pending {
            for account in all where item.matches[account.id] == nil { search(item.entry.id, account.id) }
        }
    }

    /// Searches [profileId] for [entryId] again (a tap on its 未找到 line).
    func research(_ entryId: String, profileId: String) { search(entryId, profileId, force: true) }

    @discardableResult
    func search(_ entryId: String, _ profileId: String, force: Bool = false) -> Task<Void, Never>? {
        let key = InboxSearchKey(entryId: entryId, profileId: profileId)
        guard !searching.contains(key) else { return nil }
        searching.insert(key)
        return Task { [weak self] in
            guard let self else { return }
            var renamed = false
            defer {
                self.searching.remove(key)
                // Renamed while this search ran: its answer was for the old name, so look again under the new one.
                if renamed { self.search(entryId, profileId) }
            }
            guard let entry = store.entry(entryId) else { return }
            if !force, store.matches(entryId)[profileId] != nil { return }
            guard let account = accounts().first(where: { $0.id == profileId }) else { return }
            // Unreachable for now: say not found, so a tap searches again.
            let found = (try? await find(entry, account)) ?? nil
            if let now = store.entry(entryId), now.title != entry.title || now.artist != entry.artist {
                renamed = true
                return
            }
            // An answer that landed meanwhile (a known match, a tap's search) stands.
            if !force, store.matches(entryId)[profileId] != nil { return }
            store.saveMatch(entryId, profileId: profileId,
                            found?.match ?? InboxMatch(provider: account.provider, state: .notFound))
            if let url = found?.artworkUrl { store.fillArtwork(entryId, url) }
        }
    }

    // MARK: 加入资料库

    /// 加入资料库 in [profileId] (the account in use when nil). In the account in use the entry leaves the list at
    /// once and comes back if the write fails; in another account it stays, that account's line reading 已在资料库.
    func addToLibrary(_ entryId: String, profileId: String? = nil) async -> Result<Void, Error> {
        guard let target = profileId ?? activeId() else {
            return .failure(InboxWriteError(message: "No music account selected"))
        }
        guard let entry = store.entry(entryId) else { return .failure(InboxWriteError(message: "Not in the Inbox")) }
        guard let match = store.matches(entryId)[target], let found = match.found else {
            return .failure(InboxWriteError(message: "Not found in this account"))
        }
        let leaves = target == activeId()
        if leaves { store.markInLibrary(entryId) }
        return await commit(entry, mediaId: found.mediaId, match: match, into: target, leaves: leaves)
    }

    /// The write of an entry that left the list a while ago ([InboxLeavings] held it until its Undo had had its time):
    /// into [target], the account it was let go of in, whichever is in use by now. It comes back if that fails.
    func writeHeld(_ entryId: String, into target: String) async -> Result<Void, Error> {
        guard let entry = store.entry(entryId), let match = store.matches(entryId)[target], let found = match.found else {
            store.restoreHeld(entryId)
            return .failure(InboxWriteError(message: "Not found in this account"))
        }
        return await commit(entry, mediaId: found.mediaId, match: match, into: target, leaves: true)
    }

    private func commit(_ entry: InboxEntry, mediaId: String, match: InboxMatch, into target: String,
                        leaves: Bool) async -> Result<Void, Error> {
        let entryId = entry.id
        if leaves { adding.insert(entryId) }
        do {
            try await write(target, entry.kind, match.provider, mediaId)
            adding.remove(entryId)
            store.saveMatch(entryId, profileId: target, match.inLibrary())
            return .success(())
        } catch {
            adding.remove(entryId)
            if leaves { store.restoreHeld(entryId) }
            return .failure(error)
        }
    }

    // MARK: Archive

    func archive(_ entryId: String) -> InboxArchiveResult? { store.archive(entryId) }

    func undoArchive(_ result: InboxArchiveResult) {
        store.undoArchive(result)
        if !result.kept { matchMissing(result.entryId) }
    }

    func unarchive(_ entryId: String) {
        store.unarchive(entryId)
        matchMissing(entryId)
    }

    /// Forgets what removed accounts had matched.
    func pruneProfiles() { store.forgetProfiles(except: Set(accounts().map(\.id))) }
}

// MARK: - The app's accounts, catalogs and writes

extension InboxCoordinator {
    nonisolated static func provider(of service: Profile.Service) -> String {
        switch service {
        case .subsonic: MediaRef.companion.PROVIDER_SUBSONIC
        case .appleMusic: AppleMusicMapping.provider
        case .spotify: SpotifyMapping.provider
        case .plex: PlexSource.provider
        }
    }

    static func appAccounts(model: AppModel = .shared) -> [InboxAccount] {
        let profiles = model.profiles.profiles
        let active = model.profiles.activeId
        let ordered = profiles.filter { $0.id == active } + profiles.filter { $0.id != active }
        return ordered.map { p in
            let name = p.title.trimmingCharacters(in: .whitespacesAndNewlines)
            return InboxAccount(id: p.id, provider: provider(of: p.service), name: name.isEmpty ? p.service.name : name)
        }
    }

    static func appFind(_ entry: InboxEntry, _ account: InboxAccount) async throws -> InboxFound? {
        guard let catalog = MemoryCatalogs.make(target: account.id, source: nil) else { return nil }
        defer { catalog.close() }
        return await InboxMatcher.find(entry, provider: account.provider, catalog: catalog)
    }

    static func appWrite(profileId: String, kind: InboxKind, provider: String, mediaId: String,
                         model: AppModel = .shared) async throws {
        guard let profile = model.profiles.profile(profileId) else { throw InboxWriteError(message: "No such account") }
        switch (profile.service, InboxLibraryRoute.of(kind, provider: provider)) {
        case (.spotify, .favorite):
            guard let spotify = model.spotifySource(forProfile: profileId) else { throw InboxWriteError(message: "Spotify isn't signed in") }
            try await spotify.save(mediaId)
            if profileId == model.profiles.activeId {
                FavoritesStore.shared.report(true, provider: provider, songId: mediaId, overwrite: true)
            }
        case (.spotify, .saveAlbum):
            guard let spotify = model.spotifySource(forProfile: profileId) else { throw InboxWriteError(message: "Spotify isn't signed in") }
            try await spotify.setAlbumSaved(true, album: mediaId)
        case (.subsonic, .favorite):
            guard let account = model.profiles.signIn(profileId) else { throw InboxWriteError(message: "The server isn't signed in") }
            let client = LazySubsonicClient(account)
            defer { client.close() }
            if kind == .song {
                try await client.get().star(id: mediaId, albumId: nil, artistId: nil)
                if profileId == model.profiles.activeId {
                    FavoritesStore.shared.report(true, provider: provider, songId: mediaId, overwrite: true)
                }
            } else {
                try await client.get().star(id: nil, albumId: mediaId, artistId: nil)
            }
        case (.appleMusic, .addToLibrary):
            let apple = model.store.appleMusic
            guard apple.isAuthorized else { throw InboxWriteError(message: "Apple Music access is off") }
            try await apple.addToLibrary(mediaId)
        case (.appleMusic, .saveAlbum):
            let apple = model.store.appleMusic
            guard apple.isAuthorized else { throw InboxWriteError(message: "Apple Music access is off") }
            if try await apple.saveAlbum(mediaId) == .added { model.store.appleLibraryChanged() }
        default:
            // Plex: its library is the files on the server, and it has no favorites.
            throw InboxWriteError(message: "This service can't add it to its library")
        }
    }
}

/// Finds an Inbox entry in one account (Android InboxMatcher) with the shared TrackMatcher: an ISRC lookup first
/// where the service has one, then the matcher's cleaned search keywords, then the title alone, taking the best
/// hit only when the matcher counts it as the same song; an album by its name and artist, scored the way a
/// Memories transfer scores albums. iOS searches each account through its `MemoryCatalog` (the same doors a
/// Memories transfer uses), so an account not in use is searched without switching to it.
@MainActor
enum InboxMatcher {
    static func find(_ entry: InboxEntry, provider: String, catalog: MemoryCatalog) async -> InboxFound {
        switch entry.kind {
        case .song: await findSong(entry, provider: provider, catalog: catalog)
        case .album: await findAlbum(entry, provider: provider, catalog: catalog)
        // Never asked: a playlist or an artist lives on one service and isn't matched (Android #493); a picture's
        // songs are found by InboxImages (YOI-97).
        case .playlist, .artist, .image: InboxFound(match: InboxMatch(provider: provider, state: .notFound))
        }
    }

    static func source(_ entry: InboxEntry) -> MatchTrack {
        MatchTrack(id: "inbox:\(entry.id)", title: entry.title, artist: entry.artist.isEmpty ? nil : entry.artist,
                   album: entry.album, durationSec: entry.durationSec.map { KotlinInt(int: Int32($0)) }, isrc: entry.isrc)
    }

    private static func findSong(_ entry: InboxEntry, provider: String, catalog: MemoryCatalog) async -> InboxFound {
        let matcher = TrackMatcher.shared
        let wanted = source(entry)
        func pick(_ found: [CatalogTrack], byIsrc: Bool) -> CatalogTrack? {
            let decision = byIsrc ? matcher.chooseByIsrc(source: wanted, candidates: found.map(\.track))
                : matcher.choose(source: wanted, candidates: found.map(\.track))
            guard let m = decision as? MatchDecisionMatched else { return nil }
            return found.first { $0.track.id == m.track.id }
        }
        var hit: CatalogTrack?
        if let isrc = entry.isrc, let found = await catalog.tracksByIsrc([isrc])[isrc] { hit = pick(found, byIsrc: true) }
        let query = matcher.searchQuery(track: wanted)
        if hit == nil, let query { hit = pick(await catalog.searchTracks(query), byIsrc: false) }
        if hit == nil, let title = matcher.titleQuery(track: wanted), title != query {
            hit = pick(await catalog.searchTracks(title), byIsrc: false)
        }
        guard let hit else { return InboxFound(match: InboxMatch(provider: provider, state: .notFound)) }
        return InboxFound(match: InboxMatch(provider: hit.provider.isEmpty ? provider : hit.provider,
                                            state: .found(mediaId: hit.rawId, title: hit.track.title ?? entry.title,
                                                          detail: hit.track.album)),
                          artworkUrl: hit.artwork)
    }

    private static func findAlbum(_ entry: InboxEntry, provider: String, catalog: MemoryCatalog) async -> InboxFound {
        let matcher = TrackMatcher.shared
        let artist = entry.artist.isEmpty ? nil : entry.artist
        let scored = await catalog.searchAlbums(matcher.albumQuery(name: entry.title, artist: artist))
            .map { ($0, albumScore(entry.title, artist, $0)) }
            .filter { $0.1 > 0 }
            .sorted { $0.1 > $1.1 }
        guard let best = scored.first, best.1 >= matcher.MATCH_SCORE, matcher.sameVersion(a: entry.title, b: best.0.name) else {
            return InboxFound(match: InboxMatch(provider: provider, state: .notFound))
        }
        return InboxFound(match: InboxMatch(provider: best.0.provider,
                                            state: .found(mediaId: best.0.id, title: best.0.name, detail: best.0.artist)))
    }

    /// Android albumScore: title 0.6, credit 0.4 (0.6 when either side names no artist); floors 0.6 / 0.5.
    private static func albumScore(_ name: String, _ artist: String?, _ candidate: CatalogAlbum) -> Double {
        let matcher = TrackMatcher.shared
        let title = matcher.titleSimilarity(a: name, b: candidate.name)
        if title < 0.6 { return 0 }
        let credit: Double
        if let artist, !artist.isEmpty, let other = candidate.artist, !other.isEmpty {
            credit = matcher.artistSimilarity(a: artist, b: other)
        } else {
            credit = 0.6
        }
        if credit < 0.5 { return 0 }
        return 0.6 * title + 0.4 * credit
    }
}
