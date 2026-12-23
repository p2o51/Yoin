import Foundation
import YoinShared
import SwiftUI

/// Apple Music API resources (the JSON `MusicDataRequest` answers) → plain
/// values → the Swift UI models. No MusicKit here, so it all unit-tests.
///
/// Identity follows Android (`AppleMusicSong.toTrack`, `AppleMusicSource`):
/// a song, album, artist or playlist is its CATALOG id when it has one, and
/// `library:<library id>` only when it has none (an import, a user playlist).
/// So a library row and the same song found in search are one track for
/// ratings and notes.
enum AppleMusicJSON {
    typealias Object = [String: Any]

    static func object(_ data: Data) -> Object? {
        (try? JSONSerialization.jsonObject(with: data)) as? Object
    }

    /// A response's top-level `data` array.
    static func resources(_ root: Object?) -> [Object] { root?["data"] as? [Object] ?? [] }

    /// `next` of a paged response (a path such as `/v1/me/library/albums?offset=100`).
    static func next(_ root: Object?) -> String? { root?["next"] as? String }

    static func attributes(_ r: Object) -> Object { r["attributes"] as? Object ?? [:] }

    /// The related resources, when the request included that relationship.
    static func related(_ r: Object, _ name: String) -> [Object]? {
        ((r["relationships"] as? Object)?[name] as? Object)?["data"] as? [Object]
    }

    static func relatedNext(_ r: Object, _ name: String) -> String? {
        ((r["relationships"] as? Object)?[name] as? Object)?["next"] as? String
    }

    /// A `views` entry (`top-songs`) of a catalog artist.
    static func view(_ r: Object, _ name: String) -> [Object]? {
        ((r["views"] as? Object)?[name] as? Object)?["data"] as? [Object]
    }

    static func string(_ o: Object?, _ key: String) -> String? {
        guard let s = o?[key] as? String else { return nil }
        let t = s.trimmingCharacters(in: .whitespacesAndNewlines)
        return t.isEmpty ? nil : t
    }

    static func int(_ o: Object?, _ key: String) -> Int? {
        if let n = o?[key] as? NSNumber { return n.intValue }
        if let s = o?[key] as? String { return Int(s) }
        return nil
    }

    static func bool(_ o: Object?, _ key: String) -> Bool { (o?[key] as? NSNumber)?.boolValue ?? false }

    /// A flag of the resource's own when it has the key, else its catalog resource's; nil when neither says
    /// (Android `appleReleaseType`'s `flag`).
    static func flag(_ own: Object, _ catalog: Object?, _ key: String) -> Bool? {
        own[key] != nil ? (own[key] as? NSNumber)?.boolValue : (catalog?[key] as? NSNumber)?.boolValue
    }
}

// MARK: - Plain values

struct AMSong: Hashable, Sendable {
    var resourceId: String
    var libraryId: String?
    var catalogId: String?
    var title: String
    var artist: String
    var album: String
    /// The album's UI raw id (catalog id, or `library:` id).
    var albumId: String?
    var artistId: String?
    /// Each artist, when the song has several and the response names them (else empty).
    var credits: [ArtistCredit] = []
    var durationMs: Int?
    var trackNumber: Int?
    var disc: Int?
    var artwork: URL?
    var genre: String?
    var releaseDate: String?
    /// The song's ISRC, upper case: a catalog song's own, or its library entry's catalog version's
    /// (Android AppleMusicSong.isrc). nil where Apple names none (an import).
    var isrc: String? = nil
    /// Apple lists the song but won't stream it (Android AppleMusicSong.catalogUnavailable): see [Track.notStreamed].
    var catalogUnavailable: Bool = false
    /// `contentRating` ("explicit" / "clean"); a library song without one takes its catalog song's.
    var contentRating: ExplicitRating? = nil

    /// Catalog id, else `library:<id>` (Android `Track.id`).
    var rawId: String { catalogId ?? AppleMusicMapping.libraryPrefix + resourceId }
    /// In the library with no catalog song: an upload or a song the store no longer sells.
    var isImport: Bool { libraryId != nil && catalogId == nil }
}

