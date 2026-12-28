import AVFoundation
import os
import XCTest
@testable import Yoin

final class SingTests: XCTestCase {

    // MARK: - 1. STFT / iSTFT bit-exact parity with infer_and_eval.py (< 1e-4)

    func test_should_matchPythonInferAndEvalStftAndIstft_within1e4() {
        let n = 4096
        let sr = 22_050.0
        let sig: [Float] = (0..<n).map { i in
            let t = Double(i) / sr
            return Float(0.5 * sin(2.0 * Double.pi * 440.0 * t) + 0.25 * cos(2.0 * Double.pi * 1760.0 * t))
        }

        let spec = SingDSP.stft(sig)
        XCTAssertEqual(spec.binCount, 513)
        XCTAssertEqual(spec.frameCount, 17)

        // Golden complex bins generated directly by torch.stft(n_fft=1024, hop=256, center=True, pad_mode="reflect", normalized=False).
        let golden: [(Int, Int, Float, Float)] = [
            (0, 0, 7.976996, 0.0),
            (0, 4, -0.003803, 0.0),
            (20, 4, 45.901787, 103.494751),
            (21, 4, -42.008430, -94.714455),
            (82, 7, 59.671608, 13.306963),
            (512, 5, 0.000001, 0.0),
            (20, 16, -99.211082, -12.615911),
        ]
        for (bin, frame, expRe, expIm) in golden {
            let idx = bin * spec.frameCount + frame
            XCTAssertEqual(spec.real[idx], expRe, accuracy: 1e-4, "real mismatch at (\(bin), \(frame))")
            XCTAssertEqual(spec.imag[idx], expIm, accuracy: 1e-4, "imag mismatch at (\(bin), \(frame))")
        }

        let reconstructed = SingDSP.istft(spec, targetLength: n)
        XCTAssertEqual(reconstructed.count, n)
        var maxErr: Float = 0
        for i in 0..<n {
            maxErr = max(maxErr, abs(reconstructed[i] - sig[i]))
        }
        XCTAssertLessThan(maxErr, 1e-4, "iSTFT roundtrip error \(maxErr) exceeded 1e-4")
    }

    func test_should_resampleWithZeroGroupDelay_and_cancelRoundtripBelowMinus45dB() throws {
        // scipy.special.i0(5.0)
        XCTAssertEqual(SingDSP.PolyphaseResampler.besselI0(5.0), 27.239871823604442, accuracy: 1e-12)

        for sr in [44_100.0, 48_000.0] {
            let n = Int(sr)
            let impulseIndex = n / 2

            // 1. Impulse round-trip: peak must stay at the exact same sample index (0 sample shift).
            var impulse = [Float](repeating: 0, count: n)
            impulse[impulseIndex] = 1.0
            let (downImpL, _) = try SingDSP.resampleStereo(left: impulse, right: impulse, from: sr, to: SingDSP.coreSampleRate)
            let (upImpL, _) = try SingDSP.resampleStereo(left: downImpL, right: downImpL, from: SingDSP.coreSampleRate, to: sr)
            var peakIdx = 0
            var peakVal: Float = -Float.greatestFiniteMagnitude
            for i in 0..<min(n, upImpL.count) where upImpL[i] > peakVal {
                peakVal = upImpL[i]
                peakIdx = i
            }
            XCTAssertEqual(peakIdx, impulseIndex, "Round-trip impulse shifted by \(peakIdx - impulseIndex) samples at \(sr) Hz")

            // 2. 1 kHz sine round-trip subtraction (X - RT(X)) must cancel below -45 dB.
            //    Previously AVAudioConverter Mastering left +2304 samples of delay (+2.87 dB amplification!).
            let tone: [Float] = (0..<n).map { i in
                Float(0.5 * sin(2.0 * Double.pi * 1000.0 * Double(i) / sr))
            }
            let (downL, downR) = try SingDSP.resampleStereo(left: tone, right: tone, from: sr, to: SingDSP.coreSampleRate)
            let (upL, upR) = try SingDSP.resampleStereo(left: downL, right: downR, from: SingDSP.coreSampleRate, to: sr)
            let margin = Int(sr * 0.1)
            let end = min(n, upL.count, upR.count) - margin
            var sigEnergy = 0.0
            var errEnergy = 0.0
            for i in margin..<end {
                let s = Double(tone[i])
                let dL = s - Double(upL[i])
                let dR = s - Double(upR[i])
                sigEnergy += s * s
                errEnergy += 0.5 * (dL * dL + dR * dR)
            }
            let residualDb = 10.0 * log10(max(errEnergy, 1e-18) / max(sigEnergy, 1e-18))
            XCTAssertLessThan(residualDb, -45.0, "Round-trip cancellation \(residualDb) dB at \(sr) Hz is too weak")
        }

        // 3. Hi-Res alignment: 96 kHz -> 48 kHz (outMix) and 96 kHz -> 22.05 kHz -> 48 kHz (vocFull) stay 0-sample aligned.
        let hiSr = 96_000.0
        let hiN = 48_000
        let hiImpIdx = 24_000
        var hiImpulse = [Float](repeating: 0, count: hiN)
        hiImpulse[hiImpIdx] = 1.0
        let (mix48, _) = try SingDSP.resampleStereo(left: hiImpulse, right: hiImpulse, from: hiSr, to: 48_000)
        let (core22, _) = try SingDSP.resampleStereo(left: hiImpulse, right: hiImpulse, from: hiSr, to: SingDSP.coreSampleRate)
        let (voc48, _) = try SingDSP.resampleStereo(left: core22, right: core22, from: SingDSP.coreSampleRate, to: 48_000)
        let peakMix = mix48.enumerated().max(by: { $0.element < $1.element })?.offset ?? -1
        let peakVoc = voc48.enumerated().max(by: { $0.element < $1.element })?.offset ?? -1
        XCTAssertEqual(peakMix, hiImpIdx / 2)
        XCTAssertEqual(peakVoc, peakMix, "Hi-Res outMix and vocFull must stay sample-aligned")

        // 4. Stem cache key includes pipeline version so legacy +2304-shifted cached stems are bypassed.
        let key = SingCoreMLSeparator.cacheKey(for: "song-1")
        XCTAssertTrue(key.contains(SingCoreMLSeparator.stemPipelineVersion))
        XCTAssertNotEqual(key, "local|\(SingModelAsset.version)|song-1")
    }

