import SwiftUI
import UIKit

/// Phone Now Playing presentation: the bar's glass pill morphs into the page
/// and back, iOS 26 Apple Music style.
///
/// One displacement state (`progress`, 0 = folded into the pill, 1 = the
/// full page) feeds everything: the ⌄ button and `npExpanded` spring it, the
/// drag-down moves it 1:1 and hands it to the same spring on release with
/// the finger's velocity (AGENTS.md ShellOverlayDown: one controller). The
/// spring is read every frame (not `withAnimation`), so every layer reads
/// the same value: one glass shape whose frame and corners go from the pill's
/// rect to the screen, the page laid out at full size inside it (scaled to
/// the shape's width, masked by it), and the cover and title flying from
/// the pill's frames to the page's.
@MainActor
@Observable
final class NowPlayingPresentation {
    /// 0 = the pill, 1 = the full page; above 1 only while dragged up (rubber band).
    private(set) var progress: CGFloat = 0
    /// The morph is in the tree (the bar hides its pill meanwhile).
    private(set) var mounted: Bool {
        get { told(\.mounted, now.mounted) }
        set { tell(\.mounted, \.mounted, newValue) }
    }
    /// Away from rest at full size: the flying cover / title are drawn and
    /// the page's own are hidden.
    private(set) var inFlight: Bool {
        get { told(\.inFlight, now.inFlight) }
        set { tell(\.inFlight, \.inFlight, newValue) }
    }
    /// Secondary chrome (top bar, lyrics, bottom pills) is faded in: flips `true` early as an open
    /// morph nears landing (`progress >= 0.72`, ~170 ms) so fade-in finishes right as the card arrives
    /// rather than popping after `inFlight` settles; always `true` when `fromPanel` or `snapOpen()`.
    private(set) var chromeReady: Bool {
        get { told(\.chromeReady, now.chromeReady) }
        set { tell(\.chromeReady, \.chromeReady, newValue) }
    }
    /// Background Liquid Glass is active while `mounted` (always on from Frame 0 through settle,
    /// drag-in-hand, and collapse until unmount) so the morph surface never swaps between a flat tint
    /// fill and Liquid Glass mid-gesture or at either endpoint (YOI-187).
    private(set) var glassReady: Bool {
        get { told(\.glassReady, now.glassReady) }
        set { tell(\.glassReady, \.glassReady, newValue) }
    }
    /// Nested button Liquid Glass + shadows are visibly faded in: starts after `controlsGlassStaggerMs`
    /// (36 ms) + `controlsGlassMountWarmupMs` (85 ms) once `.yGlassEffect` has materialized behind the
    /// stand-in cover while the card is stationary so the handover never pauses motion or dips mid-fade.
    private(set) var controlsGlassReady: Bool {
        get { told(\.controlsGlassReady, now.controlsGlassReady) }
        set { tell(\.controlsGlassReady, \.controlsGlassReady, newValue) }
    }
    /// Whether nested button Liquid Glass is structurally enabled (`.regular` vs `.identity`).
    /// Stays `true` while the flight stand-in fades back in front of the glass on drag/close start,
    /// then drops to `.identity` once covered so flight has zero nested offscreen passes (YOI-187).
    private(set) var controlsGlassMounted: Bool {
        get { told(\.controlsGlassMounted, now.controlsGlassMounted) }
        set { tell(\.controlsGlassMounted, \.controlsGlassMounted, newValue) }
    }
    /// Discrete gate for Focus entry (F7): flips `true` once the opening morph has visually landed
    /// (`progress >= focusReadyProgress`, 0.98) so tapping the cover right at landing enters Focus
    /// immediately without waiting ~0.2 s for the spring tail or observing 120 Hz `progress`.
    private(set) var focusEntryReady: Bool {
        get { told(\.focusEntryReady, now.focusEntryReady) }
        set { tell(\.focusEntryReady, \.focusEntryReady, newValue) }
    }
    private(set) var dragging: Bool {
        get { told(\.dragging, now.dragging) }
        set { tell(\.dragging, \.dragging, newValue) }
    }

    /// The switches above, as they are now. Their readers are told of a change once it is made, not before, as
    /// `@Observable` does: with another change still waiting, SwiftUI draws right inside that notice (`setMounted`'s
    /// transaction flushes it). A view then read the old value and was told nothing more: an open page without its
    /// header, lyrics or progress, or the page under it still stepped back after a close (as `AppModel.path`, YOI-224).
    private struct Switches {
        var mounted = false
        var inFlight = false
        var chromeReady = false
        var glassReady = false
        var controlsGlassReady = false
        var controlsGlassMounted = false
        var focusEntryReady = false
        var dragging = false
        var warming = false
        var focusClosing = false
    }
    @ObservationIgnored private var now = Switches()

    private func told(_ key: KeyPath<NowPlayingPresentation, Bool>, _ value: Bool) -> Bool {
        access(keyPath: key)
        return value
    }

    private func tell(_ key: KeyPath<NowPlayingPresentation, Bool>, _ part: WritableKeyPath<Switches, Bool>, _ value: Bool) {
        guard now[keyPath: part] != value else { return }
        now[keyPath: part] = value
        withMutation(keyPath: key) {}
    }

    nonisolated static let chromeOpenThreshold: CGFloat = 0.72
    nonisolated static let focusReadyProgress: CGFloat = 0.98
    nonisolated static let controlsGlassStaggerMs = 36
    nonisolated static let controlsGlassMountWarmupMs = 85
    nonisolated static let controlsGlassCrossfadeMs = 150
    @ObservationIgnored private var controlsGlassTask: Task<Void, Never>?
    @ObservationIgnored private var controlsGlassUnmountTask: Task<Void, Never>?

    /// Folding back into the pill on its own (not held). The bar's pill
    /// stays hidden until the spring settles, which is a while after the
    /// shape has visibly landed on it: a tap there meanwhile lands on the
    /// morph, so the morph takes it as the pill's tap and opens again.
    var closing: Bool { mounted && !dragging && target == 0 && !warming }
    /// Mounted at rest under the pill on touch-down (`prewarm`): the page's
    /// first build runs while the finger is still down, not on the open's
    /// first frame (60-150 ms on an iPhone Air).
    private(set) var warming: Bool {
        get { told(\.warming, now.warming) }
        set { tell(\.warming, \.warming, newValue) }
    }
    @ObservationIgnored private var warmTask: Task<Void, Never>?

    /// iPad: the side panel's global frame and corner radius. While `fromPanel`, the morph grows out of
    /// the panel (and folds back into it) instead of the pill: Android's Panel ⇄ Full.
    var panelFrame: CGRect = .zero
    var panelRadius: CGFloat = 0
    var fromPanel = false

    /// Global frames of the bar's pill and its cover / title: where the page folds into and its cover
    /// and title fly to. Set through `pillMeasured`.
    var pillFrame: CGRect = .zero
    var pillCoverFrame: CGRect = .zero
    var pillTitleFrame: CGRect = .zero

    enum PillPart { case pill, cover, title }
    /// What the bar measured last, kept unobserved while the page is up.
    @ObservationIgnored private var measuredPill: [PillPart: CGRect] = [:]

