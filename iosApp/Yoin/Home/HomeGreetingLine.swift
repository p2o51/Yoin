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
 * - the Memories bubble (Android PR #419, owner 2026-11-30: 「首页问候语出现一次之后大概3s之后（吉祥物出来唤起胶囊）就可以
 *   往右移动隐藏」): it is said once. As the bubble's mark first comes out (news or idle, out of the island too) it
 *   slides right through its own right edge (its full width, clipped 4 pt past its box, inside the gap before the
 *   account button) on the slow standard spatial spring, fading from 40 % of the slide, never closer to the title
 *   than the mark's push less the title's room; and it stays away after the bubble leaves (`HomeGreetingAwayLatch`).
 *   Reduce Motion: no slide, a fade on the effects spring;
 * - Spotify's elsewhere pill: it steps aside on the effects spring for the pill's 5 s.
 * Its own view, so a frame of P or of the bubble re-renders the greeting alone.
 */
struct HomeGreetingLine: View {
    var text: String
    var edit: HomeEditController
    /// Home's bubble: the greeting slides away for good as its mark comes out. Nil (the tips' demo Home, the trial's
    /// pill entry): the greeting simply stays.
    var bubble: MemoryBubbleController?
    var intro: HomeIntro?
    /// The time of day it greets: it comes back when this moves on.
    var dayPart: HomeDayPart = .of(Date())
    /// Spotify's pill stands over it.
    var pillUp = false
    var scheme: CoverScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// 0 in place, 1 gone (Android HomeGreetingSlide.progress).
    @State private var slide: CGFloat?
    private var latch: HomeGreetingAwayLatch { .shared }

    var body: some View {
        let p = min(max(edit.progress, 0), 1)
        let rise = intro?.greeting ?? 1
        let s = slide ?? (bubble != nil && latch.isAway(dayPart) ? 1 : 0)
        let gone = reduceMotion ? s : smoothstep(HomeGreetingMetrics.slideFadeFrom, 1, s)
        let step = bubble.map(Self.titleStep) ?? 0
        let reduce = reduceMotion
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
        // The slide: its full width out through its right edge, and never less than the title's push past its room.
        .visualEffect { content, proxy in
            content.offset(x: reduce ? 0 : Self.slideOffset(slide: s, width: proxy.size.width, titleStep: step))
        }
        // Cut at its right edge only (4 pt past the box): out through it, never under the account button.
        .mask {
            Rectangle().padding(EdgeInsets(top: -40, leading: -2000, bottom: -40, trailing: -HomeGreetingMetrics.clipOverhang))
        }
        .opacity(Double(rise * (1 - smoothstep(0, HomeGreetingMetrics.editGoneAt, p)) * (1 - gone)))
        .opacity(pillUp ? 0 : 1)
        .animation(Yoin.effects, value: pillUp)
        .offset(y: (1 - rise) * 12)
        .accessibilityHidden(p >= HomeGreetingMetrics.editGoneAt || pillUp || s >= 1)
        .allowsHitTesting(false)
        .onAppear { sync(animated: false) }
        .onChange(of: latch.isAway(dayPart)) { sync(animated: true) }
        .onChange(of: bubble.map(Self.markOut) ?? false) { _, out in
            // The mark is out: away for this time of day (the slide follows from the latch).
            if out, bubble != nil, !latch.isAway(dayPart) { latch.awayFor = dayPart }
        }
    }

    /// The slide follows the latch: away, it goes (on appearing, it is already gone); up again (a new time of day,
    /// a new visit), it comes back in from the right.
    private func sync(animated: Bool) {
        guard let bubble else { return }
        let away = latch.isAway(dayPart)
        bubble.greetingUp = !away
        let target: CGFloat = away ? 1 : 0
        guard slide != target else { return }
        if animated {
            withAnimation(reduceMotion ? Yoin.effects : Yoin.standardSlowSpatial) { slide = target }
        } else {
            slide = target
        }
    }

    /// The bubble has started to speak: its mark is out (or, from the island, it has begun to unroll).
    static func markOut(_ b: MemoryBubbleController) -> Bool { b.markIn > 0.001 || b.unroll > 0.001 }

