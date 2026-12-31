import Foundation
import MusicKit
import YoinShared

/// Searches one service for the subject (Android `ShareElsewhereSearcher`); see NetworkShareElsewhereSearcher.
@MainActor
protocol ShareElsewhereSearcher: AnyObject {
    /// Whether Yoin can search [service] for a [kind] right now (a public catalogue, or the account in use).
    func canSearch(_ service: OpenInLink.Service, kind: ShareKind) -> Bool
    /// [service]'s results for [query], unranked. Throws on failure (ShareRateLimited when asked to slow down).
    func search(_ service: OpenInLink.Service, subject: ShareSubject, query: String) async throws -> [ShareCandidate]
    /// A link song.link paired with the subject, read as a candidate (its own cover and title); nil if unreadable.
    func describe(_ service: OpenInLink.Service, kind: ShareKind, url: String) async -> ShareCandidate?
}

/// A service asked us to slow down (HTTP 429, Deezer's quota).
struct ShareRateLimited: Error {}

/// [ShareElsewhereSearcher] over each service's public search (docs/share-elsewhere.md, "Which services resolve how";
/// Android `NetworkShareElsewhereSearcher`); nothing here signs in or sends the listener's identity:
///
/// - Apple Music: the catalog search API with Yoin's developer token only (no Music User Token), in [storefront]; a
///   song with an ISRC is also looked up by ISRC, so the same recording is found even under a localized title.
/// - Spotify: only through the Spotify account in use; without one Spotify has no public search, and its link comes
///   from song.link or the "Search on Spotify" row.
/// - QQ Music: `client_search_cp` on `c.y.qq.com` / `shc.y.qq.com`, else the `u.y.qq.com` gateway (qqMusic); NetEase Cloud Music: `music.163.com/api/cloudsearch/pc`;
///   Deezer: `api.deezer.com/search` (+ `/album`, `/artist`), whose songs carry their ISRC.
/// - TIDAL, Amazon Music, Qobuz, LINE MUSIC: no public search; their links come from song.link where it lists them
///   ([describe] reads the page through Open in Yoin's MusicLinkLookup), otherwise a "Search on …" row.
@MainActor
final class NetworkShareElsewhereSearcher: ShareElsewhereSearcher {
    /// `GET /v1/catalog/…` with the developer token alone: the JSON root.
    typealias AppleCatalog = @Sendable (_ path: String, _ query: [String: String]) async throws -> [String: Any]

    private let fetch: ShareFetch
    private let apple: AppleCatalog
    private let lookup: MusicLinkLookup?
    private let activeSpotify: @MainActor () -> SpotifySource?
    private let storefront: @MainActor () -> String
    private let deezerBase: String
    /// QQ Music's routes in the order first tried (web hosts, then gateway hosts), and per kind the one that last answered.
    private let qqRoutes: [(base: String, gateway: Bool)]
    private var qqPreferred: [ShareKind: Int] = [:]

    init(fetch: @escaping ShareFetch = ShareHTTP.live,
         apple: @escaping AppleCatalog = NetworkShareElsewhereSearcher.liveAppleCatalog,
         lookup: MusicLinkLookup?,
         activeSpotify: @escaping @MainActor () -> SpotifySource?,
         storefront: @escaping @MainActor () -> String = { ShareElsewhereServices.storefront },
         deezerBase: String = "https://api.deezer.com/",
         qqWebBases: [String] = NetworkShareElsewhereSearcher.qqWebBases,
         qqGatewayBases: [String] = NetworkShareElsewhereSearcher.qqGatewayBases) {
        self.fetch = fetch
        self.apple = apple
        self.lookup = lookup
        self.activeSpotify = activeSpotify
        self.storefront = storefront
        self.deezerBase = deezerBase
        func trimmed(_ base: String) -> String { base.hasSuffix("/") ? String(base.dropLast()) : base }
        qqRoutes = qqWebBases.map { (trimmed($0), false) } + qqGatewayBases.map { (trimmed($0), true) }
    }

