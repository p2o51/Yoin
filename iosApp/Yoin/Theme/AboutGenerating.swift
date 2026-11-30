import SwiftUI

/*
 * The AI About's own motion (Android ui/component/AboutGenerating.kt, PR #390; design.md 「AI 关于：生成中 → 显出」,
 * owner 51 2026-11-28: "while About is being generated there should be a motion of its own; whether it is still
 * generating or suddenly appears afterwards, both feel off"). One spec for every surface that writes an About and
 * shows it: the album scrapbook's About card and its sheet, Now Playing's About page and the collapsed About.
 *
 *  - Generating: the text's own footprint is already there, as placeholder lines in the generated text's tertiary
 *    ink with a slow light passing over them (1400 ms pass, 450 ms rest, band 55 % wide, +22 % peak), and the
 *    header's ✦ is a morphing loading shape (AboutWorkingMark). Nothing is a spinner in a void.
 *  - Arriving: one front runs down the block (the text above it, the lines below it, a 44 pt soft edge between),
 *    the text rising 6 pt as it comes; critically damped (stiffness 100, a 3/s kick), ~600 ms whatever the height.
 *    The block's height follows on the spatial spring. Going back to writing (regenerate) runs the front back up.
 *    Content already there the first time the block shows (a cached About) just shows.
 *  - Arriving on / leaving a page (the scrapbook card): the height grows from / folds to nothing (AboutPresence).
 *  - Reduce Motion: the lines stand still, the mark stays the ✦, every change is a plain crossfade, heights snap.
 *
 * Performance (Rebecca's iPad guards): nothing here writes @State per frame. The shimmer and the mark are a Canvas
 * under a TimelineView (one draw per frame, no view update); the front is an Animatable modifier whose body only
 * sets a shader argument and an offset (`yoinAboutReveal`, enabled only while the front moves); presence is an
 * Animatable Layout. The reveal's bookkeeping changes twice per reveal (`AboutRevealPhase`).
 */
enum AboutMotion {
    /// One pass of the light across the placeholder lines (seconds).
    static let shimmerSweep: Double = 1.4
    /// The rest after each pass, so it reads as breathing, not as a progress bar.
    static let shimmerRest: Double = 0.45
    /// The light's band, as a share of the block's width.
    static let shimmerBand: CGFloat = 0.55
    /// The light leans by this much of its band per unit of height, so lower lines follow a beat behind.
    static let shimmerLean: CGFloat = 0.6
    /// The lines' resting ink, and the light's peak on top of it (alphas of the ink).
    static let lineAlpha: Double = 0.16
    static let shimmerAlpha: Double = 0.22
    /// A line's thickness, as a share of the text's line height.
    static let lineThickness: CGFloat = 0.5
    /// Line lengths in order (the last of a block is `lastLine`): a paragraph's ragged edge.
    static let lineLengths: [CGFloat] = [1, 0.93, 0.97, 0.9, 0.95, 0.88, 0.96]
    static let lastLine: CGFloat = 0.58
    /// How far the arriving text rises while it comes in.
    static let rise: CGFloat = 6
    /// The reveal's soft edge: about two lines of body text.
    static let revealEdge: CGFloat = 44
    /// The front: critically damped, stiffness 100 (ω = 10 rad/s).
    static let revealStiffness: Double = 100
    /// The front starts already moving when the text arrives (progress per second): no blank beat.
    static let revealKick: Double = 3

    /// The front's spring toward the text (`arriving`, with the kick) or back to the lines.
    @MainActor static func revealSpring(arriving: Bool) -> Animation {
        .interpolatingSpring(mass: 1, stiffness: revealStiffness, damping: 2 * revealStiffness.squareRoot(),
                             initialVelocity: arriving ? revealKick : 0)
            .speed(LaunchConfig.animationSpeed)
    }

    /// The light's position across the block at [time] (seconds on any clock): 0 → 1 per pass on FastOutSlowIn,
    /// resting at 0 for `shimmerRest` before each pass. Every block reads the same clock, so placeholders on one
    /// page shimmer in step without sharing state (Android ProvideAboutShimmer).
    static func shimmerPhase(at time: Double) -> CGFloat {
        let cycle = shimmerRest + shimmerSweep
        var t = time.truncatingRemainder(dividingBy: cycle)
        if t < 0 { t += cycle }
        guard t > shimmerRest else { return 0 }
        return CGFloat(fastOutSlowIn((t - shimmerRest) / shimmerSweep))
    }

