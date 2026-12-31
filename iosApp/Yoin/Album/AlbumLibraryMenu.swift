import SwiftUI

/// What the album page's library row says, and does when tapped (Android AlbumLibraryRow).
enum AlbumLibraryRow: Equatable, Sendable {
    /// Not in the library, or not all of it: a tap saves it.
    case save
    /// On its way in; the row only says so.
    case saving
    /// In the library of a service that takes albums out again (Spotify): a tap removes it.
    case remove
    /// In the library of one that doesn't (Apple Music): the row only says so.
    case inLibrary

    var acts: Bool { self == .save || self == .remove }

    var label: String {
        switch self {
        case .save: String(localized: "Save to library")
        case .saving: String(localized: "Saving to library…")
        case .remove: String(localized: "Remove from library")
        case .inLibrary: String(localized: "In library")
        }
    }
}

/// An album's place in the account's library (Android AlbumDetailViewModel.libraryRow and the ▾ menu's row): Spotify's
/// (parity B-F3) flips at once on a tap and flips back with a message when the write fails; Apple Music's (YOI-242,
/// Android ConfirmedAlbumSaves) shows on its way until the library has all of it, since Apple says only later whether
/// it went in, and offers no way out. Read as the album's page bar shows and as the app comes back.
@MainActor
@Observable
final class AlbumLibraryState {
    static let shared = AlbumLibraryState()

    /// Raw Spotify album id → in the library. Absent: not read (the row waits, as Android's does).
    private(set) var saved: [String: Bool] = [:]
    /// Raw Apple Music album id → what the library has of all of it.
    private(set) var membership: [String: LibraryMembership] = [:]
    private var writing: Set<String> = []
    /// Per album, which read is the latest: an older one's answer is dropped.
    @ObservationIgnored private var reads: [String: Int] = [:]
    /// The store generation [saved] was read in: another account's states aren't this one's.
    @ObservationIgnored private var generation: Int?
    @ObservationIgnored private let hearts: FavoritesStore

    init(hearts: FavoritesStore = .shared) { self.hearts = hearts }

    /// Forgets the states read for another account (or source) than [store]'s current one.
    private func follow(_ store: LibraryStore) {
        guard generation != store.generation else { return }
        generation = store.generation
        saved = [:]
        membership = [:]
        writing = []
        reads = [:]
    }

    /// The album's state, asked now: it may have been added or removed in the service's own app a moment ago.
    func load(_ album: Album, store: LibraryStore) async {
        follow(store)
        let id = album.id.rawId
        guard Self.applies(album), !writing.contains(id) else { return }
        let gen = store.generation
        if album.id.provider == AppleMusicMapping.provider {
            guard let apple = store.apple else { return }
            reads[id, default: 0] += 1
            let read = reads[id]
            let tokens = heartTokens(album)
            // A failed read leaves what was known.
            guard let answer = try? await apple.albumInLibrary(id), answer.membership != .unknown,
                  gen == store.generation, read == reads[id], !writing.contains(id) else { return }
            let was = membership[id]
            membership[id] = answer.membership
            keepSongs(album, answer, tokens)
            if let was, was != answer.membership { store.appleLibraryChanged() }
        } else if let spotify = store.spotify, let state = await spotify.isAlbumSaved(id), gen == store.generation,
                  !writing.contains(id) {
            saved[id] = state
        }
    }

    /// The row's tap.
    func act(_ album: Album, store: LibraryStore) {
        follow(store)
        guard row(for: album, store: store)?.acts == true else { return }
        if album.id.provider == AppleMusicMapping.provider { add(album, store: store) } else { toggle(album, store: store) }
    }

    /// Apple Music: the whole album, in one request.
    private func add(_ album: Album, store: LibraryStore) {
        let id = album.id.rawId
        guard let apple = store.apple else { return }
        writing.insert(id)
        reads[id, default: 0] += 1
        let gen = store.generation
        Task {
            var failure: Error?
            do {
                let result = try await apple.saveAlbum(id)
                guard gen == store.generation else { return }
                membership[id] = result
                if result == .added {
                    keepSongs(album, AlbumInLibrary(membership: .added), heartTokens(album))
                    store.appleLibraryChanged()
                }
            } catch {
                guard gen == store.generation else { return }
                failure = error
            }
            writing.remove(id)
            guard let failure else { return }
            PlaylistActions.shared.show(String(localized: "Couldn't save the album"))
            // Some of its songs may have gone in.
            if failure as? AppleMusicAlbumSaves.Failure == .unconfirmed { await load(album, store: store) }
        }
    }

