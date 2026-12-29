import QuartzCore
import SwiftUI
import UIKit

/// The phone's `NavigationStack` stepping back under Now Playing or a sheet, scaled on its layer alone.
///
/// Scaling it in SwiftUI (`RenderScale`) moved UIKit's navigation view away from the screen's edges on every
/// frame, so UIKit worked out new safe-area insets each time (68 → 40 pt at the top) and every page in the
/// stack was laid out again: 15–25 ms a frame on an iPhone Air with an album page open, against 8 for 120 Hz.
/// `sublayerTransform` leaves each view's frame alone, so the pages keep the insets they were laid out with,
/// and a spring runs in the render server without a frame of the app's own.
@MainActor
final class RecedePlane {
    private weak var navigation: UINavigationController?
    private var scale: CGFloat = 1
    private static let key = "yoin.recede"

    func attach(_ controller: UINavigationController) {
        guard navigation !== controller else { return }
        navigation?.view.layer.removeAnimation(forKey: Self.key)
        navigation?.view.layer.sublayerTransform = CATransform3DIdentity
        navigation = controller
        set(scale, spring: false)
    }

    /// The height SwiftUI lays the shell out in (the screen less its safe area): the scale is about its centre,
    /// as `RenderScale`'s is.
    var safeHeight: CGFloat {
        guard let view = navigation?.viewIfLoaded, let window = view.window else { return 0 }
        return window.bounds.height - window.safeAreaInsets.top - window.safeAreaInsets.bottom
    }

    /// `spring`: to the new scale on the recede's own spring, from wherever it is; otherwise there at once
    /// (a drag or a sheet gives every frame itself).
    func set(_ value: CGFloat, spring: Bool) {
        scale = value
        guard let view = navigation?.viewIfLoaded else { return }
        let layer = view.layer
        let to = Self.transform(value, bounds: view.bounds, insets: view.window?.safeAreaInsets ?? .zero)
        let from = layer.presentation()?.sublayerTransform ?? layer.sublayerTransform
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        layer.sublayerTransform = to
        layer.removeAnimation(forKey: Self.key)
        if spring, view.window != nil, !CATransform3DEqualToTransform(from, to) {
            let move = CASpringAnimation(perceptualDuration: WorldRecedeSpring.response,
                                         bounce: 1 - WorldRecedeSpring.damping)
            move.keyPath = "sublayerTransform"
            move.fromValue = from
            move.toValue = to
            move.duration = move.settlingDuration
            move.preferredFrameRateRange = CAFrameRateRange(minimum: 80, maximum: 120, preferred: 120)
            layer.add(move, forKey: Self.key)
        }
        CATransaction.commit()
    }

    /// `sublayerTransform` works about the layer's centre; the safe area's centre is a little below it.
    nonisolated static func transform(_ scale: CGFloat, bounds: CGRect, insets: UIEdgeInsets) -> CATransform3D {
        guard abs(scale - 1) > 0.0001 else { return CATransform3DIdentity }
        let off = (insets.top - insets.bottom) / 2
        return CATransform3DScale(CATransform3DMakeTranslation(0, off * (1 - scale), 0), scale, scale, 1)
    }
}

/// The recede's spring, for SwiftUI and the layer alike.
enum WorldRecedeSpring {
    static let response: Double = 0.36
    static let damping: Double = 0.96
    static var animation: Animation { .spring(response: response, dampingFraction: damping) }
}

extension EnvironmentValues {
    /// Set by the phone's shell; its pages hand their navigation controller to it.
    @Entry var recedePlane: RecedePlane? = nil
}

extension View {
    /// On the pages of the phone's `NavigationStack`: tells the plane which navigation controller it scales.
    func recedesWithPlane() -> some View { background(RecedePlaneFinder().allowsHitTesting(false).accessibilityHidden(true)) }
}

private struct RecedePlaneFinder: UIViewRepresentable {
    @Environment(\.recedePlane) private var plane

    func makeUIView(context: Context) -> Finder { Finder() }
    func updateUIView(_ view: Finder, context: Context) { view.plane = plane }

    final class Finder: UIView {
        weak var plane: RecedePlane? { didSet { find() } }

        override func didMoveToWindow() {
            super.didMoveToWindow()
            find()
        }

        private func find() {
            guard window != nil, let plane else { return }
            var next: UIResponder? = self
            while let r = next {
                if let navigation = r as? UINavigationController { return plane.attach(navigation) }
                next = r.next
            }
        }
    }
}

/// The shell's bar, drawn over the `NavigationStack`: scaled with it, about the same centre.
struct RecedeBarScale: GeometryEffect {
    var scale: CGFloat
    /// `RecedePlane.safeHeight`: the bar's foot is the safe area's.
    var safeHeight: CGFloat
    var animatableData: CGFloat {
        get { scale }
        set { scale = newValue }
    }
    func effectValue(size: CGSize) -> ProjectionTransform {
        guard abs(scale - 1) > 0.0001 else { return ProjectionTransform(.identity) }
        let y = size.height - safeHeight / 2
        return ProjectionTransform(CGAffineTransform(translationX: size.width / 2 * (1 - scale), y: y * (1 - scale))
            .scaledBy(x: scale, y: scale))
    }
}
