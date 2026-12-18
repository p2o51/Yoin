import AVFoundation
import XCTest
@testable import YoinMacPlayer

/// Sing on the Mac: the model's shape and speed (the iOS app's LyraSingLite.mlpackage on Core ML), the decoder placing
/// runs at their frames from any position, and the live tap on a real, muted AVPlayer taking the vocal out — with the
/// "vocal" equal to the whole song, vocal level 0 leaves silence. Nothing is ever heard.
final class SingTests: XCTestCase {
    static let repoRoot = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        .deletingLastPathComponent().deletingLastPathComponent()

    private var dir: URL!

    override func setUp() async throws {
        dir = FileManager.default.temporaryDirectory.appendingPathComponent("yoin-sing-check-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
    }

    override func tearDown() async throws {
        try? FileManager.default.removeItem(at: dir)
    }

    /// A 16-bit stereo WAV of a tone pair with noise (deterministic), and its samples as float.
    static func toneWav(seconds: Double, rate: Int = 44_100) -> (Data, [Float], [Float]) {
        let frames = Int(seconds * Double(rate))
        var l = [Float](repeating: 0, count: frames), r = l
        var seed: UInt32 = 12345
        func noise() -> Float {
            seed = seed &* 1_664_525 &+ 1_013_904_223
            return Float(Int32(bitPattern: (seed >> 8) << 8)) / Float(Int32.max)
        }
        var d = Data()
        func u32(_ v: Int) { var x = UInt32(v).littleEndian; d.append(Data(bytes: &x, count: 4)) }
        func u16(_ v: Int) { var x = UInt16(v).littleEndian; d.append(Data(bytes: &x, count: 2)) }
        d.append("RIFF".data(using: .ascii)!); u32(36 + frames * 4)
        d.append("WAVEfmt ".data(using: .ascii)!); u32(16); u16(1); u16(2); u32(rate); u32(rate * 4); u16(4); u16(16)
        d.append("data".data(using: .ascii)!); u32(frames * 4)
        var pcm = [Int16](repeating: 0, count: frames * 2)
        for n in 0..<frames {
            let t = Double(n) / Double(rate)
            let a = 0.3 * sin(2 * .pi * 440 * t) + 0.1 * Double(noise())
            let b = 0.3 * sin(2 * .pi * 659.25 * t) + 0.1 * Double(noise())
            let sa = Int16(max(-32767, min(32767, (a * 32767).rounded())))
            let sb = Int16(max(-32767, min(32767, (b * 32767).rounded())))
            pcm[2 * n] = sa.littleEndian
            pcm[2 * n + 1] = sb.littleEndian
            l[n] = Float(sa) / 32768
            r[n] = Float(sb) / 32768
        }
        pcm.withUnsafeBytes { d.append(contentsOf: $0) }
        return (d, l, r)
    }

    // MARK: Model

    func testModelTakesAndGivesOneChunkAndRunsFasterThanTheSong() throws {
        let package = Self.repoRoot.appendingPathComponent("iosApp/OnDemandResources/LyraSingLite.mlpackage")
        try XCTSkipUnless(FileManager.default.fileExists(atPath: package.path), "no model package")
        let model = try SingModel.open(packageURL: package, compiledDir: dir.appendingPathComponent("compiled"))
        XCTAssertEqual(model.shapes.input, [1, 4, 512, 256])
        XCTAssertEqual(model.shapes.output, [1, 4, 512, 256])
        var input = [Float](repeating: 0, count: SingModel.floats)
        var seed: UInt32 = 7
        for i in input.indices {
            seed = seed &* 1_664_525 &+ 1_013_904_223
            input[i] = Float(Int32(bitPattern: seed)) / Float(Int32.max)
        }
        var output = [Float](repeating: .nan, count: SingModel.floats)
        try model.run(input, &output)
        XCTAssertTrue(output.allSatisfy(\.isFinite), "every output float is a number")
        XCTAssertGreaterThan(output.map(abs).max() ?? 0, 0, "not all zero")
        // Steady state: a chunk moves the song on by 160 frames × 256 hop at 22.05 kHz (~1.86 s).
        let runs = 12
        let t0 = CFAbsoluteTimeGetCurrent()
        for _ in 0..<runs { try model.run(input, &output) }
        let ms = (CFAbsoluteTimeGetCurrent() - t0) * 1000 / Double(runs)
        let songMs = 160.0 * 256 / 22_050 * 1000
        print("[SingTests] Core ML: \(String(format: "%.1f", ms)) ms/chunk, real-time factor \(String(format: "%.3f", ms / songMs)) (model only)")
        XCTAssertLessThan(ms, songMs, "slower than the song")
    }

    // MARK: Decoder

    func testDecoderPlacesRunsAtTheirFramesFromAnyPosition() throws {
        let (wav, l, r) = Self.toneWav(seconds: 4)
        let url = dir.appendingPathComponent("tone.wav")
        try wav.write(to: url)
        let left = UnsafeMutablePointer<Float>.allocate(capacity: 8192), right = UnsafeMutablePointer<Float>.allocate(capacity: 8192)
        defer { left.deallocate(); right.deallocate() }
        for startMs in [Int64(0), 2_500] {
            let decoder = try SingDecoder(url: url, startMs: startMs)
            XCTAssertEqual(decoder.sampleRate, 44_100)
            XCTAssertEqual(decoder.estimatedFrames, Int64(l.count))
            var first = true
            var end: Int64 = -1
            var checked = 0
            while true {
                let (start, count) = try decoder.read(left: left, right: right, max: 8192)
                if count == 0 { end = start; break }
                if first {
                    XCTAssertEqual(start, startMs * 44_100 / 1000, "the first run starts where asked")
                    first = false
                }
                for i in 0..<count {
                    let f = Int(start) + i
                    if abs(left[i] - l[f]) > 1e-6 || abs(right[i] - r[f]) > 1e-6 { checked = -1_000_000 }
                    checked += 1
                }
            }
            XCTAssertGreaterThan(checked, 0, "decoded samples match the file at their frames (from \(startMs) ms)")
            XCTAssertEqual(end, Int64(l.count), "the end of the stream is the song's end")
        }
    }

    /// AVAssetReader reads local files only ("Cannot initialize an instance of AVAssetReader with an asset at non-local
    /// URL"): the JVM fetches a streamed song to a file first (DesktopSingEngine). The decoder says so instead of hanging.
    func testDecoderRefusesANetworkUrl() {
        let url = URL(string: "http://127.0.0.1:9/song.flac?id=x")!
        XCTAssertThrowsError(try SingDecoder(url: url, startMs: 0))
    }

    // MARK: The live tap

    @MainActor
    func testTapOnARealItemLeavesSilenceWhenTheVocalIsTheSongAtLevelZero() async throws {
        let (wav, l, r) = Self.toneWav(seconds: 8)
        let url = dir.appendingPathComponent("song.wav")
        try wav.write(to: url)
        let track = dir.appendingPathComponent("song.vtrack")
        try SingVocalStore.writeTrack(to: track, sampleRate: 44_100, vocalL: l, vocalR: r, mixL: l, mixR: r)
        let store = try XCTUnwrap(SingVocalStore(path: track.path, sampleRate: 44_100, frames: l.count))
        store.markReady(from: 0, to: l.count)
        XCTAssertEqual(store.readyBlocks, store.blocks)

        let control = SingTapControl.shared
        control.setTarget(gain: 0, rampMs: 0, curve: .linear, cutIn: false)
        control.bind(SingBinding(key: ReplayGainTable.key(url), store: store))
        control.armed = true
        defer {
            control.bind(nil)
            control.armed = false
            control.setTarget(gain: 1, rampMs: 0, curve: .linear, cutIn: false)
        }

        let item = AVPlayerItem(asset: AVURLAsset(url: url))
        let table = ReplayGainTable()
        table.apply(to: item, url: url)
        let player = AVPlayer(playerItem: item)
        player.isMuted = true
        for _ in 0..<100 where item.audioMix == nil { try await Task.sleep(nanoseconds: 20_000_000) }
        XCTAssertNotNil(item.audioMix?.inputParameters.first?.audioTapProcessor, "the item carries the tap")
        player.play()
        let context = try XCTUnwrap(SingLiveTap.context(of: item))
        for _ in 0..<60 {
            try await Task.sleep(nanoseconds: 100_000_000)
            if context.framesEngaged > 44_100 { break }
        }
        player.pause()
        print("[SingTests] tap: \(context.sampleRate) Hz, aligned \(context.isAligned) offset \(context.alignmentOffset), " +
              "frames \(context.framesSeen), engaged \(context.framesEngaged)")
        XCTAssertGreaterThan(context.framesSeen, 0, "the tap ran (muted)")
        XCTAssertTrue(context.isAligned, "the playing audio was found on the vocal track")
        XCTAssertEqual(context.alignmentOffset, 0, "AVPlayer's source time is the decode's frame")
        XCTAssertGreaterThan(context.framesEngaged, 22_050, "the vocal came out")
        let inRms = (context.sumSquaresInEngaged / Double(max(1, context.framesEngaged))).squareRoot()
        let outRms = (context.sumSquaresOutEngaged / Double(max(1, context.framesEngaged))).squareRoot()
        print("[SingTests] tap RMS in \(inRms), out \(outRms) (\(String(format: "%.1f", 20 * log10(max(outRms, 1e-12) / inRms))) dB)")
        XCTAssertGreaterThan(inRms, 0.05)
        XCTAssertLessThan(outRms, inRms * 1e-3, "at vocal level 0 the song minus itself is silence (< −60 dB)")
    }
}
