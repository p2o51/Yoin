import XCTest
import YoinShared
@testable import Yoin

/// A Plex library as Yoin's own models (PlexSource), and the names its songs and covers go by (PlexUrls).
@MainActor
final class PlexSourceTests: XCTestCase {
    private var bench: PlexBench!
    private var source: PlexSource!
    private var fake: PlexFake { bench.fake }

    override func setUp() async throws {
        bench = PlexBench()
        source = bench.source()
    }

    override func tearDown() async throws { bench.fake.stop() }

    private func id(_ key: String) -> String { PlexFake.rawId(key) }

    // MARK: Library

    func test_should_listTheLibrary_when_browsed() async throws {
        let newest = try await source.albums(.newest, start: 0, size: 2)
        XCTAssertEqual(newest.albums.map(\.title), ["Vale", "Low Season"])
        XCTAssertEqual(newest.next, 2)
        let rest = try await source.albums(.newest, start: 2, size: 2)
        XCTAssertEqual(rest.albums.map(\.title), ["Harbour"])
        XCTAssertNil(rest.next)
        let artists = try await source.artists()
        XCTAssertEqual(artists.map(\.title), ["The Lanterns", "Mira Vale"], "in the server's order, articles aside")
    }

    func test_should_openAnAlbumWithItsSongs_when_asked() async throws {
        let found = try await source.album(id("265"))
        let album = try XCTUnwrap(found)
        XCTAssertEqual(album.id, MediaId(provider: "plex", rawId: id("265")))
        XCTAssertEqual(album.artist, "The Lanterns")
        XCTAssertEqual(album.year, 2014)
        XCTAssertEqual(album.rating, 8)
        XCTAssertEqual(album.tracks.map(\.title), ["Low Tide", "High Water", "Old Rope"])
        XCTAssertEqual(album.tracks[0].rating, 7, "half stars stay")
        XCTAssertNil(album.tracks[1].rating)
        XCTAssertEqual(album.tracks[1].artist, "The Lanterns feat. Mira Vale")
        XCTAssertEqual(album.tracks[0].durationSec, 6)
        XCTAssertEqual(album.tracks[0].sizeBytes, Int64(PlexFakeSound.wavSize(ms: 6000)))
    }

    func test_should_openASongWithoutTags_when_itHasNoTitleOrAlbum() async throws {
        let track = try await source.track(id("304"))
        let song = try XCTUnwrap(track)
        XCTAssertEqual(song.title, "07 Untitled Take", "named after its file")
        XCTAssertNil(song.albumId)
        let entry = source.mapping.entry(song, index: 0)
        XCTAssertFalse(entry.track.title.isEmpty)
    }

    func test_should_haveNothing_when_theItemIsGone() async throws {
        let album = try await source.album(id("999"))
        let artist = try await source.artist(id("999"))
        XCTAssertNil(album)
        XCTAssertNil(artist)
    }

    func test_should_sayTheServerHadAProblem_when_itAnswers500() async {
        fake.edit { $0.instead = { $0.path.hasPrefix("/library") ? .status(500) : nil } }
        let error = await bench.failure { _ = try await self.source.album(self.id("265")) }
        XCTAssertEqual(error?.kind, .http)
        XCTAssertEqual(error?.httpStatus, 500)
        XCTAssertEqual(error?.isTransient, true)
        XCTAssertTrue(bench.signedOut.isEmpty)
    }

    func test_should_readPlaylistsOnly_when_opened() async throws {
        let rows = try await source.playlists()
        XCTAssertEqual(rows.map(\.title), ["Evening"])
        let found = try await source.playlist(id("900"))
        let page = try XCTUnwrap(found)
        XCTAssertEqual(page.entries.map(\.track.title), ["High Water", "Low Tide"], "in the playlist's order")
        XCTAssertEqual(page.canWrite, false)
        XCTAssertEqual(page.entries[1].track.rating, 7)
    }

