import Foundation

/// One HTTP GET for Share elsewhere: the status and the body (Android's OkHttp calls with a bounded read). Injected,
/// so the tests hand recorded answers.
typealias ShareFetch = @Sendable (_ request: URLRequest) async throws -> (status: Int, body: Data)

enum ShareHTTP {
    /// Generic, the same for everyone (Android's): nothing that tells one listener from another.
    static let browserUserAgent =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

    /// Its own ephemeral session: no cookies, no cache, no other request's headers; a call gives up after 10 s
    /// (the session's own timeouts sit under it).
    static let session: URLSession = {
        let c = URLSessionConfiguration.ephemeral
        c.httpCookieAcceptPolicy = .never
        c.httpShouldSetCookies = false
        c.httpCookieStorage = nil
        c.urlCache = nil
        c.timeoutIntervalForRequest = 10
        c.timeoutIntervalForResource = 10
        return URLSession(configuration: c)
    }()

    static let live: ShareFetch = { request in
        let (data, response) = try await session.data(for: request)
        return ((response as? HTTPURLResponse)?.statusCode ?? 0, data)
    }

    /// The body's first [max] bytes as text (Android reads a bounded window).
    static func text(_ body: Data, max: Int) -> String {
        String(decoding: body.count > max ? body.prefix(max) : body, as: UTF8.self)
    }
}

/// song.link (Odesli)'s answer for one link: its page for every app ([pageUrl]), each platform's own link by Odesli's
/// platform key ("spotify", "appleMusic", "tidal", "amazonMusic"…), and the ISRC when Odesli names it.
struct AggregateLinks: Hashable, Sendable {
    var pageUrl: String
    var platforms: [String: String]
    var isrc: String? = nil

    func urlFor(_ service: OpenInLink.Service) -> String? { Self.platformKey(service).flatMap { platforms[$0] } }

    /// Odesli's key for [service]; nil for the services it doesn't cover (Qobuz, QQ Music, NetEase, LINE).
    static func platformKey(_ service: OpenInLink.Service) -> String? {
        switch service {
        case .spotify: "spotify"
        case .appleMusic: "appleMusic"
        case .tidal: "tidal"
        case .amazonMusic: "amazonMusic"
        case .deezer: "deezer"
        case .qobuz, .qqMusic, .netEaseMusic, .lineMusic: nil
        }
    }

    /// song.link's page for [sourceUrl] without asking it anything: `song.link/s/<Spotify id>`, `song.link/i/<Apple
    /// Music id>` (album.link for albums). Odesli builds the page on its first visit, so this is a working link even
    /// when the read fails. Nil for other services and for artists.
    static func pageUrlFor(_ sourceUrl: String, kind: ShareKind) -> String? {
        guard kind != .artist, let link = OpenInLink.parse(sourceUrl) else { return nil }
        guard link.kind == (kind == .track ? .track : .album) else { return nil }
        let host = kind == .track ? "song.link" : "album.link"
        switch link.service {
        case .spotify: return "https://\(host)/s/\(link.id)"
        case .appleMusic: return "https://\(host)/i/\(link.id)"
        default: return nil
        }
    }
}

/// A 429: song.link asks us to slow down; the banner is left out until the next open.
struct AggregateRateLimited: Error {}

/// Reads song.link's page for a Spotify / Apple Music / TIDAL… link.
protocol AggregateLinkClient: Sendable {
    /// song.link's links for [sourceUrl], or nil when it knows nothing of it. Throws on failure.
    func links(sourceUrl: String, kind: ShareKind, region: String) async throws -> AggregateLinks?
}

/// [AggregateLinkClient] over HTTP (docs/share-elsewhere.md, "song.link"; Android `OdesliHttpClient`):
///
/// 1. The public API, `api.song.link/v1-alpha.1/links?url=…&userCountry=…`. Since late 2026 it answers 401
///    (`PUBLIC_API_ACCESS_DEPRECATED`) without a key, so a 401/403 retires it for the rest of the process.
/// 2. song.link's own page for the link (`song.link/<url>`, the page a friend opens), whose server-rendered data
///    lists the same per-platform links. Read in a bounded window; no cookie, no account, a generic user agent.
final class OdesliHttpClient: AggregateLinkClient, @unchecked Sendable {
    private let fetch: ShareFetch
    private let apiBase: String
    private let pageBase: String
    private let lock = NSLock()
    private var apiRetired = false

    static let pageBytes = 1536 * 1024
    static let apiBytes = 1024 * 1024

    init(fetch: @escaping ShareFetch = ShareHTTP.live,
         apiBase: String = "https://api.song.link/v1-alpha.1/links",
         pageBase: String = "https://song.link/") {
        self.fetch = fetch
        self.apiBase = apiBase
        self.pageBase = pageBase
    }

    private var retired: Bool {
        get { lock.withLock { apiRetired } }
        set { lock.withLock { apiRetired = newValue } }
    }