struct AMAlbum: Hashable, Sendable {
    var resourceId: String
    var isLibrary: Bool
    var catalogId: String?
    var title: String
    var artist: String
    var artistId: String?
    var artwork: URL?
    var releaseDate: String?
    var dateAdded: String?
    var trackCount: Int?
    /// `isSingle` / `isCompilation`: the resource's own when it has them, else its catalog album's; nil when
    /// neither says (a library album without its catalog album).
    var isSingle: Bool?
    var isCompilation: Bool?
    var genre: String?
    var tracks: [AMSong]
    /// `recordLabel` (the catalog album's for a library album): the credits line's label.
    var recordLabel: String? = nil
    /// `editorialNotes` as plain text (`standard`, else `short`; the catalog album's for a library album).
    var editorialNotes: String? = nil
    /// `contentRating` ("explicit" / "clean"); a library album without one takes its catalog album's.
    var contentRating: ExplicitRating? = nil
    /// Each artist of the `artists` relationship, when there are several and the response names them ("JAY-Z
    /// & Kanye West" is two pages; Android appleArtistCredits); a lone artist is [artistId].
    var credits: [ArtistCredit] = []

    var rawId: String { catalogId ?? AppleMusicMapping.libraryPrefix + resourceId }
}

struct AMArtist: Hashable, Sendable {
    var resourceId: String
    var isLibrary: Bool
    var catalogId: String?
    var name: String
    var artwork: URL?
    var genre: String? = nil

    var rawId: String { catalogId ?? AppleMusicMapping.libraryPrefix + resourceId }
}

struct AMPlaylist: Hashable, Sendable {
    var resourceId: String
    var isLibrary: Bool
    var name: String
    var curator: String?
    var description: String?
    var artwork: URL?
    var trackCount: Int?
    /// A library playlist the user can edit (Apple's `canEdit`): theirs. Apple names no owner, and its
    /// Purchased and Favorites Mix aren't editable (Android ownedByMe). nil: a catalog playlist.
    var canEdit: Bool? = nil
    /// A library playlist's `dateAdded` (ISO-8601): when it joined the library.
    var dateAdded: String? = nil

    /// Playlists keep their own id: a library playlist is the user's (`library:p.…`).
    var rawId: String { isLibrary ? AppleMusicMapping.libraryPrefix + resourceId : resourceId }
}

// MARK: - Mapping

enum AppleMusicMapping {
    static let provider = "applemusic"
    static let libraryPrefix = "library:"
    static let coverSize = 600
    /// Queue entries carry this scheme instead of a stream URL; the Apple Music
    /// output plays them through ApplicationMusicPlayer.
    static let streamScheme = "applemusic"

    // MARK: Scalars

    /// An artwork template (`…/{w}x{h}bb.jpg`) at [size] px; only http(s) URLs
    /// (the cover cache fetches with URLSession).
    static func artworkURL(_ template: String?, size: Int = coverSize) -> URL? {
        guard let template else { return nil }
        let s = template.replacingOccurrences(of: "{w}", with: String(size))
            .replacingOccurrences(of: "{h}", with: String(size))
            .replacingOccurrences(of: "{f}", with: "jpg")
        guard let url = URL(string: s), let scheme = url.scheme?.lowercased(),
              scheme == "https" || scheme == "http" else { return nil }
        return url
    }

    /// "2019-05-24" / "2019" → 2019; 0 when unknown.
    /// A library album's date (Android AppleMusicSource, 2026-11-24): its own, unless it has none or only the year;
    /// then its catalog album's more precise date of the same year (a different year is another version: the
    /// library's own stays). A catalog album passes its own date through.
    static func libraryReleaseDate(_ own: String?, catalog: String?) -> String? {
        let mine = ReleaseDateISO.parse(own)
        guard let theirs = ReleaseDateISO.parse(catalog) else { return own }
        guard let mine else { return catalog }
        let yearOnly = mine.count == 4
        guard yearOnly, theirs.count > mine.count, theirs.hasPrefix(mine) else { return own }
        return catalog
    }

    static func year(_ releaseDate: String?) -> Int {
        guard let releaseDate, releaseDate.count >= 4 else { return 0 }
        return Int(releaseDate.prefix(4)) ?? 0
    }

