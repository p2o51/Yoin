import AVFAudio
import ShazamKit
import XCTest
@testable import Yoin

/// 听歌识曲 (Android #488, InboxViewModelRecognitionTest): the listen's states, the quiet hint, adding the song.
@MainActor
final class InboxRecognizeTests: XCTestCase {
    private final class ScriptedRecognizer: SongRecognizer {
        var events: [RecognitionEvent]
        var listens = 0
        init(_ events: [RecognitionEvent]) { self.events = events }
        func listen() -> AsyncStream<RecognitionEvent> {
            listens += 1
            let events = events
            return AsyncStream { c in
                events.forEach { c.yield($0) }
                c.finish()
            }
        }
    }

    private func settle() async {
        for _ in 0..<10 { await Task.yield() }
        try? await Task.sleep(for: .milliseconds(30))
    }

    private let song = RecognizedSong(title: "Get Lucky", artist: "Daft Punk", album: "Random Access Memories",
                                      isrc: "USQX91300108", artworkURL: URL(string: "https://example.com/c.jpg"))

    func test_should_findTheSong_andAddItAsARecognizedEntry() async {
        let model = InboxRecognizeModel(recognizer: ScriptedRecognizer([.level(0.4), .result(song)]))
        model.permission = { .granted }
        model.begin()
        await settle()
        XCTAssertEqual(model.state, .found(song))
        XCTAssertEqual(model.foundSerial, 1)
        let store = InboxStore(fileURL: nil, entitlement: InboxEntitlement(
            defaults: UserDefaults(suiteName: "rec-\(UUID().uuidString)")!, mode: .cap10))
        let coordinator = InboxCoordinator(store: store)
        coordinator.accounts = { [] }
        coordinator.add(InboxRecognizeModel.draft(song))
        let entry = store.items.first?.entry
        XCTAssertEqual(entry?.title, "Get Lucky")
        XCTAssertEqual(entry?.origin, .recognized)
        XCTAssertEqual(entry?.isrc, "USQX91300108")
        XCTAssertEqual(entry?.kind, .song)
    }

    func test_should_sayNoMatch_andListenAgainOnRetry() async {
        let recognizer = ScriptedRecognizer([.result(nil)])
        let model = InboxRecognizeModel(recognizer: recognizer)
        model.permission = { .granted }
        model.begin()
        await settle()
        XCTAssertEqual(model.state, .noMatch)
        model.retry()
        await settle()
        XCTAssertEqual(recognizer.listens, 2)
    }

    func test_should_askFirst_thenListen_orSayDenied() async {
        let model = InboxRecognizeModel(recognizer: ScriptedRecognizer([.result(nil)]))
        model.permission = { .undetermined }
        model.begin()
        XCTAssertEqual(model.state, .rationale, "Yoin says why before the system prompt")
        model.requestPermission = { false }
        await model.allowMicrophone()
        XCTAssertEqual(model.state, .denied)
        model.permission = { .denied }
        model.begin()
        XCTAssertEqual(model.state, .denied)
    }

    func test_should_showFailures() async {
        let model = InboxRecognizeModel(recognizer: ScriptedRecognizer([.failure(.network)]))
        model.permission = { .granted }
        model.begin()
        await settle()
        XCTAssertEqual(model.state, .failed(.network))
        XCTAssertEqual(InboxRecognizeCopy.failure(.network), InboxRecognizeCopy.failedNetwork)
    }

    func test_should_hintTheRoomIsQuiet_afterSilence() async {
        var clock = Date(timeIntervalSince1970: 1_000)
        let quiet = (0..<10).map { _ in RecognitionEvent.level(0.01) }
        let recognizer = ScriptedRecognizer(quiet)
        let model = InboxRecognizeModel(recognizer: recognizer)
        model.permission = { .granted }
        model.now = { clock.addTimeInterval(0.5); return clock }
        model.begin()
        await settle()
        XCTAssertTrue(model.quiet, "5 s of silence")
        // A loud moment clears it.
        recognizer.events = [.level(0.01), .level(0.5)]
        model.retry()
        await settle()
        XCTAssertFalse(model.quiet)
    }

    func test_should_mapTheLevel_fromSilenceToLoud() {
        XCTAssertEqual(SongRecognition.level(rms: 0), 0)
        XCTAssertEqual(SongRecognition.level(rms: pow(10, -60 / 20)), 0, "under −50 dB is silence")
        XCTAssertEqual(SongRecognition.level(rms: pow(10, -30 / 20)), 0.5, accuracy: 0.001)
        XCTAssertEqual(SongRecognition.level(rms: 1), 1)
    }

    func test_should_layTheCoverOnTheFieldsLattice() {
        let made = CoverCell.cells(nil, side: 150, pitch: 6, sheet: CGSize(width: 400, height: 800))
        XCTAssertGreaterThan(made.cells.count, 600)
        XCTAssertTrue(made.cells.allSatisfy { $0.u >= -0.02 && $0.u <= 1.02 && $0.v <= 1.02 })
        XCTAssertNil(made.average, "no picture: the backdrop takes the theme's colour")
    }

    // MARK: Errors (ShazamKit's matchAttemptFailed is a network failure only when its cause is)

