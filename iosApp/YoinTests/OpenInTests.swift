import XCTest
import YoinShared
@testable import Yoin

/// Open in Yoin and the clipboard music-link card (OpenIn/, docs/open-in-yoin.md): the shared parser as Swift
/// reads it, hit vs found routing, the card's requests, the clipboard gate and its setting, the ranking, the
/// no-login metadata, the share hand-off.
@MainActor
final class OpenInTests: XCTestCase {
    private func profile(_ id: String, _ service: Profile.Service, created: Int64, name: String? = nil) -> Profile {
        var p = Profile(id: id, service: service, createdAt: created)
        if service == .subsonic { p.baseUrl = "http://127.0.0.1:4995"; p.username = name ?? "demo" }
        if service == .spotify { p.spotifyName = name }
        return p
    }

    private let spotifyTrack = "https://open.spotify.com/track/003vvx7Niy0yvhvHt4a68B?si=abc"
    private let appleAlbumSong = "https://music.apple.com/jp/album/%E5%A4%9C%E3%81%AB%E9%A7%86%E3%81%91%E3%82%8B/1472008429?i=1472008431"

    // MARK: Parser (shared Kotlin through YoinShared)

    func testParserReadsSpotifyAndAppleMusicLinksThroughShared() throws {
        let s = try XCTUnwrap(OpenInLink.findFirst("听这首：\(spotifyTrack)，好听"))
        XCTAssertEqual(s.service, .spotify)
        XCTAssertEqual(s.kind, .track)
        XCTAssertEqual(s.id, "003vvx7Niy0yvhvHt4a68B")
        XCTAssertEqual(s.key, "Spotify:Track:003vvx7Niy0yvhvHt4a68B")
        XCTAssertEqual(s.canonicalUrl, "https://open.spotify.com/track/003vvx7Niy0yvhvHt4a68B")

        let a = try XCTUnwrap(OpenInLink.findFirst(appleAlbumSong))
        XCTAssertEqual(a.service, .appleMusic)
        XCTAssertEqual(a.kind, .track, "an album URL with ?i= is that song")
        XCTAssertEqual(a.id, "1472008431")
        XCTAssertEqual(a.storefront, "jp")
        XCTAssertEqual(a.canonicalUrl, "https://music.apple.com/jp/song/1472008431")

        let uri = try XCTUnwrap(OpenInLink.parse("spotify:album:4yP0hdKOZPNshxUOjY0cZj"))
        XCTAssertEqual(uri.kind, .album)
        let short = try XCTUnwrap(OpenInLink.findFirst("https://spotify.link/AbCdEf1234"))
        XCTAssertTrue(short.needsRedirectResolution)
        XCTAssertEqual(short.kind, .shortLink)
        XCTAssertNil(OpenInLink.findFirst("https://open.spotify.com/episode/4rOoJ6Egrf8K2IrywzwOMk"))
        XCTAssertNil(OpenInLink.findFirst("just some words"))
        XCTAssertEqual(OpenInLink.defaultStorefront, "us")

        let tidal = try XCTUnwrap(OpenInLink.parse("https://tidal.com/browse/track/251380837"))
        XCTAssertEqual(tidal.service, .tidal)
        XCTAssertEqual(tidal.kind, .track)

        let qobuz = try XCTUnwrap(OpenInLink.parse("https://open.qobuz.com/album/after-hours/0060250883329"))
        XCTAssertEqual(qobuz.service, .qobuz)
        XCTAssertEqual(qobuz.kind, .album)

        let qq = try XCTUnwrap(OpenInLink.findFirst("https://c6.y.qq.com/base/fcgi-bin/u?__=abc123"))
        XCTAssertEqual(qq.service, .qqMusic)
        XCTAssertEqual(qq.kind, .shortLink)
        XCTAssertTrue(qq.needsRedirectResolution)

        let netease = try XCTUnwrap(OpenInLink.parse("https://music.163.com/#/song?id=186016"))
        XCTAssertEqual(netease.service, .netEaseMusic)
        XCTAssertEqual(netease.kind, .track)
        XCTAssertEqual(netease.id, "186016")

        let amazon = try XCTUnwrap(OpenInLink.parse("https://music.amazon.co.jp/tracks/B0C1477R5V"))
        XCTAssertEqual(amazon.service, .amazonMusic)
        XCTAssertEqual(amazon.storefront, "co.jp")

        let line = try XCTUnwrap(OpenInLink.parse("https://music.line.me/webapp/track/mt0000000018a74c07"))
        XCTAssertEqual(line.service, .lineMusic)
        XCTAssertEqual(line.kind, .track)
    }

    // MARK: Routing (owner 2026-11-24, updated #388 2026-11-29)

    func testActiveAccountWinsAndOtherServicesRouteAsFoundOnActiveAccount() throws {
        let link = try XCTUnwrap(OpenInLink.findFirst(spotifyTrack))
        let profiles = [profile("sub", .subsonic, created: 1, name: "Navidrome"),
                        profile("sp", .spotify, created: 2, name: "51")]
        XCTAssertEqual(OpenInRouting.route(link, profiles: profiles, activeId: "sub"),
                       .found(profileId: "sub", profileName: "Navidrome", service: .subsonic))
        XCTAssertEqual(OpenInRouting.route(link, profiles: profiles, activeId: "sp"),
                       .hit(profileId: "sp", profileName: "51", service: .spotify))
        XCTAssertEqual(OpenInRouting.hitAction(link), .openTrack("003vvx7Niy0yvhvHt4a68B"))
    }

    func testNoAccountReturnsNilAndNoActiveFallsBackToOldest() throws {
        let link = try XCTUnwrap(OpenInLink.findFirst(spotifyTrack))
        XCTAssertNil(OpenInRouting.route(link, profiles: [], activeId: nil))
        let profiles = [profile("new", .spotify, created: 20), profile("old", .subsonic, created: 10, name: "Sub")]
        XCTAssertEqual(OpenInRouting.route(link, profiles: profiles, activeId: nil),
                       .found(profileId: "old", profileName: "Sub", service: .subsonic))
        XCTAssertEqual(OpenInRouting.routeToProfile(link, profile: profiles[0]),
                       .hit(profileId: "new", profileName: "Spotify", service: .spotify))
    }

