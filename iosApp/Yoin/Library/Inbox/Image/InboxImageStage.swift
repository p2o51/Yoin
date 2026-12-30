import SwiftUI
import UIKit

/// One picture's own part of the page: how far it is moved up in its window (≤ 0), how much larger than it two fingers have
/// made it, and how far it is then moved to the left (≤ 0).
@MainActor
final class LivePicture {
    let pan = Glide(0, near: 0.1)
    let zoom = Glide(1)
    let shift = Glide(0, near: 0.1)

    func leastPan(_ frame: PictureFrame) -> CGFloat { min(0, frame.height - frame.imageHeight * zoom.glimpse) }
    func leastShift(_ frame: PictureFrame) -> CGFloat { min(0, frame.width * (1 - zoom.glimpse)) }
}

/// The pictures side by side, and what a finger does to them (Android InboxImagePictures.kt, InboxImagePicture.kt): a pull to
/// the side goes on to the next, under the finger all the way; words being chosen, a stroke that begins on one picks
/// words, and only one that begins beside them turns the picture; up and down it scrolls; two fingers make it larger. A
/// tap on a name puts that song right; elsewhere it gives the picture all the room.
@MainActor
final class ImageStage {
    /// Which one is looked at: 0 the first; between two while one goes on to the next.
    let at: Glide
    private var pictures: [String: LivePicture] = [:]

    var state = InboxImageScreenState()
    var plan: ImagePlan?
    /// The words that can be picked in the picture in view, and its songs' names, in the picture's own pixels.
    var spots: [WordSpot] = []
    var marks: [NameMark] = []

    var onTurn: (Int) -> Void = { _ in }
    var onSwap: (String) -> Void = { _ in }
    /// Where it was tapped, a share of the picture's height.
    var onBig: (CGFloat) -> Void = { _ in }
    var onPick: (Set<Int>, Bool) -> Void = { _, _ in }
    var springs = InboxSprings.now

    static let zoomMost: CGFloat = 5
    static let holdBack: CGFloat = 0.2
    /// A flick this fast goes on to the next, points a second; and so does a pull this far, in pictures.
    static let flick: CGFloat = 400
    static let turnFrom: CGFloat = 0.35

    /// The picture the page opened with, until its marks have begun to draw themselves.
    var fresh: String?

    init(at: Int, fresh: String?) {
        self.at = Glide(CGFloat(at))
        self.fresh = fresh
    }

    /// What it is about now. The first picture it hears of is the one the page opened with.
    func take(_ state: InboxImageScreenState, _ plan: ImagePlan, _ springs: InboxSprings) {
        if self.plan == nil { fresh = state.picture?.id }
        (self.state, self.plan, self.springs) = (state, plan, springs)
    }

    subscript(id: String) -> LivePicture {
        if let there = pictures[id] { return there }
        let made = LivePicture()
        pictures[id] = made
        return made
    }

    private var here: (picture: ImagePictureUI, live: LivePicture, frame: PictureFrame)? {
        guard let picture = state.picture, let plan else { return nil }
        return (picture, self[picture.id], plan.frame(picture.ratio))
    }

    // MARK: Turning

    func turn(_ to: Int, velocity: CGFloat = 0) {
        let target = min(max(to, 0), max(0, state.pictures.count - 1))
        if target != state.at {
            ImageFeel.tick()
            onTurn(target)
        }
        at.go(CGFloat(target), springs.place, velocity: velocity)
    }

    // MARK: Where a finger is

    /// Under a point of the stage, in the picture's own pixels; nil: beside it.
    private func onImage(_ p: CGPoint) -> (at: CGPoint, scale: CGFloat)? {
        guard let (picture, live, frame) = here, let plan, picture.image.width > 0, frame.width > 0 else { return nil }
        let x = p.x - (plan.middle - frame.width / 2), y = p.y - (plan.pictureHeight - frame.height) / 2
        guard x >= 0, y >= 0, x <= frame.width, y <= frame.height else { return nil }
        let scale = frame.width / CGFloat(picture.image.width) * live.zoom.glimpse
        return (CGPoint(x: (x - live.shift.glimpse) / scale, y: (y - live.pan.glimpse) / scale), scale)
    }

    private static let reach: CGFloat = 10

    private func word(_ p: CGPoint) -> WordSpot? { onImage(p).flatMap { ImageWords.at(spots, $0.at, reach: Self.reach / $0.scale) } }