    /// Apple has no release-type field: `isCompilation`, `isSingle`, or the " - EP" / " - Single" Apple ends the
    /// name with (:shared's rule, Android `appleReleaseType`); nil when nothing says. The title is the name
    /// without that suffix for an EP or a single, which show the kind instead (owner 2026-11-26).
    static func release(title: String, isSingle: Bool?, isCompilation: Bool?) -> (ReleaseKind?, String) {
        let kind = ReleaseMarks.appleMusicKind(name: title, isCompilation: isCompilation, isSingle: isSingle)
        return (kind, ReleaseMarks.nameWithoutKindSuffix(title, kind))
    }

    /// The first genre that says something ("Music" is every song's).
    static func genre(_ names: [String]?) -> String? {
        names?.first { $0 != "Music" && !$0.isEmpty }
    }

    /// The album id in a catalog song's web URL (`…/album/name/1440857781?i=1440857786`).
    static func albumId(fromSongURL raw: String?) -> String? {
        guard let raw, let c = URLComponents(string: raw), c.path.contains("/album/") else { return nil }
        let last = c.path.split(separator: "/").last.map(String.init)
        return last.flatMap { $0.allSatisfy(\.isNumber) ? $0 : nil }
    }

    static func isLibraryId(_ rawId: String) -> Bool { rawId.hasPrefix(libraryPrefix) }

    static func resourceId(_ rawId: String) -> String {
        isLibraryId(rawId) ? String(rawId.dropFirst(libraryPrefix.count)) : rawId
    }

    /// A catalog song id is all digits.
    static func isCatalogSongId(_ rawId: String) -> Bool { !rawId.isEmpty && rawId.allSatisfy(\.isNumber) }

    static func streamURL(rawId: String) -> URL {
        var c = URLComponents()
        c.scheme = streamScheme
        c.host = "song"
        c.path = "/" + rawId
        return c.url ?? URL(string: "\(streamScheme)://song/unknown")!
    }

    static func rawId(fromStreamURL url: URL) -> String? {
        guard url.scheme == streamScheme else { return nil }
        let p = url.path
        return p.count > 1 ? String(p.dropFirst()) : nil
    }

    static func palette(_ artwork: URL?, key: String, letterName: String? = nil) -> CoverPalette {
        let ref = artwork.map(CoverRef.init(url:))
        let (a, b, c) = SubsonicMapping.placeholder(ref?.key ?? key)
        return CoverPalette(a: a, b: b, c: c, cover: ref, letterName: letterName)
    }

    // MARK: JSON → plain

    static func song(_ r: AppleMusicJSON.Object) -> AMSong? {
        guard let id = r["id"] as? String, let type = r["type"] as? String,
              type == "songs" || type == "library-songs" else { return nil }
        let a = AppleMusicJSON.attributes(r)
        let isLibrary = type == "library-songs"
        let play = a["playParams"] as? AppleMusicJSON.Object
        // There only when the request included it, and then empty when Apple has no catalog song.
        let catalogRelationship = AppleMusicJSON.related(r, "catalog")
        let catalog = catalogRelationship?.first
        let catalogId: String? = isLibrary
            ? (catalog?["id"] as? String ?? AppleMusicJSON.string(play, "catalogId"))
            : id
        let album = AppleMusicJSON.related(r, "albums")?.first
            ?? catalog.flatMap { AppleMusicJSON.related($0, "albums")?.first }
        let artist = AppleMusicJSON.related(r, "artists")?.first
            ?? catalog.flatMap { AppleMusicJSON.related($0, "artists")?.first }
        let catalogAttributes = catalog.map(AppleMusicJSON.attributes)
        return AMSong(
            resourceId: id,
            libraryId: isLibrary ? id : nil,
            catalogId: catalogId.flatMap { isCatalogSongId($0) ? $0 : nil },
            title: AppleMusicJSON.string(a, "name") ?? "",
            artist: AppleMusicJSON.string(a, "artistName") ?? "",
            album: AppleMusicJSON.string(a, "albumName") ?? "",
            albumId: album.flatMap(relatedRawId)
                ?? albumId(fromSongURL: AppleMusicJSON.string(a, "url") ?? AppleMusicJSON.string(catalogAttributes, "url")),
            artistId: artist.flatMap(relatedRawId),
            credits: credits(AppleMusicJSON.related(r, "artists") ?? catalog.flatMap { AppleMusicJSON.related($0, "artists") }),
            durationMs: AppleMusicJSON.int(a, "durationInMillis"),
            trackNumber: AppleMusicJSON.int(a, "trackNumber"),
            disc: AppleMusicJSON.int(a, "discNumber"),
            artwork: artworkURL(AppleMusicJSON.string(a["artwork"] as? AppleMusicJSON.Object, "url")
                ?? AppleMusicJSON.string(catalogAttributes?["artwork"] as? AppleMusicJSON.Object, "url")),
            genre: genre(a["genreNames"] as? [String]),
            releaseDate: AppleMusicJSON.string(a, "releaseDate"),
            isrc: isrc(AppleMusicJSON.string(a, "isrc") ?? AppleMusicJSON.string(catalogAttributes, "isrc")),
            // A library song whose catalog song is gone (the relationship answered empty, but it still names
            // a catalog id; an import names none and stays an import), or a catalog song Apple won't stream.
            catalogUnavailable: isLibrary && catalogRelationship?.isEmpty == true
                && catalogId.map(isCatalogSongId) == true
                || (isLibrary ? catalog : r).map(isUnreleased) == true,
            contentRating: ReleaseMarks.appleMusic(AppleMusicJSON.string(a, "contentRating"))
                ?? ReleaseMarks.appleMusic(AppleMusicJSON.string(catalogAttributes, "contentRating")))
    }

