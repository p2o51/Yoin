import SwiftUI
import UIKit

/*
 * Drag a rating onto the button under the bar to take it back to "not rated" (Android RatingClear.kt +
 * RatingClearSlot.kt, PR #395; design.md Now Playing 「清除评分」, owner 2026-11-28 after a listener's "dragging back
 * only gets to 0.0"). An empty bar is not rated; 0.0 is a score (dragging to the bottom gives 0.0).
 *
 * Holding the rating bar (a 220 ms still press, or a drag past touch slop; a tap never) arms the target: the heart
 * under the bar withdraws into a clear button (circle → rounded square in surfaceContainerHighest, a trash can in
 * onSurfaceVariant turning in: holding the bar isn't a warning yet, owner 12.1).
 * With the finger over it (12 pt slop; the bar itself is never the button) it swells 14 %, fills with error and
 * turns into a scalloped 9-sided cookie; the bar previews empty and its number fades; a haptic on the way in and
 * out. Lifting there clears (`clearRating`, synced as a clear, with Undo); lifting elsewhere saves the value under
 * the finger as before; either way the button morphs back to the heart. Reduce Motion: a crossfade, no morph or
 * swell. VoiceOver / Switch Control: the bar's "Clear rating" action.
 *
 * Performance: `armed` / `over` flip a few times a press, so only the bar and the slot re-render then; the frames
 * the hit test reads are plain fields (not observed), written from geometry callbacks.
 */

/// One per rating column, shared by the bar (which arms it and reports the finger) and the clear button (which
/// reports where it is).
@MainActor
@Observable
final class RatingClearTarget {
    /// A finger has held or dragged the bar long enough to mean it: the clear button shows.
    var armed = false
    /// The held finger is over the clear button: lifting it there clears the rating.
    var over = false
    /// The clear button's frame in global coordinates (null until laid out). Not observed.
    @ObservationIgnored var buttonFrame: CGRect = .null
    /// The rating bar's frame in global coordinates, as drawn (null until laid out). Not observed.
    @ObservationIgnored var barFrame: CGRect = .null

    func arm() { if !armed { armed = true } }

    func reset() {
        if armed { armed = false }
        if over { over = false }
    }
}

/// The clear gesture's rules (pure; RatingClearTests).
enum RatingClear {
    /// How long a still finger holds the bar before the clear button shows (a plain tap never shows it).
    static let armDelay: Duration = .milliseconds(220)
    static let armDelaySeconds: TimeInterval = 0.22
    /// A drag past this arms at once: the drag means it.
    static let touchSlop: CGFloat = 10
    /// How far around the clear button a finger still counts as on it (a 44 pt button under a moving thumb).
    static let slop: CGFloat = 12
    /// The clear button is the heart's size.
    static let buttonSize: CGFloat = 44
    /// How much the button swells under the finger.
    static let overSwell: CGFloat = 0.14

    /// The button's colours (Android RatingClearFaces): the heart's, then neutral while the bar is only held
    /// (surfaceContainerHighest, the trash can onSurfaceVariant), red only with the finger over it (error, onError).
    struct Faces: Equatable {
        var heart: Color
        var armedFill: Color
        var overFill: Color
        var armedInk: Color
        var overInk: Color

        init(_ scheme: CoverScheme, starred: Bool) {
            heart = starred ? scheme.tertiary : scheme.tertiaryContainer
            armedFill = scheme.surfaceContainerHighest
            overFill = scheme.error
            armedInk = scheme.onSurfaceVariant
            overInk = scheme.onError
        }
    }

    /// Whether a press arms: held still for the delay, or moved past touch slop.
    static func arms(moved: CGFloat, heldFor seconds: TimeInterval) -> Bool {
        moved > touchSlop || seconds >= armDelaySeconds
    }

