import XCTest
import YoinShared
@testable import Yoin

/// Deezer links on iOS (0.6.4, Android #438): the shared parser's `Deezer` case reaches Swift, routes as a
/// cross-service link (found), reads its card through Deezer's public API (network stubbed), and its
/// `link.deezer.com/s/` short links are followed by hand along Deezer's own hosts.
@MainActor
final class DeezerLinksTests: XCTestCase {
    private func profile(_ id: String, _ service: Profile.Service, created: Int64, name: String? = nil) -> Profile {
        var p = Profile(id: id, service: service, createdAt: created)
        if service == .subsonic { p.baseUrl = "http://127.0.0.1:4995"; p.username = name ?? "demo" }
        if service == .spotify { p.spotifyName = name }
        return p
    }

    private nonisolated static func page(_ status: Int, location: String? = nil, json: String = "") -> MusicLinkResolver.Page {
        .init(status: status, location: location, body: Data(json.utf8))
    }

    private actor Asked {
        var all: [MusicLinkResolver.FetchRequest] = []
        func add(_ r: MusicLinkResolver.FetchRequest) { all.append(r) }
    }

    // MARK: Parsing and routing

    func testDeezerLinksReachSwiftAcrossKindsAndLocaleSegments() throws {
        let track = try XCTUnwrap(OpenInLink.parse("https://www.deezer.com/track/4034974241"))
        XCTAssertEqual(track.service, .deezer)
        XCTAssertEqual(track.kind, .track)
        XCTAssertEqual(track.id, "4034974241")
        XCTAssertEqual(track.key, "Deezer:Track:4034974241")
        XCTAssertEqual(track.canonicalUrl, "https://www.deezer.com/track/4034974241")

        let album = try XCTUnwrap(OpenInLink.findFirst("听这张：https://www.deezer.com/fr/album/189054902?utm_source=deezer，好听"))
        XCTAssertEqual(album.service, .deezer)
        XCTAssertEqual(album.kind, .album)
        XCTAssertEqual(album.id, "189054902")
        XCTAssertEqual(album.canonicalUrl, "https://www.deezer.com/album/189054902", "the locale segment is dropped")

        let artist = try XCTUnwrap(OpenInLink.parse("https://deezer.com/pt-br/artist/108153772"))
        XCTAssertEqual(artist.kind, .artist)
        XCTAssertEqual(artist.id, "108153772")

        let playlist = try XCTUnwrap(OpenInLink.parse("https://www.deezer.com/en/playlist/908622995"))
        XCTAssertEqual(playlist.kind, .playlist)

        let short = try XCTUnwrap(OpenInLink.findFirst("listen 🎧 https://link.deezer.com/s/30ALhUq3CdHvX8Ds6SUGs"))
        XCTAssertEqual(short.service, .deezer)
        XCTAssertEqual(short.kind, .shortLink)
        XCTAssertTrue(short.needsRedirectResolution)
        XCTAssertEqual(short.url, "https://link.deezer.com/s/30ALhUq3CdHvX8Ds6SUGs")

        XCTAssertNil(OpenInLink.parse("https://www.deezer.com/en/show/1234"), "not music")
        XCTAssertNil(OpenInLink.parse("https://www.deezer.com/track/notanid"))
    }

    func testDeezerNamesTheServiceAndMapsBackToShared() throws {
        let link = try XCTUnwrap(OpenInLink.parse("https://www.deezer.com/track/4034974241"))
        XCTAssertEqual(link.serviceName, "Deezer")
        XCTAssertEqual(OpenInLink.Service.deezer.kotlinService, YoinMusicLinkService.deezer)
        XCTAssertNil(OpenInLink.Service.deezer.profileService, "no Deezer account: search-only")
        // Every Swift service carries the shared enum's own name (what the stores keep, as Android's do).
        for service in OpenInLink.Service.allCases {
            XCTAssertEqual(service.storageName, service.kotlinService.name)
            XCTAssertEqual(OpenInLink.Service(storageName: service.storageName), service)
        }
        XCTAssertEqual(OpenInLink.Service.allCases.count, YoinMusicLinkService.entries.count,
                       "every shared service has a Swift case")
    }

