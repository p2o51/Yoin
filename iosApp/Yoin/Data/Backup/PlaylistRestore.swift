import Foundation
import MusicKit
import Observation
import SwiftUI
import YoinShared

/// A destination made the playlist but couldn't add its first songs (Spotify creates, then adds).
struct RestoreCreatedEmpty: Error {
    let playlistId: String
}

/// Matching stopped because the destination can't answer for now (Spotify's rate limit, or its sign-in
/// gone): [left] songs weren't looked at. Their songs aren't "not found"; the restore is paused.
struct RestoreInterrupted: Error, Equatable {
    let message: String
    let left: Int

    /// Errors that stop matching: every later search would fail the same way.
    static func stops(_ error: Error) -> Bool {
        if let e = error as? SpotifyAPIError {
            switch e {
            case .rateLimited, .unauthorized: return true
            default: return false
            }
        }
        return AppleMusicSource.isAuthOrRateLimit(error)
    }

    static func message(for error: Error) -> String {
        if error is SpotifyAPIError { return SpotifySource.message(for: error) }
        if error is MusicDataRequest.Error || error is any HTTPStatusError {
            return AppleMusicSource.message(for: error)
        }
        return SpotifySource.message(for: error)
    }
}

/// Where a restore writes (Android MusicSource's `library().search` and
/// `writeActions().createPlaylistWithTracks`): one account's search and a new
/// playlist. Ids are `provider:rawId`. Each destination is one account, chosen
/// once: matching, the review's search and the write all go to it, whichever
/// account is in use meanwhile.
@MainActor
protocol RestoreDestination: AnyObject {
    func search(_ query: String) async throws -> [MatchTrack]
    /// A new playlist holding [trackIds] (at most `PlaylistRestore.addBatch`, maybe none), in order; its id
    /// on the service.
    func createPlaylist(name: String, description: String?, trackIds: [String]) async throws -> String
    func add(_ trackIds: [String], to playlistId: String) async throws
    /// The restore is over: lets go of what it opened.
    func close()
    /// The provider whose track ids this destination takes as they are (Spotify: its ids are the same in
    /// every account), so a backup from it goes back without matching; nil for none.
    var ownProvider: String? { get }
    /// Songs by ISRC (Android `tracksByIsrc`); a code not found is left out. Empty where the service can't.
    /// Throws only what `RestoreInterrupted.stops`.
    func tracksByIsrc(_ isrcs: [String]) async throws -> [String: [MatchTrack]]
}

extension RestoreDestination {
    func close() {}
    var ownProvider: String? { nil }
    func tracksByIsrc(_ isrcs: [String]) async -> [String: [MatchTrack]] { [:] }
}

/// An account a backup can be restored into: every account configured here
/// whose service takes a new playlist (Android `restoreTargets`, capability
/// PLAYLIST_IMPORT) — Subsonic servers, Apple Music and Spotify. [id] is the account's
/// profile id; one that can't be used now (no sign-in, Apple Music access off)
/// is listed but can't be chosen.
struct RestoreTarget: Identifiable, Hashable, Sendable {
    var id: String
    var label: String
    var provider: String
    /// False: shown, can't be chosen ([note] says why).
    var available: Bool = true
    var note: String?
}

/// The restore rules (Android PlaylistTransfer.resolve / writeTracks), around
/// the shared TrackMatcher and RestoreReview.
@MainActor
enum PlaylistRestore {
    /// Android PLAYLIST_ADD_BATCH.
    static let addBatch = 100

