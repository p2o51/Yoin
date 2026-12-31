import SwiftUI
import UIKit
import YoinShared

/// Yoin's check box (Android CookieTick.kt): chosen or not, in a list one goes through row by row. Not chosen it is a quiet
/// ring; chosen the ring turns and swells into a primary cookie, and once that is on its way the tick is drawn along its
/// line, a little past its end and back. Taking it off is quicker. With Reduce Motion the two only cross-fade.
struct CookieTick: View {
    var checked: Bool
    /// What it is the box of, as VoiceOver reads it.
    var label: String
    var scheme: CoverScheme
    var onChange: (Bool) -> Void

    @Environment(\.accessibilityReduceMotion) private var reduced
    @State private var turn: CGFloat
    @State private var drawn: CGFloat
    @State private var fill: CGFloat

    init(checked: Bool, label: String, scheme: CoverScheme, onChange: @escaping (Bool) -> Void) {
        (self.checked, self.label, self.scheme, self.onChange) = (checked, label, scheme, onChange)
        let there: CGFloat = checked ? 1 : 0
        _turn = State(initialValue: there)
        _drawn = State(initialValue: there)
        _fill = State(initialValue: there)
    }

    var body: some View {
        Button {
            UISelectionFeedbackGenerator().selectionChanged()
            onChange(!checked)
        } label: { Color.clear.frame(width: 48, height: 48).contentShape(.circle) }
            .buttonStyle(Held { held in
                CookieTickFace(turn: turn, drawn: drawn, fill: fill, held: held && !reduced ? 1 : 0, reduced: reduced,
                               ring: scheme.onSurfaceVariant, cookie: scheme.primary, tick: scheme.onPrimary)
                    .animation(CookieTickMotion.quick, value: held)
            })
            .pointerHighlight()
            .accessibilityRepresentation { Toggle(label, isOn: Binding(get: { checked }, set: onChange)) }
            .onChange(of: checked) { _, now in go(now) }
    }

    private func go(_ on: Bool) {
        let goal: CGFloat = on ? 1 : 0
        withAnimation(CookieTickMotion.fade) { fill = goal }
        guard !reduced else {
            // Whole under the fade: the cookie stays one until the ring has taken its place.
            turn = goal
            drawn = goal
            return
        }
        withAnimation(on ? CookieTickMotion.on : CookieTickMotion.quick) { turn = goal }
        withAnimation(on ? CookieTickMotion.on.delay(CookieTickMotion.tickWaits / LaunchConfig.animationSpeed) : CookieTickMotion.quick) { drawn = goal }
    }

    private struct Held<Face: View>: ButtonStyle {
        @ViewBuilder var face: (Bool) -> Face
        func makeBody(configuration: Configuration) -> some View { configuration.label.overlay { face(configuration.isPressed) } }
    }
}

@MainActor
enum CookieTickMotion {
    /// How far the ring has turned when the tick sets out.
    static let tickStarts: Double = 0.35

    static var spring: Spring { Spring(Tokens.motion.expressiveDefaultSpatial) }
    static var on: Animation { .spring(spring).speed(LaunchConfig.animationSpeed) }
    static var quick: Animation { .spring(Spring(Tokens.motion.expressiveFastSpatial)).speed(LaunchConfig.animationSpeed) }
    static var fade: Animation { .spring(Spring(Tokens.motion.expressiveFastEffects)).speed(LaunchConfig.animationSpeed) }

    /// How long the turning takes to get there.
    static let tickWaits: TimeInterval = {
        let on = spring
        return stride(from: 0, to: 0.5, by: 1.0 / 240).first { on.value(target: 1.0, time: $0) >= tickStarts } ?? 0
    }()
}

/// What the box looks like on its way from the ring (0) to the cookie (1) and past it.
struct CookieTickFace: View, @preconcurrency Animatable {
    var turn: CGFloat
    var drawn: CGFloat
    var fill: CGFloat
    var held: CGFloat = 0
    var reduced = false
    var ring: Color
    var cookie: Color
    var tick: Color

    var animatableData: AnimatablePair<AnimatablePair<CGFloat, CGFloat>, AnimatablePair<CGFloat, CGFloat>> {
        get { AnimatablePair(AnimatablePair(turn, drawn), AnimatablePair(fill, held)) }
        set {
            turn = newValue.first.first
            drawn = newValue.first.second
            fill = newValue.second.first
            held = newValue.second.second
        }
    }

    static let cookieSize: CGFloat = 30, ringSize: CGFloat = 22, ringLine: CGFloat = 2, tickLine: CGFloat = 3, heldScale: CGFloat = 0.86
    /// A ninth of a turn, so it comes to rest upright.
    static let cookieTurn: CGFloat = 40
    /// Where the tick starts, bends and ends, in parts of the cookie.
    static let line = [CGPoint(x: 0.31, y: 0.52), CGPoint(x: 0.445, y: 0.655), CGPoint(x: 0.70, y: 0.37)]

    /// How wide it is, ring or cookie.
    static func across(turn: CGFloat, held: CGFloat) -> CGFloat { (ringSize + (cookieSize - ringSize) * turn) * (1 - (1 - heldScale) * held) }

    var body: some View {
        Canvas { context, size in
            let fill = min(1, max(0, fill))
            let across = reduced ? Self.cookieSize : max(0, Self.across(turn: turn, held: held))
            let middle = CGPoint(x: size.width / 2, y: size.height / 2)
            func box(_ wide: CGFloat) -> CGRect { CGRect(x: middle.x - wide / 2, y: middle.y - wide / 2, width: wide, height: wide) }
            if fill < 1 {
                context.opacity = 1 - fill
                let round = box(reduced ? Self.ringSize : across).insetBy(dx: Self.ringLine / 2, dy: Self.ringLine / 2)
                context.stroke(Path(ellipseIn: round), with: .color(ring), lineWidth: Self.ringLine)
            }
            guard fill > 0 else { return }
            context.opacity = fill
            let turn = reduced ? 1 : turn
            context.fill(MaterialOutline.circle.to(.cookie9, turn).path(in: box(across), turned: .degrees(Self.cookieTurn * (turn - 1))), with: .color(cookie))
            context.stroke(Self.tickPath(reduced ? 1 : drawn, in: box(across)), with: .color(tick),
                           style: StrokeStyle(lineWidth: Self.tickLine, lineCap: .round, lineJoin: .round))
        }
        .frame(width: 48, height: 48)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    /// The tick, drawn as far as [upTo] of its length; past 1 its long arm reaches further.
    static func tickPath(_ upTo: CGFloat, in box: CGRect) -> Path {
        guard upTo > 0 else { return Path() }
        let at = line.map { CGPoint(x: box.minX + $0.x * box.width, y: box.minY + $0.y * box.height) }
        func between(_ a: CGPoint, _ b: CGPoint, _ t: CGFloat) -> CGPoint { CGPoint(x: a.x + (b.x - a.x) * t, y: a.y + (b.y - a.y) * t) }
        let short = hypot(at[1].x - at[0].x, at[1].y - at[0].y), long = hypot(at[2].x - at[1].x, at[2].y - at[1].y)
        guard short > 0, long > 0 else { return Path() }
        let far = upTo * (short + long)
        return Path { path in
            path.move(to: at[0])
            path.addLine(to: between(at[0], at[1], min(1, far / short)))
            if far > short { path.addLine(to: between(at[1], at[2], (far - short) / long)) }
        }
    }
}