    /// The bar's pill (or its cover / title) laid out at `frame`. Published while the page is folded
    /// away or folding into the pill; up (or opening) it is only kept, so the bar can't rebuild the
    /// morph on every frame. Folding, it must reach the morph: Go to album pushes the album page as
    /// the page folds, the album page's bar puts the pill beside its Play split, and the page and its
    /// cover went on to where the pill had been on the screen before (near the middle).
    func pillMeasured(_ part: PillPart, _ frame: CGRect) {
        measuredPill[part] = frame
        if !mounted || closing { publishPill(part) }
    }

    private func publishPill(_ part: PillPart) {
        guard let r = measuredPill[part] else { return }
        switch part {
        case .pill: if !r.nearlyMatches(pillFrame) { pillFrame = r }
        case .cover: if !r.nearlyMatches(pillCoverFrame) { pillCoverFrame = r }
        case .title: if !r.nearlyMatches(pillTitleFrame) { pillTitleFrame = r }
        }
    }
    /// The page's cover / title in page space (= the screen at rest).
    /// Where the page's cover is drawn: the stage's own transforms (the
    /// expanded dock into the top bar, focus) sit outside the anchor, so
    /// they are in this frame, mid-animation too.
    var pageCoverFrame: CGRect = .zero
    /// The page cover's drawn corner radius (smaller while docked).
    var pageCoverRadius: CGFloat = Tokens.shape.NOW_PLAYING_COVER.cg
    var pageTitleFrame: CGRect = .zero

    // MARK: Focus's pull-down (YOI-65 / Android #525)

    /// The title's ink on Focus's paper, for the title that flies home from there; nil outside Focus.
    var focusTitleInk: Color?
    /// The page shows Focus drawn by the ink stage (NowPlayingView keeps this current): a pull-down only previews the
    /// close — the whole Focus scene moves down intact by `pullOffset` on a rubber band capped at a fifth of the close —
    /// and nothing fades or changes hands under the finger. Let go past the line (or flick) and the close plays on from
    /// the preview's pose, the ink scene folding into the pill as one; let go short and the preview springs home.
    @ObservationIgnored var focusPull = false
    /// The preview's drop (points) while a Focus pull is held, springing home on a cancel.
    private(set) var pullOffset: CGFloat = 0
    /// The close started from Focus (a committed pull): the preview's drop rides the fold down to the pill, and the
    /// flying cover waits until the page has faded into it (the ink cover and the app's are never both on screen).
    private(set) var focusClosing: Bool {
        get { told(\.focusClosing, now.focusClosing) }
        set { tell(\.focusClosing, \.focusClosing, newValue) }
    }
    @ObservationIgnored private let pullSpring = NowPlayingSpring()
    @ObservationIgnored private var pulling = false
    /// True while a Focus pull-down gesture is actively tracking a finger (F8).
    var isPullingFocus: Bool { pulling }
    /// True while `pullSpring` is running `pullOffset` back to 0 (exposed for tests).
    var isPullSpringRunning: Bool { pullSpring.isRunning }

    /// Finger moved on Focus: `ty` the drag's vertical translation, `closeTravel` the close's (the window's height).
    func focusPullChanged(_ ty: CGFloat, closeTravel: CGFloat) {
        guard mounted else { return }
        setFocusEntryReady(false)
        if !pulling {
            pullSpring.stop()
            pulling = true
        }
        pullOffset = focusPullTravel(ty, closeTravel: closeTravel)
    }

    /// Finger lifted on Focus. Returns true when the page folds away (the caller then clears `npExpanded`). The commit
    /// rule is the resting page's (`dragEnded`).
    func focusPullEnded(_ ty: CGFloat, velocity vy: CGFloat, predicted: CGFloat) -> Bool {
        guard pulling else { return false }
        pulling = false
        let close = (ty > 140 && vy > -200) || predicted > 380
        if close {
            focusClosing = true
            // the fold carries on from the preview's pose, with the finger's speed (as `dragEnded`, from rest)
            show(false, velocity: -vy / dismissDistance / 0.4)
        } else {
            let from = pullOffset
            pullSpring.run(from: from, to: 0, velocity: vy, spring: springFor(true)) { [weak self] v in
                self?.pullOffset = v
            } completion: { [weak self] in
                self?.pullOffset = 0
            }
        }
        return close
    }

    /// Clears the pull (the page unmounted or opened again).
    private func resetFocusPull() {
        pullSpring.stop()
        pulling = false
        pullOffset = 0
        focusClosing = false
    }

    /// `-screen np-morph`: a slow spring for frame-by-frame review.
    @ObservationIgnored var slow = false
    private var target: CGFloat = 0
    @ObservationIgnored private let spring = NowPlayingSpring()
    @ObservationIgnored private var dragFrom: CGFloat = 1

    /// The drag distance that folds the page all the way: the page's top
    /// edge follows the finger 1:1 down to the pill's top.
    var dismissDistance: CGFloat { max(pillFrame.minY, 300) }

    /// Spring to the page (true) or into the pill (false), from wherever the
    /// morph is, carrying `velocity` (progress per second). Without one (⌄,
    /// a tap on the folding morph, system back) a running spring hands its
    /// own velocity on: a reversal mid-flight keeps position AND speed, it
    /// never restarts from rest.
    func show(_ open: Bool, velocity: CGFloat? = nil) {
        let to: CGFloat = open ? 1 : 0
        // Folding: land where the pill is now (the bar may have moved while the page was up).
        if !open { for part in [PillPart.pill, .cover, .title] { publishPill(part) } }
        warmTask?.cancel()
        warming = false
        if open && !mounted {
            progress = 0
            setMounted(true)
        }
        if open {
            // F4: reopening mid-`focusClosing` (or while `pullOffset` is still settling) springs
            // `pullOffset` smoothly back to 0 from its current visual drop instead of snapping in 1 frame.
            if focusClosing || pullOffset > 0.5 {
                let startOffset = focusClosing ? pullOffset * min(max(progress, 0), 1) : pullOffset
                let pullVel: CGFloat = pullSpring.isRunning ? pullSpring.currentVelocity : 0
                pulling = false
                focusClosing = false
                if startOffset > 0.5 {
                    pullOffset = startOffset
                    pullSpring.run(from: startOffset, to: 0, velocity: pullVel, spring: springFor(true)) { [weak self] v in
                        self?.pullOffset = v
                    } completion: { [weak self] in
                        self?.pullOffset = 0
                    }
                } else {
                    pullSpring.stop()
                    pullOffset = 0
                }
            } else {
                resetFocusPull()
            }
        }
        guard mounted else { return }
        // F2: non-pull-down closes from Focus (route links, TrackMenu Go to Album, `isIdle`, etc.)
        // fold the Focus scene as one and release Focus status-bar polarity immediately.
        if !open && focusPull {
            pullSpring.stop()
            pulling = false
            focusClosing = true
        }
        if !dragging, target == to, spring.isRunning || progress == to {
            if open {
                if fromPanel || progress >= Self.chromeOpenThreshold { chromeReady = true }
                if progress >= Self.focusReadyProgress && !closing { setFocusEntryReady(true) }
                glassReady = true
                if fromPanel || !spring.isRunning {
                    enableControlsGlass()
                }
            } else {
                setFocusEntryReady(false)
            }
            return
        }
        let v = velocity ?? (spring.isRunning ? spring.currentVelocity : 0)
        target = to
        dragging = false
        inFlight = true
        controlsGlassTask?.cancel()
        controlsGlassTask = nil
        glassReady = true
        if open {
            if fromPanel {
                chromeReady = true
                enableControlsGlass()
            } else if progress >= Self.chromeOpenThreshold {
                chromeReady = true
            }
            setFocusEntryReady(progress >= Self.focusReadyProgress && !closing)
        } else {
            setFocusEntryReady(false)
            if fromPanel {
                enableControlsGlass()
            } else {
                fadeOutControlsGlass()
            }
            chromeReady = fromPanel
        }
        spring.run(from: progress, to: to, velocity: v, spring: springFor(open)) { [weak self] v in
            self?.stepSpringProgress(v, open: open)
        } completion: { [weak self] in
            guard let self else { return }
            if to == 1 {
                inFlight = false
                chromeReady = true
                glassReady = true
                setFocusEntryReady(true)
                if fromPanel || controlsGlassReady {
                    enableControlsGlass()
                } else {
                    scheduleControlsGlassReady()
                }
            } else {
                inFlight = false
                chromeReady = false
                glassReady = false
                resetControlsGlassImmediately()
                setFocusEntryReady(false)
                setMounted(false)
                progress = 0
                fromPanel = false
                resetFocusPull()
            }
        }
    }

