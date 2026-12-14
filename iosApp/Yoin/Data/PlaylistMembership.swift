import Foundation

/// What each of the user's playlists holds, for Add to playlist's Saved in group and its Recent sort
/// (Android `PlaylistMembershipIndex`, YOI-49), kept for the app's life so the sheet opens with its checks.
///
/// No service says which playlists hold a song, so the sheet reads the playlists: only when it opens,
/// [maxConcurrent] at a time and at most [maxPlaylists] per open, and caches each answer under the
/// playlist's version (Spotify's `snapshot_id`, which changes with every edit; Subsonic's `changed` with its
/// song count). An entry whose version still matches is trusted and not read again; one that doesn't is
/// shown while it is read again, and the sheet says it is still checking. Writes made through the sheet are
/// laid over the entry at once ([recordWrite]) and drop its version, so the next open reads it again.
///
/// Android keys the cache by account; here it is cleared when the library's account changes
/// (`LibraryStore.generation`), which also covers a sign-out.
@MainActor
final class PlaylistMembership {
    static let shared = PlaylistMembership()

    /// What one playlist holds: its songs' raw ids, and when the newest was added where the service
    /// says (Spotify `added_at`). [complete]: every entry was read (a long playlist stops at the cap).
    struct Contents: Equatable, Sendable {
        var trackIds: Set<String>
        var latestAddedAt: Date?
        var complete: Bool = true
    }

    /// A cached answer: [fresh] when it is for the playlist's current version.
    struct Cached: Equatable {
        var contents: Contents
        var fresh: Bool
    }

    static let maxConcurrent = 4
    static let maxPlaylists = 200

    private var entries: [String: (version: String?, contents: Contents)] = [:]
    private var generation: Int?

    /// Drops everything when [generation] (the library's account) moved on.
    func sync(generation: Int) {
        if self.generation != generation {
            entries = [:]
            self.generation = generation
        }
    }

    func peek(_ pick: PlaylistActions.Pick) -> Cached? {
        guard let e = entries[pick.id] else { return nil }
        return Cached(contents: e.contents, fresh: pick.version != nil && e.version == pick.version)
    }

    /// The playlists among [picks] to read again, in their order, at most [maxPlaylists].
    func stale(_ picks: [PlaylistActions.Pick]) -> [PlaylistActions.Pick] {
        Array(picks.filter { peek($0)?.fresh != true }.prefix(Self.maxPlaylists))
    }

    /// Reads every stale playlist among [picks] (in their order, so the rows on screen come first),
    /// [maxConcurrent] at a time, and reports each answer through [onAnswer] as it lands (nil:
    /// unreadable, the old entry stays).
    func refresh(_ picks: [PlaylistActions.Pick],
                 read: @escaping @Sendable @MainActor (PlaylistActions.Pick) async -> Contents?,
                 onAnswer: @escaping @MainActor (PlaylistActions.Pick, Contents?) -> Void) async {
        let due = stale(picks)
        guard !due.isEmpty else { return }
        let gen = generation
        // [maxConcurrent] lanes on the main actor, each taking the next playlist in order as it frees up.
        let cursor = Cursor()
        let lanes = (0..<min(Self.maxConcurrent, due.count)).map { _ in
            Task { @MainActor [weak self] in
                while !Task.isCancelled, cursor.next < due.count {
                    let pick = due[cursor.next]
                    cursor.next += 1
                    let answer = await read(pick)
                    guard !Task.isCancelled, let self else { return }
                    if let answer, gen == self.generation { self.entries[pick.id] = (pick.version, answer) }
                    onAnswer(pick, answer)
                }
            }
        }
        await withTaskCancellationHandler {
            for lane in lanes { await lane.value }
        } onCancel: {
            for lane in lanes { lane.cancel() }
        }
    }

    @MainActor private final class Cursor { var next = 0 }

    /// Lays a write over the cached entry: [added] raw song ids went in (now: the playlist moves to the top
    /// of Recent), [removed] came out. The entry loses its version, so the next open reads it again.
    func recordWrite(_ playlistId: String, added: [String] = [], removed: [String] = [], now: Date = Date()) {
        var c = entries[playlistId]?.contents ?? Contents(trackIds: [], latestAddedAt: nil, complete: false)
        c.trackIds.subtract(removed)
        c.trackIds.formUnion(added)
        if !added.isEmpty { c.latestAddedAt = now }
        entries[playlistId] = (nil, c)
    }

    /// Forgets [playlistId] (a playlist the sheet made, then undone).
    func forget(_ playlistId: String) { entries[playlistId] = nil }

    /// The version a cached answer is kept under: Spotify's `snapshot_id`, else `changed` + song count.
    nonisolated static func version(snapshot: String?, changed: String?, songCount: Int?) -> String? {
        if let s = snapshot, !s.isEmpty { return s }
        if let c = changed, !c.isEmpty { return "\(c)#\(songCount.map(String.init) ?? "")" }
        return nil
    }

    /// ISO-8601 with or without fractions.
    nonisolated static func date(_ iso: String) -> Date? {
        let plain = ISO8601DateFormatter()
        if let d = plain.date(from: iso) { return d }
        let fractional = ISO8601DateFormatter()
        fractional.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return fractional.date(from: iso)
    }
}
