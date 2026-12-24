import Foundation
import YoinShared

/*
 * Share elsewhere (long-press Share, docs/share-elsewhere.md; Android data/shareelsewhere): the song, album or artist
 * on screen is looked up on the other music services the listener keeps on in Settings › Smart assist › Magic links
 * & sharing, so a link a friend can open in their own app is two taps away. Nothing is picked for the listener: each
 * service's candidates show their own cover, title, album and length, and the listener chooses.
 */

/// What is shared: a song, an album or an artist. Raw values are Android's `ShareKind` names (the golden's).
enum ShareKind: String, Sendable, Hashable {
    case track = "Track", album = "Album", artist = "Artist"
}

/// The item the listener held Share on: the panel's reference (pinned at the top) and what every service is searched
/// for. [sourceName] names where it plays now ("Spotify", a server's name); [sourceService] is its service when it is
/// one of them (that service is not searched again), and [sourceUrl] its public web link when it has one (Spotify,
/// Apple Music), which song.link reads (Android `ShareSubject`).
struct ShareSubject: Hashable, Sendable {
    var kind: ShareKind
    var title: String
    var artist: String? = nil
    var album: String? = nil
    var durationSec: Int? = nil
    var trackCount: Int? = nil
    var year: Int? = nil
    var isrc: String? = nil
    var coverUrl: URL? = nil
    var sourceName: String? = nil
    var sourceService: OpenInLink.Service? = nil
    var sourceUrl: String? = nil

    /// The search every service starts with: a song's bare title and lead artist, an album's title and artist.
    var defaultQuery: String {
        switch kind {
        case .track:
            return TrackMatcher.shared.searchQuery(track: matchTrack) ?? title
        case .album:
            let lead = artist.flatMap { TrackMatcher.shared.splitArtists(artist: $0).first }
            return [title.trimmingCharacters(in: .whitespacesAndNewlines), lead].compactMap { $0 }.joined(separator: " ")
        case .artist:
            return title.trimmingCharacters(in: .whitespacesAndNewlines)
        }
    }

    /// The subject as the shared TrackMatcher reads a song.
    var matchTrack: MatchTrack {
        MatchTrack(id: "share:subject", title: title, artist: artist, album: album,
                   durationSec: durationSec.map { KotlinInt(int: Int32($0)) }, isrc: isrc)
    }
}

/// How a candidate compares to the subject. Never a pick: it orders the list and earns one badge.
enum ShareMatch: Int, Sendable, Hashable {
    /// The same ISRC: the same recording. The one badge the panel draws ("Same recording").
    case sameRecording
    /// Title, artist and length agree, and no version word differs (or song.link paired it).
    case likely
    /// Close, but another take ([ShareCandidate.otherVersion]) or a length off by more than a few seconds.
    case variant
    /// Something the search returned that doesn't look like it.
    case other

    /// Android's name for it (the golden's).
    var name: String {
        switch self {
        case .sameRecording: "SameRecording"
        case .likely: "Likely"
        case .variant: "Variant"
        case .other: "Other"
        }
    }
}

/// One link on one service. [url] is the clean web link copied or shared. [viaAggregate]: song.link paired it with
/// the subject (no search of ours found it). [match], [score] and [otherVersion] are filled by ShareElsewhereMatcher.
struct ShareCandidate: Hashable, Sendable, Identifiable {
    var service: OpenInLink.Service
    var kind: ShareKind
    var title: String
    var artist: String?
    var url: String
    var album: String? = nil
    var durationSec: Int? = nil
    var isrc: String? = nil
    var artworkUrl: String? = nil
    var year: Int? = nil
    var trackCount: Int? = nil
    var explicit = false
    var viaAggregate = false
    var match: ShareMatch = .other
    var score: Double = 0
    /// Its title names another version than the subject's (Remastered 2014 vs 2022 Mix, Live, Acoustic, 伴奏, TV
    /// size, THE FIRST TAKE…) and no ISRC says otherwise: labelled "Other version", never a service's lead while a
    /// same-version candidate exists.
    var otherVersion = false

    var id: String { url }
}

/// Why a service's search came back empty-handed.
enum ShareFailure: Sendable, Hashable { case network, timeout, rateLimited }

