@preconcurrency import SpotifyiOS
import XCTest
@testable import Yoin

/// YOI-156: a song tapped in a playlist woke Spotify on that song alone, and Spotify went on through its album
/// or its own recommendations. Once connected, Spotify is moved onto the playlist or album at the song. Same
/// fakes as SpotifyBrokenConnectionTests, with albums and playlists the fake Spotify app plays through.
@MainActor
final class SpotifyQueueHandoffTests: XCTestCase {
    private var app: FakeSpotifyApp!
    private var remote: SpotifyRemote!
    private var spotify: SpotifyAudioOutput!
    private var engine: PlayerEngine!
    private var source: SpotifySource!

    private let a = "4unM7lTfMfbiFMc6Hgnar6", b = "2JXQjdWdKhpdYYs48QEc2j", c = "3rH0pSMX1qwb5CaiefcTi4"
    private let d = "0DiWol3AO6WpXZgp0goxAV", x = "5CQ30WqJwcep0pYcV4AMNc"
    private let list = "spotify:playlist:pl1"

    override func setUp() {
        WebStub.reset()
        UserDefaults.standard.set(true, forKey: "spotifyContextStart")
        let app = FakeSpotifyApp()
        self.app = app
        remote = SpotifyRemote(makeLink: { _, _ in FakeLink(app: app) }, clientId: { "cid" }, enabled: { true })
        app.remote = remote
        remote.bind(account: "p1")
        remote.token = { "tok" }
        spotify = SpotifyAudioOutput(remote: remote, issues: SpotifyIssues(), spotifyInstalled: { true }, device: .phone)
        spotify.appInBackground = { app.yoinAway }
        engine = PlayerEngine(output: spotify)
        let cfg = URLSessionConfiguration.ephemeral
        cfg.protocolClasses = [WebStub.self]
        source = SpotifySource(api: SpotifyWebAPI(token: { "tok" }, session: URLSession(configuration: cfg), sleep: { _ in }))
        spotify.control = source
    }

    override func tearDown() {
        UserDefaults.standard.removeObject(forKey: "spotifyContextStart")
        spotify.control = nil
        spotify.stop()
        remote.disconnect()
        spotify = nil
        engine = nil
        remote = nil
        app = nil
        source = nil
        SpotifyPlayingDevice.shared.name = nil
    }

    private func item(_ id: String) -> SpotifyAudioOutput.Item { SpotifyAudioOutput.Item(url(id))! }
    private func url(_ id: String) -> URL { SpotifyAudioOutput.streamURL(trackId: id) }
    private func uri(_ id: String) -> String { "spotify:track:\(id)" }

    private func song(_ id: String) -> PlayableTrack {
        PlayableTrack(id: id, provider: SpotifyMapping.provider, title: id, artist: "A", album: "Al", albumId: nil,
                      durationSec: 200, streamURL: url(id), coverURL: nil)
    }

    private func waitUntil(_ seconds: Double = 8, _ what: String, _ done: () -> Bool) async throws {
        let end = Date().addingTimeInterval(seconds)
        while !done() {
            guard Date() < end else { return XCTFail("timed out \(what)") }
            try await Task.sleep(for: .milliseconds(20))
        }
    }

    private func pause(_ sec: Double) async throws { try await Task.sleep(for: .seconds(sec)) }

    /// A playlist page's start, as AppModel makes one.
    private func tap(_ ids: [String], at: Int, uri: String? = nil, indices: [Int]? = nil) {
        let uri = uri ?? list
        app.contexts[uri] = ids.map(self.uri)
        spotify.contextPlan = SpotifyContextPlan(uri: uri, trackIds: ids, indices: indices ?? Array(ids.indices))
        engine.play(queue: ids.map(song), startAt: at)
    }

    // MARK: After the jump