    func testDirectSearchActionMatchesServiceOrReturnsNil() throws {
        let spotifyAlbum = try XCTUnwrap(OpenInLink.parse("https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj"))
        let appleSong = try XCTUnwrap(OpenInLink.findFirst(appleAlbumSong))
        XCTAssertEqual(OpenInRouting.directSearchAction(spotifyAlbum, currentService: .spotify), .openAlbum("4yP0hdKOZPNshxUOjY0cZj"))
        XCTAssertNil(OpenInRouting.directSearchAction(spotifyAlbum, currentService: .appleMusic))
        XCTAssertNil(OpenInRouting.directSearchAction(spotifyAlbum, currentService: nil))
        XCTAssertEqual(OpenInRouting.directSearchAction(appleSong, currentService: .appleMusic),
                       .lookupTrackAlbum(service: .appleMusic, trackId: "1472008431"))
    }

    func testHitActionsByKind() throws {
        XCTAssertEqual(OpenInRouting.hitAction(try XCTUnwrap(OpenInLink.parse("https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj"))),
                       .openAlbum("4yP0hdKOZPNshxUOjY0cZj"))
        XCTAssertEqual(OpenInRouting.hitAction(try XCTUnwrap(OpenInLink.parse("https://music.apple.com/us/artist/the-killers/6483093"))),
                       .openArtist("6483093"))
        XCTAssertEqual(OpenInRouting.hitAction(try XCTUnwrap(OpenInLink.parse("https://music.apple.com/us/playlist/x/pl.f4d106fed2bd41149aaacabb233eb5eb"))),
                       .openPlaylist("pl.f4d106fed2bd41149aaacabb233eb5eb"))
        XCTAssertNil(OpenInRouting.hitAction(try XCTUnwrap(OpenInLink.parse("https://spotify.link/AbCdEf1234"))))
    }

    // MARK: Coordinator: the card and the share

    private final class FakeLookup: MusicLinkLookup {
        var metadata: MusicLinkMetadata?
        var redirect: OpenInLink?
        func resolve(_ link: OpenInLink) async -> OpenInLink? { link.needsRedirectResolution ? redirect : link }
        func metadata(_ link: OpenInLink) async -> MusicLinkMetadata? { metadata }
    }

    private func coordinator(_ profiles: [Profile], active: String?, lookup: FakeLookup = FakeLookup())
        -> (OpenInCoordinator, Box) {
        let c = OpenInCoordinator()
        c.lookup = lookup
        c.profiles = { profiles }
        c.activeId = { active }
        let box = Box()
        c.perform = { box.requests.append($0) }
        return (c, box)
    }

    private final class Box { var requests: [OpenInRequest] = [] }

    /// Waits until [done]: how many turns the coordinator's own tasks take is theirs (a busy machine gives them later).
    private func until(_ done: () -> Bool, line: UInt = #line) async {
        let deadline = ContinuousClock.now + .seconds(10)
        while !done(), ContinuousClock.now < deadline { try? await Task.sleep(for: .milliseconds(2)) }
        XCTAssertTrue(done(), "it never came", line: line)
    }

    func testPastedHitLinkShowsRichCardAndListenOpensItInItsAccount() async throws {
        let lookup = FakeLookup()
        lookup.metadata = MusicLinkMetadata(kind: .track, title: "Mr. Brightside", artist: "The Killers")
        let (c, box) = coordinator([profile("sp", .spotify, created: 1)], active: nil, lookup: lookup)
        c.offerPaste()
        XCTAssertEqual(c.prompt?.paste, true, "nothing read before the tap: the Paste card")
        c.pasted(spotifyTrack)
        await until { c.prompt?.metadata != nil }
        let card = try XCTUnwrap(c.prompt)
        XCTAssertFalse(card.paste)
        XCTAssertTrue(card.target.isHit)
        XCTAssertTrue(card.listens)
        XCTAssertEqual(card.metadata?.title, "Mr. Brightside")
        c.accept()
        await until { !box.requests.isEmpty }
        XCTAssertNil(c.prompt)
        let link = try XCTUnwrap(OpenInLink.findFirst(spotifyTrack))
        XCTAssertEqual(box.requests, [.openHit(link, profileId: "sp", metadata: lookup.metadata)])
    }

    func testFoundLinkSearchesOnActiveAccountAndAcceptProfileSwitchesTarget() async throws {
        let lookup = FakeLookup()
        lookup.metadata = MusicLinkMetadata(kind: .track, title: "Mr. Brightside", artist: "The Killers")
        let (c, box) = coordinator([profile("sub", .subsonic, created: 1, name: "Nav"),
                                    profile("sp", .spotify, created: 2, name: "51")],
                                   active: "sub", lookup: lookup)
        c.offerPaste()
        c.pasted("look \(spotifyTrack)")
        await until { c.prompt?.metadata != nil }
        let prompt = try XCTUnwrap(c.prompt)
        XCTAssertEqual(prompt.target, .found(profileId: "sub", profileName: "Nav", service: .subsonic))
        XCTAssertEqual(prompt.accounts.map(\.profileId), ["sub", "sp"])
        XCTAssertEqual(prompt.accounts.map(\.directOpen), [false, true])
        c.acceptProfile("sp")
        await until { !box.requests.isEmpty }
        let link = try XCTUnwrap(OpenInLink.findFirst(spotifyTrack))
        XCTAssertEqual(box.requests, [.openHit(link, profileId: "sp", metadata: lookup.metadata)])
    }

    func testFoundLinkAcceptDefaultsToActiveAccountSearch() async throws {
        let lookup = FakeLookup()
        lookup.metadata = MusicLinkMetadata(kind: .track, title: "Mr. Brightside", artist: "The Killers")
        let (c, box) = coordinator([profile("sub", .subsonic, created: 1, name: "Nav")], active: "sub", lookup: lookup)
        c.offerPaste()
        c.pasted("look \(spotifyTrack)")
        await until { c.prompt?.metadata != nil }
        c.accept()
        await until { !box.requests.isEmpty }
        XCTAssertEqual(box.requests, [.searchTarget(profileId: "sub", service: .subsonic,
                                                    query: "Mr. Brightside The Killers", metadata: lookup.metadata)])
    }

