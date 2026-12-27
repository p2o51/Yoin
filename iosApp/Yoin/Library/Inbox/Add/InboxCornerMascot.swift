import SwiftUI

/// The mascot listening along at the screen's own bottom corner, outside the panel (Android InboxCornerMascot): it puts its
/// head in, leans toward the music, its fins going with what is heard, and says something short now and then. It is
/// company, not information: VoiceOver, whose voice the microphone would hear, passes it by.
struct InboxCornerMascot: View {
    var listening: Bool
    var visuals: InboxListenVisuals
    /// Hard to hear.
    var quiet: Bool
    var reduced: Bool
    @Environment(\.addColors) private var colors
    @Environment(\.layoutDirection) private var direction
    @State private var pose = InboxMascotPose()
    @State private var line = 0
    @State private var mounted = false

    static let width: CGFloat = 88
    /// How loud it has to be, on average, not to be asked closer.
    private static let audible: CGFloat = 0.3

    var body: some View {
        GeometryReader { geo in
            if mounted {
                TimelineView(.animation) { clock in
                    let _ = pose.advance(to: clock.date)
                    let v = visuals.now
                    let level = addUnit(v.level), found = addUnit(v.gather)
                    let side: CGFloat = direction == .rightToLeft ? -1 : 1
                    let near = pose.near.value, up = pose.up.value, t = pose.time
                    let x = addMix(-60, 42 + 3 * near, up), y = addMix(64, -17 - 2 * level, up)
                    let sway = 20 + 5 * near + 2.5 * sin(t * 1.3) + 3 * level
                    ZStack(alignment: .topLeading) {
                        InboxMascotFigure(pink: min(max(14 + 6 * sin(t * 1.7) + 20 * level + 24 * found, 0), 38),
                                          violet: min(max(-2 + 4 * level, -6), 4),
                                          navy: min(max(-6 - 16 * level - 22 * found, -28), 0))
                            .frame(width: Self.width, height: Self.width / LandingMascotView.aspect)
                            .scaleEffect(x: 1 + 0.03 * level, y: 1 - 0.04 * level + 0.02 * sin(t * 2), anchor: Self.joint)
                            .rotationEffect(.degrees(side * addMix(64, sway, up)), anchor: Self.joint)
                            .position(x: side > 0 ? x : geo.size.width - x, y: geo.size.height + y)
                        bubble
                            .scaleEffect(max(pose.speech.value, 0.001), anchor: side > 0 ? .bottomLeading : .bottomTrailing)
                            .opacity(addRamp(0, 0.2, pose.speech.value))
                            .frame(width: geo.size.width, height: geo.size.height, alignment: side > 0 ? .bottomLeading : .bottomTrailing)
                            .offset(x: side * (98 + 3 * near), y: -20 - 2 * level)
                    }
                    .environment(\.layoutDirection, .leftToRight)
                }
            }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
        .onChange(of: listening, initial: true) { _, here in if here { mounted = true } }
        .task(id: listening) { await listen() }
    }

    private static let joint = UnitPoint(x: 0.5, y: 500.0 / 1040)

    private var bubble: some View {
        Text(InboxAddCopy.sayings[line])
            .yoinRole(Tokens.type.labelLarge)
            .foregroundStyle(colors.dark ? colors.scheme.onPrimaryContainer : colors.scheme.onSurface)
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .background(colors.dark ? colors.scheme.primaryContainer : colors.scheme.surfaceContainerLowest,
                        in: UnevenRoundedRectangle(topLeadingRadius: 20, bottomLeadingRadius: direction == .rightToLeft ? 20 : 6,
                                                   bottomTrailingRadius: direction == .rightToLeft ? 6 : 20, topTrailingRadius: 20))
            .frame(maxWidth: 240, alignment: direction == .rightToLeft ? .trailing : .leading)
            .fixedSize()
    }

    private func pause(_ ms: Double) async { try? await Task.sleep(for: .milliseconds(Int(ms / LaunchConfig.animationSpeed))) }

    private func go(_ v: AddValue, _ t: CGFloat, _ s: AddSpring) { if reduced { v.snap(t) } else { v.animate(to: t, s) } }

    private func listen() async {
        pose.still = reduced
        guard listening else {
            go(pose.near, 0, .slow)
            go(pose.speech, 0, .fast)
            go(pose.up, 0, .move)
            // Gone from the corner once it can't be seen.
            await pause(900)
            if !Task.isCancelled { mounted = false }
            return
        }
        await pause(220)
        guard !Task.isCancelled else { return }
        go(pose.up, 1, .move)
        await pause(1280)
        var next = 1
        while !Task.isCancelled {
            let far = quiet || visuals.now.level < Self.audible
            line = far ? 0 : next
            if !far { next = next == InboxAddCopy.sayings.count - 1 ? 1 : next + 1 }
            go(pose.near, far ? 1 : 0.4, .slow)
            go(pose.speech, 1, .fast)
            await pause(2100)
            guard !Task.isCancelled else { return }
            go(pose.near, 0, .slow)
            go(pose.speech, 0, .fast)
            await pause(1800)
        }
    }
}

/// Where it is and how far its line is out, stepped with the frames that draw it.
@MainActor
final class InboxMascotPose {
    let up = AddValue(0), near = AddValue(0), speech = AddValue(0)
    private(set) var time: CGFloat = 0
    var still = false
    private var last: Date?

    func advance(to date: Date) {
        let dt = min(max(date.timeIntervalSince(last ?? date), 0), 0.05) * LaunchConfig.animationSpeed
        last = date
        for v in [up, near, speech] { v.step(dt) }
        if !still { time += CGFloat(dt) }
    }
}

/// The mark's three fins, each turned about the joint they share by this many degrees.
private struct InboxMascotFigure: View {
    var pink: CGFloat
    var violet: CGFloat
    var navy: CGFloat
    private static let fins = MascotModel()

    var body: some View {
        Canvas { gc, size in
            let unit = size.width / LandingMascotPaths.viewport.width
            for (fin, turn) in [(Self.fins.pink, pink), (Self.fins.violet, violet), (Self.fins.navy, navy)] {
                var c = gc
                c.scaleBy(x: unit, y: unit)
                c.translateBy(x: fin.pivot.x, y: fin.pivot.y)
                c.rotate(by: .degrees(turn))
                c.translateBy(x: -fin.pivot.x, y: -fin.pivot.y)
                for part in fin.parts {
                    if part.strokeWidth > 0 {
                        c.stroke(part.path, with: .color(.white), lineWidth: part.strokeWidth)
                    } else if let fill = part.fill {
                        c.fill(part.path, with: .color(fill))
                    }
                }
            }
        }
    }
}