    func test_should_playOnThroughThePlaylist_when_spotifyHandsBack() async throws {
        tap([a, b, c, d], at: 1)
        try await waitUntil(8, "for the playlist") { self.app.contextURI == self.list }
        try await pause(0.6)
        XCTAssertEqual(app.contextPlays, ["\(list)@1"])
        XCTAssertEqual(app.wakes, 1)
        XCTAssertEqual(app.plays, [], "the song is never started alone a second time")
        XCTAssertEqual(app.shuffles.last, false)
        XCTAssertEqual(app.repeats.last, .context, "repeat all, as Yoin shows it")
        XCTAssertNil(engine.failure)
        XCTAssertTrue(engine.isPlaying)
        XCTAssertEqual(engine.currentTrack?.id, b)
        // Song after song without Yoin sending anything.
        app.endSong()
        try await waitUntil(3, "for C") { self.engine.currentTrack?.id == self.c }
        app.endSong()
        try await waitUntil(3, "for D") { self.engine.currentTrack?.id == self.d }
        XCTAssertEqual(app.enqueues, [], "nothing of Yoin's is left in Spotify's queue")
        XCTAssertEqual(app.contextPlays.count, 1)
        XCTAssertEqual(app.plays, [])
    }

    func test_should_goBackToWhereTheSongWas_when_itIsMovedLater() async throws {
        app.positionMs = 8000
        tap([a, b, c], at: 0)
        try await waitUntil(8, "for the seek back") { !self.app.seeks.isEmpty }
        XCTAssertEqual(app.contextPlays, ["\(list)@0"])
        XCTAssertTrue((8000...11_000).contains(app.seeks[0]), "sought \(app.seeks[0])")
    }

    func test_should_startTheSongAlone_when_theSwitchIsOff() async throws {
        UserDefaults.standard.set(false, forKey: "spotifyContextStart")
        tap([a, b, c], at: 1)
        try await waitUntil(8, "for B") { self.app.statesSent > 0 && self.app.playing == self.uri(self.b) }
        try await pause(1.5)
        XCTAssertEqual(app.contextPlays, [])
        XCTAssertEqual(app.plays, [])
        XCTAssertNil(engine.failure)
    }

    func test_should_finishFromTheBackground_when_theListenerStaysInSpotify() async throws {
        app.noHandback = true
        app.yoinAway = true
        tap([a, b, c], at: 1)
        try await waitUntil(12, "for the playlist") { self.app.contextURI == self.list }
        XCTAssertEqual(app.contextPlays, ["\(list)@1"])
        // Then Yoin leaves: the connection is closed, Spotify plays on.
        try await waitUntil(4, "for the close") { !self.remote.isConnected }
        XCTAssertEqual(app.playing, uri(b))
        XCTAssertFalse(app.paused)
        XCTAssertEqual(app.wakes, 1)
        XCTAssertEqual(app.enqueues, [])
        XCTAssertNil(engine.failure)
    }

    func test_should_handTheNextSong_when_theListenerStaysInSpotify_andNoPlaylistIsBehindTheQueue() async throws {
        app.noHandback = true
        app.yoinAway = true
        engine.play(queue: [song(a), song(b), song(c)])
        try await waitUntil(12, "for the next song") { !self.app.enqueues.isEmpty }
        try await waitUntil(5, "for the close") { !self.remote.isConnected }
        XCTAssertEqual(app.enqueues, [uri(b)], "one song only: Spotify's queue can't be cleared")
        XCTAssertEqual(app.contextPlays, [])
        XCTAssertEqual(app.plays, [])
    }

    func test_should_waitForTheNextSong_when_yoinWasSuspended_andComesBackMidSong() async throws {
        // iOS suspended Yoin: App Remote only connects when the listener is back, a minute into the song.
        app.positionMs = 60_000
        tap([a, b, c, d], at: 0)
        try await waitUntil(8, "for A") { self.app.statesSent > 0 }
        try await pause(1)
        XCTAssertEqual(app.contextPlays, [], "never cut into the middle of a song")
        XCTAssertEqual(app.plays, [])
        app.report(at: 190_000)
        try await waitUntil(4, "for the next in Spotify's queue") { self.app.enqueues == [self.uri(self.b)] }
        app.endSong()
        try await waitUntil(5, "for the playlist") { self.app.contextPlays == ["\(self.list)@1"] }
        try await pause(0.6)
        app.endSong()
        try await waitUntil(3, "for C") { self.engine.currentTrack?.id == self.c }
        XCTAssertEqual(app.enqueues, [uri(b)])
        XCTAssertEqual(app.userQueue, [])
    }

    // MARK: Queues that aren't the playlist