    func testCrossServiceLinkDefaultsToFoundAndEmitsSearchTargetWithSlugFallback() async throws {
        let qobuz = "https://open.qobuz.com/album/after-hours/0060250883329"
        let (c, box) = coordinator([profile("sp", .spotify, created: 1, name: "51")], active: "sp", lookup: FakeLookup())
        c.offerPaste()
        c.pasted(qobuz)
        await until { c.prompt?.resolved == true }
        let prompt = try XCTUnwrap(c.prompt)
        XCTAssertFalse(prompt.target.isHit)
        XCTAssertEqual(prompt.target, .found(profileId: "sp", profileName: "51", service: .spotify))
        c.accept()
        await until { !box.requests.isEmpty }
        XCTAssertEqual(box.requests, [.searchTarget(profileId: "sp", service: .spotify, query: "after hours")])
    }

    func testPastedTextWithoutAMusicLinkSaysSoThenTheCardGoes() async throws {
        let (c, box) = coordinator([profile("sub", .subsonic, created: 1)], active: "sub")
        c.noLinkHold = .milliseconds(50)
        c.offerPaste()
        c.pasted("https://example.com/not-music")
        XCTAssertEqual(c.prompt?.noLink, true, "No music link found, instead of closing silently")
        XCTAssertEqual(c.prompt?.paste, false)
        try await Task.sleep(for: .milliseconds(300))
        XCTAssertNil(c.prompt)
        XCTAssertTrue(box.requests.isEmpty)
        c.offerPaste()
        c.pasted("")
        XCTAssertEqual(c.prompt?.noLink, true, "nothing readable pasted counts as no music link")
    }

    func testANewCardOutlivesTheNoLinkNotice() async throws {
        let (c, _) = coordinator([profile("sp", .spotify, created: 1)], active: "sp")
        c.noLinkHold = .milliseconds(50)
        c.pasted("nothing here")
        c.pasted(spotifyTrack)
        try await Task.sleep(for: .milliseconds(300))
        XCTAssertEqual(c.prompt?.link?.id, "003vvx7Niy0yvhvHt4a68B", "the notice's timer doesn't take the next card")
    }

    func testNoCardBeforeTheFirstAccount() throws {
        let (c, _) = coordinator([], active: nil)
        XCTAssertFalse(c.offer(try XCTUnwrap(OpenInLink.findFirst(spotifyTrack))))
        XCTAssertNil(c.prompt)
    }

    func testSharedLinkShowsPromptCardWithAccountSwitcherAndOtherTextSearches() async throws {
        let lookup = FakeLookup()
        lookup.metadata = MusicLinkMetadata(kind: .track, title: "Mr. Brightside", artist: "The Killers")
        let (c, box) = coordinator([profile("sp", .spotify, created: 1, name: "51"),
                                    profile("sub", .subsonic, created: 2, name: "Nav")],
                                   active: "sub", lookup: lookup)
        c.offerShared("Mr. Brightside by The Killers \(spotifyTrack)")
        await until { c.prompt?.metadata != nil }
        let prompt = try XCTUnwrap(c.prompt)
        XCTAssertTrue(prompt.fromShare)
        XCTAssertEqual(prompt.accounts.map(\.profileId), ["sub", "sp"])
        c.acceptProfile("sp")
        await until { !box.requests.isEmpty }
        let link = try XCTUnwrap(OpenInLink.findFirst(spotifyTrack))
        XCTAssertEqual(box.requests, [.openHit(link, profileId: "sp", metadata: lookup.metadata)])
        XCTAssertNil(c.prompt)
        box.requests = []
        c.offerShared("  Mr.   Brightside  ")
        await until { !box.requests.isEmpty }
        XCTAssertEqual(box.requests, [.searchLibrary("Mr. Brightside")])
    }

    func testShortLinkThatLeadsNowhereSearchesTheRestOfTheText() async {
        let (c, box) = coordinator([profile("sp", .spotify, created: 1)], active: "sp")
        c.offerShared("Brightside https://spotify.link/AbCdEf1234")
        await until { !box.requests.isEmpty }
        XCTAssertEqual(box.requests, [.searchLibrary("Brightside")])
        box.requests = []
        c.offerShared("https://spotify.link/AbCdEf1234")
        try? await Task.sleep(for: .milliseconds(100))
        XCTAssertTrue(box.requests.isEmpty, "only the dead link was shared: nothing")
    }

    func testRequestsWaitForTheShell() async throws {
        let c = OpenInCoordinator()
        c.lookup = FakeLookup()
        c.profiles = { [] }
        c.offerShared("Brightside")
        try? await Task.sleep(for: .milliseconds(100))
        var got: [OpenInRequest] = []
        c.perform = { got.append($0) }
        await until { !got.isEmpty }
        XCTAssertEqual(got, [.searchLibrary("Brightside")])
    }

    // MARK: Clipboard gate and the setting

    func testClipboardDetectionIsOnByDefaultAndPersists() {
        let suite = "OpenInTests.\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let settings = OpenInSettings(defaults: defaults)
        XCTAssertTrue(settings.clipboardDetectionEnabled)
        XCTAssertEqual(settings.summary, loc("Clipboard detection on"))
        settings.setClipboardDetectionEnabled(false)
        XCTAssertFalse(OpenInSettings(defaults: defaults).clipboardDetectionEnabled)
        XCTAssertEqual(settings.summary, loc("Clipboard detection off"))
    }

    func testGateLooksOnlyWhenOnWithAnAccountAndANewClip() {
        XCTAssertTrue(ClipboardLinkGate.shouldDetect(enabled: true, hasAccounts: true, landingOpen: false, changeCount: 5, lastSeen: 4))
        XCTAssertTrue(ClipboardLinkGate.shouldDetect(enabled: true, hasAccounts: true, landingOpen: false, changeCount: 5, lastSeen: nil))
        XCTAssertFalse(ClipboardLinkGate.shouldDetect(enabled: false, hasAccounts: true, landingOpen: false, changeCount: 5, lastSeen: 4))
        XCTAssertFalse(ClipboardLinkGate.shouldDetect(enabled: true, hasAccounts: false, landingOpen: false, changeCount: 5, lastSeen: 4))
        XCTAssertFalse(ClipboardLinkGate.shouldDetect(enabled: true, hasAccounts: true, landingOpen: true, changeCount: 5, lastSeen: 4))
        XCTAssertFalse(ClipboardLinkGate.shouldDetect(enabled: true, hasAccounts: true, landingOpen: false, changeCount: 5, lastSeen: 5))
    }

