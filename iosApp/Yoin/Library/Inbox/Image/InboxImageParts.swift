import SwiftUI
import UIKit

/*
 * What the parts of an opened picture's page share (YOI-226): their icons, their quiet ground, how something comes in.
 */

/// The page's icons: Yoin's own set, and the few lines drawn for it (Android AddPanelSymbols).
enum ImageIcon: Hashable {
    case yoin(String)
    /// 分词: a word between the corners of what is being looked at.
    case words
    /// Google Lens: three of the corners, an eye in them.
    case lens
    /// 换一首: one goes, another comes.
    case swap
    case down
    /// ↓ where the list, or Done, is at the end side.
    case next
    case paste

    private static let corners = "M4 8.5 L4 7 C4 5.343 5.343 4 7 4 L8.5 4 M15.5 4 L17 4 C18.657 4 20 5.343 20 7 L20 8.5 M8.5 20 L7 20 C5.343 20 4 18.657 4 17 L4 15.5"

    fileprivate var line: String? {
        switch self {
        case .yoin: nil
        case .words: Self.corners + " M20 15.5 L20 17 C20 18.657 18.657 20 17 20 L15.5 20 M8.5 9 L15.5 9 M12 9 L12 15.5"
        case .lens: Self.corners + " M12 8.75 C13.795 8.75 15.25 10.205 15.25 12 C15.25 13.795 13.795 15.25 12 15.25 C10.205 15.25 8.75 13.795 8.75 12 C8.75 10.205 10.205 8.75 12 8.75 Z"
            + " M18 17.25 C18.414 17.25 18.75 17.586 18.75 18 C18.75 18.414 18.414 18.75 18 18.75 C17.586 18.75 17.25 18.414 17.25 18 C17.25 17.586 17.586 17.25 18 17.25 Z"
        case .swap: "M4.75 8.25 L19.25 8.25 M8.5 4.5 L4.75 8.25 L8.5 12 M4.75 15.75 L19.25 15.75 M15.5 12 L19.25 15.75 L15.5 19.5"
        case .down: "M12 4.5 L12 19.25 M17.85 13.4 L12 19.25 L6.15 13.4"
        case .next: "M4.5 12 L19.25 12 M13.4 6.15 L19.25 12 L13.4 17.85"
        case .paste: "M8.9 5.25 L8 5.25 C6.4 5.25 5.15 6.5 5.15 8.1 L5.15 17.4 C5.15 19 6.4 20.25 8 20.25 L16 20.25 C17.6 20.25 18.85 19 18.85 17.4 L18.85 8.1 C18.85 6.5 17.6 5.25 16 5.25 L15.1 5.25"
            + " M10.2 3.75 L13.8 3.75 C14.5 3.75 15.1 4.35 15.1 5.05 L15.1 5.45 C15.1 6.15 14.5 6.75 13.8 6.75 L10.2 6.75 C9.5 6.75 8.9 6.15 8.9 5.45 L8.9 5.05 C8.9 4.35 9.5 3.75 10.2 3.75 Z"
        }
    }
}

struct ImageGlyph: View {
    var icon: ImageIcon
    var size: CGFloat = 24

    var body: some View {
        if case .yoin(let name) = icon {
            YoinIcon(name, size: size)
        } else if let line = icon.line {
            Lines(path: Lines.path(line))
                .stroke(style: StrokeStyle(lineWidth: 1.5 * size / 24, lineCap: .round, lineJoin: .round))
                .frame(width: size, height: size)
                .flipsForRightToLeftLayoutDirection(icon == .next)
                .accessibilityHidden(true)
        }
    }

    /// A drawing on a 24 by 24 grid.
    private struct Lines: Shape {
        var path: Path
        func path(in rect: CGRect) -> Path { path.applying(CGAffineTransform(scaleX: rect.width / 24, y: rect.height / 24)) }

        /// "M", "L", "C" and "Z" with their numbers.
        static func path(_ line: String) -> Path {
            var path = Path()
            var step: Character = "M"
            var numbers: [CGFloat] = []
            func point(_ i: Int) -> CGPoint { CGPoint(x: numbers[i], y: numbers[i + 1]) }
            for word in line.split(separator: " ") {
                var word = word
                if let first = word.first, first.isLetter {
                    step = first
                    numbers = []
                    word.removeFirst()
                    if step == "Z" { path.closeSubpath() }
                }
                guard let number = Double(word) else { continue }
                numbers.append(number)
                switch (step, numbers.count) {
                case ("M", 2): path.move(to: point(0))
                case ("L", 2): path.addLine(to: point(0))
                case ("C", 6): path.addCurve(to: point(4), control1: point(0), control2: point(2))
                default: continue
                }
                numbers = []
            }
            return path
        }
    }
}

/// An icon that turns into the next one: the old shrinks away as the new grows out of it.
struct ImageTurningGlyph: View {
    var icon: ImageIcon
    var tint: Color
    var size: CGFloat = 24

    var body: some View {
        ZStack {
            ImageGlyph(icon: icon, size: size)
                .foregroundStyle(tint)
                .id(icon)
                .transition(.scale(scale: 0.4).combined(with: .opacity))
        }
        .animation(Yoin.spatialFast, value: icon)
    }
}

extension CoverScheme {
    /// What is pressed on the page without being asked for first.
    func imageQuiet(dark: Bool) -> Color { surfaceContainerLow.mix(with: primaryContainer, by: dark ? 0.34 : 0.6, in: .device) }
}

extension InboxSprings {
    /// The springs as SwiftUI takes them, as slow as the app's animations are for a recording.
    func animation(_ spring: Spring, delay: Double = 0) -> Animation {
        let move = Animation.spring(spring).speed(LaunchConfig.animationSpeed)
        return delay > 0 ? move.delay(delay / LaunchConfig.animationSpeed) : move
    }
}

/// 0 until [from], 1 from [to] on, smoothly between.
func imageStep(_ from: CGFloat, _ to: CGFloat, _ at: CGFloat) -> CGFloat {
    let t = min(1, max(0, (at - from) / (to - from)))
    return t * t * (3 - 2 * t)
}

/// Presses in a little; the shape is the key's own.
struct ImagePress: ButtonStyle {
    var by: CGFloat = 0.06
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 1 - by : 1)
            .animation(Yoin.spatialFast, value: configuration.isPressed)
    }
}

/// Which corners of a key in a row of them are its ends'.
struct ImageKeyShape: Shape {
    var first: Bool
    var last: Bool
    /// 1 while it is pressed: rounder where it meets the others.
    var press: CGFloat

    var animatableData: CGFloat {
        get { press }
        set { press = newValue }
    }

    func path(in rect: CGRect) -> Path {
        let round = min(rect.height, rect.width) / 2
        let small = min(round, 8 + 16 * press)
        return UnevenRoundedRectangle(topLeadingRadius: first ? round : small, bottomLeadingRadius: first ? round : small,
                                      bottomTrailingRadius: last ? round : small, topTrailingRadius: last ? round : small,
                                      style: .continuous).path(in: rect)
    }
}

/// Told when it is pressed; what is drawn for it is its owner's.
struct ImagePressing: ButtonStyle {
    @Binding var pressed: Bool
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .contentShape(.rect)
            .onChange(of: configuration.isPressed) { _, now in pressed = now }
    }
}

enum ImageFeel {
    @MainActor static func tick() { UISelectionFeedbackGenerator().selectionChanged() }
    @MainActor static func done() { UINotificationFeedbackGenerator().notificationOccurred(.success) }
}