    func test_should_keepHandingItsNext_overThePlaylist_when_theQueueWasEditedMeanwhile() async throws {
        app.firstStateDelaySec = 0.8
        tap([a, b, c], at: 0)
        engine.playNext(song(x))
        try await waitUntil(8, "for the playlist under the song") { self.app.contextPlays == ["\(self.list)@0"] }
        try await pause(1.8)
        XCTAssertEqual(app.repeats.last, .off, "Yoin runs the queue")
        app.firstStateDelaySec = 0
        app.report(at: 190_000)
        try await waitUntil(4, "for X in Spotify's queue") { self.app.enqueues == [self.uri(self.x)] }
        app.endSong()
        try await waitUntil(3, "for X") { self.engine.currentTrack?.id == self.x }
        // Locked now: after X Spotify goes on through the playlist, which is the queue's next.
        app.endSong()
        try await waitUntil(3, "for B") { self.engine.currentTrack?.id == self.b }
        XCTAssertEqual(app.playing, uri(b))
        XCTAssertEqual(app.contextPlays.count, 1, "not started over at every song")
        XCTAssertEqual(app.userQueue, [])
    }

    func test_should_takeTheQueueBack_when_aSongIsAddedWhileThePlaylistRuns() async throws {
        tap([a, b, c], at: 0)
        try await waitUntil(8, "for the playlist") { self.app.contextURI == self.list }
        try await pause(0.6)
        engine.playNext(song(x))
        XCTAssertEqual(app.repeats.last, .off)
        app.report(at: 190_000)
        try await waitUntil(4, "for X in Spotify's queue") { self.app.enqueues == [self.uri(self.x)] }
        app.endSong()
        try await waitUntil(3, "for X") { self.engine.currentTrack?.id == self.x }
        XCTAssertEqual(app.contextPlays.count, 1)
    }

    func test_should_takeTheQueueBack_when_shuffleIsTurnedOn() async throws {
        tap([a, b, c, d], at: 0)
        try await waitUntil(8, "for the playlist") { self.app.contextURI == self.list }
        try await pause(0.6)
        engine.setShuffle(true)
        XCTAssertEqual(app.shuffles.last, false, "the order is Yoin's, not Spotify's")
        let next = try XCTUnwrap(engine.queue[1].track.id)
        app.report(at: 190_000)
        try await waitUntil(4, "for Yoin's next") { self.app.enqueues == [self.uri(next)] }
    }

    func test_should_startAlone_when_theQueueHasNoPlaylist() async throws {
        engine.play(queue: [song(a), song(b)])
        try await waitUntil(8, "for A") { self.app.statesSent > 0 }
        try await pause(1)
        XCTAssertEqual(app.contextPlays, [])
        XCTAssertEqual(app.plays, [])
    }

    // MARK: What stands against it

    func test_should_leaveTheSongAlone_when_theAccountIsFree() async throws {
        app.canPickSongs = false
        tap([a, b, c], at: 1)
        try await waitUntil(8, "for B") { self.app.statesSent > 0 }
        try await pause(1.5)
        XCTAssertEqual(app.contextPlays, [])
        XCTAssertEqual(app.plays, [])
        XCTAssertEqual(app.playing, uri(b))
        XCTAssertNil(engine.failure)
    }

    func test_should_leaveTheSongAlone_when_spotifyPlaysOnASpeaker() async throws {
        app.firstStateDelaySec = 0.5
        tap([a, b, c], at: 1)
        try await waitUntil(8, "for the wake") { self.app.wakes == 1 }
        WebStub.onSpeaker = true
        try await waitUntil(8, "for B") { self.app.statesSent > 0 }
        try await pause(1.5)
        XCTAssertEqual(app.contextPlays, [])
        XCTAssertEqual(app.plays, [])
    }

    func test_should_notStartOver_when_theAlbumGoesOnByItself() async throws {
        WebStub.upcoming = [b, c]
        engine.setRepeat(.off)
        tap([a, b, c], at: 0, uri: "spotify:album:al1")
        try await waitUntil(8, "for Spotify's queue") { WebStub.commands.contains { $0.hasSuffix("/me/player/queue") } }
        try await pause(0.8)
        XCTAssertEqual(app.contextPlays, [])
        XCTAssertEqual(app.plays, [])
        XCTAssertNil(engine.failure)
    }

    // MARK: Refused or stalled: the song alone, never a silent 0:00

