import Foundation

/// A playlist read from its link (YOI-63, Android SharedPlaylist): a NetEase Cloud Music or QQ Music playlist, or a
/// NetEase radio program ([episode], whose songs are its track list). [owner] is the playlist's creator, or the
/// program's radio. [tracks] is at most `SharedPlaylistReader.maxTracks` long; [totalTracks] is how many the service
/// says it holds.
struct SharedPlaylist: Hashable, Sendable {
    var service: OpenInLink.Service
    var title: String
    var owner: String?
    var artworkUrl: String?
    var description: String?
    var totalTracks: Int
    var tracks: [InboxPlaylistTrack]
    var episode: Bool = false
}

/// Reads a shared playlist's songs (the app's reader, or a test's).
@MainActor
protocol SharedPlaylistReading: AnyObject {
    /// The playlist [link] names with its songs; nil when it isn't one Yoin reads whole or can't be read now.
    func read(_ link: OpenInLink) async -> SharedPlaylist?
}

/// Reads NetEase Cloud Music and QQ Music playlists (and NetEase radio programs) whole, without any login (Android
/// data/openin/SharedPlaylistReader.kt, docs/open-in-yoin.md). No cookie, token or identifier is sent: a generic
/// browser user agent and the service's own Referer.
///
/// - NetEase playlist: `/api/v6/playlist/detail` (name, cover, creator, every track id; only the first few tracks in
///   full without a login), the rest through `/api/v3/song/detail` in batches; the older `/api/playlist/detail`
///   (every track in full, up to its own cap) when either fails.
/// - NetEase program: `/api/dj/program/detail` (`program.songs`; `program.mainSong` is the episode's own audio).
/// - QQ Music playlist: the `musicu.fcg` gateway's `uniform_get_Dissinfo` on `u.y.qq.com` / `u6.y.qq.com`, then
///   `fcg_ucc_getcdinfo_byids_cp.fcg` on `c.y.qq.com` / `c6.y.qq.com` / `shc.y.qq.com` (the hosts answer and fail
///   independently, YOI-64), starting with the route that last answered.
///
/// Every read is bounded ([timeout] in all); a failure is nil.
@MainActor
final class SharedPlaylistReader: SharedPlaylistReading {
    static let shared = SharedPlaylistReader()

    /// One HTTP exchange: the status and the body.
    typealias Fetch = @Sendable (URLRequest) async throws -> (status: Int, body: Data)

    /// The most songs kept of one playlist: enough for nearly any shared one, bounded for the device.
    nonisolated static let maxTracks = 1000
    nonisolated static let timeout: Duration = .seconds(20)
    nonisolated static let netEaseSongBatch = 400
    nonisolated static let descriptionChars = 600

    nonisolated static let netEaseBase = "https://music.163.com"
    nonisolated static let qqGatewayBases = ["https://u.y.qq.com", "https://u6.y.qq.com"]
    nonisolated static let qqWebBases = ["https://c.y.qq.com", "https://c6.y.qq.com", "https://shc.y.qq.com"]
    private nonisolated static let netEaseReferer = "https://music.163.com/"
    private nonisolated static let qqReferer = "https://y.qq.com/"
    private nonisolated static let userAgent =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1"

    private struct QqRoute { var base: String; var gateway: Bool }

    private let fetch: Fetch
    private let netEase: String
    private let qqRoutes: [QqRoute]
    /// The QQ Music route that last answered (tried first next time).
    private var qqPreferred = 0

    init(fetch: @escaping Fetch = SharedPlaylistReader.liveFetch, netEaseBase: String = SharedPlaylistReader.netEaseBase,
         qqGatewayBases: [String] = SharedPlaylistReader.qqGatewayBases,
         qqWebBases: [String] = SharedPlaylistReader.qqWebBases) {
        self.fetch = fetch
        netEase = netEaseBase
        qqRoutes = qqGatewayBases.map { QqRoute(base: $0, gateway: true) } + qqWebBases.map { QqRoute(base: $0, gateway: false) }
    }

    /// Whether [link] is one [read] reads: a NetEase / QQ Music playlist or a NetEase radio program.
    nonisolated static func readsSongs(_ link: OpenInLink) -> Bool {
        link.kind == .playlist && (link.service == .netEaseMusic || link.service == .qqMusic)
    }

