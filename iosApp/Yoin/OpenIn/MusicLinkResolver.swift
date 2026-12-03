import Foundation

/// Follows short links and reads what a link names (Android MusicLinkLookup).
@MainActor
protocol MusicLinkLookup: AnyObject {
    /// [link] with a short link followed to the item it names; nil when it leads nowhere Yoin reads.
    func resolve(_ link: OpenInLink) async -> OpenInLink?
    /// What [link] names, or nil when it can't be read now (offline, a timeout, a page without its tags).
    func metadata(_ link: OpenInLink) async -> MusicLinkMetadata?
}

/// Reads music links without the user's login (docs/open-in-yoin.md, Android MusicLinkResolver):
///
/// - Apple Music: the public catalog with Yoin's developer token; the link's storefront, then `us`. No Music User Token.
/// - Spotify: the Spotify account in use's Web API when there is one; otherwise the public open.spotify.com HTML `<meta>`.
/// - QQ Music / NetEase Cloud Music: public JSON endpoints with `Referer`, falling back to public HTML `<meta>`.
/// - TIDAL / Qobuz / Amazon Music / LINE MUSIC: public HTML `<meta>` fetched with crawler UA (`Twitterbot/1.0`).
/// - Deezer: its public API (`api.deezer.com/{track,album,artist,playlist}/<id>`, no key, `Referer`), the page's
///   `og:title` as a fallback.
/// - Short links (`spotify.link`, `link.tidal.com`, `c6.y.qq.com`, `163cn.tv`, `link.deezer.com/s/`): redirects
///   followed by hand (≤ 5), then a landing page's first recognized music link.
///
/// Every read is short (6 s) and a failure comes back as nil: the card keeps its plain line.
@MainActor
final class MusicLinkResolver: MusicLinkLookup {
    /// One HTTP GET: the body (its first [limit] bytes are enough), the status, and the redirect's target
    /// when [followRedirects] is false and the answer is a redirect.
    struct Page: Sendable {
        var status: Int
        var location: String?
        var body: Data
    }

    struct FetchRequest: Sendable {
        var url: URL
        var followRedirects: Bool = true
        var headers: [String: String] = [:]
    }

    typealias Fetch = @Sendable (_ url: URL, _ followRedirects: Bool) async throws -> Page
    typealias RequestFetch = @Sendable (_ request: FetchRequest) async throws -> Page
    typealias Catalog = @Sendable (_ storefront: String, _ type: String, _ id: String) async throws -> [AppleMusicJSON.Object]

    static let timeout: Duration = .seconds(6)
    static let maxRedirects = 5

    private let requestFetch: RequestFetch
    private let catalog: Catalog
    /// The Spotify account in use (nil: none): it reads songs, albums and artists through its own API.
    private let activeSpotify: @MainActor () -> SpotifySource?

    convenience init(
        fetch: @escaping Fetch,
        catalog: @escaping Catalog = { try await AppleMusicSource.catalogResources(storefront: $0, type: $1, id: $2) },
        activeSpotify: @escaping @MainActor () -> SpotifySource? = { nil }
    ) {
        self.init(
            requestFetch: { req in try await fetch(req.url, req.followRedirects) },
            catalog: catalog,
            activeSpotify: activeSpotify
        )
    }

    init(
        requestFetch: @escaping RequestFetch = MusicLinkResolver.liveRequestFetch,
        catalog: @escaping Catalog = { try await AppleMusicSource.catalogResources(storefront: $0, type: $1, id: $2) },
        activeSpotify: @escaping @MainActor () -> SpotifySource? = { nil }
    ) {
        self.requestFetch = requestFetch
        self.catalog = catalog
        self.activeSpotify = activeSpotify
    }

    func resolve(_ link: OpenInLink) async -> OpenInLink? {
        guard link.needsRedirectResolution else { return link }
        return await Self.limited { [requestFetch] in try await Self.followShortLink(link, fetch: requestFetch) }
    }

