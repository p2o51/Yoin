import SwiftUI
import YoinShared
import os

/// Add to playlist as Spotify's "Saved in" sheet, while it is open (Android
/// `NowPlayingPlaylistPickerController`, YOI-49). Reads the playlists the user can add to and which already
/// hold the song (Saved in, through `PlaylistMembership`), stages the user's toggles in the shared
/// `PlaylistPicks` (the same rules as Android and the Mac), and on dismiss — there is no Cancel or Done —
/// `PlaylistActions.commitPicker` writes them with one summary line and Undo. One song shows checks and the
/// Liked row; several (an album) only add.
@MainActor
@Observable
final class PlaylistPickerSession: Identifiable {
    @ObservationIgnored private let _$observationRegistrar = StoreFirst()
    enum ListState: Equatable { case loading, ready, failed(String) }
    /// What the sheet calls the heart's row: Spotify's Liked Songs, or Favorites (Subsonic's star).
    enum LikedKind { case likedSongs, favorites }

    let id = UUID()
    let entries: [PlaylistEntry]
    var single: Bool { entries.count == 1 }

    private(set) var rows: [String: PlaylistActions.Pick] = [:]
    /// Every row's id in the sheet's order; fixed while the user works, so rows don't move under a finger.
    private(set) var order: [String] = []
    private(set) var list: ListState = .loading
    /// Saved in is still being read for some playlists.
    private(set) var checking = false
    private(set) var picks = PlaylistPicks(holding: [:], staged: [:], creates: [], likedInitial: nil, likedStaged: nil)
    private(set) var sort: PlaylistPickerSort
    var query = "" { didSet { if query != oldValue { interacted = true } } }
    private(set) var likedKind: LikedKind?
    let canCreate: Bool

    /// The song the Liked row is for.
    @ObservationIgnored private(set) var likedTrack: PlayableTrack?
    /// The user has touched the sheet: the order stays as it is.
    @ObservationIgnored private var interacted = false
    @ObservationIgnored var task: Task<Void, Never>?
    /// Its changes were handed to the writer (a dismiss is seen once).
    @ObservationIgnored var committed = false

    /// The order the user last chose, kept for the next sheet (Android `lastSort`).
    private static var lastSort = PlaylistPickerSort.recent

    init(entries: [PlaylistEntry], canCreate: Bool) {
        self.entries = entries
        self.canCreate = canCreate
        sort = Self.lastSort
    }

    // MARK: Staging

    func toggle(_ id: String) { interacted = true; picks = picks.toggle(id: id) }
    func toggleLiked() { interacted = true; picks = picks.toggleLiked() }
    func stageCreate(_ name: String) { interacted = true; picks = picks.stageCreate(name: name); query = "" }
    func unstageCreate(_ name: String) { interacted = true; picks = picks.unstageCreate(name: name) }

    func setSort(_ s: PlaylistPickerSort) {
        Self.lastSort = s
        interacted = true
        sort = s
        order = Self.ordered(rows.values, s)
    }

    func isOn(_ id: String) -> Bool { picks.isOn(id: id) }
    func isPending(_ id: String) -> Bool { picks.isPending(id: id) }

    /// Saved in and the rest, for the query.
    var sections: PickerSections {
        picks.sections(sorted: order.compactMap { rows[$0].map(Self.forOrder) }, query: query)
    }

    /// The staged new playlists the query matches.
    var creates: [String] {
        picks.creates.filter { PlaylistPickerOrder.shared.matches(name: $0, query: query) }
    }

    // MARK: Reading

    /// Reads the playlists and Saved in (and the heart, for one song).
    func load(_ model: AppModel) async {
        let store = model.store
        PlaylistMembership.shared.sync(generation: store.generation)
        async let song: Void = loadLiked(model)
        await loadPlaylists(model)
        await song
    }

