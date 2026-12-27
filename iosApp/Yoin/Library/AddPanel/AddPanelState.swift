import QuartzCore
import SwiftUI
import UIKit
import YoinShared

/// A spring by its damping ratio and stiffness (mass 1), as the shared motion tokens give them.
struct AddSpring: Equatable, Sendable {
    var damping: Double
    var stiffness: Double

    init(damping: Double, stiffness: Double) {
        self.damping = damping
        self.stiffness = stiffness
    }

    private init(_ s: YoinTokens.MotionSpring) { self.init(damping: s.damping, stiffness: s.stiffness) }

    /// Small things: a press, a loader, a cover popping out, a plus.
    static let fast = AddSpring(Tokens.motion.expressiveFastSpatial)
    /// The panel and every piece of it.
    static let move = AddSpring(Tokens.motion.expressiveDefaultSpatial)
    static let slow = AddSpring(Tokens.motion.expressiveSlowSpatial)
    /// Colours and what only fades.
    static let fade = AddSpring(Tokens.motion.expressiveDefaultEffects)
    static let slowFade = AddSpring(Tokens.motion.expressiveSlowEffects)
    /// Follows the system keyboard up and down.
    static let keyboard = AddSpring(damping: 1, stiffness: 330)

    /// Where a value [from] its target and moving at [velocity] is after [t] seconds (exact, whatever the frame rate).
    func step(from x0: Double, velocity v0: Double, _ t: Double) -> (Double, Double) {
        let w = stiffness.squareRoot()
        if damping < 1 {
            let a = damping * w
            let wd = w * (1 - damping * damping).squareRoot()
            let b = (v0 + a * x0) / wd
            let e = exp(-a * t), c = cos(wd * t), s = sin(wd * t)
            return (e * (x0 * c + b * s), e * ((b * wd - a * x0) * c - (x0 * wd + a * b) * s))
        }
        let b = v0 + w * x0
        let e = exp(-w * t)
        return (e * (x0 + b * t), e * (b - w * (x0 + b * t)))
    }
}

/// One moving number: where it is, how fast, and where it goes. Retargeted mid-way, it keeps its speed.
@MainActor
final class AddValue {
    private(set) var value: CGFloat
    private(set) var velocity: CGFloat = 0
    private(set) var target: CGFloat
    private var spring = AddSpring.move
    /// How near counts as there: a hundredth of a point, or a thousandth of the way.
    private let near: CGFloat
    private(set) var running = false

    init(_ value: CGFloat, near: CGFloat = 0.001) {
        self.value = value
        target = value
        self.near = near
    }

    func snap(_ v: CGFloat) {
        value = v
        target = v
        velocity = 0
        running = false
    }

    func animate(to t: CGFloat, _ spring: AddSpring, velocity v: CGFloat? = nil) {
        target = t
        self.spring = spring
        if let v { velocity = v }
        running = true
    }

    /// [by] further from where it goes, in one step with the change that makes up for it.
    func carry(_ by: CGFloat, _ spring: AddSpring = .move) {
        value += by
        self.spring = spring
        running = true
    }

    func step(_ dt: Double) {
        guard running else { return }
        let (x, v) = spring.step(from: Double(value - target), velocity: Double(velocity), dt)
        value = target + CGFloat(x)
        velocity = CGFloat(v)
        if abs(x) < Double(near), abs(v) < Double(near) * 60 { snap(target) }
    }
}

/// Everything of the panel's that moves, as it is this frame.
struct AddNow: Equatable, Sendable {
    var moment = AddMoment()
    /// The button's colour (0) turned into the panel's (1).
    var tone: CGFloat = 0
    var wash: CGFloat = 0
    /// The whole panel's fade under Reduce Motion.
    var veil: CGFloat = 0
    /// The bar's two halves: 保存 and the results' arrow.
    var split: CGFloat = 0
    /// The back gesture over a page that steps back rather than closes.
    var peek: CGFloat = 0
    /// The button itself gone from its corner (1).
    var away: CGFloat = 0
}

/// What the panel is asked to be: its layout, what the stage grows out of, and what the bar is.
struct AddPanelSpec: Equatable, Sendable {
    var open: Bool
    var layout: AddLayout
    /// The key the stage grows out of (nil: none).
    var grown: AddKey?
    /// The shutter widened into its action.
    var act = false
    /// The bar in its two halves.
    var split = false
    /// The bar is drawn together into the ✕: a stage with nothing to press.
    var hushed = false
    /// The bar is the camera's shutter (and what it widens into).
    var shutter = false
    /// Something is still flying from the panel: it stays drawn until that has landed.
    var busy = false
}

