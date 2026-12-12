import AVFoundation
import XCTest
@testable import YoinMacPlayer

/// AVEngine's queue edits (insert / remove / move after the current item) on a separate AVQueuePlayer over silent
/// WAV files written here. Nothing is ever played: the queue is loaded paused, the player is muted at volume 0,
/// and the files hold digital silence — the checks only read AVQueuePlayer's item list.
@MainActor
final class AVEngineQueueTests: XCTestCase {
    private var dir: URL!
    private var urls: [String] = []
    private var engine: AVEngine!

    override func setUp() async throws {
        dir = FileManager.default.temporaryDirectory.appendingPathComponent("yoin-av-check-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        urls = try (0..<6).map { i in
            let u = dir.appendingPathComponent("silence-\(i).wav")
            try Self.silentWav(seconds: 2).write(to: u)
            return u.absoluteString
        }
        engine = AVEngine.forTesting()
        engine.player.isMuted = true
        engine.setVolume(0)
        // Segment = files 0…4, current = 1, paused: AVQueuePlayer holds 1, 2, 3 (two ahead).
        engine.setQueue(Array(urls[0..<5]), start: 1, positionMs: 0, autoplay: false, generation: 1)
    }

    override func tearDown() async throws {
        engine.stop()
        try? FileManager.default.removeItem(at: dir)
    }

    /// 16-bit mono PCM, all zeros.
    static func silentWav(seconds: Int, rate: Int = 8_000) -> Data {
        let samples = seconds * rate
        var d = Data()
        func u32(_ v: Int) { var x = UInt32(v).littleEndian; d.append(Data(bytes: &x, count: 4)) }
        func u16(_ v: Int) { var x = UInt16(v).littleEndian; d.append(Data(bytes: &x, count: 2)) }
        d.append("RIFF".data(using: .ascii)!); u32(36 + samples * 2)
        d.append("WAVEfmt ".data(using: .ascii)!); u32(16); u16(1); u16(1); u32(rate); u32(rate * 2); u16(2); u16(16)
        d.append("data".data(using: .ascii)!); u32(samples * 2)
        d.append(Data(count: samples * 2))
        return d
    }

    private var enqueuedFiles: [String] {
        engine.player.items().map { ($0.asset as? AVURLAsset)?.url.lastPathComponent ?? "?" }
    }

    private func names(_ s: [String]) -> [String] { s.map { URL(string: $0)!.lastPathComponent } }

    func testLoadsTheCurrentItemAndTwoAhead() {
        XCTAssertEqual(enqueuedFiles, ["silence-1.wav", "silence-2.wav", "silence-3.wav"])
        XCTAssertEqual(engine.enqueuedIndices, [1, 2, 3])
        XCTAssertEqual(engine.player.rate, 0, "never playing")
    }

    func testInsertAfterCurrentKeepsTheCurrentItemAndThePreloadedOnes() {
        let current = engine.player.currentItem
        let next = engine.player.items()[1]
        engine.insert([urls[5]], at: 2) // Play next
        XCTAssertEqual(names(engine.segmentURLs), ["silence-0.wav", "silence-1.wav", "silence-5.wav", "silence-2.wav", "silence-3.wav", "silence-4.wav"])
        XCTAssertTrue(engine.player.currentItem === current, "the current item is never replaced")
        XCTAssertEqual(enqueuedFiles, ["silence-1.wav", "silence-5.wav", "silence-2.wav"])
        XCTAssertEqual(engine.enqueuedIndices, [1, 2, 3])
        XCTAssertTrue(engine.player.items()[2] === next, "the item that was next keeps what it preloaded")
    }

    func testInsertAtTheEndOfTheSegmentDoesNotTouchAVQueuePlayer() {
        let before = engine.player.items()
        engine.insert([urls[5]], at: 5) // past the lookahead window
        XCTAssertEqual(names(engine.segmentURLs).last, "silence-5.wav")
        XCTAssertEqual(engine.player.items(), before)
    }

    func testRemoveTheNextItemPullsTheFollowingOneIn() {
        let current = engine.player.currentItem
        let third = engine.player.items()[2]
        engine.remove(at: 2, count: 1)
        XCTAssertEqual(names(engine.segmentURLs), ["silence-0.wav", "silence-1.wav", "silence-3.wav", "silence-4.wav"])
        XCTAssertTrue(engine.player.currentItem === current)
        XCTAssertEqual(enqueuedFiles, ["silence-1.wav", "silence-3.wav", "silence-4.wav"])
        XCTAssertTrue(engine.player.items()[1] === third)
        XCTAssertEqual(engine.enqueuedIndices, [1, 2, 3])
    }

