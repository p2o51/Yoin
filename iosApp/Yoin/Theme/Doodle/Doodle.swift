import SwiftUI

/*
 * The app's hand-drawn doodles, in one hand (Android ui/component/doodle/Doodle.kt, owner 2026-10-08 and
 * 2026-12-02): the Note page's empty drawings and the empty / error states' doodles all draw with what is here.
 *
 * - Every drawing sits in one 260 × 170 box (`Doodle.box`); the view scales it to its width.
 * - Lines are a few weights (`DoodleWeight`): outlines 2.4, writing 3, the long ribbon 3.2, bold marks 5; round
 *   caps and joins. The wobble is in the paths themselves: no edge is ruled, each is a slightly bent cubic.
 * - Colours are theme roles (`DoodleInk`) read off the page's `CoverScheme`, so a doodle follows the playing
 *   palette and light / dark like the rest of the page.
 * - Strokes draw themselves in order on effects springs (no overshoot: a stroke never draws past its end);
 *   fills pop in on the expressive spatial spring. Once drawn a doodle rests (a caret blinks a few times, then
 *   stays), so an idle empty page asks for no frames. Reduce Motion: drawn, still.
 */

/// The doodles' coordinate box and sizes.
enum Doodle {
    /// The drawings' coordinate box; a doodle is shown at this aspect ratio.
    static let box = CGSize(width: 260, height: 170)
    /// How wide a page's empty-state doodle gets (Android DoodleMaxWidth).
    static let maxWidth: CGFloat = 220
    /// Caret blinks once drawn (Android DoodleCaretBlinks), each half this long.
    static let caretBlinks = 3
    static let caretBlinkMs = 500
    /// Paper is the page's surface with this much tertiaryContainer in it (Android PaperTint).
    static let paperTint = 0.45

    /// The size a doodle takes in `width` × `height` with `reserve` kept under it for its words: as wide as
    /// `widest` allows, or nil when the box is too short to hold it (a landscape phone, the keyboard up).
    /// A nil `height` (a scroll view's) always has room.
    static func size(width: CGFloat, height: CGFloat?, reserve: CGFloat, widest: CGFloat = maxWidth) -> CGSize? {
        let w = max(0, min(width, widest))
        let h = w * box.height / box.width
        if let height, height < h + reserve { return nil }
        return CGSize(width: w, height: h)
    }
}

/// The theme role a doodle mark is drawn in.
enum DoodleInk: String, Sendable, CaseIterable {
    case primary, secondary, tertiary, paper, outline

    func color(_ scheme: CoverScheme) -> Color {
        switch self {
        case .primary: scheme.primary
        case .secondary: scheme.secondary
        case .tertiary: scheme.tertiary
        // A tint of paper, not a block of accent: tertiaryContainer is loud on some playing palettes, so it is
        // mixed into the page's own surface (Compose lerp: Oklab, SwiftUI's perceptual space).
        case .paper: scheme.surfaceContainerHigh.mix(with: scheme.tertiaryContainer, by: Doodle.paperTint, in: .perceptual)
        case .outline: scheme.outlineVariant
        }
    }
}

/// The doodles' line weights, in box units.
enum DoodleWeight {
    /// Outlines: sheets, sleeves, frames, motion ticks.
    static let outline: CGFloat = 2.4
    /// Writing on a sheet, stems, carets.
    static let line: CGFloat = 3
    /// A long ribbon or wave.
    static let ribbon: CGFloat = 3.2
    /// Bold marks (the app mark's arrows, a magnifier's handle).
    static let bold: CGFloat = 5
}

