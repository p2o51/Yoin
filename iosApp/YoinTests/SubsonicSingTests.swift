import os
import XCTest
@testable import Yoin

/// Sing over a Subsonic transcode. A seek opens the transcode anew at that second (`timeOffset`), so the player's clock
/// counts from there; Sing's file is the whole song and takes over in the song's own time (YOI-221).
@MainActor
final class SubsonicSingTests: XCTestCase {
    private var fake: PlexFake!
    private var output: AVAudioOutput!
    private var engine: PlayerEngine!
    private var directory: URL!

    nonisolated private static let songSec = 12.0

    override func setUp() async throws {
        // Any server will do: this one answers `stream` as a server that knows `transcodeOffset`, from there to the end.
        fake = PlexFake(library: .small)
        fake.edit { $0.instead = { seen in
            guard seen.path == "/rest/stream" else { return nil }
            let from = seen.query["timeOffset"].flatMap(Double.init) ?? 0
            return Self.sent(PlexFakeSound.mp3(seconds: Self.songSec - from), seen.range)
        } }
        directory = FileManager.default.temporaryDirectory.appending(path: "subsonic-sing-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        output = AVAudioOutput()
        engine = PlayerEngine(output: output)
        engine.setRepeat(.off)
        engine.streamQuality = { .kbps128 }
        engine.timeOffsetSupported = { true }
    }

    override func tearDown() async throws {
        engine.stop()
        fake.stop()
        try? FileManager.default.removeItem(at: directory)
    }

    nonisolated private static func sent(_ all: Data, _ range: String?) -> PlexFake.Reply {
        var headers = ["Accept-Ranges": "bytes", "Content-Type": "audio/mpeg"]
        guard let range, range.hasPrefix("bytes=") else { return PlexFake.Reply(headers: headers, body: all) }
        let ends = range.dropFirst(6).split(separator: "-", omittingEmptySubsequences: false).map { Int($0) }
        let from = ends[0] ?? 0, to = min((ends.count > 1 ? ends[1] : nil) ?? all.count - 1, all.count - 1)
        guard from <= to else { return PlexFake.Reply(status: 416, headers: ["Content-Range": "bytes */\(all.count)"]) }
        headers["Content-Range"] = "bytes \(from)-\(to)/\(all.count)"
        return PlexFake.Reply(status: 206, headers: headers, body: all.subdata(in: from..<(to + 1)))
    }

    private var song: PlayableTrack {
        PlayableTrack(id: "s1", provider: "subsonic", title: "S", artist: "A", album: "Al", albumId: nil,
                      durationSec: Self.songSec, streamURL: URL(string: "\(fake.url.absoluteString)/rest/stream?u=me&t=tok&s=salt&id=s1")!,
                      coverURL: nil, sourceKbps: 1411)
    }

    private func offsets() -> [String] { fake.asked("/rest/stream").compactMap { $0.query["timeOffset"] } }

    private func wait(_ what: String, _ sec: Double = 20, _ done: () -> Bool, file: StaticString = #filePath, line: UInt = #line) async {
        let deadline = ContinuousClock.now + .seconds(sec)
        while ContinuousClock.now < deadline {
            if done() { return }
            try? await Task.sleep(for: .milliseconds(20))
        }
        XCTFail("no \(what): at \(engine.progress.positionSec), \(engine.failure?.message ?? "-")", file: file, line: line)
    }

    /// The song from its second [start] on, heard.
    private func play(from start: Double) async {
        engine.play(queue: [song], startSec: start)
        await wait("sound") { self.engine.progress.positionSec > start + 0.2 }
    }

    /// The whole song in four channels of a quiet tone.
    private func quad() async throws -> SingQuadSource {
        let tone: [Float] = (0..<Int(Self.songSec * 44_100)).map { Float(0.01 * sin(Double($0) * 0.03)) }
        let url = directory.appending(path: "quad.m4a")
        try await SingQuadM4AWriter.write(instL: tone, instR: tone, vocL: tone, vocR: tone, sampleRate: 44_100, to: url)
        return .localFile(url)
    }

    private func enterSing(_ source: SingQuadSource, meanwhile: () async -> Void = {}, file: StaticString = #filePath, line: UInt = #line) async {
        var ready = false, failed = false
        output.enterSingMode(source: source, onHandoverReady: { ready = true }, onFailure: { failed = true })
        await meanwhile()
        await wait("handover", 20, { ready || failed }, file: file, line: line)
        XCTAssertFalse(failed, file: file, line: line)
    }

    /// The output and the engine agree, at [sec] or little later.
    private func assertAt(_ sec: Double, within: Double = 1.5, _ what: String, file: StaticString = #filePath, line: UInt = #line) {
        for at in [output.currentTimeSec, engine.progress.positionSec] {
            XCTAssertGreaterThan(at, sec - 0.1, what, file: file, line: line)
            XCTAssertLessThan(at, sec + within, what, file: file, line: line)
        }
    }

    func test_should_takeOverInTheSongsTime_when_theTranscodeWasSoughtIn() async throws {
        let source = try await quad()
        await play(from: 1)
        engine.seek(to: 5)
        await wait("sound at 5") { self.engine.progress.positionSec > 5.2 }
        XCTAssertLessThan(output.currentTimeSec, 4, "the player's clock counts from the new stream's beginning")
        XCTAssertEqual(offsets().last, "5")
        let (from, began) = (engine.progress.positionSec, ContinuousClock.now)

        await enterSing(source)
        try await Task.sleep(for: .milliseconds(400))
        let due = from + (ContinuousClock.now - began) / .seconds(1)
        XCTAssertEqual(output.currentTimeSec, due, accuracy: 0.6, "the file plays on from the same place")
        XCTAssertEqual(engine.progress.positionSec, output.currentTimeSec, accuracy: 0.4, "the offset isn't counted twice")
        XCTAssertNil(engine.failure)
    }

    func test_should_seekInSingsFile_when_singIsOnAndAfterItIsLeft() async throws {
        let source = try await quad()
        await play(from: 1)
        await enterSing(source)
        fake.forget()

        engine.seek(to: 6)
        await wait("sound at 6") { self.engine.progress.positionSec > 6.2 }
        assertAt(6.2, "sought while singing")
        XCTAssertTrue(offsets().isEmpty, "the server's stream would end Sing unseen")

        output.exitSingMode()
        try await Task.sleep(for: .milliseconds(400))
        assertAt(6.6, within: 2, "the sound goes on where it was")
        engine.seek(to: 3)
        await wait("sound at 3") { self.engine.progress.positionSec < 4 && self.engine.progress.positionSec > 3.2 }
        assertAt(3.2, "sought after Sing")

        // The same file is still there: back in at once, at the same place.
        await enterSing(source)
        assertAt(3.2, within: 2, "Sing again")
        XCTAssertNil(engine.failure)
    }

    func test_should_takeOverThere_when_soughtMeanwhile() async throws {
        let source = try await quad()
        await play(from: 1)
        await enterSing(source, meanwhile: {
            try? await Task.sleep(for: .milliseconds(350))
            engine.seek(to: 7)
        })
        await wait("sound at 7") { self.engine.progress.positionSec > 7.3 }
        assertAt(7.3, "sought while Sing was on its way")
    }

    func test_should_takeOverPaused_when_soughtWhilePaused() async throws {
        let source = try await quad()
        await play(from: 1)
        engine.pause()
        engine.seek(to: 8)
        await enterSing(source)
        XCTAssertEqual(output.currentTimeSec, 8, accuracy: 0.05)
        XCTAssertEqual(engine.progress.positionSec, 8, accuracy: 0.05)
        engine.resume()
        await wait("sound") { self.engine.progress.positionSec > 8.3 }
        assertAt(8.3, "on from there")
    }

    // MARK: The button, when the same song is loaded again

    /// Sing as the app has it: told of the engine's song at every change (`PlaybackSystem.refreshNowPlaying`).
    private func session(_ separator: ReadyQuad) -> SingSessionController {
        let sing = SingSessionController(localSeparator: separator)
        sing.avOutputProvider = { [unowned self] in output }
        engine.onStateChange = { [unowned self] in sing.onTrackChanged(engine.currentTrack) }
        return sing
    }

    /// The button's word and the sound agree, and Sing comes back by itself.
    private func assertComesBack(_ sing: SingSessionController, file: StaticString = #filePath, line: UInt = #line) async {
        XCTAssertTrue(sing.isEnabled, file: file, line: line)
        XCTAssertEqual(sing.phase, .preparing, "the song's own stream plays", file: file, line: line)
        await wait("Sing again", 20, { sing.isActive }, file: file, line: line)
        XCTAssertFalse(output.lacksSing, file: file, line: line)
        XCTAssertEqual(sing.failureTick, 0, file: file, line: line)
        XCTAssertNil(engine.failure, file: file, line: line)
    }

    func test_should_singAgain_when_theSameSongIsPickedAnew() async throws {
        let separator = ReadyQuad(source: try await quad())
        let sing = session(separator)
        await play(from: 1)
        sing.enter(track: song)
        await wait("Sing") { sing.isActive }

        engine.play(queue: [song], startSec: 3)
        await assertComesBack(sing)
        XCTAssertEqual(separator.asked, 2)
        assertAt(3, within: 4, "where it was asked to begin")

        // Off is off: the next load brings nothing back.
        sing.exit()
        engine.play(queue: [song])
        try await Task.sleep(for: .milliseconds(500))
        XCTAssertEqual(sing.phase, .off)
        XCTAssertTrue(output.lacksSing)
        XCTAssertEqual(separator.asked, 2)
    }

    func test_should_singAgain_when_theSongRepeats() async throws {
        let sing = session(ReadyQuad(source: try await quad()))
        engine.setRepeat(.one)
        await play(from: 6)
        sing.enter(track: song)
        await wait("Sing") { sing.isActive }
        await wait("the song's beginning") { self.engine.progress.positionSec < 4 }
        await assertComesBack(sing)
        XCTAssertLessThan(engine.progress.positionSec, 6)
    }

    func test_should_singAfterAll_when_theSongIsLoadedAgainOnTheWay() async throws {
        let sing = session(ReadyQuad(source: try await quad()))
        await play(from: 1)
        sing.enter(track: song)
        await wait("the handover's beginning") { !self.output.lacksSing }
        XCTAssertEqual(sing.phase, .preparing)
        engine.play(queue: [song], startSec: 2)
        await assertComesBack(sing)
    }

    func test_should_stayAtTheEnd_when_theQueueEndsWhileSinging() async throws {
        let separator = ReadyQuad(source: try await quad())
        let sing = session(separator)
        await play(from: 7)
        sing.enter(track: song)
        await wait("Sing") { sing.isActive }
        await wait("the end") { !self.engine.isPlaying }
        try await Task.sleep(for: .milliseconds(500))
        XCTAssertEqual(separator.asked, 1, "nothing plays that Sing could go into")
        XCTAssertFalse(engine.isPlaying)
        engine.resume()
        await assertComesBack(sing)
    }
}

/// Has the four channels ready.
private final class ReadyQuad: SingStreamProvider, @unchecked Sendable {
    let source: SingQuadSource
    private let count = OSAllocatedUnfairLock(initialState: 0)
    var asked: Int { count.withLock { $0 } }

    init(source: SingQuadSource) { self.source = source }

    func prepare(songId: String, localAudioURL: URL?, tier: String?) -> AsyncStream<SingState> {
        count.withLock { $0 += 1 }
        return AsyncStream { c in
            c.yield(.ready(source: source))
            c.finish()
        }
    }
}
