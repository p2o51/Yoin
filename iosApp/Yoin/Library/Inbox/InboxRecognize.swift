import AVFAudio
import SwiftUI
import UIKit

/*
 * 听歌识曲 in the Inbox's "+" sheet (Android #488, YOI-8; Android's prototype v3, owner-approved 2026-12-07), in
 * SwiftUI. Listening is Pixel Now Playing's structure made Yoin's: the sheet takes a faint primary tint, a dark
 * 9-lobed cookie sits in the middle with a tiny abstract mark (a dot and two bars, the bars on the microphone's
 * level), a lighter cookie halo breathes behind it and follows the level, and the whole sheet is a halftone field
 * (a staggered dot lattice, opening up toward the foot) with a faint ring crossing it once a breath. After ~4.5 s of
 * silence the words say the room is too quiet.
 *
 * Found: the cover's own colours gather out of the field's dots into the cover's square while the mark shrinks away;
 * the round backdrop grows from behind it and the sheet tints to the cover's colour; a success haptic as it lands.
 * Nothing is added until 加入收件箱. No Cancel: a swipe down closes the sheet and stops listening.
 */

/// One identify session (Android InboxRecognizeState + the view model's recognition part).
@MainActor
@Observable
final class InboxRecognizeModel {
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

    /// The sheet opened Identify: straight to listening when the microphone is allowed, else the rationale first.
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

    /// 加入收件箱: the found song as an Inbox entry (matched in every account like a search add).
    @discardableResult
    func addToInbox(_ coordinator: InboxCoordinator = .shared) -> InboxAddResult? {
        guard case .found(let song) = state else { return nil }
        return coordinator.add(Self.draft(song))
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
    static var hint: String { String(localized: "inbox.sheet.identify_hint", defaultValue: "Listen to what's playing nearby") }
    static var listening: String { String(localized: "inbox.identify.listening", defaultValue: "Listening…") }
    static var listeningHint: String { String(localized: "inbox.identify.listening_hint", defaultValue: "Hold your device near the music") }
    static var quiet: String { String(localized: "inbox.identify.quiet", defaultValue: "Can't hear much. Move closer to the music") }
    static var found: String { String(localized: "inbox.identify.found", defaultValue: "Found it") }
    static var noMatch: String { String(localized: "inbox.identify.no_match", defaultValue: "Couldn't recognize this one") }
    static var noMatchHint: String { String(localized: "inbox.identify.no_match_hint", defaultValue: "Try again a little closer to the music.") }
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
    static var micNotNow: String { String(localized: "inbox.identify.mic_not_now", defaultValue: "Not now") }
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

/// The recognition's sheet content: the field over the whole sheet, the stage (the mark, or the found song forming),
/// the words and the actions.
struct InboxRecognizeView: View {
    @Bindable var model: InboxRecognizeModel
    var scheme: CoverScheme
    var dark: Bool
    var onNotNow: () -> Void
    var onAdded: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.openURL) private var openURL
    /// When the current look began (listening, found): the field and the mark animate from these.
    @State private var listenStart = Date()
    /// When listening stopped (the drifts hold still from here); nil while listening.
    @State private var stillAt: Date?
    @State private var foundAt: Date?
    @State private var cells: [CoverCell] = []
    @State private var coverColor: Color?
    @State private var coverImage: UIImage?
    @State private var smoothLevel: Float = 0
    @State private var addTicks = 0
    @State private var stageCenter: CGPoint = .zero
    @State private var artFrame: CGRect = .zero

    static let stageHeight: CGFloat = 268
    static let artBox: CGFloat = 208
    static let coverSide: CGFloat = 150
    static let markRadius: CGFloat = 52
    static let pitch: Double = 6
    static let breathSeconds: Double = 2.8
    static let gatherSeconds: Double = 2.2

    private var found: RecognizedSong? { if case .found(let s) = model.state { s } else { nil } }
    private var permissionPage: Bool { model.state == .rationale || model.state == .denied }

    var body: some View {
        ZStack(alignment: .top) {
            sheetColor.ignoresSafeArea()
            if !permissionPage {
                TimelineView(.animation(paused: reduceMotion)) { timeline in
                    Canvas { ctx, size in
                        draw(&ctx, size: size, at: timeline.date)
                    }
                }
                .ignoresSafeArea()
                .allowsHitTesting(false)
                .accessibilityHidden(true)
            }
            VStack(spacing: 0) {
                Text(InboxRecognizeCopy.title)
                    .yoinRole(Tokens.type.titleLarge)
                    .foregroundStyle(scheme.onSurface)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 24)
                    .padding(.top, 24)
                    .accessibilityAddTraits(.isHeader)
                if permissionPage { permissionContent } else { stage; words }
                Spacer(minLength: 0)
            }
        }
        .coordinateSpace(.named("recognize"))
        .animation(Yoin.slowEffects, value: found != nil)
        .animation(Yoin.effects, value: model.state)
        .onChange(of: model.foundSerial) { _, _ in
            foundAt = Date()
            Task { await loadCover() }
        }
        .onChange(of: model.state) { _, state in
            if state == .listening {
                listenStart = Date(); stillAt = nil; foundAt = nil; cells = []; coverImage = nil; coverColor = nil
            } else if stillAt == nil {
                stillAt = Date()
            }
        }
        .onChange(of: model.level) { _, l in smoothLevel = smoothLevel + (l - smoothLevel) * 0.35 }
        // The found cover completes: the confirm haptic, timed to it.
        .sensoryFeedback(.success, trigger: model.foundSerial)
        .sensoryFeedback(.impact(weight: .medium), trigger: addTicks)
        .onAppear { listenStart = Date() }
    }