/// Where a mark's outline comes from: path data as Android writes it, or one of its helpers.
enum DoodleGeometry: Hashable, Sendable {
    /// SVG path data, copied from Android.
    case d(String)
    /// Android `circle(cx, cy, r)`: four cubics from the top, clockwise (one stroke).
    case circle(cx: CGFloat, cy: CGFloat, r: CGFloat)
    /// Android `doodleDot(x, y, radius)`: a filled dot.
    case dot(x: CGFloat, y: CGFloat, r: CGFloat)
    /// Android `doodleSparkle(Offset(x, y), radius)`: a four-point sparkle.
    case sparkle(cx: CGFloat, cy: CGFloat, r: CGFloat)

    var path: Path {
        switch self {
        case .d(let d):
            return DoodlePath.parse(d)
        case .circle(let cx, let cy, let r):
            let k = r * 0.552
            var p = Path()
            p.move(to: CGPoint(x: cx, y: cy - r))
            p.addCurve(to: CGPoint(x: cx + r, y: cy), control1: CGPoint(x: cx + k, y: cy - r), control2: CGPoint(x: cx + r, y: cy - k))
            p.addCurve(to: CGPoint(x: cx, y: cy + r), control1: CGPoint(x: cx + r, y: cy + k), control2: CGPoint(x: cx + k, y: cy + r))
            p.addCurve(to: CGPoint(x: cx - r, y: cy), control1: CGPoint(x: cx - k, y: cy + r), control2: CGPoint(x: cx - r, y: cy + k))
            p.addCurve(to: CGPoint(x: cx, y: cy - r), control1: CGPoint(x: cx - r, y: cy - k), control2: CGPoint(x: cx - k, y: cy - r))
            return p
        case .dot(let x, let y, let r):
            // Android writes it as two half-circle arcs; the same path data here.
            return DoodlePath.parse("M\(x - r) \(y) a\(r) \(r) 0 1 0 \(r * 2) 0 a\(r) \(r) 0 1 0 \(-r * 2) 0 Z")
        case .sparkle(let cx, let cy, let radius):
            let k = radius * 0.13, m = radius * 0.3
            var p = Path()
            p.move(to: CGPoint(x: cx, y: cy - radius))
            p.addCurve(to: CGPoint(x: cx + radius, y: cy), control1: CGPoint(x: cx + k, y: cy - m), control2: CGPoint(x: cx + m, y: cy - k))
            p.addCurve(to: CGPoint(x: cx, y: cy + radius), control1: CGPoint(x: cx + m, y: cy + k), control2: CGPoint(x: cx + k, y: cy + m))
            p.addCurve(to: CGPoint(x: cx - radius, y: cy), control1: CGPoint(x: cx - k, y: cy + m), control2: CGPoint(x: cx - m, y: cy + k))
            p.addCurve(to: CGPoint(x: cx, y: cy - radius), control1: CGPoint(x: cx - m, y: cy - k), control2: CGPoint(x: cx - k, y: cy - m))
            p.closeSubpath()
            return p
        }
    }
}

/// One mark of a doodle, in the order it draws itself in (`delayMs` after the doodle starts).
struct DoodleMark: Equatable, Sendable {
    enum Kind: Equatable, Sendable {
        /// A stroke that draws itself along its path; `long` ones take the slow effects spring.
        case line(width: CGFloat, long: Bool)
        /// A filled shape that pops in from its centre (turned `rotation` degrees about it).
        case fill(rotation: CGFloat)
        /// A caret that fades in, then blinks `Doodle.caretBlinks` times.
        case caret(width: CGFloat)
    }

    var kind: Kind
    var geometry: DoodleGeometry
    var ink: DoodleInk
    var delayMs: Int

