import QuartzCore
import SwiftUI
import UIKit

/*
 * Cold-start launch transition into Home (YOI-74, iOS parity of Android LaunchSplash & SplashMarkFlight).
 *
 * iOS's system launch screen (`LaunchScreen.storyboard`) is static: it paints `SplashBackground`
 * (light #F8F2FB / dark #110F17, matching Home's first-frame lightness) with the centred flat
 * `SplashMark` (190 pt box optically centred on (492, 496) inside a 200 × 200 pt image).
 *
 * On Frame 1, `LaunchSplashOverlay` renders that exact same surface and mark pixel-for-pixel via a
 * CADisplayLink-driven UIView, holds briefly until Home's feed has laid out beneath (capped at 2.5 s),
 * then flies the mark on Android's Material 3 emphasized curve (560 ms) directly onto Home's 56 pt
 * header mark while cross-fading the splash surface over the first 40% (~224 ms) and morphing the
 * three arms from brand colours into Home's theme colours. Upon landing, `HomeIntro` reveals its
 * identical open mark underneath (the overlay lingers 3 frames so no blink can appear) and carries on
 * into the spin-away → "Home" title → greeting sequence.
 *
 * Reduced motion, an occluded Home (Landing / Friends prompt / Search / Now Playing / non-Home start),
 * or an off-screen mark skips the flight, fades the splash cleanly over 220 ms, and lets Home rest or
 * bloom on its own.
 */
@MainActor
@Observable
final class LaunchSplash {
    static let shared = LaunchSplash()

    enum Phase: Equatable, Sendable {
        /// No launch splash active (tests, non-Home debug screen, or already completed).
        case idle
        /// Splash overlay is up (holding or flying out): Home's header mark stays unseen until hand-off.
        case waiting
        /// The flown mark landed on Home's header mark: Home reveals its open mark and continues its exit.
        case landed
        /// Flight skipped (reduced motion, covered Home, non-Home start): Home plays its own intro or rests.
        case skipped
    }

    struct MarkTarget: Equatable {
        /// Resting 56 × 56 pt box of Home's header mark in window (`.global`) coordinates.
        var box: CGRect
        /// Target sRGB RGBA for arms 0 (tertiary), 1 (primary), 2 (secondary).
        var armRGBA: [RGBA]
        /// Target sRGB RGBA for the arm centre lines.
        var lineRGBA: RGBA
    }

    struct RGBA: Equatable, Sendable {
        var r: CGFloat
        var g: CGFloat
        var b: CGFloat
        var a: CGFloat

        init(r: CGFloat, g: CGFloat, b: CGFloat, a: CGFloat = 1) {
            self.r = r
            self.g = g
            self.b = b
            self.a = a
        }

        init(hex: UInt32, alpha: CGFloat = 1) {
            self.r = CGFloat((hex >> 16) & 0xFF) / 255
            self.g = CGFloat((hex >> 8) & 0xFF) / 255
            self.b = CGFloat(hex & 0xFF) / 255
            self.a = alpha
        }

        init(color: Color, traits: UITraitCollection) {
            let resolved = UIColor(color).resolvedColor(with: traits)
            var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 1
            resolved.getRed(&r, green: &g, blue: &b, alpha: &a)
            self.r = r
            self.g = g
            self.b = b
            self.a = a
        }

        static func lerp(_ lhs: RGBA, _ rhs: RGBA, t: CGFloat) -> RGBA {
            let k = min(max(t, 0), 1)
            return RGBA(
                r: lhs.r + (rhs.r - lhs.r) * k,
                g: lhs.g + (rhs.g - lhs.g) * k,
                b: lhs.b + (rhs.b - lhs.b) * k,
                a: lhs.a + (rhs.a - lhs.a) * k
            )
        }
    }

    // MARK: Constants (aligned with Android LaunchSplash & SplashMarkFlight)

    /// 1024-unit mark box rendered at 190 pt (matching Android's 288dp × 0.66 = 190.08dp).
    static let markSide: CGFloat = 190
    /// Optical centre of the three arms in the 1024 × 1024 viewBox (matching splash_yoin_mark.xml).
    static let markPivot = CGPoint(x: 492, y: 496)
    /// Brand arm colours: pink (arm 0), violet (arm 1), navy (arm 2).
    static let brandRGBA: [RGBA] = [
        RGBA(hex: 0xFF59CD),
        RGBA(hex: 0x9113FF),
        RGBA(hex: 0x192396),
    ]
    static let whiteRGBA = RGBA(r: 1, g: 1, b: 1, a: 1)