    func testDeezerLinkRoutesAsFoundOnTheActiveAccountAndSearchesItsTitle() async throws {
        let link = try XCTUnwrap(OpenInLink.parse("https://www.deezer.com/fr/track/3135556"))
        let profiles = [profile("sp", .spotify, created: 1, name: "51"), profile("sub", .subsonic, created: 2, name: "Nav")]
        XCTAssertEqual(OpenInRouting.route(link, profiles: profiles, activeId: "sp"),
                       .found(profileId: "sp", profileName: "51", service: .spotify))
        XCTAssertNil(OpenInRouting.hitAction(link))
        XCTAssertNil(OpenInRouting.directSearchAction(link, currentService: .deezer))

        let c = OpenInCoordinator()
        let lookup = StubLookup()
        lookup.metadata = MusicLinkMetadata(kind: .track, title: "Harder, Better, Faster, Stronger", artist: "Daft Punk")
        c.lookup = lookup
        c.profiles = { profiles }
        c.activeId = { "sp" }
        let box = Box()
        c.perform = { box.requests.append($0) }
        c.offerPaste()
        c.pasted("https://www.deezer.com/fr/track/3135556")
        await settle()
        let card = try XCTUnwrap(c.prompt)
        XCTAssertEqual(card.link?.service, .deezer)
        XCTAssertFalse(card.target.isHit)
        XCTAssertEqual(card.accounts.map(\.directOpen), [false, false])
        c.accept()
        await settle()
        XCTAssertEqual(box.requests, [.searchTarget(profileId: "sp", service: .spotify,
                                                query: "Harder, Better, Faster, Stronger Daft Punk",
                                                metadata: lookup.metadata)])
    }

    // MARK: Metadata through the public API (stubbed)

    func testTrackReadsTitleArtistAlbumIsrcLengthAndCoverFromTheApi() async throws {
        let asked = Asked()
        let resolver = MusicLinkResolver(requestFetch: { req in
            await asked.add(req)
            return Self.page(200, json: """
            {"id":3135556,"title":"Harder, Better, Faster, Stronger","isrc":"gbduw0000059","duration":224,
             "artist":{"id":27,"name":"Daft Punk"},
             "album":{"id":302127,"title":"Discovery","cover_medium":"https://e-cdns-images.dzcdn.net/m.jpg",
                      "cover_big":"https://e-cdns-images.dzcdn.net/b.jpg"}}
            """)
        }, catalog: { _, _, _ in [] })
        let link = try XCTUnwrap(OpenInLink.parse("https://www.deezer.com/en/track/3135556"))
        let read = await resolver.metadata(link)
        let meta = try XCTUnwrap(read)
        XCTAssertEqual(meta.title, "Harder, Better, Faster, Stronger")
        XCTAssertEqual(meta.artist, "Daft Punk")
        XCTAssertEqual(meta.album, "Discovery")
        XCTAssertEqual(meta.isrc, "GBDUW0000059")
        XCTAssertEqual(meta.durationSec, 224)
        XCTAssertEqual(meta.artworkUrl?.absoluteString, "https://e-cdns-images.dzcdn.net/b.jpg")

        let requests = await asked.all
        XCTAssertEqual(requests.count, 1)
        XCTAssertEqual(requests.first?.url.absoluteString, "https://api.deezer.com/track/3135556")
        XCTAssertEqual(requests.first?.headers["Referer"], "https://www.deezer.com/")
        XCTAssertEqual(requests.first?.headers["Accept"], "application/json")
    }

    func testAlbumArtistAndPlaylistReadTheirOwnFields() {
        let album = MusicLinkResolver.deezerMetadata(.album, [
            "title": "Discovery", "artist": ["name": "Daft Punk"], "cover_medium": "https://x/m.jpg",
        ])
        XCTAssertEqual(album, MusicLinkMetadata(kind: .album, title: "Discovery", artist: "Daft Punk",
                                                artworkUrl: URL(string: "https://x/m.jpg")))
        let artist = MusicLinkResolver.deezerMetadata(.artist, ["name": "Daft Punk", "picture_big": "https://x/a.jpg"])
        XCTAssertEqual(artist, MusicLinkMetadata(kind: .artist, title: "Daft Punk", artist: nil,
                                                 artworkUrl: URL(string: "https://x/a.jpg")))
        let playlist = MusicLinkResolver.deezerMetadata(.playlist, [
            "title": "Electro Hits", "creator": ["name": "Deezer Electro"], "picture_big": "https://x/p.jpg",
        ])
        XCTAssertEqual(playlist?.artist, "Deezer Electro", "a playlist's curator stands for the artist")
        XCTAssertNil(MusicLinkResolver.deezerMetadata(.track, ["artist": ["name": "Daft Punk"]]), "no title: nothing")
    }

