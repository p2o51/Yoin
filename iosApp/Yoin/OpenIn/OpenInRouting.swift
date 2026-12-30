import Foundation
import YoinShared

/*
 * "Open in Yoin" and the clipboard music-link card (docs/open-in-yoin.md; Android data/openin). The links
 * are read by the shared Kotlin parser (`:shared` openin: YoinMusicLinkParser, YoinSpotifyPageParser), the
 * same rules as Android; what follows is the iOS side: where a link goes, what it names, the card.
 */

/// A music link as Swift keeps it: the shared parser's `YoinMusicLink`, copied into a Sendable value.
struct OpenInLink: Hashable, Sendable {
    /// In the shared `YoinMusicLinkService` order (Android's Magic links switches list them so).
    enum Service: String, Sendable, CaseIterable {
        case spotify, appleMusic, tidal, qobuz, qqMusic, netEaseMusic, amazonMusic, lineMusic, deezer
    }
    enum Kind: String, Sendable { case track, album, playlist, artist, shortLink }

    var service: Service
    var kind: Kind
    /// The service's own id (or a short link's code/path).
    var id: String
    /// Storefront / region TLD the URL names (`jp` for Apple Music, `co.jp` for Amazon Music); nil otherwise.
    var storefront: String?
    /// The link as it was found (what a short link is followed from).
    var url: String
    /// "Service:Kind:id" as the shared link spells it: the same item whatever the link's decorations.
    var key: String
    /// The service's canonical web URL for the item (a short link: [url]).
    var canonicalUrl: String

    var needsRedirectResolution: Bool { kind == .shortLink }

    var httpURL: URL? {
        guard let parsed = URL(string: url),
              let scheme = parsed.scheme?.lowercased(),
              scheme == "http" || scheme == "https" else { return nil }
        return parsed
    }

    init?(_ link: YoinMusicLink) {
        guard let mappedService: Service = switch link.service {
        case .spotify: .spotify
        case .applemusic: .appleMusic
        case .tidal: .tidal
        case .qobuz: .qobuz
        case .qqmusic: .qqMusic
        case .neteasemusic: .netEaseMusic
        case .amazonmusic: .amazonMusic
        case .linemusic: .lineMusic
        case .deezer: .deezer
        default: nil
        } else {
            return nil
        }
        service = mappedService
        kind = switch link.kind {
        case .track: .track
        case .album: .album
        case .playlist: .playlist
        case .artist: .artist
        default: .shortLink
        }
        id = link.id
        storefront = link.storefront
        url = link.url
        key = link.key
        canonicalUrl = link.canonicalUrl
    }

    /// The first supported link in [text] (shared text, the clipboard), by the shared parser. Never throws.
    static func findFirst(_ text: String) -> OpenInLink? {
        YoinMusicLinkParser.shared.findFirst(text: text).flatMap(OpenInLink.init)
    }

    /// [value] read as one link (a redirect's target), or nil.
    static func parse(_ value: String) -> OpenInLink? {
        YoinMusicLinkParser.shared.parse(value: value).flatMap(OpenInLink.init)
    }

    /// The storefront a catalog read uses when the link names none (`YoinMusicLink.DEFAULT_STOREFRONT`).
    static var defaultStorefront: String { YoinMusicLink.companion.DEFAULT_STOREFRONT }

    /// The service's name as the card says it ("Spotify link in clipboard").
    var serviceName: String { service.displayName }
}

extension OpenInLink.Service {
    /// The service's name as Yoin writes it (the card, Smart assist › Magic links & sharing).
    var displayName: String {
        switch self {
        case .spotify: Profile.Service.spotify.name
        case .appleMusic: Profile.Service.appleMusic.name
        case .tidal: "TIDAL"
        case .qobuz: "Qobuz"
        case .qqMusic: String(localized: "QQ Music")
        case .netEaseMusic: String(localized: "NetEase Cloud Music")
        case .amazonMusic: "Amazon Music"
        case .lineMusic: "LINE MUSIC"
        case .deezer: "Deezer"
        }
    }
}

extension OpenInLink.Service {
    /// The Yoin account service that opens a link from this service directly, or `nil` for search-only services.
    var profileService: Profile.Service? {
        switch self {
        case .spotify: .spotify
        case .appleMusic: .appleMusic
        case .tidal, .qobuz, .qqMusic, .netEaseMusic, .amazonMusic, .lineMusic, .deezer: nil
        }
    }

    /// The shared `YoinMusicLinkService` name ("AppleMusic", "Deezer"): what the stores keep, as Android's do.
    var storageName: String {
        switch self {
        case .spotify: "Spotify"
        case .appleMusic: "AppleMusic"
        case .tidal: "Tidal"
        case .qobuz: "Qobuz"
        case .qqMusic: "QQMusic"
        case .netEaseMusic: "NetEaseMusic"
        case .amazonMusic: "AmazonMusic"
        case .lineMusic: "LineMusic"
        case .deezer: "Deezer"
        }
    }

    init?(storageName: String) {
        guard let match = Self.allCases.first(where: { $0.storageName == storageName }) else { return nil }
        self = match
    }