    // MARK: - 2. 4-channel downmixer & 20 ms gain ramp

    func test_should_mixQuadChannelsExactly_and_smoothGainOver20ms() {
        let mixer = SingQuadDownmixer(initialGain: 0.0, sampleRate: 44_100)
        let iL: [Float] = [0.1, 0.1, 0.1, 0.1]
        let iR: [Float] = [0.2, 0.2, 0.2, 0.2]
        let vL: [Float] = [0.3, 0.3, 0.3, 0.3]
        let vR: [Float] = [0.4, 0.4, 0.4, 0.4]
        var outL = [Float](repeating: 0, count: 4)
        var outR = [Float](repeating: 0, count: 4)

        // 0% vocals -> pure instrumental
        mixer.processNonInterleaved(frameCount: 4, iL: iL, iR: iR, vL: vL, vR: vR, outL: &outL, outR: &outR)
        XCTAssertEqual(outL[0], 0.1, accuracy: 1e-6)
        XCTAssertEqual(outR[0], 0.2, accuracy: 1e-6)

        // 12% default sweet spot -> I + 0.12 * V
        mixer.setVocalGain(0.12, rampSeconds: 0)
        mixer.processNonInterleaved(frameCount: 4, iL: iL, iR: iR, vL: vL, vR: vR, outL: &outL, outR: &outR)
        XCTAssertEqual(outL[0], 0.136, accuracy: 1e-6)
        XCTAssertEqual(outR[0], 0.248, accuracy: 1e-6)

        // 100% vocals -> I + V == original
        mixer.setVocalGain(1.0, rampSeconds: 0)
        mixer.processNonInterleaved(frameCount: 4, iL: iL, iR: iR, vL: vL, vR: vR, outL: &outL, outR: &outR)
        XCTAssertEqual(outL[0], 0.4, accuracy: 1e-6)
        XCTAssertEqual(outR[0], 0.6, accuracy: 1e-6)

        // 20 ms ramp at 44.1 kHz (= 882 samples) from 1.0 -> 0.12 must be monotonic & click-free
        let rampFrames = 1000
        let ones = [Float](repeating: 1.0, count: rampFrames)
        let zeros = [Float](repeating: 0.0, count: rampFrames)
        var rampOutL = [Float](repeating: 0, count: rampFrames)
        var rampOutR = [Float](repeating: 0, count: rampFrames)
        mixer.setVocalGain(0.12, rampSeconds: 0.020)
        mixer.processNonInterleaved(
            frameCount: rampFrames,
            iL: zeros, iR: zeros, vL: ones, vR: ones,
            outL: &rampOutL, outR: &rampOutR
        )
        XCTAssertEqual(rampOutL[0], 1.0, accuracy: 0.005)
        XCTAssertEqual(rampOutL[441], 0.56, accuracy: 0.01)
        XCTAssertEqual(rampOutL[900], 0.12, accuracy: 1e-5)
        for i in 1..<rampFrames {
            XCTAssertLessThanOrEqual(rampOutL[i], rampOutL[i - 1] + 1e-6)
        }
    }

    // MARK: - 3. 4-channel Quad AAC (.m4a) write & readback channel order fidelity

