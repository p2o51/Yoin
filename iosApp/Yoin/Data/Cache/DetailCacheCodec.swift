import Foundation

/// What the detail cache stores of the UI models (Android `DetailCacheDtos`):
/// plain values, covers as their storage key only. A Subsonic cover is its
/// cover id, never its signed URL (that carries the token); it is signed
/// again with the client of the day when read back. An Apple Music cover is
/// its artwork URL, which carries nothing secret. Palettes are not stored:
/// they are the placeholder hashed from the cover, rebuilt the same way.
enum DetailCacheDTO {
    /// What [Album.marks] says on a page written with the explicit marks and the known-kind flag.
    static let marksVersion = 1

    /// A stored album page from before the marks (Android detail cache format 2, PR #343): it still paints
    /// (it may be an offline album's), but is read again now instead of being served as fresh for a week.
    static func marksOutdated(_ a: Album) -> Bool { (a.marks ?? 0) < marksVersion }

    /// An artist page whose releases were stored before the marks.
    static func marksOutdated(_ p: ArtistPage) -> Bool { p.releases.contains(where: marksOutdated) }

    struct Track: Codable, Sendable, Equatable {
        var provider: String
        var id: String
        var number: Int
        var title: String
        var durationSec: Int
        var rating: Double?
        var artist: String?
        var starred: Bool
        var playCount: Int?
        var disc: Int?
        var bitRateKbps: Int?
        /// The format and audio facts (quality tag, volume leveling); absent in pages cached before them.
        var suffix: String? = nil
        var trackGainDb: Double? = nil
        var albumGainDb: Double? = nil
        var trackPeak: Double? = nil
        var albumPeak: Double? = nil
        var samplingRate: Int? = nil
        var bitDepth: Int? = nil
        var channelCount: Int? = nil
        /// Apple lists it but doesn't stream it (Track.notStreamed); nil = false, and in pages cached before it.
        var notStreamed: Bool? = nil
        /// The Explicit / Clean mark by its stored name (Track.contentRating); nil = unknown, and in pages
        /// cached before it.
        var contentRating: String? = nil
        /// The song's artist page and its several credited artists (Track.artistId / credits); absent in pages
        /// cached before them (the album header then links the album's own artist id alone).
        var artistId: String? = nil
        var credits: [Credit]? = nil
        /// The file's size (Track.sizeBytes, Plex); absent for the others.
        var sizeBytes: Int64? = nil
    }

    /// An [ArtistCredit] on disk: the name and its page's raw id, if any (Android ArtistCreditDto).
    struct Credit: Codable, Sendable, Equatable {
        var name: String
        var id: String?
    }

    struct Album: Codable, Sendable, Equatable {
        var provider: String
        var id: String
        var title: String
        var artist: String
        var year: Int
        var cover: String?
        var tracks: [Track]
        var rating: Double?
        var kind: String
        var artistId: String?
        var starred: Bool
        var playCount: Int?
        var created: String?
        var songCount: Int?
        var durationSec: Int?
        var genre: String?
        /// The release's version tag (Album.version); absent in pages stored before it.
        var version: String? = nil
        /// Album About's service facts (Album.recordLabels / releaseDate / originalReleaseDate /
        /// editorialNotes); absent in pages stored before them.
        var recordLabels: [String]? = nil
        var releaseDate: String? = nil
        var originalReleaseDate: String? = nil
        var editorialNotes: String? = nil
        /// The Explicit / Clean mark by its stored name (Album.contentRating); nil = unknown.
        var contentRating: String? = nil
        /// The service didn't say what kind [kind] is (Album.kindKnown false); nil = known, as every page
        /// stored before it read.
        var kindUnknown: Bool? = nil
        /// Every credited artist with its page (Album.artistCredits); absent in pages stored before it.
        var artistCredits: [Credit]? = nil
        /// Set on pages written since the explicit marks (Android detail cache format 2): a page without it
        /// paints, then is read again at once ([DetailCacheDTO.marksOutdated]).
        var marks: Int? = nil
    }

