import SwiftUI

/// Prismatic caustic 21°-rotated hexagonal micro-dot veil for the Smart Link Card (`OpenInCard`,
/// Option A, YOI-67 kinship). Sweeps across the card on arrival or while link metadata resolves,
/// then settles into a calm top-right corner veil leaving text and actions crisp.
struct OpenInCausticVeil: View {
    var pulseKey: Int
    var loading: Bool
    var app: CoverScheme

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.colorScheme) private var colorScheme
    @State private var pulseStart: Date = .now

    var body: some View {
        let dark = colorScheme == .dark
        TimelineView(.animation(paused: reduceMotion)) { timeline in
            GeometryReader { geo in
                let size = geo.size
                let elapsed = max(0, timeline.date.timeIntervalSince(pulseStart))
                let rawBoost = reduceMotion ? 0.0 : max(0.0, 1.0 - elapsed / 1.65)
                let boost = rawBoost * rawBoost
                let activeEnergy = loading ? 0.92 : max(0.28, boost)
                let t = reduceMotion ? 1.15 : (0.85 + elapsed * (loading ? 1.45 : 0.72))

                ZStack {
                    RadialGradient(
                        stops: [
                            .init(color: app.primary.opacity((dark ? 0.20 : 0.14) * (0.65 + 0.50 * activeEnergy)), location: 0),
                            .init(color: app.tertiary.opacity((dark ? 0.09 : 0.06) * (0.65 + 0.50 * activeEnergy)), location: 0.52),
                            .init(color: .clear, location: 1),
                        ],
                        center: UnitPoint(x: 0.88, y: 0.14),
                        startRadius: 2,
                        endRadius: max(size.width * 0.62, 1)
                    )

                    Rectangle()
                        .fill(.white)
                        .colorEffect(
                            ShaderLibrary.yoinSmartCardVeil(
                                .float2(size),
                                .float(Float(t)),
                                .float(Float(boost)),
                                .float(loading ? 1 : 0),
                                .float(dark ? 1 : 0),
                                .color(app.primary),
                                .color(app.tertiary)
                            )
                        )
                }
            }
        }
        .allowsHitTesting(false)
        .onChange(of: pulseKey) { _, _ in pulseStart = .now }
        .onAppear { pulseStart = .now }
    }
}
