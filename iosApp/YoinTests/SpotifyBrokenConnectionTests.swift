import XCTest
@preconcurrency import SpotifyiOS
@testable import Yoin

/// 51's 11-08 log: the App Remote connection made right after a wake's handback failed its subscription
/// and every play with "The request failed" while it read as connected, so every album after it failed
/// on it ("Open Spotify on this iPhone, then tap Play") though Spotify played. Against a fake Spotify app
/// whose woken first connection carries nothing and whose next one works, and a fake Web API.
@MainActor
final class SpotifyBrokenConnectionTests: XCTestCase {
    private var app: FakeSpotifyApp!
    private var remote: SpotifyRemote!
    private var spotify: SpotifyAudioOutput!
    private var engine: PlayerEngine!
    private var source: SpotifySource!

    private let a = "4unM7lTfMfbiFMc6Hgnar6", b = "2JXQjdWdKhpdYYs48QEc2j", c = "3rH0pSMX1qwb5CaiefcTi4"

    override func setUp() {
        WebStub.reset()
        let app = FakeSpotifyApp()
        self.app = app
        remote = SpotifyRemote(makeLink: { _, _ in FakeLink(app: app) },
                               clientId: { "cid" }, enabled: { true })
        app.remote = remote
        remote.bind(account: "p1")
        remote.token = { "tok" }
        // The fake Spotify app is installed (the simulator has none: canOpenURL would say so), and the
        // stub's me/player names an iPhone: this device is one, whatever simulator runs the tests.
        spotify = SpotifyAudioOutput(remote: remote, issues: SpotifyIssues(), spotifyInstalled: { true }, device: .phone)
        engine = PlayerEngine(output: spotify)
        let cfg = URLSessionConfiguration.ephemeral
        cfg.protocolClasses = [WebStub.self]
        source = SpotifySource(api: SpotifyWebAPI(token: { "tok" }, session: URLSession(configuration: cfg), sleep: { _ in }))
        spotify.control = source
    }

