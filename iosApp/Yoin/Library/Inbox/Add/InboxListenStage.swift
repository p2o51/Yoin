import QuartzCore
import SwiftUI
import UIKit
import YoinShared

/*
 * 听歌识曲 in the add panel (Android InboxListenStage.kt, InboxRecognize.kt): the key grows into the listening field; its
 * icon goes to the middle and a slowly turning cookie grows behind it, a little larger the louder it is. Found: the mark
 * shrinks away while the field's dots take the cover's colours, gather and grow into the cover, and its circle comes out
 * from behind. Nothing is added until 加入收件箱.
 */

/// Everything of the listening stage's that moves, one spring each, on the display's clock.
@MainActor @Observable
final class InboxListenVisuals {
    struct Now: Equatable {
        var field: CGFloat = 0, mark: CGFloat = 0, breath: CGFloat = 0, quiet: CGFloat = 0
        var gather: CGFloat = 0, emerge: CGFloat = 0, level: CGFloat = 0
        /// The field's own clock, seconds.
        var time: Double = 0
    }

    private(set) var now = Now()
    /// The cover's colour coming in, by itself: the whole panel takes a little of it.
    private(set) var tint: CGFloat = 0
    /// The found cover: its picture, its cells and its colour.
    private(set) var image: UIImage?
    private(set) var cells: [CoverCell] = []
    private(set) var cover: Color?

    @ObservationIgnored private let field = AddValue(0)
    @ObservationIgnored private let mark = AddValue(0)
    @ObservationIgnored private let breath = AddValue(0)
    @ObservationIgnored private let quiet = AddValue(0)
    @ObservationIgnored private let gather = AddValue(0)
    @ObservationIgnored private let emerge = AddValue(0)
    @ObservationIgnored private let level = AddValue(0)
    @ObservationIgnored private let tinting = AddValue(0)
    @ObservationIgnored private lazy var all = [field, mark, breath, quiet, gather, emerge, level, tinting]
    @ObservationIgnored private var time: Double = 0
    @ObservationIgnored private var state: InboxRecognizeModel.State?
    @ObservationIgnored private var reduced = false
    @ObservationIgnored private var link: CADisplayLink?
    @ObservationIgnored private var last: CFTimeInterval?
    /// What waits a moment before it moves (the circle, the mark coming back).
    @ObservationIgnored private var later: [(at: Double, go: () -> Void)] = []
    @ObservationIgnored private var haptic = false
    @ObservationIgnored private var loading: Task<Void, Never>?

    private static let gatherSpring = AddSpring(damping: Tokens.motion.recognitionGather.damping, stiffness: Tokens.motion.recognitionGather.stiffness)
    private static let circleSpring = AddSpring(damping: Tokens.motion.recognitionCircle.damping, stiffness: Tokens.motion.recognitionCircle.stiffness)
    /// The cover's colour arrives with the cover.
    private static let tintSpring = AddSpring(damping: 1, stiffness: 20)
    private static let levelSpring = AddSpring(damping: 1, stiffness: 120)

    /// What shows for [next] (nil: not listening at all).
    func show(_ next: InboxRecognizeModel.State?, reduced: Bool) {
        guard next != state || reduced != self.reduced else { return }
        state = next
        self.reduced = reduced
        later = []
        func go(_ v: AddValue, _ t: CGFloat, _ s: AddSpring) { if reduced { v.snap(t) } else { v.animate(to: t, s) } }
        let gaveUp: Bool = switch next { case .noMatch, .failed: true; default: false }
        let shows: Bool = switch next { case .listening, .found, .noMatch, .failed: true; default: false }
        go(field, !shows ? 0 : gaveUp ? 0.3 : 1, .slowFade)
        go(quiet, next == .noMatch ? 1 : 0, .slowFade)
        go(breath, next == .listening ? 1 : 0, .slowFade)
        if case .found(let song) = next {
            // The mark shrinks away while the dots already gather: one move, not two.
            haptic = true
            go(mark, 0, .fade)
            go(gather, 1, Self.gatherSpring)
            go(tinting, 1, Self.tintSpring)
            wait(reduced ? 0 : 0.12) { [emerge] in go(emerge, 1, Self.circleSpring) }
            load(song)
        } else if shows {
            // From a found song (重试): the cover breaks back into the field first, then the mark returns.
            let back = gather.value > 0.02
            go(emerge, 0, .fade)
            go(gather, 0, AddSpring(damping: 1, stiffness: 60))
            go(tinting, 0, Self.tintSpring)
            wait(back && !reduced ? 0.65 : 0) { [mark] in go(mark, 1, .slowFade) }
        } else {
            go(mark, 0, .slowFade)
            gather.snap(0)
            emerge.snap(0)
            tinting.snap(0)
        }
        wake()
    }

