import QuartzCore
import SwiftUI
import YoinShared

/// A number on its way on one of the app's springs, a frame at a time (Android's `Animatable`).
///
/// SwiftUI's own animations say where a view is going, not where it is. Where one thing hands over to another in the
/// air (a cover that lands, a card taken back halfway, a shelf that swallows what reaches it) that has to be known:
/// [value] is what is on the screen now, [velocity] goes on into the next spring.
@MainActor
@Observable
final class Glide {
    private(set) var value: CGFloat
    @ObservationIgnored private(set) var target: CGFloat
    @ObservationIgnored private(set) var velocity: CGFloat = 0
    @ObservationIgnored private var spring: Spring?
    /// Which send the number is on: an older one's `await` ends when a newer one takes over.
    @ObservationIgnored private var sends = 0
    /// This close to its target (and as slow) it is there.
    @ObservationIgnored private let near: CGFloat

    /// [near]: half a point's fraction for places; a share of a long way (0 → 1) ends finer than that.
    init(_ value: CGFloat, near: CGFloat = 0.0008) {
        self.value = value
        target = value
        self.near = near
    }

    var running: Bool { spring != nil }
    /// Where it is, without asking to be told of the next frame.
    var glimpse: CGFloat { _value }

    func snap(_ to: CGFloat) {
        sends += 1
        spring = nil
        velocity = 0
        target = to
        if value != to { value = to }
        GlideClock.shared.drop(self)
    }

    /// Off to [to]; what it was doing goes on into it. [velocity]: the finger's, per second.
    func go(_ to: CGFloat, _ spring: Spring, velocity: CGFloat? = nil) {
        if running, target == to, velocity == nil, self.spring == spring { return }
        sends += 1
        target = to
        if let velocity { self.velocity = velocity }
        guard value != to || self.velocity != 0 else {
            self.spring = nil
            GlideClock.shared.drop(self)
            return
        }
        self.spring = spring
        GlideClock.shared.add(self)
    }

    /// The same, until it is there or something else took it over (false).
    @discardableResult
    func run(_ to: CGFloat, _ spring: Spring, velocity: CGFloat? = nil) async -> Bool {
        go(to, spring, velocity: velocity)
        let mine = sends
        await GlideClock.shared.until { [weak self] in
            guard let self else { return true }
            return self.sends != mine || !self.running
        }
        return sends == mine
    }

    fileprivate func step(_ dt: TimeInterval) {
        guard let spring else { return }
        var next = value
        spring.update(value: &next, velocity: &velocity, target: target, deltaTime: dt)
        if abs(next - target) < near, abs(velocity) < near * 60 {
            self.spring = nil
            velocity = 0
            next = target
        }
        if next != value { value = next }
    }
}

/// The frames [Glide]s move on: a display link while anything moves or waits, nothing otherwise. Tests turn it off
/// ([driven]) and [advance] themselves.
@MainActor
final class GlideClock {
    static let shared = GlideClock()

    private var moving: [ObjectIdentifier: Glide] = [:]
    private var waits: [(until: () -> Bool, go: CheckedContinuation<Void, Never>)] = []
    private var link: CADisplayLink?
    private var last: CFTimeInterval?
    /// False in tests: no display link, time passes in [advance].
    var driven = true

    fileprivate func add(_ glide: Glide) {
        moving[ObjectIdentifier(glide)] = glide
        start()
    }

    fileprivate func drop(_ glide: Glide) { moving[ObjectIdentifier(glide)] = nil }

    /// Goes on in the frame [condition] first holds.
    func until(_ condition: @escaping () -> Bool) async {
        if condition() { return }
        await withCheckedContinuation { go in
            waits.append((condition, go))
            start()
        }
    }

    /// A beat, as long as the app's animations are slowed for a recording.
    func beat(_ milliseconds: Double) async {
        try? await Task.sleep(for: .milliseconds(milliseconds / LaunchConfig.animationSpeed))
    }

    func advance(_ dt: TimeInterval) {
        for glide in Array(moving.values) {
            glide.step(dt)
            if !glide.running { drop(glide) }
        }
        guard !waits.isEmpty else { return }
        let all = waits
        waits = []
        var ready: [CheckedContinuation<Void, Never>] = []
        var later: [(until: () -> Bool, go: CheckedContinuation<Void, Never>)] = []
        for wait in all { if wait.until() { ready.append(wait.go) } else { later.append(wait) } }
        waits = later + waits
        ready.forEach { $0.resume() }
    }

    private func start() {
        guard driven, link == nil else { return }
        let l = CADisplayLink(target: Target { [weak self] in self?.fired($0) }, selector: #selector(Target.fire(_:)))
        l.preferredFrameRateRange = CAFrameRateRange(minimum: 60, maximum: 120, preferred: 120)
        l.add(to: .main, forMode: .common)
        link = l
        last = nil
    }

    private func fired(_ l: CADisplayLink) {
        let dt = last.map { l.targetTimestamp - $0 } ?? (l.targetTimestamp - l.timestamp)
        last = l.targetTimestamp
        // A long hitch is a pause, not a jump.
        advance(min(max(dt, 0), 1.0 / 20) * LaunchConfig.animationSpeed)
        if moving.isEmpty && waits.isEmpty {
            link?.invalidate()
            link = nil
        }
    }

    /// CADisplayLink holds its target.
    private final class Target: NSObject {
        let body: (CADisplayLink) -> Void
        init(_ body: @escaping (CADisplayLink) -> Void) { self.body = body }
        @objc func fire(_ link: CADisplayLink) { body(link) }
    }
}

extension Spring {
    /// One of the shared motion tokens (damping ratio and stiffness, mass 1).
    init(_ token: YoinTokens.MotionSpring) {
        let k = token.stiffness
        self.init(mass: 1, stiffness: k, damping: token.damping * 2 * k.squareRoot(), allowOverDamping: true)
    }
}