    override func tearDown() {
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

    private func song(_ id: String) -> PlayableTrack {
        PlayableTrack(id: id, provider: SpotifyMapping.provider, title: id, artist: "A", album: "Al", albumId: nil,
                      durationSec: 200, streamURL: SpotifyAudioOutput.streamURL(trackId: id), coverURL: nil)
    }

    private func waitUntil(_ seconds: Double = 8, _ what: String = "", _ done: () -> Bool) async throws {
        let end = Date().addingTimeInterval(seconds)
        while !done() {
            guard Date() < end else { return XCTFail("timed out \(what)") }
            try await Task.sleep(for: .milliseconds(20))
        }
    }

    private func uri(_ id: String) -> String { "spotify:track:\(id)" }

    func test_should_replaceTheWokenConnection_and_playTheNextAlbums_when_itCarriesNothing() async throws {
        app.wakeBreaksConnection = true
        engine.play(queue: [song(a)])
        // Woken on A: the woken app plays it; the handback's connection fails its subscription and is
        // replaced (no second wake), and the replacement's state has A.
        try await waitUntil(8, "for A") { self.app.connectionsMade >= 3 && self.spotify.currentTimeSec >= 0 && self.engine.failure == nil && self.app.statesSent > 0 }
        try await Task.sleep(for: .milliseconds(300))
        XCTAssertEqual(app.wakes, 1)
        XCTAssertNil(engine.failure)
        XCTAssertEqual(app.plays, [], "the woken app plays A by itself: nothing is sent over it")

        engine.play(queue: [song(b)])
        try await waitUntil(5, "for B") { self.app.plays.last == self.uri(self.b) }
        engine.play(queue: [song(c)])
        try await waitUntil(5, "for C") { self.app.plays.last == self.uri(self.c) }
        try await Task.sleep(for: .milliseconds(300))
        XCTAssertNil(engine.failure)
        XCTAssertEqual(app.wakes, 1, "a broken connection is replaced, Spotify isn't woken again")
        XCTAssertEqual(app.playing, uri(c))
    }

    func test_should_reconnectAndPlay_when_aPlayFailsOnAConnectionThatReadsAsConnected() async throws {
        // The woken connection says nothing of its subscription (no failure to act on), and its plays fail.
        app.wakeBreaksConnection = true
        app.badSubscribeSilent = true
        engine.play(queue: [song(a)])
        // No App Remote state ever comes: after the wait, me/player shows A playing here.
        try await waitUntil(8, "for A on me/player") { WebStub.reads >= 2 && self.app.wakes == 1 }
        try await Task.sleep(for: .seconds(SpotifyAudioOutput.wakeSettleSec + 0.6))
        XCTAssertNil(engine.failure)
        XCTAssertEqual(app.plays, [], "me/player showed A: no play over it")

        engine.play(queue: [song(b)])
        try await waitUntil(8, "for B") { self.app.plays.last == self.uri(self.b) }
        engine.play(queue: [song(c)])
        try await waitUntil(5, "for C") { self.app.plays.last == self.uri(self.c) }
        try await Task.sleep(for: .milliseconds(300))
        XCTAssertNil(engine.failure)
        XCTAssertEqual(app.wakes, 1)
    }

    func test_should_takeTheWokenStart_when_theFirstStateComesLate() async throws {
        app.firstStateDelaySec = 1.2
        engine.play(queue: [song(a)])
        try await waitUntil(6, "for the late state") { self.app.statesSent > 0 }
        try await Task.sleep(for: .milliseconds(SpotifyAudioOutput.wakeSettleSec * 1000 + 500))
        XCTAssertNil(engine.failure)
        XCTAssertEqual(app.plays, [], "the song was already playing: no play sent")
        XCTAssertEqual(app.wakes, 1)
    }

    func test_should_countARelinkedCopy_asTheSong_when_meplayerNamesItInLinkedFrom() async throws {
        app.appRemoteSilent = true
        app.relinkTo = "spotify:track:0relinkedCopy0000000000"
        engine.play(queue: [song(a)])
        try await waitUntil(8, "for the web check") { WebStub.reads >= 2 }
        try await Task.sleep(for: .milliseconds(SpotifyAudioOutput.wakeSettleSec * 1000 + 800))
        XCTAssertNil(engine.failure)
        XCTAssertEqual(app.plays, [], "Spotify plays A's copy: nothing is sent")
        XCTAssertTrue(SpotifyAudioOutput.landedHere(
            .init(deviceId: "x", deviceName: "iPhone", deviceType: "Smartphone", isPlaying: true,
                  trackURI: "spotify:track:copy", linkedFromURI: uri(a)), wanted: uri(a), this: .phone))
    }

    func test_should_readMeplayer_beforeSayingTheStartFailed() async throws {
        // Nothing ever works and Spotify plays nothing: the failure comes, but only after me/player said so.
        app.allConnectionsBad = true
        app.webEmpty = true
        engine.play(queue: [song(a)])
        try await waitUntil(25, "for the failure") { self.engine.failure != nil }
        XCTAssertGreaterThanOrEqual(WebStub.readsAfterLastPlay(app.lastPlayAt), 1)
        XCTAssertLessThanOrEqual(app.wakes, 2, "never a loop of trips to Spotify")
    }

    /// A tester's 0.6.0 build (2026-11-15): a tapped lyric line didn't seek until Spotify was opened and
    /// left. A seek no state answers gets a fresh connection and goes again on it.
    func test_should_reconnectAndSeekAgain_when_noStateAnswersASeek() async throws {
        engine.play(queue: [song(a)])
        try await waitUntil(8, "for A") { self.app.statesSent > 0 && self.engine.failure == nil }
        try await Task.sleep(for: .milliseconds(300))
        let made = app.connectionsMade
        app.seekSilent = true
        engine.seek(to: 42)
        try await waitUntil(SpotifyAudioOutput.seekEchoSec + 4, "for the seek again") { self.app.seeks.count >= 2 }
        XCTAssertEqual(app.seeks.count, 2)
        XCTAssertEqual(app.seeks.first, 42_000)
        // Sent again where the song is by now (it played on meanwhile), not back at 42 s.
        XCTAssertTrue((42_000...49_000).contains(app.seeks[1]), "second seek at \(app.seeks[1])")
        XCTAssertGreaterThan(app.connectionsMade, made, "a fresh connection carries the second seek")
        XCTAssertEqual(app.wakes, 1, "Spotify isn't woken for it")
    }

    func test_should_keepTheConnection_when_aStateAnswersTheSeek() async throws {
        engine.play(queue: [song(a)])
        try await waitUntil(8, "for A") { self.app.statesSent > 0 && self.engine.failure == nil }
        try await Task.sleep(for: .milliseconds(300))
        let made = app.connectionsMade
        engine.seek(to: 42)
        try await Task.sleep(for: .seconds(SpotifyAudioOutput.seekEchoSec + 0.8))
        XCTAssertEqual(app.seeks, [42_000])
        XCTAssertEqual(app.connectionsMade, made)
    }

    func test_should_readTheConnectionAsSilent_only_whenMeplayerDisagreesAfterAQuietSpell() {
        let a = uri(self.a), b = uri(self.b)
        // Spotify moved on to B and App Remote said nothing for 12 s: silent.
        XCTAssertTrue(SpotifyAudioOutput.remoteWentSilent(webURI: b, webPlaying: true, shownURI: a, playing: true, sinceRemoteSec: 12))
        // Spotify stopped at the song's end while Yoin's clock runs on: silent.
        XCTAssertTrue(SpotifyAudioOutput.remoteWentSilent(webURI: a, webPlaying: false, shownURI: a, playing: true, sinceRemoteSec: 30))
        // A state just came (me/player trails it): not yet.
        XCTAssertFalse(SpotifyAudioOutput.remoteWentSilent(webURI: b, webPlaying: true, shownURI: a, playing: true, sinceRemoteSec: 1))
        // They agree: a song plays on with no state, as it does between changes.
        XCTAssertFalse(SpotifyAudioOutput.remoteWentSilent(webURI: a, webPlaying: true, shownURI: a, playing: true, sinceRemoteSec: 120))
        XCTAssertFalse(SpotifyAudioOutput.remoteWentSilent(webURI: nil, webPlaying: false, shownURI: a, playing: true, sinceRemoteSec: 120))
        XCTAssertTrue(SpotifyAudioOutput.overran(timeSec: 203, durationSec: 200))
        XCTAssertFalse(SpotifyAudioOutput.overran(timeSec: 201, durationSec: 200))
        XCTAssertFalse(SpotifyAudioOutput.overran(timeSec: 500, durationSec: 0))
    }

    func test_should_markTheConnectionBroken_only_onRequestFailedOrTerminated() {
        let failed = NSError(domain: SPTAppRemoteErrorDomain, code: SPTAppRemoteErrorCode.requestFailedError.rawValue)
        let terminated = NSError(domain: SPTAppRemoteErrorDomain, code: SPTAppRemoteErrorCode.connectionTerminatedError.rawValue)
        let later = NSError(domain: SPTAppRemoteErrorDomain, code: -3000)
        XCTAssertTrue(SpotifyRemote.breaksConnection(failed))
        XCTAssertTrue(SpotifyRemote.breaksConnection(terminated))
        XCTAssertFalse(SpotifyRemote.breaksConnection(later))
        XCTAssertFalse(SpotifyRemote.breaksConnection(NSError(domain: NSURLErrorDomain, code: -2001)))
    }
}

/// The Spotify app as App Remote and me/player see it.
@MainActor
final class FakeSpotifyApp {
    weak var remote: SpotifyRemote?
    var running = false
    var playing: String? { didSet { publish() } }
    /// The connection the handback opens carries nothing (51's 11-08 log); the next one works.
    var wakeBreaksConnection = false
    /// That connection's subscription never answers (so only a failed play shows it's broken).
    var badSubscribeSilent = false
    var allConnectionsBad = false
    /// App Remote reports no song at all (only me/player knows).
    var appRemoteSilent = false
    /// The first state after a wake comes this late (its read before then shows no song).
    var firstStateDelaySec: Double = 0
    /// me/player shows this copy of the song, naming the song in linked_from.
    var relinkTo: String? { didSet { publish() } }
    var webEmpty = false { didSet { publish() } }
    var nextConnectionBad = false
    /// Seeks App Remote was sent, and whether the connection answers them with no state (it took them nowhere).
    var seeks: [Int] = []
    var seekSilent = false
    var plays: [String] = []
    var lastPlayAt = Date.distantPast
    var wakes = 0
    var connectionsMade = 0
    var statesSent = 0
    /// The links App Remote has opened (Spotify can drop them from its side).
    var links: [FakeLink] = []
    /// Spotify paused here (App Remote and me/player both say so).
    var paused = false { didSet { publish() } }
    /// Connects fail while set (the app is up but App Remote can't reach it).
    var refuseConnects = false
    /// Commands App Remote was sent, by name, in order.
    var commands: [String] = []
    /// Pause, resume and skip go nowhere (no state, nothing changes) while set.
    var commandsSilent = false
    /// Where the song is, as App Remote reports it (a seek that lands moves it).
    var positionMs = 1000
    /// Spotify's own (user) queue: App Remote's enqueue adds to it, a play(uri) leaves it as it is (device
    /// 11-16), Next plays its head, and a song's end goes on to its head.
    var userQueue: [String] = []
    /// Every song App Remote was asked to queue, in order.
    var enqueues: [String] = []
    /// Next fails while set.
    var refuseSkips = false
    /// Albums and playlists the app knows (uri to its items), and the one it plays through, from which item.
    var contexts: [String: [String]] = [:]
    var contextURI: String?
    var contextIndex = 0
    /// Every album or playlist App Remote was asked to play from an item, as "uri@index".
    var contextPlays: [String] = []
    enum ContextPlay { case works, refused, goesNowhere, stopsAtZero, wrongSong }
    var contextPlay = ContextPlay.works
    /// Reading the album or playlist takes this long before the play goes out.
    var contextReadMs = 5
    /// The listener stays in Spotify: no handback to Yoin.
    var noHandback = false
    /// Yoin is in the background.
    var yoinAway = false
    var canPickSongs: Bool? = true
    var shuffles: [Bool] = []
    var repeats: [SPTAppRemotePlaybackOptionsRepeatMode] = []
    private var stateReadyAt = Date.distantPast

