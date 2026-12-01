import Foundation
import YoinShared

/// Ranked [SearchResultSet] for a cross-service link search plus optional All-page Top Result pin.
struct OpenInSearchRanking {
    var results: SearchResultSet
    var pinnedBest: YoinSearchBestMatch? = nil
    var relevantKeys: [String] = []
}

/// Derives clean search keywords and ranks Catalog / Library Search results from resolved
/// metadata or link URLs (Android OpenInMatcher, docs/open-in-yoin.md).
enum OpenInMatcher {
    private static let albumTitleFloor = 0.6
    private static let artistFloor = 0.5
    private static let artistMatchFloor = 0.7
    private static let pinTitleFloor = 0.75
    private static let pinNameFloor = 0.8

    /// The link's track as the matcher reads it.
    private static func sourceTrack(_ m: MusicLinkMetadata) -> MatchTrack {
        MatchTrack(id: "openin:link", title: m.title, artist: m.artist, album: m.album,
                   durationSec: m.durationSec.map { KotlinInt(int: Int32($0)) }, isrc: m.isrc)
    }

    /// Readable keywords derived from [m] when a pasted URL or cross-service link is turned into a Search query.
    static func searchKeyword(_ m: MusicLinkMetadata?) -> String? {
        guard let m else { return nil }
        let title = m.title?.trimmingCharacters(in: .whitespacesAndNewlines)
        let artist = m.artist?.trimmingCharacters(in: .whitespacesAndNewlines)
        switch m.kind {
        case .track:
            let stripped = TrackMatcher.shared.searchQuery(track: sourceTrack(m))
            return stripped ?? (title?.isEmpty == false ? title : nil)
        case .album:
            let parts = [title, artist].compactMap { $0?.isEmpty == false ? $0 : nil }
            return parts.isEmpty ? nil : parts.joined(separator: " ")
        case .artist, .playlist, .shortLink:
            return title?.isEmpty == false ? title : nil
        }
    }

    /// Ranks the matching section of [results] against [metadata] via `TrackMatcher.shared` so exact
    /// matches sit at the top of catalog results and pin as Top Result instead of being folded under covers.
    @MainActor
    static func rankResults(metadata: MusicLinkMetadata?, results: SearchResultSet) -> OpenInSearchRanking {
        guard let metadata else { return OpenInSearchRanking(results: results) }
        switch metadata.kind {
        case .track: return rankTracks(metadata, results: results)
        case .album: return rankAlbums(metadata, results: results)
        case .artist: return rankArtists(metadata, results: results)
        case .playlist: return rankPlaylists(metadata, results: results)
        case .shortLink: return OpenInSearchRanking(results: results)
        }
    }

    @MainActor
    private static func rankTracks(_ metadata: MusicLinkMetadata, results: SearchResultSet) -> OpenInSearchRanking {
        guard !results.tracks.isEmpty, let sourceTitle = metadata.title, !sourceTitle.isEmpty else {
            return OpenInSearchRanking(results: results)
        }
        let matcher = TrackMatcher.shared
        let source = sourceTrack(metadata)
        struct Scored {
            let item: (Album, Track)
            let index: Int
            let sameVersion: Bool
            let score: Double
        }
        let scored = results.tracks.enumerated().map { index, pair in
            let (album, track) = pair
            let candidate = MatchTrack(
                id: "\(track.id.provider):\(track.id.rawId)",
                title: track.title,
                artist: track.artist ?? album.artist,
                album: album.title,
                durationSec: track.durationSec > 0 ? KotlinInt(int: Int32(track.durationSec)) : nil,
                isrc: nil
            )
            let s = matcher.score(source: source, candidate: candidate)
            let sameVer = matcher.sameVersion(a: sourceTitle, b: track.title)
            return Scored(item: pair, index: index, sameVersion: sameVer, score: s)
        }
        let ordered = scored.sorted { a, b in
            let aMatched = a.score > 0
            let bMatched = b.score > 0
            if aMatched != bMatched { return aMatched }
            if aMatched && a.sameVersion != b.sameVersion { return a.sameVersion }
            if a.score != b.score { return a.score > b.score }
            return a.index < b.index
        }
        let relevant = ordered.filter { $0.score > 0 }
            .map { "song:\($0.item.1.id.provider):\($0.item.1.id.rawId)" }
        let pinBest = ordered.first.map { $0.score >= matcher.AMBIGUOUS_SCORE } ?? false
        var next = results
        next.tracks = ordered.map(\.item)
        return OpenInSearchRanking(
            results: next,
            pinnedBest: pinBest ? YoinSearchBestMatch(kind: .song, index: 0) : nil,
            relevantKeys: relevant
        )
    }

