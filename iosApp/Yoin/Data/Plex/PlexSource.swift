import Foundation
import YoinShared

/// One Plex account as the screens read it: the shared client's answers, through the account's `PlexSession`, as
/// Yoin's own models. What it hands out names covers and songs by `PlexUrls`, never by an address with a token.
@MainActor
final class PlexSource {
    nonisolated static let provider = PlexItemId.companion.PROVIDER

    /// The account's rows (history, notes, ratings) are kept under its server and user, however it is reached.
    nonisolated static func scope(serverId: String, userId: String) -> String { "plex|\(serverId)|\(userId)" }

    let session: PlexSession
    let mapping: SubsonicMapping
    var serverId: String { session.credentials.server.id }
    var profileId: String { session.profileId }
    private var libraryId: String { session.credentials.libraryId }

    init(session: PlexSession) {
        self.session = session
        mapping = .plex(profileId: session.profileId, serverId: session.credentials.server.id)
    }

    // MARK: Library

    func ping() async throws { _ = try await session.call { try await $0.libraries() } }

    func albums(_ order: PlexAlbumOrder, start: Int, size: Int) async throws -> (albums: [Album], next: Int?) {
        let page = try await session.call { [libraryId] in
            try await $0.albums(libraryId: libraryId, order: order, start: Int32(start), size: Int32(size))
        }
        return (page.items.compactMap { $0 as? PlexAlbum }.map(album), page.nextStart.map { Int($0.int32Value) })
    }

    func randomSongs(_ size: Int) async throws -> [PlaylistEntry] {
        let page = try await session.call { [libraryId] in
            try await $0.tracks(libraryId: libraryId, order: .random, start: 0, size: Int32(size))
        }
        return page.items.compactMap { $0 as? PlexTrack }.enumerated().map { entry($1, index: $0) }
    }

    func album(_ id: String) async throws -> Album? {
        try await session.call { c in try await Self.unlessGone { try await c.album(id: id) } }.map(album)
    }

    func artists() async throws -> [LibraryItem] {
        try await session.call { [libraryId] in try await $0.artistIndex(libraryId: libraryId) }
            .flatMap { $0.artists.map(mapping.artistItem) }
    }

    func artist(_ id: String) async throws -> ArtistInfo? {
        try await session.call { c in try await Self.unlessGone { try await c.artist(id: id) } }?.artist
    }

    func track(_ id: String) async throws -> SongInfo? {
        try await session.call { c in try await Self.unlessGone { try await c.track(id: id) } }?.song
    }

    func playlists() async throws -> [LibraryItem] {
        try await session.call { try await $0.playlists() }.map { mapping.playlistItem($0.summary) }
    }

    func playlist(_ id: String) async throws -> PlaylistInfo? {
        guard let p = try await session.call({ c in try await Self.unlessGone { try await c.playlist(id: id) } }) else { return nil }
        var info = mapping.playlist(PlaylistDetail(summary: p.summary, entries: p.tracks.map(\.song)))
        for (i, t) in p.tracks.enumerated() where info.entries.indices.contains(i) { Self.fill(&info.entries[i].track, t) }
        return info
    }

    /// The playlist as the shared models have it, for a backup.
    func playlistDetail(_ id: String) async throws -> PlaylistDetail? {
        try await session.call { c in try await Self.unlessGone { try await c.playlist(id: id) } }
            .map { PlaylistDetail(summary: $0.summary, entries: $0.tracks.map(\.song)) }
    }

    // MARK: Search

    /// Plex's search takes how many of each kind, not from where: a next page asks for the ones already there too.
    static let searchPage = 20
    static let searchMax = 200

    struct Found {
        var artists: [LibraryItem]
        var albums: [Album]
        var songs: [PlaylistEntry]
        var more: Set<SearchKind>
    }

    func search(_ query: String, limit: Int = PlexSource.searchPage) async throws -> Found {
        let limit = min(limit, Self.searchMax)
        let r = try await session.call { [libraryId] in
            try await $0.search(query: query, libraryId: libraryId, limit: Int32(limit))
        }
        var more: Set<SearchKind> = []
        if limit < Self.searchMax {
            if r.moreArtists { more.insert(.artists) }
            if r.moreAlbums { more.insert(.albums) }
            if r.moreTracks { more.insert(.songs) }
        }
        return Found(artists: r.artists.map { mapping.artistItem($0.artist) }, albums: r.albums.map(album),
                     songs: r.tracks.enumerated().map { entry($1, index: $0) }, more: more)
    }

    // MARK: Words, ratings, plays

    func lyrics(_ id: String) async throws -> YoinShared.Lyrics? {
        try await session.call { c in try await Self.unlessGone { try await c.lyrics(trackId: id) } }
    }

    /// Yoin's 0–10 as it is (Plex keeps half stars); nil takes the rating away.
    func rate(_ id: String, _ score: Double?) async throws {
        try await session.call { try await $0.rate(id: id, score: score.map { KotlinFloat(float: Float($0)) }) }
    }

    /// Plex counts every call as one play, dated when it is told: never sent twice for a lost answer.
    func scrobble(_ id: String) async throws {
        try await session.call(repeatable: false) { try await $0.scrobble(trackId: id) }
    }

    // MARK: Models

    private func album(_ a: PlexAlbum) -> Album {
        var out = mapping.album(a.album)
        out.rating = Self.rating(a.rating)
        for (i, t) in a.tracks.enumerated() where out.tracks.indices.contains(i) { Self.fill(&out.tracks[i], t) }
        return out
    }

    private func entry(_ t: PlexTrack, index: Int) -> PlaylistEntry {
        var out = mapping.entry(t.song, index: index)
        Self.fill(&out.track, t)
        return out
    }

    /// What Plex says more exactly than the shared song does.
    private static func fill(_ track: inout Track, _ t: PlexTrack) {
        track.rating = rating(t.rating)
        track.sizeBytes = t.song.size?.int64Value
        // Its name doesn't say what is in an .m4a.
        if let codec = SongFormat.codec(mime: t.song.contentType) { track.suffix = codec }
    }

    /// Plex's own score, not the whole stars the shared song carries.
    static func rating(_ r: KotlinFloat?) -> Double? { r.map { (Double($0.floatValue) * 10).rounded() / 10 } }

    private static func unlessGone<T>(_ read: @MainActor () async throws -> T?) async throws -> T? {
        do {
            return try await read()
        } catch {
            if PlexError(error)?.kind == .notFound { return nil }
            throw error
        }
    }
}

extension SubsonicMapping {
    /// Plex's items come as the same neutral models as a Subsonic server's; only their covers are named differently.
    static func plex(profileId: String, serverId: String) -> SubsonicMapping {
        SubsonicMapping(coverURL: { path in
            PlexUrls.cover(profileId: profileId, serverId: serverId, coverArtId: path, sizePx: coverSize)
        })
    }
}