    func hear(_ value: Float) {
        level.animate(to: reduced ? 0 : CGFloat(value), Self.levelSpring)
        wake()
    }

    func stop() {
        link?.invalidate()
        link = nil
        loading?.cancel()
    }

    private func wait(_ seconds: Double, _ go: @escaping () -> Void) {
        if seconds <= 0 { go() } else { later.append((seconds, go)) }
    }

    /// The clock keeps going from listening into the gather, so the ribbons never freeze.
    private var ticking: Bool {
        if reduced { return false }
        if state == .listening { return true }
        if case .found = state { return gather.value < 0.995 }
        return false
    }

    private func wake() {
        publish()
        guard link == nil else { return }
        let l = CADisplayLink(target: InboxListenTicker(self), selector: #selector(InboxListenTicker.tick(_:)))
        l.add(to: .main, forMode: .common)
        link = l
        last = nil
    }

    fileprivate func tick(_ link: CADisplayLink) {
        let dt = (last.map { min(max(link.targetTimestamp - $0, 0), 0.05) } ?? 0) * LaunchConfig.animationSpeed
        last = link.targetTimestamp
        advance(dt)
        if !ticking, later.isEmpty, !all.contains(where: \.running) {
            self.link?.invalidate()
            self.link = nil
        }
    }

    func advance(_ dt: Double) {
        for i in later.indices { later[i].at -= dt }
        let due = later.filter { $0.at <= 0 }
        later.removeAll { $0.at <= 0 }
        due.forEach { $0.go() }
        for v in all { v.step(dt) }
        if ticking { time += dt * (1 - 0.55 * Double(gather.value)) }
        // The confirm, as the cover completes.
        if haptic, gather.value >= 0.97 {
            haptic = false
            AddHaptics.confirm()
        }
        publish()
    }

    private func publish() {
        let next = Now(field: field.value, mark: mark.value, breath: breath.value, quiet: quiet.value, gather: gather.value,
                       emerge: emerge.value, level: level.value, time: time)
        if next != now { now = next }
        if tint != tinting.value { tint = tinting.value }
    }

    private func load(_ song: RecognizedSong) {
        loading?.cancel()
        image = nil
        cells = []
        cover = nil
        guard let url = song.artworkURL else { return }
        loading = Task { [weak self] in
            // Through the app's own covers, so the Inbox has it too by the time the song lands there.
            guard let ref = AppleMusicMapping.palette(url, key: song.title).cover else { return }
            await CoverArtwork.shared.load(ref)
            guard !Task.isCancelled, let picture = CoverArtwork.shared.image(ref) else { return }
            let made = CoverCell.cells(picture, side: 158, pitch: 6, sheet: CGSize(width: 1, height: 1))
            self?.image = picture
            self?.cells = made.cells
            self?.cover = made.average.map { Color(uiColor: $0) }
        }
    }
}

@MainActor
private final class InboxListenTicker: NSObject {
    weak var visuals: InboxListenVisuals?
    init(_ v: InboxListenVisuals) { visuals = v }
    @objc func tick(_ link: CADisplayLink) {
        guard let visuals else { return link.invalidate() }
        visuals.tick(link)
    }
}

/// The stage's colours: the key's own, turning toward the found cover's (Android listenColors).
struct InboxListenColors {
    var page: Color
    var ink: Color
    var cover: Color
    var mark: Color
    var glyph: Color
    /// The panel around the stage, a little of the cover's colour in it.
    var ground: Color
    /// The song's words, read on what the page will be.
    var title: Color
    var line: Color