    func test_should_searchTheAccountsLibrary_when_asked() async throws {
        let r = try await source.search("vale")
        XCTAssertEqual(r.artists.map(\.title), ["Mira Vale"])
        XCTAssertEqual(r.albums.map(\.title), ["Vale"])
        let songs = try await source.search("o", limit: 1)
        XCTAssertEqual(songs.songs.count, 1)
        XCTAssertTrue(songs.more.contains(.songs), "there is another")
        let all = try await source.search("o", limit: 20)
        XCTAssertFalse(all.more.contains(.songs))
    }

    // MARK: Words, ratings, plays

    func test_should_readTheServersLyrics_when_itHasThem() async throws {
        let words = try await source.lyrics(id("301"))
        XCTAssertEqual(words?.lines.map(\.text), ["The tide goes out", "The tide comes in"])
        XCTAssertEqual(words?.synced, true)
        let none = try await source.lyrics(id("302"))
        XCTAssertNil(none)
    }

    func test_should_sendTheScoreAsItIs_when_rated() async throws {
        try await source.rate(id("302"), 7)
        let sent = try XCTUnwrap(fake.asked("/:/rate").last)
        XCTAssertEqual(sent.query["key"], "302")
        XCTAssertEqual(sent.query["rating"].flatMap(Double.init), 7)
        let after = try await source.album(id("265"))
        XCTAssertEqual(after?.tracks[1].rating, 7)
        try await source.rate(id("302"), nil)
        let cleared = try await source.album(id("265"))
        XCTAssertNil(cleared?.tracks[1].rating)
    }

    func test_should_sendRatingsThatWaited_when_theServerIsBack() async {
        let file = FileManager.default.temporaryDirectory.appending(path: "plex-ratings-\(UUID().uuidString)/ratings.json")
        defer { try? FileManager.default.removeItem(at: file.deletingLastPathComponent()) }
        let outbox = RatingOutbox(fileURL: nil), ratings = LocalRatings(fileURL: file)
        let scope = PlexSource.scope(serverId: PlexFake.serverId, userId: "user-uuid-1")
        let entry = RatingOutbox.Entry(scope: scope, songId: id("302"))
        let before = AccountScope.shared.plex
        AccountScope.shared.plex = scope
        defer { AccountScope.shared.plex = before }
        ratings.set(6.5, provider: "plex", songId: entry.songId)
        outbox.mark(entry)
        fake.edit { $0.instead = { $0.path == "/:/rate" ? .status(503) : nil } }
        let down = await outbox.pushPlex(entry, ratings: ratings, activeScope: { scope }, source: source)
        XCTAssertEqual(down, .kept)
        fake.edit { $0.instead = nil }
        let up = await outbox.pushPlex(entry, ratings: ratings, activeScope: { scope }, source: source)
        XCTAssertEqual(up, .sent)
        XCTAssertTrue(outbox.pending.isEmpty)
        // Another account's rating is never sent to this one.
        outbox.mark(entry)
        let other = await outbox.pushPlex(entry, ratings: ratings, activeScope: { "plex|x|y" }, source: source)
        XCTAssertEqual(other, .kept)
        XCTAssertEqual(outbox.pending, [entry])
    }

    // MARK: Names without a token

    func test_should_nameNoTokenOrAddress_when_handingOutCovers() async throws {
        let album = try await source.album(id("265"))
        let url = try XCTUnwrap(album?.coverURL)
        XCTAssertEqual(url.host(), "\(PlexFake.serverId).plex-a.plex.invalid")
        XCTAssertFalse(url.absoluteString.contains("token"))
        XCTAssertFalse(url.absoluteString.contains("127.0.0.1"))
        XCTAssertEqual(PlexUrls.picture(of: url)?.path, "/library/metadata/265/thumb/1700000000")
        XCTAssertEqual(LibraryStore.coverKey(url, provider: "plex"), "/library/metadata/265/thumb/1700000000")
        // One picture for two accounts on this server.
        let other = try XCTUnwrap(PlexUrls.cover(profileId: "plex-b", serverId: PlexFake.serverId,
                                                 coverArtId: "/library/metadata/265/thumb/1700000000", sizePx: PlexUrls.picture(of: url)!.sizePx!))
        XCTAssertNotEqual(url, other)
        XCTAssertEqual(CoverRef(url: url).key, CoverRef(url: other).key)
    }