    /// Each of [tracks] (the backup's, in order) resolved on [target] (Android PlaylistBackupService.resolve
    /// + PlaylistTransfer.resolve): a track of the target's own provider (a Spotify backup into Spotify) by
    /// its id; else by ISRC where the target looks one up, then a title + artist search scored by
    /// TrackMatcher, then the title alone when that found nothing. A search that fails leaves its track
    /// unmatched rather than failing the restore; cancellation still cancels. A rate limit or a lost sign-in
    /// stops it with `RestoreInterrupted` (the songs left aren't "not found").
    static func resolve(
        _ tracks: [MatchTrack],
        on target: RestoreDestination,
        onResolved: (TrackResolution, Int) -> Void = { _, _ in }
    ) async throws -> [TrackResolution] {
        var searches: [String: [MatchTrack]] = [:]
        var at = 0
        func search(_ q: String) async throws -> [MatchTrack] {
            if let hit = searches[q] { return hit }
            let found: [MatchTrack]
            do { found = try await target.search(q) } catch {
                if RestoreInterrupted.stops(error) {
                    throw RestoreInterrupted(message: RestoreInterrupted.message(for: error), left: tracks.count - at)
                }
                found = []
            }
            try Task.checkCancellation()
            searches[q] = found
            return found
        }
        var out: [TrackResolution] = []
        let matcher = TrackMatcher.shared
        let own = target.ownProvider
        func isOwn(_ track: MatchTrack) -> Bool {
            own != nil && PlaylistSnapshots.shared.providerOf(id: track.id) == own
        }
        let isrcs = tracks.filter { !isOwn($0) }.compactMap(\.isrc)
        let byIsrc: [String: [MatchTrack]]
        do { byIsrc = isrcs.isEmpty ? [:] : try await target.tracksByIsrc(isrcs) } catch is CancellationError {
            throw CancellationError()
        } catch {
            throw RestoreInterrupted(message: RestoreInterrupted.message(for: error), left: tracks.count)
        }
        try Task.checkCancellation()
        for (i, track) in tracks.enumerated() {
            try Task.checkCancellation()
            at = i
            var decision: any MatchDecision = MatchDecisionNotFound.shared
            if isOwn(track) {
                decision = MatchDecisionMatched(track: track, method: .sourceid)
            } else if let isrc = track.isrc?.uppercased(), let found = byIsrc[isrc],
                      case let chosen = matcher.chooseByIsrc(source: track, candidates: found),
                      chosen is MatchDecisionMatched {
                decision = chosen
            } else if let query = matcher.searchQuery(track: track) {
                decision = matcher.choose(source: track, candidates: try await search(query))
                // The artist as the target spells it can sink "title artist" (a romanised name against
                // the original script): the title alone, then.
                if decision is MatchDecisionNotFound, let title = matcher.titleQuery(track: track), title != query {
                    decision = matcher.choose(source: track, candidates: try await search(title))
                }
            }
            let resolution = TrackResolution(position: Int32(i), source: track, decision: decision)
            out.append(resolution)
            onResolved(resolution, i + 1)
        }
        return out
    }

    /// A playlist named [name] on [target] holding [trackIds] in order (Android createPlaylistWithTracks:
    /// the create carries the first batch, the rest are appended in batches; a failure after the create
    /// keeps what was added). None: nothing made.
    static func write(name: String, description: String?, trackIds: [String], to target: RestoreDestination) async -> PlaylistWrite {
        let requested = Int32(trackIds.count)
        guard !trackIds.isEmpty else { return PlaylistWrite(created: false, added: 0, requested: 0) }
        let first = Array(trackIds.prefix(addBatch))
        let id: String
        do {
            id = try await target.createPlaylist(name: name, description: description, trackIds: first)
        } catch is RestoreCreatedEmpty {
            // Made, but its first songs didn't land: it stands, empty (a retry would make a second one).
            return PlaylistWrite(created: true, added: 0, requested: requested)
        } catch {
            return PlaylistWrite(created: false, added: 0, requested: requested)
        }
        var added = Int32(first.count)
        for start in stride(from: first.count, to: trackIds.count, by: addBatch) {
            let batch = Array(trackIds[start..<min(start + addBatch, trackIds.count)])
            do { try await target.add(batch, to: id) } catch { break }
            added += Int32(batch.count)
        }
        return PlaylistWrite(created: true, added: added, requested: requested)
    }
}

/// A Subsonic account as a restore target, on a client of its own built from that account's sign-in
/// (never the account in use's client, which a switch closes or replaces).
@MainActor
final class SubsonicRestoreDestination: RestoreDestination {
    private let client: LazySubsonicClient

    init(account: ServerSession.Account) { client = LazySubsonicClient(account) }

    func search(_ query: String) async throws -> [MatchTrack] {
        try await client.get().search3(query: query, artistCount: 0, albumCount: 0, songCount: 20).songs.map(Self.track)
    }

    func createPlaylist(name: String, description: String?, trackIds: [String]) async throws -> String {
        let raw = trackIds.compactMap { PlaylistSnapshots.shared.rawIdOf(id: $0) }
        guard let made = try await client.get().createPlaylist(name: name, comment: description, songIds: raw) else {
            throw PlaylistBackups.BackupError.notFound
        }
        return made.summary.id
    }