    func read(_ link: OpenInLink) async -> SharedPlaylist? {
        guard Self.readsSongs(link) else { return nil }
        return await Self.limited(Self.timeout) { @MainActor [self] in
            if link.service == .netEaseMusic, link.id.hasPrefix(Self.programPrefix) {
                return await netEaseProgram(String(link.id.dropFirst(Self.programPrefix.count)))
            }
            return link.service == .netEaseMusic ? await netEasePlaylist(link.id) : await qqPlaylist(link.id)
        }
    }

    /// A NetEase radio program's id prefix (`YoinMusicLink.NETEASE_PROGRAM_PREFIX`).
    nonisolated static let programPrefix = "program:"

    // MARK: NetEase

    private func netEaseProgram(_ id: String) async -> SharedPlaylist? {
        guard Self.digits(id) else { return nil }
        guard let root = try? await getJson("\(netEase)/api/dj/program/detail?id=\(id)", referer: Self.netEaseReferer)
        else { return nil }
        return Self.parseNetEaseProgram(root)
    }

    private func netEasePlaylist(_ id: String) async -> SharedPlaylist? {
        guard Self.digits(id) else { return nil }
        let v6Root = try? await getJson("\(netEase)/api/v6/playlist/detail?id=\(id)", referer: Self.netEaseReferer)
        let v6 = v6Root.flatMap(Self.parseNetEasePlaylist)
        if let v6Root, let v6 {
            let (playlist, trackIds) = v6
            let wanted = Array(trackIds.prefix(Self.maxTracks))
            if playlist.tracks.count >= wanted.count { return playlist }
            // Without a login v6 carries only the first few songs in full: the rest by id, in batches.
            let carried = Self.carriedNetEaseTracks(v6Root)
            if let fetched = try? await netEaseSongs(wanted.filter { carried[$0] == nil }) {
                var out = playlist
                // A song the service no longer has is left out, as the app greys it out.
                out.tracks = wanted.compactMap { carried[$0] ?? fetched[$0] }
                return out
            }
        }
        // The older endpoint: every track in full (where v6 failed, or its songs couldn't be read).
        let legacy = (try? await getJson("\(netEase)/api/playlist/detail?id=\(id)", referer: Self.netEaseReferer))
            .flatMap(Self.parseNetEaseLegacyPlaylist)
        return legacy ?? v6?.0
    }

    /// [ids]' songs by id; throws when a batch can't be read.
    private func netEaseSongs(_ ids: [Int64]) async throws -> [Int64: InboxPlaylistTrack] {
        var byId: [Int64: InboxPlaylistTrack] = [:]
        for start in stride(from: 0, to: ids.count, by: Self.netEaseSongBatch) {
            let batch = ids[start..<min(start + Self.netEaseSongBatch, ids.count)]
            let c = "[" + batch.map { "{\"id\":\($0)}" }.joined(separator: ",") + "]"
            var request = Self.request("\(netEase)/api/v3/song/detail", referer: Self.netEaseReferer)
            request.httpMethod = "POST"
            request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
            var form = URLComponents()
            form.queryItems = [URLQueryItem(name: "c", value: c)]
            request.httpBody = form.percentEncodedQuery?.data(using: .utf8)
            guard let root = try await json(request), Self.int(root, "code") == 200,
                  let songs = root["songs"] as? [[String: Any]] else { throw URLError(.cannotParseResponse) }
            for song in songs {
                guard let songId = Self.long(song["id"]), let track = Self.netEaseTrack(song) else { continue }
                byId[songId] = track
            }
        }
        return byId
    }

    // MARK: QQ Music

    private func qqPlaylist(_ id: String) async -> SharedPlaylist? {
        guard Self.digits(id), !qqRoutes.isEmpty else { return nil }
        let start = qqPreferred
        for offset in qqRoutes.indices {
            let index = (start + offset) % qqRoutes.count
            let route = qqRoutes[index]
            let read = try? await (route.gateway ? qqGateway(route.base, id) : qqWeb(route.base, id))
            guard let read else { continue }
            qqPreferred = index
            return read
        }
        return nil
    }