    /// Longest the splash waits for Home's feed, counted from launch.
    static let holdLimit: TimeInterval = 2.5
    /// Brief minimum settle so the centred mark registers before flying on instant/cached starts.
    static let minHold: TimeInterval = 0.12
    /// Mark flight duration (Android FlightMs = 560 ms).
    static let flightDuration: TimeInterval = 0.56
    /// Fallback fade duration when skipping flight (Android FadeMs = 220 ms).
    static let fadeDuration: TimeInterval = 0.22
    /// Open-mark hold in Home's header after landing (Android LandedHoldMs = 260 ms).
    static let landedHold: TimeInterval = 0.26
    /// Safety cap for HomeIntro awaiting splash hand-off (Android SplashHandOffTimeoutMs = 4000 ms).
    static let handoffTimeout: TimeInterval = 4.0
    /// Extra display frames the landed mark stays painted over Home's identical mark before removal.
    static let overlayLingerFrames = 3

    // MARK: State

    private(set) var phase: Phase = .idle
    private(set) var overlayVisible = false
    private(set) var homeShown = false
    private(set) var homeReady = false
    private(set) var homeCovered = false
    @ObservationIgnored private(set) var markTarget: MarkTarget?
    @ObservationIgnored private var startedAt: CFTimeInterval = 0
    @ObservationIgnored private var waiters: [UUID: CheckedContinuation<Phase, Never>] = [:]

    var coversHome: Bool { phase == .waiting }

    init() {}

    /// Starts the splash on eligible launches (skips unit-test host and non-Home QA screens).
    func beginIfEligible(
        baseScreen: String = LaunchConfig.baseScreen,
        doodleGallery: Bool = DoodleGallery.requested,
        isUnitTestHost: Bool = ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil
    ) {
        guard Self.shouldRunAtLaunch(baseScreen: baseScreen, doodleGallery: doodleGallery, isUnitTestHost: isUnitTestHost) else {
            idle()
            return
        }
        begin()
    }

    static func shouldRunAtLaunch(baseScreen: String, doodleGallery: Bool, isUnitTestHost: Bool) -> Bool {
        guard !isUnitTestHost, !doodleGallery else { return false }
        return baseScreen == "home" || baseScreen == "home-bottom"
    }

    func begin(now: CFTimeInterval = CACurrentMediaTime()) {
        phase = .waiting
        overlayVisible = true
        homeShown = false
        homeReady = false
        homeCovered = false
        markTarget = nil
        startedAt = now
    }

    func idle() {
        if phase == .waiting { phase = .idle }
        overlayVisible = false
        markTarget = nil
        resumeWaiters(with: phase)
    }

    func sinceLaunch(now: CFTimeInterval = CACurrentMediaTime()) -> TimeInterval {
        max(0, now - startedAt)
    }

    func onHomeShown() {
        homeShown = true
    }

    func onHomeReady() {
        homeReady = true
    }

    func onHomeCovered() {
        homeCovered = true
    }

    func reportMark(_ target: MarkTarget?) {
        guard phase == .waiting else { return }
        markTarget = target
    }

    func land() {
        guard phase == .waiting else { return }
        phase = .landed
        markTarget = nil
        resumeWaiters(with: .landed)
    }

    func skip() {
        guard phase == .waiting else { return }
        phase = .skipped
        markTarget = nil
        resumeWaiters(with: .skipped)
    }

    func finishOverlay() {
        overlayVisible = false
    }

    /// Suspends until `phase` leaves `.waiting`, or returns `.skipped` if `timeout` elapses first.
    func awaitHandoff(timeout: TimeInterval = LaunchSplash.handoffTimeout) async -> Phase {
        guard phase == .waiting else { return phase }
        let token = UUID()
        return await withCheckedContinuation { continuation in
            waiters[token] = continuation
            Task { @MainActor [weak self] in
                try? await Task.sleep(for: .seconds(timeout))
                guard let self, let pending = self.waiters.removeValue(forKey: token) else { return }
                pending.resume(returning: .skipped)
            }
        }
    }

