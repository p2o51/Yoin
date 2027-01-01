import AVFoundation
import os
import XCTest
import YoinShared
@testable import Yoin

/// Sing for Plex songs: read as the player has them, separated on this device, and handed over in the song's own time.
@MainActor
final class PlexSingTests: XCTestCase {
    private var bench: PlexBench!
    private var streams: PlexSongStreams!
    private var output: AVAudioOutput!
    private var engine: PlayerEngine!
    private var quality = StreamQuality.original
    private var directory: URL!
    private var waits: [Duration] = []
    private var fake: PlexFake { bench.fake }

    private let start = "/music/:/transcode/universal/start.mp3"
    private let decision = "/music/:/transcode/universal/decision"

    override func setUp() async throws {
        bench = PlexBench()
        let credentials = bench.fake.credentials()
        bench.sessions.credentialsOf = { $0 == "plex-a" ? credentials : nil }
        directory = FileManager.default.temporaryDirectory.appending(path: "plex-sing-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        streams = PlexSongStreams(sessions: bench.sessions, cache: AudioCache(directory: directory.appending(path: "cache")))
        quality = .original
        streams.quality = { [unowned self] in quality }
        streams.unmetered = { true }
        output = AVAudioOutput()
        output.plexStreams = streams
        engine = PlayerEngine(output: output)
        engine.setRepeat(.off)
        waits = []
    }

    override func tearDown() async throws {
        engine.stop()
        bench.fake.stop()
        try? FileManager.default.removeItem(at: directory)
    }

    // MARK: Helpers

    private func song(_ key: String) -> PlayableTrack {
        let s = fake.library.song(key)
        let url = PlexUrls.song(profileId: "plex-a", serverId: PlexFake.serverId, ratingKey: key, sourceKbps: 705,
                                sizeBytes: s.map { Int64(PlexFakeSound.wavSize(ms: $0.durationMs)) },
                                durationMs: s.map { Int64($0.durationMs) }, codec: s?.codec)!
        return PlayableTrack(id: PlexFake.rawId(key), provider: "plex", title: s?.title ?? key, artist: "", album: "",
                             durationSec: Double(s?.durationMs ?? 0) / 1000, streamURL: url)
    }

    private func reader(_ key: String) -> PlexSingReader {
        let url = song(key).streamURL
        let reader = PlexSingReader(streams: streams) { [unowned self] in output.plexSong(url) }
        reader.pause = { [unowned self] in waits.append($0) }
        return reader
    }

    private func wait(_ what: String, _ sec: Double = 12, _ done: () -> Bool, file: StaticString = #filePath, line: UInt = #line) async {
        let deadline = ContinuousClock.now + .seconds(sec)
        while ContinuousClock.now < deadline {
            if done() { return }
            try? await Task.sleep(for: .milliseconds(20))
        }
        XCTFail("no \(what): at \(engine.progress.positionSec), \(engine.failure?.message ?? "-")", file: file, line: line)
    }

    private func play(_ keys: String..., until sec: Double = 0.3, file: StaticString = #filePath, line: UInt = #line) async {
        engine.play(queue: keys.map(song))
        await wait("sound", 12, { engine.progress.positionSec >= sec && !engine.isBuffering }, file: file, line: line)
    }

    private func read(_ key: String, file: StaticString = #filePath, line: UInt = #line) async throws -> SingSound {
        let reader = reader(key)
        let delivery = await reader.awaitDelivery()
        let sound = try await reader.read(try XCTUnwrap(delivery, file: file, line: line))
        addTeardownBlock { try? FileManager.default.removeItem(at: sound.url) }
        return sound
    }

    /// Four channels of a quiet tone.
    private func quad(_ sec: Double) async throws -> SingQuadSource {
        let tone = (0..<Int(sec * 44_100)).map { Float(0.01 * sin(Double($0) * 0.03)) }
        let url = directory.appending(path: "quad-\(UUID().uuidString).m4a")
        try await SingQuadM4AWriter.write(instL: tone, instR: tone, vocL: tone, vocR: tone, sampleRate: 44_100, to: url)
        return .localFile(url)
    }

    private func enterSing(_ source: SingQuadSource, meanwhile: () async -> Void = {}, file: StaticString = #filePath, line: UInt = #line) async {
        var ready = false, failed = false
        output.enterSingMode(source: source, onHandoverReady: { ready = true }, onFailure: { failed = true })
        await meanwhile()
        await wait("handover", 12, { ready || failed }, file: file, line: line)
        XCTAssertFalse(failed, file: file, line: line)
    }

    private func offsets() -> [Double] { fake.asked(start).map { $0.query["offset"].flatMap(Double.init) ?? 0 } }

    // MARK: Reading

    func test_should_readTheVeryFile_when_thePlayerHasIt() async throws {
        await play("301")
        let sound = try await read("301")
        XCTAssertEqual(try Data(contentsOf: sound.url), PlexFakeSound.wav(ms: 6000, seed: 301))
        XCTAssertEqual(sound.url.pathExtension, "wav")
        XCTAssertNil(sound.durationSec, "a file says itself how long it is")
        XCTAssertTrue(fake.asked(start).isEmpty)
        for seen in fake.seen where seen.path.hasPrefix("/library/parts/") {
            XCTAssertEqual(seen.token, "server-token-1")
            XCTAssertNil(seen.query["X-Plex-Token"])
        }
        XCTAssertNil(engine.failure)
    }

    func test_should_askNoServer_when_theFileIsOnTheDevice() async throws {
        await play("301")
        await wait("the whole file") { self.streams.isStored(PlexUrls.song(of: self.song("301").streamURL)!) }
        fake.forget()
        let sound = try await read("301")
        XCTAssertEqual(try Data(contentsOf: sound.url), PlexFakeSound.wav(ms: 6000, seed: 301))
        XCTAssertTrue(fake.seen.isEmpty, "\(fake.seen)")
    }

    func test_should_readAnMp3OfItsOwnFromTheStart_when_thePlayerIsInTheMiddleOfOne() async throws {
        quality = .kbps128
        await play("303")
        engine.seek(to: 3)
        await wait("sound at 3") { self.engine.progress.positionSec > 3.2 }
        // What the player would choose now is no matter: it plays on at the rate it has.
        quality = .kbps320
        fake.forget()
        let sound = try await read("303")
        XCTAssertEqual(offsets(), [0])
        XCTAssertEqual(fake.asked(start).last?.query["musicBitrate"], "128")
        XCTAssertEqual(try XCTUnwrap(sound.durationSec), 6, accuracy: 0.03)
        XCTAssertLessThanOrEqual(try XCTUnwrap(sound.durationSec), 6)
        XCTAssertEqual(sound.url.pathExtension, "mp3")
        var frames = PlexMp3Frames()
        _ = frames.take(try Data(contentsOf: sound.url))
        XCTAssertGreaterThan(frames.seconds, 5.9)
        XCTAssertNil(engine.failure)
        XCTAssertGreaterThan(engine.progress.positionSec, 3.2)
    }

    func test_should_tellTheMp3sSeparationFromTheFiles_when_bothAreKept() async throws {
        let song = PlexUrls.song(of: song("301").streamURL)!
        let pin = PlexSongStreams.Pin(quality: .kbps128)
        let file = PlexSingReader.Delivery(song: song, pin: pin, transcoded: false)
        XCTAssertEqual(file.stemId, song.fileCacheKey)
        XCTAssertEqual(file, PlexSingReader.Delivery(song: song, pin: .init(quality: .original), transcoded: false))
        XCTAssertNotEqual(file, PlexSingReader.Delivery(song: song, pin: pin, transcoded: true))
        XCTAssertNotEqual(PlexSingReader.Delivery(song: song, pin: .init(quality: .kbps320), transcoded: true),
                          PlexSingReader.Delivery(song: song, pin: pin, transcoded: true))
    }

    func test_should_beginTheMp3Anew_when_itBreaksOff() async throws {
        await play("303")
        await wait("all of the player's mp3") { !self.fake.asked(self.start).isEmpty }
        try await Task.sleep(for: .milliseconds(500))
        fake.forget()
        fake.edit { $0.cuts = [20_000] }
        let sound = try await read("303")
        XCTAssertEqual(offsets(), [0, 0], "two conversions don't fit together")
        XCTAssertEqual(waits, [.seconds(3)])
        var frames = PlexMp3Frames()
        _ = frames.take(try Data(contentsOf: sound.url))
        XCTAssertGreaterThan(frames.seconds, 5.9)
    }

    func test_should_takeWhatThereIs_when_theMp3EndsEarlyTwice() async throws {
        await play("303")
        fake.edit { $0.instead = { seen in
            guard seen.path.hasSuffix("start.mp3") else { return nil }
            return PlexFake.Reply(headers: ["Content-Type": "audio/mpeg"], body: PlexFakeSound.mp3(seconds: 2), chunked: true)
        } }
        let sound = try await read("303")
        XCTAssertEqual(waits.count, 1)
        XCTAssertEqual(try XCTUnwrap(sound.durationSec), 2, accuracy: 0.03)
    }

    func test_should_readOnByItself_when_theServerIsBack() async throws {
        await play("303")
        try await Task.sleep(for: .milliseconds(300))
        let url = song("303").streamURL
        fake.edit { $0.instead = { $0.path.contains("transcode") ? .status(503) : nil } }
        let reader = PlexSingReader(streams: streams) { [unowned self] in output.plexSong(url) }
        reader.pause = { [unowned self] in
            waits.append($0)
            if waits.count == 2 { fake.edit { $0.instead = nil } }
        }
        let sound = try await reader.read(try XCTUnwrap(reader.delivery))
        try? FileManager.default.removeItem(at: sound.url)
        XCTAssertEqual(waits, [.seconds(3), .seconds(6)])
        XCTAssertNil(engine.failure)
    }

    func test_should_waitLongerEachTime_when_readingAgain() {
        XCTAssertEqual((0..<6).map(PlexSingReader.retryWait), [3, 6, 12, 24, 30, 30].map { .seconds($0) })
        XCTAssertTrue(PlexSingReader.isInterruption(PlexError(kind: .unreachable)))
        XCTAssertFalse(PlexSingReader.isInterruption(PlexError(kind: .notFound)))
        XCTAssertFalse(PlexSingReader.isInterruption(PlexError(kind: .playbackRefused)))
    }

    func test_should_giveUpAtOnce_when_theServerSendsItAnotherWayNow() async throws {
        await play("302")
        let reader = reader("302")
        let delivery = try XCTUnwrap(reader.delivery)
        XCTAssertFalse(delivery.transcoded)
        fake.edit { $0.convertsOnly = true }
        await streams.cache.clear()
        do {
            _ = try await reader.read(delivery)
            XCTFail("a file that is an mp3 now")
        } catch {
            XCTAssertEqual((error as? PlexError)?.kind, .playbackRefused)
        }
        XCTAssertTrue(waits.isEmpty)
    }

    func test_should_deleteItsFile_when_cancelled() async throws {
        await play("303")
        fake.edit { $0.streamRate = 4000 }
        let reader = reader("303"), delivery = try XCTUnwrap(reader.delivery)
        func spools() -> [String] {
            ((try? FileManager.default.contentsOfDirectory(atPath: FileManager.default.temporaryDirectory.path)) ?? [])
                .filter { $0.hasPrefix("sing-plex-") }
        }
        let before = spools().count
        let task = Task { try await reader.read(delivery) }
        await wait("a file") { spools().count == before + 1 }
        task.cancel()
        _ = await task.result
        XCTAssertEqual(spools().count, before)
    }

    func test_should_knowTheSongsOwnLength_when_decodingTheMp3() throws {
        let url = directory.appending(path: "song.mp3")
        try PlexFakeSound.mp3(seconds: 10).write(to: url)
        let all = try SingDSP.decodeFullbandStereo(url: url)
        XCTAssertEqual(Double(all.left.count) / all.sampleRate, 10, accuracy: 0.05, "whatever its bit rate says")
        let song = try SingDSP.decodeFullbandStereo(url: url, upTo: 9.5)
        XCTAssertEqual(song.left.count, Int(9.5 * 44_100))
        XCTAssertEqual(song.right.count, song.left.count)
    }

    // MARK: The handover

    func test_should_takeOverInTheSongsTime_when_theMp3BeganInItsMiddle() async throws {
        // An mp3 may end a little before the song's length.
        let source = try await quad(5.3)
        await play("303", "302")
        engine.seek(to: 2)
        await wait("sound at 2") { self.engine.progress.positionSec > 2.2 }
        let (from, began) = (output.currentTimeSec, ContinuousClock.now)
        await enterSing(source)
        let passed = (ContinuousClock.now - began) / .seconds(1)
        XCTAssertEqual(output.currentTimeSec, from + passed, accuracy: 0.25)
        XCTAssertEqual(engine.progress.durationSec, 6, accuracy: 0.001, "the server's word")
        XCTAssertNotNil(output.plexSong(song("303").streamURL), "still that song, as the player had it")
        fake.forget()
        engine.seek(to: 4)
        await wait("sound at 4") { self.engine.progress.positionSec > 4.2 }
        XCTAssertLessThan(engine.progress.positionSec, 5)
        XCTAssertTrue(offsets().isEmpty, "Sing's file is on the device")
        await wait("the next song") { self.engine.currentTrack?.id == PlexFake.rawId("302") && self.engine.progress.positionSec > 0.3 }
        XCTAssertLessThan(engine.progress.positionSec, 3)
        XCTAssertNil(output.plexSong(song("303").streamURL))
        XCTAssertNil(engine.failure)
    }

    func test_should_neverTellTheStart_when_aFileOpensPartwayIn() async throws {
        output.load(song("302").streamURL, next: nil, startSec: 3)
        output.play()
        var told: [Double] = []
        let deadline = ContinuousClock.now + .seconds(2)
        while ContinuousClock.now < deadline {
            told.append(output.currentTimeSec)
            try await Task.sleep(for: .milliseconds(2))
        }
        XCTAssertGreaterThan(told.min()!, 2.9)
        XCTAssertGreaterThan(told.max()!, 3.4)
        output.stop()
    }

    /// However late the player's thread takes the seek: Sing taking over in between would begin at the song's start.
    func test_should_tellTheStartAskedFor_when_theSeekIsStillOnItsWay() async {
        let url = song("302").streamURL
        output.load(url, next: nil, startSec: 3)
        XCTAssertEqual(output.currentTimeSec, 3)
        // Seen in the same turn in which the file opens, or soon after.
        while output.plexSong(url)?.state == .opening { await Task.yield() }
        XCTAssertGreaterThan(output.currentTimeSec, 2.9)
        output.stop()

        output.load(directory.appending(path: "any.wav"), next: nil, startSec: 3)
        XCTAssertEqual(output.currentTimeSec, 3, "any other file too")
    }

    func test_should_takeOverThere_when_soughtMeanwhile() async throws {
        let source = try await quad(5.99)
        await play("303")
        await enterSing(source, meanwhile: {
            try? await Task.sleep(for: .milliseconds(350))
            engine.seek(to: 3.5)
        })
        XCTAssertEqual(output.currentTimeSec, 3.9, accuracy: 0.6)
        await wait("sound") { self.engine.progress.positionSec > 4.3 }
        XCTAssertLessThan(engine.progress.positionSec, 5)
    }

    func test_should_stayPaused_when_pausedMeanwhile() async throws {
        let source = try await quad(7.99)
        await play("302")
        await enterSing(source, meanwhile: {
            try? await Task.sleep(for: .milliseconds(250))
            engine.pause()
        })
        let at = output.currentTimeSec
        try await Task.sleep(for: .milliseconds(500))
        XCTAssertEqual(output.currentTimeSec, at, accuracy: 0.05)
        XCTAssertGreaterThan(at, 0.2)
    }

    func test_should_takeOverPaused_when_soughtWhilePaused() async throws {
        let source = try await quad(5.99)
        await play("303")
        engine.pause()
        engine.seek(to: 3)
        await enterSing(source)
        XCTAssertEqual(output.currentTimeSec, 3, accuracy: 0.05)
        engine.resume()
        await wait("sound") { self.engine.progress.positionSec > 3.4 }
        XCTAssertLessThan(engine.progress.positionSec, 4.5)
    }

    // MARK: The session

    private func controller(_ separator: FakeSeparator) -> SingSessionController {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [NoLyra.self]
        NoLyra.asked.withLock { $0 = 0 }
        let sing = SingSessionController(localSeparator: separator, urlSession: URLSession(configuration: configuration))
        sing.avOutputProvider = { [unowned self] in output }
        sing.serverAccountProvider = { ServerSession.Account(baseUrl: "https://lyra.invalid", username: "u", password: "p") }
        return sing
    }

    func test_should_separateHereAndAskNoLyra_when_aServerIsConnected() async throws {
        let separator = FakeSeparator(quad: try await quad(5.99))
        let sing = controller(separator)
        XCTAssertTrue(sing.supportsSing(song("301")))
        await play("301")
        sing.enter(track: song("301"))
        XCTAssertEqual(sing.phase, .preparing)
        await wait("Sing") { sing.isActive }
        XCTAssertEqual(separator.asked, [PlexUrls.song(of: song("301").streamURL)!.fileCacheKey])
        XCTAssertEqual(NoLyra.asked.withLock { $0 }, 0)
        // Off and on again: the same song, no second separation to wait for, and the sound goes on.
        sing.exit()
        let at = output.currentTimeSec
        sing.enter(track: song("301"))
        await wait("Sing again") { sing.isActive }
        XCTAssertGreaterThanOrEqual(output.currentTimeSec, at)
        XCTAssertNil(engine.failure)
    }

    func test_should_waitForThePlayer_when_singIsTurnedOnFirst() async throws {
        let separator = FakeSeparator(quad: try await quad(5.99))
        let sing = controller(separator)
        sing.enter(track: song("303"))
        try await Task.sleep(for: .milliseconds(300))
        XCTAssertTrue(separator.asked.isEmpty)
        XCTAssertTrue(sing.isPreparing)
        await play("303")
        await wait("Sing") { sing.isActive }
        XCTAssertEqual(separator.asked.count, 1)
        XCTAssertTrue(separator.asked[0].hasSuffix("|mp3/Kbps320"), separator.asked[0])
    }

    func test_should_turnToTheMp3_when_thePlayerDoes() async throws {
        let separator = FakeSeparator(quad: try await quad(5.99))
        separator.failsFiles = true
        fake.edit { $0.instead = { seen in
            seen.path.hasPrefix("/library/parts/")
                ? PlexFake.Reply(headers: ["Content-Type": "audio/wav"], body: Data(repeating: 7, count: 50_000)) : nil
        } }
        let sing = controller(separator)
        engine.play(queue: [song("301")])
        sing.enter(track: song("301"))
        await wait("the player's mp3") { self.output.plexSong(self.song("301").streamURL)?.state == .mp3 }
        await wait("an end") { sing.isActive || !sing.isEnabled }
        XCTAssertTrue(sing.isActive)
        XCTAssertTrue(separator.asked.last?.contains("|mp3/") ?? false)
    }

    func test_should_leaveTheNextSongAlone_when_theSeparationComesTooLate() async throws {
        let separator = FakeSeparator(quad: try await quad(5.99))
        separator.delay = .seconds(1)
        let sing = controller(separator)
        await play("301", "302")
        sing.enter(track: song("301"))
        await wait("the separation") { !separator.asked.isEmpty }
        engine.next()
        try await Task.sleep(for: .milliseconds(1600))
        XCTAssertFalse(sing.isActive)
        XCTAssertNotNil(output.plexSong(song("302").streamURL))
        // As the screen does once it knows.
        sing.onTrackChanged(song("302"))
        await wait("Sing in the next song") { sing.isActive }
    }

    /// The whole way with the real model: the server's mp3 to four channels.
    func test_should_singThePlexMp3_when_separatedOnTheDevice() async throws {
        let store = SingModelStore(baseDirectory: directory.appending(path: "model"))
        let separator = SingCoreMLSeparator(odrProvider: SingModelODRProvider(bundle: .main, modelStore: store), modelStore: store,
                                            stemCache: SingStemCache(directory: directory.appending(path: "stems")))
        let sing = SingSessionController(localSeparator: separator)
        sing.avOutputProvider = { [unowned self] in output }
        let reader = reader("303")
        await play("303")
        engine.pause()
        sing.enter(track: song("303"))
        await wait("Sing", 90) { sing.isActive || !sing.isEnabled }
        XCTAssertTrue(sing.isActive)
        let key = SingCoreMLSeparator.cacheKey(for: try XCTUnwrap(reader.delivery).stemId)
        let hit = await separator.stemCache.hit(forKey: key)
        let quad = try AVAudioFile(forReading: try XCTUnwrap(hit))
        XCTAssertEqual(quad.processingFormat.channelCount, 4)
        XCTAssertEqual(Double(quad.length) / quad.processingFormat.sampleRate, 6, accuracy: 0.03)
    }
}

/// Reads the song as the separator would, and has the four channels ready.
private final class FakeSeparator: SingStreamProvider, @unchecked Sendable {
    let quad: SingQuadSource
    @MainActor var asked: [String] = []
    @MainActor var delay: Duration = .zero
    /// What can't be decoded: anything but an mp3.
    @MainActor var failsFiles = false