    /// Yoin's provider token for the service's ids (`MediaId.provider`).
    var provider: String { profileService?.provider ?? "" }

    var kotlinService: YoinMusicLinkService {
        switch self {
        case .spotify: .spotify
        case .appleMusic: .applemusic
        case .tidal: .tidal
        case .qobuz: .qobuz
        case .qqMusic: .qqmusic
        case .netEaseMusic: .neteasemusic
        case .amazonMusic: .amazonmusic
        case .lineMusic: .linemusic
        case .deezer: .deezer
        }
    }
}

extension OpenInLink.Kind {
    var kotlinKind: YoinMusicLinkKind {
        switch self {
        case .track: .track
        case .album: .album
        case .playlist: .playlist
        case .artist: .artist
        case .shortLink: .shortlink
        }
    }
}

extension Profile.Service {
    /// Yoin's provider token for this service's ids (`MediaId.provider`).
    var provider: String {
        switch self {
        case .spotify: SpotifyMapping.provider
        case .appleMusic: AppleMusicMapping.provider
        case .subsonic: "subsonic"
        case .plex: PlexSource.provider
        }
    }
}

/// Where a link goes (owner 2026-11-24, updated 2026-11-29): by default it stays on the user's current
/// account (or their sole account when only one is configured). An account on the link's service is a hit,
/// opening directly; any other account is found, searching on that account for the user to choose. Switching
/// to another account from the Split Button menu uses `OpenInRouting.routeToProfile`.
enum OpenInTarget: Hashable, Sendable {
    case hit(profileId: String, profileName: String, service: Profile.Service)
    case found(profileId: String, profileName: String, service: Profile.Service)

    var isHit: Bool { if case .hit = self { true } else { false } }

    var profileId: String {
        switch self {
        case .hit(let id, _, _), .found(let id, _, _): id
        }
    }

    var profileName: String {
        switch self {
        case .hit(_, let name, _), .found(_, let name, _): name
        }
    }

    var service: Profile.Service {
        switch self {
        case .hit(_, _, let s), .found(_, _, let s): s
        }
    }
}

/// What a hit does with its item, by the raw id on the link's own service.
enum OpenInHitAction: Hashable, Sendable {
    case openTrack(String)
    case openAlbum(String)
    case openArtist(String)
    case openPlaylist(String)
}

/// What opening [link] directly from Library search does when it matches the search service.
enum OpenInSearchAction: Equatable, Sendable {
    case openAlbum(String)
    case openArtist(String)
    case openPlaylist(String)
    case lookupTrackAlbum(service: OpenInLink.Service, trackId: String)
}

/// Where Open in Yoin takes a link (Android OpenInWay, owner 2026-12-09): a playlist's or artist's name is never
/// searched on another service.
enum OpenInWay: Equatable, Sendable {
    /// A playlist or artist on an account on its own service (switched to first when not in use).
    case hit(OpenInTarget)
    /// A song, album, or unresolved short link: opened on its service when in use, else searched there.
    case routed
    /// A playlist or artist nothing in Yoin opens: its canonical URL in the service's app or the browser.
    case external(String)
}

/// What the card's button does, in the one word it says (Android OpenInAction, `OpenInPrompt.action`).
enum OpenInAction: Equatable, Sendable {
    /// Opens in Yoin, on an account on the link's service.
    case open
    /// Searches for it on the account in use, which is on another service.
    case search
    /// Leaves Yoin: the link in its service's app, or else the browser.
    case outside
}

enum OpenInRouting {
    /// Default target for [link] among [profiles]: the account in use ([activeId]) when present, else the
    /// oldest added (nil when no accounts are configured). When that profile is on the link's service it is a
    /// `.hit`; otherwise it is `.found` on that profile (Android OpenInRouting).
    static func route(_ link: OpenInLink, profiles: [Profile], activeId: String?) -> OpenInTarget? {
        guard let owner = defaultProfile(profiles: profiles, activeId: activeId) else { return nil }
        return routeToProfile(link, profile: owner)
    }

    /// Route [link] to one explicit [profile]: `.hit` on the link's service, else `.found`.
    static func routeToProfile(_ link: OpenInLink, profile: Profile) -> OpenInTarget {
        if profile.service == link.service.profileService {
            .hit(profileId: profile.id, profileName: profile.title, service: profile.service)
        } else {
            .found(profileId: profile.id, profileName: profile.title, service: profile.service)
        }
    }

    /// The account on [service] that opens its links: [activeId] when it is one, else the oldest added.
    static func accountOn(_ service: OpenInLink.Service, profiles: [Profile], activeId: String?) -> Profile? {
        guard let targetService = service.profileService else { return nil }
        let matching = profiles.filter { $0.service == targetService }
        return matching.first { $0.id == activeId }
            ?? matching.min { ($0.createdAt, $0.id) < ($1.createdAt, $1.id) }
    }