    /// Applies one open/close spring tick and updates discrete thresholds (`chromeReady`, `focusEntryReady`)
    /// only on boolean flips so observers never wake on intermediate 120 Hz frames.
    func stepSpringProgress(_ v: CGFloat, open: Bool) {
        progress = v
        if open {
            if !fromPanel && !chromeReady && v >= Self.chromeOpenThreshold {
                chromeReady = true
            }
            if !closing && !dragging && v >= Self.focusReadyProgress {
                setFocusEntryReady(true)
            }
        }
    }

    /// Immediately finishes the final open-spring tail (`progress >= focusReadyProgress`) so entering
    /// Focus right as Now Playing visually lands hands over cleanly with zero double cover or lingering
    /// flight state (F7). Leaves `controlsGlassReady` on its normal +36 ms stagger so both glass layers
    /// never activate synchronously on the exact frame Focus begins.
    func finishOpenForFocus() {
        guard mounted, target == 1, !closing, !dragging, inFlight,
              progress >= Self.focusReadyProgress else { return }
        spring.stop()
        progress = 1
        inFlight = false
        chromeReady = true
        glassReady = true
        setFocusEntryReady(true)
        if fromPanel || controlsGlassReady {
            enableControlsGlass()
        } else {
            scheduleControlsGlassReady()
        }
    }

    private func setFocusEntryReady(_ ready: Bool) {
        if focusEntryReady != ready { focusEntryReady = ready }
    }

    private func enableControlsGlass() {
        controlsGlassTask?.cancel()
        controlsGlassTask = nil
        controlsGlassUnmountTask?.cancel()
        controlsGlassUnmountTask = nil
        controlsGlassMounted = true
        controlsGlassReady = true
    }

    private func fadeOutControlsGlass() {
        controlsGlassTask?.cancel()
        controlsGlassTask = nil
        if !controlsGlassReady && !controlsGlassMounted { return }
        controlsGlassReady = false
        guard controlsGlassMounted else { return }
        controlsGlassUnmountTask?.cancel()
        controlsGlassUnmountTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .milliseconds(Self.controlsGlassCrossfadeMs + 20))
            guard let self, !Task.isCancelled, !controlsGlassReady else { return }
            controlsGlassMounted = false
        }
    }

    private func resetControlsGlassImmediately() {
        controlsGlassTask?.cancel()
        controlsGlassTask = nil
        controlsGlassUnmountTask?.cancel()
        controlsGlassUnmountTask = nil
        controlsGlassReady = false
        controlsGlassMounted = false
    }

    private func scheduleControlsGlassReady() {
        controlsGlassTask?.cancel()
        controlsGlassTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .milliseconds(Self.controlsGlassStaggerMs))
            guard let self, !Task.isCancelled, mounted, !inFlight, target == 1 else { return }
            controlsGlassUnmountTask?.cancel()
            controlsGlassUnmountTask = nil
            // Mount `.yGlassEffect` behind the stand-in cover first so `GlassEffectContainer`
            // finishes materializing its backdrop (~4 frames) before the stand-in fades out;
            // fading out on the same frame as mount exposed an unmaterialized hollow dip on PAUSE.
            controlsGlassMounted = true
            try? await Task.sleep(for: .milliseconds(Self.controlsGlassMountWarmupMs))
            guard !Task.isCancelled, mounted, !inFlight, target == 1, controlsGlassMounted else { return }
            controlsGlassReady = true
        }
    }

    /// A finger went down on the pill: build the page now, folded at the pill
    /// (the morph at 0 is the pill). No tap follows (a long-press, a scroll):
    /// it comes down again after a beat.
    func prewarm() {
        guard !mounted else { return }
        resetControlsGlassImmediately()
        progress = 0
        target = 0
        chromeReady = fromPanel
        glassReady = true
        if fromPanel { enableControlsGlass() }
        setFocusEntryReady(false)
        warming = true
        setMounted(true)
        warmTask?.cancel()
        warmTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .milliseconds(Self.warmHoldMs))
            guard let self, !Task.isCancelled, warming, !dragging, target == 0 else { return }
            warming = false
            chromeReady = false
            glassReady = false
            resetControlsGlassImmediately()
            setMounted(false)
        }
    }

    /// Cancels an unused touch-down prewarm immediately (e.g. when a long-press opens the song sheet)
    /// so `WorldRecede` never waits 1.2 s before handing off to `SheetRise`.
    func cancelPrewarm() {
        guard warming else { return }
        warmTask?.cancel()
        warmTask = nil
        warming = false
        if !dragging && target == 0 {
            chromeReady = false
            glassReady = false
            resetControlsGlassImmediately()
            setMounted(false)
        }
    }

    /// How long a prewarmed page waits for its tap.
    nonisolated static let warmHoldMs = 1200

    /// Launched open (`-screen np`): no morph.
    func snapOpen() {
        spring.stop()
        target = 1
        progress = 1
        inFlight = false
        chromeReady = true
        glassReady = true
        enableControlsGlass()
        setFocusEntryReady(true)
        setMounted(true)
    }

    /// Finger moved: `ty` is the drag's vertical translation (global points).
    func dragChanged(_ ty: CGFloat) {
        guard mounted else { return }
        let d = dismissDistance
        if !dragging {
            spring.stop()
            controlsGlassTask?.cancel()
            controlsGlassTask = nil
            setFocusEntryReady(false)
            // F8: clear any settling Focus pull if a normal drag begins so `pullOffset` cannot wedge.
            if pullSpring.isRunning || pullOffset != 0 || pulling || focusClosing {
                resetFocusPull()
            }
            dragging = true
            inFlight = true
            dragFrom = min(progress, 1)
            // Fade the flight stand-in back over nested button Liquid Glass on drag start
            // (same as `show(false)`), then drop `.glassEffect` to `.identity` once covered.
            if !fromPanel { fadeOutControlsGlass() }
        }
        // The page's top edge follows the finger 1:1 (it moves with
        // `rise`, not `progress`); past either end a rubber band.
        let raw = Self.rise(dragFrom) - ty / d
        if raw > 1 {
            progress = 1 + pow((raw - 1) * d, 0.7) / d
        } else if raw < 0 {
            progress = -pow(-raw * d, 0.7) / d
        } else {
            progress = 1 - (1 - raw).squareRoot()
        }
        if !fromPanel {
            if progress < 0.68 && chromeReady { chromeReady = false }
            else if progress >= Self.chromeOpenThreshold && !chromeReady { chromeReady = true }
        }
    }

    /// The shape's vertical progress: it leads the horizontal one (ease-out
    /// of `progress`), so the glass rises out of the pill as a tall card and
    /// the page inside it is cropped as little as possible.
    nonisolated static func rise(_ q: CGFloat) -> CGFloat {
        q > 1 ? q : 1 - (1 - q) * (1 - q)
    }

    /// Finger lifted. Returns true when the page folds away (the caller then
    /// clears `npExpanded`; the spring is already running).
    func dragEnded(_ ty: CGFloat, velocity vy: CGFloat, predicted: CGFloat) -> Bool {
        guard dragging else { return false }
        let close = (ty > 140 && vy > -200) || predicted > 380
        // Finger velocity moves `rise`; in `progress` units that is divided
        // by d rise / d progress = 2 (1 - progress).
        let q = min(max(progress, 0), 1)
        let velocity = -vy / dismissDistance / max(2 * (1 - q), 0.4)
        dragging = false
        show(!close, velocity: velocity)
        return close
    }

    private func setMounted(_ value: Bool) {
        if !value { setFocusEntryReady(false) }
        var t = Transaction()
        t.disablesAnimations = true
        withTransaction(t) { mounted = value }
    }

    /// Both open and close land critically damped against their clamped endpoints (`min(progress, 1)`
    /// on open, `0` on close) so the card never slams into the top of the screen, lingers `inFlight`,
    /// or dips back down after arriving.
    private func springFor(_ open: Bool) -> Spring {
        if slow { return Spring(response: 3, dampingRatio: 1) }
        if GlassLab.shared.sharedMotion {
            let s = Tokens.motion.expressiveDefaultSpatial
            let k = Double(s.stiffness)
            let ratio = max(open ? 0.96 : 1, Double(s.damping))
            return Spring(mass: 1, stiffness: k, damping: ratio * 2 * k.squareRoot())
        }
        return Spring(response: open ? 0.36 : 0.34, dampingRatio: open ? 0.96 : 1)
    }

    /// True once both the pill and page frames for `anchor` are measured, so the flying copy can
    /// seamlessly replace the page's own element without flashing blank on frame 1.
    func hasFlight(_ anchor: NowPlayingMorphAnchor) -> Bool {
        switch anchor {
        case .cover: pillCoverFrame.width > 1 && pageCoverFrame.width > 1
        case .title: pillTitleFrame.width > 1 && pageTitleFrame.width > 1
        }
    }
}