    static func line(_ d: String, _ ink: DoodleInk, _ width: CGFloat, _ delayMs: Int, long: Bool = false) -> DoodleMark {
        DoodleMark(kind: .line(width: width, long: long), geometry: .d(d), ink: ink, delayMs: delayMs)
    }
    static func line(_ geometry: DoodleGeometry, _ ink: DoodleInk, _ width: CGFloat, _ delayMs: Int, long: Bool = false) -> DoodleMark {
        DoodleMark(kind: .line(width: width, long: long), geometry: geometry, ink: ink, delayMs: delayMs)
    }
    static func fill(_ d: String, _ ink: DoodleInk, delayMs: Int, rotation: CGFloat = 0) -> DoodleMark {
        DoodleMark(kind: .fill(rotation: rotation), geometry: .d(d), ink: ink, delayMs: delayMs)
    }
    static func fill(_ geometry: DoodleGeometry, _ ink: DoodleInk, delayMs: Int, rotation: CGFloat = 0) -> DoodleMark {
        DoodleMark(kind: .fill(rotation: rotation), geometry: geometry, ink: ink, delayMs: delayMs)
    }
    static func caret(_ d: String, _ ink: DoodleInk, _ width: CGFloat, _ delayMs: Int) -> DoodleMark {
        DoodleMark(kind: .caret(width: width), geometry: .d(d), ink: ink, delayMs: delayMs)
    }
}

/// How a doodle moves: the springs per mark, when the caret blinks, and when it doesn't move at all.
enum DoodleMotion {
    /// Drawn and still: Reduce Motion (and, in debug, `-doodleStill YES` for screenshots).
    static func isStill(reduceMotion: Bool) -> Bool {
        if reduceMotion { return true }
        #if DEBUG
        return UserDefaults.standard.bool(forKey: "doodleStill")
        #else
        return false
        #endif
    }

    /// What a mark shows: its stored progress, or all of it when the doodle is still.
    static func shown(_ progress: CGFloat, still: Bool) -> CGFloat { still ? 1 : progress }

    /// The spring a mark draws in on: fills pop on the expressive spatial spring, long strokes take the slow
    /// effects spring, the rest the default one (Android Doodle: pop / longStroke / shortStroke).
    @MainActor static func animation(for mark: DoodleMark) -> Animation {
        switch mark.kind {
        case .fill: Yoin.spatial
        case .line(_, let long) where long: Yoin.slowEffects
        default: Yoin.effects
        }
    }

    /// When a doodle's caret starts blinking: once the last mark has had time to land.
    static func blinkStartMs(_ marks: [DoodleMark]) -> Int {
        (marks.map(\.delayMs).max() ?? 0) + 900
    }

    /// Debug slow motion stretches the waits as it does the springs.
    static func scaled(_ ms: Int) -> Duration { .milliseconds(Int(Double(ms) / LaunchConfig.animationSpeed)) }
}

/// `marks` drawn into the 260 × 170 box scaled to the view's width; the view keeps that aspect ratio. The draw-in
/// restarts when `drawKey` changes. Decorative: the words beside each doodle say the same.
struct DoodleView: View {
    var marks: [DoodleMark]
    var scheme: CoverScheme
    var drawKey: AnyHashable = 0

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let still = DoodleMotion.isStill(reduceMotion: reduceMotion)
        let blinkAt = DoodleMotion.blinkStartMs(marks)
        ZStack {
            ForEach(marks.indices, id: \.self) { i in
                DoodleMarkView(mark: marks[i], path: DoodleCache.path(marks[i].geometry),
                               color: marks[i].ink.color(scheme), still: still, drawKey: drawKey, blinkAtMs: blinkAt)
            }
        }
        .aspectRatio(Doodle.box.width / Doodle.box.height, contentMode: .fit)
        .accessibilityHidden(true)
    }
}

/// Parsed outlines, kept: a doodle's marks parse once per app run, not on every body pass.
@MainActor
enum DoodleCache {
    private static var paths: [DoodleGeometry: Path] = [:]
    static func path(_ g: DoodleGeometry) -> Path {
        if let hit = paths[g] { return hit }
        let p = g.path
        paths[g] = p
        return p
    }
}

/// One mark with its own progress, so each draws in on its own spring and delay.
private struct DoodleMarkView: View {
    var mark: DoodleMark
    var path: Path
    var color: Color
    var still: Bool
    var drawKey: AnyHashable
    var blinkAtMs: Int

