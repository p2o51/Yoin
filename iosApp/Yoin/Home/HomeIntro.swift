import SwiftUI
import UIKit

/*
 * Home's cold-start intro (Android ui/home/HomeGreetingTitle, parity A-U4 + YOI-74):
 * - When the launch splash hands its mark over (`fromSplash`), Home's mark starts with its arms
 *   already open and stays hidden while the splash mark flies onto its exact box. On landing,
 *   Home's mark reveals seamlessly underneath, holds for 260 ms, then spins away as "Home" rises
 *   into place and the greeting follows a beat later.
 * - Otherwise (no splash hand-off), the Yoin mark blooms where the title will be — each arm
 *   springing open a beat after the last, a little overshoot — then turns and shrinks away.
 * Once per process (a cold start, not a return to Home or a rotation); with Reduce Motion the
 * title and the greeting are simply there. The Memories bubble waits for it.
 */
@MainActor @Observable
final class HomeIntro {
    @ObservationIgnored private let _$observationRegistrar = StoreFirst()
    static let shared = HomeIntro()

    /// All 0 → 1; at rest (played, or Reduce Motion) everything is 1.
    private(set) var arms: [CGFloat] = [0, 0, 0]
    private(set) var exit: CGFloat = 0
    private(set) var fade: CGFloat = 0
    private(set) var greeting: CGFloat = 0
    private(set) var title: CGFloat = 0
    private(set) var markShown = false
    /// Unseen while the launch splash's flying mark is on its way onto this slot (YOI-74).
    private(set) var markHidden = false
    /// True while it plays: the Memories bubble holds its news.
    private(set) var running = false
    @ObservationIgnored private var played = false

    /// Android's timings.
    static let armStagger = 0.070
    static let exitAt = 0.950
    static let titleAfterExit = 0.100
    static let greetingAfterTitle = 0.080
    /// dampingRatio 0.55, stiffness 260.
    static let bloom = Animation.interpolatingSpring(mass: 1, stiffness: 260, damping: 0.55 * 2 * 260.0.squareRoot())
    static let markSize: CGFloat = 56

    /// The first Home on screen plays it; every later one finds it at rest.
    func play(reduceMotion: Bool, splash: LaunchSplash = .shared) {
        guard !played else { return }
        played = true
        guard !reduceMotion else { return rest() }

        let fromSplash = splash.coversHome
        if fromSplash {
            arms = [1, 1, 1]
            markHidden = true
        }
        markShown = true
        running = true

        Task { @MainActor in
            let speed = max(0.05, LaunchConfig.animationSpeed)
            if fromSplash {
                let resolved = await splash.awaitHandoff(timeout: LaunchSplash.handoffTimeout / speed)
                if resolved == .landed {
                    markHidden = false
                    try? await Task.sleep(for: .seconds(LaunchSplash.landedHold / speed))
                    await playExit(speed: speed)
                    return
                }
                // Splash skipped the flight: fall back to Home's own bloom from closed.
                arms = [0, 0, 0]
                markHidden = false
            }
            for i in 0..<3 {
                withAnimation(Self.bloom.speed(speed).delay(Double(i) * Self.armStagger / speed)) { arms[i] = 1 }
            }
            try? await Task.sleep(for: .seconds(Self.exitAt / speed))
            await playExit(speed: speed)
        }
    }

    private func playExit(speed: Double) async {
        withAnimation(Yoin.spatial) { exit = 1 }
        withAnimation(Yoin.effects) { fade = 1 }
        try? await Task.sleep(for: .seconds(Self.titleAfterExit / speed))
        withAnimation(Yoin.spatial) { title = 1 }
        try? await Task.sleep(for: .seconds(Self.greetingAfterTitle / speed))
        withAnimation(Yoin.spatial) { greeting = 1 }
        try? await Task.sleep(for: .seconds(0.6 / speed))
        markShown = false
        running = false
    }

    private func rest() {
        arms = [1, 1, 1]
        exit = 1
        fade = 1
        greeting = 1
        title = 1
        markShown = false
        markHidden = false
        running = false
    }
}

/// The mark as it blooms and leaves (Android YoinMark with YoinArmTransform per arm).
struct HomeIntroMark: View {
    var intro: HomeIntro
    var scheme: CoverScheme
    var splash: LaunchSplash = .shared
    @Environment(\.colorScheme) private var colorScheme
    @State private var restingFrame: CGRect = .zero

    private struct TargetColorKey: Equatable {
        let dark: Bool
        let tertiary: Int
        let primary: Int
        let secondary: Int
    }

    private var colorKey: TargetColorKey {
        TargetColorKey(
            dark: colorScheme == .dark,
            tertiary: CoverScheme.argb(of: scheme.tertiary),
            primary: CoverScheme.argb(of: scheme.primary),
            secondary: CoverScheme.argb(of: scheme.secondary)
        )
    }

    private func reportTarget(_ rect: CGRect) {
        guard intro.markHidden, splash.coversHome, rect.width > 0, rect.height > 0 else { return }
        let traits = UITraitCollection(userInterfaceStyle: colorScheme == .dark ? .dark : .light)
        // Visual resting box includes the `-2` pt horizontal offset applied below at `e == 0`.
        splash.reportMark(
            LaunchSplash.MarkTarget(
                box: rect.offsetBy(dx: -2, dy: 0),
                armRGBA: [
                    LaunchSplash.RGBA(color: scheme.tertiary, traits: traits),
                    LaunchSplash.RGBA(color: scheme.primary, traits: traits),
                    LaunchSplash.RGBA(color: scheme.secondary, traits: traits),
                ],
                lineRGBA: LaunchSplash.whiteRGBA
            )
        )
    }

    var body: some View {
        let colors = [scheme.tertiary, scheme.primary, scheme.secondary]
        let e = intro.exit
        let waiting = intro.markHidden && splash.phase != .landed
        Canvas { gc, size in
            let s = min(size.width, size.height) / YoinMarkPaths.viewBox
            gc.scaleBy(x: s, y: s)
            let hub = YoinMarkPaths.hub
            for i in 0..<3 {
                let p = intro.arms[i]
                guard p > 0.001 else { continue }
                var g = gc
                g.translateBy(x: hub.x, y: hub.y)
                g.rotate(by: .degrees(Double((1 - p) * -80)))
                g.scaleBy(x: max(0, p), y: max(0, p))
                g.translateBy(x: -hub.x, y: -hub.y)
                let a = YoinMarkPaths.arms[i]
                g.fill(a.fill, with: .color(colors[i]))
                if a.lineWidth > 0 {
                    g.stroke(a.line, with: .color(.white), style: StrokeStyle(lineWidth: a.lineWidth, lineCap: .round))
                } else {
                    g.fill(a.line, with: .color(.white))
                }
            }
        }
        .frame(width: HomeIntro.markSize, height: HomeIntro.markSize)
        .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { rect in
            restingFrame = rect
            reportTarget(rect)
        }
        .onChange(of: colorKey) { _, _ in reportTarget(restingFrame) }
        .onChange(of: intro.markHidden) { _, hidden in if hidden { reportTarget(restingFrame) } }
        .scaleEffect(1 - 0.6 * e)
        .rotationEffect(.degrees(70 * e))
        .offset(x: -2 - 6 * e)
        .opacity(waiting ? 0 : 1 - intro.fade)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}
