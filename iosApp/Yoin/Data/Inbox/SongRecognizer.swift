import AVFAudio
import Foundation
import ShazamKit
import os

/// 听歌识曲 for the Inbox (Android #488, YOI-8): what was heard, and the recognizer behind it.
struct RecognizedSong: Equatable, Sendable {
    var title: String
    var artist: String
    var album: String? = nil
    var isrc: String? = nil
    var artworkURL: URL? = nil
    var appleMusicID: String? = nil
}

/// Why a listen stopped without a song (Android RecognitionError).
enum RecognitionError: Error, Equatable, Sendable {
    case network
    case microphone
    case permissionMissing
    /// ShazamKit isn't available to this build (no ShazamKit App Service on the App ID, an unsupported device).
    case unavailable
}

/// One listen's events, in order: levels while it listens, then one result (a song, or nil for no match) or a failure.
enum RecognitionEvent: Equatable, Sendable {
    /// The microphone's level, 0…1 (nil: the recognizer can't tell; the mark breathes on its own).
    case level(Float?)
    case result(RecognizedSong?)
    case failure(RecognitionError)
}

@MainActor
protocol SongRecognizer: AnyObject {
    /// Listens for up to [maxListen] (the first match stops it). Cancelling the stream stops the microphone.
    func listen() -> AsyncStream<RecognitionEvent>
}

enum SongRecognition {
    /// Android `SongRecognizer.MAX_LISTEN_MS`: 12 s.
    static let maxListen: Duration = .seconds(12)
    /// The level under which the room counts as quiet, and how long it must stay so before the hint (Android ~4.5 s).
    static let quietLevel: Float = 0.06
    static let quietAfter: TimeInterval = 4.5

    /// The level (0…1) of a buffer's RMS in dBFS, from −50 dB (silence) to −10 dB (loud), as Android maps it.
    nonisolated static func level(rms: Float) -> Float {
        guard rms > 0 else { return 0 }
        let db = 20 * log10(rms)
        return min(1, max(0, (db + 50) / 40))
    }

    /// The recognizer the app uses: the demo one under `-recognizeDemo found|nomatch|quiet|fail` in a debug build,
    /// else ShazamKit.
    @MainActor static func make() -> SongRecognizer {
        #if DEBUG
        if let demo = UserDefaults.standard.string(forKey: "recognizeDemo") { return DemoSongRecognizer(script: demo) }
        #endif
        return ShazamKitRecognizer()
    }
}

/// ShazamKit's streaming match (Android's ShazamKit `StreamingSession`): the microphone through AVAudioEngine, its
/// buffers handed to an `SHSession`, the level read off the same buffers. ShazamKit sends Apple only an audio
/// signature made on the device, never the audio, and nothing is kept. Needs the ShazamKit App Service on the App ID
/// (Apple Developer portal) for matches to come back; without it the session answers with an error, shown as
/// "not available".
@MainActor
final class ShazamKitRecognizer: SongRecognizer {
    private let log = Logger(subsystem: "com.gpo.yoin", category: "recognize")

    func listen() -> AsyncStream<RecognitionEvent> {
        let log = log
        return AsyncStream { continuation in
            let task = Task {
                await Self.run(continuation, log: log)
                continuation.finish()
            }
            continuation.onTermination = { _ in task.cancel() }
        }
    }

    /// Runs microphone capture and ShazamKit matching off `@MainActor`. `AVAudioNodeTapBlock` is
    /// `NS_SWIFT_NONSENDABLE`, so a tap closure formed inside a `@MainActor` method inherits main-actor isolation
    /// and traps in `_swift_task_checkIsolatedSwift` when `AVFAudio` delivers buffers on
    /// `RealtimeMessenger.mServiceQueue`.
    private nonisolated static func run(_ out: AsyncStream<RecognitionEvent>.Continuation, log: Logger) async {
        guard AVAudioApplication.shared.recordPermission == .granted else { out.yield(.failure(.permissionMissing)); return }
        let audio = AVAudioSession.sharedInstance()
        let before = (audio.category, audio.mode, audio.categoryOptions)
        // Beside whatever plays (Yoin's own player included): mixed, never interrupting it.
        do {
            try audio.setCategory(.playAndRecord, mode: .default, options: [.mixWithOthers, .defaultToSpeaker, .allowBluetoothA2DP])
            try audio.setActive(true)
        } catch {
            log.error("audio session: \(error.localizedDescription, privacy: .public)")
            out.yield(.failure(.microphone))
            return
        }
        defer { try? audio.setCategory(before.0, mode: before.1, options: before.2) }

        let engine = AVAudioEngine()
        let session = SHSession()
        let results = session.results
        let input = engine.inputNode
        let format = input.outputFormat(forBus: 0)
        guard format.sampleRate > 0, format.channelCount > 0 else { out.yield(.failure(.microphone)); return }
        let levels = AsyncStream<Float>.makeStream(bufferingPolicy: .bufferingNewest(1))
        let tapBlock = makeAudioTapBlock(session: session, levels: levels.continuation)
        input.installTap(onBus: 0, bufferSize: 2048, format: format, block: tapBlock)
        defer {
            input.removeTap(onBus: 0)
            engine.stop()
            levels.continuation.finish()
        }
        // Listening for the session's answers before the first buffer reaches it, so none is missed.
        let answerTask = Task { await Self.firstAnswer(results) }
        do { try engine.start() } catch {
            answerTask.cancel()
            log.error("engine: \(error.localizedDescription, privacy: .public)")
            out.yield(.failure(.microphone))
            return
        }
        let levelTask = Task {
            for await rms in levels.stream { out.yield(.level(SongRecognition.level(rms: rms))) }
        }
        defer { levelTask.cancel() }
        // The first match or error, or no match after [maxListen].
        let timer = Task {
            try? await Task.sleep(for: SongRecognition.maxListen)
            answerTask.cancel()
        }
        let answer = await withTaskCancellationHandler {
            await answerTask.value ?? .result(nil)
        } onCancel: {
            answerTask.cancel()
        }
        timer.cancel()
        if !Task.isCancelled { out.yield(answer) }
    }

