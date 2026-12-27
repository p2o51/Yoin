import Foundation
import Observation
import YoinShared

/// Live progress while one kept playlist is matched in one account (Android InboxPlaylistMatchProgress).
struct InboxPlaylistProgress: Hashable, Sendable {
    var entryId: String
    var profileId: String
    var profileName: String
    var done: Int
    var total: Int
    /// How far into the list it is by now: [done], but for a run that first looks again for songs passed before.
    var checked: Int

    init(entryId: String, profileId: String, profileName: String, done: Int, total: Int, checked: Int? = nil) {
        self.entryId = entryId
        self.profileId = profileId
        self.profileName = profileName
        self.done = done
        self.total = total
        self.checked = checked ?? done
    }
}

/// Looks for a kept playlist's songs in each of the listener's accounts, in the background (Android
/// InboxPlaylistMatcher, YOI-63): a NetEase / QQ Music playlist read from its link, or a list split from text.
///
/// - One playlist and one account at a time (a serial queue), so a service's rate limit is respected.
/// - Up to [autoMatchCap] songs per account when a playlist comes in, or an account has no answers yet; a longer
///   one goes on from where it stopped with [continueMatching].
/// - Each song is matched the way a playlist backup's restore matches (`PlaylistRestore.resolve`: the shared
///   TrackMatcher on the account's search, then the title alone), through the account's `MemoryCatalog`, so an
///   account not in use is searched without switching to it.
/// - [active] is the row's ring and the songs page's bar. A song the listener replaced or removed while matching ran
///   keeps the listener's answer. Android's Live Updates notification has no iOS counterpart here.
@MainActor
@Observable
final class InboxPlaylistMatcher {
    static let shared = InboxPlaylistMatcher(store: .shared)

    /// Android AUTO_MATCH_CAP.
    static let autoMatchCap = 300

    let store: InboxStore
    /// The playlist and account being matched now.
    private(set) var active: InboxPlaylistProgress?
    /// Playlists waiting or being matched.
    private(set) var pending: Set<String> = []
    /// (entry, account) pairs whose "Save playlist" is under way.
    private(set) var saving: Set<InboxSearchKey> = []

    /// The songs each playlist was made with on an account since the app was opened: while they are still those found
    /// there, it needn't be made again.
    private(set) var made: [InboxSearchKey: [String]] = [:]