    init(_ c: AddPanelColors, cover found: Color?, tint: CGFloat) {
        let s = c.scheme, dark = c.dark
        let t = Double(addUnit(tint))
        cover = found ?? s.secondaryContainer
        ink = dark ? s.onPrimaryContainer : s.primary
        mark = ink
        glyph = dark ? s.primaryContainer : s.onPrimary
        let share = dark ? 0.4 : 0.36
        page = s.primaryContainer.mix(with: cover, by: share * t)
        ink = ink.mix(with: cover, by: (dark ? 0.5 : 0.6) * t)
        ground = c.ground.mix(with: cover, by: (dark ? 0.2 : 0.16) * t)
        let under = t > 0 ? s.primaryContainer.mix(with: cover, by: share) : s.primaryContainer
        title = Self.readable(s.onPrimaryContainer, on: under, 6)
        line = Self.readable(title.mix(with: under, by: 0.22), on: under, 4.5)
    }

    /// [ink], as far towards black or white as it takes to be read on [ground] at [contrast].
    static func readable(_ ink: Color, on ground: Color, _ contrast: Double) -> Color {
        let end: Color = Self.contrast(ground, .black) >= Self.contrast(ground, .white) ? .black : .white
        var share = 0.0, now = ink
        while Self.contrast(now, ground) < contrast, share < 1 {
            share += 0.05
            now = ink.mix(with: end, by: min(share, 1))
        }
        return now
    }

    static func contrast(_ a: Color, _ b: Color) -> Double {
        func light(_ c: Color) -> Double {
            let r = c.resolve(in: EnvironmentValues())
            return 0.2126 * Double(r.linearRed) + 0.7152 * Double(r.linearGreen) + 0.0722 * Double(r.linearBlue)
        }
        let x = light(a), y = light(b)
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }
}

struct InboxListenStage: View {
    var state: AddPanelState
    var recognize: InboxRecognizeModel.State
    var visuals: InboxListenVisuals
    var colors: InboxListenColors
    @ScaledMetric(relativeTo: .body) private var wordsHeight: CGFloat = 68

    /// The cover's box (its circle) and the share of it the cover has.
    static let artBox: CGFloat = 208
    static let coverShare: CGFloat = 158 / 208

    private var song: RecognizedSong? { if case .found(let song) = recognize { song } else { nil } }

    private var trouble: String? {
        switch recognize {
        case .noMatch: InboxRecognizeCopy.noMatch
        case .failed(let error): InboxRecognizeCopy.failure(error)
        default: nil
        }
    }

    var body: some View {
        switch recognize {
        case .rationale:
            asks(AddStageWords(InboxRecognizeCopy.micTitle,
                               body: InboxRecognizeCopy.micBody(Int(SongRecognition.maxListen.components.seconds)), icon: .panel(.listen)))
        case .denied:
            asks(AddStageWords(InboxRecognizeCopy.micDenied, icon: .panel(.listen)))
        default:
            field
        }
    }

    private func asks(_ words: AddStageWords) -> some View {
        words.opacity(addRamp(0.4, 0.9, state.now.moment.grow[AddKey.listen.rawValue]))
    }

    private var field: some View {
        let size = state.stageSize
        let said = trouble != nil || (song != nil && visuals.now.gather >= 0.85)
        let lifted = song != nil || trouble != nil
        return ZStack {
            InboxListenField(state: state, visuals: visuals, colors: colors, song: song, lift: lifted ? wordsHeight / 2 : 0,
                             box: min(size.height - wordsHeight - 24, Self.artBox))
                .animation(state.reduced ? nil : Yoin.slowSpatial, value: lifted)
            words(said)
        }
        .accessibilityElement(children: .contain)
    }

    private func words(_ said: Bool) -> some View {
        InboxListenWords(title: song?.title ?? trouble ?? "",
                         line: song.map { [$0.artist, $0.album ?? ""].filter { !$0.isEmpty }.joined(separator: " · ") } ?? "",
                         said: said, reduced: state.reduced, colors: colors)
    }
}

private struct InboxListenWords: View {
    var title: String
    var line: String
    var said: Bool
    var reduced: Bool
    var colors: InboxListenColors
    /// Kept while it goes.
    @State private var last: (String, String) = ("", "")