    /// Material's FastOutSlowIn, cubic-bezier(0.4, 0, 0.2, 1).
    static func fastOutSlowIn(_ x: Double) -> Double {
        let x = min(max(x, 0), 1)
        // Solve bezierX(s) = x (Newton, then bisection as a fallback), return bezierY(s).
        func bx(_ s: Double) -> Double { 3 * (1 - s) * (1 - s) * s * 0.4 + 3 * (1 - s) * s * s * 0.2 + s * s * s }
        func by(_ s: Double) -> Double { 3 * (1 - s) * s * s * 1 + s * s * s }
        func dbx(_ s: Double) -> Double {
            3 * (1 - s) * (1 - s) * 0.4 + 6 * (1 - s) * s * (0.2 - 0.4) + 3 * s * s * (1 - 0.2)
        }
        var s = x
        for _ in 0..<8 {
            let d = dbx(s)
            guard abs(d) > 1e-6 else { break }
            s -= (bx(s) - x) / d
            s = min(max(s, 0), 1)
        }
        if abs(bx(s) - x) > 1e-4 {
            var lo = 0.0, hi = 1.0
            for _ in 0..<30 {
                s = (lo + hi) / 2
                if bx(s) < x { lo = s } else { hi = s }
            }
        }
        return by(s)
    }

    /// How much of the content shows at [y] (0 at the top) of a block [height] tall with the front at [front]:
    /// 1 above the soft edge, 0 below the front, a ramp of `revealEdge` between. The placeholder shows the rest.
    /// The same sum as the shader `yoinAboutReveal` (AboutReveal.metal).
    static func contentAlpha(y: CGFloat, height: CGFloat, front: CGFloat, edge: CGFloat = revealEdge) -> CGFloat {
        let p = min(max(front, 0), 1)
        let at = p * (height + edge)
        return min(max((at - y) / max(edge, 0.001), 0), 1)
    }
}

/// The generating → revealed bookkeeping (pure; AboutRevealPhaseTests): which side is drawn and where the front
/// heads. A reveal begins with both sides drawn and ends, when the front settles, with only the side it uncovered.
struct AboutRevealPhase: Equatable {
    /// The text (or whatever the block ends up showing) is drawn.
    var contentShown: Bool
    /// The placeholder lines are drawn.
    var placeholderShown: Bool
    /// Where the front heads: 1 = all content, 0 = all placeholder.
    var target: CGFloat
    /// Bumped by every `begin`, so a front that settles after a newer one began changes nothing.
    var token = 0

    /// First shown: generating → the lines only; else the content only, at once (a cached About just shows).
    init(generating: Bool) {
        contentShown = !generating
        placeholderShown = generating
        target = generating ? 0 : 1
    }

    /// [generating] changed: both sides are drawn while the front runs to the other end. Returns the token
    /// the matching `settle` must bring back.
    @discardableResult
    mutating func begin(generating: Bool) -> Int {
        token &+= 1
        contentShown = true
        placeholderShown = true
        target = generating ? 0 : 1
        return token
    }

    /// The front of reveal [token] came to rest: the side it covered goes. An older reveal's settle is ignored.
    mutating func settle(_ token: Int) {
        guard token == self.token else { return }
        if target >= 1 { placeholderShown = false } else { contentShown = false }
    }

    /// Reduce Motion: no front, the two sides swap at once (the caller crossfades them).
    mutating func swap(generating: Bool) {
        token &+= 1
        contentShown = !generating
        placeholderShown = generating
        target = generating ? 0 : 1
    }
}

/// The shared generating → revealed switch (Android `AboutReveal`). While [generating], [placeholder] holds the place
/// (usually `AboutPlaceholderLines` sized like the text to come); when it turns false [content] takes over from the
/// top down under one soft front, rising 6 pt, the lines giving way below it. Back to generating runs the front back
/// up. The height follows on the spatial spring. Reduce Motion: a crossfade, the height snapping.
struct AboutReveal<Placeholder: View, Content: View>: View {
    var generating: Bool
    var alignment: Alignment = .topLeading
    @ViewBuilder var placeholder: () -> Placeholder
    @ViewBuilder var content: () -> Content

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var phase: AboutRevealPhase
    /// The front, 0…1; animated by SwiftUI, read only by the mask modifier.
    @State private var front: CGFloat