    /// A catalog song Apple lists but won't stream yet: an album's pre-release tracks, or one the storefront
    /// holds back. Apple sends its full attributes (`url`, the page it would open) with no `playParams` (and no
    /// length). MusicKit leaves such an id out of a queue without a word (Android), so it is kept out. A
    /// resource without its attributes says nothing either way (Android AppleMusicSong.isUnreleased).
    static func isUnreleased(_ song: AppleMusicJSON.Object) -> Bool {
        guard let attributes = song["attributes"] as? AppleMusicJSON.Object else { return false }
        return AppleMusicJSON.string(attributes, "url") != nil && attributes["playParams"] == nil
    }

    /// An ISRC as the backups and lookups spell it: trimmed, upper case; nil when blank.
    static func isrc(_ raw: String?) -> String? {
        let code = raw?.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() ?? ""
        return code.isEmpty ? nil : code
    }

    /// Codes per `filter[isrc]` request (Android ISRC_BATCH).
    static let isrcBatch = 25

    /// [isrcs] as lookups go out: trimmed, upper case, well-formed ones only (two letters, three
    /// letters or digits, seven digits), each once, [isrcBatch] to a request (Android catalogSongsByIsrc).
    static func isrcBatches(_ isrcs: [String]) -> [[String]] {
        var seen = Set<String>()
        let codes = isrcs.compactMap(isrc).filter { $0.wholeMatch(of: /[A-Z]{2}[A-Z0-9]{3}[0-9]{7}/) != nil && seen.insert($0).inserted }
        return stride(from: 0, to: codes.count, by: isrcBatch).map { Array(codes[$0..<min($0 + isrcBatch, codes.count)]) }
    }

    /// One batch's answer by ISRC: every song kept (one code can name an album's and a compilation's), keyed
    /// by the song's own code; a song naming a code not asked for is left out.
    static func groupByIsrc(_ songs: [AMSong], batch: [String]) -> [String: [AMSong]] {
        var found: [String: [AMSong]] = [:]
        for s in songs {
            guard let code = s.isrc, batch.contains(code) else { continue }
            found[code, default: []].append(s)
        }
        return found
    }

    /// The song's artists one by one: only when there are several and each resource names itself.
    static func credits(_ artists: [AppleMusicJSON.Object]?) -> [ArtistCredit] {
        let named = (artists ?? []).compactMap { r -> ArtistCredit? in
            guard let name = AppleMusicJSON.string(AppleMusicJSON.attributes(r), "name"), !name.isEmpty else { return nil }
            return ArtistCredit(name: name, id: relatedRawId(r))
        }
        return named.count > 1 && named.count == artists?.count ? named : []
    }

    /// A related resource's UI raw id (`library:` for library types).
    static func relatedRawId(_ r: AppleMusicJSON.Object) -> String? {
        guard let id = r["id"] as? String else { return nil }
        return (r["type"] as? String)?.hasPrefix("library-") == true ? libraryPrefix + id : id
    }

