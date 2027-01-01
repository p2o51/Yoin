import AVFoundation
import XCTest
import YoinShared
@testable import Yoin

/// A song the server refuses, played through the real player: what the listener reads is what the server said, not
/// AVFoundation's "The operation could not be completed".
@MainActor
final class RefusedSongTests: XCTestCase {
    private var fake: PlexFake!
    private var output: AVAudioOutput!
    private var engine: PlayerEngine!
    private var quality = StreamQuality.original
    /// A cache key of its own for every test: nothing is held from before.
    private let id = UUID().uuidString

    override func setUp() async throws {
        fake = PlexFake(library: .small)
        output = AVAudioOutput()
        engine = PlayerEngine(output: output)
        engine.setRepeat(.off)
        engine.streamQuality = { [unowned self] in quality }
        engine.timeOffsetSupported = { true }
    }

    override func tearDown() async throws {
        engine.stop()
        fake.stop()
    }

    private func song(_ id: String) -> PlayableTrack {
        PlayableTrack(id: id, provider: "subsonic", title: "S", artist: "A", album: "Al", albumId: nil, durationSec: 12,
                      streamURL: URL(string: "\(fake.url.absoluteString)/rest/stream?u=me&t=tok&s=salt&id=\(id)")!,
                      coverURL: nil, sourceKbps: 1411)
    }

    /// The server answers `stream` with [reply]; a song named in [fine] plays.
    private func answer(_ reply: PlexFake.Reply, except fine: String? = nil) {
        fake.edit { $0.instead = { seen in
            guard seen.path == "/rest/stream" else { return nil }
            if let fine, seen.query["id"] == fine {
                return PlexFake.Reply(headers: ["Content-Type": "audio/mpeg"], body: PlexFakeSound.mp3(seconds: 2))
            }
            return reply
        } }
    }

    private func wait(_ what: String, _ sec: Double = 20, _ done: () -> Bool, file: StaticString = #filePath, line: UInt = #line) async {
        let deadline = ContinuousClock.now + .seconds(sec)
        while ContinuousClock.now < deadline {
            if done() { return }
            try? await Task.sleep(for: .milliseconds(20))
        }
        XCTFail("no \(what): at \(engine.progress.positionSec), \(engine.failure?.message ?? "-")", file: file, line: line)
    }

    private func assertSaid(_ message: String, held: Bool = false, file: StaticString = #filePath, line: UInt = #line) async {
        await wait("failure", 20, { self.engine.failure != nil }, file: file, line: line)
        XCTAssertEqual(engine.failure?.message, message, file: file, line: line)
        XCTAssertEqual(engine.failure?.network, held, file: file, line: line)
    }

    func test_should_sayTheServersAnswer_when_theFileIsRefused() async {
        answer(.status(500))
        engine.play(queue: [song(id)])
        await assertSaid(String(localized: "Server answered \(500)"))
    }

    func test_should_sayTheServersAnswer_when_theTranscodeIsRefused() async {
        quality = .kbps128
        answer(.status(500))
        engine.play(queue: [song(id)])
        await assertSaid(String(localized: "Server answered \(500)"))
    }

    func test_should_sayTheServersAnswer_when_theTranscodeOpenedPartwayInIsRefused() async {
        quality = .kbps128
        for status in [500, 503, 404, 403] {
            answer(.status(status))
            engine.play(queue: [song(id)], startSec: 5)
            await assertSaid(String(localized: "Server answered \(status)"), held: status == 403)
            XCTAssertEqual(fake.asked("/rest/stream").last?.query["timeOffset"], "5")
            engine.stop()
        }
    }

    func test_should_holdOnTheSong_when_theSignInIsRefused() async {
        for status in [401, 403] {
            answer(.status(status))
            engine.play(queue: [song(id)])
            await assertSaid(String(localized: "Server answered \(status)"), held: true)
            engine.stop()
        }
    }

    func test_should_holdOnTheSong_when_theSignInIsRefusedPartwayIn() async {
        quality = .kbps128
        answer(.status(401))
        engine.play(queue: [song(id)], startSec: 5)
        await assertSaid(String(localized: "Server answered \(401)"), held: true)
    }

    func test_should_sayTheServersAnswer_when_theNextSongIsRefused() async {
        answer(.status(500), except: id + "-fine")
        var said: String?
        engine.onEvent = { if case .skippedAfterError(_, let message) = $0 { said = message } }
        engine.play(queue: [song(id + "-fine"), song(id), song(id + "-fine")])
        await wait("sound") { self.engine.progress.positionSec > 0.3 }
        XCTAssertNil(said, "not before its turn")
        await wait("word of it") { said != nil }
        XCTAssertEqual(said, String(localized: "Server answered \(500)"))
        await wait("the song after it") { self.engine.currentIndex == 2 && self.engine.progress.positionSec > 0.3 }
    }

    /// Subsonic's own way to say no: 200, and the reason as JSON or XML.
    func test_should_keepNothing_when_anErrorComesInsteadOfTheSong() async {
        let body = Data(#"{"subsonic-response":{"status":"failed","error":{"code":70,"message":"gone"}}}"#.utf8)
        answer(PlexFake.Reply(headers: ["Content-Type": "application/json"], body: body))
        engine.play(queue: [song(id)])
        await assertSaid(String(localized: "Unknown audio type"))

        engine.stop()
        answer(.status(500), except: id)
        engine.play(queue: [song(id)])
        await wait("sound") { self.engine.progress.positionSec > 0.3 }
    }

    func test_should_sayItCantBeReached_when_theServerIsGone() async {
        fake.stop()
        engine.play(queue: [song(id)])
        await wait("failure") { self.engine.failure != nil }
        XCTAssertEqual(engine.failure?.network, true)
    }
}
