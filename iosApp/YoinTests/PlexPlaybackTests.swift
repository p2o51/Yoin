import AVFoundation
import XCTest
import YoinShared
@testable import Yoin

/// Cutting the server's variable-rate mp3 into frames, and telling time by them (PlexMp3Frames).
final class PlexMp3FramesTests: XCTestCase {
    func test_should_countTheTime_when_theBitRateKeepsChanging() {
        let song = PlexFakeSound.mp3(seconds: 10)
        var frames = PlexMp3Frames(), out = Data(), at = 0
        // However the network cuts it.
        for size in sequence(first: 1, next: { ($0 * 7 + 3) % 1999 + 1 }) {
            guard at < song.count else { break }
            out += frames.take(song[at..<min(at + size, song.count)])
            at += size
        }
        XCTAssertEqual(out, song)
        XCTAssertEqual(frames.seconds, 10, accuracy: 0.03)
    }

    func test_should_handOnWholeFramesOnly_when_cutWithinOne() {
        let song = PlexFakeSound.mp3(seconds: 2)
        var frames = PlexMp3Frames()
        let first = frames.take(song.prefix(1000))
        XCTAssertLessThan(first.count, 1000)
        XCTAssertEqual(first, song.prefix(first.count))
        frames.dropHalf()
        // The next connection begins with a frame of its own.
        XCTAssertEqual(frames.take(song), song)
    }

    func test_should_leaveATagOut_when_itComesFirst() {
        let song = PlexFakeSound.mp3(seconds: 1)
        // It holds something that looks like a frame.
        let tag = Data("ID3".utf8) + Data([4, 0, 0, 0, 0, 1, 0]) + Data([0xFF, 0xFB, 0x90, 0xC0]) + Data(count: 124)
        var frames = PlexMp3Frames()
        XCTAssertEqual(frames.take(tag + song), song)
        XCTAssertEqual(frames.seconds, 1, accuracy: 0.03)
    }

    func test_should_makeSilenceOfTheSameKind_when_theSongEnds() {
        var frames = PlexMp3Frames(), silence = PlexMp3Frames()
        XCTAssertTrue(frames.silence(1).isEmpty)
        _ = frames.take(PlexFakeSound.mp3(seconds: 1))
        let quiet = frames.silence(3)
        XCTAssertEqual(silence.take(quiet), quiet)
        XCTAssertEqual(silence.seconds, 3, accuracy: 0.03)
    }
}

/// Plex songs through the real player (PlayerEngine, AVAudioOutput) from a made-up server: the file as it is, and the
/// mp3 the server makes on the way.
@MainActor
final class PlexPlaybackTests: XCTestCase {
    private var bench: PlexBench!
    private var streams: PlexSongStreams!
    private var output: AVAudioOutput!
    private var engine: PlayerEngine!
    private var events: [PlayerEvent] = []
    private var quality = StreamQuality.original
    private var directory: URL!
    private var fake: PlexFake { bench.fake }

    private let start = "/music/:/transcode/universal/start.mp3"
    private let decision = "/music/:/transcode/universal/decision"

    override func setUp() async throws {
        bench = PlexBench()
        let credentials = bench.fake.credentials()
        bench.sessions.credentialsOf = { $0 == "plex-a" ? credentials : nil }
        directory = FileManager.default.temporaryDirectory.appending(path: "plex-cache-\(UUID().uuidString)")
        streams = PlexSongStreams(sessions: bench.sessions, cache: AudioCache(directory: directory))
        quality = .original
        streams.quality = { [unowned self] in quality }
        streams.unmetered = { true }
        output = AVAudioOutput()
        output.plexStreams = streams
        engine = PlayerEngine(output: output)
        // Repeating all, a single song is its own next one.
        engine.setRepeat(.off)
        events = []
        engine.onEvent = { [unowned self] in events.append($0) }
    }

    override func tearDown() async throws {
        engine.stop()
        bench.fake.stop()
        try? FileManager.default.removeItem(at: directory)
    }

    /// 301 and 302 are files, 303 has a codec only the server can play.
    private func song(_ key: String) -> PlayableTrack {
        let s = fake.library.song(key)
        let url = PlexUrls.song(profileId: "plex-a", serverId: PlexFake.serverId, ratingKey: key, sourceKbps: 705,
                                sizeBytes: s.map { Int64(PlexFakeSound.wavSize(ms: $0.durationMs)) },
                                durationMs: s.map { Int64($0.durationMs) }, codec: s?.codec)!
        return PlayableTrack(id: PlexFake.rawId(key), provider: "plex", title: s?.title ?? key, artist: "", album: "",
                             durationSec: Double(s?.durationMs ?? 0) / 1000, streamURL: url)
    }