    private func resumeWaiters(with resolved: Phase) {
        guard !waiters.isEmpty else { return }
        let pending = Array(waiters.values)
        waiters.removeAll()
        for continuation in pending {
            continuation.resume(returning: resolved)
        }
    }

    // MARK: Pure Geometry & Curves

    /// The 1024-unit mark box in window/root coordinates matching `LaunchScreen.storyboard`:
    /// optical centre `(492, 496)` placed exactly at `(size.width / 2, size.height / 2)`.
    static func startMarkRect(in size: CGSize) -> CGRect {
        let x = size.width / 2 - (markPivot.x / YoinMarkPaths.viewBox) * markSide
        let y = size.height / 2 - (markPivot.y / YoinMarkPaths.viewBox) * markSide
        return CGRect(x: x, y: y, width: markSide, height: markSide)
    }

    /// Material 3 "emphasized" cubic Bézier `(0.2, 0.0, 0.0, 1.0)` matching Android `PathInterpolator(0.2f, 0f, 0f, 1f)`.
    static func flightEasing(_ t: Double) -> Double {
        let clamped = min(max(t, 0), 1)
        if clamped <= 0 { return 0 }
        if clamped >= 1 { return 1 }
        // Solve cubic Bezier X(u) = clamped for u in [0, 1] with P0=(0,0), P1=(0.2,0), P2=(0,1), P3=(1,1).
        let x1 = 0.2, x2 = 0.0
        var lo = 0.0, hi = 1.0
        for _ in 0..<24 {
            let u = 0.5 * (lo + hi)
            let inv = 1.0 - u
            let x = 3 * inv * inv * u * x1 + 3 * inv * u * u * x2 + u * u * u
            if x < clamped { lo = u } else { hi = u }
        }
        let u = 0.5 * (lo + hi)
        let inv = 1.0 - u
        let y1 = 0.0, y2 = 1.0
        return 3 * inv * inv * u * y1 + 3 * inv * u * u * y2 + u * u * u
    }

    static func smoothstep(_ from: Double, _ to: Double, _ t: Double) -> Double {
        guard to > from else { return t >= to ? 1 : 0 }
        let x = min(max((t - from) / (to - from), 0), 1)
        return x * x * (3 - 2 * x)
    }

    static func lerpRect(_ a: CGRect, _ b: CGRect, t: CGFloat) -> CGRect {
        CGRect(
            x: a.origin.x + (b.origin.x - a.origin.x) * t,
            y: a.origin.y + (b.origin.y - a.origin.y) * t,
            width: a.width + (b.width - a.width) * t,
            height: a.height + (b.height - a.height) * t
        )
    }
}

/// Top-most full-window overlay that draws Frame 1 identically to `LaunchScreen.storyboard`
/// and runs the 120 Hz CADisplayLink mark flight into Home's header.
struct LaunchSplashOverlay: View {
    var splash: LaunchSplash = .shared
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        if splash.overlayVisible {
            SplashFlightRepresentable(splash: splash, reduceMotion: reduceMotion)
                .ignoresSafeArea()
                .accessibilityHidden(true)
        }
    }
}

private struct SplashFlightRepresentable: UIViewRepresentable {
    let splash: LaunchSplash
    let reduceMotion: Bool

    func makeUIView(context: Context) -> SplashFlightUIView {
        SplashFlightUIView(splash: splash, reduceMotion: reduceMotion)
    }

    func updateUIView(_ uiView: SplashFlightUIView, context: Context) {
        uiView.reduceMotion = reduceMotion
    }
}

@MainActor
private final class SplashFlightUIView: UIView {
    private enum Mode {
        case holding
        case flying(startTime: CFTimeInterval, duration: TimeInterval, startRect: CGRect, target: LaunchSplash.MarkTarget)
        case lingering(remainingFrames: Int, rect: CGRect, target: LaunchSplash.MarkTarget)
        case fading(startTime: CFTimeInterval, duration: TimeInterval)
        case finished
    }

    private let splash: LaunchSplash
    var reduceMotion: Bool

    private var mode: Mode = .holding
    private var holdFrames = 0
    private var readyFrames = 0
    private var displayLink: CADisplayLink?