    func canSearch(_ service: OpenInLink.Service, kind: ShareKind) -> Bool {
        switch service {
        case .appleMusic, .qqMusic, .netEaseMusic, .deezer: true
        case .spotify: activeSpotify() != nil
        default: false
        }
    }

    func search(_ service: OpenInLink.Service, subject: ShareSubject, query: String) async throws -> [ShareCandidate] {
        switch service {
        case .appleMusic: try await appleMusic(subject, query)
        case .qqMusic: try await qqMusic(subject.kind, query)
        case .netEaseMusic: try await netEase(subject.kind, query)
        case .spotify: try await spotify(subject.kind, query)
        case .deezer: try await deezer(subject, query)
        default: []
        }
    }

    func describe(_ service: OpenInLink.Service, kind: ShareKind, url: String) async -> ShareCandidate? {
        guard let link = OpenInLink.parse(url), let metadata = await lookup?.metadata(link),
              let title = metadata.title else { return nil }
        return ShareCandidate(service: service, kind: kind, title: title, artist: metadata.artist,
                              url: link.service == service ? link.canonicalUrl : url,
                              album: metadata.album, durationSec: metadata.durationSec, isrc: metadata.isrc,
                              artworkUrl: metadata.artworkUrl?.absoluteString, viaAggregate: true)
    }

    // MARK: Services

    private func appleMusic(_ subject: ShareSubject, _ query: String) async throws -> [ShareCandidate] {
        let sf = storefront()
        switch subject.kind {
        case .track:
            let isrc = query == subject.defaultQuery ? subject.isrc : nil
            async let byIsrc: [ShareCandidate] = Self.appleByIsrc(apple, sf, isrc)
            let found = Self.parseAppleSongs(try await apple("/v1/catalog/\(sf)/search",
                                                              ["term": query, "types": "songs", "limit": String(Self.results)]),
                                             storefront: sf, fromSearch: true)
            return await byIsrc + found
        case .album, .artist:
            let type = subject.kind == .album ? "albums" : "artists"
            let page = try await apple("/v1/catalog/\(sf)/search", ["term": query, "types": type, "limit": "10"])
            return Self.parseAppleCatalog(page, type: type, kind: subject.kind)
        }
    }

    private nonisolated static func appleByIsrc(_ apple: AppleCatalog, _ sf: String, _ isrc: String?) async -> [ShareCandidate] {
        guard let isrc else { return [] }
        guard let root = try? await apple("/v1/catalog/\(sf)/songs", ["filter[isrc]": isrc]) else { return [] }
        return parseAppleSongs(root, storefront: sf, fromSearch: false)
    }

    /// QQ Music over its web hosts, then its `musicu.fcg` gateway: `c.y.qq.com` answered every search with HTTP 500 on
    /// 2026-12-07 (YOI-64) and `shc.y.qq.com` / the gateway each fail now and then, so every route is tried in turn, starting
    /// with the one that last answered for this kind. A route that answers (even with nothing found) ends the search;
    /// only when every route fails does the search fail, as ShareRateLimited if any route asked us to wait.
    private func qqMusic(_ kind: ShareKind, _ query: String) async throws -> [ShareCandidate] {
        let start = qqPreferred[kind] ?? 0
        var failure: Error?
        for offset in qqRoutes.indices {
            let index = (start + offset) % qqRoutes.count
            let route = qqRoutes[index]
            do {
                let found = route.gateway ? try await qqGateway(route.base, kind, query) : try await qqWeb(route.base, kind, query)
                qqPreferred[kind] = index
                return found
            } catch {
                if error is CancellationError || Task.isCancelled { throw error }
                if !(failure is ShareRateLimited) { failure = error }
            }
        }
        throw failure ?? URLError(.cannotFindHost)
    }

