import AVFAudio
import SwiftUI
import UIKit

/*
 * 听歌识曲 (Android #488, YOI-8): one listen, its words, and the maths of its field. The add panel draws it
 * (Add/InboxListenStage.swift). Nothing is added until 加入收件箱; closing the panel stops listening.
 */

/// One identify session (Android InboxRecognizeState + the view model's recognition part).
@MainActor
@Observable
final class InboxRecognizeModel {
    @ObservationIgnored private let _$observationRegistrar = StoreFirst()
    enum State: Equatable {
        /// Before the system prompt: why Yoin wants the microphone.
        case rationale
        /// The microphone was refused (only Settings can turn it on now).
        case denied
        case listening
        case found(RecognizedSong)
        case noMatch
        case failed(RecognitionError)
    }

    private(set) var state: State = .listening
    /// The microphone's level, 0…1, and whether the recognizer can tell it at all.
    private(set) var level: Float = 0
    private(set) var levelKnown = false
    /// The room has been quiet for a while: "Can't hear much".
    private(set) var quiet = false
    /// Bumps once per listen that ends in a song (the found haptic, the gather).
    private(set) var foundSerial = 0

    @ObservationIgnored private let recognizer: SongRecognizer
    @ObservationIgnored private var task: Task<Void, Never>?
    @ObservationIgnored var permission: () -> AVAudioApplication.recordPermission = { AVAudioApplication.shared.recordPermission }
    @ObservationIgnored var requestPermission: () async -> Bool = { await AVAudioApplication.requestRecordPermission() }
    @ObservationIgnored var now: () -> Date = Date.init

    init(recognizer: SongRecognizer = SongRecognition.make()) {
        self.recognizer = recognizer
    }

    /// The panel opened 听歌识曲: straight to listening when the microphone is allowed, else the rationale first.
    func begin() {
        #if DEBUG
        if let demo = UserDefaults.standard.string(forKey: "recognizeDemo") {
            if demo == "denied" { state = .denied; return }
            if demo == "rationale" { state = .rationale; return }
            return listen()
        }
        #endif
        switch permission() {
        case .granted: listen()
        case .denied: state = .denied
        default: state = .rationale
        }
    }

    /// Continue on the rationale: the system prompt, then listening (or the denied page).
    func allowMicrophone() async {
        if await requestPermission() { listen() } else { state = .denied }
    }

    func retry() { listen() }

    func stop() {
        task?.cancel()
        task = nil
    }

    func listen() {
        stop()
        state = .listening
        level = 0
        levelKnown = false
        quiet = false
        let started = now()
        task = Task { [weak self] in
            guard let self else { return }
            var lastLoud = started
            for await event in recognizer.listen() {
                guard !Task.isCancelled else { return }
                switch event {
                case .level(let value):
                    levelKnown = value != nil
                    level = value ?? 0
                    if (value ?? 1) > SongRecognition.quietLevel { lastLoud = now() }
                    let quietNow = levelKnown && now().timeIntervalSince(lastLoud) >= SongRecognition.quietAfter
                    if quietNow != quiet { withAnimation(Yoin.effects) { quiet = quietNow } }
                case .result(let song?):
                    foundSerial += 1
                    state = .found(song)
                case .result(nil):
                    state = .noMatch
                case .failure(.permissionMissing):
                    state = .denied
                case .failure(let error):
                    state = .failed(error)
                }
            }
        }
    }

    nonisolated static func draft(_ song: RecognizedSong) -> InboxDraft {
        InboxDraft(kind: .song, title: song.title, artist: song.artist, album: song.album,
                   artworkUrl: song.artworkURL?.absoluteString, isrc: song.isrc, origin: .recognized,
                   originService: "Shazam")
    }
}

