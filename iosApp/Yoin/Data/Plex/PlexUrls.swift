import Foundation
import YoinShared

/// How a Plex picture or song is named inside the app: `https://<server>.<profile>.plex.invalid/…` (Android's
/// `PlexUrls`). Such an address says which account and what to load, never the token nor where the server is just now,
/// so it may go into a queue, Now Playing or a cache key. No name under `.invalid` can resolve: whatever hasn't been
/// taught to load one fails without a request. `PlexCoverLoader` and the player swap in the real address, with the
/// token in a header, as they send the request.
enum PlexUrls {
    private static let suffix = ".plex.invalid"
    private static let resized = "/photo/:/transcode"

    struct Owner: Equatable, Sendable {
        var serverId: String
        var profileId: String
    }

    /// A picture as `PlexClient.artwork` takes it.
    struct Picture: Equatable, Sendable {
        var path: String
        var sizePx: Int?
    }

    struct Song: Equatable, Sendable {
        var owner: Owner
        var ratingKey: String
        var sourceKbps: Int?
        var sizeBytes: Int64?
        var durationMs: Int64?
        /// `SongFormat`'s names; nil when the server didn't say.
        var codec: String?

        var rawId: String { "\(owner.serverId)_\(ratingKey)" }

        /// What the file's bytes are kept under: found again with no server to ask. The size is in it because a file
        /// can be replaced under the same id, and the halves of two files make no song.
        var fileCacheKey: String {
            "plex://\(owner.serverId)/song/\(ratingKey)" + (sizeBytes.map { "?size=\($0)" } ?? "")
        }
    }

    static func owner(of url: URL?) -> Owner? {
        guard let host = url?.host()?.lowercased(), host.hasSuffix(suffix) else { return nil }
        let labels = host.dropLast(suffix.count).split(separator: ".", omittingEmptySubsequences: false)
        guard labels.count == 2, !labels[0].isEmpty, !labels[1].isEmpty else { return nil }
        return Owner(serverId: String(labels[0]), profileId: String(labels[1]))
    }

    /// The picture at [coverArtId], shaped as the server's own address for it; nil when it is no picture's path.
    static func cover(profileId: String, serverId: String, coverArtId: String, sizePx: Int) -> URL? {
        guard coverArtId.hasPrefix("/") || PlexAddressRules.shared.isWebAddress(coverArtId) else { return nil }
        return make(serverId, profileId, resized, [("url", coverArtId), ("width", "\(sizePx)"), ("height", "\(sizePx)")])
    }

    static func picture(of url: URL) -> Picture? {
        guard owner(of: url) != nil else { return nil }
        let items = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
        guard let path = items.first(where: { $0.name == "url" })?.value else { return nil }
        return Picture(path: path, sizePx: items.first { $0.name == "width" }?.value.flatMap(Int.init))
    }

    /// What a picture's bytes are kept under: one entry whichever account or address it came by.
    static func coverCacheKey(_ url: URL) -> String? {
        guard let owner = owner(of: url), let p = picture(of: url) else { return nil }
        return "plex://\(owner.serverId)\(PlexSecrets.shared.redact(text: p.path))?size=\(p.sizePx ?? 0)"
    }

    static func song(profileId: String, serverId: String, ratingKey: String, sourceKbps: Int?, sizeBytes: Int64?,
                     durationMs: Int64?, codec: String?) -> URL? {
        make(serverId, profileId, "/song/\(ratingKey)",
             [("kbps", sourceKbps.map(String.init)), ("size", sizeBytes.map(String.init)),
              ("ms", durationMs.map(String.init)), ("codec", codec)])
    }

    static func song(of url: URL) -> Song? {
        guard let owner = owner(of: url), let c = URLComponents(url: url, resolvingAgainstBaseURL: false) else { return nil }
        let parts = c.path.split(separator: "/")
        guard parts.count == 2, parts[0] == "song" else { return nil }
        func value(_ name: String) -> String? { c.queryItems?.first { $0.name == name }?.value }
        return Song(owner: owner, ratingKey: String(parts[1]), sourceKbps: value("kbps").flatMap(Int.init),
                    sizeBytes: value("size").flatMap(Int64.init), durationMs: value("ms").flatMap(Int64.init),
                    codec: value("codec"))
    }

    private static func make(_ serverId: String, _ profileId: String, _ path: String, _ query: [(String, String?)]) -> URL? {
        var c = URLComponents()
        c.scheme = "https"
        c.host = "\(serverId).\(profileId)\(suffix)"
        c.path = path
        c.queryItems = query.compactMap { name, value in value.map { URLQueryItem(name: name, value: $0) } }
        return c.url
    }
}

private extension PlexAddressRules {
    /// A picture kept on another host than the server's.
    func isWebAddress(_ text: String) -> Bool {
        guard let url = URL(string: text), url.host()?.isEmpty == false else { return false }
        return url.scheme == "https" || url.scheme == "http"
    }
}
