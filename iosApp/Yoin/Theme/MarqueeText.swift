import SwiftUI
import YoinShared

/// Shared scroll-active gate injected into Home / Library scroll views so overflowing `MarqueeText`
/// instances pause during active drag/deceleration or programmatic scroll without invalidating the parent view's `body`.
@MainActor
@Observable
final class MarqueeScrollGate {
    var scrolling = false
    @ObservationIgnored private var idleTask: Task<Void, Never>?

    func noteScrollActivity() {
        if !scrolling { scrolling = true }
        idleTask?.cancel()
        idleTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .milliseconds(250))
            guard !Task.isCancelled, let self else { return }
            self.idleTask = nil
            if self.scrolling { self.scrolling = false }
        }
    }

    func setScrolling(_ active: Bool) {
        idleTask?.cancel()
        idleTask = nil
        if scrolling != active { scrolling = active }
    }
}

private struct MarqueePausedKey: EnvironmentKey {
    static let defaultValue = false
}

private struct MarqueeScrollGateKey: EnvironmentKey {
    static let defaultValue: MarqueeScrollGate? = nil
}

extension EnvironmentValues {
    /// Pauses descendant `MarqueeText` timelines while their surface is obscured (Now Playing, Search, sheets).
    var marqueePaused: Bool {
        get { self[MarqueePausedKey.self] }
        set { self[MarqueePausedKey.self] = newValue }
    }

    var marqueeScrollGate: MarqueeScrollGate? {
        get { self[MarqueeScrollGateKey.self] }
        set { self[MarqueeScrollGateKey.self] = newValue }
    }
}