    private struct FakeProbe: PasteboardProbe {
        var changeCount: Int
        var mayHoldLink = true
        var webURL = true
        func probablyWebURL() async -> Bool { webURL }
    }

    func testWatcherOffersPasteOncePerClipAndNeverWithTheSettingOff() async {
        let suite = "OpenInTests.\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let settings = OpenInSettings(defaults: defaults)
        var watcher = ClipboardLinkWatcher(settings: settings, probe: FakeProbe(changeCount: 7))
        let first = await watcher.check(hasAccounts: true, landingOpen: false)
        XCTAssertTrue(first)
        let again = await watcher.check(hasAccounts: true, landingOpen: false)
        XCTAssertFalse(again, "the same clip on the next return")
        watcher = ClipboardLinkWatcher(settings: settings, probe: FakeProbe(changeCount: 8, webURL: false))
        let notALink = await watcher.check(hasAccounts: true, landingOpen: false)
        XCTAssertFalse(notALink)
        settings.setClipboardDetectionEnabled(false)
        watcher = ClipboardLinkWatcher(settings: settings, probe: FakeProbe(changeCount: 9))
        let off = await watcher.check(hasAccounts: true, landingOpen: false)
        XCTAssertFalse(off)
        XCTAssertEqual(settings.lastSeenChangeCount, 8, "with the setting off the clip isn't even looked at")
    }

    /// An opened Inbox picture took the clip (YOI-243): Yoin doesn't offer it as well; the next one it does.
    func testWatcherLeavesAClipAloneThatAPictureTook() async {
        let suite = "OpenInTests.\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let settings = OpenInSettings(defaults: defaults)
        let watcher = ClipboardLinkWatcher(settings: settings, probe: FakeProbe(changeCount: 7))
        watcher.taken()
        let same = await watcher.check(hasAccounts: true, landingOpen: false)
        XCTAssertFalse(same)
        let next = await ClipboardLinkWatcher(settings: settings, probe: FakeProbe(changeCount: 8)).check(hasAccounts: true, landingOpen: false)
        XCTAssertTrue(next)
        // Taken while the clipboard was being asked.
        final class Slow: PasteboardProbe {
            var changeCount = 9
            var mayHoldLink = true
            var asked: () -> Void = {}
            func probablyWebURL() async -> Bool { asked(); return true }
        }
        let slow = Slow()
        let late = ClipboardLinkWatcher(settings: settings, probe: slow)
        slow.asked = { late.taken() }
        let then = await late.check(hasAccounts: true, landingOpen: false)
        XCTAssertFalse(then)
    }

    /// The probe's bridge to UIKit, answered the way UIKit answers `detectPatterns`: on a queue of its own
    /// (`com.apple.UIKit.pasteboard.completion-queue`), awaited from the main actor as the shell awaits it.
    /// The closure handed over must not be main-actor isolated: it was, and Swift 6's isolation check trapped
    /// there (TestFlight 0.6.4 (38/39): the app died on launch or on return to the front whenever a new clip
    /// was on the pasteboard and an account was signed in). The real pasteboard isn't used: its answer
    /// never comes back in the test host.
    func testProbeBridgeTakesTheAnswerOnUIKitsQueueWithoutTrapping() async {
        let queue = DispatchQueue(label: "com.apple.UIKit.pasteboard.completion-queue.stand-in")
        let yes = await SystemPasteboardProbe.answer { reply in
            queue.asyncAfter(deadline: .now() + 0.05) {
                dispatchPrecondition(condition: .notOnQueue(.main))
                reply(true)
            }
        }
        XCTAssertTrue(yes)
        let no = await SystemPasteboardProbe.answer { reply in queue.async { reply(false) } }
        XCTAssertFalse(no)
    }

    // MARK: Search keyword extraction

    func testSearchKeywordStripsTrackDecorationsAndFallsBackToUrlSlug() throws {
        let track = MusicLinkMetadata(kind: .track, title: "Blinding Lights (Deluxe)", artist: "The Weeknd feat. Chromeo")
        XCTAssertEqual(OpenInMatcher.searchKeyword(track), "Blinding Lights The Weeknd")

        let playlist = MusicLinkMetadata(kind: .playlist, title: "Late Night Drives", artist: "Apple Music Pop")
        XCTAssertEqual(OpenInMatcher.searchKeyword(playlist), "Late Night Drives")

        let qobuz = try XCTUnwrap(OpenInLink.parse("https://open.qobuz.com/album/after-hours/0060250883329"))
        let qobuzNoSlug = try XCTUnwrap(OpenInLink.parse("https://play.qobuz.com/album/0060250883329"))
        let tidalSlug = try XCTUnwrap(OpenInLink.parse("https://tidal.com/album/the-ascension/147569387/u"))
        let tidalNoSlug = try XCTUnwrap(OpenInLink.parse("https://listen.tidal.com/track/1"))
        let amazonArtist = try XCTUnwrap(OpenInLink.parse("https://music.amazon.com/artists/B00197K30Y/yoasobi"))
        let amazonNoSlug = try XCTUnwrap(OpenInLink.parse("https://music.amazon.co.jp/albums/B076YSK8CS"))
        let applePlaceholder = try XCTUnwrap(OpenInLink.parse("https://geo.music.apple.com/us/album/_/1499378108"))
        XCTAssertEqual(OpenInMatcher.offlineKeyword(for: qobuz), "after hours")
        XCTAssertNil(OpenInMatcher.offlineKeyword(for: qobuzNoSlug))
        XCTAssertEqual(OpenInMatcher.offlineKeyword(for: tidalSlug), "the ascension")
        XCTAssertNil(OpenInMatcher.offlineKeyword(for: tidalNoSlug))
        XCTAssertEqual(OpenInMatcher.offlineKeyword(for: amazonArtist), "yoasobi")
        XCTAssertNil(OpenInMatcher.offlineKeyword(for: amazonNoSlug))
        XCTAssertNil(OpenInMatcher.offlineKeyword(for: applePlaceholder))
    }