    @MainActor
    private static func rankAlbums(_ metadata: MusicLinkMetadata, results: SearchResultSet) -> OpenInSearchRanking {
        guard let title = metadata.title?.trimmingCharacters(in: .whitespacesAndNewlines), !title.isEmpty,
              !results.albums.isEmpty else {
            return OpenInSearchRanking(results: results)
        }
        let matcher = TrackMatcher.shared
        let hasArtist = !(metadata.artist?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        struct Scored {
            let item: Album
            let index: Int
            let matched: Bool
            let sameVersion: Bool
            let titleScore: Double
            let score: Double
        }
        let scored = results.albums.enumerated().map { index, album in
            let tScore = matcher.titleSimilarity(a: title, b: album.title)
            let aScore = hasArtist ? matcher.artistSimilarity(a: metadata.artist, b: album.artist) : 0.5
            let matched = tScore >= albumTitleFloor && aScore >= artistFloor
            let sameVer = matcher.sameVersion(a: title, b: album.title)
            let combined = matched ? (tScore * 0.65 + aScore * 0.35) : 0
            return Scored(item: album, index: index, matched: matched, sameVersion: sameVer,
                          titleScore: tScore, score: combined)
        }
        let ordered = scored.sorted { a, b in
            if a.matched != b.matched { return a.matched }
            if a.matched && a.sameVersion != b.sameVersion { return a.sameVersion }
            if a.score != b.score { return a.score > b.score }
            return a.index < b.index
        }
        let relevant = ordered.filter(\.matched).map { "album:\($0.item.id.provider):\($0.item.id.rawId)" }
        let pinBest = ordered.first.map { $0.matched && $0.titleScore >= pinTitleFloor } ?? false
        var next = results
        next.albums = ordered.map(\.item)
        return OpenInSearchRanking(
            results: next,
            pinnedBest: pinBest ? YoinSearchBestMatch(kind: .album, index: 0) : nil,
            relevantKeys: relevant
        )
    }

    @MainActor
    private static func rankArtists(_ metadata: MusicLinkMetadata, results: SearchResultSet) -> OpenInSearchRanking {
        guard let name = metadata.title?.trimmingCharacters(in: .whitespacesAndNewlines), !name.isEmpty,
              !results.artists.isEmpty else {
            return OpenInSearchRanking(results: results)
        }
        let matcher = TrackMatcher.shared
        struct Scored {
            let item: SearchView.ArtistHit
            let index: Int
            let score: Double
        }
        let scored = results.artists.enumerated().map { index, artist in
            let s = matcher.artistSimilarity(a: name, b: artist.name)
            return Scored(item: artist, index: index, score: s >= artistMatchFloor ? s : 0)
        }
        let ordered = scored.sorted { a, b in
            if a.score != b.score { return a.score > b.score }
            return a.index < b.index
        }
        let relevant = ordered.filter { $0.score > 0 }.map { "artist:\($0.item.id.provider):\($0.item.id.rawId)" }
        let pinBest = ordered.first.map { $0.score >= pinNameFloor } ?? false
        var next = results
        next.artists = ordered.map(\.item)
        return OpenInSearchRanking(
            results: next,
            pinnedBest: pinBest ? YoinSearchBestMatch(kind: .artist, index: 0) : nil,
            relevantKeys: relevant
        )
    }

    @MainActor
    private static func rankPlaylists(_ metadata: MusicLinkMetadata, results: SearchResultSet) -> OpenInSearchRanking {
        guard let name = metadata.title?.trimmingCharacters(in: .whitespacesAndNewlines), !name.isEmpty,
              !results.playlists.isEmpty else {
            return OpenInSearchRanking(results: results)
        }
        let matcher = TrackMatcher.shared
        let hasOwner = !(metadata.artist?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        struct Scored {
            let item: LibraryItem
            let index: Int
            let matched: Bool
            let score: Double
        }
        let scored = results.playlists.enumerated().map { index, playlist in
            let tScore = matcher.titleSimilarity(a: name, b: playlist.title)
            let oScore = hasOwner ? matcher.artistSimilarity(a: metadata.artist, b: playlist.owner) : 0.5
            let matched = tScore >= artistMatchFloor
            let combined = matched ? (tScore * 0.75 + oScore * 0.25) : 0
            return Scored(item: playlist, index: index, matched: matched, score: combined)
        }
        let ordered = scored.sorted { a, b in
            if a.matched != b.matched { return a.matched }
            if a.score != b.score { return a.score > b.score }
            return a.index < b.index
        }
        let relevant = ordered.filter(\.matched).map { "playlist:\($0.item.id.provider):\($0.item.id.rawId)" }
        let pinBest = ordered.first.map { $0.matched && $0.score >= pinNameFloor } ?? false
        var next = results
        next.playlists = ordered.map(\.item)
        return OpenInSearchRanking(
            results: next,
            pinnedBest: pinBest ? YoinSearchBestMatch(kind: .playlist, index: 0) : nil,
            relevantKeys: relevant
        )
    }

    /// Offline keyword fallback from a URL slug when metadata lookup yields nothing.
    static func offlineKeyword(for link: OpenInLink) -> String? {
        let segments = pathSegments(link.url)
        let rawSlug: String?
        switch link.service {
        case .appleMusic:
            let kindSegments: Set<String> = ["album", "song", "artist", "playlist"]
            if let kindIdx = segments.firstIndex(where: { kindSegments.contains($0.lowercased()) }) {
                let rest = Array(segments.dropFirst(kindIdx + 1))
                let candidate = rest.count >= 2 ? rest[rest.count - 2] : nil
                rawSlug = candidate == "_" ? nil : candidate
            } else {
                rawSlug = nil
            }
        case .tidal:
            let kindSegments: Set<String> = ["track", "song", "album", "playlist", "artist"]
            var cleaned = segments
            if cleaned.first?.caseInsensitiveCompare("browse") == .orderedSame { cleaned.removeFirst() }
            if cleaned.count >= 3, cleaned.last?.caseInsensitiveCompare("u") == .orderedSame { cleaned.removeLast() }
            if cleaned.count == 3,
               kindSegments.contains(cleaned[0].lowercased()),
               cleaned[2] == link.id {
                rawSlug = cleaned[1]
            } else {
                rawSlug = nil
            }
        case .qobuz:
            let kindSegments: Set<String> = ["track", "album", "playlist", "interpreter", "artist"]
            var cleaned = segments
            if let first = cleaned.first, first.range(of: #"^[a-zA-Z]{2}-[a-zA-Z]{2}$"#, options: .regularExpression) != nil {
                cleaned.removeFirst()
            }
            if cleaned.count == 3,
               kindSegments.contains(cleaned[0].lowercased()),
               cleaned[2].caseInsensitiveCompare(link.id) == .orderedSame {
                rawSlug = cleaned[1]
            } else {
                rawSlug = nil
            }
        case .amazonMusic:
            let kindSegments: Set<String> = ["tracks", "albums", "artists", "playlists", "user-playlists"]
            if segments.count >= 3,
               kindSegments.contains(segments[0].lowercased()),
               segments[1].caseInsensitiveCompare(link.id) == .orderedSame {
                rawSlug = segments[2]
            } else {
                rawSlug = nil
            }
        case .spotify, .qqMusic, .netEaseMusic, .lineMusic:
            rawSlug = nil
        }
        guard let rawSlug else { return nil }
        let decoded = rawSlug.removingPercentEncoding ?? rawSlug
        let words = decoded.replacingOccurrences(of: "-", with: " ").trimmingCharacters(in: .whitespacesAndNewlines)
        return words.isEmpty ? nil : words
    }

    private static func pathSegments(_ url: String) -> [String] {
        let withoutQuery = url.split(separator: "?", maxSplits: 1).first.map(String.init) ?? url
        let clean = withoutQuery.split(separator: "#", maxSplits: 1).first.map(String.init) ?? withoutQuery
        let afterScheme = if let range = clean.range(of: "://") {
            String(clean[range.upperBound...])
        } else {
            clean
        }
        guard let slash = afterScheme.firstIndex(of: "/") else { return [] }
        return afterScheme[afterScheme.index(after: slash)...]
            .split(separator: "/")
            .map(String.init)
            .filter { !$0.isEmpty }
    }
}