    private func wait(_ what: String, _ sec: Double = 12, _ done: () -> Bool, file: StaticString = #filePath, line: UInt = #line) async {
        let deadline = ContinuousClock.now + .seconds(sec)
        while ContinuousClock.now < deadline {
            if done() { return }
            try? await Task.sleep(for: .milliseconds(20))
        }
        XCTFail("no \(what): at \(engine.progress.positionSec), \(engine.failure?.message ?? "-"), \(fake.seen.suffix(3).map(\.path))", file: file, line: line)
    }

    private func waitUntil(at sec: Double, file: StaticString = #filePath, line: UInt = #line) async {
        await wait("sound at \(sec)", 12, { engine.progress.positionSec >= sec && !engine.isBuffering }, file: file, line: line)
    }

    /// The clock runs as fast as time does.
    private func assertClockIsRight(file: StaticString = #filePath, line: UInt = #line) async {
        let (from, began) = (output.currentTimeSec, ContinuousClock.now)
        try? await Task.sleep(for: .milliseconds(1000))
        let heard = output.currentTimeSec - from, passed = (ContinuousClock.now - began) / .seconds(1)
        XCTAssertEqual(heard, passed, accuracy: 0.25, file: file, line: line)
    }

    private func offsets() -> [Double] { fake.asked(start).map { $0.query["offset"].flatMap(Double.init) ?? 0 } }

    // MARK: The file

    func test_should_playTheFile_when_thisDeviceCan() async {
        engine.play(queue: [song("301")])
        await waitUntil(at: 0.5)
        await assertClockIsRight()
        XCTAssertTrue(fake.asked(start).isEmpty)
        XCTAssertEqual(engine.progress.durationSec, 6, accuracy: 0.1)
        engine.seek(to: 4)
        await waitUntil(at: 4.3)
        XCTAssertLessThan(engine.progress.positionSec, 5.5)
        engine.seek(to: 1)
        await wait("the start again") { self.engine.progress.positionSec > 1.1 && self.engine.progress.positionSec < 3 }
        XCTAssertEqual(fake.asked(decision).count, 1, "a seek asks for bytes, not for another playback")
        // The token goes in a header, never in the address.
        let parts = fake.seen.filter { $0.path.hasPrefix("/library/parts/") }
        XCTAssertFalse(parts.isEmpty)
        for p in parts {
            XCTAssertEqual(p.token, "server-token-1")
            XCTAssertNil(p.query["X-Plex-Token"])
        }
    }

    func test_should_playWithoutTheServer_when_theFileIsOnTheDevice() async {
        engine.play(queue: [song("301")])
        await wait("the whole file") { self.streams.isStored(PlexUrls.song(of: self.song("301").streamURL)!) }
        engine.stop()
        bench.fake.stop()
        engine.play(queue: [song("301")])
        await waitUntil(at: 0.5)
        XCTAssertNil(engine.failure)
    }

    func test_should_goOnAtTheByteReached_when_theFilesConnectionDrops() async {
        let cut = OnceFlag()
        fake.edit { setup in
            setup.instead = { seen in
                guard seen.path.hasPrefix("/library/parts/"), cut.first() else { return nil }
                let all = PlexFakeSound.wav(ms: 6000, seed: 301)
                return PlexFake.Reply(status: 206, headers: ["Content-Type": "audio/wav", "Content-Range": "bytes 0-\(all.count - 1)/\(all.count)"],
                                      body: all, cutAfter: 30_000)
            }
        }
        engine.play(queue: [song("301")])
        await waitUntil(at: 3)
        XCTAssertNil(engine.failure)
        let ranges = fake.seen.filter { $0.path.hasPrefix("/library/parts/") }.compactMap(\.range)
        XCTAssertGreaterThan(ranges.count, 1)
        XCTAssertTrue(ranges.dropFirst().contains { $0 != "bytes=0-" }, "\(ranges)")
    }

    func test_should_askForTheDownload_when_theFileCantBeStreamedYet() async {
        fake.edit { $0.instead = { $0.path.hasPrefix("/library/parts/") && $0.query["download"] == nil ? .status(500) : nil } }
        engine.play(queue: [song("301")])
        await waitUntil(at: 0.5)
    }

    func test_should_convertTheFile_when_itTurnsOutNotToPlayHere() async {
        fake.edit { $0.instead = { seen in
            seen.path.hasPrefix("/library/parts/")
                ? PlexFake.Reply(headers: ["Content-Type": "audio/wav"], body: Data(repeating: 7, count: 50_000)) : nil
        } }
        engine.play(queue: [song("301")])
        await waitUntil(at: 0.5)
        XCTAssertEqual(fake.asked(start).last?.query["musicBitrate"], "320")
    }

    // MARK: The server's mp3