    /// Every configured account, the one in use first.
    @ObservationIgnored var accounts: @MainActor () -> [InboxAccount] = { InboxCoordinator.shared.accounts() }
    /// Resolves [tracks] in [account], reporting each answer (with what the account's search said about the chosen
    /// song) as it comes; false when the account can't be reached now. Throws `RestoreInterrupted` when the service
    /// stops answering (a rate limit, a lost sign-in).
    @ObservationIgnored var resolve: @MainActor (_ tracks: [MatchTrack], _ account: InboxAccount,
                                                 _ onResolved: (TrackResolution, CatalogTrack?) -> Void) async throws -> Bool
        = { tracks, account, onResolved in try await InboxPlaylistMatcher.appResolve(tracks, account, onResolved) }
    /// Reads a shared playlist's songs that weren't kept when it came in (`ShareToInbox.playlistOf`).
    @ObservationIgnored var readSongs: @MainActor (String) async -> InboxPlaylist? = { await ShareToInbox.shared.playlistOf($0) }
    /// Makes the playlist in an account.
    @ObservationIgnored lazy var write: @MainActor (_ entryId: String, _ profileId: String) async -> Bool = { [store] in
        await InboxPlaylistActions.save($0, profileId: $1, store: store)
    }
    @ObservationIgnored var clock: () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1000) }
    @ObservationIgnored var autoCap = InboxPlaylistMatcher.autoMatchCap

    private enum Request: Equatable {
        case auto(String)
        case more(String, profileId: String)
        case refresh(String, profileId: String)

        var entryId: String {
            switch self {
            case .auto(let id), .more(let id, _), .refresh(let id, _): id
            }
        }
    }

    @ObservationIgnored private var queue: [Request] = []
    @ObservationIgnored private var worker: Task<Void, Never>?
    /// Who waits to hear how a [refresh] went.
    @ObservationIgnored private var refreshing: [InboxSearchKey: [CheckedContinuation<Bool, Never>]] = [:]
    /// Playlists whose songs were read for again this launch (a dead link isn't read on every look at the Inbox).
    @ObservationIgnored private var triedReading: Set<String> = []

    init(store: InboxStore) {
        self.store = store
    }

    // MARK: Requests

    /// Looks for [entryId]'s songs in every account that has no (or too few) answers yet.
    func enqueue(_ entryId: String) {
        pending.insert(entryId)
        if !queue.contains(.auto(entryId)) { queue.append(.auto(entryId)) }
        work()
    }

    /// Goes on past the first [autoCap] songs of [entryId] in [profileId].
    func continueMatching(_ entryId: String, profileId: String) {
        pending.insert(entryId)
        queue.append(.more(entryId, profileId: profileId))
        work()
    }

    /// Looks again in [profileId] for the songs of [entryId] not found there, or not for sure, and for those a run cut
    /// short never came to (Android `refresh`). What was found, picked or taken out stays as it is. True once every
    /// search went through; what was found before one that didn't is kept.
    func refresh(_ entryId: String, profileId: String) async -> Bool {
        await withCheckedContinuation { go in
            refreshing[InboxSearchKey(entryId: entryId, profileId: profileId), default: []].append(go)
            pending.insert(entryId)
            let request = Request.refresh(entryId, profileId: profileId)
            if !queue.contains(request) { queue.append(request) }
            work()
        }
    }

    /// Save playlist in [profileId] (`InboxPlaylistActions.save`), once at a time per account.
    func savePlaylist(_ entryId: String, profileId: String) {
        let key = InboxSearchKey(entryId: entryId, profileId: profileId)
        guard !saving.contains(key) else { return }
        saving.insert(key)
        Task { [weak self] in
            guard let self else { return }
            let ids = store.playlistMatch(entryId, profileId: profileId)?.playable.compactMap(\.trackId) ?? []
            if await write(entryId, profileId) { made[key] = ids }
            saving.remove(key)
        }
    }

    /// Every listed playlist that keeps its songs and lacks answers from an account (one added since, a match cut
    /// short) is queued; one whose songs weren't read yet is read first (once a launch).
    func matchMissing() {
        let all = accounts()
        guard !all.isEmpty else { return }
        for item in store.items where item.entry.keepsSongs && !pending.contains(item.entry.id) {
            let id = item.entry.id
            guard let playlist = store.playlist(id) else {
                if triedReading.insert(id).inserted { enqueue(id) }
                continue
            }
            let wanted = min(playlist.tracks.count, autoCap)
            let known = store.playlistMatches(id)
            if all.contains(where: { (known[$0.id]?.checkedCount ?? -1) < wanted }) { enqueue(id) }
        }
    }

    private func work() {
        guard worker == nil else { return }
        worker = Task { [weak self] in
            while let self, !self.queue.isEmpty {
                let next = self.queue.removeFirst()
                switch next {
                case .auto(let id): await self.runAuto(id)
                case .more(let id, let profileId): await self.runMore(id, profileId: profileId)
                case .refresh(let id, let profileId):
                    let done = await self.runRefresh(id, profileId: profileId)
                    self.refreshing.removeValue(forKey: InboxSearchKey(entryId: id, profileId: profileId))?
                        .forEach { $0.resume(returning: done) }
                }
                if !self.queue.contains(where: { $0.entryId == next.entryId }) { self.pending.remove(next.entryId) }
            }
            self?.worker = nil
        }
    }

    private func runAuto(_ entryId: String) async {
        guard let entry = store.entry(entryId), entry.keepsSongs else { return }
        var playlist = store.playlist(entryId)
        if playlist == nil { playlist = await readSongs(entryId) }
        guard let playlist, !playlist.tracks.isEmpty else { return }
        let target = min(playlist.tracks.count, autoCap)
        for account in accounts() {
            guard store.entry(entryId) != nil else { return }
            let existing = store.playlistMatch(entryId, profileId: account.id)
            if let existing, existing.checkedCount >= target { continue }
            await matchSlice(entry, playlist, account, existing: existing, upTo: target)
        }
    }

    private func runMore(_ entryId: String, profileId: String) async {
        guard let entry = store.entry(entryId), let playlist = store.playlist(entryId), !playlist.tracks.isEmpty,
              let account = accounts().first(where: { $0.id == profileId }) else { return }
        let existing = store.playlistMatch(entryId, profileId: profileId)
        if let existing, existing.checkedCount >= playlist.tracks.count { return }
        await matchSlice(entry, playlist, account, existing: existing, upTo: playlist.tracks.count)
    }

    private func runRefresh(_ entryId: String, profileId: String) async -> Bool {
        guard let entry = store.entry(entryId), let playlist = store.playlist(entryId), !playlist.tracks.isEmpty,
              let account = accounts().first(where: { $0.id == profileId }) else { return false }
        let existing = store.playlistMatch(entryId, profileId: profileId)
        let size = playlist.tracks.count
        let checked = min(existing?.checkedCount ?? 0, size)
        let again = (existing?.tracks ?? []).filter(\.isUnmatched).map(\.position).filter { $0 < checked }.sorted()
        let limit = min(size, autoCap)
        // Songs past the cap are left to "Match remaining", unless there is nothing else to look for.
        let upTo = again.isEmpty && checked >= limit ? size : max(checked, limit)
        return await matchSlice(entry, playlist, account, existing: existing, upTo: upTo, again: again)
    }

    // MARK: Matching

    /// The songs at [again], then [checkedCount]..<[upTo], of [playlist] in [account], saved with what was answered
    /// before. True when every search went through.
    @discardableResult
    private func matchSlice(_ entry: InboxEntry, _ playlist: InboxPlaylist, _ account: InboxAccount,
                            existing: InboxPlaylistMatch?, upTo: Int, again: [Int] = []) async -> Bool {
        let total = playlist.tracks.count
        let start = min(max(0, existing?.checkedCount ?? 0), upTo)
        let positions = again + Array(start..<upTo)
        guard !positions.isEmpty else { return true }
        // A run that goes on counts from the top of the list; one that looks again counts what it looks for.
        let before = again.isEmpty ? start : 0
        var answered = existing?.byPosition ?? [:]
        var looked = 0
        let checkedAt = { (looked: Int) in start + max(0, looked - again.count) }
        let sources = positions.map { Self.source(entry.id, $0, playlist.tracks[$0]) }
        let progress = { (looked: Int) in
            InboxPlaylistProgress(entryId: entry.id, profileId: account.id, profileName: account.name, done: before + looked,
                                  total: before + positions.count, checked: checkedAt(looked))
        }
        active = progress(0)
        defer { active = nil }
        func save(checked: Int, completed: Bool) {
            // What the listener replaced or removed meanwhile stands.
            for (position, row) in store.playlistMatch(entry.id, profileId: account.id)?.byPosition ?? [:]
            where row.isRemoved || row.status == .picked {
                answered[position] = row
            }
            store.savePlaylistMatch(entry.id, InboxPlaylistMatch(
                profileId: account.id, provider: account.provider, checkedCount: checked, totalTracks: total,
                tracks: answered.values.sorted { $0.position < $1.position }, completed: completed,
                updatedAt: clock()))
        }
        do {
            let reached = try await resolve(sources, account) { resolution, found in
                let index = Int(resolution.position)
                guard positions.indices.contains(index) else { return }
                let position = positions[index]
                let current = answered[position]
                if current == nil || (current?.isRemoved == false && current?.status != .picked) {
                    answered[position] = Self.answer(position, resolution, found: found)
                }
                looked = max(looked, index + 1)
                active = progress(looked)
            }
            if reached { save(checked: upTo, completed: upTo >= total) }
            return reached
        } catch {
            // Stopped (a rate limit, a lost sign-in, cancelled): what was answered is kept, the rest waits.
            if looked > 0 { save(checked: checkedAt(looked), completed: checkedAt(looked) >= total) }
            return false
        }
    }

    /// A kept song as a restore's source: no ISRC (these services give none), the artists as one line.
    nonisolated static func source(_ entryId: String, _ position: Int, _ track: InboxPlaylistTrack) -> MatchTrack {
        MatchTrack(id: "\(InboxPlaylist.provider):\(entryId):\(position)", title: track.title,
                   artist: track.artists.isEmpty ? nil : track.artist, album: track.album,
                   durationSec: track.durationSec.map { KotlinInt(int: Int32($0)) }, isrc: nil)
    }

    /// The decision as kept (Android InboxPlaylistTrackMatch.fromResolution): a match, an uncertain best guess (not
    /// played), or not found.
    nonisolated static func answer(_ position: Int, _ resolution: TrackResolution, found: CatalogTrack?) -> InboxPlaylistTrackMatch {
        func row(_ track: MatchTrack, _ status: InboxPlaylistTrackMatch.Status) -> InboxPlaylistTrackMatch {
            let album = found.flatMap { $0.track.id == track.id ? $0 : nil }
            return InboxPlaylistTrackMatch(position: position, status: status, trackId: track.id, title: track.title,
                                           artist: track.artist, album: track.album, albumId: album?.albumId,
                                           durationSec: track.durationSec.map { Int($0.int32Value) },
                                           artworkUrl: album?.artwork, coverKey: album?.coverId)
        }
        if let matched = resolution.decision as? MatchDecisionMatched { return row(matched.track, .matched) }
        if let unsure = resolution.decision as? MatchDecisionAmbiguous, let best = unsure.candidates.first {
            return row(best, .uncertain)
        }
        return InboxPlaylistTrackMatch(position: position, status: .notFound)
    }

    /// The app's accounts: each searched through its own `MemoryCatalog` with the restore's rules.
    static func appResolve(_ tracks: [MatchTrack], _ account: InboxAccount,
                           _ onResolved: (TrackResolution, CatalogTrack?) -> Void) async throws -> Bool {
        guard let catalog = MemoryCatalogs.make(target: account.id, source: nil) else { return false }
        defer { catalog.close() }
        let destination = InboxCatalogDestination(catalog: catalog)
        _ = try await PlaylistRestore.resolve(tracks, on: destination) { resolution, _ in
            let chosen = (resolution.decision as? MatchDecisionMatched)?.track
                ?? (resolution.decision as? MatchDecisionAmbiguous)?.candidates.first
            onResolved(resolution, chosen.flatMap { destination.found[$0.id] })
        }
        return true
    }
}

/// An account's `MemoryCatalog` as a restore's search (only its search: an Inbox match writes nothing), keeping what
/// each search found so a match carries its album.
@MainActor
final class InboxCatalogDestination: RestoreDestination {
    let catalog: MemoryCatalog
    /// Every song the searches found, by `provider:rawId`.
    private(set) var found: [String: CatalogTrack] = [:]

    init(catalog: MemoryCatalog) { self.catalog = catalog }

    /// Throws what the service threw, so a restore stops with `RestoreInterrupted` on a lost sign-in or a rate limit
    /// and the songs left stay unchecked (retried later) instead of being recorded as not found.
    func search(_ query: String) async throws -> [MatchTrack] {
        let hits = try await catalog.searchTracksOrThrow(query)
        for hit in hits { found[hit.track.id] = hit }
        return hits.map(\.track)
    }

    func createPlaylist(name: String, description: String?, trackIds: [String]) async throws -> String {
        throw InboxWriteError(message: "Not a playlist destination")
    }

    func add(_ trackIds: [String], to playlistId: String) async throws {
        throw InboxWriteError(message: "Not a playlist destination")
    }
}