    static func album(_ r: AppleMusicJSON.Object) -> AMAlbum? {
        guard let id = r["id"] as? String, let type = r["type"] as? String,
              type == "albums" || type == "library-albums" else { return nil }
        let a = AppleMusicJSON.attributes(r)
        let isLibrary = type == "library-albums"
        let catalog = AppleMusicJSON.related(r, "catalog")?.first
        let catalogAttributes = catalog.map(AppleMusicJSON.attributes)
        let play = a["playParams"] as? AppleMusicJSON.Object
        let catalogId = isLibrary ? (catalog?["id"] as? String ?? AppleMusicJSON.string(play, "catalogId")) : id
        let tracks = (AppleMusicJSON.related(r, "tracks") ?? []).compactMap(song)
        return AMAlbum(
            resourceId: id,
            isLibrary: isLibrary,
            catalogId: catalogId.flatMap { isCatalogSongId($0) ? $0 : nil },
            title: AppleMusicJSON.string(a, "name") ?? AppleMusicJSON.string(catalogAttributes, "name") ?? "",
            artist: AppleMusicJSON.string(a, "artistName") ?? "",
            artistId: AppleMusicJSON.related(r, "artists")?.first.flatMap(relatedRawId),
            artwork: artworkURL(AppleMusicJSON.string(a["artwork"] as? AppleMusicJSON.Object, "url")
                ?? AppleMusicJSON.string(catalogAttributes?["artwork"] as? AppleMusicJSON.Object, "url")),
            releaseDate: libraryReleaseDate(AppleMusicJSON.string(a, "releaseDate"),
                                            catalog: AppleMusicJSON.string(catalogAttributes, "releaseDate")),
            dateAdded: AppleMusicJSON.string(a, "dateAdded"),
            trackCount: AppleMusicJSON.int(a, "trackCount"),
            isSingle: AppleMusicJSON.flag(a, catalogAttributes, "isSingle"),
            isCompilation: AppleMusicJSON.flag(a, catalogAttributes, "isCompilation"),
            genre: genre((a["genreNames"] ?? catalogAttributes?["genreNames"]) as? [String]),
            tracks: tracks,
            recordLabel: AppleMusicJSON.string(a, "recordLabel") ?? AppleMusicJSON.string(catalogAttributes, "recordLabel"),
            // A catalog album's default attributes carry Apple's notes; a library album has them only through
            // its catalog relationship (Android appleEditorialNotes).
            editorialNotes: editorialNotes(a["editorialNotes"] as? AppleMusicJSON.Object)
                ?? editorialNotes(catalogAttributes?["editorialNotes"] as? AppleMusicJSON.Object),
            // A library album without its own rating takes its catalog album's, like the genre (Android).
            contentRating: ReleaseMarks.appleMusic(AppleMusicJSON.string(a, "contentRating"))
                ?? ReleaseMarks.appleMusic(AppleMusicJSON.string(catalogAttributes, "contentRating")),
            credits: credits(AppleMusicJSON.related(r, "artists")))
    }

    /// Apple's `editorialNotes` as plain text: `standard`, else `short`; nil when neither has words (the rule and
    /// the HTML stripping are :shared's, so iOS reads the same notes as Android).
    static func editorialNotes(_ notes: AppleMusicJSON.Object?) -> String? {
        guard let notes else { return nil }
        return YoinAlbumAbout.shared.editorialNotes(standard: notes["standard"] as? String,
                                                    short: notes["short"] as? String)
    }