    func add(_ trackIds: [String], to playlistId: String) async throws {
        let raw = trackIds.compactMap { PlaylistSnapshots.shared.rawIdOf(id: $0) }
        try await client.get().updatePlaylist(id: playlistId, name: nil, comment: nil, isPublic: nil,
                                              songIdsToAdd: raw, songIndexesToRemove: [])
    }

    func close() { client.close() }

    nonisolated static func track(_ s: SongInfo) -> MatchTrack {
        MatchTrack(id: "\(s.ref.provider):\(s.id)", title: s.title, artist: s.artist, album: s.album,
                   durationSec: s.durationSec, isrc: nil)
    }
}

/// This device's Apple Music as a restore target (Android AppleMusicSource's search and
/// createPlaylistWithTracks): the catalog searched, a new playlist in the user's library.
@MainActor
final class AppleMusicRestoreDestination: RestoreDestination {
    let apple: AppleMusicSource

    init(apple: AppleMusicSource) { self.apple = apple }

    func search(_ query: String) async throws -> [MatchTrack] {
        try await apple.searchSongs(query).map(Self.track)
    }

    func createPlaylist(name: String, description: String?, trackIds: [String]) async throws -> String {
        try await apple.createLibraryPlaylist(name: name, description: description, trackIds: trackIds)
    }

    func add(_ trackIds: [String], to playlistId: String) async throws {
        try await apple.addToLibraryPlaylist(trackIds, playlistRawId: playlistId)
    }

    /// Android `tracksByIsrc`: the catalog's songs for each code, so a backup's songs match by ISRC before any
    /// title search. Throws on 401/403/429 or network failures so matching triggers `RestoreInterrupted`.
    func tracksByIsrc(_ isrcs: [String]) async throws -> [String: [MatchTrack]] {
        try await apple.catalogSongsByIsrcThrowing(isrcs).mapValues { $0.map(Self.track) }
    }

    nonisolated static func track(_ s: AMSong) -> MatchTrack {
        let seconds = (s.durationMs ?? 0) / 1000
        return MatchTrack(id: "\(AppleMusicMapping.provider):\(s.rawId)", title: s.title,
                          artist: s.artist.isEmpty ? nil : s.artist, album: s.album.isEmpty ? nil : s.album,
                          durationSec: seconds > 0 ? KotlinInt(int: Int32(seconds)) : nil, isrc: s.isrc)
    }
}

/// One backup's restore, from choosing where to through what came of it
/// (Android PlaylistBackupViewModel's restore, docs/playlist-transfer.md §7).
/// One sheet shows every step; closing it leaves matching running or the
/// review waiting, and Restore reopens it there. Lives as long as the backup's
/// page.
@MainActor
@Observable
final class PlaylistRestoreModel {
    @ObservationIgnored private let _$observationRegistrar = StoreFirst()
    enum Phase: Equatable {
        case idle
        case choosing
        /// [outcomes]: what each song resolved to so far, in order (the progress bar's segments).
        case matching(RestoreTarget, done: Int, total: Int, outcomes: [ReviewStatus])
        /// Nothing written yet: the user checks the rows to write.
        case review(RestoreTarget, rows: [ReviewRow])
        case writing(RestoreTarget, rows: [ReviewRow])
        case done(RestoreTarget, record: PlaylistRestoreRecord)
        /// Matching couldn't reach the target (`interruption` says why when it stopped part-way).
        case failed(RestoreTarget)
    }

    /// Why matching stopped and how many songs it didn't get to (Spotify's rate limit, a lost sign-in);
    /// nil when it failed otherwise. Set with `.failed`.
    private(set) var interruption: RestoreInterrupted?
    /// The write added fewer songs than were checked (a later batch failed): "Added N of M".
    var shortfall: (added: Int, requested: Int)? {
        guard case .done = phase, let last = lastWrite, last.created, last.added < last.requested else { return nil }
        return (Int(last.added), Int(last.requested))
    }

    /// What the last write came to, for [shortfall] and [outcomeNote].
    @ObservationIgnored private var lastWrite: PlaylistWrite?

    /// A line for the outcome or the failure: the reason matching paused with the songs left, or the
    /// songs the write got in of those asked; nil when there is nothing to add.
    var outcomeNote: String? {
        if case .failed = phase, let i = interruption {
            return String(localized: "\(i.message). Paused with \(i.left) songs left.")
        }
        if let s = shortfall { return String(localized: "Added \(s.added) of \(s.requested) songs") }
        return nil
    }