    private func qqWeb(_ base: String, _ kind: ShareKind, _ query: String) async throws -> [ShareCandidate] {
        let type = switch kind { case .track: "0"; case .album: "8"; case .artist: "9" }
        guard var c = URLComponents(string: base + "/soso/fcgi-bin/client_search_cp") else { throw URLError(.badURL) }
        c.queryItems = [
            .init(name: "w", value: query), .init(name: "p", value: "1"), .init(name: "n", value: String(Self.results)),
            .init(name: "format", value: "json"), .init(name: "t", value: type), .init(name: "new_json", value: "1"),
            .init(name: "cr", value: "1"),
        ]
        let root = try await fetchJson(c.url, referer: Self.qqReferer)
        guard Self.qqCodeIsZero(root), (root["data"] as? [String: Any])?[Self.qqListKey(kind)] is [String: Any] else {
            throw URLError(.cannotParseResponse)
        }
        return Self.parseQq(root, kind: kind)
    }

    private func qqGateway(_ base: String, _ kind: ShareKind, _ query: String) async throws -> [ShareCandidate] {
        let searchType = switch kind { case .track: 0; case .artist: 1; case .album: 2 }
        let body: [String: Any] = [
            "comm": ["ct": "19", "cv": "1859", "uin": "0"],
            "req_1": [
                "module": "music.search.SearchCgiService",
                "method": "DoSearchForQQMusicDesktop",
                "param": ["query": query, "search_type": searchType, "num_per_page": Self.results, "page_num": 1],
            ],
        ]
        let root = try await fetchJson(URL(string: base + "/cgi-bin/musicu.fcg"), referer: Self.qqReferer,
                                       postBody: try JSONSerialization.data(withJSONObject: body))
        guard let found = Self.parseQqGateway(root, kind: kind) else { throw URLError(.cannotParseResponse) }
        return found
    }

    private func netEase(_ kind: ShareKind, _ query: String) async throws -> [ShareCandidate] {
        let type = switch kind { case .track: "1"; case .album: "10"; case .artist: "100" }
        var c = URLComponents(string: "https://music.163.com/api/cloudsearch/pc")!
        c.queryItems = [.init(name: "s", value: query), .init(name: "type", value: type),
                        .init(name: "limit", value: String(Self.results))]
        return Self.parseNetEase(try await fetchJson(c.url, referer: "https://music.163.com/"), kind: kind)
    }

    /// Deezer's public search (no key; about 50 requests per 5 s, which one panel never nears). A song searched for
    /// its own title and artist asks with Deezer's fields first (`artist:"…" track:"…"`, the original by the artist
    /// rather than every cover), then in plain words if that finds nothing.
    private func deezer(_ subject: ShareSubject, _ query: String) async throws -> [ShareCandidate] {
        func url(_ path: String, _ q: String) -> URL? {
            var c = URLComponents(string: deezerBase + path)
            c?.queryItems = [.init(name: "q", value: q), .init(name: "limit", value: String(Self.results))]
            return c?.url
        }
        switch subject.kind {
        case .track:
            if query == subject.defaultQuery, let fields = Self.deezerFieldQuery(subject) {
                let first = try Self.parseDeezer(try await fetchJson(url("search", fields), referer: Self.deezerReferer), kind: .track)
                if !first.isEmpty { return first }
            }
            return try Self.parseDeezer(try await fetchJson(url("search", query), referer: Self.deezerReferer), kind: .track)
        case .album:
            return try Self.parseDeezer(try await fetchJson(url("search/album", query), referer: Self.deezerReferer), kind: .album)
        case .artist:
            return try Self.parseDeezer(try await fetchJson(url("search/artist", query), referer: Self.deezerReferer), kind: .artist)
        }
    }