/// Runs a spring on one value, frame by frame, carrying the release velocity in.
@MainActor
final class NowPlayingSpring: NSObject {
    private var link: CADisplayLink?
    private var start: CFTimeInterval = 0
    private var elapsed: CFTimeInterval = 0
    private var lastFrame: CFTimeInterval = 0
    private var from: CGFloat = 0
    private var delta: CGFloat = 0
    private var velocity: CGFloat = 0
    private var duration: TimeInterval = 0
    private var spring = Spring()
    private var apply: (CGFloat) -> Void = { _ in }
    private var completion: () -> Void = {}

    var isRunning: Bool { link != nil }
    /// The value's velocity at the last frame drawn (per second).
    private(set) var currentVelocity: CGFloat = 0

    func run(from: CGFloat, to: CGFloat, velocity: CGFloat, spring: Spring,
             apply: @escaping (CGFloat) -> Void, completion: @escaping () -> Void) {
        stop()
        self.from = from
        delta = to - from
        self.velocity = velocity
        self.spring = spring
        self.apply = apply
        self.completion = completion
        currentVelocity = velocity
        guard abs(delta) > 0.001 || abs(velocity) > 0.01 else {
            apply(to)
            completion()
            return
        }
        duration = spring.settlingDuration(target: delta, initialVelocity: velocity, epsilon: 0.002)
        // The clock starts at the first frame, not now: mounting the page
        // can take a frame or two, and the spring must not have run on
        // without being seen (the open would start half way).
        start = 0
        let link = CADisplayLink(target: self, selector: #selector(tick(_:)))
        link.preferredFrameRateRange = CAFrameRateRange(minimum: 60, maximum: 120, preferred: 120)
        link.add(to: .main, forMode: .common)
        self.link = link
    }

    func stop() {
        link?.invalidate()
        link = nil
    }

    @objc private func tick(_ link: CADisplayLink) {
        // The spring's own clock: it advances by the frame's time, but never
        // by more than a 30 Hz frame. A late frame (the page's first render
        // on open, a busy main thread) slows the motion for that frame
        // instead of skipping part of it: the first open jumped from the
        // pill to the full page in one frame.
        if start == 0 {
            start = link.timestamp
            elapsed = 0
            lastFrame = link.targetTimestamp
        } else {
            elapsed += min(link.targetTimestamp - lastFrame, 1.0 / 30)
            lastFrame = link.targetTimestamp
        }
        let t = elapsed + (link.targetTimestamp - link.timestamp)
        if t >= duration {
            stop()
            currentVelocity = 0
            apply(from + delta)
            completion()
            return
        }
        currentVelocity = spring.velocity(target: delta, initialVelocity: velocity, time: t)
        apply(from + spring.value(target: delta, initialVelocity: velocity, time: t))
    }
}

// MARK: - The morph

/// The page coordinate space the cover / title anchors report in (outside
/// it sit only the morph's own scale and offset).
let nowPlayingPageSpace = "np.page"

struct NowPlayingMorph: View {
    @Environment(AppModel.self) private var model
    var npNamespace: Namespace.ID

    var body: some View {
        // Outer shell reads ONLY static screen/safe/keyboard geometry and builds `NowPlayingView`
        // once with fixed environment values. It NEVER reads `np.progress`, `np.inFlight`, or
        // `np.dragging`, so 120 Hz spring ticks never invalidate `GeometryReader`s, `ChildEnvironment`,
        // `ResolvedTextFilter`, or `MakeConfirmationDialog` inside `NowPlayingView` (YOI-187).
        GeometryReader { keys in
        GeometryReader { safe in
        let insets = safe.safeAreaInsets
        let rawRise = max(0, safe.size.height - keys.size.height)
        // Only read `np.mounted` when a keyboard is actually up so open/close never rebuilds here.
        let keyboardRise = rawRise > 0.5 && model.np.mounted ? rawRise : 0
        GeometryReader { geo in
            let origin = geo.frame(in: .global).origin
            let screen = CGRect(origin: .zero, size: geo.size)
            let layout = NowPlayingPageLayout(
                size: CGSize(width: max(0, screen.width - insets.leading - insets.trailing),
                             height: max(0, screen.height - insets.top - insets.bottom)),
                top: insets.top,
                bottom: insets.bottom
            )
            NowPlayingMorphStage(origin: origin, screen: screen) {
                NowPlayingView(npNamespace: npNamespace)
                    .equatable()
                    .environment(\.npMorph, model.np)
                    .environment(\.npKeyboardRise, keyboardRise)
                    .environment(\.npPageLayout, layout)
                    .environment(\.npCoordinateSpaceName, nowPlayingPageSpace)
                    .safeAreaPadding(insets)
                    .frame(width: screen.width, height: screen.height)
                    .coordinateSpace(.named(nowPlayingPageSpace))
            }
        }
        .ignoresSafeArea()
        }
        .ignoresSafeArea(.keyboard)
        }
    }
}

/// Inner 120 Hz morph driver: the ONLY view that observes `np.progress` during open/close/drag.
/// Receives `page` as a pre-constructed opaque `Page` so SwiftUI never re-evaluates `NowPlayingView`
/// or its environment on spring ticks.
private struct NowPlayingMorphStage<Page: View>: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @State private var sidewaysDrag = false
    var origin: CGPoint
    var screen: CGRect
    @ViewBuilder var pageContent: () -> Page