    /// The review's search for one song on the target.
    struct Search: Equatable {
        var position: Int32
        var query: String
        var results: [MatchTrack] = []
        var loading = false
        var failed = false
    }

    let backupId: String
    private(set) var phase: Phase = .idle
    var sheetOpen = false
    private(set) var search: Search?
    /// Which version a restore takes: nil = the current one, else that version's `since`.
    private(set) var versionSince: Int64?

    @ObservationIgnored private let store: PlaylistBackupStore
    /// Where the restore's progress shows outside the app (the Live Activity); nil for none.
    @ObservationIgnored private let progress: (any RestoreProgressSink)?
    @ObservationIgnored private let destination: @MainActor (RestoreTarget) -> RestoreDestination?
    @ObservationIgnored private let now: () -> Int64
    /// The account chosen at Restore to, opened once: matching, the review's search and the write all use
    /// it (never looked up again, so a switch meanwhile can't send the write elsewhere).
    @ObservationIgnored private var chosen: (target: RestoreTarget, destination: RestoreDestination)?
    @ObservationIgnored private var job: Task<Void, Never>?
    @ObservationIgnored private var searchJob: Task<Void, Never>?

    init(backupId: String, store: PlaylistBackupStore = .shared, progress: (any RestoreProgressSink)? = nil,
         destination: @escaping @MainActor (RestoreTarget) -> RestoreDestination?,
         now: @escaping () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1000) }) {
        self.backupId = backupId
        self.store = store
        self.progress = progress
        self.destination = destination
        self.now = now
    }

    /// The backup as the restore sees it: its current contents, or the chosen earlier version's.
    var backup: PlaylistBackupRecord? {
        store.record(backupId)?.atVersion(since: versionSince.map { KotlinLong(value: $0) })
    }

    /// Restore: a fresh choice of target (of the current contents, or of the version that began at
    /// [since]), or back to the restore under way.
    func open(version since: Int64? = nil) {
        switch phase {
        case .idle, .done, .failed:
            versionSince = since
            interruption = nil
            phase = .choosing
        default: break
        }
        withAnimation(Yoin.spatial) { sheetOpen = true }
    }

    /// The sheet went down: a finished restore is put away, one under way carries on.
    func sheetClosed() {
        sheetOpen = false
        switch phase {
        case .choosing, .done, .failed: phase = .idle
        default: break
        }
    }

    func restore(to target: RestoreTarget) {
        guard target.available, let backup, job == nil, let dest = destination(target) else { return }
        release()
        interruption = nil
        lastWrite = nil
        chosen = (target, dest)
        let tracks = backup.content.tracks.map { PlaylistSnapshots.shared.toMatchTrack(track: $0) }
        let total = tracks.count
        let playlist = backup.name, progress = progress
        withAnimation(Yoin.spatial) { phase = .matching(target, done: 0, total: total, outcomes: []) }
        progress?.matching(playlist: playlist, target: target, done: 0, total: total, outcomes: [])
        job = Task { [weak self] in
            var outcomes: [ReviewStatus] = []
            do {
                let resolutions = try await PlaylistRestore.resolve(tracks, on: dest) { resolution, done in
                    outcomes.append(RestoreReview.shared.statusOf(resolution: resolution))
                    // The page is gone, and its review with it: nothing to follow.
                    guard let self else {
                        progress?.clear()
                        return
                    }
                    guard case .matching = self.phase else { return }
                    withAnimation(Yoin.effects) {
                        self.phase = .matching(target, done: done, total: total, outcomes: outcomes)
                    }
                    progress?.matching(playlist: playlist, target: target, done: done, total: total, outcomes: outcomes)
                }
                // Matching done: the review waits in the app, not on the Lock Screen (Android).
                progress?.clear()
                guard let self else { return }
                withAnimation(Yoin.spatial) {
                    self.phase = .review(target, rows: RestoreReview.shared.rows(resolutions: resolutions))
                }
            } catch {
                progress?.clear()
                guard let self, !Task.isCancelled else { return }
                self.interruption = error as? RestoreInterrupted
                withAnimation(Yoin.spatial) { self.phase = .failed(target) }
                self.release()
            }
            self?.job = nil
        }
    }

    /// The account [target] was opened as at Restore to; nil once that restore is over.
    private func chosenDestination(_ target: RestoreTarget) -> RestoreDestination? {
        guard let chosen, chosen.target == target else { return nil }
        return chosen.destination
    }

    /// The restore's account is let go (it is over, or another begins).
    private func release() {
        chosen?.destination.close()
        chosen = nil
    }

    func setChecked(_ position: Int32, _ checked: Bool) {
        updateReview { RestoreReview.shared.setChecked(rows: $0, position: position, checked: checked) }
    }

    func choose(_ position: Int32, _ index: Int32) {
        updateReview { RestoreReview.shared.choose(rows: $0, position: position, index: index) }
    }

    var idsToWrite: [String] {
        guard case .review(_, let rows) = phase else { return [] }
        return RestoreReview.shared.trackIdsToWrite(rows: rows)
    }

    /// Writes the checked rows to the target; the backup's history records it. Once started, the write and
    /// its history entry finish even if the page closes.
    func create() {
        guard let backup, case .review(let target, let rows) = phase, let dest = chosenDestination(target) else { return }
        let ids = RestoreReview.shared.trackIdsToWrite(rows: rows)
        guard !ids.isEmpty else { return }
        closeSearch()
        withAnimation(Yoin.spatial) { phase = .writing(target, rows: rows) }
        let name = backup.name, description = backup.content.description_, id = backup.id
        let store = store, now = now, progress = progress
        progress?.writing(playlist: name, target: target, count: ids.count)
        Task { [weak self] in
            let write = await PlaylistRestore.write(name: name, description: description, trackIds: ids, to: dest)
            self?.lastWrite = write
            let record = RestoreReview.shared.restoreRecord(targetProvider: target.provider, targetLabel: target.label,
                                                            rows: rows, write: write, now: now())
            store.recordRestore(id, record)
            dest.close()
            progress?.finished(playlist: name, target: target, record: record)
            guard let self else { return }
            if self.chosen?.destination === dest { self.chosen = nil }
            withAnimation(Yoin.spatial) { self.phase = .done(target, record: record) }
        }
    }

    /// Drops the restore under way (a review nothing was written from) and closes the sheet.
    func cancel() {
        if case .writing = phase { return }
        job?.cancel()
        job = nil
        progress?.clear()
        closeSearch()
        release()
        phase = .idle
        withAnimation(Yoin.spatial) { sheetOpen = false }
    }

    /// Drops the review and goes back to the account list, the sheet staying up (Android
    /// `chooseAnotherTarget`, YOI-54: the review sheet has no Cancel, so this is the way to restore elsewhere).
    /// Not while the playlist is being written.
    func chooseAnotherTarget() {
        if case .writing = phase { return }
        job?.cancel()
        job = nil
        progress?.clear()
        closeSearch()
        release()
        interruption = nil
        withAnimation(Yoin.spatial) { phase = .choosing }
    }

    // MARK: Search

    /// Opens the search for the song at [position] on the restore's target, starting from its title and artist.
    func openSearch(_ position: Int32, query: String) {
        withAnimation(Yoin.spatial) { search = Search(position: position, query: query) }
        runSearch(query, debounce: false)
    }

    func runSearch(_ query: String, debounce: Bool = true) {
        guard case .review(let target, _) = phase, let current = search, let dest = chosenDestination(target) else { return }
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        search = Search(position: current.position, query: query, results: current.results, loading: !trimmed.isEmpty)
        searchJob?.cancel()
        guard !trimmed.isEmpty else { return }
        searchJob = Task { [weak self] in
            if debounce { try? await Task.sleep(for: .milliseconds(350)) }
            guard !Task.isCancelled else { return }
            let results = try? await dest.search(trimmed)
            guard !Task.isCancelled, let self, self.search?.position == current.position else { return }
            withAnimation(Yoin.effects) {
                self.search?.results = results ?? []
                self.search?.loading = false
                self.search?.failed = results == nil
            }
        }
    }

    /// [track] becomes the searched row's song, checked; the search closes.
    func pick(_ track: MatchTrack) {
        guard let position = search?.position else { return }
        updateReview { RestoreReview.shared.pick(rows: $0, position: position, track: track) }
        closeSearch()
    }

    func closeSearch() {
        searchJob?.cancel()
        withAnimation(Yoin.spatial) { search = nil }
    }

    private func updateReview(_ change: ([ReviewRow]) -> [ReviewRow]) {
        guard case .review(let target, let rows) = phase else { return }
        withAnimation(Yoin.effects) { phase = .review(target, rows: change(rows)) }
    }
}