    func tapped(_ p: CGPoint) {
        guard !state.busy, let on = onImage(p), let (_, live, frame) = here else { return }
        if state.words != nil {
            guard let word = word(p) else { return }
            ImageFeel.tick()
            onPick([word.index], !state.here.picked.contains(word.index))
        } else if state.mode == .songs {
            if let name = marks.first(where: { mark in mark.boxes.contains { $0.distance(on.at) <= Self.reach / 2 / on.scale } }) {
                ImageFeel.tick()
                onSwap(name.key)
            } else if plan?.grows(frame.imageHeight / max(frame.width, 1)) == true {
                ImageFeel.tick()
                let y = p.y - ((plan?.pictureHeight ?? 0) - frame.height) / 2
                onBig((y - live.pan.glimpse) / max(1, frame.imageHeight * live.zoom.glimpse))
            }
        }
    }

    // MARK: One finger

    private enum Drag {
        /// Words from the first one on; they are taken, or let go.
        case words(from: Int, adding: Bool, over: Int)
        case turn(from: CGFloat)
        case shift(from: CGFloat)
        case scroll(from: CGFloat)
    }

    private var drag: Drag?

    /// What a movement that began at [p] does; false: nothing. [wheel]: two fingers on a trackpad, or a mouse's wheel.
    func dragBegan(_ p: CGPoint, toEnd: Bool, horizontal: Bool, wheel: Bool) -> Bool {
        drag = nil
        guard let (_, live, frame) = here else { return false }
        if horizontal {
            if state.words != nil, !wheel, let word = word(p) {
                drag = .words(from: word.index, adding: !state.here.picked.contains(word.index), over: -1)
                return true
            }
            let least = live.leastShift(frame), shift = live.shift.glimpse
            if least < 0, toEnd ? shift < 0 : shift > least {
                drag = .shift(from: shift)
            } else if state.several {
                drag = .turn(from: at.glimpse)
            }
        } else if live.zoom.glimpse > 1.01 || frame.imageHeight > frame.height + 1 {
            drag = .scroll(from: live.pan.glimpse)
        }
        return drag != nil
    }

    func dragged(_ p: CGPoint, by: CGPoint) {
        guard let (_, live, frame) = here, let plan else { return }
        switch drag {
        case .words(let from, let adding, let over):
            guard let word = word(p), word.index != over else { return }
            ImageFeel.tick()
            onPick(Set(min(from, word.index)...max(from, word.index)), adding)
            drag = .words(from: from, adding: adding, over: word.index)
        case .shift(let from): live.shift.snap(min(0, max(live.leastShift(frame), from + by.x)))
        case .turn(let from):
            let held = from - by.x / max(1, plan.step)
            at.snap(Self.held(held, 0, CGFloat(max(0, state.pictures.count - 1))))
        case .scroll(let from): live.pan.snap(Self.held(from + by.y, live.leastPan(frame), 0))
        case nil: break
        }
    }

    func dragEnded(by: CGPoint, velocity: CGPoint, cancelled: Bool) {
        defer { drag = nil }
        guard let (_, live, frame) = here, let plan else { return }
        switch drag {
        case .turn(let from):
            let gone = from - by.x / max(1, plan.step) - CGFloat(state.at)
            turn(cancelled ? state.at : Self.turned(from: state.at, gone: gone, velocity: velocity.x), velocity: -velocity.x / max(1, plan.step))
        case .scroll: letGo(live.pan, velocity.y, least: live.leastPan(frame))
        case .shift: letGo(live.shift, velocity.x, least: live.leastShift(frame))
        default: break
        }
    }

    /// Where the pictures go once let go: a flick, or a good part of the way; never past the next one.
    static func turned(from: Int, gone: CGFloat, velocity: CGFloat) -> Int {
        if abs(velocity) > flick { return from - (velocity * gone <= 0 ? (velocity > 0 ? 1 : -1) : 0) }
        return abs(gone) > turnFrom ? from + (gone > 0 ? 1 : -1) : from
    }

    private static func held(_ v: CGFloat, _ least: CGFloat, _ most: CGFloat) -> CGFloat {
        v < least ? least + (v - least) * holdBack : v > most ? most + (v - most) * holdBack : v
    }

    /// Let go: it runs on, as a scroll view does, and stops at an end; past one it comes back.
    private func letGo(_ glide: Glide, _ velocity: CGFloat, least: CGFloat) {
        let now = glide.glimpse
        guard now <= 0, now >= least else { return glide.go(min(0, max(least, now)), springs.place, velocity: velocity) }
        let to = min(0, max(least, now + velocity * 0.499))
        guard abs(to - now) > 0.5 else { return }
        // Critically damped at this pace it slows as a scroll does, from the finger's own speed.
        let pace = max(2, abs(velocity) / abs(to - now))
        glide.go(to, Spring(mass: 1, stiffness: pace * pace, damping: 2 * pace), velocity: velocity)
    }

