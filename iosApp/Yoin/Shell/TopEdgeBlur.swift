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

/// What the system's edge doesn't give a page's header: enough of the page's colour behind its two lines. The soft
/// edge dims less the further down it reaches, so over a white cover in dark (a black one in light) the title's
/// lines lost their contrast. Colour only, no material, and at rest the page's own colour over itself. It grows as
/// the system's dimming falls off, thin behind the clock and whole behind the lines, or the covers up there would
/// be gone again; under the lines it eases to clear.
struct HeaderEdgeWash: View {
    var tint: Color

    /// How much, from the top of the screen to the header's foot. The most is what keeps the title about 3:1 over
    /// a black cover in light and the small line at 4.5:1 over a white one in dark.
    static let stops: [(location: Double, opacity: Double)] = [
        (0, 0.1), (0.2, 0.18), (0.32, 0.42), (0.44, 0.66), (0.55, 0.7), (0.78, 0.64),
        (0.87, 0.36), (0.94, 0.1), (1, 0),
    ]

    var body: some View {
        LinearGradient(stops: Self.stops.map { .init(color: tint.opacity($0.opacity), location: $0.location) },
                       startPoint: .top, endPoint: .bottom)
            .allowsHitTesting(false)
    }
}

/// The album page's header over what scrolls under it, by the same rule: the wash over the system's edge, or
/// [band], the blur it had, where that stays.
struct AlbumHeaderEdge: View {
    var tint: Color
    /// The band's own strength: strong over the pulled-up list, plain over the scrapbook.
    var strong: Bool
    /// A tip's demo phone has no system edge (it is drawn at the window's scale), so it keeps the band.
    var demo = false
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    var body: some View {
        if demo || SoftTopEdge.keepsBand(solid: GlassLab.solidSurfaces, reduceTransparency: reduceTransparency) {
            ProgressiveEdgeBlur(tint: tint, strong: strong)
        } else {
            HeaderEdgeWash(tint: tint)
        }
    }
}