    private var lab: GlassLab { GlassLab.shared }
    private var scheme: CoverScheme { CoverScheme(album: model.playback.album, dark: colorScheme == .dark) }
    private var brand: CoverScheme { .brand(dark: colorScheme == .dark) }

    var body: some View {
        let np = model.np
        let fromPanel = np.fromPanel && np.panelFrame.width > 1
        let pill = fromPanel ? np.panelFrame.offsetBy(dx: -origin.x, dy: -origin.y)
            : pillRect(np.pillFrame.offsetBy(dx: -origin.x, dy: -origin.y), in: screen)
        let p = np.dragging ? np.progress : min(np.progress, 1)
        let q = clamp01(p)
        let lift = max(0, p - 1) * np.dismissDistance
        let h = NowPlayingPresentation.rise(q)
        let rect = CGRect(x: lerp(pill.minX, screen.minX, q), y: lerp(pill.minY, screen.minY, h) - lift,
                          width: lerp(pill.width, screen.width, q), height: lerp(pill.height, screen.height, h))
        let radius = max(0, lerp(fromPanel ? np.panelRadius : pill.height / 2, fullRadius, clamp01(q)))
        let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
        let scale = max(0.01, rect.width / max(screen.width, 1))
        let liveGlass = np.mounted

        let miniStyle = lab.style("miniPlayer")
        // Scale down to match `ShellBar`'s translucent `.labGlass("miniPlayer")` shadow rather than
        // casting a full-opacity solid shadow from the clipped morph ZStack.
        let miniShadow = (fromPanel || lab.solidSurfaces) ? 0.0
            : miniStyle.shadowOpacity * 0.10 * Double(1 - smooth(0, 0.25, q))
        ZStack(alignment: .topLeading) {
            ZStack(alignment: .topLeading) {
                surface(shape: shape, rect: rect, screen: screen, q: q,
                        fromPanel: fromPanel, liveGlass: liveGlass)

                if !fromPanel {
                    let pillLive = np.mounted && q < 0.25
                    PillContent(showCover: false, showTitle: false, showWash: true,
                                inMorph: true, washLive: pillLive)
                        .environment(\.marqueePaused, !pillLive)
                        .frame(width: pill.width, height: pill.height)
                        .offset(x: 0, y: rect.height - pill.height)
                        .opacity(q < 0.22 ? 1 - smooth(0, 0.22, q) : 0)
                        .allowsHitTesting(false)
                        .accessibilityHidden(true)
                }

                pageContent()
                    .scaleEffect(scale, anchor: .topLeading)
                    // Only apply group opacity during the initial pill handoff (rise < 0.2, ~2 frames);
                    // at 1.0 CoreAnimation skips the offscreen group-opacity pass entirely.
                    .opacity(max(0.002, smooth(0.04, 0.2, h)))

                if !fromPanel {
                    // Closing from Focus (or reopening mid-close while Focus is active) the ink scene
                    // rides as one: its own cover stays on the page, and the app's flying one only takes
                    // over as the page fades into the pill (never both covers at once).
                    flights(np: np, origin: origin, q: q, rect: rect, scale: scale,
                            coverOpacity: (np.focusClosing || np.focusPull) ? 1 - smooth(0.04, 0.2, h) : 1)
                        // Warming too: the bar's pill is hidden from the touch on, and its cover and title with it.
                        .opacity(np.inFlight || np.warming ? 1 : 0)
                        .allowsHitTesting(false)
                        .accessibilityHidden(true)
                }
            }
            .frame(width: rect.width, height: rect.height, alignment: .topLeading)
            .clipShape(shape)
            .shadow(color: miniShadow > 0.001 ? lab.shadowColor(scheme.background).opacity(miniShadow) : .clear,
                    radius: miniShadow > 0.001 ? miniStyle.shadowRadius : 0,
                    y: miniShadow > 0.001 ? miniStyle.shadowY : 0)
            .offset(x: rect.minX, y: rect.minY + np.pullOffset * (np.focusClosing ? q : 1))

            if np.closing {
                Color.clear
                    .contentShape(MorphHitShape(rect: rect, radius: radius))
                    .onTapGesture { model.setNowPlaying(expanded: true) }
                    .accessibilityHidden(true)
            }
        }
        .frame(width: screen.width, height: screen.height, alignment: .topLeading)
        .contentShape(MorphHitShape(rect: rect, radius: radius))
        .gesture(dismissDrag(np, closeTravel: screen.height))
    }

    // MARK: Layers

    /// Continuous Liquid Glass over the morphing ambient: at `q = 0` it matches `ShellBar`'s
    /// `PillAmbientWash` + `miniPlayer` glass tint (zero collapse dark→bright or hue jump); as
    /// `q` rises it crossfades into `NowPlayingAmbient` under the same `npBackground` glass (zero
    /// flat↔glass color shift on open settle or drag-in-hand). Disabled only while hidden-resident.
    private func surface(shape: RoundedRectangle, rect: CGRect, screen: CGRect, q: CGFloat,
                         fromPanel: Bool, liveGlass: Bool) -> some View {
        let dark = colorScheme == .dark
        let ambientMix = fromPanel ? 1.0 : Double(smooth(0.04, 0.55, q))
        let pillAmbient = fromPanel ? 0.0 : lab.extra("pillAmbient")
        return ZStack {
            if pillAmbient > 0.001, ambientMix < 0.999 {
                PillAmbientWash(scheme: scheme, dark: dark, opacity: pillAmbient * (1 - ambientMix), clipped: false)
                    .frame(width: rect.width, height: rect.height)
            }
            if ambientMix > 0.001 {
                NowPlayingAmbient(scheme: scheme)
                    .equatable()
                    .frame(width: screen.width, height: screen.height)
                    .scaleEffect(x: max(0.001, rect.width / max(screen.width, 1)),
                                 y: max(0.001, rect.height / max(screen.height, 1)))
                    .frame(width: rect.width, height: rect.height)
                    .opacity(ambientMix)
            }
            Color.clear
                .morphGlass(q: q, scheme: scheme, brand: brand, dark: dark, in: shape, liveGlass: liveGlass)
        }
        .frame(width: rect.width, height: rect.height)
        .allowsHitTesting(false)
    }