    func metadata(_ link: OpenInLink) async -> MusicLinkMetadata? {
        guard !link.needsRedirectResolution else { return nil }
        let found: MusicLinkMetadata?
        switch link.service {
        case .appleMusic:
            found = await Self.limited { [catalog] in try await Self.appleMusic(link, catalog: catalog) }
        case .spotify:
            if let api = await spotifyApi(link) {
                found = api
            } else {
                found = await Self.limited { [requestFetch] in
                    try await Self.publicHtmlPage(link, useCrawlerUA: false, fetch: requestFetch)
                }
            }
        case .tidal:
            found = await Self.limited { [requestFetch] in
                try await Self.publicHtmlPage(link, useCrawlerUA: false, fetch: requestFetch)
            }
        case .qobuz, .amazonMusic, .lineMusic:
            found = await Self.limited { [requestFetch] in
                try await Self.publicHtmlPage(link, useCrawlerUA: true, fetch: requestFetch)
            }
        case .qqMusic:
            found = await Self.limited { [requestFetch] in
                try await Self.qqMusic(link, fetch: requestFetch)
            }
        case .netEaseMusic:
            found = await Self.limited { [requestFetch] in
                try await Self.neteaseMusic(link, fetch: requestFetch)
            }
        case .deezer:
            found = await Self.limited { [requestFetch] in
                if let api = try await Self.deezer(link, fetch: requestFetch) { return api }
                return try await Self.publicHtmlPage(link, useCrawlerUA: true, fetch: requestFetch)
            }
        }
        return found.flatMap { $0.isEmpty ? nil : $0 }
    }

    // MARK: Reads

    private static func followShortLink(_ link: OpenInLink, fetch: RequestFetch) async throws -> OpenInLink? {
        guard var url = URL(string: link.url), isAllowedShortLinkUrl(url, service: link.service) else { return nil }
        for _ in 0..<maxRedirects {
            let page = try await fetch(FetchRequest(url: url, followRedirects: false))
            if (300..<400).contains(page.status) {
                guard let location = page.location,
                      let next = URL(string: location, relativeTo: url)?.absoluteURL,
                      next.scheme?.lowercased() == "https" else {
                    return nil
                }
                if let parsed = OpenInLink.parse(next.absoluteString), !parsed.needsRedirectResolution { return parsed }
                guard isAllowedShortLinkUrl(next, service: link.service) else { return nil }
                url = next
                continue
            }
            guard (200..<300).contains(page.status) else { return nil }
            let body = String(decoding: page.body, as: UTF8.self)
            return Self.firstMusicLink(in: body)
        }
        return nil
    }

    private nonisolated static let shortLinkAllowedHosts: [OpenInLink.Service: Set<String>] = [
        .spotify: ["spotify.link", "spoti.fi", "spotify.app.link", "open.spotify.com", "play.spotify.com"],
        .tidal: ["link.tidal.com", "tidal.com", "listen.tidal.com", "embed.tidal.com"],
        .qqMusic: ["c6.y.qq.com", "y.qq.com", "i.y.qq.com"],
        .netEaseMusic: ["163cn.tv", "music.163.com", "y.music.163.com", "st.music.163.com"],
        // `www.` is dropped before the look-up.
        .deezer: ["link.deezer.com", "deezer.page.link", "deezer.com"],
    ]

    private nonisolated static func isAllowedShortLinkUrl(_ url: URL, service: OpenInLink.Service) -> Bool {
        guard url.scheme?.lowercased() == "https", var host = url.host?.lowercased() else { return false }
        if host.hasPrefix("www.") { host.removeFirst(4) }
        return shortLinkAllowedHosts[service]?.contains(host) == true
    }

    /// The first supported music link in a landing page (Branch / short-link HTML) that names an item.
    nonisolated static func firstMusicLink(in body: String) -> OpenInLink? {
        guard let regex = try? NSRegularExpression(pattern: "https://[^\\s<>\"']+") else { return nil }
        let range = NSRange(body.startIndex..., in: body)
        for match in regex.matches(in: body, range: range) {
            guard let r = Range(match.range, in: body) else { continue }
            if let link = OpenInLink.parse(String(body[r])), !link.needsRedirectResolution { return link }
        }
        return nil
    }

