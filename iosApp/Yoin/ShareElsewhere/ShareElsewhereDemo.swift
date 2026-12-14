#if DEBUG
import SwiftUI

/// QA screenshots of Share elsewhere (debug builds only): `-shareElsewhereDemo <mode>` opens the panel over Home with
/// made-up answers (no network; covers are the demo library's), Android's render fixtures in spirit
/// (ShareElsewhereFixtures.kt).
///
/// - `track`: a Spotify song: song.link's banner, Apple Music's same recording, QQ Music's likely match with two
///   more, NetEase's other version, Deezer failed (Retry), TIDAL and Amazon Music through song.link, Qobuz and LINE
///   MUSIC as "Search on …" rows.
/// - `friends`: the same with TIDAL and QQ Music picked as the friends' apps (their tiles first).
/// - `loading`: every service still searching.
/// - `repick`: `track` with QQ Music's re-pick sheet open.
/// - `edit`: `track` with the reference already the search field.
/// - `album`, `artist`: an album / an artist page's subject.
/// - `nothing`: a server's song nothing was found for.
/// - `bar`: no panel; the iPad detail column shows its round Share (the demo library has no links), held for `album`.
@MainActor
enum ShareElsewhereDemo {
    static var mode: String? { UserDefaults.standard.string(forKey: "shareElsewhereDemo") }

    static func launch(_ model: AppModel) {
        // `bar`: only the iPad detail column's Share button (PadShell); the panel waits for its hold.
        guard let mode, mode != "bar" else { return }
        Task {
            try? await Task.sleep(for: .milliseconds(1200))
            ShareElsewhereCenter.shared.presented = presentation(mode)
        }
    }

    static func presentation(_ mode: String) -> ShareElsewhereCenter.Presentation {
        let subject: ShareSubject = switch mode {
        case "album": albumSubject
        case "artist": artistSubject
        case "nothing": serverSubject
        default: trackSubject
        }
        let friends: [OpenInLink.Service] = mode == "friends" ? [.tidal, .qqMusic] : []
        let services = ShareElsewhereServices.forSubject(subject, enabled: Set(OpenInLink.Service.allCases), friends: friends)
        let session = ShareElsewhereSession(subject: subject, services: services,
                                            searcher: DemoSearcher(mode: mode),
                                            aggregate: mode == "nothing" ? nil : DemoAggregate(),
                                            region: "JP", friends: Set(friends))
        session.start()
        var p = ShareElsewhereCenter.Presentation(session: session)
        if mode == "repick" { p.repick = .qqMusic }
        if mode == "edit" { p.editing = true }
        return p
    }

    static let trackSubject = ShareSubject(kind: .track, title: "夜に駆ける", artist: "YOASOBI", album: "THE BOOK",
                                           durationSec: 261, year: 2021, isrc: "JPP301900716", coverUrl: URL(string: "mock:0"),
                                           sourceName: "Spotify", sourceService: .spotify,
                                           sourceUrl: "https://open.spotify.com/track/3dPtXHP0oXQ4HCWHsOA9js")
    static let albumSubject = ShareSubject(kind: .album, title: "THE BOOK", artist: "YOASOBI", trackCount: 10, year: 2021,
                                           coverUrl: URL(string: "mock:0"), sourceName: "Apple Music", sourceService: .appleMusic,
                                           sourceUrl: "https://music.apple.com/jp/album/the-book/1544390454")
    static let artistSubject = ShareSubject(kind: .artist, title: "YOASOBI", coverUrl: URL(string: "mock:3"),
                                            sourceName: "Spotify", sourceService: .spotify,
                                            sourceUrl: "https://open.spotify.com/artist/64tJ2EAv1R6UaZqc4iOCyj")
    static let serverSubject = ShareSubject(kind: .track, title: "Untitled Demo 4", artist: "Home Studio", album: "Sketches",
                                            durationSec: 187, coverUrl: URL(string: "mock:5"), sourceName: "music.local")

    /// Answers each service after a short, different wait, so the tiles arrive one by one.
    @MainActor
    final class DemoSearcher: ShareElsewhereSearcher {
        let mode: String
        init(mode: String) { self.mode = mode }

        func canSearch(_ service: OpenInLink.Service, kind: ShareKind) -> Bool {
            [.appleMusic, .qqMusic, .netEaseMusic, .deezer].contains(service)
        }