    /// Cover and title: from the pill's frames into the page (expressed in card-local coordinates,
    /// since the enclosing card container handles `rect.origin` and corner clipping).
    @ViewBuilder
    private func flights(np: NowPlayingPresentation, origin: CGPoint, q: CGFloat, rect: CGRect,
                         scale s: CGFloat, coverOpacity: CGFloat = 1) -> some View {
        let p = model.playback
        let w = smooth(0, Self.attach, q)
        let inCard = { (r: CGRect) in
            CGRect(x: r.minX * s, y: r.minY * s, width: r.width * s, height: r.height * s)
        }
        let fromCover = np.pillCoverFrame.offsetBy(dx: -origin.x - rect.minX, dy: -origin.y - rect.minY)
        if np.pillCoverFrame.width > 1, np.pageCoverFrame.width > 1 {
            let r = lerp(fromCover, inCard(np.pageCoverFrame), w)
            let shadowAlpha = GlassLab.solidSurfaces ? 0 : lab.extra("coverContactShadow") * Double(w)
            CoverArt(palette: p.album.palette, cornerRadius: 0, seed: p.album.seed)
                .frame(width: max(0, r.width), height: max(0, r.height))
                .clipShape(.rect(cornerRadius: max(0, lerp(6, np.pageCoverRadius * s, w)),
                                 style: .continuous))
                .shadow(color: .black.opacity(shadowAlpha), radius: 10 * s, y: 6 * s)
                .offset(x: r.minX, y: r.minY)
                .opacity(coverOpacity)
        }
        let fromTitle = np.pillTitleFrame.offsetBy(dx: -origin.x - rect.minX, dy: -origin.y - rect.minY)
        let toTitle = np.pageTitleFrame
        if np.pillTitleFrame.width > 1, toTitle.width > 1 {
            // The hero title is 36 pt, the pill's 15 pt: one size path for
            // both, crossfading the pill's semibold into the hero's regular.
            // It holds the pill's place until the page under it is showing,
            // then joins the page's title slot; kept inside the glass while
            // that slot is still below the shape's bottom edge.
            let fold: CGFloat = 15 / 36
            let wt = smooth(0.15, 0.55, q)
            let scale = lerp(fold, s, wt)
            let target = inCard(toTitle)
            let x = lerp(fromTitle.minX, target.minX, wt)
            let y = lerp(fromTitle.midY, min(target.midY, rect.height - toTitle.height * s), wt)
            Text(p.track.title)
                .font(.gsf(15, .semibold))
                .foregroundStyle(Yoin.ink)
                .labContrast("miniPlayer")
                .lineLimit(1)
                .frame(width: fromTitle.width, height: fromTitle.height, alignment: .leading)
                .scaleEffect(scale / fold, anchor: .leading)
                .offset(x: x, y: y - fromTitle.height / 2)
                .opacity(1 - smooth(0, Self.attach, q))
            Text(p.track.title)
                .font(.gsf(YoinFont.rowSize(36, limit: 1.15), display: true))
                .foregroundStyle(np.focusTitleInk ?? scheme.onSurface)
                .scaleEffect(x: 1.03, y: 1, anchor: .leading)
                .lineLimit(1)
                .frame(width: toTitle.width, height: toTitle.height, alignment: .leading)
                .scaleEffect(scale, anchor: .leading)
                .offset(x: x, y: y - toTitle.height / 2)
                .opacity(smooth(0.05, Self.attach, q))
        }
    }

    /// Progress by which the cover and title have joined the page.
    private static var attach: CGFloat { 0.4 }

    // MARK: Drag

    private func dismissDrag(_ np: NowPlayingPresentation, closeTravel: CGFloat) -> some Gesture {
        DragGesture(minimumDistance: 12, coordinateSpace: .global)
            .onChanged { v in
                // A drag that starts sideways is the detail pager's (Lyrics /
                // About / Note), not a fold: it doesn't move the page at all.
                if !np.dragging && !np.isPullingFocus && !sidewaysDrag && abs(v.translation.width) > abs(v.translation.height) {
                    sidewaysDrag = true
                }
                guard !sidewaysDrag else { return }
                // Focus (YOI-65): only a preview of the close follows the finger.
                // Once a Focus pull starts (`isPullingFocus`), finish it as a Focus pull even if
                // `focusPull` flips mid-drag (F8).
                if (np.isPullingFocus || np.focusPull) && !np.dragging {
                    np.focusPullChanged(v.translation.height, closeTravel: closeTravel)
                    return
                }
                np.dragChanged(v.translation.height)
            }
            .onEnded { v in
                guard !sidewaysDrag else {
                    sidewaysDrag = false
                    return
                }
                let close = np.isPullingFocus
                    ? np.focusPullEnded(v.translation.height, velocity: v.velocity.height,
                                        predicted: v.predictedEndTranslation.height)
                    : np.dragEnded(v.translation.height, velocity: v.velocity.height,
                                   predicted: v.predictedEndTranslation.height)
                if close { model.setNowPlaying(expanded: false) }
            }
    }

    // MARK: Geometry

    /// Full page corners (Glass Lab; under the display's own radius).
    private var fullRadius: CGFloat { lab.style("npBackground").cornerRadius ?? 44 }

    /// The pill's rect; before it has reported one (or with the bar idle),
    /// a pill-sized capsule at the bottom center.
    private func pillRect(_ r: CGRect, in screen: CGRect) -> CGRect {
        if r.width > 1 { return r }
        return CGRect(x: screen.midX - 110, y: screen.maxY - 96, width: 220, height: 60)
    }
}

/// The close's share a Focus pull previews while the finger is down: the close-level back preview's 20 % (Android
/// NowPlayingBackPreviewFraction), at most 1200 pt.
let focusPullPreviewShare: CGFloat = 0.2
let focusPullPreviewMax: CGFloat = 1200

/// How far (points) the Focus scene moves for a pull of `pull` with the close travelling `closeTravel` (Android
/// focusPullTravel): 1:1 at first, easing toward the preview's full travel and never past it.
func focusPullTravel(_ pull: CGFloat, closeTravel: CGFloat) -> CGFloat {
    guard pull > 0, closeTravel > 0 else { return 0 }
    let cap = min(focusPullPreviewMax, closeTravel * focusPullPreviewShare)
    return cap * (1 - exp(-pull / cap))
}

/// Hit area: the morph's current shape, so taps outside it reach the shell.
private struct MorphHitShape: Shape {
    var rect: CGRect
    var radius: CGFloat
    func path(in _: CGRect) -> Path {
        RoundedRectangle(cornerRadius: radius, style: .continuous).path(in: rect)
    }
}

private func lerp(_ a: CGFloat, _ b: CGFloat, _ t: CGFloat) -> CGFloat { a + (b - a) * t }

private func lerp(_ a: CGRect, _ b: CGRect, _ t: CGFloat) -> CGRect {
    CGRect(x: lerp(a.minX, b.minX, t), y: lerp(a.minY, b.minY, t),
           width: lerp(a.width, b.width, t), height: lerp(a.height, b.height, t))
}

private func clamp01(_ x: CGFloat) -> CGFloat { min(max(x, 0), 1) }

/// Smoothstep of `x` between `a` and `b`.
private func smooth(_ a: CGFloat, _ b: CGFloat, _ x: CGFloat) -> CGFloat {
    let t = clamp01((x - a) / (b - a))
    return t * t * (3 - 2 * t)
}