/// One line that scrolls when it doesn't fit (Compose basicMarquee, as Android's Now Playing pill sets
/// it): still for [initialDelay], then it travels left at [velocity] with a copy following a third of
/// the box behind, rests [repeatDelay] each time the copy arrives, and goes on — forever. Text that fits
/// sits still, and so does everything under Reduce Motion (cut at the end instead).
struct MarqueeText: View {
    var text: String
    var font: Font
    var color: Color
    var velocity: CGFloat = 30
    var initialDelay: Double = 2.5
    var repeatDelay: Double = 2
    var edgeFade: CGFloat = 28
    /// Small tags after the text that travel with it as one unit (Now Playing's artist line on iOS, owner
    /// 2026-11-26 option B: the release's EP / Single and its version, `AlbumVersionTag`s in [tagScheme]).
    var tags: [String] = []
    var tagScheme: CoverScheme? = nil
    /// Pauses the timeline while the view is obscured (e.g. pill under Full Now Playing or a sheet).
    var paused: Bool = false
    /// Android `MarqueeText`'s edges (ui/component/MarqueeText.kt): an eased fade (0, 10, 35, 65, 90, 100 %) instead
    /// of a linear one, the trailing edge alone at rest, and both edges from the first move on (also through the
    /// rests between laps), as Compose's `marqueeFade` draws them.
    var easedFade = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.marqueePaused) private var envPaused
    @Environment(\.marqueeScrollGate) private var scrollGate
    @Environment(\.npMorph) private var npMorph
    /// Non-observed measurement box so non-overflowing titles (~70% of cells) never trigger
    /// a second `body` + `AttributeGraph` layout pass after initial geometry measurement.
    @State private var measure = MeasureBox()
    @State private var freezeBox = FreezeBox()
    @State private var overflowSize: OverflowSize? = nil
    @State private var isScrollVisible = true
    @State private var scrollingLap = false
    @State private var hasMoved = false
    @State private var lapStart = Date()

    private final class MeasureBox {
        var box: CGFloat = 0
        var natural: CGFloat = 0
    }

    /// Identity key for a marquee's pause/resume snapshot: text, tag count, and container width.
    struct ResumeKey: Equatable {
        var text: String
        var tagCount: Int
        var box: CGFloat

        func matches(_ other: ResumeKey) -> Bool {
            text == other.text && tagCount == other.tagCount && abs(box - other.box) <= 0.5
        }
    }

    /// Non-observed pause snapshot so pausing mid-lap (e.g. Now Playing opening Frame 1 or
    /// Home scroll start) freezes the marquee in place instead of snapping back to offset 0,
    /// while switching tracks, tags, or box width resets cleanly to offset 0.
    private final class FreezeBox {
        var offset: CGFloat = 0
        var moving: Bool = false
        var key: ResumeKey? = nil
        var lapKey: ResumeKey? = nil
    }

    private struct OverflowSize: Equatable {
        var box: CGFloat
        var natural: CGFloat
    }

    private struct CycleKey: Equatable {
        var active: Bool
        var text: String
        var tagCount: Int
        var boxQ: Int
        var naturalQ: Int
    }

    private func syncOverflow() {
        let b = measure.box, n = measure.natural
        let next: OverflowSize? = (n > b + 0.5 && b > 0)
            ? OverflowSize(box: b.rounded(), natural: n.rounded())
            : nil
        if next != overflowSize { overflowSize = next }
    }

    /// Pure decision: whether a paused/restarting marquee may resume from its saved mid-lap
    /// offset or must start fresh at offset 0 (text, tag count, or box width changed).
    static func resumeOffset(savedOffset: CGFloat, savedKey: ResumeKey?, currentKey: ResumeKey) -> CGFloat {
        guard let savedKey, savedKey.matches(currentKey), savedOffset < -0.5 else { return 0 }
        return savedOffset
    }

    /// Pure guard for the live `TimelineView` lap branch: only continues the active lap when
    /// the text, tag count, and box width still match the lap that started it.
    static func canContinueLap(active: Bool, scrollingLap: Bool, lapKey: ResumeKey?, currentKey: ResumeKey) -> Bool {
        guard active, scrollingLap, let lapKey else { return false }
        return lapKey.matches(currentKey)
    }

    private func recordOffset(_ x: CGFloat, key: ResumeKey) -> CGFloat {
        freezeBox.key = key
        freezeBox.offset = x
        freezeBox.moving = true
        return x
    }

    private func frozenSnapshot(for key: ResumeKey) -> (offset: CGFloat, moving: Bool) {
        let offset = Self.resumeOffset(savedOffset: freezeBox.offset, savedKey: freezeBox.key, currentKey: key)
        if offset == 0 {
            let sameKey = freezeBox.key.map { $0.matches(key) } ?? false
            if !sameKey {
                freezeBox.offset = 0
                freezeBox.moving = false
                freezeBox.key = key
                freezeBox.lapKey = nil
            }
        }
        return (offset, freezeBox.moving)
    }

    var body: some View {
        let overflow = overflowSize != nil
        let box = overflowSize?.box ?? 0
        let natural = overflowSize?.natural ?? 0
        let showMarqueeFace = Self.showsMarqueeFace(overflow: overflow, reduceMotion: reduceMotion)
        // Only read the scroll gate when this text actually overflows, so non-overflowing titles
        // never subscribe to scroll phase changes.
        let scrollActive = overflow ? (scrollGate?.scrolling ?? false) : false
        let morphPaused = overflow ? (npMorph?.mounted == false) : false
        let active = Self.isActive(overflow: overflow, reduceMotion: reduceMotion, paused: paused || morphPaused,
                                   envPaused: envPaused, scrollVisible: isScrollVisible, scrolling: scrollActive)
        let cycleKey = CycleKey(active: active, text: text, tagCount: tags.count,
                                boxQ: Int(box), naturalQ: Int(natural))
        let resumeKey = ResumeKey(text: text, tagCount: tags.count, box: box)
        // Sized as a one-line Text is (its own width, no more than the room), so a frame read from it is
        // the words' (Now Playing's title morph); the full width is measured behind it.
        // Non-overflowing titles and Reduce Motion render this primary `line` directly; overflowing
        // marquees keep their faded-edge strip mounted even while paused so pausing/resuming
        // (e.g. Now Playing collapse or Home scroll) never blinks or swaps ellipsis ↔ faded edge.
        line
            .lineLimit(1)
            .opacity(showMarqueeFace ? 0 : 1)
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { w in
                if abs(w - measure.box) > 0.5 {
                    measure.box = w
                    syncOverflow()
                }
            }
            .background(alignment: .leading) {
                line.lineLimit(1).fixedSize().hidden()
                    .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { w in
                        if abs(w - measure.natural) > 0.5 {
                            measure.natural = w
                            syncOverflow()
                        }
                    }
            }
            .overlay(alignment: .leading) {
                if showMarqueeFace {
                    Group {
                        if Self.canContinueLap(active: active, scrollingLap: scrollingLap,
                                               lapKey: freezeBox.lapKey, currentKey: resumeKey) {
                            let moving = Self.lapDuration(natural: natural, box: box, velocity: velocity)
                            TimelineView(.animation(minimumInterval: 1.0 / 30.0)) { ctx in
                                let elapsed = max(0, ctx.date.timeIntervalSince(lapStart))
                                let x = recordOffset(moving > 0 ? -CGFloat(min(elapsed, moving)) * velocity : 0, key: resumeKey)
                                marqueeStrip(box: box, offset: x, moving: true, scrolling: true)
                            }
                        } else {
                            // Resting during initialDelay / repeatDelay or paused mid-lap: holds exact
                            // frozen offset with zero 30 Hz ticks and zero snap-back on open Frame 1,
                            // while resetting immediately to 0 if text/tags/width changed.
                            let snap = frozenSnapshot(for: resumeKey)
                            let holdMoving = snap.moving || (active && hasMoved)
                            marqueeStrip(box: box, offset: snap.offset, moving: holdMoving, scrolling: snap.offset < -0.5)
                        }
                    }
                    .transaction { $0.animation = nil }
                }
            }
            .onScrollVisibilityChange(threshold: 0.01) { visible in
                if visible != isScrollVisible { isScrollVisible = visible }
            }
            .task(id: cycleKey) {
                scrollingLap = false
                guard cycleKey.active else { return }
                let moving = Self.lapDuration(natural: natural, box: box, velocity: velocity)
                guard moving > 0.01 else { return }
                let resume = Self.resumeOffset(savedOffset: freezeBox.offset, savedKey: freezeBox.key, currentKey: resumeKey)
                if resume < -0.5 {
                    let already = Double(-resume / velocity)
                    let remaining = max(0, moving - already)
                    hasMoved = true
                    lapStart = Date().addingTimeInterval(-already)
                    freezeBox.lapKey = resumeKey
                    scrollingLap = true
                    if remaining > 0.01 {
                        try? await Task.sleep(for: .seconds(remaining))
                    }
                    guard !Task.isCancelled else { return }
                    scrollingLap = false
                    freezeBox.offset = 0
                    freezeBox.moving = true
                    freezeBox.key = resumeKey
                    freezeBox.lapKey = nil
                    if repeatDelay > 0 {
                        try? await Task.sleep(for: .seconds(repeatDelay))
                    }
                } else {
                    freezeBox.offset = 0
                    freezeBox.moving = false
                    freezeBox.key = resumeKey
                    freezeBox.lapKey = nil
                    hasMoved = false
                    if initialDelay > 0 {
                        try? await Task.sleep(for: .seconds(initialDelay))
                    }
                }
                while !Task.isCancelled {
                    hasMoved = true
                    lapStart = Date()
                    freezeBox.lapKey = resumeKey
                    scrollingLap = true
                    try? await Task.sleep(for: .seconds(moving))
                    guard !Task.isCancelled else { break }
                    scrollingLap = false
                    freezeBox.offset = 0
                    freezeBox.moving = true
                    freezeBox.key = resumeKey
                    freezeBox.lapKey = nil
                    if repeatDelay > 0 {
                        try? await Task.sleep(for: .seconds(repeatDelay))
                    }
                }
                scrollingLap = false
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(([text] + tags).joined(separator: ", "))
    }

    @ViewBuilder
    private func marqueeStrip(box: CGFloat, offset x: CGFloat, moving: Bool, scrolling: Bool) -> some View {
        let content = Group {
            if scrolling {
                HStack(spacing: Self.spacing(box)) { line.fixedSize(); line.fixedSize() }
                    .offset(x: x)
            } else {
                line.fixedSize()
            }
        }
        .frame(width: box, alignment: .leading)
        .clipped()

        if edgeFade > 0 {
            content.mask {
                LinearGradient(
                    stops: easedFade
                        ? Self.easedEdgeStops(width: box, edgeFade: edgeFade, moving: moving)
                        : Self.edgeMaskStops(width: box, edgeFade: edgeFade, scrollOffset: x),
                    startPoint: .leading,
                    endPoint: .trailing
                )
            }
        } else {
            content
        }
    }

    /// Whether the faded-edge marquee face should remain mounted (independent of transient pause
    /// states like `envPaused` or active scrolling so the text never blinks or swaps ellipsis ↔ fade).
    static func showsMarqueeFace(overflow: Bool, reduceMotion: Bool) -> Bool {
        overflow && !reduceMotion
    }

    /// Whether a marquee should actively run its rest/scroll cycle and 30 Hz scroll timeline.
    static func isActive(overflow: Bool, reduceMotion: Bool, paused: Bool,
                         envPaused: Bool, scrollVisible: Bool, scrolling: Bool) -> Bool {
        overflow && !reduceMotion && !paused && !envPaused && scrollVisible && !scrolling
    }

    /// Duration in seconds of one active scroll lap (`travel / velocity`).
    static func lapDuration(natural: CGFloat, box: CGFloat, velocity: CGFloat) -> Double {
        let travel = natural + spacing(box)
        guard travel > 0, velocity > 0 else { return 0 }
        return Double(travel / velocity)
    }

    @ViewBuilder private var line: some View {
        if let tagScheme, !tags.isEmpty {
            HStack(spacing: 6) {
                Text(text).font(font).foregroundStyle(color)
                ForEach(Array(tags.enumerated()), id: \.offset) { _, tag in
                    AlbumVersionTag(version: tag, scheme: tagScheme).fixedSize()
                }
            }
        } else {
            Text(text).font(font).foregroundStyle(color)
        }
    }

    /// Soft leading/trailing fade mask stops matching Android's 28dp edge fade (`horizontalFadeMask`).
    static func edgeMaskStops(width: CGFloat, edgeFade: CGFloat, scrollOffset: CGFloat) -> [Gradient.Stop] {
        guard width > 1, edgeFade > 0 else {
            return [.init(color: .white, location: 0), .init(color: .white, location: 1)]
        }
        let fadeFraction = min(0.35, edgeFade / width)
        let leadingTransparent = scrollOffset < -0.5
        if leadingTransparent {
            return [
                .init(color: .clear, location: 0),
                .init(color: .white, location: fadeFraction),
                .init(color: .white, location: 1 - fadeFraction),
                .init(color: .clear, location: 1),
            ]
        }
        return [
            .init(color: .white, location: 0),
            .init(color: .white, location: 1 - fadeFraction),
            .init(color: .clear, location: 1),
        ]
    }

    /// Android `marqueeFade`'s ramp: alpha 0, 0.104, 0.352, 0.648, 0.896, 1 over the edge (at most half the box).
    static let easedRamp: [Double] = [0, 0.104, 0.352, 0.648, 0.896, 1]

    /// Android `marqueeFade`: the trailing edge fades at rest, both edges once the line has started moving.
    static func easedEdgeStops(width: CGFloat, edgeFade: CGFloat, moving: Bool) -> [Gradient.Stop] {
        guard width > 1, edgeFade > 0 else {
            return [.init(color: .white, location: 0), .init(color: .white, location: 1)]
        }
        let edge = min(edgeFade, width / 2) / width
        let n = Double(easedRamp.count - 1)
        var stops: [Gradient.Stop] = []
        if moving {
            for (i, a) in easedRamp.enumerated() {
                stops.append(.init(color: .white.opacity(a), location: edge * Double(i) / n))
            }
        } else {
            stops.append(.init(color: .white, location: 0))
        }
        for (i, a) in easedRamp.reversed().enumerated() {
            stops.append(.init(color: .white.opacity(a), location: 1 - edge + edge * Double(i) / n))
        }
        return stops
    }

    /// Android's `MarqueeText` (ui/component/MarqueeText.kt), which Home's shelf cards, Library's album grid, the
    /// Activities cards and Memories use: still for 1.2 s, then 30 pt/s with a third of the box between laps,
    /// 1.8 s rests, an 18 pt eased fade at the clipped edges. (Now Playing's title and pill run Compose's
    /// `basicMarquee` with their own delays and a 28 pt fade, the defaults above.)
    static func card(_ text: String, font: Font, color: Color, paused: Bool = false) -> MarqueeText {
        MarqueeText(text: text, font: font, color: color, velocity: 30, initialDelay: 1.2, repeatDelay: 1.8,
                    edgeFade: 18, paused: paused, easedFade: true)
    }

    /// The gap before the copy: a third of the box (MarqueeSpacing.fractionOfContainer(1/3)).
    static func spacing(_ box: CGFloat) -> CGFloat { box / 3 }

    /// Where the line is [t] seconds after it was set: 0 through the first delay, then one travel of
    /// width + spacing at [velocity], a rest, again.
    static func offset(at t: Double, natural: CGFloat, box: CGFloat, velocity: CGFloat,
                       initialDelay: Double, repeatDelay: Double) -> CGFloat {
        let travel = natural + spacing(box)
        guard travel > 0, velocity > 0, t > initialDelay else { return 0 }
        let moving = Double(travel / velocity)
        let phase = (t - initialDelay).truncatingRemainder(dividingBy: moving + repeatDelay)
        return phase >= moving ? 0 : -CGFloat(phase) * velocity
    }
}

extension MarqueeText {
    /// [card] in a type role, for a line that was `Text(…).yoinRole(role).lineLimit(1)` (yoinRole's font,
    /// tracking and line box): where a name used to end in "…" (YOI-71).
    static func card(_ text: String, role: YoinTokens.TypographyStyle, weight: Font.Weight? = nil, color: Color,
                     paused: Bool = false, limit: CGFloat? = nil) -> some View {
        card(text, font: .gsf(YoinFont.roleSize(role, limit: limit), weight ?? Font.Weight(gsf: role.weight), display: YoinFont.isDisplayRole(role)),
             color: color, paused: paused)
            .tracking(role.letterSpacing.cg)
            .frame(minHeight: role.lineHeight.cg)
    }
}
