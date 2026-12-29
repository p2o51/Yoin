import XCTest
import YoinShared
@testable import Yoin

/// The pages' store with a Plex account in use: what they read, and the plays it counts.
@MainActor
final class PlexLibraryStoreTests: XCTestCase {
    private var bench: PlexBench!
    private var store: LibraryStore!
    private var folder: URL!
    private var suite: String!
    private var fake: PlexFake { bench.fake }

    override func setUp() async throws {
        bench = PlexBench(.demo)
        folder = FileManager.default.temporaryDirectory.appendingPathComponent("plex-store-\(UUID().uuidString)")
        suite = "plex-store-\(UUID().uuidString)"
        let sources = SourceSelection(subsonicSignedIn: false, defaults: UserDefaults(suiteName: suite)!)
        sources.use(.plex)
        store = LibraryStore(
            session: ServerSession(), sources: sources,
            appleMusic: AppleMusicSource(storefront: "us") { _, _ in [:] },
            history: HistoryStore(fileURL: nil), notes: NotesStore(fileURL: folder.appendingPathComponent("notes.json")),
            ratings: LocalRatings(fileURL: folder.appendingPathComponent("ratings.json")),
            disk: DetailDiskCache(directory: folder.appendingPathComponent("disk")),
            plexAccount: (bench.source(), "plex:test:\(suite!)"))
    }

    override func tearDown() async throws {
        fake.stop()
        UserDefaults.standard.removePersistentDomain(forName: suite)
        try? FileManager.default.removeItem(at: folder)
    }

    private func eventually(_ what: String, _ met: () -> Bool) async throws {
        for _ in 0..<200 where !met() { try await Task.sleep(for: .milliseconds(20)) }
        XCTAssertTrue(met(), what)
    }

    private func track(_ key: String, of album: String) async throws -> PlayableTrack {
        await store.loadAlbum(PlexFake.rawId(album))
        let found = try XCTUnwrap(store.albumDetails[PlexFake.rawId(album)])
        let song = try XCTUnwrap(found.tracks.first { $0.id.rawId == PlexFake.rawId(key) })
        return try XCTUnwrap(store.playable(PlaylistEntry(album: found, track: song)))
    }

    func test_should_countAPlayOnce_when_aSongWasHeard() async throws {
        let song = try await track("3001", of: "300")
        fake.forget()
        store.scrobble(song, submission: false)
        store.scrobble(song, submission: true)
        try await eventually("counted") { !self.fake.asked("/:/scrobble").isEmpty }
        try await Task.sleep(for: .milliseconds(200))
        XCTAssertEqual(fake.asked("/:/scrobble").map { $0.query["key"] }, ["3001"])
        XCTAssertTrue(fake.asked("/:/timeline").isEmpty, "Plex counts a finished timeline too")
    }

    func test_should_keepAPlay_when_theServerIsAway() async throws {
        let song = try await track("3002", of: "300")
        fake.edit { $0.instead = { $0.path == "/:/scrobble" ? .status(503) : nil } }
        store.scrobble(song, submission: true)
        try await eventually("tried") { !self.fake.asked("/:/scrobble").isEmpty }
        try await Task.sleep(for: .milliseconds(200))
        fake.edit { $0.instead = nil }
        fake.forget()
        store.flushScrobbles()
        try await eventually("sent later") { !self.fake.asked("/:/scrobble").isEmpty }
        XCTAssertEqual(fake.asked("/:/scrobble").map { $0.query["key"] }, ["3002"])
    }

    func test_should_readMoreHits_when_theSearchHasMore() async throws {
        await store.runSearch("o", scope: .library)
        let first = try XCTUnwrap(store.search?.songs.count)
        XCTAssertGreaterThan(first, 0)
        guard store.searchMore(.songs) == .available else { return XCTFail("the demo library has more songs with an o") }
        await store.loadMoreSearch(.songs)
        let songs = try XCTUnwrap(store.search?.songs)
        XCTAssertGreaterThan(songs.count, first)
        XCTAssertEqual(Set(songs.map(\.track.id.rawId)).count, songs.count, "no song twice")
    }

    func test_should_sayNoAddress_when_theServerCannotBeReached() async {
        fake.stop()
        await store.runSearch("o", scope: .library)
        let said = store.searchFailure ?? ""
        XCTAssertFalse(said.isEmpty)
        XCTAssertFalse(said.contains("127.0.0.1"), said)
        XCTAssertFalse(said.contains("NSURL"), said)
    }
}