    // MARK: Colours (Android recognizeColors / recognizeSheetColor)

    private var listenTint: Double { permissionPage ? 0 : 1 }

    private var sheetColor: Color {
        let base = scheme.surfaceContainerLow
        let listen = base.mix(with: scheme.primaryContainer, by: (dark ? 0.14 : 0.42) * listenTint)
        guard found != nil, let cover = coverColor else { return listen }
        return listen.mix(with: cover, by: dark ? 0.2 : 0.12)
    }

    private var ink: Color {
        let base = dark ? scheme.primaryContainer : scheme.onPrimaryContainer
        guard found != nil, let cover = coverColor else { return base }
        return base.mix(with: cover, by: dark ? 0.6 : 0.7)
    }

    // MARK: Stage

    private var stage: some View {
        ZStack {
            if let found {
                foundArt(found)
            }
        }
        .frame(maxWidth: .infinity)
        .frame(height: Self.stageHeight)
        .onGeometryChange(for: CGPoint.self) { proxy in
            let f = proxy.frame(in: .named("recognize"))
            return CGPoint(x: f.midX, y: f.midY)
        } action: { stageCenter = $0 }
        .accessibilityElement()
        .accessibilityLabel(model.state == .listening ? InboxRecognizeCopy.listening : "")
    }

    /// The found song's art box: the round backdrop growing from behind, the cover arriving in its square.
    private func foundArt(_ song: RecognizedSong) -> some View {
        TimelineView(.animation(paused: reduceMotion)) { timeline in
            let g = gather(at: timeline.date)
            let e = emerge(at: timeline.date)
            let side = Self.coverSide
            let offset = (Self.artBox - side) / 2 * (1 + e)
            ZStack(alignment: .topLeading) {
                Color.clear
                if let image = coverImage {
                    Image(uiImage: image)
                        .resizable()
                        .scaledToFill()
                        .frame(width: side, height: side)
                        .clipShape(.rect(cornerRadius: 6, style: .continuous))
                        // The cells finish whole first; the picture comes in over them as they land.
                        .opacity(Self.smooth((g - 0.82) / 0.18))
                        .offset(x: offset, y: offset)
                        .accessibilityLabel(song.title)
                }
            }
            .frame(width: Self.artBox, height: Self.artBox)
        }
        .onGeometryChange(for: CGRect.self) { $0.frame(in: .named("recognize")) } action: { artFrame = $0 }
    }