    func test_should_roundtrip4ChannelQuadM4A_preservingChannelOrder() async throws {
        let sr = 44_100.0
        let frames = 44_100
        func tone(freq: Double, amp: Float) -> [Float] {
            (0..<frames).map { i in Float(sin(2.0 * Double.pi * freq * Double(i) / sr)) * amp }
        }
        let instL = tone(freq: 440, amp: 0.10)
        let instR = tone(freq: 660, amp: 0.20)
        let vocL = tone(freq: 880, amp: 0.30)
        let vocR = tone(freq: 1100, amp: 0.40)

        let url = FileManager.default.temporaryDirectory.appendingPathComponent("sing-quad-test-\(UUID().uuidString).m4a")
        defer { try? FileManager.default.removeItem(at: url) }

        try await SingQuadM4AWriter.write(
            instL: instL, instR: instR, vocL: vocL, vocR: vocR, sampleRate: sr, to: url
        )

        let file = try AVAudioFile(forReading: url)
        XCTAssertEqual(file.processingFormat.channelCount, 4)
        let buf = try XCTUnwrap(AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: AVAudioFrameCount(file.length)))
        try file.read(into: buf)
        let chData = try XCTUnwrap(buf.floatChannelData)
        let start = 4096
        let end = Int(buf.frameLength) - 4096
        var peaks: [Float] = []
        for ch in 0..<4 {
            var peak: Float = 0
            for i in start..<end { peak = max(peak, abs(chData[ch][i])) }
            peaks.append(peak)
        }
        XCTAssertEqual(peaks[0], 0.10, accuracy: 0.04, "CH0 (I_L) mismatch")
        XCTAssertEqual(peaks[1], 0.20, accuracy: 0.04, "CH1 (I_R) mismatch")
        XCTAssertEqual(peaks[2], 0.30, accuracy: 0.05, "CH2 (V_L) mismatch")
        XCTAssertEqual(peaks[3], 0.40, accuracy: 0.06, "CH3 (V_R) mismatch")
    }

    // MARK: - 4. Gain curve (28 dB perceptual) & sweet-spot detent

    func test_should_mapGainCurve_and_detectSweetSpotDetent() {
        XCTAssertEqual(SingGainCurve.linearGain(forSlider: 0.0), 0.0, accuracy: 1e-6)
        XCTAssertEqual(SingGainCurve.linearGain(forSlider: SingGainCurve.defaultSlider), 0.12, accuracy: 1e-3)
        // Default 12% vocal gain sits around 1/3 (~34%) of slider travel on the 28 dB curve.
        XCTAssertEqual(SingGainCurve.defaultSlider, 0.342, accuracy: 0.01)
        XCTAssertEqual(SingGainCurve.linearGain(forSlider: 1.0), 1.0, accuracy: 1e-6)
        XCTAssertTrue(SingGainCurve.isInDetent(SingGainCurve.defaultSlider))
        XCTAssertTrue(SingGainCurve.isInDetent(SingGainCurve.position(forGain: 0.105)))
        XCTAssertFalse(SingGainCurve.isInDetent(0.0))
        XCTAssertFalse(SingGainCurve.isInDetent(0.8))

        var prev: Float = -1
        for step in 0...100 {
            let g = SingGainCurve.linearGain(forSlider: Float(step) / 100.0)
            XCTAssertGreaterThanOrEqual(g, prev)
            prev = g
        }
    }

    /// A FLAC whose last frame is cut off plays to its end, so it can be sung to; one cut in the middle can't.
    func test_should_decodeUpToTheBreak_when_aFileIsCutOffAtItsEnd() throws {
        let dir = FileManager.default.temporaryDirectory
        let whole = dir.appendingPathComponent("whole-\(UUID().uuidString).flac")
        defer { try? FileManager.default.removeItem(at: whole) }
        let sr = 48_000.0, frames = AVAudioFrameCount(sr * 5)
        let format = try XCTUnwrap(AVAudioFormat(standardFormatWithSampleRate: sr, channels: 2))
        let buffer = try XCTUnwrap(AVAudioPCMBuffer(pcmFormat: format, frameCapacity: frames))
        buffer.frameLength = frames
        for c in 0..<2 {
            let ch = try XCTUnwrap(buffer.floatChannelData)[c]
            for i in 0..<Int(frames) { ch[i] = Float.random(in: -0.5...0.5) }
        }
        try {
            let file = try AVAudioFile(forWriting: whole, settings: [AVFormatIDKey: kAudioFormatFLAC, AVSampleRateKey: sr,
                                                                    AVNumberOfChannelsKey: 2, AVLinearPCMBitDepthKey: 16])
            try file.write(from: buffer)
        }()
        let data = try Data(contentsOf: whole)
        func decode(keeping bytes: Int) throws -> Int {
            let cut = dir.appendingPathComponent("cut-\(UUID().uuidString).flac")
            defer { try? FileManager.default.removeItem(at: cut) }
            try data.prefix(bytes).write(to: cut)
            return try SingDSP.decodeFullbandStereo(url: cut).left.count
        }
        XCTAssertEqual(try decode(keeping: data.count), Int(frames))
        let short = try decode(keeping: data.count - 3_000)
        XCTAssertLessThan(short, Int(frames))
        XCTAssertGreaterThan(short, Int(sr * 4))
        XCTAssertThrowsError(try decode(keeping: data.count / 2))
    }

    func test_should_writeTheQuadFile_when_theSongsSampleRateIsLow() async throws {
        for sr in [8_000.0, 11_025, 16_000, 22_050, 32_000, 44_100, 48_000] {
            let out = SingDSP.outputSampleRate(for: sr)
            let tone = (0..<Int(out * 2)).map { Float(0.2 * sin(2.0 * Double.pi * 440.0 * Double($0) / out)) }
            let url = FileManager.default.temporaryDirectory.appendingPathComponent("sing-rate-\(UUID().uuidString).m4a")
            defer { try? FileManager.default.removeItem(at: url) }
            try await SingQuadM4AWriter.write(instL: tone, instR: tone, vocL: tone, vocR: tone, sampleRate: out, to: url)
            let quad = try AVAudioFile(forReading: url)
            XCTAssertEqual(quad.processingFormat.channelCount, 4, "\(sr)")
            XCTAssertEqual(Double(quad.length) / quad.processingFormat.sampleRate, 2, accuracy: 0.05, "\(sr)")
        }
    }

    // MARK: - 5. Source routing priority & Lyra auth URLs

    func test_should_enforceSourceRoutingPriority_and_fallbackOfflineToLocal() async {
        XCTAssertFalse(SingCoordinator.supportsSing(origin: .commercialDRM))
        XCTAssertTrue(SingCoordinator.supportsSing(origin: .navidrome(songId: "s1", localAudioURL: nil)))

        let remoteURL = URL(string: "https://lyra.example/api/v1/sing/s1/quad.m4a")!
        let localURL = URL(fileURLWithPath: "/tmp/local-s1.m4a")

        struct FakeProvider: SingStreamProvider {
            let states: [SingState]
            func prepare(songId: String, localAudioURL: URL?, tier: String?) -> AsyncStream<SingState> {
                AsyncStream { c in
                    for s in states { c.yield(s) }
                    c.finish()
                }
            }
        }

        // Commercial DRM -> unavailable
        let drmCoord = SingCoordinator(
            remoteProvider: FakeProvider(states: [.ready(source: .remoteM4a(remoteURL))]),
            localProvider: FakeProvider(states: [.ready(source: .localFile(localURL))])
        )
        var drmStates: [SingState] = []
        for await s in drmCoord.prepare(origin: .commercialDRM) { drmStates.append(s) }
        XCTAssertEqual(drmStates, [.unavailable])

        // Lyra online fails -> seamlessly falls back to local on-device provider
        let fallbackCoord = SingCoordinator(
            remoteProvider: FakeProvider(states: [.failed(.serverError("offline"))]),
            localProvider: FakeProvider(states: [.preparing(stage: .separating, etaSeconds: 5), .ready(source: .localFile(localURL))])
        )
        var fbStates: [SingState] = []
        for await s in fallbackCoord.prepare(origin: .lyra(songId: "s1", localAudioURL: localURL, serverOnline: true)) {
            fbStates.append(s)
        }
        XCTAssertEqual(fbStates.last, .ready(source: .localFile(localURL)))

        // Authenticated quad.m4a URL carries Subsonic u/t/s query parameters
        let cfg = LyraSingServerConfig(baseURL: URL(string: "https://lyra.local:4533")!, username: "51", password: "secret")
        let client = LyraSingRemoteClient(config: cfg)
        let streamURL = client.quadStreamURL(songId: "lt_42")
        let comps = streamURL.flatMap { URLComponents(url: $0, resolvingAgainstBaseURL: false) }
        XCTAssertEqual(comps?.path, "/api/v1/sing/lt_42/quad.m4a")
        let names = Set((comps?.queryItems ?? []).map(\.name))
        XCTAssertTrue(names.isSuperset(of: ["u", "t", "s", "v", "c", "f"]))
    }

    // MARK: - 6. LRU stem cache eviction

    func test_should_evictOldestStemFromLruCache_when_overLimit() async throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("sing-cache-test-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let cache = SingStemCache(directory: dir, maxBytes: 1500)

        func makeTemp(_ bytes: Int) throws -> URL {
            let u = FileManager.default.temporaryDirectory.appendingPathComponent("tmp-\(UUID().uuidString).m4a")
            try Data(repeating: 7, count: bytes).write(to: u)
            return u
        }

        _ = try await cache.store(tempFile: makeTemp(900), forKey: "song-old")
        try await Task.sleep(for: .milliseconds(25))
        _ = try await cache.store(tempFile: makeTemp(900), forKey: "song-new")

        let hitOld = await cache.hit(forKey: "song-old")
        let hitNew = await cache.hit(forKey: "song-new")
        XCTAssertNil(hitOld, "Oldest entry should have been evicted past 1500B limit")
        XCTAssertNotNil(hitNew, "Newest entry should remain cached")
    }

    // MARK: - 7. Ease-out cut-in (~0.95s) & ease-in-out cut-out (~0.75s) vocal curves

    func test_should_applyEaseOutCutIn_and_easeInOutCutOut_sampleBySample() {
        let sr = 8000.0 // 8 kHz (minimum downmixer rate) so 8000 samples == 1.0 s
        let mixer = SingQuadDownmixer(initialGain: 1.0, sampleRate: sr)
        let frames = 8000
        let zeros = [Float](repeating: 0, count: frames)
        let ones = [Float](repeating: 1, count: frames)
        var outL = [Float](repeating: 0, count: frames)
        var outR = [Float](repeating: 0, count: frames)

        // Ease-out cubic over 1.0s from 1.0 -> 0.12: at 50% (sample 3999), progress = 1 - 0.5^3 = 0.875
        // Expected gain at 50% = 1.0 + (0.12 - 1.0) * 0.875 = 0.23
        mixer.setVocalGain(0.12, rampSeconds: 1.0, curve: .easeOutCubic)
        mixer.processNonInterleaved(frameCount: frames, iL: zeros, iR: zeros, vL: ones, vR: ones, outL: &outL, outR: &outR)
        XCTAssertEqual(outL[0], 1.0, accuracy: 0.01)
        XCTAssertEqual(outL[3999], 0.23, accuracy: 0.015, "Ease-out cubic should drop faster early and settle softly")
        XCTAssertEqual(outL[7999], 0.12, accuracy: 1e-5)
        for i in 1..<frames {
            XCTAssertLessThanOrEqual(outL[i], outL[i - 1] + 1e-6, "Ease-out cut-in must be monotonically decreasing")
        }

        // Ease-in-out exit over 0.8s (6400 samples) from 0.12 -> 1.0: at 50% (sample 3199), gain == 0.56
        mixer.setVocalGain(1.0, rampSeconds: 0.8, curve: .easeInOut)
        mixer.processNonInterleaved(frameCount: frames, iL: zeros, iR: zeros, vL: ones, vR: ones, outL: &outL, outR: &outR)
        XCTAssertEqual(outL[0], 0.12, accuracy: 0.01)
        XCTAssertEqual(outL[3199], 0.56, accuracy: 0.015)
        XCTAssertEqual(outL[6399], 1.0, accuracy: 1e-5)
        XCTAssertEqual(outL[7999], 1.0, accuracy: 1e-5)
        for i in 1..<6400 {
            XCTAssertGreaterThanOrEqual(outL[i], outL[i - 1] - 1e-6, "Ease-in-out exit must be monotonically rising")
        }
    }

    // MARK: - 8. Single-gesture high-end overpull exit rule (0% clamps, >100% exits directly)

    func test_should_clampAtZero_and_exitOnSingleGestureOverpullPastMax() {
        var gesture = SingCapsuleDismissGesture(dismissThresholdPt: 28)

        // 1. Dragging arbitrarily far past 0% (left/down) clamps at 0 and NEVER dismisses, even across repeated drags.
        gesture.begin(currentLevel: 0.40)
        XCTAssertEqual(gesture.drag(deltaPt: -400, trackLength: 108), .update(level: 0, overpullProgress: 0))
        gesture.end()

        gesture.begin(currentLevel: 0.0)
        XCTAssertEqual(gesture.drag(deltaPt: -200, trackLength: 108), .update(level: 0, overpullProgress: 0))
        gesture.end()

        // 2. Single continuous drag from 0.50 past 100% (+54pt to reach 1.0, +14pt overshoot = 50% elastic pull, +30pt = dismiss!).
        gesture.begin(currentLevel: 0.50)
        XCTAssertEqual(gesture.drag(deltaPt: 54, trackLength: 108), .update(level: 1.0, overpullProgress: 0))
        XCTAssertEqual(gesture.drag(deltaPt: 68, trackLength: 108), .update(level: 1.0, overpullProgress: 0.5))
        XCTAssertEqual(gesture.drag(deltaPt: 84, trackLength: 108), .dismiss)
        gesture.end()

        // 3. Vertical absolute drag: dragging below bottom clamps at 0; dragging above top edge (y < 0) overpulls and dismisses.
        gesture.begin(currentLevel: 0.34)
        XCTAssertEqual(gesture.dragVerticalAbsolute(locationY: 260, trackHeight: 200), .update(level: 0, overpullProgress: 0))
        XCTAssertEqual(gesture.dragVerticalAbsolute(locationY: -14, trackHeight: 200), .update(level: 1.0, overpullProgress: 0.5))
        XCTAssertEqual(gesture.dragVerticalAbsolute(locationY: -30, trackHeight: 200), .dismiss)
        gesture.end()
    }

    // MARK: - 9. Session controller DRM gating & cover-menu lyrics expansion

    @MainActor
    func test_should_hideSingForCommercialDRM_and_expandLyricsFromCoverMenu() {
        let controller = SingSessionController()
        let spotifyTrack = PlayableTrack(
            id: "sp1", provider: SpotifyMapping.provider, title: "T", artist: "A", album: "Al",
            durationSec: 180, streamURL: URL(string: "https://open.spotify.com/track/sp1")!
        )
        let appleTrack = PlayableTrack(
            id: "am1", provider: AppleMusicMapping.provider, title: "T", artist: "A", album: "Al",
            durationSec: 180, streamURL: URL(string: "https://music.apple.com/song/am1")!
        )
        let subsonicTrack = PlayableTrack(
            id: "sub1", provider: "subsonic", title: "T", artist: "A", album: "Al",
            durationSec: 180, streamURL: URL(string: "https://lyra.local/rest/stream?id=sub1")!
        )

        XCTAssertFalse(controller.supportsSing(spotifyTrack))
        XCTAssertFalse(controller.supportsSing(appleTrack))
        XCTAssertTrue(controller.supportsSing(subsonicTrack))

        XCTAssertEqual(controller.pendingExpandToLyricsTick, 0)
        controller.enter(track: subsonicTrack, openLyrics: true)
        XCTAssertEqual(controller.pendingExpandToLyricsTick, 1)
        XCTAssertTrue(controller.isEnabled)
        XCTAssertEqual(controller.phase, .preparing)

        controller.exit()
        XCTAssertFalse(controller.isEnabled)
        XCTAssertEqual(controller.phase, .off)

        // Exiting at 100% (>= 0.995, right/up overpull dismiss) resets remembered level to 12% default.
        controller.enter(track: subsonicTrack)
        controller.setSliderPosition(1.0)
        XCTAssertEqual(controller.sliderPosition, 1.0, accuracy: 1e-6)
        controller.exit()
        XCTAssertEqual(controller.sliderPosition, SingGainCurve.defaultSlider, accuracy: 1e-6)

        // Exiting at 0% (via exit button) preserves pure instrumental 0%.
        controller.enter(track: subsonicTrack)
        controller.setSliderPosition(0.0)
        controller.exit()
        XCTAssertEqual(controller.sliderPosition, 0.0, accuracy: 1e-6)

        // Exiting at a custom mid level preserves user's custom level.
        controller.enter(track: subsonicTrack)
        controller.setSliderPosition(0.55)
        controller.exit()
        XCTAssertEqual(controller.sliderPosition, 0.55, accuracy: 1e-6)
    }

    // MARK: - 10. CoreML ANE + ODR (`sing_model_v1` `.mlpackage.zip`) end-to-end separation & Race-to-Idle lease

    func test_should_loadSingModelViaODR_and_separateRealAudioWithZeroStrideCorruption() async throws {
        // 1. Verify ODR provider fetches `LyraSingLite.mlpackage.zip` via tag `sing_model_v1`,
        //    verifies SHA-256, unpacks & compiles once into `SingModelStore`, and hits the fast path on reload.
        let modelStoreDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("sing-odr-store-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: modelStoreDir) }
        let modelStore = SingModelStore(baseDirectory: modelStoreDir)
        let odrProvider = SingModelODRProvider(bundle: .main, modelStore: modelStore)

        let lease = try await odrProvider.loadModel { _ in }
        XCTAssertEqual(lease.sourceDescription, "CoreML ANE+ODR (sing_model_v1)")

        let installedLease = try await odrProvider.loadModel { _ in }
        XCTAssertEqual(installedLease.sourceDescription, "CoreML ANE+ODR (sing_model_v1, installed)")
        installedLease.release()

        // 2. Synthesize a 6.0 s stereo WAV clip (44.1 kHz, >= 3 chunks) and run full `SingCoreMLSeparator` pipeline.
        let sr = 44_100.0
        let frameCount = Int(sr * 6.0)
        let wavURL = FileManager.default.temporaryDirectory.appendingPathComponent("sing-odr-test-\(UUID().uuidString).wav")
        defer { try? FileManager.default.removeItem(at: wavURL) }

        let format = try XCTUnwrap(AVAudioFormat(standardFormatWithSampleRate: sr, channels: 2))
        let pcm = try XCTUnwrap(AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(frameCount)))
        pcm.frameLength = AVAudioFrameCount(frameCount)
        let ch = try XCTUnwrap(pcm.floatChannelData)
        for i in 0..<frameCount {
            let t = Double(i) / sr
            let base = Float(0.25 * sin(2.0 * Double.pi * 220.0 * t))
            let mid = Float(0.18 * sin(2.0 * Double.pi * 660.0 * t))
            ch[0][i] = base + mid
            ch[1][i] = base - 0.5 * mid
        }
        do {
            let wavFile = try AVAudioFile(forWriting: wavURL, settings: format.settings)
            try wavFile.write(from: pcm)
        }

        let cacheDir = FileManager.default.temporaryDirectory.appendingPathComponent("sing-odr-cache-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: cacheDir) }

        let separator = SingCoreMLSeparator(
            odrProvider: odrProvider,
            modelStore: modelStore,
            stemCache: SingStemCache(directory: cacheDir, maxBytes: 50 * 1024 * 1024)
        )
        let (quadURL, metrics) = try await separator.separateToQuadM4A(
            inputURL: wavURL,
            modelLease: lease,
            cacheKey: "odr-smoke-4s"
        )

        XCTAssertGreaterThan(metrics.chunkCount, 0)
        XCTAssertLessThan(metrics.meanChunkMs, 2000.0, "Single chunk should run well under speed-gate threshold")

        let quadFile = try AVAudioFile(forReading: quadURL)
        XCTAssertEqual(quadFile.processingFormat.channelCount, 4)
        let outBuf = try XCTUnwrap(AVAudioPCMBuffer(pcmFormat: quadFile.processingFormat, frameCapacity: AVAudioFrameCount(quadFile.length)))
        try quadFile.read(into: outBuf)
        let outCh = try XCTUnwrap(outBuf.floatChannelData)
        let n = Int(outBuf.frameLength)
        XCTAssertGreaterThan(n, frameCount - 8192)
        for c in 0..<4 {
            for i in stride(from: 0, to: n, by: 64) {
                XCTAssertTrue(outCh[c][i].isFinite, "Non-finite output sample on channel \(c) at \(i)")
            }
        }
    }

    // MARK: - 12. Hi-Res (> 48 kHz) AAC output sample-rate capping

    func test_should_capHiResOutputSampleRateForAAC_and_separate96kHzAudioCleanly() async throws {
        XCTAssertEqual(SingDSP.outputSampleRate(for: 44_100), 44_100)
        XCTAssertEqual(SingDSP.outputSampleRate(for: 48_000), 48_000)
        XCTAssertEqual(SingDSP.outputSampleRate(for: 88_200), 44_100)
        XCTAssertEqual(SingDSP.outputSampleRate(for: 96_000), 48_000)
        XCTAssertEqual(SingDSP.outputSampleRate(for: 176_400), 44_100)
        XCTAssertEqual(SingDSP.outputSampleRate(for: 192_000), 48_000)

        let modelStoreDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("sing-hires-store-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: modelStoreDir) }
        let modelStore = SingModelStore(baseDirectory: modelStoreDir)
        let odrProvider = SingModelODRProvider(bundle: .main, modelStore: modelStore)
        let lease = try await odrProvider.loadModel { _ in }

        let sr = 96_000.0
        let frameCount = Int(sr * 2.0)
        let wavURL = FileManager.default.temporaryDirectory.appendingPathComponent("sing-96k-\(UUID().uuidString).wav")
        defer { try? FileManager.default.removeItem(at: wavURL) }

        let format = try XCTUnwrap(AVAudioFormat(standardFormatWithSampleRate: sr, channels: 2))
        let pcm = try XCTUnwrap(AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(frameCount)))
        pcm.frameLength = AVAudioFrameCount(frameCount)
        let ch = try XCTUnwrap(pcm.floatChannelData)
        for i in 0..<frameCount {
            let t = Double(i) / sr
            ch[0][i] = Float(0.25 * sin(2.0 * Double.pi * 440.0 * t))
            ch[1][i] = Float(0.25 * cos(2.0 * Double.pi * 440.0 * t))
        }
        do {
            let wavFile = try AVAudioFile(forWriting: wavURL, settings: format.settings)
            try wavFile.write(from: pcm)
        }

        let cacheDir = FileManager.default.temporaryDirectory.appendingPathComponent("sing-96k-cache-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: cacheDir) }
        let separator = SingCoreMLSeparator(
            odrProvider: odrProvider,
            modelStore: modelStore,
            stemCache: SingStemCache(directory: cacheDir, maxBytes: 50 * 1024 * 1024)
        )
        let (quadURL, _) = try await separator.separateToQuadM4A(
            inputURL: wavURL,
            modelLease: lease,
            cacheKey: "hires-96k"
        )
        let quadFile = try AVAudioFile(forReading: quadURL)
        XCTAssertEqual(quadFile.processingFormat.channelCount, 4)
        XCTAssertEqual(quadFile.processingFormat.sampleRate, 48_000, accuracy: 1.0)
    }

    // MARK: - 13. Real MTAudioProcessingTap 4-channel Quad playback & vocal suppression

    func test_should_receive4ChannelsInAudioTap_and_suppressVocalsWhenGainIsZero() async throws {
        let sr = 44_100.0
        let frames = 44_100
        let instL: [Float] = (0..<frames).map { i in Float(0.22 * sin(2.0 * Double.pi * 220.0 * Double(i) / sr)) }
        let instR: [Float] = (0..<frames).map { i in Float(0.22 * sin(2.0 * Double.pi * 220.0 * Double(i) / sr)) }
        let vocL: [Float] = (0..<frames).map { i in Float(0.55 * sin(2.0 * Double.pi * 1200.0 * Double(i) / sr)) }
        let vocR: [Float] = (0..<frames).map { i in Float(0.55 * sin(2.0 * Double.pi * 1200.0 * Double(i) / sr)) }

        let quadURL = FileManager.default.temporaryDirectory.appendingPathComponent("sing-tap-test-\(UUID().uuidString).m4a")
        defer { try? FileManager.default.removeItem(at: quadURL) }
        try await SingQuadM4AWriter.write(
            instL: instL, instR: instR, vocL: vocL, vocR: vocR, sampleRate: sr, to: quadURL
        )

        let asset = AVURLAsset(url: quadURL)
        let tracks = try await asset.loadTracks(withMediaType: .audio)
        let track = try XCTUnwrap(tracks.first)

        let mixer = SingQuadDownmixer(initialGain: 0.0, sampleRate: sr)
        let observedChannels = OSAllocatedUnfairLock(initialState: 0)
        let mix = try XCTUnwrap(SingQuadAudioTap.makeAudioMix(for: track, mixer: mixer) { ch, _, _ in
            observedChannels.withLock { $0 = ch }
        })

        let reader = try AVAssetReader(asset: asset)
        let outputSettings: [String: Any] = [
            AVFormatIDKey: kAudioFormatLinearPCM,
            AVLinearPCMBitDepthKey: 32,
            AVLinearPCMIsFloatKey: true,
            AVLinearPCMIsNonInterleaved: false,
            AVNumberOfChannelsKey: 2,
        ]
        let output = AVAssetReaderAudioMixOutput(audioTracks: [track], audioSettings: outputSettings)
        output.audioMix = mix
        XCTAssertTrue(reader.canAdd(output))
        reader.add(output)
        XCTAssertTrue(reader.startReading())

        var rendered: [Float] = []
        while let sb = output.copyNextSampleBuffer() {
            guard let block = CMSampleBufferGetDataBuffer(sb) else { continue }
            var length = 0
            var ptr: UnsafeMutablePointer<Int8>?
            guard CMBlockBufferGetDataPointer(block, atOffset: 0, lengthAtOffsetOut: nil, totalLengthOut: &length, dataPointerOut: &ptr) == noErr,
                  let ptr else { continue }
            let count = length / MemoryLayout<Float>.size
            let floats = UnsafeBufferPointer(start: UnsafeRawPointer(ptr).assumingMemoryBound(to: Float.self), count: count)
            rendered.append(contentsOf: floats)
        }
        XCTAssertEqual(reader.status, .completed)
        XCTAssertEqual(observedChannels.withLock { $0 }, 4, "MTAudioProcessingTap MUST receive 4 channels (not downmixed stereo)")

        // Check mid-clip stereo peak: with vocal gain == 0.0, 0.55 vocal is completely silenced and peak stays near 0.22 (inst only).
        let midStart = rendered.count / 4
        let midEnd = (rendered.count * 3) / 4
        var peak: Float = 0
        for i in midStart..<midEnd {
            peak = max(peak, abs(rendered[i]))
        }
        XCTAssertGreaterThan(peak, 0.14, "Instrumental signal should remain audible")
        XCTAssertLessThan(peak, 0.34, "Vocal signal (0.55 amplitude) must be suppressed when gain == 0")
    }

    // MARK: - 14. ODR hard timeout & cancellation never hang even if daemon callback never fires

    func test_should_exitODRTimeoutAndCancelImmediately_evenIfCallbackNeverFires() async {
        // 1. Timeout must return promptly even when the underlying callback never calls `finish`.
        let cancelledOnTimeout = OSAllocatedUnfairLock(initialState: false)
        let t0 = CFAbsoluteTimeGetCurrent()
        do {
            try await SingModelODRProvider.runWithHardTimeout(
                seconds: 0.12,
                timeoutError: SingModelODRProvider.ODRError.timedOut(tag: "sing_model_v1", seconds: 1),
                onCancelOrTimeout: { cancelledOnTimeout.withLock { $0 = true } },
                start: { _ in /* intentionally never call finish */ }
            )
            XCTFail("Expected timeout error")
        } catch SingModelODRProvider.ODRError.timedOut {
            let elapsed = CFAbsoluteTimeGetCurrent() - t0
            XCTAssertLessThan(elapsed, 1.0, "Hard timeout should return immediately without waiting for hung daemon")
            XCTAssertTrue(cancelledOnTimeout.withLock { $0 })
        } catch {
            XCTFail("Unexpected error: \(error)")
        }

        // 2. Task cancellation must also escape immediately even when callback never fires.
        let cancelledOnTaskCancel = OSAllocatedUnfairLock(initialState: false)
        let t1 = CFAbsoluteTimeGetCurrent()
        let task = Task {
            try await SingModelODRProvider.runWithHardTimeout(
                seconds: 30,
                timeoutError: SingModelODRProvider.ODRError.timedOut(tag: "sing_model_v1", seconds: 30),
                onCancelOrTimeout: { cancelledOnTaskCancel.withLock { $0 = true } },
                start: { _ in /* intentionally never call finish */ }
            )
        }
        try? await Task.sleep(for: .milliseconds(40))
        task.cancel()
        do {
            try await task.value
            XCTFail("Expected CancellationError")
        } catch is CancellationError {
            let elapsed = CFAbsoluteTimeGetCurrent() - t1
            XCTAssertLessThan(elapsed, 1.0, "Task cancellation should escape immediately without hanging")
            XCTAssertTrue(cancelledOnTaskCancel.withLock { $0 })
        } catch {
            XCTFail("Unexpected error: \(error)")
        }
    }

    // MARK: - 15. Yoin Labs SingModelStore size reporting & removal

    func test_should_reportInstalledSize_and_removeCompiledModelCleanly() async throws {
        let storeDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("sing-labs-store-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: storeDir) }

        let store = SingModelStore(baseDirectory: storeDir)
        let sizeBefore = await store.installedSizeBytes()
        XCTAssertNil(sizeBefore)

        let odrProvider = SingModelODRProvider(bundle: .main, modelStore: store)
        let lease = try await odrProvider.loadModel { _ in }
        lease.release()

        let installedBytes = await store.installedSizeBytes()
        XCTAssertNotNil(installedBytes)
        XCTAssertGreaterThan(installedBytes ?? 0, 1_000_000, "Compiled LyraSingLite.mlmodelc should report > 1 MB on disk")

        try await store.removeInstalledModel()
        let installedAfter = await store.isInstalled
        let sizeAfter = await store.installedSizeBytes()
        XCTAssertFalse(installedAfter)
        XCTAssertNil(sizeAfter)
    }

    // MARK: - 11. Sing UI Motion Geometry (A + 1)

    func testSingMotionGeometryEndpointsAndMirrorSymmetry() {
        let atZero = SingMotionGeometry.interpolateMicToHeart(0)
        XCTAssertEqual(atZero, SingMotionGeometry.micCapsuleClosed)

        let atOne = SingMotionGeometry.interpolateMicToHeart(1)
        XCTAssertEqual(atOne, SingMotionGeometry.heartClosed)

        for t: CGFloat in [-0.08, 0, 0.25, 0.5, 0.75, 1.0, 1.08] {
            let c = SingMotionGeometry.interpolateMicToHeart(t)
            XCTAssertEqual(c.mx, 12, accuracy: 1e-4)
            XCTAssertEqual(c.segs.count, 6)
            for i in 0..<3 {
                let left = c.segs[i]
                let right = c.segs[5 - i]
                let leftStartX = i == 0 ? c.mx : c.segs[i - 1].x
                let leftStartY = i == 0 ? c.my : c.segs[i - 1].y
                XCTAssertEqual(24 - leftStartX, right.x, accuracy: 1e-3)
                XCTAssertEqual(leftStartY, right.y, accuracy: 1e-3)
                XCTAssertEqual(24 - left.c1x, right.c2x, accuracy: 1e-3)
                XCTAssertEqual(left.c1y, right.c2y, accuracy: 1e-3)
                XCTAssertEqual(24 - left.c2x, right.c1x, accuracy: 1e-3)
                XCTAssertEqual(left.c2y, right.c1y, accuracy: 1e-3)
            }
        }
    }

    func testSingMotionPrepBeatsEndAtRestingMicPose() {
        XCTAssertEqual(SingMotionGeometry.prepBeats.count, 4)
        XCTAssertEqual(SingMotionGeometry.prepBeats.last?.split ?? -1, 0, accuracy: 1e-4)
        for beat in SingMotionGeometry.prepBeats {
            XCTAssertTrue((200...400).contains(beat.holdMs))
        }
    }
}