    // MARK: Two fingers

    private var pinch: (zoom: CGFloat, x: CGFloat, y: CGFloat, at: CGPoint, scale: CGFloat)?

    func pinched(_ p: CGPoint, scale: CGFloat) {
        guard let (_, live, frame) = here, let plan else { return }
        drag = nil
        let at = CGPoint(x: p.x - (plan.middle - frame.width / 2), y: p.y - (plan.pictureHeight - frame.height) / 2)
        var now = pinch ?? (live.zoom.glimpse, live.shift.glimpse, live.pan.glimpse, at, scale)
        let zoom = min(Self.zoomMost, max(1, now.zoom * scale / max(0.01, now.scale)))
        // What is between the fingers stays there.
        now.x = at.x - (now.at.x - now.x) * zoom / now.zoom
        now.y = at.y - (now.at.y - now.y) * zoom / now.zoom
        (now.zoom, now.at, now.scale) = (zoom, at, scale)
        pinch = now
        live.zoom.snap(zoom)
        live.shift.snap(min(0, max(min(0, frame.width * (1 - zoom)), now.x)))
        live.pan.snap(min(0, max(min(0, frame.height - frame.imageHeight * zoom), now.y)))
    }

    func pinchEnded() { pinch = nil }
}

/// All the touches on the pictures, in one place: which of them it is depends on where it began and what the page is for.
struct ImageTouches: UIViewRepresentable {
    var stage: ImageStage

    func makeUIView(context: Context) -> UIView {
        let view = UIView()
        view.isAccessibilityElement = false
        let own = context.coordinator
        let tap = UITapGestureRecognizer(target: own, action: #selector(Coordinator.tap))
        let pan = UIPanGestureRecognizer(target: own, action: #selector(Coordinator.pan))
        pan.maximumNumberOfTouches = 1
        pan.allowedScrollTypesMask = .all
        let pinch = UIPinchGestureRecognizer(target: own, action: #selector(Coordinator.pinch))
        own.finger = pan
        for gesture in [tap, pan, pinch] as [UIGestureRecognizer] {
            gesture.delegate = own
            view.addGestureRecognizer(gesture)
        }
        return view
    }

    func updateUIView(_ view: UIView, context: Context) { context.coordinator.stage = stage }

    func makeCoordinator() -> Coordinator { Coordinator(stage: stage) }

    @MainActor
    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        var stage: ImageStage
        weak var finger: UIPanGestureRecognizer?

        init(stage: ImageStage) { self.stage = stage }

        private func place(_ gesture: UIGestureRecognizer) -> CGPoint {
            gesture.view.map { $0.convert(gesture.windowPoint, from: nil) } ?? .zero
        }

        func gestureRecognizerShouldBegin(_ gesture: UIGestureRecognizer) -> Bool {
            guard let pan = gesture as? UIPanGestureRecognizer else { return true }
            let moved = pan.windowTranslation, speed = pan.windowVelocity
            let way = hypot(moved.x, moved.y) >= 4 ? moved : speed
            let p = place(pan)
            return stage.dragBegan(CGPoint(x: p.x - moved.x, y: p.y - moved.y), toEnd: way.x > 0, horizontal: abs(way.x) > abs(way.y),
                                   wheel: pan.numberOfTouches == 0)
        }

        @objc func tap(_ gesture: UITapGestureRecognizer) { stage.tapped(place(gesture)) }

        @objc func pan(_ gesture: UIPanGestureRecognizer) {
            switch gesture.state {
            case .began, .changed: stage.dragged(place(gesture), by: gesture.windowTranslation)
            case .ended: stage.dragEnded(by: gesture.windowTranslation, velocity: gesture.windowVelocity, cancelled: false)
            case .cancelled, .failed: stage.dragEnded(by: gesture.windowTranslation, velocity: .zero, cancelled: true)
            default: break
            }
        }

        @objc func pinch(_ gesture: UIPinchGestureRecognizer) {
            switch gesture.state {
            case .began, .changed:
                // Once it was two, the last finger to go neither drags nor taps.
                if finger?.isEnabled == true { finger?.isEnabled = false }
                if gesture.numberOfTouches >= 2 { stage.pinched(place(gesture), scale: gesture.scale) }
            default:
                stage.pinchEnded()
                finger?.isEnabled = true
            }
        }
    }
}
