import SwiftUI
import YoinShared

/// A kept playlist's page for one account (Android InboxPlaylistPageState.Content): what was found there, what wasn't,
/// and how far the looking is.
struct InboxPlaylistPageUI: Equatable {
    struct Found: Hashable, Identifiable {
        var position: Int
        var title: String
        var artist: String
        var album: String
        var match: InboxPlaylistTrackMatch
        var id: Int { position }
        var trackId: String { match.trackId ?? "" }
    }

    struct Missing: Hashable, Identifiable {
        var position: Int
        var title: String
        var artist: String
        /// The song that may be the one meant: a tap takes it.
        var candidate: InboxPlaylistTrackMatch?
        var id: Int { position }
    }

    /// One song's row: found, or as the list came while it is still looked for.
    struct Slab: Hashable, Identifiable {
        var id: Int
        var title: String
        var line: String
        var match: InboxPlaylistTrackMatch?
    }

    /// What the page's rows are, for their springs: which songs are where, whatever is said of each.
    struct Shape: Equatable {
        var found: [Int]
        var missing: [Int]
        var waiting: Bool
    }

    var entry: InboxEntry
    var playlist: InboxPlaylist
    var found: [Found] = []
    var missing: [Missing] = []
    /// The places of the songs taken out by hand.
    var removed: Set<Int> = []
    var checked: Int
    var active: InboxPlaylistProgress?

    var total: Int { playlist.tracks.count }
    var remaining: Int { max(0, total - checked) }
    /// The songs past the cap are there to be asked for.
    var continues: Bool { active == nil && remaining > 0 }
    /// Songs an account may have by now, or that a run never came to; none are looked for just now.
    var refreshable: Bool { active == nil && (!missing.isEmpty || remaining > 0) }
    var shape: Shape { Shape(found: found.map(\.position), missing: missing.map(\.position), waiting: waiting) }
    private var waiting: Bool { found.isEmpty && missing.isEmpty && (active != nil || remaining > 0) }

    init(entry: InboxEntry, playlist: InboxPlaylist, match: InboxPlaylistMatch?, active: InboxPlaylistProgress?) {
        self.entry = entry
        self.playlist = playlist
        self.active = active
        checked = active?.checked ?? match?.checkedCount ?? 0
        let byPosition = match?.byPosition ?? [:]
        for (i, song) in playlist.tracks.enumerated() {
            guard let m = byPosition[i] else { continue }
            if m.isRemoved {
                removed.insert(i)
            } else if m.isPlayable {
                found.append(Found(position: i, title: m.title.flatMap { $0.isEmpty ? nil : $0 } ?? song.title,
                                   artist: m.artist.flatMap { $0.isEmpty ? nil : $0 } ?? song.artist,
                                   album: m.album ?? song.album ?? "", match: m))
            } else if m.isUnmatched {
                let candidate = m.trackId != nil && !(m.title ?? "").isEmpty ? m : nil
                missing.append(Missing(position: i, title: song.title, artist: song.artist, candidate: candidate))
            }
        }
    }

    /// The songs' rows. Nothing said about any of them yet: the list as it came ([waits]), each to turn into the song
    /// found for it.
    func slabs(waits: Bool) -> [Slab] {
        if waiting {
            guard waits else { return [] }
            return playlist.tracks.enumerated().map { Slab(id: $0.offset, title: $0.element.title, line: $0.element.artist) }
        }
        return found.map { row in
            Slab(id: row.position, title: row.title, line: [row.artist, row.album].filter { !$0.isEmpty }.joined(separator: " · "),
                 match: row.match)
        }
    }

    /// How far each song of the list is, in its order: 1 found, a half looked for just now, next to nothing the rest.
    var strip: [CGFloat] {
        let has = Set(found.map(\.position)), lacks = Set(missing.map(\.position))
        return (0..<total).compactMap { position in
            if has.contains(position) { return 1 }
            if lacks.contains(position) { return 0 }
            if removed.contains(position) { return nil }
            if position >= checked { return 0 }
            return active != nil ? 0.5 : nil
        }
    }

    /// A found song's cover: the one the search said, drawn by its own account's server where only that can.
    @MainActor
    static func palette(_ match: InboxPlaylistTrackMatch, profileId: String?, store: LibraryStore, activeId: String?) -> CoverPalette {
        if let demo = InboxDemo.palette(match) { return demo }
        let key = match.trackId ?? ""
        if let art = match.artworkUrl.flatMap(URL.init(string:)) { return AppleMusicMapping.palette(art, key: key) }
        let id = match.coverKey ?? (match.provider == MediaRef.companion.PROVIDER_SUBSONIC ? match.albumId : nil)
        if let id, profileId == activeId, store.mapping != nil { return store.placeholderPalette(coverId: id) }
        return AppleMusicMapping.palette(nil, key: match.albumId ?? key)
    }
}

/// The headline handing its words to the top bar as it scrolls under it.
@MainActor
@Observable
final class InboxTitleHandoff {
    var viewport: CGFloat = 0
    private var top: CGFloat?
    private var height: CGFloat = 1

    func at(_ frame: CGRect) {
        if top != frame.minY { top = frame.minY }
        if height != max(1, frame.height) { height = max(1, frame.height) }
    }
    func leave() { top = nil }

    var progress: CGFloat {
        guard let top else { return 0 }
        return min(1, max(0, (viewport - top) / height))
    }

    struct Arriving: ViewModifier {
        var handoff: InboxTitleHandoff
        func body(content: Content) -> some View {
            let p = handoff.progress
            content.opacity(p).visualEffect { view, box in view.offset(y: (1 - p) * box.size.height / 2) }
        }
    }
}