    private func loadLiked(_ model: AppModel) async {
        guard single, let entry = entries.first else { return }
        let store = model.store
        let provider = entry.track.id.provider
        let kind: LikedKind
        switch provider {
        case SpotifyMapping.provider where store.spotify != nil: kind = .likedSongs
        case MediaRef.companion.PROVIDER_SUBSONIC where store.client != nil: kind = .favorites
        case "mock" where !store.isReal: kind = .favorites
        default: return
        }
        guard let t = Self.playable(entry, store: store), !SpotifyEpisodes.isEpisode(t) else { return }
        let data = NowPlayingData.shared
        if !data.isHeartKnown(t), let spotify = store.spotify {
            // Liked Songs not read for this song yet: ask Spotify, as Now Playing's heart does.
            let hearts = FavoritesStore.shared
            let token = hearts.readToken(provider: t.provider, songId: t.id)
            if let saved = await spotify.savedStates([t.id])[t.id] {
                hearts.refresh(saved, provider: t.provider, songId: t.id, token: token)
            }
            guard data.isHeartKnown(t) else { return }
        }
        likedTrack = t
        likedKind = kind
        let liked = data.isFavorite(t)
        picks = picks.doCopy(holding: picks.holding, staged: picks.staged, creates: picks.creates,
                             likedInitial: KotlinBoolean(bool: liked), likedStaged: nil)
    }

    /// The song as the engine's queue entry (the heart's key); signed out, a local stand-in.
    static func playable(_ entry: PlaylistEntry, store: LibraryStore) -> PlayableTrack? {
        if let t = store.playable(entry) { return t }
        guard !store.isReal, let blank = URL(string: "about:blank") else { return nil }
        var t = PlayableTrack(id: entry.track.id.rawId, provider: entry.track.id.provider, title: entry.track.title,
                              artist: entry.track.artist ?? "", album: entry.album.title, albumId: nil,
                              durationSec: Double(entry.track.durationSec), streamURL: blank, coverURL: nil)
        t.starred = entry.track.starred
        return t
    }

    private func loadPlaylists(_ model: AppModel) async {
        let actions = PlaylistActions.shared
        let membership = PlaylistMembership.shared
        let store = model.store
        let gen = store.generation
        let read: [PlaylistActions.Pick]
        do {
            read = try await actions.pickerPlaylists(store, library: model.library)
        } catch {
            list = .failed(actions.failureText(error, store: store))
            return
        }
        guard gen == store.generation, !Task.isCancelled else { return }
        var rows: [String: PlaylistActions.Pick] = [:]
        var holding: [String: KotlinBoolean] = [:]
        let target = single ? entries.first?.track.id.rawId : nil
        for p in read {
            var p = p
            if let cached = membership.peek(p) {
                p.updatedAt = cached.contents.latestAddedAt ?? p.updatedAt
                if let target { holding[p.id] = KotlinBoolean(bool: cached.contents.trackIds.contains(target)) }
            }
            rows[p.id] = p
        }
        let stale = membership.stale(read)
        withAnimation(Yoin.spatial) {
            self.rows = rows
            order = Self.ordered(rows.values, sort)
            list = .ready
            checking = !stale.isEmpty
            picks = picks.withHolding(answers: holding)
        }
        guard !stale.isEmpty else { return }
        // The rows in view come first: the scan goes in the order the sheet shows.
        let inOrder = order.compactMap { id in read.first { $0.id == id } }
        await membership.refresh(inOrder, read: { [store] p in
            await PlaylistActions.shared.playlistContents(p, store: store)
        }, onAnswer: { [weak self] p, contents in
            guard let self, let contents, gen == store.generation else { return }
            if var row = self.rows[p.id] {
                row.updatedAt = contents.latestAddedAt ?? row.updatedAt
                self.rows[p.id] = row
            }
            if let target {
                picks = picks.withHolding(answers: [p.id: KotlinBoolean(bool: contents.trackIds.contains(target))])
            }
        })
        guard !Task.isCancelled else { return }
        // A cold scan can only now sort by time: re-order once, unless the user has started.
        withAnimation(Yoin.spatial) {
            checking = false
            if !interacted { order = Self.ordered(self.rows.values, sort) }
        }
    }