/// The words (Android strings_inbox.xml, the recognition keys).
enum InboxRecognizeCopy {
    static var title: String { String(localized: "inbox.sheet.identify", defaultValue: "Identify song") }
    static var listening: String { String(localized: "inbox.identify.listening", defaultValue: "Listening…") }
    static var quiet: String { String(localized: "inbox.identify.quiet", defaultValue: "Can't hear much. Move closer to the music") }
    static var found: String { String(localized: "inbox.identify.found", defaultValue: "Found it") }
    static var noMatch: String { String(localized: "inbox.identify.no_match", defaultValue: "Couldn't recognize this one") }
    static var retry: String { String(localized: "inbox.identify.retry", defaultValue: "Retry") }
    static var failedNetwork: String { String(localized: "inbox.identify.failed_network", defaultValue: "Couldn't connect. Check your connection and try again.") }
    static var failedUnavailable: String { String(localized: "inbox.identify.failed_unavailable", defaultValue: "Song recognition isn't available right now.") }
    static var failedMicrophone: String { String(localized: "inbox.identify.failed_microphone", defaultValue: "The microphone isn't available. Another app may be using it.") }
    static var micTitle: String { String(localized: "inbox.identify.mic_title", defaultValue: "Use the microphone?") }
    static func micBody(_ seconds: Int) -> String {
        String(format: NSLocalizedString("inbox.identify.mic_body %lld",
                                         value: "To identify a song, Yoin listens for up to %lld seconds. Apple's ShazamKit matches only a signature of the sound, and the audio isn't saved.",
                                         comment: ""), seconds)
    }
    static var micContinue: String { String(localized: "inbox.identify.mic_continue", defaultValue: "Continue") }
    static var micDenied: String { String(localized: "inbox.identify.mic_denied", defaultValue: "Yoin needs the microphone to identify songs.") }
    static var micSettings: String { String(localized: "inbox.identify.mic_settings", defaultValue: "Open Settings") }

    static func failure(_ error: RecognitionError) -> String {
        switch error {
        case .network: failedNetwork
        case .microphone: failedMicrophone
        case .permissionMissing: micDenied
        case .unavailable: failedUnavailable
        }
    }
}

/// One cell of the found cover: where it sits in the cover (0…1), its colour, where it starts on the sheet.
struct CoverCell {
    var u: CGFloat
    var v: CGFloat
    var color: Color
    var sx: CGFloat
    var sy: CGFloat
    var lag: Double

    /// [image] sampled across a lattice of [side] / [pitch]; the average colour for the backdrop.
    static func cells(_ image: UIImage?, side: CGFloat, pitch: CGFloat, sheet: CGSize) -> (cells: [CoverCell], average: UIColor?) {
        let across = Int((side / pitch).rounded())
        let rows = Int(CGFloat(across) / 0.866) + 1
        let pixels = image.flatMap { Self.pixels($0, size: 64) }
        var out: [CoverCell] = []
        var rng = SystemRandomNumberGenerator()
        var sum = (r: 0.0, g: 0.0, b: 0.0, n: 0.0)
        for r in 0..<rows {
            for q in -1...across {
                let u = (CGFloat(q) + 0.5 + (r % 2 == 1 ? 0.5 : 0)) / CGFloat(across)
                let v = (CGFloat(r) + 0.5) * 0.866 / CGFloat(across)
                guard u >= -0.02, u <= 1.02, v <= 1.02 else { continue }
                var color = Color.gray
                if let pixels {
                    let px = min(63, max(0, Int(u * 64))), py = min(63, max(0, Int(v * 64)))
                    let i = (py * 64 + px) * 4
                    let (cr, cg, cb) = (Double(pixels[i]) / 255, Double(pixels[i + 1]) / 255, Double(pixels[i + 2]) / 255)
                    color = Color(red: cr, green: cg, blue: cb)
                    sum = (sum.r + cr, sum.g + cg, sum.b + cb, sum.n + 1)
                }
                out.append(CoverCell(u: u, v: v, color: color,
                                     sx: CGFloat.random(in: 0...sheet.width, using: &rng),
                                     sy: CGFloat.random(in: 0...sheet.height, using: &rng),
                                     lag: Double.random(in: 0...1, using: &rng)))
            }
        }
        let average = sum.n > 0 ? UIColor(red: sum.r / sum.n, green: sum.g / sum.n, blue: sum.b / sum.n, alpha: 1) : nil
        return (out, average)
    }

    private static func pixels(_ image: UIImage, size: Int) -> [UInt8]? {
        guard let cg = image.cgImage else { return nil }
        var data = [UInt8](repeating: 0, count: size * size * 4)
        guard let ctx = CGContext(data: &data, width: size, height: size, bitsPerComponent: 8, bytesPerRow: size * 4,
                                  space: CGColorSpaceCreateDeviceRGB(),
                                  bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return nil }
        ctx.draw(cg, in: CGRect(x: 0, y: 0, width: size, height: size))
        return data
    }
}