        func search(_ service: OpenInLink.Service, subject: ShareSubject, query: String) async throws -> [ShareCandidate] {
            if mode == "loading" {
                try await Task.sleep(for: .seconds(3600))
                return []
            }
            let wait: Double = switch service {
            case .appleMusic: 0.35
            case .qqMusic: 0.55
            case .netEaseMusic: 0.8
            default: 0.65
            }
            try await Task.sleep(for: .seconds(wait))
            if mode == "nothing" { return [] }
            if service == .deezer && mode != "album" && mode != "artist" { throw URLError(.timedOut) }
            switch subject.kind {
            case .track: return tracks(service)
            case .album: return albums(service)
            case .artist: return artists(service)
            }
        }

        func describe(_ service: OpenInLink.Service, kind: ShareKind, url: String) async -> ShareCandidate? {
            try? await Task.sleep(for: .seconds(0.3))
            guard service == .tidal else { return nil }
            return ShareCandidate(service: .tidal, kind: kind, title: kind == .album ? "THE BOOK" : "夜に駆ける",
                                  artist: "YOASOBI", url: url, durationSec: kind == .track ? 261 : nil,
                                  artworkUrl: "mock:0", viaAggregate: true)
        }

        private func c(_ service: OpenInLink.Service, _ title: String, _ artist: String = "YOASOBI", _ d: Int = 261,
                       isrc: String? = nil, art: Int = 0, album: String = "THE BOOK") -> ShareCandidate {
            ShareCandidate(service: service, kind: .track, title: title, artist: artist,
                           url: "https://\(service.storageName.lowercased()).example/\(title.hashValue)/\(artist.count)/\(d)",
                           album: album, durationSec: d, isrc: isrc, artworkUrl: "mock:\(art)")
        }

        private func tracks(_ service: OpenInLink.Service) -> [ShareCandidate] {
            switch service {
            case .appleMusic:
                [c(service, "夜に駆ける", isrc: "JPP301900716"), c(service, "夜に駆ける (Live)", "YOASOBI", 270, art: 2),
                 c(service, "Into The Night", art: 4, album: "E-SIDE")]
            case .qqMusic:
                [c(service, "夜に駆ける (向夜晚奔去)"), c(service, "夜に駆ける (伴奏)", art: 1),
                 c(service, "夜に駆ける (Piano Cover)", "Animenz", 276, art: 6, album: "Piano Covers")]
            case .netEaseMusic:
                [c(service, "夜に駆ける - From THE FIRST TAKE", "YOASOBI", 269, art: 3, album: "THE FIRST TAKE")]
            default: []
            }
        }

        private func albums(_ service: OpenInLink.Service) -> [ShareCandidate] {
            func a(_ title: String, art: Int, year: Int, n: Int) -> ShareCandidate {
                ShareCandidate(service: service, kind: .album, title: title, artist: "YOASOBI",
                               url: "https://\(service.storageName.lowercased()).example/album/\(title.hashValue)",
                               artworkUrl: "mock:\(art)", year: year, trackCount: n)
            }
            return switch service {
            case .qqMusic: [a("THE BOOK", art: 0, year: 2021, n: 10), a("THE BOOK 2", art: 1, year: 2021, n: 10)]
            case .netEaseMusic: [a("THE BOOK", art: 0, year: 2021, n: 10)]
            case .deezer: [a("THE BOOK", art: 0, year: 2021, n: 10), a("THE BOOK 3", art: 2, year: 2023, n: 11)]
            default: []
            }
        }

        private func artists(_ service: OpenInLink.Service) -> [ShareCandidate] {
            [ShareCandidate(service: service, kind: .artist, title: "YOASOBI", artist: nil,
                            url: "https://\(service.storageName.lowercased()).example/artist/yoasobi", artworkUrl: "mock:3")]
        }
    }

    /// song.link's answer for the demo song: TIDAL, Amazon Music and the rest.
    final class DemoAggregate: AggregateLinkClient {
        func links(sourceUrl: String, kind: ShareKind, region: String) async throws -> AggregateLinks? {
            try await Task.sleep(for: .seconds(0.45))
            let page = AggregateLinks.pageUrlFor(sourceUrl, kind: kind) ?? "https://song.link/demo"
            return AggregateLinks(pageUrl: page, platforms: [
                "spotify": "https://open.spotify.com/track/3dPtXHP0oXQ4HCWHsOA9js",
                "appleMusic": "https://music.apple.com/jp/song/1508562516",
                "tidal": "https://tidal.com/browse/track/138223489",
                "amazonMusic": "https://music.amazon.com/tracks/B0863ZN5VF",
                "deezer": "https://www.deezer.com/track/918735562",
                "youtube": "https://www.youtube.com/watch?v=x8VYWazR5mE",
                "youtubeMusic": "https://music.youtube.com/watch?v=x8VYWazR5mE",
                "pandora": "https://www.pandora.com/demo",
                "soundcloud": "https://soundcloud.com/demo",
            ])
        }
    }
}
#endif