    func test_should_letTheSongPlayOn_when_thePlaylistIsRefused() async throws {
        app.contextPlay = .refused
        tap([a, b, c], at: 1)
        try await waitUntil(8, "for the refusal") { self.app.contextPlays.count == 1 }
        try await pause(1.5)
        XCTAssertEqual(app.plays, [], "the song still plays: nothing is sent over it")
        XCTAssertEqual(app.playing, uri(b))
        XCTAssertTrue(engine.isPlaying)
        XCTAssertNil(engine.failure)
        XCTAssertEqual(app.contextPlays.count, 1)
        // And the old way takes over: the next near the end.
        app.report(at: 190_000)
        try await waitUntil(4, "for the next") { self.app.enqueues == [self.uri(self.c)] }
    }

    func test_should_letTheSongPlayOn_when_spotifyTakesThePlaylistAndIgnoresIt() async throws {
        app.contextPlay = .goesNowhere
        tap([a, b, c], at: 1)
        try await waitUntil(8, "for the try") { self.app.contextPlays.count == 1 }
        try await pause(SpotifyHandoff.settleSec + 0.6)
        XCTAssertEqual(app.plays, [])
        XCTAssertTrue(engine.isPlaying)
        XCTAssertNil(engine.failure)
    }

    func test_should_neverPlayThePlaylistLate_when_readingItTakesTooLong() async throws {
        app.contextReadMs = 4500
        tap([a, b, c], at: 1)
        try await waitUntil(8, "for B") { self.app.statesSent > 0 }
        try await pause(5.5)
        XCTAssertEqual(app.contextPlays, [], "too late: the song has the listener by now")
        XCTAssertEqual(app.plays, [], "nothing was sent, so nothing starts over")
        XCTAssertTrue(engine.isPlaying)
        XCTAssertNil(engine.failure)
    }

    func test_should_playTheSongOnce_when_connected_andReadingThePlaylistTakesTooLong() async throws {
        app.running = true
        app.contextReadMs = 4500
        tap([a, b, c], at: 1)
        try await waitUntil(8, "for B alone") { self.app.plays == [self.uri(self.b)] }
        try await pause(2.5)
        XCTAssertEqual(app.contextPlays, [])
        XCTAssertEqual(app.plays, [uri(b)])
        XCTAssertNil(engine.failure)
    }

    func test_should_playTheSongAloneAgain_when_thePlaylistStopsAtZero_afterAWake() async throws {
        app.contextPlay = .stopsAtZero
        tap([a, b, c], at: 1)
        try await waitUntil(8, "for the try") { self.app.contextPlays.count == 1 }
        app.links.last?.unpauseOnPlay = true
        try await waitUntil(SpotifyHandoff.settleSec + 1.5, "for B alone") { self.app.plays == [self.uri(self.b)] }
        try await pause(0.5)
        XCTAssertEqual(app.contextPlays.count, 1, "not tried again and again")
        XCTAssertTrue(engine.isPlaying)
        XCTAssertNil(engine.failure)
        XCTAssertEqual(app.wakes, 1, "no second trip to Spotify")
    }

    func test_should_playTheTappedSong_when_thePlaylistStartsOnAnother() async throws {
        app.contextPlay = .wrongSong
        tap([a, b, c], at: 0)
        try await waitUntil(8, "for the try") { self.app.contextPlays.count == 1 }
        try await waitUntil(3, "for A alone") { self.app.plays == [self.uri(self.a)] }
        try await pause(0.5)
        XCTAssertEqual(engine.currentTrack?.id, a)
        XCTAssertNil(engine.externalTrack)
        XCTAssertNil(engine.failure)
    }

    func test_should_fallBack_when_aConnectedStartStalls() async throws {
        app.running = true
        app.contextPlay = .stopsAtZero
        tap([a, b, c], at: 1)
        try await waitUntil(8, "for the try") { self.app.contextPlays.count == 1 }
        app.links.last?.unpauseOnPlay = true
        try await waitUntil(SpotifyHandoff.settleSec + 1.5, "for B alone") { self.app.plays == [self.uri(self.b)] }
        try await pause(0.5)
        XCTAssertEqual(app.wakes, 0)
        XCTAssertTrue(engine.isPlaying)
        XCTAssertNil(engine.failure)
    }