    var stateReady: Bool { Date() >= stateReadyAt }

    func woke(on uri: String) {
        running = true
        contextURI = uri
        playing = uri
        stateReadyAt = Date().addingTimeInterval(firstStateDelaySec)
        nextConnectionBad = wakeBreaksConnection
    }

    func publish() {
        WebStub.set(webEmpty || !running ? nil : playing, relinkedTo: relinkTo, paused: paused)
    }

    /// The song plays out: Spotify goes on to its queue's head from the start, or stops at the end.
    func endSong() {
        if userQueue.isEmpty, let items = contextURI.flatMap({ contexts[$0] }), contextIndex + 1 < items.count {
            contextIndex += 1
            positionMs = 0
            playing = items[contextIndex]
        } else if userQueue.isEmpty {
            positionMs = 200_000
            paused = true
        } else {
            positionMs = 0
            playing = userQueue.removeFirst()
        }
        links.last?.pushNow()
    }

    /// App Remote reports the song at [ms] (a state it pushes as it plays).
    func report(at ms: Int) {
        positionMs = ms
        links.last?.pushNow()
    }

    /// Spotify is swiped away (or crashes): it stops, me/player has nothing, and App Remote drops.
    func quit() {
        running = false
        playing = nil
        links.forEach { $0.droppedBySpotify() }
    }
}

@MainActor
final class FakeLink: AppRemoteLink {
    private let app: FakeSpotifyApp
    private(set) var isConnected = false
    private var bad = false
    /// A play sounds though Spotify sat paused.
    var unpauseOnPlay = false
    var accessToken: String?
    var onEstablished: (() -> Void)?
    var onConnectFailed: ((String) -> Void)?
    var onDisconnected: ((String) -> Void)?
    var onPlayerState: ((RemotePlayerState) -> Void)?

