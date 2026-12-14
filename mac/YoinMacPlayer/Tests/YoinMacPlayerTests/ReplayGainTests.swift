import AVFoundation
import XCTest
@testable import YoinMacPlayer

/// Volume leveling on the AV engine (Mac 0.8 WP15): the JVM's per-song gains become each item's AVAudioMix — the
/// queued items get theirs when they're made, a new table reaches the items already enqueued (the current one too),
/// a gain above 0 dB is capped at full scale (AVAudioMix can't boost), and a song without one has no mix. Silent WAV
/// files, a paused, muted player: nothing is ever heard.
@MainActor
final class ReplayGainTests: XCTestCase {
    private var dir: URL!
    private var urls: [String] = []
    private var engine: AVEngine!

    override func setUp() async throws {
        dir = FileManager.default.temporaryDirectory.appendingPathComponent("yoin-rg-check-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        urls = try (0..<3).map { i in
            let u = dir.appendingPathComponent("silence-\(i).wav")
            try AVEngineQueueTests.silentWav(seconds: 1).write(to: u)
            return u.absoluteString
        }
        engine = AVEngine.forTesting()
        engine.player.isMuted = true
        engine.setVolume(0)
    }

    override func tearDown() async throws {
        engine.stop()
        try? FileManager.default.removeItem(at: dir)
    }

    /// The volume an item's mix sets, or nil without a mix; waits for the track load that sets it.
    private func mixVolume(_ item: AVPlayerItem) async -> Float? {
        for _ in 0..<100 {
            if let params = item.audioMix?.inputParameters.first {
                var start: Float = 0, end: Float = 0
                var range = CMTimeRange.zero
                if params.getVolumeRamp(for: .zero, startVolume: &start, endVolume: &end, timeRange: &range) { return start }
            }
            try? await Task.sleep(nanoseconds: 20_000_000)
        }
        return nil
    }

    func testKeysBySubsonicSongIdElseTheURL() {
        XCTAssertEqual(ReplayGainTable.key(URL(string: "http://nd/rest/stream?id=s1&t=tok&s=salt")!), "s1")
        XCTAssertEqual(ReplayGainTable.key(URL(string: "file:///tmp/a.wav")!), "file:///tmp/a.wav")
    }

    func testParsesTheTableAndCapsAtFullScale() {
        let t = ReplayGainTable()
        t.replace(["s1\t0.5", "s2\t1.6", "bad", "s3\tx", "s4\t-1"])
        XCTAssertEqual(t.gains, ["s1": 0.5, "s2": 1.6])
        XCTAssertEqual(t.volume(for: URL(string: "http://nd/rest/stream?id=s1")!), 0.5)
        XCTAssertEqual(t.volume(for: URL(string: "http://nd/rest/stream?id=s2")!), 1, "a boost plays at full scale")
        XCTAssertEqual(t.volume(for: URL(string: "http://nd/rest/stream?id=s9")!), 1, "untagged: as it is")
    }

    func testQueuedItemsGetTheirGain_andANewTableReachesTheEnqueuedOnes() async {
        engine.setGains(["\(urls[0])\t0.5", "\(urls[1])\t0.25"])
        engine.setQueue(urls, start: 0, positionMs: 0, autoplay: false, generation: 1)
        let items = engine.player.items()
        XCTAssertEqual(items.count, 3)
        let first = await mixVolume(items[0])
        let second = await mixVolume(items[1])
        XCTAssertEqual(first, 0.5)
        XCTAssertEqual(second, 0.25)
        XCTAssertNil(items[2].audioMix, "a song without a gain has no mix")

        // Leveling changed (By track → Off for these): the playing item and the preloaded ones follow at once.
        engine.setGains(["\(urls[2])\t0.8"])
        XCTAssertNil(items[0].audioMix)
        XCTAssertNil(items[1].audioMix)
        let third = await mixVolume(items[2])
        XCTAssertEqual(third, 0.8)
        XCTAssertEqual(engine.player.rate, 0, "never playing")
    }
}