    private static func appleMusic(_ link: OpenInLink, catalog: Catalog) async throws -> MusicLinkMetadata? {
        let type: String
        switch link.kind {
        case .track: type = "songs"
        case .album: type = "albums"
        case .artist: type = "artists"
        case .playlist: type = "playlists"
        case .shortLink: return nil
        }
        var storefronts = [OpenInLink.defaultStorefront]
        if let own = link.storefront, own != storefronts[0] { storefronts.insert(own, at: 0) }
        for storefront in storefronts {
            // Another storefront may carry it (a link from a storefront this one lacks).
            guard let resources = try? await catalog(storefront, type, link.id), let first = resources.first else { continue }
            return MusicLinkMetadata.fromAppleMusicResource(link.kind, first)
        }
        return nil
    }

    private static func publicHtmlPage(
        _ link: OpenInLink,
        useCrawlerUA: Bool,
        overrideUrl: String? = nil,
        fetch: RequestFetch
    ) async throws -> MusicLinkMetadata? {
        guard let url = URL(string: overrideUrl ?? link.canonicalUrl) else { return nil }
        var headers: [String: String] = [:]
        if useCrawlerUA {
            headers["User-Agent"] = crawlerUserAgent
            headers["Accept-Language"] = "en,ja;q=0.8"
        }
        let page = try await fetch(FetchRequest(url: url, followRedirects: true, headers: headers))
        guard (200..<300).contains(page.status) else { return nil }
        return MusicLinkMetadata.fromServicePage(link.service, link.kind, html: String(decoding: page.body, as: UTF8.self))
    }

    private static func fetchJsonObject(urlString: String, referer: String, fetch: RequestFetch) async throws -> [String: Any]? {
        guard let url = URL(string: urlString) else { return nil }
        let page = try await fetch(FetchRequest(
            url: url,
            followRedirects: true,
            headers: ["Referer": referer, "Accept": "application/json"]
        ))
        guard (200..<300).contains(page.status) else { return nil }
        return (try? JSONSerialization.jsonObject(with: page.body)) as? [String: Any]
    }

    private static func qqMusic(_ link: OpenInLink, fetch: RequestFetch) async throws -> MusicLinkMetadata? {
        switch link.kind {
        case .track:
            let param = link.id.hasPrefix("songid:")
                ? "songid=\(link.id.dropFirst("songid:".count))"
                : "songmid=\(link.id)"
            if let obj = try await fetchJsonObject(
                urlString: "https://c.y.qq.com/v8/fcg-bin/fcg_play_single_song.fcg?\(param)&tpl=yqq_song_detail&format=json",
                referer: "https://y.qq.com/",
                fetch: fetch
            ),
               let songs = obj["data"] as? [[String: Any]],
               let song = songs.first,
               let title = (song["name"] as? String).nonBlank ?? (song["title"] as? String).nonBlank {
                let singers = (song["singer"] as? [[String: Any]])?
                    .compactMap { ($0["name"] as? String).nonBlank }
                    .joined(separator: ", ")
                let albumObj = song["album"] as? [String: Any]
                let albumName = (albumObj?["name"] as? String).nonBlank ?? (albumObj?["title"] as? String).nonBlank
                let pmid = (albumObj?["pmid"] as? String).nonBlank ?? (albumObj?["mid"] as? String).nonBlank
                let duration = (song["interval"] as? Int).flatMap { $0 > 0 ? $0 : nil }
                return MusicLinkMetadata(
                    kind: link.kind,
                    title: title,
                    artist: singers.nonBlank,
                    album: albumName,
                    durationSec: duration,
                    artworkUrl: pmid.flatMap { URL(string: "https://y.gtimg.cn/music/photo_new/T002R500x500M000\($0).jpg") }
                )
            }
            return try await publicHtmlPage(link, useCrawlerUA: false,
                                            overrideUrl: "https://i.y.qq.com/v8/playsong.html?\(param)",
                                            fetch: fetch)
        case .album:
            let param = link.id.hasPrefix("albumid:")
                ? "albumid=\(link.id.dropFirst("albumid:".count))"
                : "albummid=\(link.id)"
            if let obj = try await fetchJsonObject(
                urlString: "https://c.y.qq.com/v8/fcg-bin/fcg_v8_album_info_cp.fcg?\(param)&format=json",
                referer: "https://y.qq.com/",
                fetch: fetch
            ),
               let data = obj["data"] as? [String: Any],
               let title = (data["name"] as? String).nonBlank {
                let mid = (data["mid"] as? String).nonBlank
                return MusicLinkMetadata(
                    kind: link.kind,
                    title: title,
                    artist: (data["singername"] as? String).nonBlank,
                    artworkUrl: mid.flatMap { URL(string: "https://y.gtimg.cn/music/photo_new/T002R500x500M000\($0).jpg") }
                )
            }
            return try await publicHtmlPage(link, useCrawlerUA: false,
                                            overrideUrl: "https://i.y.qq.com/n2/m/share/details/album.html?\(param)",
                                            fetch: fetch)
        case .artist:
            return try await publicHtmlPage(
                link,
                useCrawlerUA: false,
                overrideUrl: "https://i.y.qq.com/n2/m/share/details/singer.html?singermid=\(link.id)",
                fetch: fetch
            )
        case .playlist:
            if let obj = try await fetchJsonObject(
                urlString: "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?disstid=\(link.id)&type=1&json=1&utf8=1&onlysong=1&format=json",
                referer: "https://y.qq.com/",
                fetch: fetch
            ),
               let list = obj["cdlist"] as? [[String: Any]],
               let cd = list.first,
               let title = (cd["dissname"] as? String).nonBlank {
                return MusicLinkMetadata(
                    kind: link.kind,
                    title: title,
                    artist: (cd["nickname"] as? String).nonBlank,
                    artworkUrl: (cd["logo"] as? String).httpsURL
                )
            }
            return try await publicHtmlPage(link, useCrawlerUA: false,
                                            overrideUrl: "https://i.y.qq.com/n2/m/share/details/taoge.html?id=\(link.id)",
                                            fetch: fetch)
        case .shortLink:
            return nil
        }
    }

