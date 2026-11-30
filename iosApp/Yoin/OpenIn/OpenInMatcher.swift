import Foundation
import YoinShared

/// Derives clean search keywords from resolved metadata or link URLs for cross-service
/// Catalog / Library Search (Android OpenInMatcher, docs/open-in-yoin.md).
enum OpenInMatcher {
    private static let structuralSegments: Set<String> = [
        "browse", "www.qobuz.com", "open.qobuz.com", "tidal.com",
    ]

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

    /// Offline keyword fallback from a URL slug when metadata lookup yields nothing.
    static func offlineKeyword(for link: OpenInLink) -> String? {
        let path = link.url.split(separator: "?", maxSplits: 1).first.map(String.init) ?? link.url
        let clean = path.split(separator: "#", maxSplits: 1).first.map(String.init) ?? path
        let segments = clean.split(separator: "/").map(String.init).filter { !$0.isEmpty }
        let rawSlug: String?
        switch link.service {
        case .appleMusic:
            let kindSegments: Set<String> = ["album", "song", "artist", "playlist"]
            if let kindIdx = segments.firstIndex(where: { kindSegments.contains($0.lowercased()) }) {
                let rest = Array(segments.dropFirst(kindIdx + 1))
                rawSlug = rest.count >= 2 ? rest[rest.count - 2] : nil
            } else {
                rawSlug = nil
            }
        case .tidal, .qobuz, .amazonMusic:
            if let idIdx = segments.lastIndex(where: { $0.caseInsensitiveCompare(link.id) == .orderedSame }) {
                if link.service == .amazonMusic, idIdx < segments.count - 1 {
                    rawSlug = segments[idIdx + 1]
                } else if idIdx >= 2, !structuralSegments.contains(segments[idIdx - 2].lowercased()) {
                    rawSlug = segments[idIdx - 1]
                } else {
                    rawSlug = nil
                }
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
}