    private func spotify(_ kind: ShareKind, _ query: String) async throws -> [ShareCandidate] {
        guard let spotify = activeSpotify() else { return [] }
        switch kind {
        case .track:
            let r = try await spotify.search(query, kinds: [.songs])
            return r.songs.prefix(Self.results).map { e in
                ShareCandidate(service: .spotify, kind: .track, title: e.track.title, artist: e.track.artist ?? e.album.artist,
                               url: "https://open.spotify.com/track/\(e.track.id.rawId)",
                               album: e.album.title.isEmpty ? nil : e.album.title,
                               durationSec: e.track.durationSec > 0 ? e.track.durationSec : nil,
                               artworkUrl: e.album.coverURL?.absoluteString, explicit: e.track.isExplicit)
            }
        case .album:
            let r = try await spotify.search(query, kinds: [.albums])
            return r.albums.prefix(Self.results).map { a in
                ShareCandidate(service: .spotify, kind: .album, title: a.title, artist: a.artist,
                               url: "https://open.spotify.com/album/\(a.id.rawId)", artworkUrl: a.coverURL?.absoluteString,
                               year: a.year > 0 ? a.year : nil, trackCount: a.songCount)
            }
        case .artist:
            let r = try await spotify.search(query, kinds: [.artists])
            return r.artists.prefix(Self.results).map { a in
                ShareCandidate(service: .spotify, kind: .artist, title: a.title, artist: nil,
                               url: "https://open.spotify.com/artist/\(a.id.rawId)",
                               artworkUrl: a.palette.cover?.url.absoluteString)
            }
        }
    }