/// Pure-Swift mirror of `yoinRecognizeField` (Theme/DotDissolve.metal, Android InboxRecognize.kt YOI-67):
/// two alternating diagonal silk/caustic ribbons sweeping across a 21°-rotated fine hex micro-dot lattice.
enum RecognizeField {
    static func smooth(_ x: Double) -> Double {
        let t = min(1, max(0, x))
        return t * t * (3 - 2 * t)
    }

    static let pitch: Double = 5.4
    static let cycleSeconds: Double = 6.2
    static let activeFraction: Double = 0.62
    static let startPhaseSeconds: Double = 1.45

    private static func fract(_ x: Double) -> Double { x - floor(x) }

    /// The sweeping ribbon envelope at `(x, y)` in a sheet of `(width, height)` at listening clock `time` (0…1).
    static func wave(x: Double, y: Double, width: Double, height: Double, time: Double, level: Double = 0,
                     center: CGPoint? = nil, gather: Double = 0) -> Double {
        let halfMax = max(max(width, height) * 0.5, 1)
        let ux = (x - width * 0.5) / halfMax
        let uy = (y - height * 0.5) / halfMax
        let t = time + startPhaseSeconds

        let pA = fract(t / cycleSeconds)
        let uA = min(1, max(0, pA / activeFraction))
        let winA = pow(max(sin(.pi * uA), 0), 0.75)
        let cA = -1.22 + 2.44 * smooth(uA)
        let alongA = ux * 0.67 + uy * 0.74
        let acrossA = ux * 0.74 - uy * 0.67
        let bendA = 0.13 * sin(alongA * 2.8 - t * 1.25) + 0.055 * sin(alongA * 4.9 + t * 0.8)
        let wA = 0.33 + 0.055 * sin(alongA * 2.1 + t * 0.95) + 0.06 * level
        let dA = acrossA - cA + bendA
        let bandA = exp(-(dA * dA) / (wA * wA)) * winA

        let pB = fract(t / cycleSeconds + 0.5)
        let uB = min(1, max(0, pB / activeFraction))
        let winB = pow(max(sin(.pi * uB), 0), 0.75)
        let cB = -1.22 + 2.44 * smooth(uB)
        let alongB = ux * 0.78 - uy * 0.62
        let acrossB = ux * 0.62 + uy * 0.78
        let bendB = 0.13 * sin(alongB * 2.6 + t * 1.15 + 1.1) + 0.055 * sin(alongB * 4.7 - t * 0.75)
        let wB = 0.32 + 0.055 * cos(alongB * 2.0 - t * 0.9) + 0.06 * level
        let dB = acrossB - cB + bendB
        let bandB = exp(-(dB * dB) / (wB * wB)) * winB

        var raw = min(1, max(0, bandA + bandB - 0.38 * bandA * bandB))
        if gather > 0.001 {
            let cx = center.map { Double($0.x) } ?? width * 0.5
            let cy = center.map { Double($0.y) } ?? height * 0.5
            let distC = hypot(x - cx, y - cy)
            let maxR = max(hypot(width * 0.55, height * 0.55), 1)
            let radNorm = distC / maxR
            let pull = smooth(gather / 0.88)
            let horizon = 1.38 + (0.22 - 1.38) * smooth((gather - 0.04) / 0.86)
            let inwardWindow = 1 - smooth((radNorm - (horizon - 0.36)) / 0.50)
            let frontDist = (radNorm - (horizon - 0.10)) / 0.26
            let convergeFront = exp(-frontDist * frontDist) * smooth(gather / 0.24)
                * (1 - smooth((gather - 0.68) / 0.28))
            let coreDist = max(distC - 72 * (1 - 0.25 * pull), 0) / 86
            let corePool = exp(-coreDist * coreDist) * smooth(gather / 0.28)
                * (1 - smooth((gather - 0.70) / 0.28))
            raw = min(1, max(0, raw * inwardWindow + 0.48 * convergeFront + 0.42 * corePool))
        }
        let ex = min(x, width - x)
        let ey = min(y, height - y)
        let feather = 0.35 + 0.65 * smooth(ex / 22) * smooth(ey / 22)
        return raw * feather
    }
}