    private static func neteaseMusic(_ link: OpenInLink, fetch: RequestFetch) async throws -> MusicLinkMetadata? {
        let referer = "https://music.163.com/"
        switch link.kind {
        case .track:
            if let obj = try await fetchJsonObject(
                urlString: "https://music.163.com/api/song/detail/?ids=[\(link.id)]",
                referer: referer,
                fetch: fetch
            ),
               let songs = obj["songs"] as? [[String: Any]],
               let song = songs.first,
               let title = (song["name"] as? String).nonBlank {
                let artists = (song["artists"] as? [[String: Any]])?
                    .compactMap { ($0["name"] as? String).nonBlank }
                    .joined(separator: ", ")
                let album = song["album"] as? [String: Any]
                let duration = (song["duration"] as? Int).flatMap { ($0 / 1000) > 0 ? ($0 / 1000) : nil }
                return MusicLinkMetadata(
                    kind: link.kind,
                    title: title,
                    artist: artists.nonBlank,
                    album: (album?["name"] as? String).nonBlank,
                    durationSec: duration,
                    artworkUrl: (album?["picUrl"] as? String).httpsURL
                )
            }
            return try await publicHtmlPage(link, useCrawlerUA: false, fetch: fetch)
        case .album:
            guard let obj = try await fetchJsonObject(
                urlString: "https://music.163.com/api/v1/album/\(link.id)",
                referer: referer,
                fetch: fetch
            ),
                  let album = obj["album"] as? [String: Any],
                  let title = (album["name"] as? String).nonBlank else { return nil }
            let artist = (album["artist"] as? [String: Any])?["name"] as? String
            return MusicLinkMetadata(
                kind: link.kind,
                title: title,
                artist: artist.nonBlank,
                artworkUrl: (album["picUrl"] as? String).httpsURL
            )
        case .artist:
            guard let obj = try await fetchJsonObject(
                urlString: "https://music.163.com/api/artist/\(link.id)?limit=1",
                referer: referer,
                fetch: fetch
            ),
                  let artist = obj["artist"] as? [String: Any],
                  let name = (artist["name"] as? String).nonBlank else { return nil }
            return MusicLinkMetadata(
                kind: link.kind,
                title: name,
                artist: nil,
                artworkUrl: (artist["picUrl"] as? String).httpsURL
            )
        case .playlist:
            if let obj = try await fetchJsonObject(
                urlString: "https://music.163.com/api/v6/playlist/detail?id=\(link.id)&n=1",
                referer: referer,
                fetch: fetch
            ),
               let playlist = obj["playlist"] as? [String: Any],
               let name = (playlist["name"] as? String).nonBlank {
                let creator = (playlist["creator"] as? [String: Any])?["nickname"] as? String
                return MusicLinkMetadata(
                    kind: link.kind,
                    title: name,
                    artist: creator.nonBlank,
                    artworkUrl: (playlist["coverImgUrl"] as? String).httpsURL
                )
            }
            return try await publicHtmlPage(link, useCrawlerUA: false, fetch: fetch)
        case .shortLink:
            return nil
        }
    }