    func test_should_playAnMp3WithTheRightClock_when_theCodecIsntPlayedHere() async {
        engine.play(queue: [song("303")])
        await waitUntil(at: 0.5)
        await assertClockIsRight()
        // The song's own length, not what a player makes of a stream without one.
        XCTAssertEqual(engine.progress.durationSec, 6, accuracy: 0.1)
        XCTAssertEqual(offsets(), [0])
        XCTAssertEqual(fake.asked(start).last?.token, "server-token-1")
    }

    func test_should_openTheMp3Anew_when_soughtForwardAndBack() async {
        engine.play(queue: [song("303")])
        await waitUntil(at: 0.3)
        engine.seek(to: 3)
        XCTAssertEqual(engine.progress.positionSec, 3, accuracy: 0.05, "the clock doesn't fall back to 0")
        await waitUntil(at: 3.5)
        XCTAssertLessThan(engine.progress.positionSec, 4.5)
        await assertClockIsRight()
        engine.seek(to: 1)
        await wait("the start again") { self.engine.progress.positionSec > 1.4 && self.engine.progress.positionSec < 3 }
        XCTAssertEqual(offsets(), [0, 3, 1])
        XCTAssertEqual(Set(fake.asked(start).compactMap { $0.query["transcodeSessionId"] }).count, 3, "a playback of its own each time")
        XCTAssertTrue(engine.isPlaying)
    }

    func test_should_stayPaused_when_soughtWhilePaused() async {
        engine.play(queue: [song("303")])
        await waitUntil(at: 0.3)
        engine.pause()
        engine.seek(to: 4)
        try? await Task.sleep(for: .milliseconds(800))
        XCTAssertFalse(engine.isPlaying)
        XCTAssertEqual(engine.progress.positionSec, 4, accuracy: 0.1)
        engine.resume()
        await waitUntil(at: 4.4)
    }

    func test_should_moveToTheNextSong_when_theMp3IsOver() async {
        engine.play(queue: [song("303"), song("302"), song("303")])
        await waitUntil(at: 0.3)
        engine.seek(to: 4.5)
        await waitUntil(at: 4.6)
        let began = ContinuousClock.now
        await wait("the next song") { self.engine.currentIndex == 1 }
        XCTAssertLessThan((ContinuousClock.now - began) / .seconds(1), 2.5, "no silence at the end")
        await waitUntil(at: 0.3)
        XCTAssertEqual(engine.progress.durationSec, 8, accuracy: 0.1)
        // And from a file into an mp3, which is the last one.
        engine.seek(to: 7)
        await wait("the last song") { self.engine.currentIndex == 2 }
        await waitUntil(at: 0.3)
        engine.seek(to: 5)
        await wait("the end") { !self.engine.isPlaying }
        XCTAssertNil(engine.failure)
        XCTAssertEqual(events, [.queueEnded])
    }

    func test_should_playItAgain_when_repeatingOne() async {
        engine.play(queue: [song("303"), song("301")])
        engine.setRepeat(.one)
        await waitUntil(at: 0.3)
        engine.seek(to: 4.8)
        await waitUntil(at: 5)
        await wait("the start again") { self.engine.progress.positionSec < 2 && self.engine.progress.positionSec > 0.2 }
        XCTAssertEqual(engine.currentIndex, 0)
        await assertClockIsRight()
    }

    func test_should_goOnAtTheTimeReached_when_theMp3sConnectionDrops() async {
        fake.edit { $0.cuts = [40_000, 0] }
        engine.play(queue: [song("303")])
        await wait("the end", 15) { !self.engine.isPlaying }
        XCTAssertNil(engine.failure)
        XCTAssertEqual(events, [.queueEnded])
        var frames = PlexMp3Frames()
        _ = frames.take(PlexFakeSound.mp3(seconds: 6).prefix(40_000))
        XCTAssertEqual(offsets().first, 0)
        for offset in offsets().dropFirst() { XCTAssertEqual(offset, frames.seconds, accuracy: 0.01) }
        XCTAssertEqual(offsets().count, 3)
    }

    func test_should_askForTheQualityChosen_when_itIsReduced() async {
        quality = .kbps128
        engine.play(queue: [song("301"), song("302")])
        await waitUntil(at: 0.3)
        XCTAssertEqual(fake.asked(start).first?.query["musicBitrate"], "128")
        // Another choice is for the songs to come; this one keeps its own, through a seek too.
        quality = .original
        engine.streamQualityDidChange()
        engine.seek(to: 2)
        await waitUntil(at: 2.3)
        let first = fake.asked(start).filter { $0.query["path"] == "/library/metadata/301" }
        XCTAssertEqual(Set(first.compactMap { $0.query["musicBitrate"] }), ["128"])
        await wait("the next one as a file") { self.fake.seen.contains { $0.path.hasPrefix("/library/parts/302") } }
    }

