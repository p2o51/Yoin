import Foundation
import YoinShared

/// Reads a Navidrome public share's page (no login, no cookies, no credentials: navidrome server/public/; Android
/// NavidromeShareReader). The page is parsed by `:shared`'s `YoinNavidromeSharePage`, the same rules Android reads it
/// by; the network stays here. An unknown share answers 404 and an expired one 410 ("Share not found", "Share not
/// available anymore"); either reads as gone for any link of a share's shape, so a new link that's already dead says
/// the share has expired rather than that it isn't music.
struct NavidromeShareReader: Sendable {
    struct Page: Sendable {
        var code: Int
        var body: String
    }

    enum Read {
        case ok(YoinNavidromeShareInfo)
        /// The share is gone: deleted, expired, or holding nothing any more.
        case gone
        /// The page isn't a Navidrome share (another site's /share/ page).
        case notAShare
        /// No answer now (offline, the server down): try again later.
        case unreachable
    }

    /// One GET of a page: its status and (at most a couple of MB of) its body. Throws when unreachable.
    var fetch: @Sendable (URL) async throws -> Page

    static let maxPageBytes = 2 * 1024 * 1024
    static let timeout: TimeInterval = 12

    /// Over an ephemeral session: no cookies, no cache, no credentials (a share is public).
    static let live = NavidromeShareReader { url in
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: timeout)
        request.setValue("text/html", forHTTPHeaderField: "Accept")
        let (data, response) = try await session.data(for: request)
        let code = (response as? HTTPURLResponse)?.statusCode ?? 200
        let body = String(decoding: data.prefix(maxPageBytes), as: UTF8.self)
        return Page(code: code, body: body)
    }

    static let session: URLSession = {
        let config = URLSessionConfiguration.ephemeral
        config.httpCookieAcceptPolicy = .never
        config.httpShouldSetCookies = false
        config.urlCredentialStorage = nil
        config.timeoutIntervalForRequest = timeout
        return URLSession(configuration: config)
    }()

    /// On the main actor: the share's Kotlin objects stay there; only the fetch runs off it.
    @MainActor
    func read(_ link: YoinNavidromeShareLink) async -> Read {
        guard let url = URL(string: link.pageUrl) else { return .notAShare }
        let page: Page
        do {
            page = try await fetch(url)
        } catch {
            return .unreachable
        }
        // The link has a share's shape (it parsed as one): "not found" or "gone" is a share that's gone, whatever the
        // page says (Navidrome's "Share not found", a proxy's own 404 page; Android 3b04e29a6).
        if page.code == 404 || page.code == 410 { return .gone }
        if page.code >= 500 { return .unreachable }
        guard (200...299).contains(page.code) else { return .notAShare }
        guard let info = YoinNavidromeSharePage.shared.decode(html: page.body, link: link) else { return .notAShare }
        return info.tracks.isEmpty ? .gone : .ok(info)
    }
}

/// What a share becomes in the Inbox (Android NavidromeShareKeep): the entry's draft, its own audio, and (several
/// tracks) its songs.
struct NavidromeShareKeep {
    var draft: InboxDraft
    var original: (_ entryId: String, _ now: Int64) -> InboxOriginal
    var songs: [InboxPlaylistTrack]?
}

/// A share's link, read into the Inbox's shapes (Android NavidromeShares).
enum NavidromeShares {
    /// What the Inbox names a share's service on its rows ("Navidrome 分享"). A product name: not translated.
    static let service = "Navidrome"
    /// `InboxPlaylist.service` of a share's songs (no `OpenInLink.Service` has this name; Android ORIGINAL_SERVICE).
    static let playlistService = "navidrome"

    /// The first share link in [text]; nil when it holds none.
    static func find(_ text: String) -> YoinNavidromeShareLink? { YoinNavidromeShareParser.shared.findFirst(text: text) }

    /// A link into a Navidrome web app's own pages (it needs the owner's login): its host; nil when [text] holds none.
    static func loginHost(_ text: String) -> String? {
        YoinNavidromeShareParser.shared.findLoginLink(text: text).flatMap { YoinNavidromeShareParser.shared.hostOf(url: $0) }
    }

