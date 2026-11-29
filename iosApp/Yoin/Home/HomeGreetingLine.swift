import SwiftUI

/*
 * The right side of Home's one-row header (Android ui/home/HomeGreetingTitle.kt `HomeGreetingLine`, owner
 * 2026-11-27: one row instead of a greeting over "Home", saving a line of height): the greeting for the time
 * of day (or today's on-device line), titleMedium in the rounded cut, onSurfaceVariant, right-aligned 8 pt
 * before the account button. It wraps to two balanced lines at most when the row is narrow (Android
 * `LineBreak.Heading`), then ends in an ellipsis.
 *
 * It gives way to whatever shares the span between the title and the account button:
 * - edit mode: it fades with the header icons through P (gone by P .5); "Edit Home" overhangs into its place;
 * - the Memories bubble: it fades with the title as the bubble unrolls and comes back as it flies away
 *   (Android `greetingAway`; out of the island, as the title does — `BubbleTitleShift`);
 * - Spotify's elsewhere pill: it steps aside on the effects spring for the pill's 5 s.
 * Its own view, so a frame of P or of the bubble re-renders the greeting alone.
 */
struct HomeGreetingLine: View {
    var text: String
    var edit: HomeEditController
    var bubble: MemoryBubbleController?
    var intro: HomeIntro?
    /// Spotify's pill stands over it.
    var pillUp = false
    var scheme: CoverScheme

    var body: some View {
        let p = min(max(edit.progress, 0), 1)
        let rise = intro?.greeting ?? 1
        let away = bubble.map(Self.bubbleAway) ?? 0
        BalancedLines {
            Text(text)
                .font(YoinFont.rounded(16, relativeTo: .subheadline))
                .foregroundStyle(scheme.onSurfaceVariant)
                .multilineTextAlignment(.trailing)
                .lineLimit(HomeGreetingMetrics.maxLines)
                .truncationMode(.tail)
        }
        // A line made while Home is open fades in over the static one (effects spring).
        .contentTransition(.opacity)
        .animation(Yoin.effects, value: text)
        .opacity(Double(rise * (1 - smoothstep(0, HomeGreetingMetrics.editGoneAt, p)) * (1 - away)))
        .opacity(pillUp ? 0 : 1)
        .animation(Yoin.effects, value: pillUp)
        .offset(y: (1 - rise) * 12)
        .accessibilityHidden(p >= HomeGreetingMetrics.editGoneAt || pillUp)
        .allowsHitTesting(false)
    }

    /// How far it has given way to the bubble (0–1): with the title (BubbleTitleShift), so out of the island
    /// it fades as the bubble unrolls from the title's place and returns as it flies away; from the island
    /// (Home steps down for it instead) it stays.
    static func bubbleAway(_ b: MemoryBubbleController) -> CGFloat {
        let stay = b.cutout == nil ? 1 - b.flyAway : 0
        return smoothstep(0, 0.45, b.unroll) * stay
    }
}

enum HomeGreetingMetrics {
    /// The greeting wraps to this many lines at most beside "Home" (Android HomeGreetingMaxLines).
    static let maxLines = 2
    /// Between its last letter and the account button (Android HomeGreetingEndGap).
    static let endGap: CGFloat = 8
    /// Gone by this P, with the header icons (Android homeEditHeaderIcon's IconsOffAt).
    static let editGoneAt: CGFloat = 0.5
}

/// One text, laid out on the fewest lines it needs and, when that is more than one, as narrow as keeps that
/// many lines: two even halves instead of a long line over a word (Android `LineBreak.Heading`). The text is
/// measured with a hidden copy that has no line limit, so a text the limit would cut is never narrowed (it
/// takes the full width and its ellipsis). Trailing-aligned in what it is offered.
struct BalancedLines<Content: View>: View {
    @ViewBuilder var content: () -> Content

    var body: some View {
        BalancedLinesLayout {
            content()
            // The probe: the same text without the limit, never seen.
            content().lineLimit(nil).hidden().accessibilityHidden(true)
        }
    }
}

struct BalancedLinesLayout: Layout {
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard let shown = subviews.first else { return .zero }
        let width = Self.width(proposal: proposal, subviews: subviews)
        return shown.sizeThatFits(ProposedViewSize(width: width, height: nil))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let width = min(bounds.width, Self.width(proposal: proposal, subviews: subviews) ?? bounds.width)
        for s in subviews {
            let size = s.sizeThatFits(ProposedViewSize(width: width, height: nil))
            s.place(at: CGPoint(x: bounds.maxX - size.width, y: bounds.midY - size.height / 2),
                    proposal: ProposedViewSize(width: width, height: size.height))
        }
    }

    /// The width to lay the text out at for [proposal]: nil (its own) when unbounded or one line fits.
    static func width(proposal: ProposedViewSize, subviews: Subviews) -> CGFloat? {
        guard subviews.count > 1, let offered = proposal.width, offered.isFinite, offered > 0 else { return proposal.width }
        let probe = subviews[1]
        let natural = probe.sizeThatFits(.unspecified)
        if natural.width <= offered { return natural.width }
        let lineHeight = natural.height
        let full = probe.sizeThatFits(ProposedViewSize(width: offered, height: nil)).height
        // More lines than the limit: the shown text is cut anyway, so it keeps the full width.
        guard lineHeight > 0, (full / lineHeight).rounded() <= CGFloat(HomeGreetingMetrics.maxLines) else { return offered }
        return balancedWidth(offered: offered, natural: natural.width) { w in
            probe.sizeThatFits(ProposedViewSize(width: w, height: nil)).height <= full + 0.5
        }
    }

    /// The narrowest width in (natural / lines … offered] for which [fits] holds, to the half point. [fits]
    /// is monotonic in the width and holds at [offered]. Pure.
    static func balancedWidth(offered: CGFloat, natural: CGFloat, fits: (CGFloat) -> Bool) -> CGFloat {
        var lo = min(offered, max(1, natural / 2))
        var hi = offered
        if fits(lo) { return lo }
        while hi - lo > 0.5 {
            let mid = (lo + hi) / 2
            if fits(mid) { hi = mid } else { lo = mid }
        }
        return min(offered, hi.rounded(.up))
    }
}