    func test_should_takeTheMp3_when_theServerWontSendTheFile() async {
        fake.edit { $0.convertsOnly = true }
        engine.play(queue: [song("301")])
        await waitUntil(at: 0.4)
        await assertClockIsRight()
        XCTAssertEqual(fake.asked(start).count, 1)
    }

    func test_should_startThere_when_openedPartwayIn() async {
        engine.play(queue: [song("303")], startSec: 3)
        await waitUntil(at: 3.3)
        XCTAssertLessThan(engine.progress.positionSec, 5)
        XCTAssertEqual(offsets(), [3])
        engine.play(queue: [song("301")], startSec: 3)
        await waitUntil(at: 3.3)
        XCTAssertLessThan(engine.progress.positionSec, 5)
    }

    // MARK: Trouble

    func test_should_goOn_when_theTokenChangedMeanwhile() async {
        engine.play(queue: [song("303")])
        await waitUntil(at: 0.3)
        fake.edit { ($0.serverToken, $0.listedToken) = ("server-token-2", "server-token-2") }
        engine.seek(to: 3)
        await waitUntil(at: 3.3)
        XCTAssertNil(engine.failure)
        XCTAssertEqual(fake.asked(start).last?.token, "server-token-2")
    }

    func test_should_holdOnTheSong_when_theSignInIsOver() async {
        fake.edit { ($0.serverToken, $0.accountToken) = ("other", "other") }
        engine.play(queue: [song("303"), song("302")])
        await wait("the failure") { self.engine.failure != nil }
        XCTAssertEqual(engine.failure?.message, String(localized: "Sign in again"))
        XCTAssertEqual(engine.failure?.action, .settings)
        XCTAssertEqual(engine.currentIndex, 0)
    }

    func test_should_playOnFromThere_when_triedAgainAfterTheServerWasAway() async {
        engine.play(queue: [song("303")])
        await waitUntil(at: 0.3)
        fake.edit { $0.instead = { _ in .status(503) } }
        engine.seek(to: 3)
        await wait("the failure", 25) { self.engine.failure != nil }
        XCTAssertEqual(engine.failure?.network, true)
        XCTAssertEqual(engine.progress.positionSec, 3, accuracy: 0.1)
        fake.edit { $0.instead = nil }
        bench.sessions.networkChanged()
        engine.retry()
        await waitUntil(at: 3.3)
        XCTAssertEqual(offsets().last, 3)
    }

    func test_should_sayWhatTheServerSaid_when_theSongIsRefused() async {
        for (status, kind) in [(500, PlexError.Kind.http), (403, .forbidden), (404, .notFound)] {
            fake.edit { $0.instead = { $0.path.hasPrefix("/library/parts/") || $0.path.contains("/transcode/") ? .status(status) : nil } }
            engine.play(queue: [song("302")])
            await wait("the failure", 25) { self.engine.failure != nil }
            XCTAssertEqual(engine.failure?.message, PlexError(kind: kind).localizedDescription, "\(status)")
            XCTAssertEqual(engine.failure?.network, false, "\(status)")
            engine.stop()
        }
    }

    func test_should_skipTheSong_when_itIsGoneFromTheServer() async {
        var gone = song("302")
        gone.streamURL = PlexUrls.song(profileId: "plex-a", serverId: PlexFake.serverId, ratingKey: "999", sourceKbps: nil,
                                       sizeBytes: nil, durationMs: 5000, codec: "flac")!
        engine.play(queue: [gone, song("301")])
        await wait("the next song") { self.engine.currentIndex == 1 }
        await waitUntil(at: 0.3)
        XCTAssertNil(engine.failure)
    }

    func test_should_notTakeTheTokenElsewhere_when_theFileIsRedirected() async {
        let elsewhere = PlexFake(library: .small)
        defer { elsewhere.stop() }
        let target = elsewhere.url.absoluteString
        fake.edit { $0.instead = { $0.path.hasPrefix("/library/parts/") ? PlexFake.Reply(status: 302, headers: ["Location": target + $0.path]) : nil } }
        engine.play(queue: [song("301")])
        await wait("the failure") { self.engine.failure != nil }
        XCTAssertTrue(elsewhere.seen.isEmpty)
    }

    func test_should_logNoTokenOrAddress_when_describingASong() {
        XCTAssertEqual(AVAudioOutput.describe(song("301").streamURL), "https://…/301")
    }
}

/// True the first time it is asked.
private final class OnceFlag: @unchecked Sendable {
    private let lock = NSLock()
    private var asked = false
    func first() -> Bool {
        lock.withLock {
            defer { asked = true }
            return !asked
        }
    }
}