    /// Builds the `AVAudioNodeTapBlock` outside `@MainActor` so `AVFAudio` can invoke it on
    /// `RealtimeMessenger.mServiceQueue` without tripping a Swift 6 actor-isolation trap.
    nonisolated static func makeAudioTapBlock(
        session: SHSession,
        levels: AsyncStream<Float>.Continuation
    ) -> AVAudioNodeTapBlock {
        { buffer, time in
            session.matchStreamingBuffer(buffer, at: time)
            levels.yield(Self.rms(buffer))
        }
    }

    /// The session's first match, or its first error that isn't "no match yet".
    private nonisolated static func firstAnswer(_ results: SHSession.Results) async -> RecognitionEvent? {
        for await result in results {
            switch result {
            case .match(let match):
                guard let item = match.mediaItems.first else { continue }
                return .result(RecognizedSong(title: item.title ?? "", artist: item.artist ?? "",
                                              album: nil, isrc: item.isrc, artworkURL: item.artworkURL,
                                              appleMusicID: item.appleMusicID))
            case .noMatch:
                continue
            case .error(let error, _):
                return .failure(failure(error))
            @unknown default:
                continue
            }
        }
        return nil
    }

    /// A session error as the sheet says it: a match attempt that failed on the network (its underlying error in
    /// NSURLErrorDomain) is "Couldn't connect"; any other, including `matchAttemptFailed` without a network cause
    /// (the ShazamKit App Service not enabled for the App ID answers so), is "not available".
    nonisolated static func failure(_ error: Error) -> RecognitionError {
        let ns = error as NSError
        if ns.domain == SHErrorDomain, ns.code == SHError.Code.matchAttemptFailed.rawValue,
           let underlying = ns.userInfo[NSUnderlyingErrorKey] as? NSError, underlying.domain == NSURLErrorDomain {
            return .network
        }
        return .unavailable
    }

    nonisolated private static func rms(_ buffer: AVAudioPCMBuffer) -> Float {
        guard let data = buffer.floatChannelData?[0], buffer.frameLength > 0 else { return 0 }
        let n = Int(buffer.frameLength)
        var sum: Float = 0
        for i in 0..<n { sum += data[i] * data[i] }
        return (sum / Float(n)).squareRoot()
    }
}

#if DEBUG
/// The simulator has no music to hear: `-recognizeDemo found|nomatch|quiet|fail|network` plays a listen out with a
/// made-up level (a song, then a match after ~4 s; `quiet` stays silent long enough for the hint).
@MainActor
final class DemoSongRecognizer: SongRecognizer {
    let script: String
    init(script: String) { self.script = script }

    func listen() -> AsyncStream<RecognitionEvent> {
        let script = script
        return AsyncStream { continuation in
            let task = Task { @MainActor in
                let start = Date()
                let length: TimeInterval = script == "quiet" ? 7 : 4
                while Date().timeIntervalSince(start) < length, !Task.isCancelled {
                    let t = Date().timeIntervalSince(start)
                    let level: Float = script == "quiet" ? 0.01 : Float(0.45 + 0.35 * sin(t * 5.3) * sin(t * 1.7))
                    continuation.yield(.level(max(0, level)))
                    try? await Task.sleep(for: .milliseconds(50))
                }
                guard !Task.isCancelled else { return continuation.finish() }
                switch script {
                case "nomatch", "quiet": continuation.yield(.result(nil))
                case "fail": continuation.yield(.failure(.unavailable))
                case "network": continuation.yield(.failure(.network))
                default:
                    continuation.yield(.result(RecognizedSong(
                        title: "Get Lucky", artist: "Daft Punk", album: "Random Access Memories", isrc: "USQX91300108",
                        artworkURL: URL(string: "https://i.scdn.co/image/ab67616d0000b2739b9b36b0e22870b9f542d937"))))
                }
                continuation.finish()
            }
            continuation.onTermination = { _ in task.cancel() }
        }
    }
}
#endif