    /// Deezer's public API (`api.deezer.com/{track|album|artist|playlist}/<id>`): no key, no account.
    private static func deezer(_ link: OpenInLink, fetch: RequestFetch) async throws -> MusicLinkMetadata? {
        let type: String
        switch link.kind {
        case .track: type = "track"
        case .album: type = "album"
        case .artist: type = "artist"
        case .playlist: type = "playlist"
        case .shortLink: return nil
        }
        guard let obj = try await fetchJsonObject(urlString: "https://api.deezer.com/\(type)/\(link.id)",
                                                  referer: "https://www.deezer.com/", fetch: fetch) else { return nil }
        return deezerMetadata(link.kind, obj)
    }

    /// A Deezer API object as the card's lines (Android `MusicLinkResolver.deezerMetadata`): a track's title,
    /// artist, album, ISRC, length and cover; an album's or a playlist's title and artist (or curator); an
    /// artist's name and photo. An `error` object (an unknown id, Deezer's quota) reads as nothing.
    nonisolated static func deezerMetadata(_ kind: OpenInLink.Kind, _ obj: [String: Any]) -> MusicLinkMetadata? {
        if obj["error"] != nil { return nil }
        func text(_ o: [String: Any]?, _ key: String) -> String? { (o?[key] as? String).nonBlank }
        let artist = text(obj["artist"] as? [String: Any], "name")
        let album = obj["album"] as? [String: Any]
        switch kind {
        case .track:
            guard let title = text(obj, "title") else { return nil }
            return MusicLinkMetadata(
                kind: kind,
                title: title,
                artist: artist,
                album: text(album, "title"),
                isrc: text(obj, "isrc")?.uppercased(),
                durationSec: (obj["duration"] as? Int).flatMap { $0 > 0 ? $0 : nil },
                artworkUrl: (text(album, "cover_big") ?? text(album, "cover_medium")).httpsURL
            )
        case .album:
            guard let title = text(obj, "title") else { return nil }
            return MusicLinkMetadata(kind: kind, title: title, artist: artist,
                                     artworkUrl: (text(obj, "cover_big") ?? text(obj, "cover_medium")).httpsURL)
        case .artist:
            guard let name = text(obj, "name") else { return nil }
            return MusicLinkMetadata(kind: kind, title: name, artist: nil,
                                     artworkUrl: (text(obj, "picture_big") ?? text(obj, "picture_medium")).httpsURL)
        case .playlist:
            guard let title = text(obj, "title") else { return nil }
            return MusicLinkMetadata(kind: kind, title: title, artist: text(obj["creator"] as? [String: Any], "name"),
                                     artworkUrl: (text(obj, "picture_big") ?? text(obj, "picture_medium")).httpsURL)
        case .shortLink:
            return nil
        }
    }