    @State private var progress: CGFloat = 0
    @State private var caretOn = true
    @State private var drawnKey: AnyHashable?

    private struct RunKey: Hashable { var key: AnyHashable; var still: Bool }

    var body: some View {
        let p = DoodleMotion.shown(progress, still: still)
        Group {
            switch mark.kind {
            case .line(let width, _):
                DoodleStrokeShape(path: path, width: width, progress: p).fill(color)
            case .fill(let rotation):
                DoodlePopShape(path: path, rotation: rotation, progress: p)
                    .fill(color)
                    .opacity(Double(min(max(p, 0), 1)))
            case .caret(let width):
                DoodleStrokeShape(path: path, width: width, progress: 1)
                    .fill(color)
                    .opacity(Double(min(max(p, 0), 1)) * (caretOn || still ? 1 : 0))
            }
        }
        .task(id: RunKey(key: drawKey, still: still)) { await run() }
    }

    private func run() async {
        if still {
            // Reduce Motion arriving mid-draw: the drawing is finished at once (shown as 1 already).
            drawnKey = drawKey
            set(progress: 1, caret: true)
            return
        }
        if drawnKey == drawKey { return } // drawn once for this key: it rests
        if drawnKey != nil {
            // A new drawing (another song's Note doodle): from blank again.
            set(progress: 0, caret: true)
            try? await Task.sleep(for: .milliseconds(16))
        }
        drawnKey = drawKey
        let delay = Double(mark.delayMs) / 1000 / LaunchConfig.animationSpeed
        withAnimation(DoodleMotion.animation(for: mark).delay(delay)) { progress = 1 }
        guard case .caret = mark.kind else { return }
        // Once the drawing has landed, the caret blinks a few times, then stays.
        try? await Task.sleep(for: DoodleMotion.scaled(blinkAtMs))
        for _ in 0..<Doodle.caretBlinks {
            try? await Task.sleep(for: DoodleMotion.scaled(Doodle.caretBlinkMs))
            guard !Task.isCancelled else { break }
            set(progress: 1, caret: false)
            try? await Task.sleep(for: DoodleMotion.scaled(Doodle.caretBlinkMs))
            set(progress: 1, caret: true)
        }
        set(progress: 1, caret: true)
    }

    private func set(progress value: CGFloat, caret: Bool) {
        var t = Transaction()
        t.disablesAnimations = true
        withTransaction(t) {
            progress = value
            caretOn = caret
        }
    }
}

/// A line drawn from its start to `progress` of its length, `width` box units wide, round caps and joins.
private struct DoodleStrokeShape: Shape {
    var path: Path
    var width: CGFloat
    var progress: CGFloat

    var animatableData: CGFloat {
        get { progress }
        set { progress = newValue }
    }

    func path(in rect: CGRect) -> Path {
        let shown = min(max(progress, 0), 1)
        guard shown > 0 else { return Path() }
        let unit = rect.width / Doodle.box.width
        let scaled = path.applying(CGAffineTransform(translationX: rect.minX, y: rect.minY).scaledBy(x: unit, y: unit))
        let trimmed = shown >= 1 ? scaled : scaled.trimmedPath(from: 0, to: shown)
        return trimmed.strokedPath(StrokeStyle(lineWidth: width * unit, lineCap: .round, lineJoin: .round))
    }
}

/// A filled shape popping in on `progress`: scaled from its centre, turned `rotation` degrees about it.
private struct DoodlePopShape: Shape {
    var path: Path
    var rotation: CGFloat
    var progress: CGFloat

    var animatableData: CGFloat {
        get { progress }
        set { progress = newValue }
    }