    private func heartTokens(_ album: Album) -> [String: FavoritesStore.ReadToken] {
        var out: [String: FavoritesStore.ReadToken] = [:]
        for track in album.tracks {
            out[track.id.rawId] = hearts.readToken(provider: track.id.provider, songId: track.id.rawId)
        }
        return out
    }

    /// The hearts of the album's songs as the library has them; one tapped since [tokens] knows better.
    private func keepSongs(_ album: Album, _ answer: AlbumInLibrary, _ tokens: [String: FavoritesStore.ReadToken]) {
        withAnimation(Yoin.effects) {
            for track in album.tracks where !AppleMusicMapping.isLibraryId(track.id.rawId) {
                guard let token = tokens[track.id.rawId] else { continue }
                hearts.refresh(answer.membership == .added || answer.songs.contains(track.id.rawId),
                               provider: track.id.provider, songId: track.id.rawId, token: token)
            }
        }
    }

    private func toggle(_ album: Album, store: LibraryStore) {
        let id = album.id.rawId
        guard let spotify = store.spotify, let was = saved[id] else { return }
        let target = !was
        saved[id] = target
        writing.insert(id)
        let gen = store.generation
        Task {
            defer { if gen == generation { writing.remove(id) } }
            do {
                try await spotify.setAlbumSaved(target, album: id)
                guard gen == store.generation else { return }
                // Library › Albums takes the change in place (no whole-list read).
                store.patchSavedAlbum(album, saved: target)
            } catch {
                guard gen == store.generation else { return }
                saved[id] = was
                PlaylistActions.shared.show(target ? String(localized: "Couldn't save the album") : String(localized: "Couldn't remove the album"))
            }
        }
    }

    /// The album's row for [store]'s account: nil until read under it, so a switch never shows (or
    /// acts on) the last account's state before the new read lands (audit 11-15 #72).
    func row(for album: Album, store: LibraryStore) -> AlbumLibraryRow? {
        guard generation == store.generation, Self.applies(album) else { return nil }
        let id = album.id.rawId
        guard album.id.provider == AppleMusicMapping.provider else { return saved[id].map { $0 ? .remove : .save } }
        switch membership[id] {
        case .added: return .inLibrary
        case .pending: return .saving
        case .notAdded: return writing.contains(id) ? .saving : .save
        case .unknown, nil: return writing.contains(id) ? .saving : nil
        }
    }

    nonisolated static func applies(_ album: Album) -> Bool {
        album.id.provider == SpotifyMapping.provider || album.id.provider == AppleMusicMapping.provider
    }

    /// For tests: a known state.
    func set(_ state: Bool?, for rawId: String) { saved[rawId] = state }
}

/// The ▾ menu's row, once the album's state is known.
struct AlbumLibraryMenuButton: View {
    @Environment(AppModel.self) private var model
    var album: Album

    var body: some View {
        if let row = AlbumLibraryState.shared.row(for: album, store: model.store) {
            Button(row.label) { AlbumLibraryState.shared.act(album, store: model.store) }.disabled(!row.acts)
        }
    }
}

extension View {
    /// Asks what the library has of [album] as its page bar shows, and again as the app comes back.
    func readsAlbumLibrary(_ album: Album, store: LibraryStore) -> some View { modifier(AlbumLibraryReader(album: album, store: store)) }
}

private struct AlbumLibraryReader: ViewModifier {
    @Environment(\.scenePhase) private var phase
    let album: Album
    let store: LibraryStore

    func body(content: Content) -> some View {
        content
            .task(id: album.id) { await AlbumLibraryState.shared.load(album, store: store) }
            .onChange(of: phase) { _, now in
                if now == .active { Task { await AlbumLibraryState.shared.load(album, store: store) } }
            }
    }
}