/// One service's part of the panel.
enum ServiceResult: Sendable, Hashable {
    case loading
    /// Ranked, best first; never empty.
    case found([ShareCandidate])
    case empty
    case failed(ShareFailure)
    /// Yoin can't search this service: a row that opens its own search for the url's query.
    case searchOnWeb(String)

    var candidates: [ShareCandidate]? {
        if case .found(let c) = self { c } else { nil }
    }

    var isSearchOnWeb: Bool {
        if case .searchOnWeb = self { true } else { false }
    }
}

struct ServiceSlot: Hashable, Sendable, Identifiable {
    var service: OpenInLink.Service
    var result: ServiceResult
    var id: OpenInLink.Service { service }
}

/// song.link's one page for every app: [serviceCount] apps it lists, nil until read.
enum AggregateState: Sendable, Hashable {
    case loading
    case ready(url: String, serviceCount: Int?)
    case unavailable
}

/// Loading: nothing back yet. Partial: some services are in. Done: every service answered (or failed).
enum SharePhase: String, Sendable { case loading = "Loading", partial = "Partial", done = "Done" }

/// One open panel's state (Android `ShareElsewhereState`).
struct ShareElsewhereState: Sendable, Hashable {
    var subject: ShareSubject
    var query: String
    var slots: [ServiceSlot]
    var aggregate: AggregateState
    /// A tile's own search words (its Search / re-pick), where the listener changed them for that service alone.
    var serviceQueries: [OpenInLink.Service: String] = [:]
    /// What the listener chose for a tile; otherwise it shows its best match.
    var picks: [OpenInLink.Service: ShareCandidate] = [:]
    /// The listener's friends' apps: their tiles come first among the services Yoin can search.
    var friends: Set<OpenInLink.Service> = []
    /// Services Yoin can't search (`ShareElsewhereSearcher.canSearch` false when the panel opened): never searched,
    /// they are full-width "去平台里搜" rows under every tile from the first frame, each opening the service's own
    /// search (`rows`).
    var unsearchable: Set<OpenInLink.Service> = []

    func queryFor(_ service: OpenInLink.Service) -> String { serviceQueries[service] ?? query }

    func slot(_ service: OpenInLink.Service) -> ServiceSlot? { slots.first { $0.service == service } }

    /// What [service]'s tile shows and shares: the listener's pick, else the best match.
    func shown(_ service: OpenInLink.Service) -> ShareCandidate? {
        picks[service] ?? slot(service)?.result.candidates?.first
    }

    /// How many links [service]'s search found besides the one its tile shows. A kept link is often not among them.
    func others(_ service: OpenInLink.Service) -> Int {
        let url = shown(service)?.url
        return slot(service)?.result.candidates?.filter { $0.url != url }.count ?? 0
    }

    /// Every service in the panel's fixed order: the services Yoin can search first, the listener's friends' apps
    /// leading (in their order), then the rest as `slots` hold them; after them every `unsearchable` service, in the
    /// same relative order ("用不了就放到最底下", owner 2026-12-16). Only that order decides where a service sits,
    /// never what it answered or when (YOI-99): a tile fills in where it stands, and one that found nothing stays put
    /// as a quiet tile of its own. `tiles` and `rows` split it.
    var cards: [ServiceSlot] {
        // A stable sort: the slots already hold the friends' apps in the listener's order.
        slots.enumerated().sorted { a, b in
            let ua = unsearchable.contains(a.element.service) ? 1 : 0
            let ub = unsearchable.contains(b.element.service) ? 1 : 0
            if ua != ub { return ua < ub }
            let fa = friends.contains(a.element.service) ? 0 : 1
            let fb = friends.contains(b.element.service) ? 0 : 1
            if fa != fb { return fa < fb }
            return a.offset < b.offset
        }.map(\.element)
    }

    /// The grid's tiles: the services Yoin searches, in `cards` order.
    var tiles: [ServiceSlot] { cards.filter { !unsearchable.contains($0.service) } }

    /// The "去平台里搜" rows under the grid: the `unsearchable` services, in `cards` order.
    var rows: [ServiceSlot] { cards.filter { unsearchable.contains($0.service) } }

    /// The listener changed the search: song.link's page names the subject, not the new words, so it steps aside.
    var queryEdited: Bool { query != subject.defaultQuery }