    private func qqGateway(_ base: String, _ id: String) async throws -> SharedPlaylist? {
        guard let disstid = Int64(id) else { return nil }
        let body: [String: Any] = [
            "comm": ["ct": 24, "cv": 0],
            "req": [
                "module": "music.srfDissInfo.aiDissInfo",
                "method": "uniform_get_Dissinfo",
                "param": ["disstid": disstid, "song_begin": 0, "song_num": Self.maxTracks, "onlysonglist": 0,
                          "userinfo": 1, "tag": 0],
            ],
        ]
        var request = Self.request("\(base)/cgi-bin/musicu.fcg", referer: Self.qqReferer)
        request.httpMethod = "POST"
        request.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONSerialization.data(withJSONObject: body)
        return try await json(request).flatMap(Self.parseQqGatewayPlaylist)
    }

    private func qqWeb(_ base: String, _ id: String) async throws -> SharedPlaylist? {
        var url = URLComponents(string: "\(base)/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg")
        url?.queryItems = [("type", "1"), ("json", "1"), ("utf8", "1"), ("onlysong", "0"), ("new_format", "1"),
                           ("song_begin", "0"), ("song_num", "\(Self.maxTracks)"), ("disstid", id), ("format", "json")]
            .map { URLQueryItem(name: $0.0, value: $0.1) }
        guard let string = url?.string else { return nil }
        return try await getJson(string, referer: Self.qqReferer).flatMap(Self.parseQqWebPlaylist)
    }

    // MARK: HTTP

    private nonisolated static func request(_ url: String, referer: String) -> URLRequest {
        var request = URLRequest(url: URL(string: url) ?? URL(fileURLWithPath: "/"))
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        request.setValue(referer, forHTTPHeaderField: "Referer")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.httpShouldHandleCookies = false
        request.timeoutInterval = 8
        return request
    }

    private func getJson(_ url: String, referer: String) async throws -> [String: Any]? {
        try await json(Self.request(url, referer: referer))
    }

    /// The JSON object [request] answers; nil for an answer that isn't one; throws for no answer.
    private func json(_ request: URLRequest) async throws -> [String: Any]? {
        let (status, body) = try await fetch(request)
        guard (200..<300).contains(status) else { throw URLError(.badServerResponse) }
        return (try? JSONSerialization.jsonObject(with: body)) as? [String: Any]
    }

    private nonisolated static let session: URLSession = {
        let c = URLSessionConfiguration.ephemeral
        c.httpCookieAcceptPolicy = .never
        c.httpShouldSetCookies = false
        c.httpCookieStorage = nil
        c.urlCache = nil
        c.timeoutIntervalForRequest = 8
        c.timeoutIntervalForResource = 12
        return URLSession(configuration: c)
    }()

    nonisolated static let liveFetch: Fetch = { request in
        let (data, response) = try await session.data(for: request)
        return ((response as? HTTPURLResponse)?.statusCode ?? 0, data)
    }

    /// [operation]'s answer, or nil after [limit].
    private static func limited<T: Sendable>(_ limit: Duration, _ operation: @escaping @MainActor () async -> T?) async -> T? {
        await withTaskGroup(of: T?.self) { group in
            group.addTask { await operation() }
            group.addTask {
                try? await Task.sleep(for: limit)
                return nil
            }
            let first = await group.next() ?? nil
            group.cancelAll()
            return first
        }
    }

    // MARK: Parsing (Android's parsers, the same rules)

    /// `/api/v6/playlist/detail`'s answer: the playlist with the tracks it carries in full, and every track's id in
    /// order (`trackIds`). nil when it names no playlist.
    nonisolated static func parseNetEasePlaylist(_ root: [String: Any]) -> (SharedPlaylist, [Int64])? {
        guard int(root, "code") == 200, let playlist = root["playlist"] as? [String: Any],
              let title = text(playlist, "name") else { return nil }
        let tracks = (playlist["tracks"] as? [[String: Any]] ?? []).compactMap(netEaseTrack)
        let ids = (playlist["trackIds"] as? [[String: Any]] ?? []).compactMap { long($0["id"]) }
        let read = SharedPlaylist(
            service: .netEaseMusic, title: title,
            owner: (playlist["creator"] as? [String: Any]).flatMap { text($0, "nickname") },
            artworkUrl: text(playlist, "coverImgUrl").map(https),
            description: text(playlist, "description").map { String($0.prefix(descriptionChars)) },
            totalTracks: int(playlist, "trackCount") ?? max(ids.count, tracks.count),
            tracks: Array(tracks.prefix(maxTracks)))
        return (read, ids)
    }