    func testAnErrorObjectLeavesThePlainLineThenThePageTitleIsTried() async throws {
        XCTAssertNil(MusicLinkResolver.deezerMetadata(.track, [
            "error": ["type": "DataException", "message": "no data", "code": 800],
        ]))
        let asked = Asked()
        let resolver = MusicLinkResolver(requestFetch: { req in
            await asked.add(req)
            if req.url.host() == "api.deezer.com" {
                return Self.page(200, json: #"{"error":{"type":"Exception","message":"Quota limit exceeded","code":4}}"#)
            }
            return Self.page(200, json: #"<html><head><meta property="og:title" content="Discovery"/></head></html>"#)
        }, catalog: { _, _, _ in [] })
        let link = try XCTUnwrap(OpenInLink.parse("https://www.deezer.com/album/302127"))
        let meta = await resolver.metadata(link)
        XCTAssertEqual(meta?.title, "Discovery", "the page's og:title as a fallback")
        let requests = await asked.all
        XCTAssertEqual(requests.map(\.url.absoluteString),
                       ["https://api.deezer.com/album/302127", "https://www.deezer.com/album/302127"])
        XCTAssertEqual(requests.last?.headers["User-Agent"], MusicLinkResolver.crawlerUserAgent)

        let silent = MusicLinkResolver(requestFetch: { _ in Self.page(503) }, catalog: { _, _, _ in [] })
        let none = await silent.metadata(link)
        XCTAssertNil(none, "a failure reads as nothing: the card keeps its plain line")
    }

    // MARK: Short links (stubbed)

    func testShortLinkIsFollowedToTheItemAlongDeezersHosts() async throws {
        let asked = Asked()
        let resolver = MusicLinkResolver(requestFetch: { req in
            await asked.add(req)
            XCTAssertFalse(req.followRedirects, "each hop is looked at")
            switch req.url.host() {
            case "link.deezer.com":
                return Self.page(302, location: "https://deezer.page.link/AbCd1234")
            case "deezer.page.link":
                return Self.page(301, location: "https://www.deezer.com/fr/track/3135556?host=0&utm_campaign=share")
            default:
                return Self.page(404)
            }
        }, catalog: { _, _, _ in [] })
        let short = try XCTUnwrap(OpenInLink.findFirst("https://link.deezer.com/s/30ALhUq3CdHvX8Ds6SUGs"))
        let resolved = await resolver.resolve(short)
        let followed = try XCTUnwrap(resolved)
        XCTAssertEqual(followed.service, .deezer)
        XCTAssertEqual(followed.kind, .track)
        XCTAssertEqual(followed.id, "3135556")
        let hostsAsked = await asked.all
        let hosts = hostsAsked.map { $0.url.host() }
        XCTAssertEqual(hosts, ["link.deezer.com", "deezer.page.link"])
    }

    func testShortLinkLandingPageIsScannedForTheItemsLink() async throws {
        let resolver = MusicLinkResolver(requestFetch: { _ in
            Self.page(200, json: #"<html><a href="https://www.deezer.com/en/album/302127">Open</a></html>"#)
        }, catalog: { _, _, _ in [] })
        let short = try XCTUnwrap(OpenInLink.findFirst("https://link.deezer.com/s/30ALhUq3CdHvX8Ds6SUGs"))
        let followed = await resolver.resolve(short)
        XCTAssertEqual(followed?.kind, .album)
        XCTAssertEqual(followed?.id, "302127")
    }

    func testShortLinkNeverLeavesHttpsOrDeezersHosts() async throws {
        let short = try XCTUnwrap(OpenInLink.findFirst("https://link.deezer.com/s/30ALhUq3CdHvX8Ds6SUGs"))
        let toHttp = MusicLinkResolver(requestFetch: { _ in Self.page(302, location: "http://www.deezer.com/track/1") },
                                       catalog: { _, _, _ in [] })
        let http = await toHttp.resolve(short)
        XCTAssertNil(http)
        let toElsewhere = MusicLinkResolver(requestFetch: { _ in Self.page(302, location: "https://evil.example/bounce") },
                                            catalog: { _, _, _ in [] })
        let elsewhere = await toElsewhere.resolve(short)
        XCTAssertNil(elsewhere)
    }

    // MARK: Helpers

    private final class Box { var requests: [OpenInRequest] = [] }

    private final class StubLookup: MusicLinkLookup {
        var metadata: MusicLinkMetadata?
        func resolve(_ link: OpenInLink) async -> OpenInLink? { link.needsRedirectResolution ? nil : link }
        func metadata(_ link: OpenInLink) async -> MusicLinkMetadata? { metadata }
    }

    private func settle() async {
        for _ in 0..<20 { await Task.yield() }
    }
}
