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

    /// Entry id just filed from recognition so InboxPane plays its crisp spring landing as the sheet drops away.
    static var recentLandingId: String?

    /// 加入收件箱: the found song as an Inbox entry (matched in every account like a search add).
    @discardableResult
    func addToInbox(_ coordinator: InboxCoordinator = .shared) -> InboxAddResult? {
        guard case .found(let song) = state else { return nil }
        let result = coordinator.add(Self.draft(song))
        Self.recentLandingId = result.entryId
        return result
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
    @State private var adding = false
    @State private var coverReady = false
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
                    let t = timeline.date.timeIntervalSince(listenStart)
                    let listening = model.state == .listening
                    let breath: Double = listening && !reduceMotion ? 1 : 0
                    let level = Double(model.levelKnown ? smoothLevel : 0)
                    let g = gather(at: timeline.date)
                    let e = emerge(at: timeline.date)
                    let drift = reduceMotion ? 0 : driftTime(at: timeline.date, gather: g)
                    let focusPt: CGPoint = {
                        if g > 0.001, artFrame.width > 0 {
                            let offset = (Self.artBox - Self.coverSide) / 2 * (1 + e)
                            return CGPoint(x: artFrame.minX + offset + Self.coverSide / 2,
                                           y: artFrame.minY + offset + Self.coverSide / 2)
                        }
                        return stageCenter == .zero ? CGPoint(x: -1, y: -1) : stageCenter
                    }()
                    ZStack {
                        GeometryReader { geo in
                            Rectangle()
                                .fill(.white)
                                .colorEffect(ShaderLibrary.yoinRecognizeField(
                                    .float2(geo.size),
                                    .float(Float(drift)),
                                    .float(1),
                                    .float(Float(g)),
                                    .float(Float(breath)),
                                    .float(Float(level)),
                                    .float2(focusPt),
                                    .float(dark ? 1 : 0),
                                    .color(sheetColor),
                                    .color(ink)
                                ))
                        }
                        Canvas { ctx, _ in
                            drawFlyingCells(&ctx, gather: g, emerge: e)
                            drawMark(&ctx, t: t, breath: breath, level: level, presence: markPresence(at: timeline.date))
                        }
                        .scaleEffect(adding ? 0.86 : 1)
                        .offset(y: adding ? -24 : 0)
                        .opacity(adding ? 0 : 1)
                    }
                }
                .ignoresSafeArea()
                .allowsHitTesting(false)
                .accessibilityHidden(true)
            }
            VStack(spacing: 0) {
                if permissionPage {
                    permissionContent
                        .padding(.top, 28)
                } else {
                    Spacer().frame(maxHeight: 40)
                    stage
                        .scaleEffect(adding ? 0.86 : 1)
                        .offset(y: adding ? -24 : 0)
                        .opacity(adding ? 0 : 1)
                    words
                        .opacity(adding ? 0 : 1)
                }
                Spacer(minLength: 0)
            }
        }
        .coordinateSpace(.named("recognize"))
        .animation(Yoin.slowEffects, value: found != nil)
        .animation(Yoin.effects, value: model.state)
        .onChange(of: model.foundSerial) { _, serial in
            foundAt = Date()
            stillAt = nil
            coverReady = reduceMotion
            Task { await loadCover() }
            if !reduceMotion {
                Task { @MainActor in
                    try? await Task.sleep(for: .milliseconds(1_550))
                    guard model.foundSerial == serial, case .found = model.state else { return }
                    withAnimation(Yoin.effects) { coverReady = true }
                }
            }
        }
        .onChange(of: model.state) { _, state in
            if state == .listening {
                listenStart = Date(); stillAt = nil; foundAt = nil; adding = false; coverReady = false
                cells = []; coverImage = nil; coverColor = nil
            } else if case .found = state {
                stillAt = nil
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
                if coverReady {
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
                                guard !adding else { return }
                                addTicks += 1
                                model.addToInbox()
                                if reduceMotion {
                                    onAdded()
                                } else {
                                    withAnimation(.spring(response: 0.26, dampingFraction: 0.72)) { adding = true }
                                    Task { @MainActor in
                                        try? await Task.sleep(for: .milliseconds(60))
                                        onAdded()
                                    }
                                }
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
                    .transition(.opacity.combined(with: .offset(y: 6)))
                }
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

    /// The wave clock: keeps gliding smoothly from listening into convergence, easing gently as gather completes.
    private func driftTime(at date: Date, gather: Double) -> Double {
        if let stillAt { return stillAt.timeIntervalSince(listenStart) }
        guard let foundAt else { return date.timeIntervalSince(listenStart) }
        let before = foundAt.timeIntervalSince(listenStart)
        let sinceFound = min(Self.gatherSeconds, max(0, date.timeIntervalSince(foundAt)))
        return before + sinceFound * (1 - 0.45 * gather)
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
        if let foundAt { return reduceMotion ? 0 : 1 - Self.smooth(date.timeIntervalSince(foundAt) / 0.42) }
        return reduceMotion ? 1 : Self.smooth(date.timeIntervalSince(listenStart) / 0.5)
    }

    // MARK: Drawing

    /// The cover's cells arcing inward with the converging field into their place in the cover,
    /// the far ones later, each turning from luminous sheet ink to its own colour, then growing to whole print.
    private func drawFlyingCells(_ ctx: inout GraphicsContext, gather: Double, emerge: Double) {
        guard artFrame.width > 0 else { return }
        // The round backdrop grows from behind the art box (even before cells finish downloading).
        if emerge > 0.002 {
            let backdrop = coverColor ?? scheme.primary
            let r = artFrame.width / 2 * Self.smooth(emerge)
            ctx.fill(Path(ellipseIn: CGRect(x: artFrame.midX - r, y: artFrame.midY - r, width: r * 2, height: r * 2)),
                     with: .color(backdrop.opacity(min(1, emerge * 1.6))))
        }
        guard gather > 0.003, !cells.isEmpty else { return }
        let side = Self.coverSide
        let offset = (Self.artBox - side) / 2 * (1 + emerge)
        let cover = CGRect(x: artFrame.minX + offset, y: artFrame.minY + offset, width: side, height: side)
        let across = side / Self.pitch
        let cell = side / across
        // Every cell is home before gather reaches 1: the latest sets off at 0.66 and takes 0.50.
        let p = gather * 1.24
        let field = hypot(max(artFrame.maxX * 2, 400.0), 800.0)
        // Home cells give way to the picture as it comes in.
        let picture = Self.smooth((gather - 0.82) / 0.18)
        let startTint = dark ? ink.mix(with: Color(red: 0.95, green: 0.95, blue: 0.99), by: 0.42) : ink
        for c in cells {
            let tx = cover.minX + c.u * cover.width
            let ty = cover.minY + c.v * cover.height
            let dx = tx - c.sx
            let dy = ty - c.sy
            let far = min(1, hypot(dx, dy) / field)
            let local = Self.smooth((p - (0.02 + 0.48 * far + 0.16 * c.lag)) / 0.50)
            guard local > 0 else { continue }
            let fade = local >= 1 ? 1 - picture : 1
            guard fade > 0.01 else { continue }
            let grow = Self.smooth((local - 0.7) / 0.3)
            let arc = sin(.pi * local) * 0.14 * (1 - 0.35 * far)
            let x = c.sx + dx * local - dy * arc
            let y = c.sy + dy * local + dx * arc
            let startRadius = 0.22 * (1.08 + 0.18 * (1 - local))
            let radius = cell * (startRadius + (0.62 - startRadius) * grow)
            let color = startTint.mix(with: c.color, by: min(1, local * 1.15))
            ctx.fill(Path(ellipseIn: CGRect(x: x - radius, y: y - radius, width: radius * 2, height: radius * 2)),
                     with: .color(color.opacity(Self.smooth(local / 0.14) * fade)))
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

/// Pure-Swift mirror of `yoinRecognizeField` (Theme/DotDissolve.metal, Android InboxRecognize.kt YOI-67):
/// two alternating diagonal silk/caustic ribbons sweeping across a 21°-rotated fine hex micro-dot lattice.
enum RecognizeField {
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
        let cA = -1.22 + 2.44 * InboxRecognizeView.smooth(uA)
        let alongA = ux * 0.67 + uy * 0.74
        let acrossA = ux * 0.74 - uy * 0.67
        let bendA = 0.13 * sin(alongA * 2.8 - t * 1.25) + 0.055 * sin(alongA * 4.9 + t * 0.8)
        let wA = 0.33 + 0.055 * sin(alongA * 2.1 + t * 0.95) + 0.06 * level
        let dA = acrossA - cA + bendA
        let bandA = exp(-(dA * dA) / (wA * wA)) * winA

        let pB = fract(t / cycleSeconds + 0.5)
        let uB = min(1, max(0, pB / activeFraction))
        let winB = pow(max(sin(.pi * uB), 0), 0.75)
        let cB = -1.22 + 2.44 * InboxRecognizeView.smooth(uB)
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
            let pull = InboxRecognizeView.smooth(gather / 0.88)
            let horizon = 1.38 + (0.22 - 1.38) * InboxRecognizeView.smooth((gather - 0.04) / 0.86)
            let inwardWindow = 1 - InboxRecognizeView.smooth((radNorm - (horizon - 0.36)) / 0.50)
            let frontDist = (radNorm - (horizon - 0.10)) / 0.26
            let convergeFront = exp(-frontDist * frontDist) * InboxRecognizeView.smooth(gather / 0.24)
                * (1 - InboxRecognizeView.smooth((gather - 0.68) / 0.28))
            let coreDist = max(distC - 72 * (1 - 0.25 * pull), 0) / 86
            let corePool = exp(-coreDist * coreDist) * InboxRecognizeView.smooth(gather / 0.28)
                * (1 - InboxRecognizeView.smooth((gather - 0.70) / 0.28))
            raw = min(1, max(0, raw * inwardWindow + 0.48 * convergeFront + 0.42 * corePool))
        }
        let ex = min(x, width - x)
        let ey = min(y, height - y)
        let feather = 0.35 + 0.65 * InboxRecognizeView.smooth(ex / 22) * InboxRecognizeView.smooth(ey / 22)
        return raw * feather
    }
}