    var body: some View {
        let shown = said ? (title, line) : last
        VStack(spacing: 0) {
            Text(shown.0).yoinRole(Tokens.type.titleMedium).foregroundStyle(colors.title).lineLimit(shown.1.isEmpty ? 2 : 1)
            if !shown.1.isEmpty { Text(shown.1).yoinRole(Tokens.type.bodyMedium).foregroundStyle(colors.line).lineLimit(1) }
        }
        .multilineTextAlignment(.center)
        .padding(.horizontal, 24)
        // A song's two lines at the foot, words alone nearer the mark.
        .padding(.bottom, shown.1.isEmpty ? 48 : 16)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
        .opacity(said ? 1 : 0)
        .offset(y: said ? 0 : 16)
        .animation(reduced ? Yoin.effects : Yoin.spatial, value: said)
        .accessibilityElement(children: .combine)
        .accessibilityHidden(!said)
        .onChange(of: said) { _, said in
            guard said else { return }
            last = (title, line)
            AccessibilityNotification.Announcement([title, line].filter { !$0.isEmpty }.joined(separator: ", ")).post()
        }
    }
}

/// The field, the mark, and the found cover forming out of the field's dots.
private struct InboxListenField: View, @MainActor Animatable {
    var state: AddPanelState
    var visuals: InboxListenVisuals
    var colors: InboxListenColors
    var song: RecognizedSong?
    /// How far the middle has gone up for the words.
    var lift: CGFloat
    var box: CGFloat
    @Environment(\.addColors) private var panel

    var animatableData: CGFloat {
        get { lift }
        set { lift = newValue }
    }

    var body: some View {
        let v = visuals.now
        let size = state.stageSize
        let mid = CGPoint(x: size.width / 2, y: size.height / 2 - lift)
        let cover = coverRect(mid, v.emerge)
        let focus = v.gather > 0.001 ? CGPoint(x: cover.midX, y: cover.midY) : mid
        let grow = state.now.moment.grow[AddKey.listen.rawValue]
        ZStack {
            Rectangle().fill(.white)
                .colorEffect(ShaderLibrary.yoinRecognizeField(
                    .float2(size), .float(Float(v.time)), .float(Float(v.field)), .float(Float(v.gather)), .float(Float(v.breath)),
                    .float(Float(v.level)), .float2(focus), .float(panel.dark ? 1 : 0), .color(colors.page), .color(colors.ink)))
                // Closing, the key is its own colour again before it is the button.
                .opacity(addUnit(v.field * 4) * addRamp(0, 0.4, grow))
            Canvas { ctx, _ in
                drawMark(ctx, v, mid, grow)
                // The flight carries the cover from here; its circle goes as the panel draws in.
                if song != nil {
                    let taken = state.taken == "recognized"
                    drawFound(ctx, v, mid, cover, addRamp(0.15, 0.6, grow) * (taken ? addRamp(0.5, 1, state.now.moment.open) : 1), taken: taken)
                }
            }
            .accessibilityElement()
            .accessibilityLabel(song?.title ?? (visuals.now.breath > 0.5 ? InboxRecognizeCopy.listening : ""))
            icon(v, mid, grow)
            Color.clear
                .frame(width: cover.width, height: cover.height)
                .addFlightStart(state, "recognized", song != nil)
                .position(x: cover.midX, y: cover.midY)
        }
        .frame(width: size.width, height: size.height)
    }

    /// The cover's square: from the middle of its box to the box's lower trailing corner as its circle grows.
    private func coverRect(_ mid: CGPoint, _ emerge: CGFloat) -> CGRect {
        let side = box * InboxListenStage.coverShare
        let off = (box - side) / 2 * emerge
        return CGRect(x: mid.x - side / 2 + (state.mirrored ? -off : off), y: mid.y - side / 2 + off, width: side, height: side)
    }

    private func icon(_ v: InboxListenVisuals.Now, _ mid: CGPoint, _ grow: CGFloat) -> some View {
        let mark = addUnit(v.mark)
        return AddPanelSymbol(.listen, size: 56)
            .foregroundStyle(colors.glyph)
            .scaleEffect(addMix(0.5, 1, addRamp(0.25, 1, grow)) * addMix(0.4, 1, mark))
            .opacity(addRamp(0.1, 0.35, grow) * addRamp(0, 0.5, mark))
            // From its place on the key.
            .position(x: mid.x, y: mid.y - 14 * (1 - addRamp(0, 0.8, grow)))
            .accessibilityHidden(true)
    }