    init(generating: Bool, alignment: Alignment = .topLeading,
         @ViewBuilder placeholder: @escaping () -> Placeholder, @ViewBuilder content: @escaping () -> Content) {
        self.generating = generating
        self.alignment = alignment
        self.placeholder = placeholder
        self.content = content
        _phase = State(initialValue: AboutRevealPhase(generating: generating))
        _front = State(initialValue: generating ? 0 : 1)
    }

    var body: some View {
        let masked = !reduceMotion
        ZStack(alignment: alignment) {
            if phase.contentShown {
                content()
                    .modifier(AboutRevealMask(progress: front, isContent: true, active: masked))
                    .transition(reduceMotion ? .opacity.animation(Yoin.effects) : .identity)
            }
            if phase.placeholderShown {
                placeholder()
                    .modifier(AboutRevealMask(progress: front, isContent: false, active: masked))
                    .transition(reduceMotion ? .opacity.animation(Yoin.effects) : .identity)
            }
        }
        .onChange(of: generating) { _, now in
            if reduceMotion {
                // A plain crossfade (the transitions' own effects spring); the height snaps.
                phase.swap(generating: now)
                front = now ? 0 : 1
                return
            }
            var next = phase
            let token = next.begin(generating: now)
            // The side coming in is drawn first (the block's height springs if it grows)…
            withAnimation(Yoin.spatial) { phase = next }
            // …then the front runs over it; the side it covered goes, the height following.
            withAnimation(AboutMotion.revealSpring(arriving: !now), completionCriteria: .logicallyComplete) {
                front = now ? 0 : 1
            } completion: {
                var settled = phase
                settled.settle(token)
                guard settled != phase else { return }
                withAnimation(Yoin.spatial) { phase = settled }
            }
        }
    }
}

/// The front itself: above it the content shows and the placeholder doesn't, under a soft edge; the content rises as
/// it comes. Only the shader's argument and an offset change per frame; the shader runs only while the front moves.
private struct AboutRevealMask: ViewModifier, @preconcurrency Animatable {
    var progress: CGFloat
    var isContent: Bool
    /// Off under Reduce Motion: the side is simply drawn (the reveal crossfades instead).
    var active: Bool

    var animatableData: CGFloat {
        get { progress }
        set { progress = newValue }
    }

    func body(content: Content) -> some View {
        let p = min(max(progress, 0), 1)
        let moving = active && p > 0 && p < 1
        // At rest one side is all there and the other is about to leave.
        let hidden = active && (isContent ? p <= 0 : p >= 1)
        content
            .colorEffect(ShaderLibrary.yoinAboutReveal(.boundingRect, .float(Float(p)),
                                                       .float(Float(AboutMotion.revealEdge)),
                                                       .float(isContent ? 1 : 0)),
                         isEnabled: moving)
            .offset(y: active && isContent ? (1 - p) * AboutMotion.rise : 0)
            .opacity(hidden ? 0 : 1)
    }
}

/// The text's footprint while the AI writes it (Android `AboutPlaceholderLines`): [lines] lines exactly as tall as
/// [lines] lines of the real style ([sizer] styles an invisible text that sets the height), drawn in [color] at
/// 16 % with the light passing over them. [lengths] overrides the ragged edge; [alignEnd] puts short lines against
/// the trailing edge. VoiceOver reads "<AI> is writing…".
struct AboutPlaceholderLines<Sizer: View>: View {
    var lines: Int
    var color: Color
    var lengths: [CGFloat]? = nil
    var alignEnd = false
    @ViewBuilder var sizer: (Text) -> Sizer

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        sizer(Text(verbatim: "Ag"))
            .lineLimit(lines, reservesSpace: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .hidden()
            .overlay {
                AboutShimmerLines(lines: lines, color: color, lengths: lengths, alignEnd: alignEnd,
                                  still: reduceMotion)
            }
            .accessibilityElement()
            .accessibilityLabel(Text(verbatim: AiProviderName.writing(AiProviderName.current)))
    }
}