    /// Single routing decision shared by the clipboard card, paste receipt, and Inbox rows (Android `OpenInRouting.way`).
    /// Songs and albums use `route`; playlists and artists open on an account on their own service, or fall back to
    /// their canonical external URL instead of searching their title.
    static func way(_ link: OpenInLink, profiles: [Profile], activeId: String?) -> OpenInWay {
        switch link.kind {
        case .track, .album, .shortLink:
            return .routed
        case .playlist, .artist:
            if let own = accountOn(link.service, profiles: profiles, activeId: activeId) {
                return .hit(.hit(profileId: own.id, profileName: own.title, service: own.service))
            }
            return .external(link.canonicalUrl)
        }
    }

    /// Whether [profile] can be asked for [link]: any account for a song or album, only its own service's otherwise
    /// (`way`, Android `OpenInRouting.takes`).
    static func takes(_ link: OpenInLink, profile: Profile) -> Bool {
        switch link.kind {
        case .playlist, .artist: link.service.profileService == profile.service
        case .track, .album, .shortLink: true
        }
    }

    /// The default account among [profiles]: [activeId] when present, else the oldest added.
    static func defaultProfile(profiles: [Profile], activeId: String?) -> Profile? {
        profiles.first { $0.id == activeId }
            ?? profiles.min { ($0.createdAt, $0.id) < ($1.createdAt, $1.id) }
    }

    /// Direct page navigation for a link pasted or submitted in Library Search when it matches [currentService].
    static func directSearchAction(_ link: OpenInLink, currentService: OpenInLink.Service?) -> OpenInSearchAction? {
        guard let currentService, link.service == currentService, link.service.profileService != nil else { return nil }
        switch link.kind {
        case .album: return .openAlbum(link.id)
        case .artist: return .openArtist(link.id)
        case .playlist: return .openPlaylist(link.id)
        case .track: return .lookupTrackAlbum(service: link.service, trackId: link.id)
        case .shortLink: return nil
        }
    }

    /// What opening [link] on its own service does; nil for a short link not yet followed or search-only services.
    static func hitAction(_ link: OpenInLink) -> OpenInHitAction? {
        guard link.service.profileService != nil else { return nil }
        return switch link.kind {
        case .track: .openTrack(link.id)
        case .album: .openAlbum(link.id)
        case .artist: .openArtist(link.id)
        case .playlist: .openPlaylist(link.id)
        case .shortLink: nil
        }
    }
}

/// What a link names, read without the user's login: the card's cover and lines, and what a found link
/// searches for. [artist] is a playlist's curator. Any field may be missing (Android MusicLinkMetadata).
struct MusicLinkMetadata: Hashable, Sendable {
    var kind: OpenInLink.Kind
    var title: String?
    var artist: String?
    var album: String? = nil
    var isrc: String? = nil
    var durationSec: Int? = nil
    var artworkUrl: URL? = nil

    var isEmpty: Bool { (title ?? "").trimmingCharacters(in: .whitespaces).isEmpty }

    /// A public page's OpenGraph/HTML metadata parsed via the shared `YoinSpotifyPageParser` rules.
    static func fromServicePage(_ service: OpenInLink.Service, _ kind: OpenInLink.Kind, html: String) -> MusicLinkMetadata {
        let page = YoinSpotifyPageParser.shared.parseServicePage(
            service: service.kotlinService,
            kind: kind.kotlinKind,
            html: html
        )
        return MusicLinkMetadata(
            kind: kind,
            title: page.title,
            artist: kind == .playlist ? (page.owner ?? page.artist) : page.artist,
            album: page.album,
            durationSec: page.durationSec.map { Int($0.int32Value) },
            artworkUrl: page.imageUrl.flatMap(URL.init(string:))
        )
    }

    /// A Spotify page's `<meta>` tags (shared YoinSpotifyPageParser); a playlist's owner stands for the artist.
    static func fromSpotifyPage(_ kind: OpenInLink.Kind, html: String) -> MusicLinkMetadata {
        fromServicePage(.spotify, kind, html: html)
    }

    /// An Apple Music catalog resource (`GET /v1/catalog/{storefront}/{songs|albums|artists|playlists}/{id}`'s
    /// `data[0]`), read with the developer token alone.
    static func fromAppleMusicResource(_ kind: OpenInLink.Kind, _ resource: AppleMusicJSON.Object) -> MusicLinkMetadata? {
        let attributes = AppleMusicJSON.attributes(resource)
        guard !attributes.isEmpty else { return nil }
        let artwork = AppleMusicMapping.artworkURL((attributes["artwork"] as? AppleMusicJSON.Object)?["url"] as? String,
                                                   size: 600)
        if kind == .track, let song = AppleMusicMapping.song(resource) {
            return MusicLinkMetadata(kind: kind, title: song.title, artist: song.artist.isEmpty ? nil : song.artist,
                                     album: song.album.isEmpty ? nil : song.album, isrc: song.isrc,
                                     durationSec: song.durationMs.map { $0 / 1000 }, artworkUrl: artwork ?? song.artwork)
        }
        return MusicLinkMetadata(kind: kind, title: AppleMusicJSON.string(attributes, "name"),
                                 artist: AppleMusicJSON.string(attributes, "artistName")
                                     ?? AppleMusicJSON.string(attributes, "curatorName"),
                                 artworkUrl: artwork)
    }
}
