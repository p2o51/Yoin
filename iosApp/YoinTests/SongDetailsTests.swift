import XCTest
import YoinShared
@testable import Yoin

/// 51, 2027-01-02: whatever was played from the Inbox showed a stand-in cover and no artist. The queue gets what the Inbox
/// knows of a song at once, the account fills in the rest while the song plays, and the rows kept of older plays are
/// filled in the same way.
@MainActor
final class SongDetailsTests: XCTestCase {
    private var dir: URL!
    private var suite = ""

    override func setUp() async throws {
        dir = FileManager.default.temporaryDirectory.appendingPathComponent("song-details-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        suite = "song-details-\(UUID().uuidString)"
    }

    override func tearDown() async throws {
        try? FileManager.default.removeItem(at: dir)
        UserDefaults().removePersistentDomain(forName: suite)
    }

    // MARK: Helpers

    private static let cover = "https://is1-ssl.mzstatic.com/image/thumb/a/600x600bb.jpg"

    /// What Apple Music is asked, and a gate that holds its answer back.
    @MainActor
    private final class Apple {
        var asked: [(path: String, ids: [String])] = []
        var fails = false
        var held: CheckedContinuation<Void, Never>?
        var holds = false

        static func song(_ id: String) -> AppleMusicJSON.Object {
            ["id": id, "type": "songs", "attributes": [
                "name": "Song \(id)", "artistName": "Artist \(id)", "albumName": "Album \(id)", "durationInMillis": 201_000,
                "url": "https://music.apple.com/us/album/x/900?i=\(id)", "playParams": ["id": id],
                "artwork": ["url": "https://is1-ssl.mzstatic.com/image/thumb/\(id)/{w}x{h}bb.jpg"],
            ] as [String: Any], "relationships": ["albums": ["data": [["id": "900", "type": "albums"]]]]]
        }

        lazy var source = AppleMusicSource(storefront: "us") { path, query in
            guard let ids = query["ids"] else { return [:] }
            self.asked.append((path, ids.split(separator: ",").map(String.init)))
            if self.fails { throw URLError(.notConnectedToInternet) }
            if self.holds { await withCheckedContinuation { self.held = $0 } }
            let songs = ids.split(separator: ",").map(String.init).filter { $0 != "404" }
            if path.hasSuffix("me/library/songs") {
                // Just added: Apple has no picture of its own for it yet, its catalog song has.
                return ["data": songs.map { id -> AppleMusicJSON.Object in
                    ["id": id, "type": "library-songs", "attributes": ["name": "Song", "artistName": "Artist", "albumName": "Album"],
                     "relationships": ["catalog": ["data": [Self.song("77")]]]]
                }]
            }
            return ["data": songs.map(Self.song)]
        }
    }

    private func store(_ apple: Apple, history: HistoryStore? = nil) -> LibraryStore {
        let sources = SourceSelection(subsonicSignedIn: false, defaults: UserDefaults(suiteName: suite)!)
        sources.use(.appleMusic)
        return LibraryStore(session: ServerSession(), sources: sources, appleMusic: apple.source,
                            history: history ?? HistoryStore(fileURL: nil),
                            notes: NotesStore(fileURL: dir.appendingPathComponent("notes.json")),
                            ratings: LocalRatings(fileURL: dir.appendingPathComponent("ratings.json")),
                            disk: DetailDiskCache(directory: dir.appendingPathComponent("disk")))
    }

    private func inbox(artwork: String? = cover, coverKey: String? = nil, coverProfile: String? = nil,
                       artist: String = "Mina Asahi", album: String? = "Silver Harbor", length: Int? = 214) -> InboxEntry {
        InboxEntry(id: "e1", kind: .song, title: "Harbor", artist: artist, album: album, artworkUrl: artwork, coverKey: coverKey,
                   coverProfileId: coverProfile, isrc: nil, upc: nil, durationSec: length, origin: .camera, originService: nil,
                   originProvider: nil, originId: nil, dedupeKey: "k", state: .library, addedAt: 1, listedAt: 1, updatedAt: 1)
    }

    private func match(_ id: String = "101", title: String = "Harbor", detail: String? = "Silver Harbor") -> InboxMatch {
        InboxMatch(provider: AppleMusicMapping.provider, state: .found(mediaId: id, title: title, detail: detail))
    }

    private func bare(_ id: String, provider: String = AppleMusicMapping.provider) -> PlayableTrack {
        PlayableTrack(id: id, provider: provider, title: "Song", artist: "", album: "", albumId: nil, durationSec: 0,
                      streamURL: AppleMusicMapping.streamURL(rawId: id), coverURL: nil)
    }

    private func settle(_ until: @MainActor () -> Bool) async {
        for _ in 0..<400 where !until() { try? await Task.sleep(for: .milliseconds(5)) }
    }

    // MARK: What the Inbox gives the queue

    func test_should_playWithArtistAlbumCoverAndLength_when_theInboxKnowsThem() throws {
        let store = store(Apple())
        let song = try XCTUnwrap(InboxPlayback.song(inbox(), match(), profileId: "p1", store: store))
        let track = try XCTUnwrap(store.playable(song))
        XCTAssertEqual(track.title, "Harbor")
        XCTAssertEqual(track.artist, "Mina Asahi")
        XCTAssertEqual(track.album, "Silver Harbor")
        XCTAssertEqual(track.coverURL?.absoluteString, Self.cover)
        XCTAssertEqual(track.durationSec, 214)
        XCTAssertEqual(track.id, "101", "the id it was found under is the one that plays")
        XCTAssertEqual(track.missingDetails, [])
        // Now Playing: that cover, not one borrowed from the mock library.
        XCTAssertEqual(AppModel.album(for: track, library: MockLibrary.shared).palette.cover?.url.absoluteString, Self.cover)
    }

    func test_should_leaveTheCoverToTheAccount_when_theEntrysIsAFileOrAnotherAccounts() throws {
        let store = store(Apple())
        for entry in [inbox(artwork: "yoin-inbox-cover:abc.jpg"), inbox(artwork: "file:///var/x.jpg"),
                      inbox(artwork: nil, coverKey: "al-1", coverProfile: "p2"), inbox(artwork: nil)] {
            let song = try XCTUnwrap(InboxPlayback.song(entry, match(), profileId: "p1", store: store))
            let track = try XCTUnwrap(store.playable(song))
            XCTAssertNil(track.coverURL)
            XCTAssertEqual(track.missingDetails, [.cover])
        }
    }

    func test_should_takeTheEntrysWords_when_theAnswerHasNone() throws {
        let store = store(Apple())
        let song = try XCTUnwrap(InboxPlayback.song(inbox(artist: " "), match(title: "", detail: nil), profileId: "p1", store: store))
        let track = try XCTUnwrap(store.playable(song))
        XCTAssertEqual(track.title, "Harbor")
        XCTAssertEqual(track.album, "Silver Harbor")
        XCTAssertEqual(track.missingDetails, [.artist])
    }

    func test_should_giveAPlaylistsSongItsCover_when_theAnswerKeptOne() {
        let found = InboxPlaylistTrackMatch(position: 0, status: .matched, trackId: "applemusic:101", title: "Harbor",
                                            artist: "Mina Asahi", album: "Silver Harbor", albumId: "900", durationSec: 214,
                                            artworkUrl: Self.cover)
        XCTAssertEqual(InboxPlaylistActions.entry(found, number: 1, store: store(Apple()))?.album.coverURL?.absoluteString, Self.cover)
    }

    // MARK: The queue

    func test_should_fillTheQueueWithoutLoadingAgain_when_theAnswerComes() {
        let output = FakeAudioOutput()
        let engine = PlayerEngine(output: output, shuffler: { $0.reversed() })
        engine.setShuffle(true)
        engine.play(queue: [bare("1"), bare("2"), bare("3")])
        output.tick(to: 12)
        let slots = engine.queue.map(\.id)
        var shown = 0
        engine.onStateChange = { shown += 1 }
        var known: [String: PlayableTrack] = [:]
        for id in ["1", "2", "3"] {
            var t = bare(id)
            (t.title, t.artist, t.album, t.albumId, t.durationSec) = ("Other", "Artist \(id)", "Album", "900", 200)
            t.coverURL = URL(string: Self.cover)
            known[id] = t
        }
        engine.fill(provider: AppleMusicMapping.provider, with: known)
        XCTAssertEqual(engine.queue.map(\.track.artist), ["Artist 1", "Artist 3", "Artist 2"])
        XCTAssertEqual(engine.queue.map(\.id), slots)
        XCTAssertEqual(engine.currentTrack?.title, "Song", "what is there stays")
        XCTAssertEqual(engine.currentTrack?.coverURL?.absoluteString, Self.cover)
        XCTAssertEqual(engine.progress.durationSec, 200)
        XCTAssertEqual(engine.progress.positionSec, 12)
        XCTAssertEqual(output.loads, 1, "the sound goes on")
        XCTAssertTrue(engine.isPlaying)
        XCTAssertEqual(shown, 1, "the lock screen is told")
        // The same answer again changes nothing; the order before the shuffle is filled too.
        engine.fill(provider: AppleMusicMapping.provider, with: known)
        XCTAssertEqual(shown, 1)
        engine.setShuffle(false)
        XCTAssertEqual(engine.queue.map(\.track.artist), ["Artist 1", "Artist 2", "Artist 3"])
    }

    func test_should_leaveOtherSongsAlone_when_filling() {
        let engine = PlayerEngine(output: FakeAudioOutput(), shuffler: { $0 })
        var whole = bare("1")
        (whole.artist, whole.album, whole.durationSec) = ("Mine", "Mine", 100)
        whole.coverURL = URL(string: "https://x/mine.jpg")
        engine.play(queue: [whole, bare("1", provider: "spotify"), bare("2")])
        var other = whole
        (other.artist, other.durationSec) = ("Theirs", 300)
        other.coverURL = URL(string: Self.cover)
        let before = engine.queue
        engine.fill(provider: AppleMusicMapping.provider, with: ["1": other])
        XCTAssertEqual(engine.queue, before)
    }

    func test_should_askForTheSongPlayingFirst_andOnlyForSongsThatLackSomething() {
        var whole = bare("2")
        (whole.artist, whole.album, whole.durationSec, whole.coverURL) = ("A", "B", 1, URL(string: Self.cover))
        var file = bare("f")
        file.provider = InboxTemporaryTracks.provider
        let queue = [bare("1"), whole, bare("3"), bare("x", provider: "spotify"), file, bare("4"), bare("3")]
        let asks = { SongDetailsFill.wanted(queue, current: $0, provider: AppleMusicMapping.provider, except: $1) }
        XCTAssertEqual(asks(2, []), ["3", "4", "1"])
        XCTAssertEqual(asks(nil, ["4"]), ["1", "3"])
        let many = (0..<9).map { bare("\($0)", provider: "spotify") }
        XCTAssertEqual(SongDetailsFill.wanted(many, current: 8, provider: "spotify", except: []), ["8", "0", "1"])
    }

    // MARK: Asking the account

    func test_should_startAtOnceAndFillIn_when_theAnswerIsLate() async throws {
        let apple = Apple()
        apple.holds = true
        let store = store(apple)
        let output = FakeAudioOutput()
        let engine = PlayerEngine(output: output)
        let fill = SongDetailsFill(player: engine, store: store)
        engine.play(queue: [bare("101"), bare("404"), bare("102")])
        store.recordHistory(try XCTUnwrap(engine.currentTrack), submission: false, positionSec: 0)
        let task = fill.run()
        XCTAssertTrue(output.playing, "nobody waits for the answer")
        await settle { apple.held != nil }
        XCTAssertEqual(apple.asked.map(\.ids), [["101", "404", "102"]], "one request for the whole queue")
        XCTAssertNil(fill.run(), "what is being asked isn't asked twice")
        apple.holds = false
        apple.held?.resume()
        await task?.value
        XCTAssertEqual(engine.queue.map(\.track.artist), ["Artist 101", "", "Artist 102"])
        XCTAssertEqual(engine.currentTrack?.albumId, "900")
        XCTAssertEqual(engine.currentTrack?.durationSec, 201)
        XCTAssertNotNil(engine.currentTrack?.coverURL)
        XCTAssertEqual(output.loads, 1)
        let play = try XCTUnwrap(store.history.plays.first)
        XCTAssertEqual(play.artist, "Artist 101")
        XCTAssertEqual(play.coverKey, engine.currentTrack?.coverURL?.absoluteString)
        XCTAssertNil(fill.run(), "a song Apple Music doesn't have isn't asked about again")
    }

    func test_should_askAgain_when_thereWasNoNetwork() async {
        let apple = Apple()
        apple.fails = true
        let engine = PlayerEngine(output: FakeAudioOutput())
        let fill = SongDetailsFill(player: engine, store: store(apple))
        engine.play(queue: [bare("101")])
        await fill.run()?.value
        XCTAssertEqual(engine.currentTrack?.artist, "")
        apple.fails = false
        await fill.run()?.value
        XCTAssertEqual(engine.currentTrack?.artist, "Artist 101")
    }

    func test_should_fillALibrarySongFromItsCatalogSong_when_appleHasNoCoverOfItsOwnYet() async throws {
        let apple = Apple()
        let (known, asked) = await store(apple).songDetails(["library:i.abc", "101"])
        XCTAssertEqual(asked, ["library:i.abc", "101"])
        XCTAssertEqual(Set(apple.asked.map(\.path)), ["/v1/me/library/songs", "/v1/catalog/us/songs"])
        let song = try XCTUnwrap(known["library:i.abc"])
        XCTAssertEqual(song.artist, "Artist")
        XCTAssertEqual(song.coverURL?.absoluteString.contains("/77/"), true)
        XCTAssertEqual(song.albumId, "900")
    }

    // MARK: Rows kept

    func test_should_fillOnlyWhatIsMissing_when_rowsWereKeptWithoutAnArtist() async throws {
        let apple = Apple()
        let file = dir.appendingPathComponent("history.json")
        let history = HistoryStore(fileURL: file)
        let am = AppleMusicMapping.provider
        func play(_ id: String, scope: String = am, artist: String = "", cover: String? = nil, at: Int64) {
            history.recordPlay(scope: scope, provider: am, songId: id, albumId: nil, artistId: nil, title: "Kept \(id)", album: "",
                               artist: artist, coverKey: cover, durationSec: 0, at: at)
        }
        play("101", at: 1)
        play("102", artist: "Mine", cover: "https://x/mine.jpg", at: 2)
        play("101", at: 3)
        play("103", scope: "someone else", at: 4)
        let store = store(apple, history: history)
        let note = try XCTUnwrap(store.notes.add(provider: am, trackId: "105", content: "words", positionMs: nil, title: "Kept", artist: ""))
        await store.fillNamelessRecords()
        XCTAssertEqual(apple.asked.map(\.ids), [["101", "105"]])
        XCTAssertEqual(history.plays.map(\.artist), ["Artist 101", "Mine", "Artist 101", ""])
        XCTAssertEqual(history.plays.map(\.title), ["Kept 101", "Kept 102", "Kept 101", "Kept 103"])
        XCTAssertEqual(history.plays[0].durationSec, 201)
        XCTAssertEqual(history.plays[1].coverKey, "https://x/mine.jpg")
        XCTAssertEqual(history.activities.map(\.subtitle), ["Artist 101", "Mine", "Artist 101", ""])
        XCTAssertEqual(history.albumStats(scope: am, provider: am, albumId: "900")?.playCount, 2)
        XCTAssertEqual(history.plays(scope: am, provider: am).map(\.artist), ["Artist 101", "Mine", "Artist 101"])
        let named = try XCTUnwrap(store.notes.note(id: note.id))
        XCTAssertEqual(named.artist, "Artist 105")
        XCTAssertEqual(named.updatedAt, note.updatedAt, "a name filled in is no edit")
        // Nothing left to ask; what was filled is on the disk.
        await store.fillNamelessRecords()
        XCTAssertEqual(apple.asked.count, 1)
        history.flush()
        XCTAssertEqual(HistoryStore(fileURL: file).plays.map(\.artist), ["Artist 101", "Mine", "Artist 101", ""])
    }

    func test_should_askAtTheNextLook_when_keptRowsCouldntBeAskedAbout() async {
        let apple = Apple()
        apple.fails = true
        let store = store(apple)
        store.history.recordPlay(scope: store.historyScope, provider: store.provider, songId: "101", albumId: nil, artistId: nil,
                                 title: "Kept", album: "", artist: "", coverKey: nil, durationSec: 0)
        await store.fillNamelessRecords()
        XCTAssertEqual(store.history.plays.first?.artist, "")
        apple.fails = false
        await store.fillNamelessRecords()
        XCTAssertEqual(store.history.plays.first?.artist, "Artist 101")
    }
}