    private var surfaceAlpha: CGFloat = 1
    private var currentBox: CGRect = .zero
    private var currentArms: [LaunchSplash.RGBA] = LaunchSplash.brandRGBA
    private var currentLine: LaunchSplash.RGBA = LaunchSplash.whiteRGBA
    private var drawMark = true

    private static let armPaths: [(fill: CGPath, line: CGPath, lineWidth: CGFloat)] =
        YoinMarkPaths.arms.map { ($0.fill.cgPath, $0.line.cgPath, $0.lineWidth) }

    init(splash: LaunchSplash, reduceMotion: Bool) {
        self.splash = splash
        self.reduceMotion = reduceMotion
        super.init(frame: .zero)
        isOpaque = false
        backgroundColor = .clear
        contentMode = .redraw
        isUserInteractionEnabled = true
        isAccessibilityElement = false
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("not in a nib") }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        if window != nil {
            startDisplayLink()
            setNeedsDisplay()
        } else {
            stopDisplayLink()
        }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        if case .holding = mode {
            currentBox = LaunchSplash.startMarkRect(in: bounds.size)
            setNeedsDisplay()
        }
    }

    private func startDisplayLink() {
        guard displayLink == nil else { return }
        let link = CADisplayLink(target: self, selector: #selector(tick(_:)))
        link.preferredFrameRateRange = CAFrameRateRange(minimum: 60, maximum: 120, preferred: 120)
        link.add(to: .main, forMode: .common)
        displayLink = link
    }

    private func stopDisplayLink() {
        displayLink?.invalidate()
        displayLink = nil
    }

    @objc private func tick(_ link: CADisplayLink) {
        let now = link.timestamp
        let speed = max(0.05, LaunchConfig.animationSpeed)

        switch mode {
        case .holding:
            guard bounds.width > 0, bounds.height > 0 else { return }
            currentBox = LaunchSplash.startMarkRect(in: bounds.size)
            holdFrames += 1
            if splash.homeReady { readyFrames += 1 }
            let elapsed = splash.sinceLaunch(now: now)
            let minHoldMet = elapsed >= LaunchSplash.minHold / speed
            let markReady = reduceMotion || splash.markTarget != nil
            let readyToLeave = !splash.coversHome
                || splash.homeCovered
                || (readyFrames >= 2 && minHoldMet && markReady)
                || (!splash.homeShown && holdFrames > 3)
                || elapsed >= LaunchSplash.holdLimit
            guard readyToLeave else { return }

            let rawTarget = splash.coversHome && !splash.homeCovered ? splash.markTarget : nil
            let localTarget = rawTarget.map { localizing($0) }
            let onScreen = localTarget.map { isOnScreen($0.box) } ?? false
            isUserInteractionEnabled = false

            if let localTarget, onScreen, !reduceMotion {
                mode = .flying(
                    startTime: now,
                    duration: LaunchSplash.flightDuration / speed,
                    startRect: currentBox,
                    target: localTarget
                )
            } else {
                splash.skip()
                mode = .fading(startTime: now, duration: LaunchSplash.fadeDuration / speed)
            }

        case .flying(let startTime, let duration, let startRect, var target):
            // Live-retarget in case Home's layout or cover accent settled mid-flight.
            if let fresh = splash.markTarget.map({ localizing($0) }), isOnScreen(fresh.box) {
                target = fresh
                mode = .flying(startTime: startTime, duration: duration, startRect: startRect, target: fresh)
            }
            let rawT = duration > 0 ? min(max((now - startTime) / duration, 0), 1) : 1
            let travel = CGFloat(LaunchSplash.flightEasing(rawT))
            let recolor = CGFloat(LaunchSplash.smoothstep(0.15, 0.85, rawT))
            surfaceAlpha = CGFloat(1.0 - LaunchSplash.smoothstep(0.0, 0.40, rawT))
            currentBox = LaunchSplash.lerpRect(startRect, target.box, t: travel)
            currentArms = (0..<3).map { i in
                let to = i < target.armRGBA.count ? target.armRGBA[i] : LaunchSplash.brandRGBA[i]
                return LaunchSplash.RGBA.lerp(LaunchSplash.brandRGBA[i], to, t: recolor)
            }
            currentLine = LaunchSplash.RGBA.lerp(LaunchSplash.whiteRGBA, target.lineRGBA, t: recolor)
            drawMark = true
            setNeedsDisplay()

            if rawT >= 1 {
                surfaceAlpha = 0
                splash.land()
                mode = .lingering(remainingFrames: LaunchSplash.overlayLingerFrames, rect: target.box, target: target)
            }

        case .lingering(let remaining, let rect, let target):
            surfaceAlpha = 0
            currentBox = rect
            currentArms = target.armRGBA
            currentLine = target.lineRGBA
            drawMark = true
            setNeedsDisplay()
            if remaining <= 1 {
                finish()
            } else {
                mode = .lingering(remainingFrames: remaining - 1, rect: rect, target: target)
            }

        case .fading(let startTime, let duration):
            let rawT = duration > 0 ? min(max((now - startTime) / duration, 0), 1) : 1
            let alpha = CGFloat(1.0 - LaunchSplash.flightEasing(rawT))
            surfaceAlpha = alpha
            currentBox = LaunchSplash.startMarkRect(in: bounds.size)
            currentArms = LaunchSplash.brandRGBA.map { LaunchSplash.RGBA(r: $0.r, g: $0.g, b: $0.b, a: alpha) }
            currentLine = LaunchSplash.RGBA(r: 1, g: 1, b: 1, a: alpha)
            drawMark = alpha > 0.001
            setNeedsDisplay()
            if rawT >= 1 {
                finish()
            }

        case .finished:
            stopDisplayLink()
        }
    }

    private func finish() {
        mode = .finished
        stopDisplayLink()
        splash.finishOverlay()
    }

    private func localizing(_ target: LaunchSplash.MarkTarget) -> LaunchSplash.MarkTarget {
        var copy = target
        copy.box = window != nil ? convert(target.box, from: nil) : target.box
        return copy
    }

    private func isOnScreen(_ rect: CGRect) -> Bool {
        rect.width > 0 && rect.height > 0
            && rect.minX >= -rect.width && rect.minY >= -rect.height
            && rect.maxX <= bounds.width + rect.width && rect.maxY <= bounds.height + rect.height
    }

    private func resolvedSplashBackground() -> UIColor {
        if let named = UIColor(named: "SplashBackground") {
            return named.resolvedColor(with: traitCollection)
        }
        return traitCollection.userInterfaceStyle == .dark
            ? UIColor(red: 0x11 / 255.0, green: 0x0F / 255.0, blue: 0x17 / 255.0, alpha: 1)
            : UIColor(red: 0xF8 / 255.0, green: 0xF2 / 255.0, blue: 0xFB / 255.0, alpha: 1)
    }

    override func draw(_ rect: CGRect) {
        guard let ctx = UIGraphicsGetCurrentContext() else { return }

        if surfaceAlpha > 0.001 {
            ctx.saveGState()
            ctx.setFillColor(resolvedSplashBackground().withAlphaComponent(surfaceAlpha).cgColor)
            ctx.fill(bounds)
            ctx.restoreGState()
        }

        guard drawMark, currentBox.width > 0.5, currentBox.height > 0.5 else { return }
        let box = currentBox == .zero ? LaunchSplash.startMarkRect(in: bounds.size) : currentBox
        let unit = min(box.width, box.height) / YoinMarkPaths.viewBox

        ctx.saveGState()
        ctx.translateBy(x: box.minX, y: box.minY)
        ctx.scaleBy(x: unit, y: unit)
        for (i, arm) in Self.armPaths.enumerated() {
            let c = i < currentArms.count ? currentArms[i] : LaunchSplash.brandRGBA[i]
            ctx.setFillColor(UIColor(red: c.r, green: c.g, blue: c.b, alpha: c.a).cgColor)
            ctx.addPath(arm.fill)
            ctx.fillPath()

            let lineColor = UIColor(red: currentLine.r, green: currentLine.g, blue: currentLine.b, alpha: currentLine.a).cgColor
            if arm.lineWidth > 0 {
                ctx.setStrokeColor(lineColor)
                ctx.setLineWidth(arm.lineWidth)
                ctx.setLineCap(.round)
                ctx.addPath(arm.line)
                ctx.strokePath()
            } else {
                ctx.setFillColor(lineColor)
                ctx.addPath(arm.line)
                ctx.fillPath()
            }
        }
        ctx.restoreGState()
    }
}