    func test_should_startInThePlaylist_when_alreadyConnected() async throws {
        app.running = true
        tap([a, b, c], at: 1)
        try await waitUntil(8, "for the playlist") { self.app.contextPlays == ["\(self.list)@1"] }
        try await pause(0.6)
        XCTAssertEqual(app.wakes, 0)
        XCTAssertEqual(app.plays, [])
        app.endSong()
        try await waitUntil(3, "for C") { self.engine.currentTrack?.id == self.c }
        XCTAssertEqual(app.enqueues, [])
    }

    // MARK: The listener meanwhile

    func test_should_notPlayTheOldPlaylist_overANewerTap() async throws {
        app.contextReadMs = 600
        tap([a, b, c], at: 0)
        try await waitUntil(8, "for A") { self.app.statesSent > 0 }
        try await pause(0.3)
        app.contextReadMs = 5
        tap([d, x], at: 0, uri: "spotify:playlist:pl2")
        try await waitUntil(8, "for the new one") { !self.app.contextPlays.isEmpty }
        try await pause(1)
        XCTAssertEqual(app.contextPlays, ["spotify:playlist:pl2@0"])
        XCTAssertEqual(app.playing, uri(d))
    }

    func test_should_stayPaused_when_pausedDuringTheMove() async throws {
        app.contextReadMs = 600
        tap([a, b, c], at: 0)
        try await waitUntil(8, "for A") { self.app.statesSent > 0 }
        try await pause(0.3)
        engine.pause()
        try await pause(1.2)
        XCTAssertEqual(app.contextPlays, [], "a play would sound")
        XCTAssertTrue(app.paused)
        XCTAssertFalse(engine.isPlaying)
        // Played on: moved then.
        engine.resume()
        try await waitUntil(4, "for the playlist") { self.app.contextPlays == ["\(self.list)@0"] }
        XCTAssertTrue(engine.isPlaying)
    }

    // MARK: Local files and doubles

    func test_should_comeBackToTheQueue_when_thePlaylistPlaysALocalFile() async throws {
        // [A, a local file, B, C]: Yoin's queue leaves the file out, its place still counts.
        app.contexts[list] = [uri(a), "spotify:local:Art:Alb:File:120", uri(b), uri(c)]
        spotify.contextPlan = SpotifyContextPlan(uri: list, trackIds: [a, b, c], indices: [0, 2, 3])
        engine.play(queue: [a, b, c].map(song))
        try await waitUntil(8, "for the playlist") { self.app.contextPlays == ["\(self.list)@0"] }
        try await pause(0.6)
        app.endSong()
        try await waitUntil(3, "for the file") { self.engine.externalTrack != nil }
        app.endSong()
        try await waitUntil(3, "for B") { self.engine.externalTrack == nil && self.engine.currentTrack?.id == self.b }
        XCTAssertEqual(app.plays, [])
    }

    func test_should_startTheTappedCopy_when_aSongIsInThePlaylistTwice() async throws {
        tap([a, b, a, c], at: 2)
        try await waitUntil(8, "for the playlist") { !self.app.contextPlays.isEmpty }
        XCTAssertEqual(app.contextPlays, ["\(list)@2"])
        try await pause(0.6)
        app.endSong()
        try await waitUntil(3, "for C, not B") { self.engine.currentTrack?.id == self.c }
    }

    // MARK: The decisions

    private var plan: SpotifyContextPlan { SpotifyContextPlan(uri: list, trackIds: [a, b, a, c], indices: [0, 2, 3, 5]) }

    func test_should_pickTheItemInThePlaylist() {
        let urls = [a, b, a, c].map(url)
        func move(_ id: String, _ snapshot: OutputQueueSnapshot, queued: Bool = false) -> SpotifyHandoff.Move? {
            SpotifyHandoff.move(plan: plan, item: item(id), snapshot: snapshot, queuedInSpotify: queued)
        }
        XCTAssertEqual(move(a, OutputQueueSnapshot(urls: urls, currentIndex: 2)), .init(uri: list, index: 3, exact: true))
        XCTAssertEqual(move(a, OutputQueueSnapshot(urls: urls, currentIndex: 0)), .init(uri: list, index: 0, exact: true))
        // Edited, shuffled, or a song of Yoin's still in Spotify's queue: under the song only.
        XCTAssertEqual(move(b, OutputQueueSnapshot(urls: [url(b), url(a)], currentIndex: 0)), .init(uri: list, index: 2, exact: false))
        XCTAssertEqual(move(b, OutputQueueSnapshot(urls: urls, shuffle: true, currentIndex: 1)), .init(uri: list, index: 2, exact: false))
        XCTAssertEqual(move(c, OutputQueueSnapshot(urls: urls, currentIndex: 3), queued: true), .init(uri: list, index: 5, exact: false))
        XCTAssertNil(move(x, OutputQueueSnapshot(urls: [url(x)], currentIndex: 0)))
    }