    // MARK: Words and actions

    @ViewBuilder private var words: some View {
        VStack(spacing: 8) {
            switch model.state {
            case .listening:
                Text(InboxRecognizeCopy.listening)
                    .yoinRole(Tokens.type.titleLarge, weight: .semibold)
                    .foregroundStyle(scheme.onSurface)
                Text(model.quiet ? InboxRecognizeCopy.quiet : InboxRecognizeCopy.listeningHint)
                    .yoinRole(Tokens.type.bodyMedium)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .contentTransition(.opacity)
            case .found(let song):
                Group {
                    Text(InboxRecognizeCopy.found)
                        .yoinRole(Tokens.type.labelLarge)
                        .foregroundStyle(scheme.primary)
                    Text(song.title)
                        .yoinRole(Tokens.type.headlineSmall, weight: .semibold)
                        .foregroundStyle(scheme.onSurface)
                        .lineLimit(2)
                    Text([song.artist, song.album].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · "))
                        .yoinRole(Tokens.type.bodyMedium)
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .lineLimit(1)
                    HStack(spacing: 12) {
                        Button(InboxRecognizeCopy.retry) { model.retry() }
                            .font(.gsf(16, .medium))
                            .foregroundStyle(scheme.primary)
                            .padding(.horizontal, 16)
                            .frame(minHeight: 48)
                            .buttonStyle(PressScale())
                        Button {
                            addTicks += 1
                            model.addToInbox()
                            onAdded()
                        } label: {
                            Text(InboxCopy.sheetAdd)
                                .yoinRole(Tokens.type.labelLarge)
                                .foregroundStyle(scheme.onPrimary)
                                .padding(.horizontal, 24)
                                .frame(minHeight: 48)
                                .background(scheme.primary, in: .capsule)
                                .contentShape(.capsule)
                        }
                        .buttonStyle(PressScale())
                    }
                    .padding(.top, 12)
                }
                // The song's words and buttons wait for its cover to be mostly there.
                .transition(.opacity.animation(Yoin.slowEffects.delay(reduceMotion ? 0 : 1.4)))
            case .noMatch, .failed:
                let failure: RecognitionError? = if case .failed(let e) = model.state { e } else { nil }
                Text(failure.map(InboxRecognizeCopy.failure) ?? InboxRecognizeCopy.noMatch)
                    .yoinRole(Tokens.type.titleLarge, weight: .semibold)
                    .foregroundStyle(scheme.onSurface)
                if failure == nil {
                    Text(InboxRecognizeCopy.noMatchHint)
                        .yoinRole(Tokens.type.bodyMedium)
                        .foregroundStyle(scheme.onSurfaceVariant)
                }
                Button(InboxRecognizeCopy.retry) { model.retry() }
                    .font(.gsf(16, .medium))
                    .foregroundStyle(scheme.onSecondaryContainer)
                    .padding(.horizontal, 24)
                    .frame(minHeight: 48)
                    .background(scheme.secondaryContainer, in: .capsule)
                    .buttonStyle(PressScale())
                    .padding(.top, 12)
            default:
                EmptyView()
            }
        }
        .multilineTextAlignment(.center)
        .padding(.horizontal, 32)
        .frame(maxWidth: .infinity)
    }

    private var permissionContent: some View {
        let denied = model.state == .denied
        return VStack(alignment: .leading, spacing: 16) {
            YoinIcon("mic", size: 32)
                .foregroundStyle(scheme.onSecondaryContainer)
                .frame(width: 64, height: 64)
                .background(scheme.secondaryContainer, in: .circle)
                .padding(.top, 24)
            Text(denied ? InboxRecognizeCopy.micDenied : InboxRecognizeCopy.micTitle)
                .yoinRole(Tokens.type.headlineSmall, weight: .semibold)
                .foregroundStyle(scheme.onSurface)
            if !denied {
                Text(InboxRecognizeCopy.micBody(Int(SongRecognition.maxListen.components.seconds)))
                    .yoinRole(Tokens.type.bodyLarge)
                    .foregroundStyle(scheme.onSurfaceVariant)
                    .fixedSize(horizontal: false, vertical: true)
            }
            HStack(spacing: 12) {
                Spacer(minLength: 0)
                Button(InboxRecognizeCopy.micNotNow, action: onNotNow)
                    .font(.gsf(16, .medium))
                    .foregroundStyle(scheme.primary)
                    .padding(.horizontal, 16)
                    .frame(minHeight: 48)
                    .buttonStyle(PressScale())
                Button {
                    if denied {
                        if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
                    } else {
                        Task { await model.allowMicrophone() }
                    }
                } label: {
                    Text(denied ? InboxRecognizeCopy.micSettings : InboxRecognizeCopy.micContinue)
                        .yoinRole(Tokens.type.labelLarge)
                        .foregroundStyle(scheme.onPrimary)
                        .padding(.horizontal, 24)
                        .frame(minHeight: 48)
                        .background(scheme.primary, in: .capsule)
                        .contentShape(.capsule)
                }
                .buttonStyle(PressScale())
            }
            .padding(.top, 8)
        }
        .padding(.horizontal, 24)
    }

    // MARK: Motion

    nonisolated static func smooth(_ x: Double) -> Double {
        let t = min(1, max(0, x))
        return t * t * (3 - 2 * t)
    }

    private func gather(at date: Date) -> Double {
        guard let foundAt else { return 0 }
        if reduceMotion { return 1 }
        return Self.smooth(date.timeIntervalSince(foundAt) / Self.gatherSeconds)
    }

    private func emerge(at date: Date) -> Double {
        guard let foundAt else { return 0 }
        if reduceMotion { return 1 }
        return Self.smooth((date.timeIntervalSince(foundAt) - 0.12) / 1.8)
    }

    /// The mark's presence: grows in while listening, shrinks away as a found cover gathers.
    private func markPresence(at date: Date) -> Double {
        if let foundAt { return reduceMotion ? 0 : 1 - Self.smooth(date.timeIntervalSince(foundAt) / 0.6) }
        return reduceMotion ? 1 : Self.smooth(date.timeIntervalSince(listenStart) / 0.5)
    }

    // MARK: Drawing

    private func draw(_ ctx: inout GraphicsContext, size: CGSize, at date: Date) {
        let t = date.timeIntervalSince(listenStart)
        let listening = model.state == .listening
        let breath: Double = listening && !reduceMotion ? 1 : 0
        let level = Double(model.levelKnown ? smoothLevel : 0)
        let g = gather(at: date)
        // The drifts move on the breath's clock while listening and hold still otherwise (and under Reduce Motion).
        let drift = reduceMotion ? 0 : (stillAt ?? date).timeIntervalSince(listenStart)
        drawField(&ctx, size: size, t: t, drift: drift, breath: breath, level: level, gather: g)
        drawFlyingCells(&ctx, gather: g, emerge: emerge(at: date))
        drawMark(&ctx, t: t, breath: breath, level: level, presence: markPresence(at: date))
    }

    /// The halftone field over the whole sheet, the grabber's band and the strip under the home indicator included
    /// (Android #523, YOI-65): the bottom field's 6 pt staggered lattice and its print, but sparse and loose rather than
    /// an even screen. Two slow crossing swells, each bent by the other axis, decide which sites print and how big, so
    /// the dots gather in soft drifts with open paper between them; the foot opens up toward the bottom edge and the
    /// grabber's band carries a lighter edge of it. The swells drift on the breath's clock while listening and hold
    /// still otherwise. A faint ring crosses it once a breath (its swell on the level); the sites a cover is made of
    /// leave as it gathers.
    private func drawField(_ ctx: inout GraphicsContext, size: CGSize, t: Double, drift: Double, breath: Double,
                           level: Double, gather: Double) {
        typealias F = RecognizeField
        let cell = Self.pitch
        let rowHeight = cell * 0.866
        let rows = Int(size.height / rowHeight) + 1
        let columns = Int(size.width / cell) + 1
        let phase = (t / Self.breathSeconds).truncatingRemainder(dividingBy: 1)
        let ring = phase * max(size.width, size.height) * 0.55
        let ringW: Double = 26
        let swell = breath * (0.1 + 0.1 * level)
        let thin = Self.smooth((gather - 0.05) / 0.55)
        // The swells' terms, per half-cell column and per row: a site costs a few multiplies, not a sine.
        let halves = 2 * (columns + 3)
        var colSin = [Double](repeating: 0, count: halves), colCos = colSin, colWarpSin = colSin, colWarpCos = colSin
        for h in 0..<halves {
            let x = (Double(h - 2) * 0.5 + 0.5) * cell
            let a = x * F.twoPi / F.swellAWavelength + drift * F.twoPi / F.swellASeconds
            colSin[h] = sin(a); colCos[h] = cos(a)
            let w = F.warpB * sin(x * F.twoPi / F.warpBWavelength - drift * F.twoPi / F.warpSeconds)
            colWarpSin[h] = sin(w); colWarpCos[h] = cos(w)
        }
        let steps = F.toneSteps
        var paths = Array(repeating: Path(), count: steps + 1)
        for r in 0..<rows {
            let y = (Double(r) + 0.5) * rowHeight
            let depth = Self.smooth((y - (size.height - F.footBand)) / F.footBand)
            let crown = 1 - Self.smooth(y / F.headBand)
            let edge = max(depth, F.crownWeight * crown)
            let odd = r % 2
            let b0 = y * F.twoPi / F.swellBWavelength - drift * F.twoPi / F.swellBSeconds
            let rowSin = sin(b0), rowCos = cos(b0)
            let w = F.warpA * sin(y * F.twoPi / F.warpAWavelength + drift * F.twoPi / F.warpSeconds)
            let warpSin = sin(w), warpCos = cos(w)
            let fade = F.fadeAtBar + (F.fadeAtEdge - F.fadeAtBar) * depth
            let strength = (dark ? 0.34 + 0.26 * edge : 0.16 + 0.3 * edge) * (1 - fade)
            let tone = min(steps, max(0, Int((strength * Double(steps)).rounded())))
            for q in -1...columns {
                let h = 2 * (q + 1) + odd
                // sin(a(x) + w(y)) and sin(b(y) + w(x)), by the angle sum.
                let a = colSin[h] * warpCos + colCos[h] * warpSin
                let bb = rowSin * colWarpCos[h] + rowCos * colWarpSin[h]
                let n = 0.5 + 0.25 * (a + bb) + (F.siteHash(q, r) - 0.5) * F.siteJitter
                // Which sites print, and how big: open paper where the swells are low, the edges fuller.
                let printed = Self.smooth((n + F.edgeLift * edge - F.printFloor) / F.printSoftness)
                var k = (F.k0 + (F.approachRadius * F.footReach - F.k0) * depth) * printed
                let x = (Double(q) + 0.5 + (odd == 1 ? 0.5 : 0)) * cell
                if swell > 0 {
                    let d = hypot(x - stageCenter.x, y - stageCenter.y)
                    let z = (d - ring) / ringW
                    k += swell * exp(-z * z)
                }
                k *= 1 - thin * (1 - 0.55 * depth)
                guard k > 0.03 else { continue }
                let radius = k * cell
                paths[tone].addEllipse(in: CGRect(x: x - radius, y: y - radius, width: radius * 2, height: radius * 2))
            }
        }
        for (tone, path) in paths.enumerated() where !path.isEmpty {
            ctx.fill(path, with: .color(sheetColor.mix(with: ink, by: Double(tone) / Double(steps))))
        }
    }

    /// The cover's cells on their way in: from field sites anywhere on the sheet to their place in the cover,
    /// the far ones later, each in the sheet's ink turning to its own colour, then growing to whole print.
    private func drawFlyingCells(_ ctx: inout GraphicsContext, gather: Double, emerge: Double) {
        guard gather > 0.003, !cells.isEmpty, artFrame.width > 0 else { return }
        // The round backdrop grows from behind the art box.
        if emerge > 0.002, let cover = coverColor {
            let r = artFrame.width / 2 * Self.smooth(emerge)
            ctx.fill(Path(ellipseIn: CGRect(x: artFrame.midX - r, y: artFrame.midY - r, width: r * 2, height: r * 2)),
                     with: .color(cover.opacity(min(1, emerge * 1.6))))
        }
        let side = Self.coverSide
        let offset = (Self.artBox - side) / 2 * (1 + emerge)
        let cover = CGRect(x: artFrame.minX + offset, y: artFrame.minY + offset, width: side, height: side)
        let across = side / Self.pitch
        let cell = side / across
        // Every cell is home by gather 1: the latest sets off at 0.75 of the way and takes 0.5.
        let p = gather * 1.3
        let field = hypot(max(artFrame.maxX * 2, 400.0), 800.0)
        // Home cells give way to the picture as it comes in.
        let picture = Self.smooth((gather - 0.82) / 0.18)
        for c in cells {
            let tx = cover.minX + c.u * cover.width
            let ty = cover.minY + c.v * cover.height
            let far = min(1, hypot(c.sx - tx, c.sy - ty) / field)
            let local = Self.smooth((p - (0.05 + 0.5 * far + 0.2 * c.lag)) / 0.5)
            guard local > 0 else { continue }
            let fade = local >= 1 ? 1 - picture : 1
            guard fade > 0.01 else { continue }
            let grow = Self.smooth((local - 0.7) / 0.3)
            let x = c.sx + (tx - c.sx) * local
            let y = c.sy + (ty - c.sy) * local
            let radius = cell * (0.17 + (0.62 - 0.17) * grow)
            let color = ink.mix(with: c.color, by: min(1, local * 1.2))
            ctx.fill(Path(ellipseIn: CGRect(x: x - radius, y: y - radius, width: radius * 2, height: radius * 2)),
                     with: .color(color.opacity(Self.smooth(local / 0.12) * fade)))
        }
    }

    /// Pixel Now Playing's mark in Yoin's 9-lobed cookie: the dark cookie, the lighter halo breathing behind it
    /// (and following the level), a dot and two bars on the level.
    private func drawMark(_ ctx: inout GraphicsContext, t: Double, breath: Double, level: Double, presence: Double) {
        guard presence > 0.01, stageCenter != .zero else { return }
        let b = (1 - cos((t / Self.breathSeconds).truncatingRemainder(dividingBy: 1) * 2 * .pi)) / 2
        let grow = 0.6 + 0.4 * Self.smooth(presence)
        let r = Self.markRadius
        let quiet: Double = model.quiet ? 1 : 0
        let halo = 1 + breath * (0.1 + 0.16 * b) + 0.14 * level
        let haloColor = dark ? scheme.primary.opacity(0.28) : scheme.primaryContainer.opacity(0.75)
        let markColor = dark ? scheme.primaryContainer : scheme.onPrimaryContainer
        let glyph = dark ? scheme.onPrimaryContainer : scheme.primaryContainer
        cookie(&ctx, radius: r * halo * grow, turns: t * 0.014 * breath, color: haloColor,
               alpha: presence * (1 - 0.6 * quiet))
        cookie(&ctx, radius: r * grow, turns: -t * 0.0056 * breath,
               color: markColor.mix(with: haloColor, by: 0.55 * quiet), alpha: presence)
        let lv = level > 0 ? level : 0.25 + 0.2 * sin(t * 2.1)
        let c = stageCenter
        var dot = Path()
        dot.addEllipse(in: CGRect(x: c.x - 9 - 4.2 * grow, y: c.y + 5 - 4.2 * grow, width: 8.4 * grow, height: 8.4 * grow))
        ctx.fill(dot, with: .color(glyph.opacity(presence)))
        func bar(_ x: CGFloat, _ h: CGFloat) {
            let rect = CGRect(x: c.x + x - 2.5, y: c.y - h / 2, width: 5, height: h)
            ctx.fill(Path(roundedRect: rect, cornerRadius: 2.5), with: .color(glyph.opacity(presence)))
        }
        bar(1.5, (16 + 7 * lv * breath) * grow)
        bar(10, (9 + 6 * lv * breath * (1 - b * 0.4)) * grow)
    }

    private func cookie(_ ctx: inout GraphicsContext, radius: CGFloat, turns: Double, color: Color, alpha: Double) {
        let rect = CGRect(x: stageCenter.x - radius, y: stageCenter.y - radius, width: radius * 2, height: radius * 2)
        let path = CookieShape(lobes: 9, depth: 0.14).path(in: rect)
            .applying(CGAffineTransform(translationX: -stageCenter.x, y: -stageCenter.y)
                .concatenating(CGAffineTransform(rotationAngle: turns * 2 * .pi))
                .concatenating(CGAffineTransform(translationX: stageCenter.x, y: stageCenter.y)))
        ctx.fill(path, with: .color(color.opacity(min(1, max(0, alpha)))))
    }

    // MARK: The found cover's cells

    /// The cover's colours on the field's lattice inside its square, each starting from a random field site.
    private func loadCover() async {
        guard let song = found else { return }
        var image: UIImage?
        if let url = song.artworkURL, let (data, _) = try? await URLSession.shared.data(from: url) {
            image = UIImage(data: data)
        }
        let made = CoverCell.cells(image, side: Self.coverSide, pitch: Self.pitch,
                                   sheet: CGSize(width: max(artFrame.maxX * 2, 402), height: 800))
        coverImage = image
        cells = made.cells
        coverColor = made.average.map { Color(uiColor: $0) } ?? scheme.primary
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

/// The recognition field's numbers (Android InboxRecognize.kt after #523 / YOI-65, and SeamDissolveTokens).
enum RecognizeField {
    static let twoPi = 2 * Double.pi
    /// SeamHalftone.radiusForCoverage(FieldCoverage .40): a site's whole print, as a share of the cell.
    static let k0 = (0.40 * 0.866 / Double.pi).squareRoot()
    static let approachRadius = 0.62
    static let footReach = 0.78
    static let fadeAtBar = 0.16
    static let fadeAtEdge = 0.32
    static let footBand: Double = 92
    /// The grabber's band, and its share of the foot's lift.
    static let headBand: Double = 64
    static let crownWeight = 0.6
    static let toneSteps = 12
    /// The swells (pt, s): long and slow, crossing, each bent by the other axis.
    static let swellAWavelength: Double = 170
    static let swellBWavelength: Double = 130
    static let swellASeconds = 2.8 * 5
    static let swellBSeconds = 2.8 * 4
    static let warpA = 1.4
    static let warpB = 1.1
    static let warpAWavelength: Double = 240
    static let warpBWavelength: Double = 290
    static let warpSeconds = 2.8 * 7
    /// A site prints once the swells (plus its edge lift) pass the floor, fully over the next [printSoftness].
    static let printFloor = 0.56
    static let printSoftness = 0.38
    static let edgeLift = 0.55
    static let siteJitter = 0.22

    /// A site's own small offset to the swells (0…1), fixed: no two neighbours print quite alike (Android siteHash).
    static func siteHash(_ q: Int, _ r: Int) -> Double {
        var h = Int32(truncatingIfNeeded: q) &* 374_761_393 &+ Int32(truncatingIfNeeded: r) &* 668_265_263
        h = (h ^ Int32(bitPattern: UInt32(bitPattern: h) >> 13)) &* 1_274_126_177
        h = h ^ Int32(bitPattern: UInt32(bitPattern: h) >> 16)
        return Double(h & 0xFFFF) / 65_535
    }

    /// How much of a site prints for a swell value [n] at [edge] (0 open paper … 1 whole): the field's sparseness.
    static func printed(_ n: Double, edge: Double) -> Double {
        InboxRecognizeView.smooth((n + edgeLift * edge - printFloor) / printSoftness)
    }
}
