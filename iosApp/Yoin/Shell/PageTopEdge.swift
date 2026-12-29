import SwiftUI

extension View {
    /// Every page's top (51, 2026-12-29: the top should blur as the bottom does, on all pages). On a page's scroll view:
    /// [bar] stays put as its top safe-area bar, and what scrolls under it goes soft in the system's own edge, up to the
    /// top of the screen. [lines]: where the bar's bare text stands, from the bar's top down, if it has any (glass
    /// buttons and fields need nothing); the page's colour is laid behind it (HeaderEdgeWash). [on] false on a tip's
    /// demo phone, where the system would draw the edge at the window's scale, over the phone's rim.
    func pageTopBar(_ page: PageEdgeColor, lines: ClosedRange<CGFloat>? = nil, band: PageTopEdge.Band = .strong,
                    spacing: CGFloat? = nil, on: Bool = true, @ViewBuilder bar: () -> some View) -> some View {
        modifier(PageTopBar(page: page, lines: lines, band: band, spacing: spacing, on: on, bar: bar()))
    }

    func pageTopBar(_ color: Color, lines: ClosedRange<CGFloat>? = nil, band: PageTopEdge.Band = .strong,
                    spacing: CGFloat? = nil, on: Bool = true, @ViewBuilder bar: () -> some View) -> some View {
        pageTopBar(PageEdgeColor(top: color), lines: lines, band: band, spacing: spacing, on: on, bar: bar)
    }
}

private struct PageTopBar<Bar: View>: ViewModifier {
    var page: PageEdgeColor
    var lines: ClosedRange<CGFloat>?
    var band: PageTopEdge.Band
    var spacing: CGFloat?
    var on: Bool
    var bar: Bar
    /// How much of the wash is there: none at rest, whole once something is well under the bar. So it may run on
    /// past the bar's foot, as far as the system's blur does, and end without a line across a cover.
    @State private var scrolled: CGFloat = 0
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    private var keepsBand: Bool {
        SoftTopEdge.keepsBand(solid: GlassLab.solidSurfaces, reduceTransparency: reduceTransparency)
    }

    func body(content: Content) -> some View {
        content
            .scrollEdgeEffectStyle(.soft, for: .top)
            .onScrollGeometryChange(for: CGFloat.self) { g in
                lines == nil ? 0 : min(max((g.contentOffset.y + g.contentInsets.top) / 24, 0), 1)
            } action: { _, now in scrolled = now }
            .safeAreaBar(edge: .top, spacing: spacing) {
                bar.background {
                    if on {
                        PageTopEdge(page: page, lines: lines, band: band, washOverhang: PageTopEdge.blurOverhang)
                            .opacity(keepsBand ? 1 : scrolled)
                    }
                }
            }
    }
}

extension View {
    /// A sheet's head (its title, its search field) over the list under it: the list scrolls up under the head into the
    /// system's soft edge, as on a page. Where that edge can't stand in (SoftTopEdge), and on a tip's demo phone, the
    /// head stands above the list, which is cut at its foot. A head with a bare title gives the sheet's own colour,
    /// where it has one, to be laid behind the title's lines (HeaderEdgeWash): [titleInsets] is how far they stand
    /// from the head's top and from its foot. Opened from a page, the sheet has to be a `pageSheet`.
    func sheetHead(alignment: HorizontalAlignment = .leading, page: Color? = nil,
                   titleInsets: (top: CGFloat, bottom: CGFloat) = (0, 0),
                   @ViewBuilder head: () -> some View) -> some View {
        modifier(SheetHead(alignment: alignment, page: page, titleInsets: titleInsets, head: head()))
    }
}

private struct SheetHead<Head: View>: ViewModifier {
    var alignment: HorizontalAlignment
    var page: Color?
    var titleInsets: (top: CGFloat, bottom: CGFloat)
    var head: Head
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency
    @Environment(\.demoTargets) private var demoTargets

    func body(content: Content) -> some View {
        if demoTargets != nil
            || SoftTopEdge.keepsBand(solid: GlassLab.solidSurfaces, reduceTransparency: reduceTransparency) {
            VStack(alignment: alignment, spacing: 0) {
                head
                content
            }
        } else {
            content
                .scrollEdgeEffectStyle(.soft, for: .top)
                .safeAreaBar(edge: .top, alignment: alignment, spacing: 0) {
                    head.background {
                        if let page {
                            GeometryReader { geo in
                                let last = max(titleInsets.top, geo.size.height - titleInsets.bottom)
                                PageTopEdge(page: PageEdgeColor(top: page), lines: titleInsets.top...last)
                            }
                        }
                    }
                }
        }
    }
}

/// What the app itself draws behind a page's top bar, laid out as the bar's background: at most a little of the
/// page's colour behind its text, the blur being the system's; or, where the system's edge can't stand in
/// (SoftTopEdge), the app's own blur of 2026-11-14 in the page's colour, from the top of the screen to just past the
/// bar's foot. `pageTopBar` lays it; by hand only where the bar isn't the scroll view's own (the album page, whose
/// header floats over two pages) or steps aside for something (All Memories, the artist page).
struct PageTopEdge: View {
    /// The band's own strength: strong by default, plain over the album's scrapbook, dense on the Inbox's pages.
    enum Band { case plain, strong, dense }

    var page: PageEdgeColor
    var lines: ClosedRange<CGFloat>? = nil
    var band: Band = .strong
    /// The status bar's height, where the caller knows it better than the layout here does.
    var top: CGFloat? = nil
    /// How far past the bar's foot the wash runs out: hardly, or it would lie over the page's first lines at rest.
    /// Where the scroll fades it in it may run on, as far as the blur does or further.
    var washOverhang: CGFloat = 4
    /// How far past a bar's foot the system's soft edge blurs (iOS 27.2).
    static let blurOverhang: CGFloat = 28
    /// A tip's demo phone has no system edge, so it keeps the band.
    var demo = false
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    var body: some View {
        GeometryReader { geo in
            let top = top ?? geo.safeAreaInsets.top
            Group {
                if demo || SoftTopEdge.keepsBand(solid: GlassLab.solidSurfaces, reduceTransparency: reduceTransparency) {
                    ProgressiveEdgeBlur(tint: page.top, strong: band == .strong, dense: band == .dense)
                        .frame(height: top + geo.size.height + (band == .dense ? 10 : 4))
                } else if let lines {
                    HeaderEdgeWash(page: page, top: top, lines: lines, foot: geo.size.height + washOverhang)
                }
            }
            .offset(y: -top)
        }
        .allowsHitTesting(false)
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
/// there one long ease to clear, gone no later than the system's blur is (PageTopEdge.blurOverhang).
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
