import SwiftUI

/*
 * A tip that teaches several things at once (a redone page, a feature with more than one way in) acts them out one
 * after another on its phone, and says each under it (Android ui/tips/TipDemoSteps.kt `DemoSteps`): the step's dot,
 * then its one short line. The script moves the step on as it goes; the line cross-fades and the dots follow. The
 * tip's own title and line still say the whole; these lines are the demo's captions (hidden from VoiceOver, as the
 * phone is: TipIllustration).
 */

/// One step's caption, in English and in Chinese (Android's own strings, values and values-zh-rCN).
struct DemoStepLine: Hashable, Sendable {
    var text: String
    var textZhHans: String

    /// What shows: the Chinese when the app runs in Chinese (as a tip's own lines do).
    var shown: String { Tips.showsChinese ? textZhHans : text }
}

/// The phone, then the step dots, then the current step's line.
struct DemoSteps<Phone: View>: View {
    var step: Int
    var lines: [DemoStepLine]
    var scheme: CoverScheme
    @ViewBuilder var phone: () -> Phone

    /// The step shown: [step] kept to the lines there are.
    static func shown(_ step: Int, count: Int) -> Int { min(max(step, 0), max(count - 1, 0)) }

    var body: some View {
        let shown = Self.shown(step, count: lines.count)
        VStack(spacing: 0) {
            phone()
            DemoStepDots(count: lines.count, current: shown, scheme: scheme)
                .padding(.top, DemoStepMetrics.dotsTop)
            ZStack {
                if !lines.isEmpty {
                    Text(lines[shown].shown)
                        // Always two lines' room, so the phone above never moves as the line changes.
                        .lineLimit(2, reservesSpace: true)
                        .multilineTextAlignment(.center)
                        .yoinRole(Tokens.type.bodyMedium)
                        .foregroundStyle(scheme.onSurfaceVariant)
                        .frame(maxWidth: .infinity)
                        .id(shown)
                        .transition(.opacity)
                }
            }
            .animation(Yoin.effects, value: shown)
            .padding(.horizontal, 16)
            .frame(maxWidth: DemoStepMetrics.lineMaxWidth)
            .padding(.top, DemoStepMetrics.lineTop)
        }
    }
}

/// One dot per step; the current one stretches into a short pill in the primary colour.
private struct DemoStepDots: View {
    var count: Int
    var current: Int
    var scheme: CoverScheme

    var body: some View {
        HStack(spacing: DemoStepMetrics.dotGap) {
            ForEach(0..<count, id: \.self) { i in
                let on = i == current
                Capsule()
                    .fill(on ? scheme.primary : scheme.outlineVariant)
                    .frame(width: on ? DemoStepMetrics.dotOnWidth : DemoStepMetrics.dot, height: DemoStepMetrics.dot)
                    .animation(Yoin.spatial, value: on)
            }
        }
    }
}

/// Android TipDemoSteps.kt's numbers.
enum DemoStepMetrics {
    static let dotsTop: CGFloat = 14
    static let lineTop: CGFloat = 8
    static let dot: CGFloat = 6
    static let dotOnWidth: CGFloat = 18
    static let dotGap: CGFloat = 6
    static let lineMaxWidth: CGFloat = 340
}