    /// Whether a finger at [point] (global) is on the clear button laid out at [button], counting [slop] around it.
    /// On the bar is never the button: its bottom end is 0.0, a score.
    static func hit(button: CGRect, point: CGPoint, onBar: Bool, slop: CGFloat = slop) -> Bool {
        guard !onBar, !button.isNull, !button.isEmpty else { return false }
        return button.insetBy(dx: -slop, dy: -slop).contains(point)
    }

    /// A point in the bar's own (unscaled) coordinates, in global coordinates, through the bar's frame as drawn
    /// (held, the bar is scaled up about its centre).
    static func global(_ local: CGPoint, localSize: CGSize, barFrame: CGRect) -> CGPoint {
        guard !barFrame.isNull, localSize.width > 0, localSize.height > 0 else { return local }
        return CGPoint(x: barFrame.minX + local.x * barFrame.width / localSize.width,
                       y: barFrame.minY + local.y * barFrame.height / localSize.height)
    }

    /// What lifting the finger does.
    enum Release: Equatable {
        /// Back to not rated (nil), never 0.0.
        case clear
        /// The value under the finger, as before.
        case commit
    }

    static func release(armed: Bool, over: Bool) -> Release { armed && over ? .clear : .commit }
}

/// The heart's place under the rating bar, with its third form (Android `RatingClearSlot`): the heart (or Sing's
/// microphone-off key, the [content]) and the clear button. The button sits at the heart's place even while
/// nothing shows, so the bar's hit test has it the moment a press arms; it never changes the column's size.
struct RatingClearSlot<Content: View>: View {
    var target: RatingClearTarget?
    /// The heart's own state, so the button starts from the heart's colour.
    var starred: Bool
    var scheme: CoverScheme
    @ViewBuilder var content: () -> Content

    var body: some View {
        if let target {
            RatingClearSlotBody(target: target, starred: starred, scheme: scheme, content: content)
        } else {
            content()
        }
    }
}

private struct RatingClearSlotBody<Content: View>: View {
    var target: RatingClearTarget
    var starred: Bool
    var scheme: CoverScheme
    var content: () -> Content

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.npCoordinateSpace) private var npSpace

    var body: some View {
        let armed: CGFloat = target.armed ? 1 : 0
        let over: CGFloat = target.over ? 1 : 0
        ZStack {
            // The heart (or Sing's key) withdraws into the button.
            content()
                .modifier(RatingClearWithdraw(progress: armed, reduced: reduceMotion))
                .animation(reduceMotion ? Yoin.effects : Yoin.spatial, value: target.armed)
            let faces = RatingClear.Faces(scheme, starred: starred)
            RatingClearFace(armed: armed, over: over, morphs: !reduceMotion, heart: faces.heart,
                            armedFill: faces.armedFill, overFill: faces.overFill,
                            armedInk: faces.armedInk, overInk: faces.overInk)
                .frame(width: RatingClear.buttonSize, height: RatingClear.buttonSize)
                .animation(reduceMotion ? Yoin.effects : Yoin.spatial, value: target.armed)
                .animation(reduceMotion ? Yoin.effects : Yoin.spatialFast, value: target.over)
                .onGeometryChange(for: CGRect.self) { $0.frame(in: npSpace) } action: { target.buttonFrame = $0 }
                .allowsHitTesting(false)
                .accessibilityHidden(!target.armed)
                .accessibilityLabel(Text("Release here to clear the rating"))
        }
        .demoTarget("clearRating")
    }
}

/// The heart's withdrawal: it fades out by about half way and shrinks to 60 % (Reduce Motion: a plain fade).
private struct RatingClearWithdraw: ViewModifier, @preconcurrency Animatable {
    var progress: CGFloat
    var reduced: Bool

    var animatableData: CGFloat {
        get { progress }
        set { progress = newValue }
    }

    func body(content: Content) -> some View {
        let a = min(max(progress, 0), 1)
        content
            .opacity(Double(min(max(1 - a * (reduced ? 1 : 2.2), 0), 1)))
            .scaleEffect(reduced ? 1 : 1 - 0.4 * a)
    }
}