    /// The Spotify account in use reads it through its API; a playlist (the whole track list) stays with the page.
    private func spotifyApi(_ link: OpenInLink) async -> MusicLinkMetadata? {
        guard let spotify = activeSpotify() else { return nil }
        return await Self.limited { @MainActor in
            switch link.kind {
            case .track:
                guard let e = try await spotify.track(link.id) else { return nil }
                let isrc = await spotify.isrc(trackId: link.id)
                return MusicLinkMetadata(kind: .track, title: e.track.title, artist: e.track.artist ?? e.album.artist,
                                         album: e.album.title, isrc: isrc,
                                         durationSec: e.track.durationSec > 0 ? e.track.durationSec : nil,
                                         artworkUrl: e.album.coverURL)
            case .album:
                guard let a = try await spotify.album(link.id) else { return nil }
                return MusicLinkMetadata(kind: .album, title: a.title, artist: a.artist, artworkUrl: a.coverURL)
            case .artist:
                guard let a = try await spotify.artist(link.id) else { return nil }
                return MusicLinkMetadata(kind: .artist, title: a.name, artist: nil, artworkUrl: a.palette.cover?.url)
            case .playlist, .shortLink:
                return nil
            }
        }
    }

    /// [body] within [timeout]; nil on a timeout or any failure (cancellation included).
    private static func limited<T: Sendable>(_ body: @escaping @Sendable () async throws -> T?) async -> T? {
        await withTaskGroup(of: T?.self) { group in
            group.addTask { try? await body() }
            group.addTask {
                try? await Task.sleep(for: timeout)
                return nil
            }
            let first = await group.next() ?? nil
            group.cancelAll()
            return first
        }
    }

    // MARK: Network

    /// Generic, the same for everyone (Android's): nothing that tells one user from another.
    nonisolated static let browserUserAgent =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
    nonisolated static let crawlerUserAgent = "Twitterbot/1.0"
    /// The head of a page holds its tags (a page is ~300 KB): what the parser is given at most.
    nonisolated static let pageBytes = 512 * 1024

    /// Its own ephemeral session: no cookies, no cache, no other request's headers.
    nonisolated static let session: URLSession = {
        let c = URLSessionConfiguration.ephemeral
        c.httpCookieAcceptPolicy = .never
        c.httpShouldSetCookies = false
        c.httpCookieStorage = nil
        c.urlCache = nil
        c.timeoutIntervalForRequest = 6
        c.timeoutIntervalForResource = 6
        return URLSession(configuration: c)
    }()

    nonisolated static let liveFetch: Fetch = { url, followRedirects in
        try await liveRequestFetch(FetchRequest(url: url, followRedirects: followRedirects))
    }

    nonisolated static let liveRequestFetch: RequestFetch = { fetchRequest in
        var request = URLRequest(url: fetchRequest.url)
        request.setValue(fetchRequest.headers["User-Agent"] ?? browserUserAgent, forHTTPHeaderField: "User-Agent")
        request.setValue(fetchRequest.headers["Accept"] ?? "text/html,application/xhtml+xml", forHTTPHeaderField: "Accept")
        request.setValue(fetchRequest.headers["Accept-Language"] ?? "en", forHTTPHeaderField: "Accept-Language")
        for (field, value) in fetchRequest.headers where !["User-Agent", "Accept", "Accept-Language"].contains(field) {
            request.setValue(value, forHTTPHeaderField: field)
        }
        let (data, response) = try await session.data(
            for: request,
            delegate: fetchRequest.followRedirects ? nil : NoRedirects()
        )
        let body = data.count > pageBytes ? data.prefix(pageBytes) : data
        let http = response as? HTTPURLResponse
        return Page(status: http?.statusCode ?? 0, location: http?.value(forHTTPHeaderField: "Location"), body: body)
    }

    /// Stops at a redirect, so each hop is looked at (the first one naming a supported link ends it).
    private final class NoRedirects: NSObject, URLSessionTaskDelegate {
        func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                        newRequest request: URLRequest) async -> URLRequest? { nil }
    }
}

private extension Optional where Wrapped == String {
    var nonBlank: String? {
        guard let value = self?.trimmingCharacters(in: .whitespacesAndNewlines), !value.isEmpty else { return nil }
        return value
    }

    var httpsURL: URL? {
        guard let s = nonBlank else { return nil }
        let normalized = s.hasPrefix("http://") ? "https://" + s.dropFirst("http://".count) : s
        return URL(string: normalized)
    }
}