    func links(sourceUrl: String, kind: ShareKind, region: String) async throws -> AggregateLinks? {
        if !retired, var components = URLComponents(string: apiBase) {
            components.queryItems = [
                URLQueryItem(name: "url", value: sourceUrl),
                URLQueryItem(name: "userCountry", value: region.uppercased()),
                URLQueryItem(name: "songIfSingle", value: "true"),
            ]
            if let url = components.url {
                var request = URLRequest(url: url)
                request.setValue("application/json", forHTTPHeaderField: "Accept")
                let (status, body) = try await fetch(request)
                switch status {
                case 200:
                    if let found = Self.parseApi(ShareHTTP.text(body, max: Self.apiBytes)) { return found }
                case 401, 403:
                    retired = true
                case 400, 404:
                    return nil
                case 429:
                    throw AggregateRateLimited()
                default:
                    throw URLError(.badServerResponse)
                }
            }
        }
        guard let url = URL(string: pageBase + sourceUrl) else { return nil }
        var request = URLRequest(url: url)
        request.setValue(ShareHTTP.browserUserAgent, forHTTPHeaderField: "User-Agent")
        request.setValue("text/html", forHTTPHeaderField: "Accept")
        request.setValue("en", forHTTPHeaderField: "Accept-Language")
        let (status, body) = try await fetch(request)
        switch status {
        case 429: throw AggregateRateLimited()
        case 404: return nil
        case 200..<300: return Self.parsePage(ShareHTTP.text(body, max: Self.pageBytes))
        default: throw URLError(.badServerResponse)
        }
    }

    /// The API's JSON: `pageUrl` and `linksByPlatform.<key>.url`.
    static func parseApi(_ body: String) -> AggregateLinks? {
        guard let root = ShareJSON.object(body), let pageUrl = ShareJSON.str(root, "pageUrl") else { return nil }
        var platforms: [String: String] = [:]
        for (key, value) in (root["linksByPlatform"] as? [String: Any]) ?? [:] {
            if let obj = value as? [String: Any], let url = ShareJSON.str(obj, "url") { platforms[key] = url }
        }
        return AggregateLinks(pageUrl: pageUrl, platforms: platforms)
    }

    /// The page's server data: `props.pageProps.pageData` with `pageUrl`, `sections[].links[]` and `entityData`.
    static func parsePage(_ html: String) -> AggregateLinks? {
        let marker = "<script id=\"__NEXT_DATA__\" type=\"application/json\">"
        guard let start = html.range(of: marker),
              let end = html.range(of: "</script>", range: start.upperBound..<html.endIndex) else { return nil }
        let data = String(html[start.upperBound..<end.lowerBound])
        guard let root = ShareJSON.object(data),
              let pageData = ((root["props"] as? [String: Any])?["pageProps"] as? [String: Any])?["pageData"] as? [String: Any],
              let pageUrl = ShareJSON.str(pageData, "pageUrl") else { return nil }
        var platforms: [String: String] = [:]
        for section in (pageData["sections"] as? [Any]) ?? [] {
            for link in ((section as? [String: Any])?["links"] as? [Any]) ?? [] {
                guard let obj = link as? [String: Any], let platform = ShareJSON.str(obj, "platform"),
                      let url = ShareJSON.str(obj, "url"), platforms[platform] == nil else { continue }
                platforms[platform] = url
            }
        }
        let isrc = (pageData["entityData"] as? [String: Any]).flatMap { ShareJSON.str($0, "isrc") }
        return AggregateLinks(pageUrl: pageUrl, platforms: platforms, isrc: isrc)
    }
}

/// The few JSON reads the parsers share: a non-blank string, a whole number, an object's array.
enum ShareJSON {
    static func object(_ text: String) -> [String: Any]? {
        guard let data = text.data(using: .utf8) else { return nil }
        return (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
    }

    static func object(_ data: Data) -> [String: Any]? {
        (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
    }

    /// A non-blank string; a number is read as its text (kotlinx `contentOrNull`).
    static func str(_ obj: [String: Any], _ key: String) -> String? {
        let value: String? = switch obj[key] {
        case let s as String: s
        case let n as NSNumber where !(n === kCFBooleanTrue || n === kCFBooleanFalse): n.stringValue
        case let b as Bool: b ? "true" : "false"
        default: nil
        }
        guard let value, !value.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
        return value
    }

    /// A whole number (kotlinx `intOrNull`: a number, or a string of digits).
    static func int(_ obj: [String: Any], _ key: String) -> Int? {
        switch obj[key] {
        case let n as NSNumber where !(n === kCFBooleanTrue || n === kCFBooleanFalse):
            let d = n.doubleValue
            return d == d.rounded() ? Int(exactly: d) : nil
        case let s as String: return Int(s)
        default: return nil
        }
    }

    static func objects(_ obj: [String: Any]?, _ key: String) -> [[String: Any]] {
        ((obj?[key] as? [Any]) ?? []).compactMap { $0 as? [String: Any] }
    }
}