    func testRemoveNeverTakesTheCurrentItem() {
        engine.remove(at: 1, count: 1)
        XCTAssertEqual(engine.segmentURLs.count, 5)
        XCTAssertEqual(enqueuedFiles.first, "silence-1.wav")
    }

    func testRemoveARunAndBehindTheCurrentItem() {
        engine.remove(at: 2, count: 2)
        XCTAssertEqual(enqueuedFiles, ["silence-1.wav", "silence-4.wav"])
        engine.remove(at: 0, count: 1) // behind: only the indexes shift
        XCTAssertEqual(names(engine.segmentURLs), ["silence-1.wav", "silence-4.wav"])
        XCTAssertEqual(engine.enqueuedIndices, [0, 1])
    }

    func testMoveReordersTheItemsAhead() {
        let current = engine.player.currentItem
        engine.move(from: 2, to: 4)
        XCTAssertEqual(names(engine.segmentURLs), ["silence-0.wav", "silence-1.wav", "silence-3.wav", "silence-4.wav", "silence-2.wav"])
        XCTAssertTrue(engine.player.currentItem === current)
        XCTAssertEqual(enqueuedFiles, ["silence-1.wav", "silence-3.wav", "silence-4.wav"])
        engine.move(from: 4, to: 2)
        XCTAssertEqual(enqueuedFiles, ["silence-1.wav", "silence-2.wav", "silence-3.wav"])
        XCTAssertEqual(engine.enqueuedIndices, [1, 2, 3])
    }

    func testMoveOfTheCurrentItemIsRefused() {
        engine.move(from: 1, to: 3)
        XCTAssertEqual(names(engine.segmentURLs), names(Array(urls[0..<5])))
    }

    // MARK: Play-mode changes (replace what follows in one step)

    func testReplaceKeepsAnUnchangedNextItemAndWhatItPreloaded() {
        let current = engine.player.currentItem
        let next = engine.player.items()[1]
        // Repeat all → shuffle where the next song happens to stay: 2 then 5, 0 (3 and 4 leave).
        engine.replace(from: 2, with: [urls[2], urls[5], urls[0]])
        XCTAssertEqual(names(engine.segmentURLs), ["silence-0.wav", "silence-1.wav", "silence-2.wav", "silence-5.wav", "silence-0.wav"])
        XCTAssertTrue(engine.player.currentItem === current, "the playing song is never touched")
        XCTAssertTrue(engine.player.items()[1] === next, "the unchanged next song keeps its item (gapless)")
        XCTAssertEqual(enqueuedFiles, ["silence-1.wav", "silence-2.wav", "silence-5.wav"])
        XCTAssertEqual(engine.enqueuedIndices, [1, 2, 3])
        XCTAssertEqual(engine.player.rate, 0, "never playing")
    }

    func testReplaceWithANewNextSongEnqueuesItRightAfterTheCurrentOne() {
        let current = engine.player.currentItem
        engine.replace(from: 2, with: [urls[4], urls[3], urls[2]])
        XCTAssertTrue(engine.player.currentItem === current)
        XCTAssertEqual(enqueuedFiles, ["silence-1.wav", "silence-4.wav", "silence-3.wav"])
        XCTAssertEqual(engine.enqueuedIndices, [1, 2, 3])
    }

    func testReplaceWithNothingLeavesOnlyTheCurrentItem() {
        // Repeat one: the song is the segment's last; its end sends `ended` and the JVM plays it again.
        engine.replace(from: 2, with: [])
        XCTAssertEqual(names(engine.segmentURLs), ["silence-0.wav", "silence-1.wav"])
        XCTAssertEqual(enqueuedFiles, ["silence-1.wav"])
        // Back to repeat all: the songs come back after it.
        engine.replace(from: 2, with: [urls[2], urls[3]])
        XCTAssertEqual(enqueuedFiles, ["silence-1.wav", "silence-2.wav", "silence-3.wav"])
    }

    func testReplaceNeverReachesBackToTheCurrentItem() {
        let current = engine.player.currentItem
        engine.replace(from: 0, with: [urls[5]])
        XCTAssertTrue(engine.player.currentItem === current)
        XCTAssertEqual(names(engine.segmentURLs), ["silence-0.wav", "silence-1.wav", "silence-5.wav"])
    }

    // MARK: Repeat one without a reload (YOI-34)