    init(app: FakeSpotifyApp) {
        self.app = app
        app.links.append(self)
    }

    /// Spotify ends the connection from its side.
    func droppedBySpotify() {
        guard isConnected else { return }
        isConnected = false
        later(5) { [self] in onDisconnected?("Connection terminated.") }
    }

    /// A state now (what App Remote pushes on a change).
    func pushNow() { push() }

    nonisolated static let requestFailed = NSError(domain: SPTAppRemoteErrorDomain,
                                                   code: SPTAppRemoteErrorCode.requestFailedError.rawValue,
                                                   userInfo: [NSLocalizedDescriptionKey: "The request failed."])

    private func later(_ ms: Int, _ work: @escaping @MainActor () -> Void) {
        Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(ms))
            work()
        }
    }

    func connect() {
        app.connectionsMade += 1
        let bad = app.allConnectionsBad || app.nextConnectionBad
        app.nextConnectionBad = false
        later(10) { [self] in
            guard app.running, !app.refuseConnects else { return onConnectFailed?("Connection attempt failed.") ?? () }
            self.bad = bad
            isConnected = true
            onEstablished?()
        }
    }

    func disconnect() {
        guard isConnected else { return }
        isConnected = false
        later(5) { [self] in onDisconnected?("Connection terminated.") }
    }

    func authorizeAndPlay(_ uri: String, opened: @escaping @MainActor (Bool) -> Void) {
        app.wakes += 1
        opened(true)
        later(50) { [app] in
            app.woke(on: uri)
            guard !app.noHandback else { return }
            _ = app.remote?.handle(URL(string: SpotifyConfig.appRemoteRedirectURI + "#access_token=t")!)
        }
    }

    func handback(_ url: URL) -> (token: String?, error: String?) { ("t", nil) }

    private var state: RemotePlayerState {
        RemotePlayerState(uri: app.appRemoteSilent || !app.stateReady ? "" : (app.playing ?? ""), isPaused: app.paused,
                          positionMs: app.positionMs, durationMs: 200_000, contextURI: app.contextURI)
    }

    private func push() {
        guard isConnected, !bad, !app.appRemoteSilent else { return }
        let wait = max(0, Int(app.firstStateDelaySec * 1000) + 20)
        later(app.stateReady ? 20 : wait) { [self] in
            guard isConnected, !bad else { return }
            app.statesSent += 1
            onPlayerState?(state)
        }
    }

    func subscribe(_ done: @escaping (Error?) -> Void) {
        if bad, app.badSubscribeSilent { return }
        later(5) { [self] in
            if bad { return done(Self.requestFailed) }
            done(nil)
            push()
        }
    }

    func getPlayerState(_ done: @escaping (RemotePlayerState?, Error?) -> Void) {
        later(5) { [self] in bad || !isConnected ? done(nil, Self.requestFailed) : done(state, nil) }
    }

    private func answer(_ done: @escaping (Error?) -> Void, _ ok: @escaping () -> Void = {}) {
        let fail = bad || !isConnected
        later(1) {
            if fail { return done(Self.requestFailed) }
            ok()
            done(nil)
        }
    }

    func play(_ uri: String, _ done: @escaping (Error?) -> Void) {
        app.lastPlayAt = Date()
        answer(done) { [self] in
            app.plays.append(uri)
            app.positionMs = 1000
            app.contextURI = uri
            if unpauseOnPlay { app.paused = false }
            app.playing = uri
            push()
        }
    }

    func playContext(_ uri: String, index: Int, while still: @escaping @MainActor () -> Bool,
                     _ done: @escaping (Error?) -> Void) {
        let fail = bad || !isConnected
        later(app.contextReadMs) { [self] in
            if fail { return done(Self.requestFailed) }
            guard still() else { return done(SpotifyRemote.noLongerWanted) }
            app.contextPlays.append("\(uri)@\(index)")
            guard app.contextPlay != .refused, let items = app.contexts[uri], items.indices.contains(index) else {
                return done(NSError(domain: SPTAppRemoteErrorDomain, code: -3000))
            }
            done(nil)
            guard app.contextPlay != .goesNowhere else { return }
            app.contextURI = uri
            app.contextIndex = app.contextPlay == .wrongSong ? (index + 1) % items.count : index
            app.positionMs = 0
            app.paused = app.contextPlay == .stopsAtZero
            app.playing = items[app.contextIndex]
            push()
        }
    }
    func fetchCanPlayOnDemand(_ done: @escaping @MainActor (Bool?) -> Void) { later(1) { [app] in done(app.canPickSongs) } }
    func resume(_ done: @escaping (Error?) -> Void) {
        app.commands.append("resume")
        answer(done) { [self] in
            guard !app.commandsSilent else { return }
            app.paused = false
            push()
        }
    }
    func pause(_ done: @escaping (Error?) -> Void) {
        app.commands.append("pause")
        answer(done) { [self] in
            guard !app.commandsSilent else { return }
            app.paused = true
            push()
        }
    }
    func seek(toMs ms: Int, _ done: @escaping (Error?) -> Void) {
        app.seeks.append(ms)
        answer(done) { [self] in
            guard !app.seekSilent else { return }
            app.positionMs = ms
            push()
        }
    }
    func skip(forward: Bool, _ done: @escaping (Error?) -> Void) {
        app.commands.append(forward ? "next" : "previous")
        // Spotify's "try again later" (it says nothing of the connection).
        if app.refuseSkips { return later(1) { done(NSError(domain: SPTAppRemoteErrorDomain, code: -3000)) } }
        answer(done) { [self] in
            guard !app.commandsSilent else { return }
            if forward, !app.userQueue.isEmpty {
                app.positionMs = 0
                app.playing = app.userQueue.removeFirst()
            }
            push()
        }
    }
    func enqueue(_ uri: String, _ done: @escaping (Error?) -> Void) {
        answer(done) { [self] in
            app.enqueues.append(uri)
            app.userQueue.append(uri)
        }
    }
    func setShuffle(_ on: Bool) { app.shuffles.append(on) }
    func setRepeat(_ mode: SPTAppRemotePlaybackOptionsRepeatMode) { app.repeats.append(mode) }
}