    var phase: SharePhase {
        // The rows are never searched: loading is every searched service still out.
        let searched = slots.filter { !unsearchable.contains($0.service) }
        let pending = slots.filter { $0.result == .loading }.count
        if !searched.isEmpty && searched.allSatisfy({ $0.result == .loading }) { return .loading }
        if pending > 0 || aggregate == .loading { return .partial }
        return .done
    }

    /// The aggregate banner, when it shows: ready and still about the subject.
    var aggregateCard: (url: String, serviceCount: Int?)? {
        guard case .ready(let url, let count) = aggregate, !queryEdited else { return nil }
        return (url, count)
    }

    /// Services Yoin can't search (their tiles open the service's own search).
    var webOnly: [ServiceSlot] { slots.filter(\.result.isSearchOnWeb) }

    /// Services that answered with nothing.
    var empty: [OpenInLink.Service] { slots.filter { $0.result == .empty }.map(\.service) }

    /// Every searched service is done and none found anything (and there is no aggregate banner). A tile that keeps
    /// its link through a search of its own that found nothing still has one to share.
    var nothingFound: Bool {
        let searched = slots.filter { !unsearchable.contains($0.service) }
        return !searched.isEmpty && phase == .done && aggregateCard == nil && !searched.contains { slot in
            switch slot.result {
            case .found, .failed: true
            default: picks[slot.service] != nil
            }
        }
    }
}

extension ShareElsewhereServices {
    /// [enabled] in panel order, less the subject's own service (its link is what plain Share sends); the listener's
    /// [friends] apps first, in their order (Android `ShareElsewhereServices.forSubject`).
    static func forSubject(_ subject: ShareSubject, enabled: Set<OpenInLink.Service>,
                           friends: [OpenInLink.Service] = []) -> [OpenInLink.Service] {
        orderByFriends(rest: order.filter { enabled.contains($0) && $0 != subject.sourceService }, friends: friends)
    }

    /// The service's own search page for [query] ([storefront]: Apple Music's two-letter region).
    static func webSearchUrl(_ service: OpenInLink.Service, query: String, storefront: String) -> String {
        let q = formEncoded(query.trimmingCharacters(in: .whitespacesAndNewlines))
        return switch service {
        case .spotify: "https://open.spotify.com/search/\(q)"
        case .appleMusic: "https://music.apple.com/\(storefront)/search?term=\(q)"
        case .tidal: "https://tidal.com/search?q=\(q)"
        case .qobuz: "https://play.qobuz.com/search?q=\(q)"
        case .qqMusic: "https://y.qq.com/n/ryqq/search?w=\(q)"
        case .netEaseMusic: "https://music.163.com/#/search/m/?s=\(q)"
        case .amazonMusic: "https://music.amazon.com/search/\(q)"
        case .lineMusic: "https://music.line.me/webapp/search?query=\(q)"
        case .deezer: "https://www.deezer.com/search/\(q)"
        }
    }

    /// What a share sends: "title — artist" (the plain Share's own line), then the link.
    static func shareText(title: String, artist: String?, url: String?) -> String {
        let line = [title, artist].compactMap { $0 }.filter { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
            .joined(separator: " — ")
        return url.map { "\(line)\n\($0)" } ?? line
    }

    /// Java's `URLEncoder.encode(…, UTF-8)` with "+" written "%20", as Android builds the URL: letters, digits and
    /// `.-*_` stay, everything else is percent-encoded from its UTF-8 bytes.
    static func formEncoded(_ text: String) -> String {
        var out = ""
        for byte in text.utf8 {
            switch byte {
            case UInt8(ascii: "a")...UInt8(ascii: "z"), UInt8(ascii: "A")...UInt8(ascii: "Z"),
                 UInt8(ascii: "0")...UInt8(ascii: "9"), UInt8(ascii: "."), UInt8(ascii: "-"),
                 UInt8(ascii: "*"), UInt8(ascii: "_"):
                out.append(Character(UnicodeScalar(byte)))
            default:
                out += String(format: "%%%02X", byte)
            }
        }
        return out
    }

    /// The listener's region as two letters ("JP", "CN"; "US" when the device names none): song.link's `userCountry`.
    static var region: String {
        let code = Locale.current.region?.identifier ?? ""
        return code.count == 2 ? code.uppercased() : "US"
    }

    /// [region] as an Apple Music storefront ("jp").
    static var storefront: String { region.lowercased() }
}