/// The button that is the whole panel (Android AddPanelState): everything that moves in it, one spring each, and where
/// that puts every piece (`frame`). The page's button (`AddPanelButton`) holds it; `AddPanelLayer` draws it over the app.
@MainActor @Observable
final class AddPanelState {
    /// Reduce Motion: places change at once, the whole panel fades.
    var reduced = false
    /// Laid out right to left: the finished frame is mirrored (`facing`).
    var mirrored = false
    /// The page's button at rest, measured from the right in a right-to-left layout.
    private(set) var button: AddRect?
    private(set) var space: AddSpace?
    private(set) var layout = AddLayout(stage: .menu)
    /// The panel is drawn (opening, open or closing): the page's own button waits underneath.
    fileprivate(set) var shown = false {
        didSet {
            guard !shown, let offered else { return }
            self.offered = nil
            setButton(offered, mirrored: mirrored)
        }
    }
    /// Where the page has put its button meanwhile, out of the panel's keyboard's way.
    @ObservationIgnored private var offered: AddRect?
    /// Everything at rest at this stage.
    private(set) var places: AddPlaces?
    private(set) var frame: AddFrame?
    private(set) var now = AddNow()
    /// The finger is pulling the panel: what it went down on travels with it, and its lift is no tap there.
    @ObservationIgnored private(set) var pulling = false
    /// What has left its place in the panel and is flying: it isn't drawn there any more.
    var taken: String?
    /// The panel is its button again.
    @ObservationIgnored var onClosed: () -> Void = {}
    /// What the panel shows, set by its button.
    @ObservationIgnored var content: (AddPanelState) -> AnyView = { _ in AnyView(EmptyView()) }

    @ObservationIgnored private let open = AddValue(0)
    @ObservationIgnored private let tone = AddValue(0)
    @ObservationIgnored private let wash = AddValue(0)
    @ObservationIgnored private let veil = AddValue(0)
    @ObservationIgnored private let drag = AddValue(0, near: 0.05)
    @ObservationIgnored private let menu = AddValue(1)
    @ObservationIgnored private let grow = AddKey.allCases.map { _ in AddValue(0) }
    @ObservationIgnored private let pressed = AddKey.allCases.map { _ in AddValue(0) }
    @ObservationIgnored private let buttonPressed = AddValue(0)
    @ObservationIgnored private let away = AddValue(0)
    @ObservationIgnored private let hush = AddValue(0)
    @ObservationIgnored private let shutter = AddValue(0)
    @ObservationIgnored private let shutterPressed = AddValue(0)
    @ObservationIgnored private let act = AddValue(0)
    @ObservationIgnored private let split = AddValue(0)
    @ObservationIgnored private let naming = AddValue(0)
    @ObservationIgnored private let page = AddValue(0)
    @ObservationIgnored private let shrunk = AddValue(0)
    @ObservationIgnored private let peek = AddValue(0)
    @ObservationIgnored private let heightOff = AddValue(0, near: 0.05)
    @ObservationIgnored private let stageUpOff = AddValue(0, near: 0.05)
    @ObservationIgnored private let stageHeightOff = AddValue(0, near: 0.05)
    @ObservationIgnored private let noteOff = AddValue(0, near: 0.05)
    /// The keyboard's top against the window's foot (negative: up).
    @ObservationIgnored private let keyboard = AddValue(0, near: 0.05)
    /// Where the keys were before one more came (听歌识曲, once it can be offered), and how far they are from there.
    @ObservationIgnored private var keysWere: [AddRect?] = []
    @ObservationIgnored private let keysCome = AddValue(1)
    @ObservationIgnored private lazy var all: [AddValue] = [
        open, tone, wash, veil, drag, menu, buttonPressed, away, hush, shutter, shutterPressed, act, split, naming, page,
        shrunk, peek, heightOff, stageUpOff, stageHeightOff, noteOff, keyboard, keysCome,
    ] + grow + pressed

    @ObservationIgnored private var link: CADisplayLink?
    @ObservationIgnored private var last: CFTimeInterval?
    @ObservationIgnored private(set) var spec: AddPanelSpec?
    /// Closing: nil while open; the button's shape comes back once the panel is in it.
    @ObservationIgnored private var closing: Closing?
    private enum Closing { case shrinking, rounding }