    func test_should_giveBackTheSong_when_itsAddressIsRead() throws {
        let url = try XCTUnwrap(PlexUrls.song(profileId: "plex-a", serverId: "srv", ratingKey: "42", sourceKbps: 900,
                                              sizeBytes: 1234, durationMs: 60_500, codec: "flac"))
        let song = try XCTUnwrap(PlexUrls.song(of: url))
        XCTAssertEqual(song.rawId, "srv_42")
        XCTAssertEqual(song.sourceKbps, 900)
        XCTAssertEqual(song.durationMs, 60_500)
        XCTAssertEqual(song.codec, "flac")
        XCTAssertEqual(song.fileCacheKey, "plex://srv/song/42?size=1234")
        XCTAssertNil(PlexUrls.picture(of: url))
        XCTAssertNil(PlexUrls.song(of: URL(string: "https://srv.plex-a.plex.invalid.example.com/song/42")!))
    }

    func test_should_sayNoToken_when_credentialsArePrinted() {
        let c = fake.credentials()
        var dumped = ""
        dump(c, to: &dumped)
        for text in ["\(c)", String(reflecting: c), "\(c.server)", dumped, "\(Mirror(reflecting: c).children.map { "\($0)" })"] {
            XCTAssertFalse(text.contains("token-1"), text)
        }
    }

    // MARK: Covers

    func test_should_loadACoverWithTheTokenInAHeader_when_asked() async throws {
        let album = try await source.album(id("265"))
        let (data, type, status) = try await loadCover(XCTUnwrap(album?.coverURL))
        XCTAssertEqual(status, 200)
        XCTAssertEqual(type, "image/png")
        XCTAssertNotNil(UIImage(data: data))
        let sent = try XCTUnwrap(fake.asked("/photo/:/transcode").last)
        XCTAssertEqual(sent.token, "server-token-1")
        XCTAssertNil(sent.query["X-Plex-Token"])
    }

    func test_should_loadACoverThroughTheSharedSession_when_theLoaderIsRegistered() async throws {
        PlexCoverLoader.register()
        let before = PlexCoverLoader.sessions
        PlexCoverLoader.sessions = { [bench] in bench!.sessions }
        defer { PlexCoverLoader.sessions = before }
        let album = try await source.album(id("265"))
        let (data, response) = try await URLSession.shared.data(from: XCTUnwrap(album?.coverURL))
        XCTAssertEqual((response as? HTTPURLResponse)?.statusCode, 200)
        XCTAssertEqual(response.url?.host(), "\(PlexFake.serverId).plex-a.plex.invalid", "the real address stays inside")
        XCTAssertNotNil(UIImage(data: data))
    }

    func test_should_renewTheToken_when_aCoverIsRefused() async throws {
        let album = try await source.album(id("265"))
        fake.edit { ($0.serverToken, $0.listedToken) = ("server-token-2", "server-token-2") }
        let (_, _, status) = try await loadCover(XCTUnwrap(album?.coverURL))
        XCTAssertEqual(status, 200)
        XCTAssertEqual(fake.asked("/photo/:/transcode").map(\.token), ["server-token-1", "server-token-2"])
    }

    func test_should_notSendTheTokenOn_when_theServerSendsElsewhere() async throws {
        let elsewhere = PlexFake(library: .small)
        defer { elsewhere.stop() }
        let album = try await source.album(id("265"))
        let target = elsewhere.url.absoluteString
        fake.edit { $0.instead = { PlexFake.Reply(status: 302, headers: ["Location": target + $0.path]) } }
        let (_, _, status) = try await loadCover(XCTUnwrap(album?.coverURL))
        XCTAssertEqual(status, 302)
        let error = await bench.failure { _ = try await self.source.album(self.id("266")) }
        XCTAssertNotNil(error)
        XCTAssertTrue(elsewhere.seen.isEmpty)
    }

    private func loadCover(_ url: URL) async throws -> (Data, String?, Int) {
        let before = PlexCoverLoader.sessions
        PlexCoverLoader.sessions = { [bench] in bench!.sessions }
        defer { PlexCoverLoader.sessions = before }
        return try await PlexCoverLoader.load(url)
    }
}