extension View {
    /// The morph's glass: the mini player's Glass Lab style at 0, the page
    /// background's at 1, one consistent Liquid Glass surface throughout (no
    /// flat↔glass color shift on open settle, drag-in-hand, or pill unmount).
    @ViewBuilder
    fileprivate func morphGlass(q: CGFloat, scheme: CoverScheme, brand: CoverScheme, dark: Bool,
                                in shape: RoundedRectangle, liveGlass: Bool) -> some View {
        let lab = GlassLab.shared
        let a = lab.style("miniPlayer"), b = lab.style("npBackground")
        let ca = a.role.color(in: scheme, brand: brand, auto: scheme.primaryContainer)
        let cb = b.role.color(in: scheme, brand: brand, auto: scheme.background)
        let oa = a.tintOn ? lab.tintOpacity("miniPlayer", dark: dark) : 0
        let ob = b.tintOn ? lab.tintOpacity("npBackground", dark: dark) : 0
        let t = Double(clamp01(q))
        let tint = ca.mix(with: cb, by: t).opacity(oa + (ob - oa) * t)
        if lab.solidSurfaces {
            // Solid: the folded pill is opaque; unfolded, the room's tint
            // lets the (already blurred) cover ambient through, unfrosted.
            background(shape.fill(ca.mix(with: cb, by: t).opacity(1 + (ob - 1) * t)))
        } else {
            switch b.variant {
            case .regular, .clear:
                // Single structural `.yGlassEffect` enabled whenever mounted (`.identity` while
                // hidden-resident) so no branch swap or materialize transition can shift color.
                yGlassEffect((b.variant == .clear ? Glass.clear : Glass.regular).tint(tint),
                             in: shape, enabled: liveGlass)
            case .none, .material:
                background {
                    ZStack {
                        if b.variant == .material && liveGlass { shape.fill(.regularMaterial) }
                        shape.fill(tint)
                    }
                }
            }
        }
    }
}

// MARK: - Page anchors

private struct NowPlayingMorphKey: EnvironmentKey {
    static let defaultValue: NowPlayingPresentation? = nil
}

private struct NowPlayingKeyboardRiseKey: EnvironmentKey {
    static let defaultValue: CGFloat? = nil
}

extension EnvironmentValues {
    /// Set on the page inside the phone morph (nil on iPad and in the panel).
    var npMorph: NowPlayingPresentation? {
        get { self[NowPlayingMorphKey.self] }
        set { self[NowPlayingMorphKey.self] = newValue }
    }

    /// How far the keyboard reaches above the page's bottom inset, moving on the keyboard's own animation (the phone
    /// morph reads it from the safe area; nil elsewhere, where the page follows the keyboard's notifications).
    var npKeyboardRise: CGFloat? {
        get { self[NowPlayingKeyboardRiseKey.self] }
        set { self[NowPlayingKeyboardRiseKey.self] = newValue }
    }
    var npPageLayout: NowPlayingPageLayout? {
        get { self[NowPlayingPageLayoutKey.self] }
        set { self[NowPlayingPageLayoutKey.self] = newValue }
    }
    var npCoordinateSpaceName: String? {
        get { self[NowPlayingCoordinateSpaceNameKey.self] }
        set { self[NowPlayingCoordinateSpaceNameKey.self] = newValue }
    }
    var npCoordinateSpace: CoordinateSpace {
        npCoordinateSpaceName.map { .named($0) } ?? .global
    }
}

/// Stable page dimensions passed from `NowPlayingMorph` so `NowPlayingView.page` does not
/// re-evaluate a `GeometryReader` at 120 Hz under `.scaleEffect(s)` / `.offset(...)`.
struct NowPlayingPageLayout: Equatable, Sendable {
    var size: CGSize
    var top: CGFloat
    var bottom: CGFloat
}

private struct NowPlayingPageLayoutKey: EnvironmentKey {
    static let defaultValue: NowPlayingPageLayout? = nil
}

private struct NowPlayingCoordinateSpaceNameKey: EnvironmentKey {
    static let defaultValue: String? = nil
}

enum NowPlayingMorphAnchor { case cover, title }

extension View {
    /// The page's cover / title: reports where it is drawn to the morph (the
    /// flying copy lands on it, or leaves from it) and hides while the copy flies.
    func npMorphAnchor(_ anchor: NowPlayingMorphAnchor) -> some View {
        modifier(NowPlayingMorphAnchorModifier(anchor: anchor))
    }
}

private struct NowPlayingMorphAnchorModifier: ViewModifier {
    @Environment(\.npMorph) private var np
    var anchor: NowPlayingMorphAnchor

    func body(content: Content) -> some View {
        if let np {
            content
                .opacity(np.inFlight && np.hasFlight(anchor) ? 0 : 1)
                .onGeometryChange(for: [CGFloat].self) { g in
                    let r = g.frame(in: .named(nowPlayingPageSpace))
                    return [r.minX, r.minY, r.width, r.height, g.size.width]
                } action: { v in
                    let r = CGRect(x: v[0], y: v[1], width: v[2], height: v[3])
                    switch anchor {
                    case .cover:
                        np.pageCoverFrame = r
                        np.pageCoverRadius = Tokens.shape.NOW_PLAYING_COVER.cg * r.width / max(v[4], 1)
                    case .title:
                        np.pageTitleFrame = r
                    }
                }
        } else {
            content
        }
    }
}

// MARK: - Background

/// Which colours frame Now Playing's background (shared rule with Android):
/// the top edge is the album of the queue item before the playing one, the
/// bottom edge the album of the item after it, in PLAY order (shuffled when
/// shuffle is on). Repeat-all wraps around the ends; otherwise an end with no
/// neighbour falls back to the playing cover's own scheme (top
/// secondaryContainer, bottom tertiaryContainer). A neighbour on the same
/// album is still a neighbour (its primaryContainer).
enum NowPlayingNeighbours {
    enum Edge: Equatable {
        /// The queue item at this index (play order): its album's primaryContainer.
        case item(Int)
        /// No neighbour: the playing scheme's secondaryContainer (top) / tertiaryContainer (bottom).
        case own
    }

    static func edges(count: Int, current: Int?, repeatAll: Bool) -> (top: Edge, bottom: Edge) {
        guard let i = current, count > 0, (0..<count).contains(i) else { return (.own, .own) }
        let before = i - 1, after = i + 1
        let top: Edge = before >= 0 ? .item(before) : (repeatAll ? .item(count - 1) : .own)
        let bottom: Edge = after < count ? .item(after) : (repeatAll ? .item(0) : .own)
        return (top, bottom)
    }
}

/// Now Playing's ambient colors under its glass: this album's primary in the
/// middle, the previous album's at the top edge, the next album's at the
/// bottom (NowPlayingNeighbours). Mock / no queue: the stand-in albums.
struct NowPlayingAmbient: View, Equatable {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    var scheme: CoverScheme
    private var lab: GlassLab { GlassLab.shared }
    @State private var keyHint = false

    nonisolated static func == (a: NowPlayingAmbient, b: NowPlayingAmbient) -> Bool {
        a.scheme.primary == b.scheme.primary
            && a.scheme.secondary == b.scheme.secondary
            && a.scheme.tertiary == b.scheme.tertiary
            && a.scheme.background == b.scheme.background
            && a.scheme.primaryContainer == b.scheme.primaryContainer
            && a.scheme.secondaryContainer == b.scheme.secondaryContainer
            && a.scheme.tertiaryContainer == b.scheme.tertiaryContainer
    }

    /// The playing song's About, as SongAboutLoader files it.
    private var aboutKey: SongAboutStore.Entry.SongKey? {
        model.player.currentTrack.map { SongAboutStore.key(title: $0.title, artist: $0.artist, album: $0.album) }
    }