    func path(in rect: CGRect) -> Path {
        guard progress > 0 else { return Path() }
        let unit = rect.width / Doodle.box.width
        let b = path.boundingRect
        let c = CGPoint(x: b.midX, y: b.midY)
        // About the centre: scale (the spring may overshoot a little), then turn; then into the view's box.
        let local = CGAffineTransform(translationX: -c.x, y: -c.y)
            .concatenating(CGAffineTransform(rotationAngle: rotation * .pi / 180))
            .concatenating(CGAffineTransform(scaleX: progress, y: progress))
            .concatenating(CGAffineTransform(translationX: c.x, y: c.y))
            .concatenating(CGAffineTransform(scaleX: unit, y: unit))
            .concatenating(CGAffineTransform(translationX: rect.minX, y: rect.minY))
        return path.applying(local)
    }
}

/// `content` in a column with a doodle over it, `spacing` apart. The doodle is as wide as `widest` allows and
/// drops out when the height offered can't hold it over the room `content` needs (at least `reserve`, more when
/// Dynamic Type makes the words taller): a landscape phone, a short window, the keyboard up.
/// Give it the area to centre in (`.frame(maxWidth: .infinity, maxHeight: .infinity)`); in a scroll view it
/// always has room. Android EmptyDoodleColumn.
struct DoodleColumn<Content: View>: View {
    var marks: [DoodleMark]
    var scheme: CoverScheme
    var drawKey: AnyHashable = 0
    var reserve: CGFloat
    var widest: CGFloat = Doodle.maxWidth
    var spacing: CGFloat = 16
    var alignment: HorizontalAlignment = .center
    @ViewBuilder var content: Content

    var body: some View {
        DoodleColumnLayout(reserve: reserve, widest: widest, spacing: spacing, leading: alignment == .leading) {
            DoodleView(marks: marks, scheme: scheme, drawKey: drawKey)
            VStack(alignment: alignment, spacing: 0) { content }
        }
    }
}

/// The doodle over its words, the pair centred in what it is given (leading: at its start).
struct DoodleColumnLayout: Layout {
    var reserve: CGFloat
    var widest: CGFloat
    var spacing: CGFloat
    var leading = false

    private struct Measured { var doodle: CGSize?; var content: CGSize }

    private func measure(_ proposal: ProposedViewSize, _ subviews: Subviews) -> Measured {
        let content = subviews[1].sizeThatFits(ProposedViewSize(width: proposal.width, height: nil))
        let room = max(content.height, reserve) + spacing
        let doodle = Doodle.size(width: proposal.width ?? widest, height: proposal.height, reserve: room, widest: widest)
        return Measured(doodle: doodle.flatMap { $0.width > 0 ? $0 : nil }, content: content)
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let m = measure(proposal, subviews)
        let width = max(m.doodle?.width ?? 0, m.content.width)
        // With the doodle, the room kept for the words counts too: offered its own size back (a ZStack, a
        // transition), the column must still fit the doodle, or it would drop it on the second pass.
        let height = m.doodle.map { $0.height + spacing + max(m.content.height, reserve) } ?? m.content.height
        return CGSize(width: width, height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        // The proposal (the room offered), not the bounds (the room taken): the same answer sizeThatFits gave.
        let m = measure(ProposedViewSize(width: proposal.width ?? bounds.width, height: proposal.height), subviews)
        // The pair (doodle and words) centred in what the column took.
        let shown = (m.doodle.map { $0.height + spacing } ?? 0) + m.content.height
        var y = bounds.minY + max(0, (bounds.height - shown) / 2)
        func x(_ w: CGFloat) -> CGFloat { leading ? bounds.minX : bounds.midX - w / 2 }
        if let d = m.doodle {
            subviews[0].place(at: CGPoint(x: x(d.width), y: y), proposal: ProposedViewSize(d))
            y += d.height + spacing
        } else {
            // Too short for it: it takes no room (and draws nothing at no size).
            subviews[0].place(at: CGPoint(x: bounds.midX, y: bounds.minY), proposal: .zero)
        }
        subviews[1].place(at: CGPoint(x: x(m.content.width), y: y),
                          proposal: ProposedViewSize(width: bounds.width, height: m.content.height))
    }
}