/// The lines and their light: one Canvas, redrawn by a TimelineView while the light moves (never a view update).
private struct AboutShimmerLines: View {
    var lines: Int
    var color: Color
    var lengths: [CGFloat]?
    var alignEnd: Bool
    var still: Bool

    var body: some View {
        TimelineView(.animation(minimumInterval: nil, paused: still)) { timeline in
            let phase: CGFloat? = still ? nil
                : AboutMotion.shimmerPhase(at: timeline.date.timeIntervalSinceReferenceDate * LaunchConfig.animationSpeed)
            Canvas { ctx, size in
                let path = Self.linesPath(size: size, lines: lines, lengths: lengths, alignEnd: alignEnd)
                ctx.fill(path, with: .color(color.opacity(AboutMotion.lineAlpha)))
                guard let phase, size.width > 0 else { return }
                let band = size.width * AboutMotion.shimmerBand
                let lean = size.height / AboutMotion.shimmerLean
                // From wholly before the leading edge to wholly past the trailing one, the leaning lines included.
                let travel = size.width + band * 2 + lean
                let x = -band * 2 - lean + travel * phase
                var lit = ctx
                lit.clip(to: path)
                lit.fill(Path(CGRect(origin: .zero, size: size)),
                         with: .linearGradient(Gradient(colors: [.clear, color.opacity(AboutMotion.shimmerAlpha), .clear]),
                                               startPoint: CGPoint(x: x, y: 0),
                                               endPoint: CGPoint(x: x + band, y: band * AboutMotion.shimmerLean)))
            }
        }
        .allowsHitTesting(false)
    }

    /// The lines as rounded bars, half a line thick, centred in each line box.
    static func linesPath(size: CGSize, lines: Int, lengths: [CGFloat]?, alignEnd: Bool) -> Path {
        var path = Path()
        guard lines > 0 else { return path }
        let lineHeight = size.height / CGFloat(lines)
        let thickness = lineHeight * AboutMotion.lineThickness
        for i in 0..<lines {
            let share: CGFloat
            if let lengths, !lengths.isEmpty {
                share = lengths[i % lengths.count]
            } else if i == lines - 1 && lines > 1 {
                share = AboutMotion.lastLine
            } else {
                share = AboutMotion.lineLengths[i % AboutMotion.lineLengths.count]
            }
            let width = size.width * share
            let left = alignEnd ? size.width - width : 0
            let top = lineHeight * CGFloat(i) + (lineHeight - thickness) / 2
            path.addRoundedRect(in: CGRect(x: left, y: top, width: width, height: thickness),
                                cornerSize: CGSize(width: thickness / 2, height: thickness / 2))
        }
        return path
    }
}

/// The header's mark while the AI writes (Android `AboutWorkingMark`): a morphing loading shape in [color] at
/// [size] — iOS has no Material LoadingIndicator, and its Ask bar shows a plain spinner, so this is the closest
/// equivalent drawn from the app's own cookie shapes (soft burst → cookie → pentagon → sunny → clover → circle,
/// turning). [idle] (the ✦) when done, crossfading on the effects spring. Reduce Motion keeps [idle] throughout.
struct AboutWorkingMark<Idle: View>: View {
    var working: Bool
    var color: Color
    var size: CGFloat
    @ViewBuilder var idle: () -> Idle

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let busy = working && !reduceMotion
        ZStack {
            if busy {
                AboutMorphIndicator(color: color, size: size)
                    .transition(.opacity)
            } else {
                idle().transition(.opacity)
            }
        }
        .frame(width: size, height: size)
        .animation(Yoin.effects, value: busy)
    }
}

/// The morph: radial cookie profiles blended one into the next every 650 ms (eased), the whole turning.
struct AboutMorphIndicator: View {
    var color: Color
    var size: CGFloat

    /// (lobes, depth) per shape; depth 0 is the circle.
    static let shapes: [(lobes: Int, depth: CGFloat)] = [(10, 0.16), (9, 0.14), (5, 0.12), (8, 0.09), (4, 0.24), (0, 0)]
    static let morphSeconds: Double = 0.65
    static let turnSeconds: Double = 4.666