    private static func forOrder(_ p: PlaylistActions.Pick) -> PickerPlaylist {
        PickerPlaylist(id: p.id, name: p.name,
                       updatedAtMs: p.updatedAt.map { KotlinLong(longLong: Int64($0.timeIntervalSince1970 * 1000)) },
                       libraryIndex: Int32(p.libraryIndex))
    }

    private static func ordered(_ rows: some Collection<PlaylistActions.Pick>, _ sort: PlaylistPickerSort) -> [String] {
        PlaylistPickerOrder.shared.sort(playlists: rows.map(forOrder), sort: sort).map(\.id)
    }

    // MARK: Words

    nonisolated static func likedName(_ kind: LikedKind?) -> String {
        kind == .likedSongs ? String(localized: "Liked Songs") : String(localized: "Favorites")
    }

    /// "Updated today / yesterday / 3 days ago / last week / in November" (Android `updatedLabel`).
    nonisolated static func updatedLabel(_ at: Date?, now: Date = Date(), calendar: Calendar = .current) -> String? {
        guard let at else { return nil }
        let days = calendar.dateComponents([.day], from: calendar.startOfDay(for: at),
                                           to: calendar.startOfDay(for: now)).day ?? 0
        switch days {
        case ...0: return String(localized: "Updated today")
        case 1: return String(localized: "Updated yesterday")
        case 2..<7: return String(localized: "Updated \(days) days ago")
        case 7..<14: return String(localized: "Updated last week")
        default:
            let month = at.formatted(.dateTime.month(.wide))
            return String(localized: "Updated in \(month)")
        }
    }
}

// MARK: Reads and the commit

extension PlaylistActions {
    /// The playlists the picker can add to, in the service's own order, each with what the picker sorts and
    /// caches by. Also refreshes the Library's playlist rows (Android refetches too).
    func pickerPlaylists(_ store: LibraryStore, library: any MusicLibrary) async throws -> [Pick] {
        let gen = store.generation
        if let spotify = store.spotify {
            let read = try await spotify.writablePlaylists()
            if gen == store.generation { store.patchPlaylists { rows, _ in rows = read.all } }
            return read.writable.enumerated().map { i, p in
                let item = SpotifyMapping.playlistItem(p, me: read.me)
                return Pick(id: p.id, name: item.title, songCount: item.count, palette: item.palette,
                            version: PlaylistMembership.version(snapshot: p.snapshotId, changed: nil, songCount: nil),
                            updatedAt: nil, libraryIndex: i,
                            collaborative: p.collaborative == true && item.ownedByMe != true)
            }
        }
        guard let client = store.client else {
            guard !store.isReal else { return [] }
            return library.libraryItems().filter { $0.kind == .playlist }.enumerated().map { i, p in
                Pick(id: p.id.rawId, name: p.title, songCount: p.count, palette: p.palette, libraryIndex: i)
            }
        }
        let mapping = SubsonicMapping(client: client)
        let all = try await client.getPlaylists()
        if gen == store.generation { store.patchPlaylists { rows, _ in rows = all.map(mapping.playlistItem) } }
        return all.filter(\.canWrite).enumerated().map { i, p in
            let count = p.songCount.map { Int($0.int32Value) }
            return Pick(id: p.id, name: p.name, songCount: count, palette: mapping.palette(coverId: p.coverArtId, letterName: p.name),
                        version: PlaylistMembership.version(snapshot: nil, changed: p.changed, songCount: count),
                        updatedAt: p.changed.flatMap(PlaylistMembership.date), libraryIndex: i)
        }
    }

    func failureText(_ error: Error, store: LibraryStore) -> String {
        store.spotify != nil ? SpotifySource.message(for: error) : ServerSession.message(for: error)
    }