    /// The songs v6 carries in full, by id.
    nonisolated static func carriedNetEaseTracks(_ root: [String: Any]) -> [Int64: InboxPlaylistTrack] {
        let songs = (root["playlist"] as? [String: Any])?["tracks"] as? [[String: Any]] ?? []
        var out: [Int64: InboxPlaylistTrack] = [:]
        for song in songs {
            if let id = long(song["id"]), let track = netEaseTrack(song) { out[id] = track }
        }
        return out
    }

    /// `/api/playlist/detail`'s answer (`result`, the songs in full in the older shape).
    nonisolated static func parseNetEaseLegacyPlaylist(_ root: [String: Any]) -> SharedPlaylist? {
        guard int(root, "code") == 200,
              let playlist = (root["result"] ?? root["playlist"]) as? [String: Any],
              let title = text(playlist, "name") else { return nil }
        let tracks = (playlist["tracks"] as? [[String: Any]] ?? []).compactMap(netEaseTrack)
        return SharedPlaylist(
            service: .netEaseMusic, title: title,
            owner: (playlist["creator"] as? [String: Any]).flatMap { text($0, "nickname") },
            artworkUrl: text(playlist, "coverImgUrl").map(https),
            description: text(playlist, "description").map { String($0.prefix(descriptionChars)) },
            totalTracks: int(playlist, "trackCount") ?? tracks.count,
            tracks: Array(tracks.prefix(maxTracks)))
    }

    /// `/api/dj/program/detail`'s answer: the program's songs as its track list, its radio as the owner.
    nonisolated static func parseNetEaseProgram(_ root: [String: Any]) -> SharedPlaylist? {
        guard int(root, "code") == 200, let program = root["program"] as? [String: Any],
              let title = text(program, "name") else { return nil }
        let tracks = (program["songs"] as? [[String: Any]] ?? []).compactMap(netEaseTrack)
        return SharedPlaylist(
            service: .netEaseMusic, title: title,
            owner: (program["radio"] as? [String: Any]).flatMap { text($0, "name") }
                ?? (program["dj"] as? [String: Any]).flatMap { text($0, "nickname") },
            artworkUrl: text(program, "coverUrl").map(https),
            description: text(program, "description").map { String($0.prefix(descriptionChars)) },
            totalTracks: tracks.count, tracks: Array(tracks.prefix(maxTracks)), episode: true)
    }

    /// A NetEase song in either shape: v3 (`ar`, `al`, `dt`) or the older one (`artists`, `album`, `duration`).
    nonisolated static func netEaseTrack(_ song: [String: Any]) -> InboxPlaylistTrack? {
        guard let title = text(song, "name") else { return nil }
        let artists = ((song["ar"] ?? song["artists"]) as? [[String: Any]] ?? []).compactMap { text($0, "name") }
        let album = ((song["al"] ?? song["album"]) as? [String: Any]).flatMap { text($0, "name") }
        let ms = long(song["dt"] ?? song["duration"])
        let seconds = ms.map { Int($0 / 1000) }
        return InboxPlaylistTrack(title: title, artists: artists, album: album,
                                  durationSec: seconds.flatMap { $0 > 0 ? $0 : nil })
    }

    /// The `musicu.fcg` gateway's `req.data`: `dirinfo` and `songlist`. nil when it names no playlist.
    nonisolated static func parseQqGatewayPlaylist(_ root: [String: Any]) -> SharedPlaylist? {
        guard int(root, "code") == 0, let req = root["req"] as? [String: Any], int(req, "code") == 0,
              let data = req["data"] as? [String: Any], let info = data["dirinfo"] as? [String: Any],
              let title = text(info, "title").map(decodeHtml) else { return nil }
        let tracks = (data["songlist"] as? [[String: Any]] ?? []).compactMap(qqTrack)
        return SharedPlaylist(
            service: .qqMusic, title: title,
            owner: (info["creator"] as? [String: Any]).flatMap { text($0, "nick") }.map(decodeHtml),
            artworkUrl: text(info, "picurl").map(https),
            description: text(info, "desc").map(decodeHtml).map { String($0.prefix(descriptionChars)) },
            totalTracks: int(data, "total_song_num") ?? int(info, "songnum") ?? tracks.count,
            tracks: Array(tracks.prefix(maxTracks)))
    }