    var body: some View {
        TimelineView(.animation) { timeline in
            let t = timeline.date.timeIntervalSinceReferenceDate * LaunchConfig.animationSpeed
            Canvas { ctx, canvas in
                ctx.fill(Self.path(at: t, in: CGRect(origin: .zero, size: canvas)), with: .color(color))
            }
        }
        .frame(width: size, height: size)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    /// The shape at [time] seconds, filling [rect].
    static func path(at time: Double, in rect: CGRect) -> Path {
        let n = shapes.count
        let step = time / morphSeconds
        let index = Int(floor(step))
        let local = step - floor(step)
        // Each morph eases out of the last shape and settles on the next (a spring's shape, no overshoot).
        let e = CGFloat(AboutMotion.fastOutSlowIn(min(1, local * 1.25)))
        let a = shapes[((index % n) + n) % n]
        let b = shapes[(((index + 1) % n) + n) % n]
        // A steady turn, plus a quarter turn carried by each morph (the indicator's spin).
        let turn = (time / turnSeconds) * 2 * .pi + (Double(index) + Double(e)) * .pi / 4
        let center = CGPoint(x: rect.midX, y: rect.midY)
        let radius = min(rect.width, rect.height) / 2
        func r(_ s: (lobes: Int, depth: CGFloat), _ theta: Double) -> CGFloat {
            guard s.lobes > 0 else { return radius * (1 - s.depth / 2) }
            return radius * (1 - s.depth / 2 + s.depth / 2 * CGFloat(cos(Double(s.lobes) * theta)))
        }
        var path = Path()
        let steps = 96
        for i in 0...steps {
            let theta = Double(i) / Double(steps) * 2 * .pi
            let rr = r(a, theta) * (1 - e) + r(b, theta) * e
            let p = CGPoint(x: center.x + rr * CGFloat(cos(theta + turn)), y: center.y + rr * CGFloat(sin(theta + turn)))
            if i == 0 { path.move(to: p) } else { path.addLine(to: p) }
        }
        path.closeSubpath()
        return path
    }
}

// MARK: - Arriving on / leaving a page

/// A piece arriving on or leaving a page (the scrapbook's About card when the AI starts on it, or when its first try
/// failed): its height grows from or folds to nothing and it fades with it, so what sits below moves instead of
/// jumping (Android `aboutPresence`). Use as a transition: `.transition(AboutPresence.transition(reduceMotion:))`.
struct AboutPresence: ViewModifier, @preconcurrency Animatable {
    var fraction: CGFloat

    var animatableData: CGFloat {
        get { fraction }
        set { fraction = newValue }
    }

    func body(content: Content) -> some View {
        let f = min(max(fraction, 0), 1)
        AboutPresenceLayout(fraction: f) { content }
            // Cut to the growing height while it grows; at rest nothing is clipped (the piece's tilt keeps its corners).
            .clipShape(AboutPresenceClip(clips: f < 1))
            .opacity(Double(f))
    }

    /// Grows in / folds away; Reduce Motion: fades only.
    @MainActor static func transition(reduceMotion: Bool) -> AnyTransition {
        reduceMotion ? .opacity
            : .modifier(active: AboutPresence(fraction: 0), identity: AboutPresence(fraction: 1))
    }
}

/// Reports [fraction] of its one child's height, the child laid out whole from the top.
private struct AboutPresenceLayout: Layout {
    var fraction: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard let child = subviews.first else { return .zero }
        let size = child.sizeThatFits(proposal)
        return CGSize(width: size.width, height: size.height * fraction)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        guard let child = subviews.first else { return }
        let size = child.sizeThatFits(ProposedViewSize(width: bounds.width, height: proposal.height))
        child.place(at: bounds.origin, anchor: .topLeading, proposal: ProposedViewSize(width: bounds.width, height: size.height))
    }
}

/// The presence clip: the bounds while growing, a rect far past them at rest (so nothing is clipped, without
/// switching the view's structure and losing the child's state).
private struct AboutPresenceClip: Shape {
    var clips: Bool
    func path(in rect: CGRect) -> Path {
        Path(clips ? rect : rect.insetBy(dx: -4000, dy: -4000))
    }
}