    struct Entry: Codable, Sendable, Equatable {
        var album: Album
        var track: Track
    }

    struct Playlist: Codable, Sendable, Equatable {
        var provider: String
        var id: String
        var title: String
        var owner: String
        var isPublic: Bool?
        var description: String?
        var cover: String?
        var entries: [Entry]
        /// Spotify's write metadata (PlaylistInfo); absent in pages stored before it.
        var ownedByMe: Bool? = nil
        var collaborative: Bool? = nil
        var snapshotId: String? = nil
        var positions: [Int]? = nil
        var canWrite: Bool? = nil
        /// Spotify wouldn't hand over the songs, and how many it says there are (absent in older pages).
        var tracksUnavailable: Bool? = nil
        var songCount: Int? = nil
    }

    struct ArtistPage: Codable, Sendable, Equatable {
        var provider: String
        var id: String
        var name: String
        var starred: Bool
        var cover: String?
        var releases: [Album]
        var mostPlayed: [Entry]
    }

    struct Item: Codable, Sendable, Equatable {
        var provider: String
        var id: String
        var kind: String
        var title: String
        var subtitle: String
        var cover: String?
        var album: Album?
        var count: Int?
        /// Playlists' owner fields; absent in rows stored before By You read them.
        var owner: String? = nil
        var ownedByMe: Bool? = nil
        /// A playlist's library date; absent in rows stored before Recently added dated playlists.
        var addedAt: String? = nil
    }

    struct Home: Codable, Sendable, Equatable {
        var recent: [Album]
        var frequent: [Album]
        var newest: [Album]
        var highest: [Album]
        var random: [Album]
        var recentTracks: [Entry]
        /// Jump Back In's song pool; absent in rows stored before it.
        var trackPool: [Entry]? = nil
    }
}

/// The id a server knows a cover by, out of the address made from it: what is stored, since an address may carry a
/// credential or name the server as it was reached that day.
enum ServerCover {
    static func id(in url: URL) -> String? {
        if PlexUrls.owner(of: url) != nil { return PlexUrls.picture(of: url)?.path }
        return URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.first { $0.name == "id" }?.value
    }
}

/// UI models ⇄ [DetailCacheDTO] for one source: how a cover is kept and
/// how its palette comes back.
struct DetailCacheCodec {
    /// A palette from a stored cover key; [seed] stands in for a missing cover.
    var palette: (_ cover: String?, _ seed: String) -> CoverPalette
    var coverKey: (CoverPalette) -> String?

    /// Subsonic and Plex: the cover's id on the server, made an address again by today's account.
    static func subsonic(_ mapping: SubsonicMapping) -> DetailCacheCodec {
        DetailCacheCodec(
            palette: { cover, _ in mapping.palette(coverId: cover) },
            coverKey: { p in p.cover.flatMap { ServerCover.id(in: $0.url) } })
    }

    /// Apple Music: the artwork URL as it is.
    static var appleMusic: DetailCacheCodec { DetailCacheCodec(
        palette: { cover, seed in AppleMusicMapping.palette(cover.flatMap(URL.init(string:)), key: seed) },
        coverKey: { $0.cover?.url.absoluteString }) }

    // MARK: Out

    func dto(_ t: Track) -> DetailCacheDTO.Track {
        .init(provider: t.id.provider, id: t.id.rawId, number: t.number, title: t.title, durationSec: t.durationSec,
              rating: t.rating, artist: t.artist, starred: t.starred, playCount: t.playCount, disc: t.disc,
              bitRateKbps: t.bitRateKbps, suffix: t.suffix, trackGainDb: t.audio?.trackGainDb,
              albumGainDb: t.audio?.albumGainDb, trackPeak: t.audio?.trackPeak, albumPeak: t.audio?.albumPeak,
              samplingRate: t.audio?.samplingRate, bitDepth: t.audio?.bitDepth, channelCount: t.audio?.channelCount,
              notStreamed: t.notStreamed ? true : nil, contentRating: t.contentRating?.rawValue,
              artistId: t.artistId, credits: t.credits.isEmpty ? nil : t.credits.map { .init(name: $0.name, id: $0.id) },
              sizeBytes: t.sizeBytes)
    }