    /// What [pick] holds, read now (Saved in's scan); nil when it can't be read.
    func playlistContents(_ pick: Pick, store: LibraryStore) async -> PlaylistMembership.Contents? {
        do {
            if let spotify = store.spotify { return try await spotify.playlistContents(pick.id) }
            if let client = store.client {
                guard let d = try await client.getPlaylist(id: pick.id) else { return nil }
                return PlaylistMembership.Contents(trackIds: Set(d.entries.map(\.id)), latestAddedAt: nil)
            }
            guard !store.isReal else { return nil }
            await store.loadPlaylist(pick.id)
            guard let page = store.playlist(pick.id) else { return nil }
            return PlaylistMembership.Contents(trackIds: Set(page.entries.map(\.track.id.rawId)), latestAddedAt: nil)
        } catch {
            log.info("saved in: read failed: \(self.failureText(error, store: store), privacy: .public)")
            return nil
        }
    }

    /// One write the dismiss asked for.
    enum PickerEdit: Equatable {
        case add(Pick)
        case remove(Pick)
        case create(String)
        case like(Bool)

        func name(_ liked: PlaylistPickerSession.LikedKind?) -> String {
            switch self {
            case .add(let p), .remove(let p): p.name
            case .create(let n): n
            case .like: PlaylistPickerSession.likedName(liked)
            }
        }
    }

    /// The sheet was dismissed (a swipe, a tap outside, the grabber): writes what was staged, one line with
    /// Undo now and an error per playlist after. Nothing staged: it only closes.
    func commitPicker(_ session: PlaylistPickerSession? = nil) {
        guard let s = session ?? picker, !s.committed else { return }
        s.committed = true
        if picker === s { picker = nil }
        s.task?.cancel()
        let plan = s.picks.plan(order: s.order)
        guard !plan.isEmpty else { return }
        var edits: [PickerEdit] = plan.creates.map { .create($0) }
        edits += plan.adds.compactMap { s.rows[$0].map { .add($0) } }
        edits += plan.removes.compactMap { s.rows[$0].map { .remove($0) } }
        if let like = plan.like?.boolValue, s.likedTrack != nil { edits.append(.like(like)) }
        guard !edits.isEmpty else { return }
        let store = AppModel.shared.store
        let entries = s.entries
        let rawIds = entries.map(\.track.id.rawId)
        let liked = s.likedKind
        let likedTrack = s.likedTrack
        // Saved in shows the change at once (and the next sheet opens with it).
        let membership = PlaylistMembership.shared
        for e in edits {
            if case .add(let p) = e { membership.recordWrite(p.id, added: rawIds) }
            if case .remove(let p) = e { membership.recordWrite(p.id, removed: rawIds) }
        }
        // The heart flips at once, as Now Playing's does (FavoritesStore sends it and rolls back a refusal).
        if case .like(let on)? = edits.last, let t = likedTrack { setHeart(t, on: on) }
        let result = PickerResult()
        serial { [self] in
            for e in edits {
                switch e {
                case .add(let p):
                    if await addNow(entries, to: p.id, store: store) { result.applied.append(e) }
                    else { result.failed.append(e); membership.recordWrite(p.id, removed: rawIds) }
                case .remove(let p):
                    if await removeEveryCopyNow(entries, from: p.id, store: store) { result.applied.append(e) }
                    else { result.failed.append(e); membership.recordWrite(p.id, added: rawIds) }
                case .create(let name):
                    switch await createNow(name, with: entries, store: store) {
                    case .made(let id):
                        result.applied.append(e)
                        result.created[name] = id
                        membership.recordWrite(id, added: rawIds)
                    case .unfilled(let id):
                        result.failed.append(e)
                        result.created[name] = id
                    case .failed: result.failed.append(e)
                    }
                case .like: result.applied.append(e)
                }
            }
            result.done = true
            if let text = Self.failureText(result.failed, created: result.created, liked: liked) { show(text) }
        }
        guard let text = Self.summary(edits, liked: liked) else { return }
        show(text, action: ToastAction(label: String(localized: "Undo")) { [self] in
            undoPicker(result, entries: entries, likedTrack: likedTrack, store: store)
        })
    }