    init(away: Bool = false) {
        if away { self.away.snap(1) }
        now.away = away ? 1 : 0
    }

    // MARK: Room

    func setButton(_ rect: AddRect, mirrored: Bool) {
        guard button != rect || self.mirrored != mirrored else {
            offered = nil
            return
        }
        // The page moves its button over the panel's own keyboard; the panel goes over that by itself, from where it rested.
        if shown, let button, button.x == rect.x, rect.y < button.y, self.mirrored == mirrored {
            offered = rect
            return
        }
        offered = nil
        button = rect
        self.mirrored = mirrored
        publish()
    }

    func setSpace(width: CGFloat, height: CGFloat, top: CGFloat, start: CGFloat) {
        room = AddSpace(width: width, height: height, top: top, start: start, floor: height)
        publish()
    }

    @ObservationIgnored private var room: AddSpace?

    /// The keyboard now covers [height] of the window's foot; [at]: there already (the panel opens with it up).
    func setKeyboard(_ height: CGFloat, atOnce: Bool = false) {
        guard keyboard.target != -height else { return }
        if atOnce || reduced { keyboard.snap(-height) } else { keyboard.animate(to: -height, .keyboard) }
        wake()
    }

    /// As drawn: the other way round in a right-to-left layout.
    func facing(_ rect: AddRect) -> AddRect { mirrored ? rect.mirrored(space?.width ?? 0) : rect }

    /// The size the stage's content is laid out at; it holds still while the keyboard moves the panel.
    var stageSize: CGSize { places.map { CGSize(width: $0.stage.w, height: $0.stage.h) } ?? .zero }
    var tall: CGFloat { places?.tall ?? 0 }

    // MARK: What it is asked to be

    /// [next] from here on: whatever is out keeps its place this frame and springs to its new one.
    func apply(_ next: AddPanelSpec) {
        let was = spec
        guard was != next else { return }
        spec = next
        lay(next.layout)
        drive(next, first: was == nil)
        wake()
    }

    private func lay(_ next: AddLayout) {
        guard next != layout else { return }
        let was = places
        let wasNote = layout.note
        layout = next
        resolve()
        guard let was, let now = places, !reduced, open.value >= 0.02 else { return }
        heightOff.carry(was.panel.h - now.panel.h)
        // Nothing lay in the stage before: it has no old place to come from (it grows out of its key).
        let fresh = was.stage.h <= 0
        if !fresh { stageUpOff.carry(now.stage.y - was.stage.y) }
        if !fresh, now.stage.h > 0 { stageHeightOff.carry(was.stage.h - now.stage.h) }
        if wasNote != next.note { noteOff.carry(wasNote - next.note) }
        if zip(was.keys, now.keys).contains(where: { ($0 == nil) != ($1 == nil) }) {
            keysWere = was.keys
            keysCome.snap(0)
            keysCome.animate(to: 1, .move)
        }
    }

    private func drive(_ s: AddPanelSpec, first: Bool) {
        let open = s.open
        if open { closing = nil } else if closing == nil { closing = .shrinking }
        if reduced, !open {
            // Nothing shrinks: the panel fades as it is, and is put back in the button once it can't be seen.
            fade(veil, 0, .fade)
            return
        }
        let at = s.layout.stage
        let out: Set<AddStage> = [.menu, .camera, .shot, .listen, .print]
        let keys = open && ((places?.keysFit ?? true) || s.grown != nil) && out.contains(at)
        // Closing, the keys go back into the button with it; from the rows or a new list they never were out.
        if open || at == .menu {
            let target: CGFloat = keys || !open ? 1 : 0
            if self.open.value < 0.02 { menu.snap(target) } else { to(menu, target) }
        }
        for key in AddKey.allCases { to(grow[key.rawValue], open && key == s.grown && at != .menu ? 1 : 0) }
        if open { to(hush, s.hushed ? 1 : 0) }
        to(shutter, open && s.shutter ? 1 : 0)
        to(act, open && s.shutter && (at == .shot || s.act) ? 1 : 0)
        to(split, open && s.split ? 1 : 0)
        to(naming, open && at == .new ? 1 : 0)
        to(page, open && at == .page ? 1 : 0)
        // Closing from the results page, the panel is its ✕ already.
        if open { to(shrunk, at == .print ? 1 : 0) }
        to(peek, 0)
        to(drag, 0)
        to(self.open, open ? 1 : 0)
        fade(tone, open ? 1 : 0)
        fade(wash, !open ? 0 : at == .print ? 1.33 : 1)
        fade(veil, open ? 1 : 0, .fade)
    }

