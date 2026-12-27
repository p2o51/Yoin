import SwiftUI

/// The app's one sideways pull (Android `SwipePillState`, YOI-164): how far a row or a cover is pulled, where the
/// line is that a release past it goes through, and how it folds once done. The Inbox's covers and its playlists'
/// songs are pulled by it.
@MainActor
@Observable
final class SwipePull {
    /// Points toward the end (> 0) or the start (< 0), whatever way the layout reads.
    let offset = Glide(0, near: 0.1)
    /// 0 → 1: folding away once done.
    let collapse = Glide(0)
    var width: CGFloat = 1

    /// Whether it is pulled toward the start, and toward the end.
    var allowStart = true
    var allowEnd = true

    /// -1 once let go toward the start, +1 toward the end, 0 before.
    private(set) var committed = 0

    /// Pulled this share of its width, letting go goes through; the tick sits on the line.
    static let commitShare: CGFloat = 0.38
    /// A fling this fast goes through whatever the distance (points a second).
    static let commitVelocity: CGFloat = 500
    /// How far across the slide is when the fold may begin, and the beat the filled pill holds first.
    static let foldStart: CGFloat = 0.97
    static let foldHold: Double = 120
    /// The beat of a row that comes back: nothing folds, so the words are read before it returns.
    static let readHold: Double = 420

    private var line: CGFloat { width * Self.commitShare }

    var armedStart: Bool { committed < 0 || (committed == 0 && -offset.value >= line) }
    var armedEnd: Bool { committed > 0 || (committed == 0 && offset.value >= line) }
    var armed: Bool { armedStart || armedEnd }

    /// 0 at rest, 1 on the line, either way.
    var pull: CGFloat { min(1.6, max(0, abs(offset.value) / max(1, line))) }

    /// In the hand, [to] points from its place.
    func drag(to: CGFloat) {
        guard committed == 0 else { return }
        offset.snap(min(allowEnd ? width : 0, max(allowStart ? -width : 0, to)))
    }

    /// Where a release at [velocity] goes: -1 the start, +1 the end, 0 springs back (a fling it can't take).
    func release(_ velocity: CGFloat) -> Int {
        if committed != 0 { return 0 }
        if allowStart, armedStart || (velocity < -Self.commitVelocity && offset.value < 0) { return -1 }
        if allowEnd, armedEnd || (velocity > Self.commitVelocity && offset.value > 0) { return 1 }
        return 0
    }

    /// Slides off toward [direction], its pill filling the room and saying so, and folds as the slide lands; or it
    /// comes back, or is taken out of its list ([ends]). False: it was on its way already.
    @discardableResult
    func commit(_ direction: Int, slide: Spring, fold: Spring, ends: SwipePillEnd = .folds, done: () -> Void = {}) async -> Bool {
        guard committed == 0 else { return false }
        committed = direction
        offset.go(CGFloat(direction) * width, slide)
        await GlideClock.shared.until { [offset, weak self] in
            guard let self else { return true }
            return !offset.running || abs(offset.value) >= self.width * Self.foldStart
        }
        await GlideClock.shared.beat(ends == .returns ? Self.readHold : Self.foldHold)
        if ends == .folds { await collapse.run(1, fold) }
        done()
        guard ends == .returns else { return true }
        await offset.run(0, slide)
        committed = 0
        return true
    }

    /// What was asked for didn't happen: back where it was, unfolding.
    func restore(_ fold: Spring) {
        offset.snap(0)
        committed = 0
        collapse.go(0, fold)
    }
}

/// A sideways pull with a finger, a pointer or a pencil: it begins only when the first movement runs sideways, so a
/// vertical swipe stays the scroll's. Points and points a second, as they are on the screen.
struct SwipePan: UIGestureRecognizerRepresentable {
    var enabled = true
    var began: () -> Void = {}
    var changed: (CGFloat) -> Void
    var ended: (_ velocity: CGFloat, _ cancelled: Bool) -> Void

    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        func gestureRecognizerShouldBegin(_ g: UIGestureRecognizer) -> Bool {
            guard let pan = g as? UIPanGestureRecognizer else { return false }
            let t = pan.windowTranslation
            let v = pan.windowVelocity
            let d = hypot(t.x, t.y) >= 4 ? t : v
            return abs(d.x) > abs(d.y) * 1.2
        }
    }

    func makeCoordinator(converter: CoordinateSpaceConverter) -> Coordinator { Coordinator() }

    func makeUIGestureRecognizer(context: Context) -> UIPanGestureRecognizer {
        let pan = UIPanGestureRecognizer()
        pan.maximumNumberOfTouches = 1
        pan.isEnabled = enabled
        pan.delegate = context.coordinator
        return pan
    }

    func updateUIGestureRecognizer(_ pan: UIPanGestureRecognizer, context: Context) {
        if pan.isEnabled != enabled { pan.isEnabled = enabled }
    }

    func handleUIGestureRecognizerAction(_ pan: UIPanGestureRecognizer, context: Context) {
        switch pan.state {
        case .began:
            began()
            changed(pan.windowTranslation.x)
        case .changed: changed(pan.windowTranslation.x)
        case .ended: ended(pan.windowVelocity.x, false)
        case .cancelled, .failed: ended(0, true)
        default: break
        }
    }
}