    /// How a dismiss's writes went (filled in by the serial queue; Undo waits for it).
    @MainActor
    final class PickerResult {
        var applied: [PickerEdit] = []
        var failed: [PickerEdit] = []
        /// New playlists' ids by name (made, or made but not filled).
        var created: [String: String] = [:]
        var done = false
    }

    /// Reverses what went through, newest first ("Playlist changes undone"), after the writes have finished.
    private func undoPicker(_ result: PickerResult, entries: [PlaylistEntry], likedTrack: PlayableTrack?,
                            store: LibraryStore) {
        let rawIds = entries.map(\.track.id.rawId)
        let membership = PlaylistMembership.shared
        // The heart goes back at once, like the tap that set it.
        for case .like(let on) in result.applied { if let t = likedTrack { setHeart(t, on: !on) } }
        serial { [self] in
            var notUndone = 0
            let made = result.failed.compactMap { e -> PickerEdit? in
                if case .create(let n) = e, result.created[n] != nil { return e } else { return nil }
            }
            for e in (result.applied + made).reversed() {
                switch e {
                case .add(let p):
                    if await removeEveryCopyNow(entries, from: p.id, store: store) {
                        membership.recordWrite(p.id, removed: rawIds)
                    } else { notUndone += 1 }
                case .remove(let p):
                    if await addNow(entries, to: p.id, store: store) {
                        membership.recordWrite(p.id, added: rawIds)
                    } else { notUndone += 1 }
                case .create(let n):
                    guard let id = result.created[n] else { continue }
                    if await deleteNow(id, store: store) { membership.forget(id) } else { notUndone += 1 }
                case .like: break
                }
            }
            show(notUndone == 0 ? String(localized: "Playlist changes undone")
                                : String(localized: "Some playlist changes couldn't be undone"))
        }
    }

    private func setHeart(_ t: PlayableTrack, on: Bool) {
        let data = NowPlayingData.shared
        guard data.isFavorite(t) != on else { return }
        let model = AppModel.shared
        data.toggleFavorite(t, client: model.session.client, apple: model.store.apple)
    }

    /// The one line after a dismiss (the shared `PlaylistEditSummary`): "Added to X", "… and N more",
    /// "Removed from X", "Updated N playlists". Liked Songs counts as a playlist here.
    nonisolated static func summary(_ edits: [PickerEdit], liked: PlaylistPickerSession.LikedKind?) -> String? {
        var added: [String] = []
        var removed: [String] = []
        for e in edits {
            switch e {
            case .add, .create, .like(true): added.append(e.name(liked))
            case .remove, .like(false): removed.append(e.name(liked))
            }
        }
        switch PlaylistEditSummaryCompanion.shared.of(added: added, removed: removed) {
        case let a as PlaylistEditSummaryAdded:
            return a.more == 0 ? String(localized: "Added to \(a.first)")
                               : String(localized: "Added to \(a.first) and \(Int(a.more)) more")
        case let r as PlaylistEditSummaryRemoved:
            return r.more == 0 ? String(localized: "Removed from \(r.first)")
                               : String(localized: "Removed from \(r.first) and \(Int(r.more)) more")
        case let u as PlaylistEditSummaryUpdated:
            return String(localized: "Updated \(Int(u.count)) playlists")
        default:
            return nil
        }
    }

    /// "Couldn't add to X" for one failure; "Couldn't update X, Y" naming each when several fail.
    nonisolated static func failureText(_ failed: [PickerEdit], created: [String: String],
                                        liked: PlaylistPickerSession.LikedKind?) -> String? {
        guard let first = failed.first else { return nil }
        if failed.count == 1 {
            switch first {
            case .add(let p): return String(localized: "Couldn't add to \(p.name)")
            case .remove(let p): return String(localized: "Couldn't remove from \(p.name)")
            case .create(let n):
                return created[n] != nil ? String(localized: "Created \(n) but couldn't add tracks")
                                         : String(localized: "Couldn't create \"\(n)\"")
            case .like: return nil
            }
        }
        let names = failed.map { $0.name(liked) }.formatted(.list(type: .and, width: .narrow))
        return String(localized: "Couldn't update \(names)")
    }
}