    func testRepeatOneEnqueuesTheSongAgainAfterItself() {
        let current = engine.player.currentItem
        engine.replace(from: 2, with: [])
        engine.setRepeatOne(true)
        XCTAssertTrue(engine.player.currentItem === current, "the playing item is never touched")
        XCTAssertEqual(enqueuedFiles, ["silence-1.wav", "silence-1.wav"], "a second item for the same song, preloading")
        XCTAssertEqual(engine.enqueuedIndices, [1, 1])
        XCTAssertFalse(engine.player.items()[1] === current)
        // An edit meanwhile keeps the copy (and what it preloaded).
        let copy = engine.player.items()[1]
        engine.replace(from: 2, with: [])
        XCTAssertTrue(engine.player.items()[1] === copy)
    }

    func testTheCopyTakingOverIsALoopAndTheNextCopyIsEnqueued() async throws {
        engine.replace(from: 2, with: [])
        engine.setRepeatOne(true)
        let copy = engine.player.items()[1]
        engine.player.advanceToNextItem() // what AVQueuePlayer does at the song's end
        try await Task.sleep(nanoseconds: 100_000_000) // the currentItem observer runs on the main queue
        XCTAssertTrue(engine.player.currentItem === copy)
        XCTAssertEqual(engine.loops, 1, "the song started over by itself: `looped`, no `ended`")
        XCTAssertEqual(enqueuedFiles, ["silence-1.wav", "silence-1.wav"], "the next copy is already there")
        XCTAssertEqual(engine.enqueuedIndices, [1, 1])
    }

    func testLeavingRepeatOneDropsTheCopyAndBringsTheNextSongsBack() {
        let current = engine.player.currentItem
        engine.replace(from: 2, with: [])
        engine.setRepeatOne(true)
        engine.replace(from: 2, with: [urls[2], urls[3]])
        engine.setRepeatOne(false)
        XCTAssertTrue(engine.player.currentItem === current)
        XCTAssertEqual(enqueuedFiles, ["silence-1.wav", "silence-2.wav", "silence-3.wav"])
        XCTAssertEqual(engine.enqueuedIndices, [1, 2, 3])
    }

    func testANewQueueStartsWithoutRepeatOne() {
        engine.setRepeatOne(true)
        engine.setQueue([urls[0], urls[1]], start: 0, positionMs: 0, autoplay: false, generation: 2)
        XCTAssertFalse(engine.repeatOne)
        XCTAssertEqual(enqueuedFiles, ["silence-0.wav", "silence-1.wav"])
    }

    // MARK: Errors: the network, or the song

    func testNetworkErrorsAreToldApartFromBrokenSongs() {
        let offline = NSError(domain: NSURLErrorDomain, code: NSURLErrorNotConnectedToInternet)
        let lost = NSError(domain: AVFoundationErrorDomain, code: -11800, userInfo: [
            NSUnderlyingErrorKey: NSError(domain: NSURLErrorDomain, code: NSURLErrorNetworkConnectionLost),
        ])
        let refused = NSError(domain: AVFoundationErrorDomain, code: -11800, userInfo: [
            NSUnderlyingErrorKey: NSError(domain: NSPOSIXErrorDomain, code: 61),
        ])
        let notFound = NSError(domain: AVFoundationErrorDomain, code: -11850, userInfo: [
            NSUnderlyingErrorKey: NSError(domain: "CoreMediaErrorDomain", code: -12938),
        ])
        let unreadable = NSError(domain: AVFoundationErrorDomain, code: -11828)
        XCTAssertTrue(isNetworkError(offline))
        XCTAssertTrue(isNetworkError(lost))
        XCTAssertTrue(isNetworkError(refused))
        XCTAssertFalse(isNetworkError(notFound))
        XCTAssertFalse(isNetworkError(unreadable))
        XCTAssertTrue(itemErrorMessage(lost).hasPrefix("network: "))
        XCTAssertFalse(itemErrorMessage(notFound).hasPrefix("network: "))
        let withURL = NSError(domain: NSURLErrorDomain, code: -1100, userInfo: [
            NSURLErrorFailingURLStringErrorKey: "http://nd/rest/stream?u=demo&t=secret&s=salt&id=1",
            NSUnderlyingErrorKey: NSError(domain: "CoreMediaErrorDomain", code: -12938),
        ])
        XCTAssertFalse(itemErrorMessage(withURL).contains("secret"), "a stream URL's auth never reaches the log")
        XCTAssertTrue(itemErrorMessage(withURL).hasPrefix("NSURLErrorDomain -1100 < CoreMediaErrorDomain -12938"))
    }
}