    func dto(_ a: Album) -> DetailCacheDTO.Album {
        .init(provider: a.id.provider, id: a.id.rawId, title: a.title, artist: a.artist, year: a.year,
              cover: coverKey(a.palette), tracks: a.tracks.map(dto), rating: a.rating, kind: a.kind.rawValue,
              artistId: a.artistId, starred: a.starred, playCount: a.playCount, created: a.created,
              songCount: a.songCount, durationSec: a.durationSec, genre: a.genre, version: a.version,
              recordLabels: a.recordLabels.isEmpty ? nil : a.recordLabels, releaseDate: a.releaseDate,
              originalReleaseDate: a.originalReleaseDate, editorialNotes: a.editorialNotes,
              contentRating: a.contentRating?.rawValue, kindUnknown: a.kindKnown ? nil : true,
              artistCredits: a.artistCredits.isEmpty ? nil : a.artistCredits.map { .init(name: $0.name, id: $0.id) },
              marks: DetailCacheDTO.marksVersion)
    }

    func dtoAlbums(_ a: [Album]) -> [DetailCacheDTO.Album] { a.map(dto) }

    func dto(_ e: PlaylistEntry) -> DetailCacheDTO.Entry { .init(album: dto(e.album), track: dto(e.track)) }

    func dto(_ p: PlaylistInfo) -> DetailCacheDTO.Playlist {
        .init(provider: p.id.provider, id: p.id.rawId, title: p.title, owner: p.owner, isPublic: p.isPublic,
              description: p.description, cover: coverKey(p.palette), entries: p.entries.map(dto),
              ownedByMe: p.ownedByMe, collaborative: p.collaborative ? true : nil, snapshotId: p.snapshotId,
              positions: p.positions, canWrite: p.canWrite, tracksUnavailable: p.tracksUnavailable ? true : nil,
              songCount: p.songCount)
    }

    func dto(_ a: ArtistPage) -> DetailCacheDTO.ArtistPage {
        .init(provider: a.id.provider, id: a.id.rawId, name: a.name, starred: a.starred, cover: coverKey(a.palette),
              releases: a.releases.map(dto), mostPlayed: a.mostPlayed.map(dto))
    }

    func dto(_ i: LibraryItem) -> DetailCacheDTO.Item {
        let kind = switch i.kind { case .album: "album"; case .artist: "artist"; case .playlist: "playlist" }
        return .init(provider: i.id.provider, id: i.id.rawId, kind: kind, title: i.title, subtitle: i.subtitle,
                     cover: coverKey(i.palette), album: i.album.map(dto), count: i.count, owner: i.owner,
                     ownedByMe: i.ownedByMe, addedAt: i.addedAt)
    }

    func dto(_ h: LibraryStore.HomeLists) -> DetailCacheDTO.Home {
        .init(recent: h.recent.map(dto), frequent: h.frequent.map(dto), newest: h.newest.map(dto),
              highest: h.highest.map(dto), random: h.random.map(dto), recentTracks: h.recentTracks.map(dto),
              trackPool: h.trackPool.map(dto))
    }

    // MARK: In

    func track(_ t: DetailCacheDTO.Track) -> Track {
        Track(id: MediaId(provider: t.provider, rawId: t.id), number: t.number, title: t.title,
              durationSec: t.durationSec, rating: t.rating, artist: t.artist, starred: t.starred,
              playCount: t.playCount, disc: t.disc, bitRateKbps: t.bitRateKbps,
              credits: (t.credits ?? []).map { ArtistCredit(name: $0.name, id: $0.id) }, suffix: t.suffix,
              audio: Self.audio(t), notStreamed: t.notStreamed == true,
              contentRating: t.contentRating.flatMap(ExplicitRating.init(rawValue:)), artistId: t.artistId,
              sizeBytes: t.sizeBytes)
    }