    /// How far the mark pushes the title right just now (`BubbleTitleShift`; from the island the title stays).
    static func titleStep(_ b: MemoryBubbleController) -> CGFloat {
        guard b.cutout == nil else { return 0 }
        return (BubbleMetrics.markSize + BubbleMetrics.markTitleGap) * b.markIn * (1 - b.flyAway)
    }

    /// Its shift right for a greeting [width] wide: [slide] of its width (and the clip's overhang), and never less
    /// than [titleStep] less the title's room (Android `HomeGreetingSlide.offsetPx`). Pure.
    nonisolated static func slideOffset(slide: CGFloat, width: CGFloat, titleStep: CGFloat) -> CGFloat {
        max(slide * (width + HomeGreetingMetrics.clipOverhang), titleStep - HomeGreetingMetrics.titleRoom)
    }
}

/// The four times of day the greeting says (Android HomeDayPart): 5–11 morning, 11–13 noon, 13–18 afternoon, the
/// rest evening.
enum HomeDayPart: Hashable, Sendable {
    case morning, noon, afternoon, evening

    static func of(_ date: Date, calendar: Calendar = .current) -> HomeDayPart {
        switch calendar.component(.hour, from: date) {
        case 5..<11: .morning
        case 11..<13: .noon
        case 13..<18: .afternoon
        default: .evening
        }
    }

    /// The next time it can change after [date]: the top of the next hour.
    static func nextChange(after date: Date, calendar: Calendar = .current) -> Date {
        let hour = calendar.dateInterval(of: .hour, for: date)?.end ?? date.addingTimeInterval(3600)
        return hour.addingTimeInterval(1)
    }
}

/// Whether Home's greeting has slid away, process-wide (a trip to Library, Now Playing, a rotation, the iPad shell's
/// rebuild keep it away): [awayFor] the time of day it went in (Android `HomeGreetingAwayLatch`, PR #419). It shows
/// again when the time of day moves on (a new greeting) or when the app comes back to the front after
/// [returnAfter] or more in the background (a new visit). A cold start always shows it (with the intro).
@MainActor
@Observable
final class HomeGreetingAwayLatch {
    static let shared = HomeGreetingAwayLatch()

    var awayFor: HomeDayPart?
    /// When the app last went to the background; nil in the front.
    @ObservationIgnored private(set) var stoppedAt: Date?

    /// Away this long, coming back to Yoin is a new visit (Android HomeGreetingReturnAfterMs).
    nonisolated static let returnAfter: TimeInterval = 10 * 60

    func isAway(_ part: HomeDayPart) -> Bool { awayFor == part }

    func didEnterBackground(at now: Date = Date()) { stoppedAt = now }

    func didBecomeActive(at now: Date = Date()) {
        if Self.backAfterBackground(stoppedAt: stoppedAt, now: now) { awayFor = nil }
        stoppedAt = nil
    }

    /// Back in the front at [now] after going to the background at [stoppedAt]: a new visit? Pure.
    nonisolated static func backAfterBackground(stoppedAt: Date?, now: Date) -> Bool {
        guard let stoppedAt else { return false }
        return now.timeIntervalSince(stoppedAt) >= returnAfter
    }
}

enum HomeGreetingMetrics {
    /// The greeting wraps to this many lines at most beside "Home" (Android HomeGreetingMaxLines).
    static let maxLines = 2
    /// Between its last letter and the account button (Android HomeGreetingEndGap).
    static let endGap: CGFloat = 8
    /// Gone by this P, with the header icons (Android homeEditHeaderIcon's IconsOffAt).
    static let editGoneAt: CGFloat = 0.5
    /// The title steps right by the bubble's mark + gap (44 + 12 = 56 pt) over markIn (`BubbleTitleShift`) and keeps
    /// its breathing room (24, Android HomeHeaderTitleBreathing) + the header row's spacing (2) from the greeting's
    /// span: the sliding greeting stays at least the push less this far right, so the title never catches it up.
    static let titleRoom: CGFloat = 26
    /// The edge it slides out through sits this far past its box (the rounded cut's last glyph overhangs its advance
    /// a little; at rest nothing is cut), inside the 8 pt gap before the account button (Android HomeGreetingClipOverhang).
    static let clipOverhang: CGFloat = 4
    /// Sliding out, it starts to fade this far in (Android HomeGreetingSlideFadeFrom) and is gone at the end.
    static let slideFadeFrom: CGFloat = 0.4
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