    init(quad: SingQuadSource) { self.quad = quad }

    func prepare(songId: String, localAudioURL: URL?, tier: String?) -> AsyncStream<SingState> {
        AsyncStream { c in
            c.yield(.failed(.unsupportedSource))
            c.finish()
        }
    }

    func prepare(songId: String, reading: @escaping SingReading) -> AsyncStream<SingState> {
        AsyncStream { c in
            let task = Task { @MainActor in
                asked.append(songId)
                do {
                    let sound = try await reading()
                    try? FileManager.default.removeItem(at: sound.url)
                    try await Task.sleep(for: delay)
                    if failsFiles, !songId.contains("|mp3/") {
                        // The player finds out in its own time.
                        try await Task.sleep(for: .seconds(2))
                        c.yield(.failed(.separationFailed("not a song")))
                    } else {
                        c.yield(.ready(source: quad))
                    }
                } catch {
                    c.yield(.failed(.separationFailed("\(error)")))
                }
                c.finish()
            }
            c.onTermination = { _ in task.cancel() }
        }
    }
}

/// Counts what goes to a Lyra server, and answers nothing.
private final class NoLyra: URLProtocol {
    static let asked = OSAllocatedUnfairLock(initialState: 0)

    override class func canInit(with request: URLRequest) -> Bool {
        asked.withLock { $0 += 1 }
        return true
    }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func startLoading() { client?.urlProtocol(self, didFailWithError: URLError(.cannotConnectToHost)) }
    override func stopLoading() {}
}