    /// Springs [value] to [target], keeping its speed; at once under Reduce Motion.
    private func to(_ value: AddValue, _ target: CGFloat, _ spring: AddSpring = .move, velocity: CGFloat? = nil) {
        if value.target == target, value.running || value.value == target { return }
        if reduced { value.snap(target) } else { value.animate(to: target, spring, velocity: velocity) }
    }

    /// Only fades, Reduce Motion or not.
    private func fade(_ value: AddValue, _ target: CGFloat, _ spring: AddSpring = .slowFade) {
        if value.target == target, value.running || value.value == target { return }
        value.animate(to: target, spring)
    }

    // MARK: Fingers

    func press(_ key: AddKey, _ on: Bool) { to(pressed[key.rawValue], on ? 1 : 0, .fast); wake() }
    func pressButton(_ on: Bool) { to(buttonPressed, on ? 1 : 0, .fast); wake() }
    func pressShutter(_ on: Bool) { to(shutterPressed, on ? 1 : 0, .fast); wake() }
    func setAway(_ on: Bool) { fade(away, on ? 1 : 0, reduced ? .fade : .move); wake() }

    /// A tap on something in the panel, unless that finger was pulling it.
    func tap(_ go: () -> Void) { if !pulling { go() } }

    /// The finger's pull: down as it is, up damped.
    func pull(_ by: CGFloat) {
        pulling = true
        drag.snap(by > 0 ? by : by * 0.15)
        publish()
    }

    /// The finger let go at [speed] (points a second); true when it pulled far enough to close.
    func letGo(speed: CGFloat) -> Bool {
        // After the button under the finger has had its say.
        Task { @MainActor in pulling = false }
        let far = drag.value > 72 || (drag.value > 24 && speed > 500)
        if reduced { drag.snap(0) } else { drag.animate(to: 0, .move, velocity: far ? 0 : speed) }
        wake()
        return far
    }

    /// The back gesture's preview at [p] (0 … 1): the panel draws in, or the page it steps back from does.
    func back(_ p: CGFloat, stepsBack: Bool) {
        guard !reduced else { return }
        if stepsBack { peek.snap(p) } else { open.snap(1 - 0.45 * p) }
        publish()
    }

    func backCancelled() {
        to(peek, 0)
        to(open, 1)
        wake()
    }

    // MARK: Frames