    /// [url]'s host as an own server is compared on (lower case, no port).
    static func host(of url: String) -> String? { YoinNavidromeShareParser.shared.hostOf(url: url) }

    /// A share's second line from its tracks' artists (Android FeatureGraph's artistLine): the first two, "and
    /// others" past them ("A、B 等"); empty with none.
    static func artistLine(_ artists: [String]) -> String {
        var seen = Set<String>()
        let distinct = artists.map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty && seen.insert($0.lowercased()).inserted }
        switch distinct.count {
        case 0: return ""
        case 1: return distinct[0]
        case 2: return InboxTextListCopy.artistsTwo(distinct[0], distinct[1])
        default: return InboxTextListCopy.artistsMore(distinct[0], distinct[1])
        }
    }

    /// [info] read from [link] as an entry: one track is a song; tracks all on one album are that album; anything else
    /// is a playlist named by the share's description (else its page title), [artistLine] its second line.
    static func keep(_ link: YoinNavidromeShareLink, _ info: YoinNavidromeShareInfo,
                     artistLine: ([String]) -> String = NavidromeShares.artistLine) -> NavidromeShareKeep {
        let tracks = info.tracks
        let first = tracks[0]
        let artists = tracks.map(\.artist).filter { !$0.trimmingCharacters(in: .whitespaces).isEmpty }
        let kind: InboxKind = tracks.count == 1 ? .song : (info.oneAlbum ? .album : .playlist)
        let px = YoinNavidromeShareLink.companion.COVER_PX
        let cover = info.imageUrl ?? link.coverUrl(token: first.token, size: px)
        let distinct = Set(artists.map { $0.lowercased() })
        let draft: InboxDraft = switch kind {
        case .song:
            InboxDraft(kind: .song, title: first.title, artist: first.artist, album: first.album,
                       artworkUrl: link.coverUrl(token: first.token, size: px),
                       durationSec: first.durationSec.map { Int($0.int32Value) },
                       origin: .shared, originService: service, linkUrl: link.pageUrl)
        case .album:
            InboxDraft(kind: .album, title: first.album ?? "",
                       artist: distinct.count == 1 ? artists[0] : artistLine(artists), artworkUrl: cover,
                       origin: .shared, originService: service, linkUrl: link.pageUrl)
        default:
            InboxDraft(kind: .playlist, title: info.description_ ?? info.title ?? link.shareId, artist: artistLine(artists),
                       artworkUrl: cover, origin: .shared, originService: service, linkUrl: link.pageUrl)
        }
        let songs: [InboxPlaylistTrack]? = tracks.count > 1 ? tracks.map { t in
            InboxPlaylistTrack(title: t.title, artists: t.artist.isEmpty ? [] : [t.artist], album: t.album,
                               durationSec: t.durationSec.map { Int($0.int32Value) })
        } : nil
        return NavidromeShareKeep(draft: draft, original: { id, now in original(id, link, info, now: now) }, songs: songs)
    }

    static func original(_ entryId: String, _ link: YoinNavidromeShareLink, _ info: YoinNavidromeShareInfo,
                         now: Int64) -> InboxOriginal {
        InboxOriginal(
            entryId: entryId, type: .navidromeShare, pageUrl: link.pageUrl,
            tracks: info.tracks.map { t in
                InboxOriginalTrack(title: t.title, artist: t.artist, album: t.album,
                                   durationSec: t.durationSec.map { Int($0.int32Value) }, source: t.token)
            },
            coverUrl: info.imageUrl, downloadable: info.downloadable, readAt: now)
    }

    /// The songs a share of several tracks keeps beside its entry, as a kept playlist.
    static func playlist(_ songs: [InboxPlaylistTrack], now: Int64) -> InboxPlaylist {
        InboxPlaylist(service: playlistService, totalTracks: songs.count, tracks: songs, readAt: now)
    }
}

extension InboxEntry {
    /// Kept from a Navidrome public share link (Inbox phase 2): it carries the share's own audio.
    var fromNavidromeShare: Bool {
        guard let linkUrl, originService == NavidromeShares.service else { return false }
        return YoinNavidromeShareParser.shared.parse(url: linkUrl) != nil
    }
}