    /// GET [url], or POST [postBody] (JSON) to it.
    private func fetchJson(_ url: URL?, referer: String, postBody: Data? = nil) async throws -> [String: Any] {
        guard let url else { throw URLError(.badURL) }
        var request = URLRequest(url: url)
        if let postBody {
            request.httpMethod = "POST"
            request.httpBody = postBody
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        request.setValue(ShareHTTP.browserUserAgent, forHTTPHeaderField: "User-Agent")
        request.setValue(referer, forHTTPHeaderField: "Referer")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        let (status, body) = try await fetch(request)
        if status == 429 { throw ShareRateLimited() }
        guard (200..<300).contains(status) else { throw URLError(.badServerResponse) }
        guard let root = ShareJSON.object(ShareHTTP.text(body, max: Self.bodyBytes)) else { throw URLError(.cannotParseResponse) }
        return root
    }

    // MARK: Parsers (Android's, pinned by ShareElsewhereTests with recorded answers)

    nonisolated static let results = 8
    nonisolated static let bodyBytes = 1024 * 1024
    nonisolated static let artPx = 300
    nonisolated static let deezerReferer = "https://www.deezer.com/"
    nonisolated static let qqWebBases = ["https://c.y.qq.com", "https://shc.y.qq.com"]
    nonisolated static let qqGatewayBases = ["https://u.y.qq.com", "https://u6.y.qq.com"]
    nonisolated static let qqReferer = "https://y.qq.com/"

    /// The developer-token catalog read (MusicKit adds the token; no Music User Token is asked for).
    nonisolated static let liveAppleCatalog: AppleCatalog = { path, query in
        ShareJSON.object(try await appleData(path, query)) ?? [:]
    }

    /// [liveAppleCatalog]'s bytes.
    nonisolated static func appleData(_ path: String, _ query: [String: String]) async throws -> Data {
        var c = URLComponents(string: "https://api.music.apple.com" + path)
        c?.queryItems = query.isEmpty ? nil : query.sorted { $0.key < $1.key }.map { URLQueryItem(name: $0.key, value: $0.value) }
        // A plus stays a plus ("1+1"): as it is, Apple reads it as a space.
        let encoded = c?.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B")
        c?.percentEncodedQuery = encoded
        guard let url = c?.url else { throw URLError(.badURL) }
        return try await MusicDataRequest(urlRequest: URLRequest(url: url)).response().data
    }

    /// `artist:"<lead artist>" track:"<bare title>"`, Deezer's field search; nil without an artist.
    nonisolated static func deezerFieldQuery(_ subject: ShareSubject) -> String? {
        guard let artist = subject.artist.flatMap({ TrackMatcherBridge.splitArtists($0).first }) else { return nil }
        let bare = TrackMatcherBridge.stripDecorations(subject.title)
        let title = bare.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? subject.title : bare
        func clean(_ v: String) -> String {
            v.replacingOccurrences(of: "\"", with: " ").trimmingCharacters(in: .whitespacesAndNewlines)
        }
        return "artist:\"\(clean(artist))\" track:\"\(clean(title))\""
    }

    /// Apple Music songs (`results.songs.data` of a search, `data` of an ISRC look-up): the catalog page
    /// `music.apple.com/<storefront>/song/<id>` a friend opens.
    nonisolated static func parseAppleSongs(_ root: [String: Any], storefront: String, fromSearch: Bool) -> [ShareCandidate] {
        let data: [[String: Any]] = fromSearch
            ? ShareJSON.objects((root["results"] as? [String: Any])?["songs"] as? [String: Any], "data")
            : ShareJSON.objects(root, "data")
        return data.compactMap { item in
            guard let song = AppleMusicMapping.song(item), let id = song.catalogId, !song.title.isEmpty else { return nil }
            return ShareCandidate(service: .appleMusic, kind: .track, title: song.title,
                                  artist: song.artist.isEmpty ? nil : song.artist,
                                  url: "https://music.apple.com/\(storefront)/song/\(id)",
                                  album: song.album.isEmpty ? nil : song.album,
                                  durationSec: song.durationMs.map { $0 / 1000 }, isrc: song.isrc,
                                  artworkUrl: AppleMusicMapping.artworkURL(
                                      ShareJSON.str((item["attributes"] as? [String: Any])?["artwork"] as? [String: Any] ?? [:], "url"),
                                      size: artPx)?.absoluteString,
                                  explicit: song.contentRating == .explicit)
        }
    }

    /// Apple Music `search` results of [type] ("albums" / "artists").
    nonisolated static func parseAppleCatalog(_ page: [String: Any], type: String, kind: ShareKind) -> [ShareCandidate] {
        let data = ShareJSON.objects((page["results"] as? [String: Any])?[type] as? [String: Any], "data")
        return data.compactMap { item in
            guard let attributes = item["attributes"] as? [String: Any], let name = ShareJSON.str(attributes, "name"),
                  let url = ShareJSON.str(attributes, "url") else { return nil }
            let art = (attributes["artwork"] as? [String: Any]).flatMap { ShareJSON.str($0, "url") }
            return ShareCandidate(service: .appleMusic, kind: kind, title: name, artist: ShareJSON.str(attributes, "artistName"),
                                  url: url, artworkUrl: art.map(appleArtwork),
                                  year: ShareJSON.str(attributes, "releaseDate").flatMap { Int($0.prefix(4)) },
                                  trackCount: ShareJSON.int(attributes, "trackCount"))
        }
    }

    private nonisolated static func appleArtwork(_ template: String) -> String {
        template.replacingOccurrences(of: "{w}", with: String(artPx)).replacingOccurrences(of: "{h}", with: String(artPx))
            .replacingOccurrences(of: "{f}", with: "jpg")
    }

    /// QQ Music `client_search_cp`: `data.song.list`, `data.album.list` or `data.singer.list`. Songs come in the
    /// new_json keys (`mid`, `title`, `album{mid,title}`) or the old ones (`songmid`, `songname`, `albummid`); albums and
    /// singers in the old keys (`albumMID`, `singerMID`, … even with new_json=1) or the new ones.
    nonisolated static func parseQq(_ root: [String: Any], kind: ShareKind) -> [ShareCandidate] {
        guard let data = root["data"] as? [String: Any] else { return [] }
        return parseQqLists(data, kind: kind)
    }

    /// The `musicu.fcg` gateway's `DoSearchForQQMusicDesktop` answer: `req_1.data.body` holds the same lists as parseQq.
    /// nil when the gateway refused (any `code` other than 0; it answers 2001 now and then) or sent no list.
    nonisolated static func parseQqGateway(_ root: [String: Any], kind: ShareKind) -> [ShareCandidate]? {
        guard qqCodeIsZero(root), let reply = root["req_1"] as? [String: Any], ShareJSON.int(reply, "code") == 0,
              let body = (reply["data"] as? [String: Any])?["body"] as? [String: Any],
              body[qqListKey(kind)] is [String: Any] else { return nil }
        return parseQqLists(body, kind: kind)
    }

    private nonisolated static func parseQqLists(_ data: [String: Any], kind: ShareKind) -> [ShareCandidate] {
        func list(_ key: String) -> [[String: Any]] { ShareJSON.objects(data[key] as? [String: Any], "list") }
        func str(_ o: [String: Any], _ keys: String...) -> String? { keys.lazy.compactMap { ShareJSON.str(o, $0) }.first }
        switch kind {
        case .track:
            return list("song").compactMap { song in
                guard let mid = str(song, "mid", "songmid"), let title = str(song, "title", "name", "songname") else { return nil }
                let album = song["album"] as? [String: Any]
                let albumMid = album.flatMap { str($0, "mid") } ?? str(song, "albummid")
                return ShareCandidate(service: .qqMusic, kind: kind, title: title, artist: names(song["singer"]),
                                      url: "https://y.qq.com/n/ryqq/songDetail/\(mid)",
                                      album: album.flatMap { str($0, "title", "name") } ?? str(song, "albumname"),
                                      durationSec: ShareJSON.int(song, "interval").flatMap { $0 > 0 ? $0 : nil },
                                      artworkUrl: albumMid.map { "https://y.gtimg.cn/music/photo_new/T002R300x300M000\($0).jpg" })
            }
        case .album:
            return list("album").compactMap { album in
                guard let mid = str(album, "albumMID", "mid"), let title = str(album, "albumName", "title", "name") else { return nil }
                return ShareCandidate(service: .qqMusic, kind: kind, title: title,
                                      artist: str(album, "singerName") ?? names(album["singer_list"] ?? album["singer"]),
                                      url: "https://y.qq.com/n/ryqq/albumDetail/\(mid)",
                                      artworkUrl: "https://y.gtimg.cn/music/photo_new/T002R300x300M000\(mid).jpg",
                                      year: str(album, "publicTime", "time_public").flatMap { Int($0.prefix(4)) },
                                      trackCount: ShareJSON.int(album, "song_count"))
            }
        case .artist:
            return list("singer").compactMap { singer in
                guard let mid = str(singer, "singerMID", "mid"), let name = str(singer, "singerName", "name", "title") else { return nil }
                return ShareCandidate(service: .qqMusic, kind: kind, title: name, artist: nil,
                                      url: "https://y.qq.com/n/ryqq/singer/\(mid)",
                                      artworkUrl: "https://y.gtimg.cn/music/photo_new/T001R300x300M000\(mid).jpg")
            }
        }
    }

    /// A QQ answer's top-level `code` is 0, or absent.
    private nonisolated static func qqCodeIsZero(_ root: [String: Any]) -> Bool { root["code"] == nil || ShareJSON.int(root, "code") == 0 }

    private nonisolated static func qqListKey(_ kind: ShareKind) -> String {
        switch kind { case .track: "song"; case .album: "album"; case .artist: "singer" }
    }

    /// NetEase `cloudsearch/pc`: `result.songs` (`ar`, `al`, `dt` ms), `result.albums` or `result.artists`.
    nonisolated static func parseNetEase(_ root: [String: Any], kind: ShareKind) -> [ShareCandidate] {
        guard let result = root["result"] as? [String: Any] else { return [] }
        func art(_ url: String?) -> String? {
            url.map { ($0.hasPrefix("http://") ? "https://" + $0.dropFirst(7) : $0) + "?param=300y300" }
        }
        switch kind {
        case .track:
            return ShareJSON.objects(result, "songs").compactMap { song in
                guard let id = ShareJSON.int(song, "id"), let title = ShareJSON.str(song, "name") else { return nil }
                let album = song["al"] as? [String: Any]
                return ShareCandidate(service: .netEaseMusic, kind: kind, title: title, artist: names(song["ar"]),
                                      url: "https://music.163.com/song?id=\(id)",
                                      album: album.flatMap { ShareJSON.str($0, "name") },
                                      durationSec: ShareJSON.int(song, "dt").map { $0 / 1000 }.flatMap { $0 > 0 ? $0 : nil },
                                      artworkUrl: art(album.flatMap { ShareJSON.str($0, "picUrl") }))
            }
        case .album:
            return ShareJSON.objects(result, "albums").compactMap { album in
                guard let id = ShareJSON.int(album, "id"), let title = ShareJSON.str(album, "name") else { return nil }
                return ShareCandidate(service: .netEaseMusic, kind: kind, title: title,
                                      artist: (album["artist"] as? [String: Any]).flatMap { ShareJSON.str($0, "name") },
                                      url: "https://music.163.com/album?id=\(id)",
                                      artworkUrl: art(ShareJSON.str(album, "picUrl")), trackCount: ShareJSON.int(album, "size"))
            }
        case .artist:
            return ShareJSON.objects(result, "artists").compactMap { artist in
                guard let id = ShareJSON.int(artist, "id"), let name = ShareJSON.str(artist, "name") else { return nil }
                return ShareCandidate(service: .netEaseMusic, kind: kind, title: name, artist: nil,
                                      url: "https://music.163.com/artist?id=\(id)", artworkUrl: art(ShareJSON.str(artist, "picUrl")))
            }
        }
    }

    /// Deezer's `search`, `search/album` or `search/artist` answer: `data[]` with each item's own `link` (the clean page
    /// a friend opens). A song carries its ISRC and length. An `error` object: code 4 is Deezer's quota
    /// (ShareRateLimited), anything else a failed search.
    nonisolated static func parseDeezer(_ root: [String: Any], kind: ShareKind) throws -> [ShareCandidate] {
        if let error = root["error"] as? [String: Any] {
            if ShareJSON.int(error, "code") == 4 { throw ShareRateLimited() }
            throw URLError(.badServerResponse)
        }
        return ShareJSON.objects(root, "data").compactMap { item in
            guard let link = ShareJSON.str(item, "link") else { return nil }
            switch kind {
            case .track:
                guard let title = ShareJSON.str(item, "title") else { return nil }
                let album = item["album"] as? [String: Any]
                return ShareCandidate(service: .deezer, kind: kind, title: title,
                                      artist: (item["artist"] as? [String: Any]).flatMap { ShareJSON.str($0, "name") },
                                      url: link, album: album.flatMap { ShareJSON.str($0, "title") },
                                      durationSec: ShareJSON.int(item, "duration").flatMap { $0 > 0 ? $0 : nil },
                                      isrc: ShareJSON.str(item, "isrc")?.uppercased(),
                                      artworkUrl: album.flatMap { ShareJSON.str($0, "cover_medium") },
                                      explicit: ShareJSON.str(item, "explicit_lyrics") == "true")
            case .album:
                guard let title = ShareJSON.str(item, "title") else { return nil }
                return ShareCandidate(service: .deezer, kind: kind, title: title,
                                      artist: (item["artist"] as? [String: Any]).flatMap { ShareJSON.str($0, "name") },
                                      url: link, artworkUrl: ShareJSON.str(item, "cover_medium"),
                                      trackCount: ShareJSON.int(item, "nb_tracks"))
            case .artist:
                guard let name = ShareJSON.str(item, "name") else { return nil }
                return ShareCandidate(service: .deezer, kind: kind, title: name, artist: nil, url: link,
                                      artworkUrl: ShareJSON.str(item, "picture_medium"))
            }
        }
    }

    /// The names of a credit list (`[{name}]`), joined "A, B".
    private nonisolated static func names(_ value: Any?) -> String? {
        let list = ((value as? [Any]) ?? []).compactMap { ($0 as? [String: Any]).flatMap { ShareJSON.str($0, "name") } }
        let joined = list.joined(separator: ", ")
        return joined.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : joined
    }
}

/// The shared TrackMatcher's string rules, as Swift reads them.
enum TrackMatcherBridge {
    static func splitArtists(_ artist: String) -> [String] { TrackMatcher.shared.splitArtists(artist: artist) }
    static func stripDecorations(_ title: String) -> String { TrackMatcher.shared.stripDecorations(title: title) }
}
