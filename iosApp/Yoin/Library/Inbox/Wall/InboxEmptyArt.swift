import SwiftUI

/// The empty Inbox (Android InboxEmptyArt.kt): one drawing, no words. A cover of water under a low sun, standing on a
/// shape that turns from a song's into an album's into a playlist's. The first piece that comes takes it over: it draws
/// back into that place. [onSeen]: whether any of it is still there to see; what belongs under the wall waits for that.
struct InboxEmptyArt: View {
    var shown: Bool
    var wall: InboxWallState
    var scheme: CoverScheme
    var onSeen: (Bool) -> Void = { _ in }

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var there: Glide
    @State private var turning = Glide(0)
    @State private var turn = 0
    @State private var began = Date.now
    @State private var drawn: Bool

    private static let kinds: [InboxKind] = [.song, .album, .playlist]
    /// So small that nothing of it is drawn.
    private static let unseen: CGFloat = 0.004
    private static let afterLast: Double = 260
    private static let every: Double = 4_200
    /// Where the water stands when nothing moves.
    private static let stillTime: Double = 1.4

    init(shown: Bool, wall: InboxWallState, scheme: CoverScheme, onSeen: @escaping (Bool) -> Void = { _ in }) {
        self.shown = shown
        self.wall = wall
        self.scheme = scheme
        self.onSeen = onSeen
        _there = State(initialValue: Glide(shown ? 1 : 0))
        _drawn = State(initialValue: shown)
    }

    var body: some View {
        ZStack {
            if drawn {
                TimelineView(.animation(paused: reduceMotion)) { time in
                    let t = reduceMotion ? Self.stillTime : Self.stillTime + time.date.timeIntervalSince(began) * LaunchConfig.animationSpeed
                    // Read here too: with the timeline paused (Reduce Motion) these two alone redraw it.
                    let _ = (there.value, turning.value)
                    Canvas { context, size in draw(context, size, time: t) }
                }
                .task(id: reduceMotion) {
                    guard !reduceMotion else { return }
                    while !Task.isCancelled {
                        await GlideClock.shared.beat(Self.every)
                        if Task.isCancelled { return }
                        await turning.run(1, InboxSprings.now.slow)
                        turn = (turn + 1) % Self.kinds.count
                        turning.snap(0)
                    }
                }
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(InboxCopy.empty)
        .accessibilityHidden(!shown)
        .accessibilityIdentifier("inboxEmpty")
        .allowsHitTesting(false)
        .task(id: shown) {
            let springs = InboxSprings.now
            if shown {
                drawn = true
                onSeen(true)
                guard there.value < 1 || there.running else { return }
                await GlideClock.shared.beat(Self.afterLast)
                if !Task.isCancelled { there.go(1, springs.slow) }
            } else if drawn {
                there.go(0, springs.slow)
                await GlideClock.shared.until { there.value < Self.unseen || there.target > 0 }
                guard there.target == 0 else { return }
                there.snap(0)
                drawn = false
                onSeen(false)
            }
        }
    }

    private func draw(_ context: GraphicsContext, _ size: CGSize, time: Double) {
        let p = there.value
        guard p >= Self.unseen else { return }
        let full = min(size.width >= 600 ? 320 : 248, min(size.width, size.height) * 0.72)
        let rest = CGPoint(x: size.width / 2, y: size.height * 0.46)
        let first = shown ? nil : wall.plan?.slots.first
        let from = first.map { CGPoint(x: $0.x + $0.k / 2, y: $0.y + $0.k / 2) } ?? rest
        let least = first.map { $0.k * 0.55 } ?? 0
        let side = max(1, least + (full - least) * p)
        let at = CGPoint(x: from.x + (rest.x - from.x) * p, y: from.y + (rest.y - from.y) * p)
        var context = context
        context.opacity = min(1, max(0, p / 0.06))
        let breath = side * (1 + 0.012 * sin(time * 0.7))
        let kinds = Self.kinds
        let outline = InboxOutline.of(kinds[turn], playing: false)
            .to(InboxOutline.of(kinds[(turn + 1) % kinds.count], playing: false), min(1, max(0, turning.value)))
        context.fill(outline.path(in: CGRect(x: at.x - breath / 2, y: at.y - breath / 2, width: breath, height: breath)),
                     with: .color(scheme.primaryContainer))
        let cover = side * InboxPictureSpot.coverShare
        let box = CGRect(x: at.x + side / 2 - cover + 3 * sin(time * 0.5), y: at.y + side / 2 - cover + 3 * cos(time * 0.43),
                         width: cover, height: cover)
        water(context, box, time: time)
    }

    /// A sun over three waves, 200 by 200 in [box].
    private func water(_ context: GraphicsContext, _ box: CGRect, time: Double) {
        let unit = box.width / 200
        var context = context
        context.clip(to: Path(roundedRect: box, cornerRadius: min(12, box.width * 0.06), style: .continuous))
        let inks = colors
        context.fill(Path(box), with: .color(inks[0]))
        let sun = CGPoint(x: box.minX + 132 * unit, y: box.minY + (84 + 14 * sin(time * 0.22)) * unit)
        context.fill(Path(ellipseIn: CGRect(x: sun.x - 30 * unit, y: sun.y - 30 * unit, width: 60 * unit, height: 60 * unit)),
                     with: .color(inks[1]))
        context.fill(swell(box, unit, 112, 7, 190, time * 0.5), with: .color(inks[2]))
        context.fill(swell(box, unit, 138, 8, 160, 2 - time * 0.62), with: .color(inks[3]))
        context.fill(swell(box, unit, 166, 7, 210, 4 + time * 0.74), with: .color(inks[4]))
    }

    private var colors: [Color] {
        func mix(_ a: Color, _ b: Color, _ t: Double) -> Color { a.mix(with: b, by: t, in: .device) }
        if colorScheme == .dark {
            return [scheme.surfaceContainerHighest, scheme.primaryContainer, mix(scheme.primary, scheme.surface, 0.62),
                    mix(scheme.primary, scheme.surface, 0.42), mix(scheme.primary, scheme.surface, 0.2)]
        }
        return [scheme.surfaceContainerHighest, .white, mix(scheme.primaryContainer, scheme.primary, 0.25),
                mix(scheme.primaryContainer, scheme.primary, 0.6), scheme.primary]
    }

    private func swell(_ box: CGRect, _ unit: CGFloat, _ y: Double, _ height: Double, _ length: Double, _ phase: Double) -> Path {
        Path { path in
            path.move(to: CGPoint(x: box.minX, y: box.maxY))
            for x in stride(from: 0.0, through: 200, by: 4) {
                let at = y + height * sin(phase + x / length * 2 * .pi) + 0.3 * height * sin(phase * 1.7 + x / length * 14)
                path.addLine(to: CGPoint(x: box.minX + x * unit, y: box.minY + at * unit))
            }
            path.addLine(to: CGPoint(x: box.maxX, y: box.maxY))
            path.closeSubpath()
        }
    }
}
