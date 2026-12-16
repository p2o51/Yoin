import SwiftUI
import YoinShared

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
    @State private var box: CGFloat = 0
    @State private var natural: CGFloat = 0
    @State private var start = Date()

    var body: some View {
        let overflow = natural > box + 0.5 && box > 0
        // Sized as a one-line Text is (its own width, no more than the room), so a frame read from it is
        // the words' (Now Playing's title morph); the full width is measured behind it.
        line
            .lineLimit(1)
            .hidden()
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { box = $0 }
            .background(alignment: .leading) {
                line.lineLimit(1).fixedSize().hidden()
                    .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { natural = $0 }
            }
            .overlay(alignment: .leading) {
                if overflow && !reduceMotion && !paused {
                    TimelineView(.animation(minimumInterval: 1.0 / 30.0)) { ctx in
                        let t = ctx.date.timeIntervalSince(start)
                        let x = Self.offset(at: t, natural: natural, box: box,
                                            velocity: velocity, initialDelay: initialDelay, repeatDelay: repeatDelay)
                        HStack(spacing: Self.spacing(box)) { line.fixedSize(); line.fixedSize() }
                            .offset(x: x)
                            .frame(width: box, alignment: .leading)
                            .clipped()
                            .mask {
                                if edgeFade > 0 {
                                    LinearGradient(
                                        stops: easedFade
                                            ? Self.easedEdgeStops(width: box, edgeFade: edgeFade, moving: t > initialDelay)
                                            : Self.edgeMaskStops(width: box, edgeFade: edgeFade, scrollOffset: x),
                                        startPoint: .leading,
                                        endPoint: .trailing
                                    )
                                } else {
                                    Color.white
                                }
                            }
                    }
                } else {
                    line.lineLimit(1).frame(width: box, alignment: .leading)
                }
            }
            .onChange(of: text) { _, _ in start = Date() }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(([text] + tags).joined(separator: ", "))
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
                     paused: Bool = false) -> some View {
        card(text, font: .gsf(role.size.cg, weight ?? Font.Weight(gsf: role.weight), display: YoinFont.isDisplayRole(role)),
             color: color, paused: paused)
            .tracking(role.letterSpacing.cg)
            .frame(minHeight: role.lineHeight.cg)
    }
}