    private func drawMark(_ ctx: GraphicsContext, _ v: InboxListenVisuals.Now, _ mid: CGPoint, _ grow: CGFloat) {
        let shown = addUnit(v.mark) * addRamp(0.06, 0.9, grow) * (1 - 0.2 * v.quiet)
        cookie(ctx, mid, (60 + 6 * v.level) * shown, v.time * 0.5, colors.mark.mix(with: colors.page, by: 0.45 * Double(addUnit(v.quiet))))
    }

    private func cookie(_ ctx: GraphicsContext, _ mid: CGPoint, _ r: CGFloat, _ radians: Double, _ color: Color) {
        guard r > 0.5 else { return }
        let path = CookieShape(lobes: 12, depth: 0.12).path(in: CGRect(x: -r, y: -r, width: r * 2, height: r * 2))
            .applying(CGAffineTransform(rotationAngle: radians).concatenating(CGAffineTransform(translationX: mid.x, y: mid.y)))
        ctx.fill(path, with: .color(color))
    }

    private func drawFound(_ whole: GraphicsContext, _ v: InboxListenVisuals.Now, _ mid: CGPoint, _ cover: CGRect, _ alpha: CGFloat,
                           taken: Bool) {
        var ctx = whole
        ctx.opacity = alpha
        let e = v.emerge
        let shown = RecognizeField.smooth(Double(e))
        if e > 0.002 {
            let r = box / 2 * shown
            var c = ctx
            c.opacity = alpha * min(1, e * 1.6)
            c.fill(Path(ellipseIn: CGRect(x: mid.x - r, y: mid.y - r, width: r * 2, height: r * 2)), with: .color(colors.cover))
        }
        guard !taken else { return }
        guard let image = visuals.image else {
            // No cover anywhere: the mark at rest on its circle, rather than an empty square.
            guard song?.artworkURL == nil else { return }
            cookie(ctx, mid, box * 0.29 * shown, 0, colors.mark)
            return
        }
        let picture = ctx.resolve(Image(uiImage: image))
        let edge = Path(roundedRect: cover, cornerRadius: 8)
        if v.gather >= 0.999 {
            var c = ctx
            c.clip(to: edge)
            c.draw(picture, in: cover)
            return
        }
        guard v.gather > 0.003 else { return }
        // The dots are the cover's own cells: they arc in from anywhere on the field, turning from its ink to their colour, and
        // grow to whole print inside the cover's square, whose edge is there from the first grown one.
        let field = state.stageSize
        let across = CGFloat(26)
        let cell = cover.width / across
        let far = max(field.width, field.height, 1)
        let p = Double(v.gather) * 1.24
        let start = panel.dark ? colors.ink.mix(with: Color(red: 0.95, green: 0.95, blue: 0.99), by: 0.42) : colors.ink
        var grown = Path()
        for c in visuals.cells {
            let t = CGPoint(x: cover.minX + c.u * cover.width, y: cover.minY + c.v * cover.height)
            let s = CGPoint(x: c.sx * field.width, y: c.sy * field.height)
            let d = CGPoint(x: t.x - s.x, y: t.y - s.y)
            let away = min(hypot(d.x, d.y) / far, 1)
            let local = RecognizeField.smooth((p - (0.02 + 0.48 * Double(away) + 0.16 * c.lag)) / 0.5)
            guard local > 0 else { continue }
            let growth = RecognizeField.smooth((local - 0.7) / 0.3)
            if growth > 0 {
                let r = (0.22 + (0.62 - 0.22) * growth) * cell
                grown.addEllipse(in: CGRect(x: t.x - r, y: t.y - r, width: r * 2, height: r * 2))
                continue
            }
            let arc = sin(.pi * local) * 0.14 * (1 - 0.35 * Double(away))
            let x = s.x + d.x * local - d.y * arc, y = s.y + d.y * local + d.x * arc
            let r = 0.22 * (1.08 + 0.18 * (1 - local)) * cell
            ctx.fill(Path(ellipseIn: CGRect(x: x - r, y: y - r, width: r * 2, height: r * 2)),
                     with: .color(start.mix(with: c.color, by: min(1, local * 1.15)).opacity(RecognizeField.smooth(local / 0.14))))
        }
        guard !grown.isEmpty else { return }
        var c = ctx
        c.clip(to: edge)
        c.clip(to: grown)
        c.draw(picture, in: cover)
    }
}