    func testRankResultsPromotesOriginalOverCoverAndPinsBestMatch() {
        let coverAlbum = Album(id: MediaId(provider: AppleMusicMapping.provider, rawId: "alb-c"),
                               title: "Covers", artist: "Pancadão GD Som", year: 2021,
                               palette: .init(a: .black, b: .gray, c: .white), tracks: [], rating: nil)
        let coverTrack = Track(id: MediaId(provider: AppleMusicMapping.provider, rawId: "trk-c"),
                               number: 1, title: "Blinding Lights The Weeknd", durationSec: 198,
                               rating: nil, artist: "Pancadão GD Som")
        let realAlbum = Album(id: MediaId(provider: AppleMusicMapping.provider, rawId: "alb-r"),
                              title: "After Hours", artist: "The Weeknd", year: 2020,
                              palette: .init(a: .red, b: .black, c: .orange), tracks: [], rating: nil)
        let realTrack = Track(id: MediaId(provider: AppleMusicMapping.provider, rawId: "trk-r"),
                              number: 9, title: "Blinding Lights", durationSec: 200,
                              rating: nil, artist: "The Weeknd")
        let meta = MusicLinkMetadata(kind: .track, title: "Blinding Lights", artist: "The Weeknd", durationSec: 200)
        let ranked = OpenInMatcher.rankResults(
            metadata: meta,
            results: SearchResultSet(tracks: [(coverAlbum, coverTrack), (realAlbum, realTrack)])
        )
        XCTAssertEqual(ranked.results.tracks.map { $0.1.id.rawId }, ["trk-r", "trk-c"])
        XCTAssertEqual(ranked.pinnedBest, YoinSearchBestMatch(kind: .song, index: 0))
        XCTAssertEqual(ranked.relevantKeys, ["song:\(AppleMusicMapping.provider):trk-r"])

        let page = YoinMemorySearch.companion.pageWithPin(
            query: "Blinding Lights The Weeknd",
            songs: ranked.results.names.songs, albums: [], artists: [], playlists: [],
            result: SearchMemories.emptyResult, attachments: [], activeProfileId: nil,
            columns: 3, maxRows: YoinMemorySearch.companion.allMaxRows,
            maxWide: YoinMemorySearch.companion.allMaxWide,
            pinnedBest: ranked.pinnedBest, pinnedRelevantKeys: ranked.relevantKeys
        )
        XCTAssertEqual(page.best, YoinSearchBestMatch(kind: .song, index: 0))
        XCTAssertEqual(page.sections.first?.tiles.map(\.index), [0, 1])
    }

    @MainActor
    func testRankResultsPromotesLocalizedCrossScriptOriginalOverCover() {
        let cover = Album(id: MediaId(provider: AppleMusicMapping.provider, rawId: "alb-cov"),
                          title: "Covers", artist: "Pancadão GD Som", year: 2021,
                          palette: .init(a: .black, b: .gray, c: .white), tracks: [], rating: nil)
        let coverTrack = Track(id: MediaId(provider: AppleMusicMapping.provider, rawId: "cover-1"),
                               number: 1, title: "Blinding Lights The Weeknd", durationSec: 185,
                               rating: nil, artist: "Pancadão GD Som")
        let localizedAlbum = Album(id: MediaId(provider: AppleMusicMapping.provider, rawId: "alb-real"),
                                   title: "After Hours", artist: "ザ・ウィークエンド", year: 2020,
                                   palette: .init(a: .red, b: .black, c: .orange), tracks: [], rating: nil)
        let localizedTrack = Track(id: MediaId(provider: AppleMusicMapping.provider, rawId: "real-jp-1"),
                                   number: 9, title: "Blinding Lights", durationSec: 200,
                                   rating: nil, artist: "ザ・ウィークエンド")
        let meta = MusicLinkMetadata(kind: .track, title: "Blinding Lights", artist: "The Weeknd",
                                     album: "After Hours", durationSec: 200)

        let ranking = OpenInMatcher.rankResults(
            metadata: meta,
            results: SearchResultSet(tracks: [(cover, coverTrack), (localizedAlbum, localizedTrack)])
        )

        XCTAssertEqual(ranking.results.tracks.map { $0.1.id.rawId }, ["real-jp-1", "cover-1"])
        XCTAssertEqual(ranking.pinnedBest, YoinSearchBestMatch(kind: .song, index: 0))
        XCTAssertEqual(OpenInMatcher.titleKeyword(meta), "Blinding Lights")
    }

    // MARK: Metadata without login

    func testSpotifyPageMetaReadsTitleArtistAndCover() {
        let html = """
        <html><head><title>Mr. Brightside - Song and Lyrics by The Killers | Spotify</title>
        <meta property="og:title" content="Mr. Brightside"/>
        <meta property="og:description" content="The Killers · Hot Fuss · Song · 2004"/>
        <meta property="og:type" content="music.song"/>
        <meta name="music:musician_description" content="The Killers"/>
        <meta name="music:duration" content="222"/>
        <meta property="og:image" content="https://i.scdn.co/image/ab67616d0000b273ccdddd46119a4ff53eaf1f5d"/>
        </head></html>
        """
        let m = MusicLinkMetadata.fromSpotifyPage(.track, html: html)
        XCTAssertEqual(m.title, "Mr. Brightside")
        XCTAssertEqual(m.artist, "The Killers")
        XCTAssertEqual(m.album, "Hot Fuss")
        XCTAssertEqual(m.durationSec, 222)
        XCTAssertEqual(m.artworkUrl?.host(), "i.scdn.co")
    }

    func testAppleMusicCatalogResourceReadsSongAndTriesTheLinksStorefrontFirst() async throws {
        let asked = AskedStorefronts()
        let resolver = MusicLinkResolver(fetch: { _, _ in throw URLError(.notConnectedToInternet) },
                                         catalog: { storefront, type, _ in
                                             await asked.add("\(storefront)/\(type)")
                                             return storefront == "jp" ? [] : [OpenInTests.yoasobi()]
                                         })
        let link = try XCTUnwrap(OpenInLink.findFirst(appleAlbumSong))
        let read = await resolver.metadata(link)
        let m = try XCTUnwrap(read)
        XCTAssertEqual(m.title, "夜に駆ける")
        XCTAssertEqual(m.artist, "YOASOBI")
        XCTAssertEqual(m.isrc, "JPP301900501")
        XCTAssertEqual(m.durationSec, 261)
        XCTAssertEqual(m.artworkUrl?.absoluteString, "https://is1-ssl.mzstatic.com/image/600x600bb.jpg")
        let order = await asked.all
        XCTAssertEqual(order, ["jp/songs", "us/songs"], "the link's storefront, then us")
    }