    static func audio(_ t: DetailCacheDTO.Track) -> TrackAudio? {
        let a = TrackAudio(trackGainDb: t.trackGainDb, albumGainDb: t.albumGainDb, trackPeak: t.trackPeak,
                           albumPeak: t.albumPeak, samplingRate: t.samplingRate, bitDepth: t.bitDepth,
                           channelCount: t.channelCount)
        return a == TrackAudio() ? nil : a
    }

    func album(_ a: DetailCacheDTO.Album) -> Album {
        Album(id: MediaId(provider: a.provider, rawId: a.id), title: a.title, artist: a.artist, year: a.year,
              palette: palette(a.cover, a.id), tracks: a.tracks.map(track), rating: a.rating,
              kind: ReleaseKind(rawValue: a.kind) ?? .album, kindKnown: a.kindUnknown != true,
              artistId: a.artistId, starred: a.starred,
              playCount: a.playCount, created: a.created, songCount: a.songCount, durationSec: a.durationSec,
              genre: a.genre, version: a.version, recordLabels: a.recordLabels ?? [], releaseDate: a.releaseDate,
              originalReleaseDate: a.originalReleaseDate, editorialNotes: a.editorialNotes,
              contentRating: a.contentRating.flatMap(ExplicitRating.init(rawValue:)),
              artistCredits: (a.artistCredits ?? []).map { ArtistCredit(name: $0.name, id: $0.id) })
    }

    func entry(_ e: DetailCacheDTO.Entry) -> PlaylistEntry { PlaylistEntry(album: album(e.album), track: track(e.track)) }

    /// A playlist's palette carries its name, for its letter cover.
    private func playlistPalette(_ cover: String?, _ id: String, _ name: String) -> CoverPalette {
        var p = palette(cover, id)
        p.letterName = name
        return p
    }

    func playlist(_ p: DetailCacheDTO.Playlist) -> PlaylistInfo {
        PlaylistInfo(id: MediaId(provider: p.provider, rawId: p.id), title: p.title, owner: p.owner,
                     isPublic: p.isPublic, description: p.description, palette: playlistPalette(p.cover, p.id, p.title),
                     entries: p.entries.map(entry), tracksUnavailable: p.tracksUnavailable ?? false,
                     songCount: p.songCount, ownedByMe: p.ownedByMe, collaborative: p.collaborative ?? false,
                     snapshotId: p.snapshotId, positions: p.positions, canWrite: p.canWrite)
    }

    func artistPage(_ a: DetailCacheDTO.ArtistPage) -> ArtistPage {
        ArtistPage(id: MediaId(provider: a.provider, rawId: a.id), name: a.name, starred: a.starred,
                   palette: palette(a.cover, a.id), releases: a.releases.map(album), mostPlayed: a.mostPlayed.map(entry))
    }

    func item(_ i: DetailCacheDTO.Item) -> LibraryItem {
        let kind: LibraryItem.Kind = switch i.kind { case "artist": .artist; case "playlist": .playlist; default: .album }
        return LibraryItem(id: MediaId(provider: i.provider, rawId: i.id), kind: kind, title: i.title,
                           subtitle: i.subtitle,
                           palette: kind == .playlist ? playlistPalette(i.cover, i.id, i.title) : palette(i.cover, i.id), album: i.album.map(album),
                           count: i.count, owner: i.owner, ownedByMe: i.ownedByMe, addedAt: i.addedAt)
    }

    func home(_ h: DetailCacheDTO.Home) -> LibraryStore.HomeLists {
        LibraryStore.HomeLists(recent: h.recent.map(album), frequent: h.frequent.map(album), newest: h.newest.map(album),
                               highest: h.highest.map(album), random: h.random.map(album),
                               recentTracks: h.recentTracks.map(entry),
                               trackPool: (h.trackPool ?? h.recentTracks).map(entry))
    }
}
