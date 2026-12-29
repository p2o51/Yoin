import SwiftUI

/// Every page's top, the album page's way (51, 2026-11-14: the top's gradient blur wasn't on every page; line
/// them all up with the album page). The album's strong progressive blur (`ProgressiveEdgeBlur(strong: true)`)
/// in the colour the page's background starts with, from the very top of the screen through the page's header
/// and a little past it: what scrolls up goes soft under it, with no hard edge, and over the page at rest it
/// reads as the page's own colour.
struct TopEdgeBlur: View {
    var tint: Color

    /// How far past the header's foot it runs out (the album's `headerContent + 4`).
    static let overhang: CGFloat = 4

    var body: some View {
        ProgressiveEdgeBlur(tint: tint, strong: true)
            .padding(.bottom, -Self.overhang)
            .ignoresSafeArea(edges: .top)
    }
}

extension View {
    /// On the content of a page's top safe-area bar: the album's top behind it, up through the status bar and
    /// `TopEdgeBlur.overhang` past the bar's foot. Off ([on] false) on a tip's demo phone, where a material
    /// would blur at the window's scale, over the phone's rim and the page around it.
    func topEdgeBlur(_ tint: Color, on: Bool = true) -> some View {
        background(alignment: .top) {
            if on { TopEdgeBlur(tint: tint) }
        }
    }
}

/// The top on iOS where the system's soft scroll edge does the blur (51, 2026-12-29: the top should blur as the
/// bottom does, up over the Dynamic Island, with the covers still faintly there; it replaces the album's strong
/// blur of 11-14). The system blurs what scrolls under the status bar and a page's top safe-area bar; the app
/// lays no material of its own over it.
///
/// The band before it stays where the system's edge can't stand in: Reduce Transparency, the solid surfaces, and
/// iOS 26, whose soft edge only fades what is under it, unblurred (a cover stayed sharp behind the clock), and
/// doesn't run at all on Home, which has no bar.
enum SoftTopEdge {
    static let systemBlurs: Bool = if #available(iOS 27, *) { true } else { false }

    static func keepsBand(solid: Bool, reduceTransparency: Bool, systemBlurs: Bool = SoftTopEdge.systemBlurs) -> Bool {
        solid || reduceTransparency || !systemBlurs
    }
}

/// The page's own colour at a height from the top of the screen: what an edge drawn over the page has to be made of,
/// or its foot shows as a band of another colour (51, 2026-12-29: "there is still a bit of colour left").
struct PageEdgeColor {
    /// At the top of the screen.
    var top: Color
    /// What the page's background has become [reach] points down, evenly; nil on a page of one colour.
    var below: Color? = nil
    var reach: CGFloat = 0

    func at(_ y: CGFloat) -> Color {
        guard let below, reach > 0 else { return top }
        return top.mix(with: below, by: Double(min(max(y / reach, 0), 1)), in: .device)
    }
}

/// What the system's edge doesn't give a page's header: enough of the page's colour behind its lines. The soft
/// edge dims less the further down it reaches, so over a white cover in dark (a black one in light) the title's
/// lines lost their contrast. Colour only, no material, and at every height the page's own, so over the page itself
/// it is nothing. Thin behind the clock, or the covers up there would be gone again; whole behind the lines; from
/// there one long ease to clear, gone well before the system's blur is (28 pt past a bar's foot, on iOS 27.2).
struct HeaderEdgeWash: View {
    var page: PageEdgeColor
    /// The status bar's height.
    var top: CGFloat
    /// The header's lines, from the status bar's foot down.
    var lines: ClosedRange<CGFloat>
    /// Where it is gone, from the status bar's foot down: the header's foot and a little past it.
    var foot: CGFloat

    /// Behind the clock and behind the lines. The second keeps the title about 3:1 over a black cover in light and
    /// the small line at 4.5:1 over a white one in dark.
    static let clock = 0.1
    static let title = 0.7

    /// How much, [y] points from the top of the screen.
    static func opacity(at y: CGFloat, top: CGFloat, lines: ClosedRange<CGFloat>, foot: CGFloat) -> Double {
        func eased(_ from: CGFloat, _ to: CGFloat) -> Double {
            let t = Double(min(max((y - from) / max(to - from, 1), 0), 1))
            return 0.5 * (1 - cos(.pi * t))
        }
        return (clock + (title - clock) * eased(top * 0.3, top + lines.lowerBound))
            * (1 - eased(top + lines.upperBound - 12, top + foot))
    }

    var body: some View {
        let height = top + foot, steps = 32
        LinearGradient(stops: (0...steps).map { i in
            let y = height * CGFloat(i) / CGFloat(steps)
            return .init(color: page.at(y).opacity(Self.opacity(at: y, top: top, lines: lines, foot: foot)),
                         location: y / height)
        }, startPoint: .top, endPoint: .bottom)
            .frame(height: height)
            .allowsHitTesting(false)
    }
}

/// The album page's header over what scrolls under it, by the same rule: the wash over the system's edge, or the
/// blur it had, where that stays. Laid from the very top of the screen.
struct AlbumHeaderEdge: View {
    var page: PageEdgeColor
    /// The status bar's height, and the header's under it.
    var top: CGFloat
    var header: CGFloat
    /// The band's own strength: strong over the pulled-up list, plain over the scrapbook.
    var strong: Bool
    /// A tip's demo phone has no system edge (it is drawn at the window's scale), so it keeps the band.
    var demo = false
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    /// The title and the small line under it (AlbumDetailView.header).
    static let lines: ClosedRange<CGFloat> = 6...54

    var body: some View {
        if demo || SoftTopEdge.keepsBand(solid: GlassLab.solidSurfaces, reduceTransparency: reduceTransparency) {
            ProgressiveEdgeBlur(tint: page.top, strong: strong)
                .frame(height: top + header + TopEdgeBlur.overhang)
        } else {
            HeaderEdgeWash(page: page, top: top, lines: Self.lines, foot: header + TopEdgeBlur.overhang)
        }
    }
}
