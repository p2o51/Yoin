import UIKit

// Touches and drags in the window's own space, the one `convert(_, to: nil)` and SwiftUI's global frames use.
//
// UIKit's `in: nil` is not that space on an iPad on its side: there it answers in the portrait one, so x and y change
// places. A tap low on the left read as one on Focus's cover, and pulling Home down read as pulling it sideways.
// `SourceGuardrailTests` keeps `in: nil` out of the app.

extension UITouch {
    /// Where the finger is, in its window.
    var windowPoint: CGPoint { location(in: window) }
}

extension UIGestureRecognizer {
    /// The window this recognizer's view is in (the view itself, when it is on the window).
    fileprivate var ownWindow: UIView? { (view as? UIWindow) ?? view?.window }

    /// Where the gesture is, in its window.
    var windowPoint: CGPoint { location(in: ownWindow) }
}

extension UIPanGestureRecognizer {
    /// How far the finger has gone, in the window's directions.
    var windowTranslation: CGPoint { translation(in: ownWindow) }
    /// How fast it goes, in the window's directions.
    var windowVelocity: CGPoint { velocity(in: ownWindow) }
}