    private var geminiThinking: Bool {
        let loader = SongAboutLoader.shared
        if case .loading = loader.askState { return true }
        return aboutKey.map { loader.phase($0) == .loading } ?? false
    }

    private var geminiKeyMissing: Bool { aboutKey.map { SongAboutLoader.shared.phase($0) == .noKey } ?? false }

    /// The two edge colours.
    private func neighbourColors(dark: Bool) -> (top: Color, bottom: Color) {
        let engine = model.player
        guard engine.currentTrack != nil, !engine.queue.isEmpty else {
            let albums = model.library.albums()
            return (CoverScheme(album: albums[11], dark: dark).primaryContainer,
                    CoverScheme(album: albums[1], dark: dark).primaryContainer)
        }
        let edges = NowPlayingNeighbours.edges(count: engine.queue.count, current: engine.currentIndex,
                                               repeatAll: engine.repeatMode == .all)
        func color(_ edge: NowPlayingNeighbours.Edge, own: Color) -> Color {
            guard case .item(let i) = edge else { return own }
            let t = engine.queue[i].track
            let album = model.store.albumForPlaying(t) ?? AppModel.album(for: t, library: model.library)
            return CoverScheme(album: album, dark: dark).primaryContainer
        }
        return (color(edges.top, own: scheme.secondaryContainer),
                color(edges.bottom, own: scheme.tertiaryContainer))
    }

    var body: some View {
        let dark = colorScheme == .dark
        let edge = neighbourColors(dark: dark)
        // World: dark mode has its own strengths (0 = as in light).
        let strength = dark && lab.extra("darkAmbientStrength") > 0
            ? lab.extra("darkAmbientStrength") : lab.extra("ambientStrength")
        let neighbours = dark && lab.extra("darkNeighbourStrength") > 0
            ? lab.extra("darkNeighbourStrength") : lab.extra("neighbourStrength")
        let auraBlur = max(CGFloat(lab.extra("ambientBlur")), 0)
        let auraEnd: CGFloat = 180 + auraBlur * 2.4
        let topEnd: CGFloat = 150 + 50 * 2.4
        let bottomEnd: CGFloat = 160 + 50 * 2.4
        let onTop = lab.extra("auraOnTop") > 0.5
        scheme.background
            .overlay {
                if !onTop, strength > 0.001 {
                    auraCircle(strength: strength, blur: auraBlur, endRadius: auraEnd)
                }
            }
            .overlay(alignment: .top) {
                if neighbours > 0.001 {
                    Rectangle()
                        .fill(EllipticalGradient(
                            stops: Self.diskGlowStops(color: edge.top, opacity: neighbours, diskRadius: 150, blur: 50),
                            center: .center, startRadiusFraction: 0, endRadiusFraction: 0.5
                        ))
                        .frame(height: topEnd * 2)
                        .padding(.horizontal, -120)
                        .offset(y: 60 - topEnd)
                }
            }
            .overlay(alignment: .bottom) {
                if neighbours > 0.001 {
                    Rectangle()
                        .fill(EllipticalGradient(
                            stops: Self.diskGlowStops(color: edge.bottom, opacity: neighbours, diskRadius: 160, blur: 50),
                            center: .center, startRadiusFraction: 0, endRadiusFraction: 0.5
                        ))
                        .frame(height: bottomEnd * 2)
                        .padding(.horizontal, -120)
                        .offset(y: bottomEnd - 50)
                }
            }
            // World: the room's own cover leads; neighbours only frame it.
            .overlay {
                if onTop, strength > 0.001 {
                    auraCircle(strength: strength, blur: auraBlur, endRadius: auraEnd)
                }
            }
            .overlay {
                // Gemini thinking (an Ask question, or About's own first fetch),
                // and the soft pink nudge when About needs a key that isn't set.
                GeminiWash(active: geminiThinking, primary: scheme.primary, secondary: scheme.secondary,
                           tertiary: scheme.tertiary)
                GeminiWash(active: keyHint, primary: scheme.primary, secondary: scheme.secondary,
                           tertiary: scheme.tertiary, fixedHue: 345, strength: 0.55)
            }
            .clipped()
            .task(id: geminiKeyMissing) {
                guard geminiKeyMissing, GeminiKeyHint.claim() else { return }
                keyHint = true
                try? await Task.sleep(for: .seconds(GeminiKeyHint.holdSeconds))
                keyHint = false
            }
            // A new song, a reordered / shuffled queue or another repeat mode
            // re-colours the edges on the effects spring, never a snap: keyed on
            // the neighbours themselves, not the queue's length (a shuffle keeps
            // the current item and the count but changes who stands beside it).
            .animation(Yoin.effects, value: model.player.currentItem?.id)
            .animation(Yoin.effects, value: neighbourKey)
    }

    private func auraCircle(strength: Double, blur: CGFloat, endRadius: CGFloat) -> some View {
        Circle()
            .fill(RadialGradient(
                stops: Self.diskGlowStops(color: scheme.primary, opacity: strength, diskRadius: 180, blur: blur),
                center: .center, startRadius: 0, endRadius: endRadius
            ))
            .frame(width: endRadius * 2, height: endRadius * 2)
    }

    /// Multi-stop radial falloff approximating a 2D Gaussian-blurred disk of `diskRadius`
    /// with blur `blur`, avoiding offscreen Gaussian blur render target allocations.
    nonisolated static func diskGlowStops(color: Color, opacity: Double, diskRadius: CGFloat, blur: CGFloat) -> [Gradient.Stop] {
        guard opacity > 0.001, diskRadius > 0 else {
            return [.init(color: color.opacity(0), location: 0), .init(color: color.opacity(0), location: 1)]
        }
        guard blur >= 1 else {
            return [
                .init(color: color.opacity(opacity), location: 0),
                .init(color: color.opacity(opacity), location: 0.99),
                .init(color: color.opacity(0), location: 1),
            ]
        }
        let endR = diskRadius + blur * 2.4
        let sigma = Double(blur)
        let r0 = Double(diskRadius)
        let root2Sigma = sigma * 1.4142135623730951
        let center2D = 1.0 - exp(-(r0 * r0) / (2.0 * sigma * sigma))
        let norm0 = max(erf(r0 / root2Sigma), 0.001)
        let locations: [Double] = [0.0, 0.2, 0.4, 0.55, 0.7, 0.85]
        var stops = locations.map { loc -> Gradient.Stop in
            let r = loc * Double(endR)
            let g1d = 0.5 * (erf((r0 - r) / root2Sigma) + erf((r0 + r) / root2Sigma))
            let a = min(max(opacity * (g1d / norm0) * center2D, 0), 1)
            return .init(color: color.opacity(a), location: loc)
        }
        stops.append(.init(color: color.opacity(0), location: 1))
        return stops
    }

    /// Who stands at each edge: the neighbouring queue items' identities and
    /// the repeat mode that decides whether the ends wrap.
    private var neighbourKey: String {
        let engine = model.player
        let edges = NowPlayingNeighbours.edges(count: engine.queue.count, current: engine.currentIndex,
                                               repeatAll: engine.repeatMode == .all)
        func id(_ edge: NowPlayingNeighbours.Edge) -> String {
            guard case .item(let i) = edge, engine.queue.indices.contains(i) else { return "own" }
            return engine.queue[i].id.uuidString
        }
        return id(edges.top) + "|" + id(edges.bottom)
    }
}