    nonisolated private static func yoasobi() -> AppleMusicJSON.Object {
        [
            "id": "1472008431", "type": "songs",
            "attributes": ["name": "夜に駆ける", "artistName": "YOASOBI", "albumName": "夜に駆ける",
                           "isrc": "JPP301900501", "durationInMillis": 261_000,
                           "artwork": ["url": "https://is1-ssl.mzstatic.com/image/{w}x{h}bb.jpg"]],
        ]
    }

    private actor AskedStorefronts {
        var all: [String] = []
        func add(_ s: String) { all.append(s) }
    }

    func testShortLinkIsFollowedByHandUntilItNamesAnItem() async throws {
        let resolver = MusicLinkResolver(fetch: { url, follow in
            XCTAssertFalse(follow)
            if url.host() == "spotify.link" {
                return .init(status: 302, location: "https://spotify.app.link/x?$full_url=1", body: Data())
            }
            return .init(status: 307, location: "https://open.spotify.com/track/003vvx7Niy0yvhvHt4a68B?si=1", body: Data())
        }, catalog: { _, _, _ in [] })
        let short = try XCTUnwrap(OpenInLink.findFirst("https://spotify.link/AbCdEf1234"))
        let followed = await resolver.resolve(short)
        XCTAssertEqual(followed?.id, "003vvx7Niy0yvhvHt4a68B")
        XCTAssertEqual(followed?.kind, .track)
    }

    func testNewServicesUseExpectedHeadersAndParseMetadata() async throws {
        let capture = CapturedRequests()
        let resolver = MusicLinkResolver(requestFetch: { req in
            await capture.add(req)
            let host = req.url.host() ?? ""
            if host == "c.y.qq.com" {
                let json = """
                {"code":0,"data":[{"name":"晴天","title":"晴天","singer":[{"name":"周杰伦"}],"album":{"name":"叶惠美"},"interval":269}]}
                """
                return .init(status: 200, location: nil, body: Data(json.utf8))
            }
            if host == "music.163.com" {
                let json = """
                {"code":200,"songs":[{"name":"晴天","artists":[{"name":"周杰伦"}],"album":{"name":"叶惠美"},"duration":269000}]}
                """
                return .init(status: 200, location: nil, body: Data(json.utf8))
            }
            let html = """
            <html><head><meta property="og:title" content="アイドル – YOASOBI"/>
            <meta property="music:duration" content="213"/></head></html>
            """
            return .init(status: 200, location: nil, body: Data(html.utf8))
        }, catalog: { _, _, _ in [] })

        let amazon = try XCTUnwrap(OpenInLink.parse("https://music.amazon.co.jp/tracks/B0C1477R5V"))
        let amazonMeta = await resolver.metadata(amazon)
        XCTAssertEqual(amazonMeta?.title, "アイドル")
        XCTAssertEqual(amazonMeta?.artist, "YOASOBI")

        let qq = try XCTUnwrap(OpenInLink.parse("https://y.qq.com/n/ryqq/songDetail/0039MnYb0qxYhV"))
        let qqMeta = await resolver.metadata(qq)
        XCTAssertEqual(qqMeta?.title, "晴天")
        XCTAssertEqual(qqMeta?.artist, "周杰伦")

        let netease = try XCTUnwrap(OpenInLink.parse("https://music.163.com/#/song?id=186016"))
        let neteaseMeta = await resolver.metadata(netease)
        XCTAssertEqual(neteaseMeta?.title, "晴天")
        XCTAssertEqual(neteaseMeta?.durationSec, 269)

        let requests = await capture.all
        XCTAssertEqual(requests.first?.headers["User-Agent"], MusicLinkResolver.crawlerUserAgent)
        XCTAssertEqual(requests[1].headers["Referer"], "https://y.qq.com/")
        XCTAssertEqual(requests[2].headers["Referer"], "https://music.163.com/")

        let tidal = try XCTUnwrap(OpenInLink.parse("https://listen.tidal.com/album/77646169/track/77646170"))
        XCTAssertEqual(tidal.kind, .track)
        XCTAssertEqual(tidal.id, "77646170")
    }

    func testShortLinkRejectsHttpAndUntrustedHosts() async throws {
        let httpResolver = MusicLinkResolver(fetch: { _, _ in
            .init(status: 302, location: "http://127.0.0.1/internal", body: Data())
        }, catalog: { _, _, _ in [] })
        let short = try XCTUnwrap(OpenInLink.findFirst("https://spotify.link/AbCdEf1234"))
        let httpResult = await httpResolver.resolve(short)
        XCTAssertNil(httpResult)

        let evilResolver = MusicLinkResolver(fetch: { _, _ in
            .init(status: 302, location: "https://evil.example/bounce", body: Data())
        }, catalog: { _, _, _ in [] })
        let evilResult = await evilResolver.resolve(short)
        XCTAssertNil(evilResult)
    }

    private actor CapturedRequests {
        var all: [MusicLinkResolver.FetchRequest] = []
        func add(_ r: MusicLinkResolver.FetchRequest) { all.append(r) }
    }

    // MARK: Share hand-off and strings

    func testInboxHandsTheShareOverOnceAndDropsAStaleOne() {
        let suite = "OpenInTests.\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let now = Date()
        OpenInInbox.put(spotifyTrack, now: now, into: defaults)
        XCTAssertEqual(OpenInInbox.take(now: now.addingTimeInterval(5), from: defaults), spotifyTrack)
        XCTAssertNil(OpenInInbox.take(now: now, from: defaults), "taken once")
        OpenInInbox.put("old", now: now, into: defaults)
        XCTAssertNil(OpenInInbox.take(now: now.addingTimeInterval(OpenInInbox.maxAge + 1), from: defaults))
        OpenInInbox.put("fresh", now: now, into: defaults)
        XCTAssertEqual(OpenInInbox.take(now: now.addingTimeInterval(OpenInInbox.maxAge), from: defaults), "fresh",
                       "ten minutes is still in time")
    }