/// The clear button itself, drawn from the two springs: the shape (circle → rounded square → cookie), its colour
/// (the heart's → surfaceContainerHighest → error, mixed perceptually so the swing has no muddy midpoint) and the
/// trash can (growing and turning in, onSurfaceVariant → onError). Nothing at all while not armed.
private struct RatingClearFace: View, @preconcurrency Animatable {
    var armed: CGFloat
    var over: CGFloat
    var morphs: Bool
    var heart: Color
    var armedFill: Color
    var overFill: Color
    var armedInk: Color
    var overInk: Color

    var animatableData: AnimatablePair<CGFloat, CGFloat> {
        get { AnimatablePair(armed, over) }
        set {
            armed = newValue.first
            over = newValue.second
        }
    }

    var body: some View {
        let a = min(max(armed, 0), 1)
        let o = min(max(over, 0), 1)
        if a > 0.002 {
            let fill = heart.mix(with: armedFill, by: Double(a), in: .perceptual)
                .mix(with: overFill, by: Double(o), in: .perceptual)
            let swell = morphs ? 1 + RatingClear.overSwell * o : 1
            ZStack {
                RatingClearShape(armed: morphs ? a : 1, over: morphs ? o : 0).fill(fill)
                ZStack {
                    YoinIcon("delete", size: 24).foregroundStyle(armedInk)
                    YoinIcon("delete", size: 24).foregroundStyle(overInk).opacity(Double(o))
                }
                .opacity(Double(morphs ? min(max((a - 0.4) / 0.6, 0), 1) : 1))
                .scaleEffect(morphs ? 0.5 + 0.5 * a : 1)
                .rotationEffect(.degrees(morphs ? -24 * Double(1 - a) : 0))
            }
            .scaleEffect(swell)
            .opacity(morphs ? 1 : Double(a))
        }
    }
}

/// Circle (the heart's) → rounded square (armed, Material's Square: corners rounded 30 %) → 9-sided cookie (the
/// finger over it), as one radial outline so every stage morphs into the next.
struct RatingClearShape: Shape {
    var armed: CGFloat
    var over: CGFloat

    var animatableData: AnimatablePair<CGFloat, CGFloat> {
        get { AnimatablePair(armed, over) }
        set {
            armed = newValue.first
            over = newValue.second
        }
    }

    /// The rounded square as a superellipse (|x|ⁿ + |y|ⁿ = 1): n ≈ 4.5 reads as Material's 30 % corners.
    static let squareness: Double = 4.5
    static let cookieLobes: Double = 9
    static let cookieDepth: CGFloat = 0.16

    func path(in rect: CGRect) -> Path {
        let a = min(max(armed, 0), 1)
        let o = min(max(over, 0), 1)
        let center = CGPoint(x: rect.midX, y: rect.midY)
        let s = min(rect.width, rect.height) / 2
        guard s > 0 else { return Path() }
        var path = Path()
        let steps = 144
        for i in 0...steps {
            let theta = Double(i) / Double(steps) * 2 * .pi
            let r = Self.radius(theta, half: s, armed: a, over: o)
            let p = CGPoint(x: center.x + r * CGFloat(cos(theta - .pi / 2)), y: center.y + r * CGFloat(sin(theta - .pi / 2)))
            if i == 0 { path.move(to: p) } else { path.addLine(to: p) }
        }
        path.closeSubpath()
        return path
    }

    /// The outline's distance from the centre at [theta] (pure, for tests).
    static func radius(_ theta: Double, half s: CGFloat, armed a: CGFloat, over o: CGFloat) -> CGFloat {
        let n = squareness
        let c = abs(cos(theta)), sn = abs(sin(theta))
        let square = s / CGFloat(pow(pow(c, n) + pow(sn, n), 1 / n))
        let cookie = s * (1 - cookieDepth / 2 + cookieDepth / 2 * CGFloat(cos(cookieLobes * theta)))
        let armedR = s + (square - s) * a
        return armedR + (cookie - armedR) * o
    }
}