    static func artist(_ r: AppleMusicJSON.Object) -> AMArtist? {
        guard let id = r["id"] as? String, let type = r["type"] as? String,
              type == "artists" || type == "library-artists" else { return nil }
        let a = AppleMusicJSON.attributes(r)
        let isLibrary = type == "library-artists"
        let catalog = AppleMusicJSON.related(r, "catalog")?.first
        let catalogAttributes = catalog.map(AppleMusicJSON.attributes)
        let artistGenres = (a["genreNames"] ?? catalogAttributes?["genreNames"]) as? [String]
        let joinedGenre = artistGenres?.map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }.joined(separator: ", ")
        return AMArtist(
            resourceId: id, isLibrary: isLibrary,
            catalogId: isLibrary ? catalog?["id"] as? String : id,
            name: AppleMusicJSON.string(a, "name") ?? "",
            artwork: artworkURL(AppleMusicJSON.string(a["artwork"] as? AppleMusicJSON.Object, "url")
                ?? AppleMusicJSON.string(catalogAttributes?["artwork"] as? AppleMusicJSON.Object, "url")),
            genre: joinedGenre?.isEmpty == false ? joinedGenre : nil)
    }

    static func playlist(_ r: AppleMusicJSON.Object) -> AMPlaylist? {
        guard let id = r["id"] as? String, let type = r["type"] as? String,
              type == "playlists" || type == "library-playlists" else { return nil }
        let a = AppleMusicJSON.attributes(r)
        let description = a["description"] as? AppleMusicJSON.Object
        return AMPlaylist(
            resourceId: id, isLibrary: type == "library-playlists",
            name: AppleMusicJSON.string(a, "name") ?? "",
            curator: AppleMusicJSON.string(a, "curatorName"),
            description: AppleMusicJSON.string(description, "standard") ?? AppleMusicJSON.string(description, "short"),
            artwork: artworkURL(AppleMusicJSON.string(a["artwork"] as? AppleMusicJSON.Object, "url")),
            trackCount: AppleMusicJSON.int(a, "trackCount"),
            canEdit: type == "library-playlists" ? a["canEdit"] as? Bool : nil,
            dateAdded: type == "library-playlists" ? AppleMusicJSON.string(a, "dateAdded") : nil)
    }

    // MARK: Plain → UI

    static func track(_ s: AMSong, index: Int = 0, albumArtist: String? = nil) -> Track {
        Track(id: MediaId(provider: provider, rawId: s.rawId),
              number: s.trackNumber ?? index + 1,
              title: s.title,
              durationSec: (s.durationMs ?? 0) / 1000,
              rating: nil,
              artist: s.artist == albumArtist ? nil : s.artist,
              disc: s.disc,
              credits: s.credits,
              notStreamed: s.catalogUnavailable,
              contentRating: s.contentRating,
              artistId: s.artistId)
    }

    static func album(_ a: AMAlbum) -> Album {
        let (kind, title) = release(title: a.title, isSingle: a.isSingle, isCompilation: a.isCompilation)
        let tracks = uniqueById(a.tracks).enumerated().map { i, s in track(s, index: i, albumArtist: a.artist) }
        return Album(id: MediaId(provider: provider, rawId: a.rawId),
                     title: title,
                     artist: a.artist,
                     year: year(a.releaseDate),
                     palette: palette(a.artwork, key: a.rawId),
                     tracks: tracks,
                     rating: nil,
                     kind: kind ?? .album,
                     kindKnown: kind != nil,
                     artistId: a.artistId,
                     created: a.dateAdded,
                     songCount: a.trackCount,
                     durationSec: tracks.isEmpty ? nil : tracks.map(\.durationSec).reduce(0, +),
                     genre: a.genre,
                     recordLabels: a.recordLabel.map { [$0] } ?? [],
                     releaseDate: ReleaseDateISO.parse(a.releaseDate),
                     editorialNotes: a.editorialNotes,
                     contentRating: a.contentRating,
                     artistCredits: a.credits)
    }

    /// A loose song's album as far as the song knows it: no tracks, its own cover.
    /// Its name without Apple's " - Single" / " - EP" (owner 2026-11-27), the kind read from that suffix as the shared
    /// rule reads it; with neither, the kind stays unknown.
    static func albumOf(_ s: AMSong) -> Album {
        let (kind, title) = release(title: s.album, isSingle: nil, isCompilation: nil)
        return Album(id: MediaId(provider: provider, rawId: s.albumId ?? "song:\(s.rawId)"),
              title: title,
              artist: s.artist,
              year: year(s.releaseDate),
              palette: palette(s.artwork, key: s.albumId ?? s.rawId),
              tracks: [],
              kind: kind ?? .album,
              kindKnown: kind != nil,
              artistId: s.artistId,
              genre: s.genre)
    }

    static func entry(_ s: AMSong, index: Int = 0) -> PlaylistEntry {
        PlaylistEntry(album: albumOf(s), track: track(s, index: index))
    }

    static func entries(_ songs: [AMSong]) -> [PlaylistEntry] {
        uniqueById(songs).enumerated().map { entry($1, index: $0) }
    }

    static func albumItem(_ a: Album) -> LibraryItem {
        LibraryItem(id: a.id, kind: .album, title: a.title, subtitle: String(localized: "Album · \(a.artist)"), palette: a.palette, album: a)
    }

    static func artistItem(_ a: AMArtist) -> LibraryItem {
        LibraryItem(id: MediaId(provider: provider, rawId: a.rawId), kind: .artist, title: a.name,
                    subtitle: String(localized: "Artist"), palette: palette(a.artwork, key: a.rawId))
    }

    static func playlistItem(_ p: AMPlaylist) -> LibraryItem {
        LibraryItem(id: MediaId(provider: provider, rawId: p.rawId), kind: .playlist, title: p.name,
                    subtitle: p.trackCount.map { "Playlist · \($0) songs" } ?? "Playlist",
                    palette: palette(p.artwork, key: p.rawId, letterName: p.name), count: p.trackCount, ownedByMe: p.canEdit,
                    addedAt: p.dateAdded)
    }

    static func playlist(_ p: AMPlaylist, songs: [AMSong]) -> PlaylistInfo {
        PlaylistInfo(id: MediaId(provider: provider, rawId: p.rawId), title: p.name,
                     owner: p.curator ?? "", isPublic: nil, description: p.description,
                     palette: palette(p.artwork, key: p.rawId, letterName: p.name), entries: entries(songs))
    }

    /// Releases newest first; Most Played = Apple's top songs (top 5).
    static func artistPage(_ a: AMArtist, albums: [Album], topSongs: [AMSong]) -> ArtistPage {
        // Newest first by date (a day sorts before a bare year inside that year), then by title: the explicit /
        // clean twins collapse keeps each row in its place, so the list must be in date order (tablet 11-30).
        let releases = uniqueById(albums).sorted {
            ($0.year, $0.releaseDate ?? "", $0.title) > ($1.year, $1.releaseDate ?? "", $1.title)
        }
        return ArtistPage(id: MediaId(provider: provider, rawId: a.rawId), name: a.name, starred: false,
                          palette: a.artwork != nil ? palette(a.artwork, key: a.rawId)
                              : releases.first?.palette ?? palette(nil, key: a.rawId),
                          releases: releases, mostPlayed: Array(entries(topSongs).prefix(5)))
    }

    /// Two library songs can stand for one catalog song: one row per id, so
    /// list keys never collide (Android dedupes the same way).
    static func uniqueById(_ songs: [AMSong]) -> [AMSong] {
        var seen = Set<String>()
        return songs.filter { seen.insert($0.rawId).inserted }
    }

    static func uniqueById(_ albums: [Album]) -> [Album] {
        var seen = Set<MediaId>()
        return albums.filter { seen.insert($0.id).inserted }
    }

    // MARK: Lists

    /// The albums in a mixed list (recently played, heavy rotation, recently added).
    static func albums(in resources: [AppleMusicJSON.Object]) -> [Album] {
        uniqueById(resources.compactMap(album).map(album))
    }

    // MARK: Made For You & Metadata (0.6.5)

    /// Apple's prefix for Made For You personal mixes (Favorites Mix, New Music Mix, Chill Mix…).
    static let personalMixPrefix = "pl.pm-"

    /// Personal mixes (`pl.pm-*`) from `/v1/me/recommendations` groups in Apple's order.
    /// Bare mixes without attributes keep an empty title so `AppleMusicSource.madeForYou` hydrates them.
    static func madeForYouMixes(in groups: [AppleMusicJSON.Object]) -> [LibraryItem] {
        var seen = Set<String>()
        var mixes: [LibraryItem] = []
        for group in groups {
            for resource in AppleMusicJSON.related(group, "contents") ?? [] {
                guard (resource["type"] as? String) == "playlists",
                      let id = resource["id"] as? String,
                      id.hasPrefix(personalMixPrefix),
                      let mix = madeForYouMix(resource),
                      seen.insert(mix.id.rawId).inserted else { continue }
                mixes.append(mix)
            }
        }
        return mixes
    }

    static func madeForYouMix(_ resource: AppleMusicJSON.Object) -> LibraryItem? {
        guard let id = resource["id"] as? String, !id.isEmpty else { return nil }
        let a = AppleMusicJSON.attributes(resource)
        let description = a["description"] as? AppleMusicJSON.Object
        let title = AppleMusicJSON.string(a, "name")?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let subtitle = AppleMusicJSON.string(description, "short")
            ?? AppleMusicJSON.string(description, "standard")
            ?? AppleMusicJSON.string(a, "curatorName")
            ?? String(localized: "Apple Music")
        let art = artworkURL(AppleMusicJSON.string(a["artwork"] as? AppleMusicJSON.Object, "url"))
        return LibraryItem(id: MediaId(provider: provider, rawId: id), kind: .playlist, title: title,
                           subtitle: subtitle, palette: palette(art, key: id, letterName: title),
                           count: AppleMusicJSON.int(a, "trackCount"), ownedByMe: false)
    }

    static func alternateName(_ resource: AppleMusicJSON.Object) -> (title: String, artist: String)? {
        let a = AppleMusicJSON.attributes(resource)
        let title = AppleMusicJSON.string(a, "name")?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let artist = AppleMusicJSON.string(a, "artistName")?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !title.isEmpty, !artist.isEmpty else { return nil }
        return (title: title, artist: artist)
    }

    static func songLinks(_ resource: AppleMusicJSON.Object) -> (albumId: String?, artistId: String?, artistName: String?) {
        let a = AppleMusicJSON.attributes(resource)
        let catalog = AppleMusicJSON.related(resource, "catalog")?.first
        let catalogAttributes = catalog.map(AppleMusicJSON.attributes)
        let album = AppleMusicJSON.related(resource, "albums")?.first
            ?? catalog.flatMap { AppleMusicJSON.related($0, "albums")?.first }
        let artist = AppleMusicJSON.related(resource, "artists")?.first
            ?? catalog.flatMap { AppleMusicJSON.related($0, "artists")?.first }
        let albumId = album.flatMap(relatedRawId)
            ?? albumId(fromSongURL: AppleMusicJSON.string(a, "url") ?? AppleMusicJSON.string(catalogAttributes, "url"))
        let artistId = artist.flatMap(relatedRawId)
        let rawArtistName = artist.flatMap { AppleMusicJSON.string(AppleMusicJSON.attributes($0), "name") }
            ?? AppleMusicJSON.string(a, "artistName")
            ?? catalogAttributes.flatMap { AppleMusicJSON.string($0, "artistName") }
        let artistName = rawArtistName?.trimmingCharacters(in: .whitespacesAndNewlines)
        return (albumId: albumId,
                artistId: artistId,
                artistName: artistName?.isEmpty == true ? nil : artistName)
    }
}