    /// `fcg_ucc_getcdinfo_byids_cp.fcg`'s `cdlist[0]` (its text HTML-escaped). nil when it names no playlist.
    nonisolated static func parseQqWebPlaylist(_ root: [String: Any]) -> SharedPlaylist? {
        guard int(root, "code") == 0, let cd = (root["cdlist"] as? [[String: Any]])?.first,
              let title = text(cd, "dissname").map(decodeHtml) else { return nil }
        let tracks = (cd["songlist"] as? [[String: Any]] ?? []).compactMap(qqTrack)
        return SharedPlaylist(
            service: .qqMusic, title: title,
            owner: (text(cd, "nickname") ?? text(cd, "nick")).map(decodeHtml),
            artworkUrl: text(cd, "logo").map(https),
            description: text(cd, "desc").map(decodeHtml).map { String($0.prefix(descriptionChars)) },
            totalTracks: int(cd, "total_song_num") ?? int(cd, "songnum") ?? tracks.count,
            tracks: Array(tracks.prefix(maxTracks)))
    }

    /// A QQ Music song in the new shape (`name`, `singer`, `album`, `interval`) or the old (`songname`, `albumname`).
    nonisolated static func qqTrack(_ song: [String: Any]) -> InboxPlaylistTrack? {
        guard let title = (text(song, "name") ?? text(song, "songname") ?? text(song, "title")).map(decodeHtml)
        else { return nil }
        let artists = (song["singer"] as? [[String: Any]] ?? []).compactMap { text($0, "name").map(decodeHtml) }
        let album = ((song["album"] as? [String: Any]).flatMap { text($0, "name") } ?? text(song, "albumname"))
            .map(decodeHtml)
        return InboxPlaylistTrack(title: title, artists: artists, album: album,
                                  durationSec: int(song, "interval").flatMap { $0 > 0 ? $0 : nil })
    }

    /// QQ Music's HTML escapes (`&#127808;`, `&amp;`, `<br>`) as plain text.
    nonisolated static func decodeHtml(_ text: String) -> String {
        guard text.contains("&") || text.contains("<") else { return text.trimmingCharacters(in: .whitespacesAndNewlines) }
        var s = text.replacingOccurrences(of: #"<br\s*/?>"#, with: "\n", options: [.regularExpression, .caseInsensitive])
        guard let entity = try? NSRegularExpression(pattern: "&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]{2,6});") else {
            return s.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        let named = ["amp": "&", "lt": "<", "gt": ">", "quot": "\"", "apos": "'", "nbsp": " "]
        for match in entity.matches(in: s, range: NSRange(s.startIndex..., in: s)).reversed() {
            guard let whole = Range(match.range, in: s), let bodyRange = Range(match.range(at: 1), in: s) else { continue }
            let body = String(s[bodyRange])
            let value: String?
            if body.lowercased().hasPrefix("#x") {
                value = UInt32(body.dropFirst(2), radix: 16).flatMap(Unicode.Scalar.init).map { String(Character($0)) }
            } else if body.hasPrefix("#") {
                value = UInt32(body.dropFirst()).flatMap(Unicode.Scalar.init).map { String(Character($0)) }
            } else {
                value = named[body]
            }
            if let value { s.replaceSubrange(whole, with: value) }
        }
        return s.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    nonisolated static func text(_ object: [String: Any], _ key: String) -> String? {
        guard let s = object[key] as? String else { return nil }
        let t = s.trimmingCharacters(in: .whitespacesAndNewlines)
        return t.isEmpty ? nil : t
    }

    nonisolated static func int(_ object: [String: Any], _ key: String) -> Int? {
        if let n = object[key] as? NSNumber { return n.intValue }
        if let s = object[key] as? String { return Int(s) }
        return nil
    }

    nonisolated static func long(_ value: Any?) -> Int64? {
        if let n = value as? NSNumber { return n.int64Value }
        if let s = value as? String { return Int64(s) }
        return nil
    }

    private nonisolated static func digits(_ id: String) -> Bool { !id.isEmpty && id.allSatisfy(\.isASCII) && id.allSatisfy(\.isNumber) }

    private nonisolated static func https(_ s: String) -> String { s.hasPrefix("http://") ? "https://" + s.dropFirst(7) : s }
}