    /// A frame is due while anything moves.
    private func wake() {
        publish()
        guard link == nil else { return }
        let l = CADisplayLink(target: AddPanelTicker(self), selector: #selector(AddPanelTicker.tick(_:)))
        l.preferredFrameRateRange = CAFrameRateRange(minimum: 60, maximum: 120, preferred: 120)
        l.add(to: .main, forMode: .common)
        link = l
        last = nil
    }

    fileprivate func tick(_ link: CADisplayLink) {
        // The first frame shows where things are; time runs from there.
        let dt = last.map { min(max(link.targetTimestamp - $0, 0), 1.0 / 20) } ?? 0
        last = link.targetTimestamp
        advance(dt * LaunchConfig.animationSpeed)
        if !all.contains(where: \.running) {
            self.link?.invalidate()
            self.link = nil
        }
    }

    /// Everything [dt] seconds further on (the display's clock; tests step it themselves).
    func advance(_ dt: Double) {
        if dt > 0 { for v in all { v.step(dt) } }
        settle()
        publish()
    }

    /// The panel is back in its button: put everything back, and say so.
    private func settle() {
        guard closing != nil, spec?.open == false, spec?.busy != true else { return }
        let still = ![open, veil, wash, drag].contains(where: \.running)
        guard still, (reduced ? veil : open).value < 0.01 else { return }
        if closing == .shrinking {
            closing = .rounding
            if reduced { for v in [open, tone, wash, hush, shutter, act, split, naming, page] + grow { v.snap(0) } }
            // From the results page the panel closed on its ✕: the round key takes the button's shape first.
            to(shrunk, 0, .fast)
            if shrunk.running { return }
        }
        guard !shrunk.running else { return }
        closing = nil
        hush.snap(0)
        menu.snap(1)
        taken = nil
        spec = nil
        layout = AddLayout(stage: .menu)
        publish()
        onClosed()
    }

    /// Whether the flight the panel waited for is over: closing goes on.
    func flightOver() { wake() }

    private func resolve() {
        guard let button, var room else { return }
        room.floor = room.height + keyboard.value
        space = room
        places = AddPlaces(button: button, space: room, layout: layout)
    }

    private func publish() {
        resolve()
        guard let button, let space, let rest = places else {
            // Not opened yet, so no window to lie in: the button by itself still comes, goes and is pressed.
            var next = now
            next.away = away.value
            next.moment.buttonPressed = buttonPressed.value
            if next != now { now = next }
            return
        }
        // A line of words over the field pushes the keys up as it comes.
        var spot = rest
        if noteOff.value != 0 {
            var l = layout
            l.note = max(0, l.note + noteOff.value)
            spot = AddPlaces(button: button, space: space, layout: l)
        }
        var m = AddMoment()
        m.open = open.value
        m.height = max(rest.panel.h + heightOff.value, AddPanelMetrics.button)
        m.stageY = rest.stage.y - stageUpOff.value
        m.stageH = max(rest.stage.h + stageHeightOff.value, 0)
        m.menu = menu.value
        m.grow = grow.map(\.value)
        m.pressed = pressed.map(\.value)
        m.buttonPressed = buttonPressed.value
        m.hush = hush.value
        m.shutter = shutter.value
        m.act = act.value
        m.shutterPressed = shutterPressed.value
        m.naming = naming.value
        m.page = page.value
        m.shrunk = shrunk.value
        m.drag = drag.value
        let next = AddNow(moment: m, tone: tone.value, wash: wash.value, veil: veil.value, split: split.value,
                          peek: peek.value, away: away.value)
        if next != now { now = next }
        let f = spot.frame(resting: button, m, keys: keysNow(spot.keys))
        if f != frame { frame = f }
    }

    private func keysNow(_ rest: [AddRect?]) -> [AddRect?] {
        let come = keysCome.value
        guard come != 1, keysWere.count == rest.count else { return rest }
        return zip(rest, keysWere).map { to, was in
            // A new one grows from its own middle.
            to.map { addMix(was ?? AddRect($0.midX, $0.midY, 0, 0), $0, come) }
        }
    }

    // MARK: Where things that fly off start

    @ObservationIgnored private var anchors: [String: CGRect] = [:]

    /// Remembers where [key] is, for what flies off from it (nil: it left).
    func setAnchor(_ key: String, _ rect: CGRect?) { anchors[key] = rect }
    func start(of key: String) -> CGRect? { anchors[key] }

    /// The stage on screen this frame, as much of it as shows.
    var stageOnScreen: CGRect? { frame?.grown.map { facing($0).cgRect } }
}

/// The display's clock, without holding the state.
@MainActor
private final class AddPanelTicker: NSObject {
    weak var state: AddPanelState?
    init(_ state: AddPanelState) { self.state = state }

    @objc func tick(_ link: CADisplayLink) {
        guard let state else { return link.invalidate() }
        state.tick(link)
    }
}

/// Where an open panel is drawn: over everything of the app's.
@MainActor @Observable
final class AddPanelHost {
    static let shared = AddPanelHost()
    private(set) var panel: AddPanelState?
    /// How much of the window's foot the keyboard covers.
    @ObservationIgnored private(set) var keyboard: CGFloat = 0
    @ObservationIgnored private var observer: NSObjectProtocol?

    private init() {
        observer = NotificationCenter.default.addObserver(forName: UIResponder.keyboardWillChangeFrameNotification, object: nil,
                                                          queue: .main) { note in
            let end = (note.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? NSValue)?.cgRectValue
            MainActor.assumeIsolated { AddPanelHost.shared.keyboardMoves(to: end) }
        }
    }

    private func keyboardMoves(to end: CGRect?) {
        guard let end, let window = LastWindow.window else { return }
        let rect = window.convert(end, from: window.screen.coordinateSpace)
        // One floating or split over an iPad's page isn't in the way.
        let docked = rect.maxY >= window.bounds.height - 1 && rect.width >= window.bounds.width - 1
        keyboard = docked ? max(0, window.bounds.height - rect.minY) : 0
        panel?.setKeyboard(keyboard)
    }

    func show(_ state: AddPanelState) {
        if panel !== state { panel?.shown = false }
        state.setKeyboard(keyboard, atOnce: true)
        state.shown = true
        panel = state
    }

    func hide(_ state: AddPanelState) {
        state.shown = false
        if panel === state { panel = nil }
    }
}