/// Shared status-code protocol so MusicKit errors and test stubs report HTTP failures uniformly.
protocol HTTPStatusError: Error {
    var httpStatus: Int { get }
}

/// Bounded least-recently-used cache preserving cached `nil` optionals as `.some(nil)`.
struct BoundedLRU<Key: Hashable, Value> {
    let capacity: Int
    private var storage: [Key: Value] = [:]
    private var order: [Key] = []

    init(capacity: Int = 256) {
        self.capacity = max(0, capacity)
    }

    mutating func value(forKey key: Key) -> Value? {
        guard let entry = storage[key] else { return nil }
        if let idx = order.firstIndex(of: key) {
            order.remove(at: idx)
            order.append(key)
        }
        return entry
    }

    mutating func insert(_ value: Value, forKey key: Key) {
        guard capacity > 0 else { return }
        storage[key] = value
        if let idx = order.firstIndex(of: key) {
            order.remove(at: idx)
        } else if order.count >= capacity {
            let evicted = order.removeFirst()
            storage.removeValue(forKey: evicted)
        }
        order.append(key)
    }

    mutating func removeAll() {
        storage.removeAll()
        order.removeAll()
    }

    var count: Int { storage.count }

    func contains(_ key: Key) -> Bool { storage.index(forKey: key) != nil }
}

extension BoundedLRU: Sendable where Key: Sendable, Value: Sendable {}