/// me/player from the fake app's state: this iPhone playing it, or 204.
final class WebStub: URLProtocol {
    private static let lock = NSLock()
    nonisolated(unsafe) private static var playing: String?
    nonisolated(unsafe) private static var relinked: String?
    nonisolated(unsafe) private static var paused = false
    nonisolated(unsafe) private static var requests: [String] = []
    nonisolated(unsafe) private static var queries: [String] = []
    /// me/player names a speaker ("Kitchen", id k1) instead of this iPhone.
    nonisolated(unsafe) static var onSpeaker = false
    nonisolated(unsafe) private static var readTimes: [Date] = []
    /// What me/player/queue says comes next (nil: no answer, as before).
    nonisolated(unsafe) static var upcoming: [String]?

    static func reset() {
        lock.withLock { playing = nil; relinked = nil; paused = false; readTimes = []; requests = []; queries = []; onSpeaker = false; upcoming = nil }
    }
    /// The query of every request but the me/player reads, in order.
    static var commandQueries: [String] { lock.withLock { queries } }
    static func set(_ uri: String?, relinkedTo: String?, paused: Bool = false) {
        lock.withLock { playing = uri; relinked = relinkedTo; self.paused = paused }
    }
    /// Every request but the me/player reads, as "METHOD path".
    static var commands: [String] { lock.withLock { requests } }
    static var reads: Int { lock.withLock { readTimes.count } }
    static func readsAfterLastPlay(_ at: Date) -> Int { lock.withLock { readTimes.filter { $0 > at }.count } }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        let url = request.url!
        var status = 204, body = ""
        if !(request.httpMethod == "GET" && url.path.hasSuffix("/me/player")) {
            Self.lock.withLock {
                Self.requests.append("\(request.httpMethod ?? "GET") \(url.path)")
                Self.queries.append(url.query ?? "")
            }
        }
        if request.httpMethod == "GET", url.path.hasSuffix("/me/player") {
            let (uri, copy, paused) = Self.lock.withLock {
                Self.readTimes.append(Date())
                return (Self.playing, Self.relinked, Self.paused)
            }
            if let uri {
                let item = copy.map { #"{"uri":"\#($0)","linked_from":{"uri":"\#(uri)"},"duration_ms":200000,"name":"S"}"# }
                    ?? #"{"uri":"\#(uri)","duration_ms":200000,"name":"S"}"#
                status = 200
                let device = Self.onSpeaker ? #"{"id":"k1","name":"Kitchen","type":"Speaker"}"#
                    : #"{"id":"ip","name":"iPhone","type":"Smartphone"}"#
                body = #"{"device":\#(device),"is_playing":\#(!paused),"progress_ms":2729,"shuffle_state":false,"repeat_state":"off","item":\#(item)}"#
            }
        }
        if url.path.hasSuffix("/me/player/queue"), let next = Self.upcoming {
            status = 200
            body = #"{"queue":[\#(next.map { #"{"id":"\#($0)","name":"S","type":"track"}"# }.joined(separator: ","))]}"#
        }
        let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: "HTTP/1.1",
                                       headerFields: ["Content-Type": "application/json"])!
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}