    func test_should_moveOnlyNearASongsStart() {
        let exact = SpotifyHandoff.Move(uri: list, index: 1, exact: true), under = SpotifyHandoff.Move(uri: list, index: 1, exact: false)
        func step(_ m: SpotifyHandoff.Move?, active: Bool = false, under: String? = nil, refused: Bool = false,
                  handed: Bool = false, at: Double = 2) -> SpotifyHandoff.Step {
            SpotifyHandoff.step(m, contextActive: active, under: under, refused: refused, handedNext: handed, positionSec: at)
        }
        XCTAssertEqual(step(exact), .go(exact))
        XCTAssertEqual(step(under), .go(under))
        XCTAssertEqual(step(under, under: list), .none)
        XCTAssertEqual(step(exact, under: list), .go(exact))
        XCTAssertEqual(step(exact, active: true), .none)
        XCTAssertEqual(step(nil), .none)
        for held in [step(exact, refused: true), step(exact, handed: true), step(exact, at: SpotifyHandoff.earlySec + 1)] {
            guard case .hold = held else { return XCTFail("\(held)") }
        }
    }

    func test_should_judgeAContextStart() {
        func land(_ song: Bool, uri: String = "spotify:track:s", paused: Bool = false, in context: String?, after: Double) -> SpotifyHandoff.Landing? {
            SpotifyHandoff.landing(isSong: song, uri: uri, paused: paused, contextURI: context, wanted: list, sinceAnswerSec: after)
        }
        XCTAssertEqual(land(true, in: list, after: 0.1), .landed)
        XCTAssertEqual(land(true, in: "spotify:user:me:playlist:pl1", after: 0.1), .landed)
        XCTAssertNil(land(true, in: "spotify:track:s", after: 2), "still the song alone")
        XCTAssertNil(land(true, in: nil, after: 0.1))
        XCTAssertEqual(land(true, in: nil, after: 1.5), .landed)
        XCTAssertNil(land(true, paused: true, in: list, after: 2))
        XCTAssertNil(land(false, in: list, after: 0.1), "the song before, still")
        XCTAssertEqual(land(false, in: list, after: 1.5), .elsewhere("spotify:track:s"))
        XCTAssertNil(land(false, uri: "", in: nil, after: 2))
    }

    func test_should_seeWhenSpotifyAlreadyGoesOnAsTheQueue() {
        XCTAssertTrue(SpotifyHandoff.alreadyFollows(spotifys: ["b", "c", "d", "e"], upcoming: ["b", "c", "d"]))
        XCTAssertTrue(SpotifyHandoff.alreadyFollows(spotifys: ["b"], upcoming: []))
        XCTAssertFalse(SpotifyHandoff.alreadyFollows(spotifys: ["b", "z"], upcoming: ["b", "c"]))
        XCTAssertFalse(SpotifyHandoff.alreadyFollows(spotifys: [], upcoming: ["b"]))
    }

    func test_should_beOn_unlessLaunchArgumentOrBuildTurnsItOff() {
        XCTAssertTrue(SpotifyAudioOutput.contextStart(launch: nil, build: nil))
        XCTAssertTrue(SpotifyAudioOutput.contextStart(launch: nil, build: ""))
        XCTAssertFalse(SpotifyAudioOutput.contextStart(launch: nil, build: "NO"))
        XCTAssertTrue(SpotifyAudioOutput.contextStart(launch: nil, build: "YES"))
        XCTAssertTrue(SpotifyAudioOutput.contextStart(launch: "YES", build: "NO"))
        XCTAssertFalse(SpotifyAudioOutput.contextStart(launch: "NO", build: "YES"))
    }
}
