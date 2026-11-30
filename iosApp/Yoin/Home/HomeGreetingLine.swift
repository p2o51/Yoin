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
 * - the Memories bubble: it fades as the bubble's mark blooms beside the title (which pushes the title right) and
 *   as the bubble unrolls, and comes back as it flies away (Android `greetingAway`; out of the island, as the
 *   title does — `BubbleTitleShift`);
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

    /// How far it has given way to the bubble (0–1), out of the island; from the island (Home steps down for it
    /// instead, the title stays put) it stays.
    ///
    /// It starts with the mark, not the unroll (Android `greetingAway`, owner 2026-11-30: 「让位之后，它会挡到右边的
    /// 问候文字」): the mark blooming beside the title pushes the title right by its own width (`BubbleTitleShift`),
    /// and a long greeting (or one wrapped to two lines) sits closer than that — the title ran over it at full
    /// ink. Gone before the title has used up the breathing room between them, back only once the title has slid
    /// back inside it.
    static func bubbleAway(_ b: MemoryBubbleController) -> CGFloat {
        guard b.cutout == nil else { return 0 }
        let away = max(smoothstep(0, HomeGreetingMetrics.bubbleAwayByMarkIn, b.markIn), smoothstep(0, 0.45, b.unroll))
        return away * (1 - smoothstep(HomeGreetingMetrics.bubbleBackFromFly, 1, b.flyAway))
    }
}

enum HomeGreetingMetrics {
    /// The greeting wraps to this many lines at most beside "Home" (Android HomeGreetingMaxLines).
    static let maxLines = 2
    /// Between its last letter and the account button (Android HomeGreetingEndGap).
    static let endGap: CGFloat = 8
    /// Gone by this P, with the header icons (Android homeEditHeaderIcon's IconsOffAt).
    static let editGoneAt: CGFloat = 0.5
    /// The title steps right by the bubble's mark + gap (44 + 12 = 56 pt) over markIn (`BubbleTitleShift`); it
    /// keeps the breathing room (24) + the header row's spacing (2) = 26 pt from the greeting's span, so it can
    /// reach the nearest greeting from markIn 26 / 56 ≈ 0.46. The greeting is gone by 0.35 (Android's value; its
    /// own reach starts at 24 / 56 ≈ 0.43). Flying away, the step is ×(1 − fly): back inside that room from fly
    /// 1 − 26 / 56 ≈ 0.54, and the greeting starts back at 0.6 (Android GreetingBackFromFly; its room is back
    /// from 0.57).
    static let bubbleAwayByMarkIn: CGFloat = 0.35
    static let bubbleBackFromFly: CGFloat = 0.6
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