    func test_should_sayCouldntConnect_onlyForANetworkCause() {
        let url = NSError(domain: NSURLErrorDomain, code: NSURLErrorNotConnectedToInternet)
        let network = NSError(domain: SHErrorDomain, code: SHError.Code.matchAttemptFailed.rawValue,
                              userInfo: [NSUnderlyingErrorKey: url])
        XCTAssertEqual(ShazamKitRecognizer.failure(network), .network)
        // The App Service not enabled for the App ID answers matchAttemptFailed with no network cause.
        let service = NSError(domain: SHErrorDomain, code: SHError.Code.matchAttemptFailed.rawValue)
        XCTAssertEqual(ShazamKitRecognizer.failure(service), .unavailable)
        XCTAssertEqual(ShazamKitRecognizer.failure(NSError(domain: "other", code: 1)), .unavailable)
    }

    // MARK: Audio tap isolation (AVFAudio invokes AVAudioNodeTapBlock on RealtimeMessenger.mServiceQueue)

    func test_should_runAudioTapOnBackgroundQueue_withoutMainActorIsolationTrap() async throws {
        let format = try XCTUnwrap(AVAudioFormat(standardFormatWithSampleRate: 48_000, channels: 1))
        let buffer = try XCTUnwrap(AVAudioPCMBuffer(pcmFormat: format, frameCapacity: 2048))
        buffer.frameLength = 2048
        let channel = try XCTUnwrap(buffer.floatChannelData?[0])
        for i in 0..<Int(buffer.frameLength) { channel[i] = 0.25 }
        let time = AVAudioTime(sampleTime: 0, atRate: 48_000)

        let levels = AsyncStream<Float>.makeStream(bufferingPolicy: .bufferingNewest(1))
        let session = SHSession()
        let tap = ShazamKitRecognizer.makeAudioTapBlock(session: session, levels: levels.continuation)

        // Transfer the non-Sendable AVAudioNodeTapBlock + buffer to a background serial queue matching
        // AVFAudio's RealtimeMessenger.mServiceQueue without wrapping it in a @MainActor closure. If
        // `makeAudioTapBlock` inherited @MainActor, invoking `tap` here would immediately trap in
        // `_swift_task_checkIsolatedSwift`.
        final class TapCall: @unchecked Sendable {
            let tap: AVAudioNodeTapBlock
            let buffer: AVAudioPCMBuffer
            let time: AVAudioTime
            init(tap: @escaping AVAudioNodeTapBlock, buffer: AVAudioPCMBuffer, time: AVAudioTime) {
                self.tap = tap
                self.buffer = buffer
                self.time = time
            }
            nonisolated func invoke() { tap(buffer, time) }
        }
        let call = TapCall(tap: tap, buffer: buffer, time: time)
        let audioQueue = DispatchQueue(label: "RealtimeMessenger.mServiceQueue.test")
        await withCheckedContinuation { (done: CheckedContinuation<Void, Never>) in
            audioQueue.async {
                XCTAssertFalse(Thread.isMainThread)
                call.invoke()
                done.resume()
            }
        }
        levels.continuation.finish()

        var rmsValues: [Float] = []
        for await rms in levels.stream { rmsValues.append(rms) }
        XCTAssertEqual(rmsValues.count, 1)
        XCTAssertEqual(rmsValues[0], 0.25, accuracy: 0.0001)
    }

    // MARK: The field (YOI-67: alternating diagonal caustic ribbons with generous negative space)

    func test_should_keepGenerousNegativeSpace_andSweepAcrossTheSheet() {
        let w = 400.0, h = 480.0
        func litFraction(at time: Double) -> Double {
            var lit = 0, total = 0
            for xi in 0..<25 {
                for yi in 0..<30 {
                    let x = (Double(xi) + 0.5) * w / 25
                    let y = (Double(yi) + 0.5) * h / 30
                    if RecognizeField.wave(x: x, y: y, width: w, height: h, time: time) > 0.16 { lit += 1 }
                    total += 1
                }
            }
            return Double(lit) / Double(total)
        }
        let initial = litFraction(at: 0)
        XCTAssertGreaterThan(initial, 0.12, "initial/reduced-motion frame shows a live ribbon")
        XCTAssertLessThan(initial, 0.65, "generous calm negative space around the ribbon")
        // Center brightness shifts as the ribbon glides across the cycle.
        let c0 = RecognizeField.wave(x: w * 0.5, y: h * 0.5, width: w, height: h, time: 0)
        let cMid = RecognizeField.wave(x: w * 0.5, y: h * 0.5, width: w, height: h, time: 1.8)
        XCTAssertNotEqual(c0, cMid, accuracy: 0.1)
    }

    func test_should_bloomSlightly_whenMicrophoneLevelRises() {
        let quiet = RecognizeField.wave(x: 200, y: 240, width: 400, height: 480, time: 0.3, level: 0)
        let loud = RecognizeField.wave(x: 200, y: 240, width: 400, height: 480, time: 0.3, level: 1)
        XCTAssertGreaterThanOrEqual(loud, quiet)
    }

    func test_should_pullLuminosityInward_andClearEdgesDuringGather() {
        let center = CGPoint(x: 200, y: 200)
        let centerMid = RecognizeField.wave(x: 200, y: 200, width: 400, height: 480, time: 0.6, center: center, gather: 0.5)
        let cornerLate = RecognizeField.wave(x: 18, y: 460, width: 400, height: 480, time: 0.6, center: center, gather: 0.75)
        XCTAssertGreaterThan(centerMid, 0.35, "converging wave pools around the cover")
        XCTAssertLessThan(cornerLate, 0.08, "outer corners clear as dots migrate inward")
    }
}
