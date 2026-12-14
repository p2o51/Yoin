import Foundation

/// The release an album barcode names: its title, credited artists, year, track count and front cover.
struct BarcodeRelease: Hashable, Sendable {
    var title: String
    var artist: String
    var year: Int?
    var trackCount: Int?
    /// Cover Art Archive's front cover for the release (may 404 when MusicBrainz has none).
    var coverUrl: String?
}

/// An album by its EAN / UPC barcode, from MusicBrainz (`GET /ws/2/release?query=barcode:…`; Android
/// MusicBrainzBarcodeClient): free, no key, the same service and manners as `MusicBrainzIsrcClient` (one request
/// a second, the same User-Agent naming the app and its public repository, nothing about the listener).
actor MusicBrainzBarcodeClient {
    static let shared = MusicBrainzBarcodeClient()

    private let session: URLSession
    private let baseURL: URL
    private let minGapSeconds: TimeInterval
    private var lastRequestAt: TimeInterval?

    init(session: URLSession = .shared, baseURL: URL = URL(string: "https://musicbrainz.org")!, minGapSeconds: TimeInterval = 1.1) {
        self.session = session
        self.baseURL = baseURL
        self.minGapSeconds = minGapSeconds
    }

    /// Digits only, as an EAN-13, UPC-A or EAN-8 has them; nil for anything else.
    nonisolated static func normalize(_ barcode: String) -> String? {
        let digits = barcode.filter(\.isASCII).filter(\.isNumber)
        return (8...14).contains(digits.count) ? digits : nil
    }

    /// The release, or nil when MusicBrainz doesn't know the code. Throws on a network or server failure.
    func release(_ barcode: String) async throws -> BarcodeRelease? {
        guard let code = Self.normalize(barcode) else { return nil }
        let now = ProcessInfo.processInfo.systemUptime
        if let last = lastRequestAt, now - last < minGapSeconds {
            try await Task.sleep(for: .seconds(minGapSeconds - (now - last)))
        }
        defer { lastRequestAt = ProcessInfo.processInfo.systemUptime }
        guard var c = URLComponents(url: baseURL.appendingPathComponent("ws/2/release"), resolvingAgainstBaseURL: false) else { return nil }
        c.queryItems = [URLQueryItem(name: "query", value: "barcode:\(code)"), URLQueryItem(name: "fmt", value: "json"),
                        URLQueryItem(name: "limit", value: "5")]
        guard let url = c.url else { return nil }
        var request = URLRequest(url: url, timeoutInterval: 15)
        request.setValue(MusicBrainzIsrcClient.userAgent, forHTTPHeaderField: "User-Agent")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        let (data, response) = try await session.data(for: request)
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        if status == 404 { return nil }
        guard (200..<300).contains(status) else { throw InboxWriteError(message: "MusicBrainz \(status)") }
        return Self.parse(data)
    }

    /// The first titled release of the answer (Android `parse`).
    nonisolated static func parse(_ data: Data) -> BarcodeRelease? {
        guard let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let releases = root["releases"] as? [[String: Any]],
              let release = releases.first(where: { ($0["title"] as? String)?.trimmingCharacters(in: .whitespaces).isEmpty == false }),
              let title = release["title"] as? String else { return nil }
        let credits = release["artist-credit"] as? [[String: Any]] ?? []
        let artist = credits.map { (($0["name"] as? String) ?? "") + (($0["joinphrase"] as? String) ?? "") }
            .joined().trimmingCharacters(in: .whitespaces)
        let year = (release["date"] as? String).flatMap { Int($0.prefix(4)) }
        let tracks = release["track-count"] as? Int
        let cover = (release["id"] as? String).map { "https://coverartarchive.org/release/\($0)/front-500" }
        return BarcodeRelease(title: title.trimmingCharacters(in: .whitespaces), artist: artist, year: year,
                              trackCount: tracks, coverUrl: cover)
    }
}