    func testCopyIsAndroidsApprovedStrings() {
        let zh = Bundle.main.preferredLocalizations.first?.hasPrefix("zh") == true
        XCTAssertEqual(loc("Magic links & sharing"), zh ? "魔法链接与魔法分享" : "Magic links & sharing")
        XCTAssertEqual(loc("QQ Music"), zh ? "QQ 音乐" : "QQ Music")
        XCTAssertEqual(loc("NetEase Cloud Music"), zh ? "网易云音乐" : "NetEase Cloud Music")
        XCTAssertEqual(loc("Open"), zh ? "打开" : "Open")
        XCTAssertEqual(loc("Search"), zh ? "搜索" : "Search")
        XCTAssertEqual(loc("Current account"), zh ? "当前账号" : "Current account")
        XCTAssertEqual(loc("Other accounts"), zh ? "其他账号" : "Other accounts")
        XCTAssertEqual(loc("More account options"), zh ? "更多账号选项" : "More account options")
        XCTAssertEqual(loc("Link in clipboard"), zh ? "剪贴板里有链接" : "Link in clipboard")
        XCTAssertEqual(loc("No music link found"), zh ? "未识别到音乐链接" : "No music link found")
        XCTAssertEqual(String(localized: "Shared \("Spotify") link", bundle: .main),
                       zh ? "分享的 Spotify 链接" : "Shared Spotify link")
        XCTAssertEqual(loc("Links open or search in your current service by default. You can switch to another account from the card's menu."),
                       zh ? "默认用当前的服务打开或搜索链接，也可以从卡片菜单换到其他账号。"
                          : "Links open or search in your current service by default. You can switch to another account from the card's menu.")
        // The share extension's confirmation (YoinShare/Share.xcstrings, bundled in the app for its QA shot).
        // Share to Yoin saves to the Inbox (Android #493 strings_share_inbox.xml).
        XCTAssertEqual(String(localized: "Saved to Inbox", table: "Share", bundle: .main), zh ? "已加入收件箱" : "Saved to Inbox")
        XCTAssertEqual(String(localized: "Find it in Library › Inbox", table: "Share", bundle: .main),
                       zh ? "可在「资料库 › 收件箱」查看" : "Find it in Library › Inbox")
        XCTAssertEqual(String(localized: "Done", table: "Share", bundle: .main), zh ? "完成" : "Done")
        XCTAssertEqual(String(localized: "\("Spotify") link in clipboard", bundle: .main),
                       zh ? "剪贴板里有 Spotify 链接" : "Spotify link in clipboard")
        XCTAssertEqual(loc("Couldn't read details from this link"),
                       zh ? "未能读取此链接的歌曲信息" : "Couldn't read details from this link")
        XCTAssertEqual(loc("Open in browser"),
                       zh ? "在浏览器中打开" : "Open in browser")
    }

    func testUnresolvedFoundLinkCarriesUnresolvedLinkInSearchTarget() async throws {
        let amazon = try XCTUnwrap(OpenInLink.parse("https://music.amazon.co.jp/albums/B0BQ8G6Q1Z"))
        let (c, box) = coordinator([profile("am", .appleMusic, created: 1)], active: "am")
        c.offerShared(amazon.url)
        await until { c.prompt != nil }
        c.accept()
        await until { !box.requests.isEmpty }
        XCTAssertEqual(
            box.requests,
            [.searchTarget(profileId: "am", service: .appleMusic, query: "", metadata: nil, unresolvedLink: amazon)]
        )
    }

    @MainActor
    func testAlbumTrackFocusRequestWaitsAndConsumesOnce() {
        let album1 = MediaId(provider: "spotify", rawId: "album-1")
        let album2 = MediaId(provider: "spotify", rawId: "album-2")
        let song1 = MediaId(provider: "spotify", rawId: "song-1")
        let song2 = MediaId(provider: "spotify", rawId: "song-2")
        let focus = AlbumTrackFocusRequest.shared
        focus.request(songId: song2, albumId: album1)
        XCTAssertTrue(focus.waits(for: album1))
        XCTAssertFalse(focus.waits(for: album2))
        XCTAssertNil(focus.take(for: album1, songIds: []))
        XCTAssertNil(focus.take(for: album2, songIds: [song2]))
        XCTAssertEqual(focus.take(for: album1, songIds: [song1, song2]), song2)
        XCTAssertNil(focus.take(for: album1, songIds: [song1, song2]))
    }

    // MARK: Playlist & artist routing (never search their title)

    func testWayOpensPlaylistAndArtistOnOwnServiceOrExternally() throws {
        let spPlaylist = try XCTUnwrap(OpenInLink.parse("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"))
        let neteasePlaylist = try XCTUnwrap(OpenInLink.parse("https://music.163.com/playlist?id=24381616"))
        let amArtist = try XCTUnwrap(OpenInLink.parse("https://music.apple.com/us/artist/the-killers/6483093"))
        let spTrack = try XCTUnwrap(OpenInLink.findFirst(spotifyTrack))

        let both = [profile("am", .appleMusic, created: 1, name: "AM"),
                    profile("sp", .spotify, created: 2, name: "51")]
        let onlyAM = [profile("am", .appleMusic, created: 1, name: "AM")]

        // Even when Apple Music is active, a Spotify playlist hits the Spotify account rather than searching AM.
        XCTAssertEqual(OpenInRouting.way(spPlaylist, profiles: both, activeId: "am"),
                       .hit(.hit(profileId: "sp", profileName: "51", service: .spotify)))
        // Without a Spotify account, it opens externally instead of searching its title.
        XCTAssertEqual(OpenInRouting.way(spPlaylist, profiles: onlyAM, activeId: "am"),
                       .external(spPlaylist.canonicalUrl))
        // Cross-service playlists without native reader on iOS open externally.
        XCTAssertEqual(OpenInRouting.way(neteasePlaylist, profiles: both, activeId: "sp"),
                       .external(neteasePlaylist.canonicalUrl))
        // Artists follow the same rule: own service hits, missing service opens externally.
        XCTAssertEqual(OpenInRouting.way(amArtist, profiles: both, activeId: "sp"),
                       .hit(.hit(profileId: "am", profileName: "Apple Music", service: .appleMusic)))
        XCTAssertEqual(OpenInRouting.way(amArtist, profiles: [profile("sp", .spotify, created: 2, name: "51")], activeId: "sp"),
                       .external(amArtist.canonicalUrl))
        // Songs stay routed normally.
        XCTAssertEqual(OpenInRouting.way(spTrack, profiles: onlyAM, activeId: "am"), .routed)
    }

    func testCoordinatorNeverSearchesPlaylistOrArtistTitleAcrossServices() async throws {
        let lookup = FakeLookup()
        lookup.metadata = MusicLinkMetadata(kind: .playlist, title: "Late Night Rain", artist: "Curator")
        let neteasePlaylist = try XCTUnwrap(OpenInLink.parse("https://music.163.com/playlist?id=24381616"))
        let spPlaylist = try XCTUnwrap(OpenInLink.parse("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"))
        let amArtist = try XCTUnwrap(OpenInLink.parse("https://music.apple.com/us/artist/the-killers/6483093"))

        let both = [profile("am", .appleMusic, created: 1, name: "AM"),
                    profile("sp", .spotify, created: 2, name: "51")]
        let (c, box) = coordinator(both, active: "am", lookup: lookup)

        // Card accept on NetEase playlist -> openExternal, never searchTarget.
        c.offer(neteasePlaylist)
        await until { c.prompt?.resolved == true }
        c.accept()
        await until { !box.requests.isEmpty }
        XCTAssertEqual(box.requests, [.openExternal(try XCTUnwrap(URL(string: neteasePlaylist.canonicalUrl)))])

        // Direct open() on Spotify playlist while Apple Music is active -> openHit on Spotify, leaving any prompt alone.
        box.requests.removeAll()
        c.offer(try XCTUnwrap(OpenInLink.findFirst(spotifyTrack)))
        let activePromptSerial = c.prompt?.serial
        c.open(spPlaylist)
        await until { !box.requests.isEmpty }
        XCTAssertEqual(box.requests, [.openHit(spPlaylist, profileId: "sp", metadata: nil)])
        XCTAssertEqual(c.prompt?.serial, activePromptSerial, "direct open() must not dismiss an active clipboard card")

        // Direct open() on Apple Music artist when user only has Spotify -> openExternal.
        let (cSp, boxSp) = coordinator([profile("sp", .spotify, created: 1, name: "51")], active: "sp", lookup: lookup)
        cSp.open(amArtist)
        await until { !boxSp.requests.isEmpty }
        XCTAssertEqual(boxSp.requests, [.openExternal(try XCTUnwrap(URL(string: amArtist.canonicalUrl)))])
    }

    // MARK: The card says what its tap does (YOI-233)

    private let qqPlaylist = "https://i2.y.qq.com/n3/other/pages/share/personalized_playlist_v2/index.html?"
        + "platform=11&hosteuin=oSynthetic0000**&id=7326220501"

    func testCardNeverOffersToSearchAPlaylistOrArtist() async throws {
        let nav = profile("nav", .subsonic, created: 1)
        let sp = profile("sp", .spotify, created: 2, name: "51")
        let am = profile("am", .appleMusic, created: 3, name: "AM")
        let spPlaylist = "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"
        let amPlaylist = "https://music.apple.com/us/playlist/synthetic/pl.0000000000000000000000000000000a"
        let amArtist = "https://music.apple.com/us/artist/synthetic/1000000001"
        let cases: [(url: String, accounts: [Profile], action: OpenInAction, menu: [String])] = [
            (qqPlaylist, [nav], .outside, []),
            (qqPlaylist, [sp, nav, am], .outside, []),
            ("https://music.163.com/playlist?id=1000000001", [nav, sp], .outside, []),
            ("https://www.deezer.com/playlist/1111111111", [nav, sp], .outside, []),
            (spPlaylist, [nav], .outside, []),
            (spPlaylist, [nav, sp], .open, ["sp"]),
            (spPlaylist, [sp, nav], .open, ["sp"]),
            (amPlaylist, [nav, sp], .outside, []),
            (amPlaylist, [nav, am], .open, ["am"]),
            (amArtist, [sp], .outside, []),
            (amArtist, [sp, am], .open, ["am"]),
            // Songs and albums as before: searched on another service, every account in the menu.
            (spotifyTrack, [nav, sp], .search, ["nav", "sp"]),
            (spotifyTrack, [sp, nav], .open, ["sp", "nav"]),
            (appleAlbumSong, [nav], .search, ["nav"]),
        ]
        for c in cases {
            for fromShare in [false, true] {
                let (openIn, box) = coordinator(c.accounts, active: c.accounts[0].id)
                openIn.offer(try XCTUnwrap(OpenInLink.findFirst(c.url), c.url), fromShare: fromShare)
                await until { openIn.prompt?.resolved == true }
                let prompt = try XCTUnwrap(openIn.prompt)
                let what = "\(c.url) on \(c.accounts.map(\.id))"
                XCTAssertEqual(prompt.action, c.action, what)
                XCTAssertEqual(prompt.accounts.map(\.profileId), c.menu, what)
                // The tap does what the button says.
                openIn.accept()
                // A search waits for the title on another task.
                for _ in 0..<200 where box.requests.isEmpty { try? await Task.sleep(for: .milliseconds(10)) }
                switch (c.action, box.requests.first) {
                case (.open, .openHit), (.search, .searchTarget), (.outside, .openExternal): break
                default: XCTFail("\(what): \(c.action) did \(String(describing: box.requests.first))")
                }
            }
        }
    }

    func testAShortLinkThatIsAPlaylistChangesTheCardOnceFollowed() async throws {
        let lookup = FakeLookup()
        let short = try XCTUnwrap(OpenInLink.findFirst("https://spotify.link/AbCdEf1234"))
        let followed = try XCTUnwrap(OpenInLink.parse("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"))
        lookup.redirect = followed
        let (c, box) = coordinator([profile("nav", .subsonic, created: 1)], active: "nav", lookup: lookup)
        c.offer(short)
        XCTAssertEqual(c.prompt?.action, .search)
        let before = try XCTUnwrap(c.prompt)
        XCTAssertFalse(OpenInToInbox.keepsLink(before), "not followed yet")
        await until { c.prompt?.resolved == true }
        let after = try XCTUnwrap(c.prompt)
        XCTAssertEqual(after.serial, before.serial, "the same card")
        XCTAssertEqual(after.action, .outside)
        XCTAssertTrue(after.accounts.isEmpty)
        XCTAssertTrue(OpenInToInbox.keepsLink(after))
        c.accept()
        await until { !box.requests.isEmpty }
        XCTAssertEqual(box.requests, [.openExternal(try XCTUnwrap(URL(string: followed.canonicalUrl)))])
    }
}
