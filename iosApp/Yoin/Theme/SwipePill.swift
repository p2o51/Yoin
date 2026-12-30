import SwiftUI

/// What a pull to one side means: its mark and colours before the line and past it, and its words before and after
/// letting go. One look for every sideways pull in the app (Android SwipePill.kt).
struct SwipePillLook {
    var icon: String
    /// Past the line: the done mark ([solidAdded] draws the Library's own, filled).
    var armedIcon: String
    /// Drawn in place of both, where Yoin's set has no such symbol.
    var glyph: ImageIcon?
    var solidAdded = false
    var label: String
    var doneLabel: String
    var container: Color
    var onContainer: Color
    var armedContainer: Color
    var onArmedContainer: Color

    static func addToLibrary(_ s: CoverScheme) -> SwipePillLook {
        SwipePillLook(icon: "library_add", armedIcon: "library_added", solidAdded: true,
                      label: InboxCopy.addToLibrary, doneLabel: InboxCopy.addedToLibrary,
                      container: s.secondaryContainer, onContainer: s.onSecondaryContainer,
                      armedContainer: s.primary, onArmedContainer: s.onPrimary)
    }

    /// Out of a list (the queue).
    static func remove(_ s: CoverScheme, label: String, doneLabel: String) -> SwipePillLook {
        SwipePillLook(icon: "delete", armedIcon: "delete", label: label, doneLabel: doneLabel,
                      container: s.errorContainer, onContainer: s.onErrorContainer,
                      armedContainer: s.error, onArmedContainer: s.onError)
    }

    static func checkSongs(_ s: CoverScheme) -> SwipePillLook {
        SwipePillLook(icon: "playlist", armedIcon: "playlist", label: InboxPlaylistCopy.check, doneLabel: InboxPlaylistCopy.check,
                      container: s.secondaryContainer, onContainer: s.onSecondaryContainer,
                      armedContainer: s.primary, onArmedContainer: s.onPrimary)
    }

    static func archive(_ s: CoverScheme) -> SwipePillLook {
        SwipePillLook(icon: "folder", armedIcon: "check", label: InboxCopy.archive, doneLabel: InboxCopy.archived,
                      container: s.tertiaryContainer, onContainer: s.onTertiaryContainer,
                      armedContainer: s.tertiary, onArmedContainer: s.onTertiary)
    }
}

/// The pill's mark: it turns into the done one as the pull crosses the line.
struct SwipePillIcon: View {
    var look: SwipePillLook
    var armed: Bool

    var body: some View {
        ZStack {
            if armed {
                glyph(look.armedIcon)
                    .foregroundStyle(look.onArmedContainer)
                    .overlay { if look.solidAdded { Self.plate(look.onArmedContainer, tick: look.armedContainer) } }
                    .transition(.scale(scale: 0.4).combined(with: .opacity))
            } else {
                glyph(look.icon)
                    .foregroundStyle(look.onContainer)
                    .transition(.asymmetric(insertion: .scale(scale: 0.4).combined(with: .opacity), removal: .opacity))
            }
        }
        .frame(width: 24, height: 24)
        .animation(Yoin.spatialFast, value: armed)
    }

    private func glyph(_ name: String) -> some View { ImageGlyph(icon: look.glyph ?? .yoin(name), size: 24) }

    /// `library_added` with its front plate filled and the tick in the pill's own colour (the family has no filled
    /// one): laid over the outline on the symbol's own 24 by 24 grid, as Android draws it.
    private static func plate(_ ink: Color, tick: Color) -> some View {
        Canvas { context, size in
            let unit = size.width / 24
            context.fill(Path(roundedRect: CGRect(x: 7.75 * unit, y: 3.75 * unit, width: 12.5 * unit, height: 12.5 * unit),
                              cornerRadius: 3.9 * unit), with: .color(ink))
            var mark = Path()
            mark.move(to: CGPoint(x: 10.95 * unit, y: 10.1 * unit))
            mark.addLine(to: CGPoint(x: 13.15 * unit, y: 12.3 * unit))
            mark.addLine(to: CGPoint(x: 17.2 * unit, y: 8.25 * unit))
            context.stroke(mark, with: .color(tick), style: StrokeStyle(lineWidth: 1.8 * unit, lineCap: .round, lineJoin: .round))
        }
    }
}

// MARK: - A row that swipes

/// What a row's pull to one side does.
struct SwipePillAction {
    var look: SwipePillLook
    var enabled = true
    var ends: SwipePillEnd = .folds
    var commit: () -> Void
}

/// What a row does once let go of past the line.
enum SwipePillEnd {
    /// Slides off and folds away.
    case folds
    /// Slides off, says what was done, and comes back.
    case returns
    /// Slides off and stays there: the list around it takes the row out (a system `List` closes its own gaps).
    case taken
}

/// A row that swipes, as every one in Yoin does (Android SwipePillFrame, YOI-164): the pills behind it, the pull, the
/// fold once done, and the pulls as VoiceOver actions. [toStart] and [toEnd] are what each way does (nil: nothing
/// that way).
struct SwipePillFrame<Row: View>: View {
    var swipe: SwipePull
    var toStart: SwipePillAction?
    var toEnd: SwipePillAction?
    var enabled = true
    @ViewBuilder var row: () -> Row

    @Environment(\.layoutDirection) private var direction
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var size: CGSize = .zero
    @State private var pulling = false

    private var rtl: Bool { direction == .rightToLeft }
    private var slide: Spring { InboxSprings.of(reduced: reduceMotion).place }
    private var fold: Spring {
        Spring(reduceMotion ? Tokens.motion.expressiveDefaultEffects : Tokens.motion.standardDefaultSpatial)
    }

    var body: some View {
        row()
            .environment(\.layoutDirection, direction)
            .onGeometryChange(for: CGSize.self) { $0.size } action: {
                size = $0
                swipe.width = max(1, $0.width)
            }
            // While it is pulled its own taps wait.
            .allowsHitTesting(!pulling)
            .modifier(Aside(swipe: swipe, rtl: rtl))
            .background {
                if let toStart { SwipeRowPill(swipe: swipe, look: toStart.look, toStart: true, rtl: rtl, size: size) }
                if let toEnd { SwipeRowPill(swipe: swipe, look: toEnd.look, toStart: false, rtl: rtl, size: size) }
            }
            .environment(\.layoutDirection, .leftToRight)
            .modifier(Folding(swipe: swipe, height: size.height))
            .contentShape(.rect)
            .gesture(SwipePan(enabled: enabled && (toStart?.enabled == true || toEnd?.enabled == true), began: {
                swipe.allowStart = toStart?.enabled == true
                swipe.allowEnd = toEnd?.enabled == true
                pulling = true
            }, changed: { swipe.drag(to: $0 * (rtl ? -1 : 1)) }, ended: ended))
            // A tick as the pull crosses the line, either way.
            .onChange(of: swipe.armed) { if pulling { UISelectionFeedbackGenerator().selectionChanged() } }
            .onDisappear { if pulling { ended(0, true) } }
            .accessibilityActions {
                if let toStart, toStart.enabled { Button(toStart.look.label) { go(-1) } }
                if let toEnd, toEnd.enabled { Button(toEnd.look.label) { go(1) } }
            }
    }

    private func ended(_ velocity: CGFloat, _ cancelled: Bool) {
        pulling = false
        let v = velocity * (rtl ? -1 : 1)
        let way = cancelled ? 0 : swipe.release(v)
        guard way != 0 else {
            if swipe.committed == 0 { swipe.offset.go(0, slide, velocity: v) }
            return
        }
        go(way)
    }

    private func go(_ way: Int) {
        guard let action = way < 0 ? toStart : toEnd, swipe.committed == 0 else { return }
        UINotificationFeedbackGenerator().notificationOccurred(.success)
        Task { await swipe.commit(way, slide: slide, fold: fold, ends: action.ends, done: action.commit) }
    }

    private struct Aside: ViewModifier {
        var swipe: SwipePull
        var rtl: Bool
        func body(content: Content) -> some View { content.offset(x: swipe.offset.value * (rtl ? -1 : 1)) }
    }

    /// As tall as is left of it; its own height until then.
    private struct Folding: ViewModifier {
        var swipe: SwipePull
        var height: CGFloat
        func body(content: Content) -> some View {
            let fold = swipe.collapse.value
            content
                .fixedSize(horizontal: false, vertical: fold > 0)
                .frame(height: fold > 0 ? max(0, height * (1 - fold)) : nil, alignment: .top)
                .clipped()
        }
    }
}

/// The pill a row's pull opens behind it: as wide as the pull, tonal until the line, then the accent with the done
/// mark. Let go, it fills the row and says so, and fades as the row folds. A drop that grows into the pill, never a
/// line; and no taller than the folding row has room for.
private struct SwipeRowPill: View {
    var swipe: SwipePull
    var look: SwipePillLook
    var toStart: Bool
    var rtl: Bool
    var size: CGSize

    private static let outer: CGFloat = 8
    private static let margin: CGFloat = 6
    private static let round: CGFloat = 48
    private static let labelMin: CGFloat = 150
    private static let unseen: CGFloat = 0.15

    @State private var said = Glide(0)
    @State private var wordsWide: CGFloat = 0

    var body: some View {
        let pulled = toStart ? -swipe.offset.value : swipe.offset.value
        if pulled > 0.5, size.height > 0 {
            let armed = toStart ? swipe.armedStart : swipe.armedEnd
            let wide = max(0, pulled - Self.outer)
            let full = max(0, size.height - 2 * Self.margin)
            let left = 1 - min(1, max(0, swipe.collapse.value))
            let room = min(full, max(0, size.height * left - 2 * Self.margin))
            let open = min(1, wide / Self.round)
            let tall = min(room, wide + (full - wide) * open * open * (3 - 2 * open))
            let speaks = armed && wide > Self.labelMin
            let share = max(0, said.value)
            let opensRight = toStart != rtl
            // Whole in a drop still smaller than it is.
            let mark = min(1.15, 0.6 + 0.4 * swipe.pull) * min(1, wide / 32)
            Capsule()
                .fill(armed ? look.armedContainer : look.container)
                .animation(Yoin.effects, value: armed)
                .overlay {
                    HStack(spacing: 0) {
                        SwipePillIcon(look: look, armed: armed).scaleEffect(mark)
                        label(armed)
                            .fixedSize()
                            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { wordsWide = $0 }
                            // Seen once most of its place is there, so it never runs past the pill.
                            .opacity(min(1, max(0, (wide - Self.labelMin) / 60)) * min(1, max(0, (said.value - Self.unseen) / (1 - Self.unseen))))
                            .frame(width: wordsWide * share, alignment: .leading)
                    }
                    .environment(\.layoutDirection, rtl ? .rightToLeft : .leftToRight)
                    // Gone while the pill is still taller than its words.
                    .opacity(min(1, max(0, 1 - swipe.collapse.value * 2.5)))
                    .frame(width: 0)
                }
                .clipShape(.capsule)
                .frame(width: wide, height: max(0, tall))
                .opacity(left * min(1, wide / 2))
                .position(x: opensRight ? size.width - Self.outer - wide / 2 : Self.outer + wide / 2,
                          y: Self.margin + room / 2)
                .onChange(of: speaks, initial: true) { _, now in said.go(now ? 1 : 0, Spring(Tokens.motion.expressiveFastEffects)) }
                .allowsHitTesting(false)
                .accessibilityHidden(true)
        }
    }

    private func label(_ armed: Bool) -> some View {
        let done = toStart ? swipe.committed < 0 : swipe.committed > 0
        return Text(done ? look.doneLabel : look.label)
            .yoinRole(Tokens.type.labelLarge)
            .lineLimit(1)
            .foregroundStyle(armed ? look.onArmedContainer : look.onContainer)
            .contentTransition(.opacity)
            .animation(Yoin.effects, value: done)
            .padding(.leading, 8)
    }
}

/// Each row's pull by its id, for a list whose rows come and go: one scrolled away and back is where it was.
@MainActor
final class SwipePulls {
    private var map: [String: SwipePull] = [:]
    subscript(_ id: String) -> SwipePull {
        if let there = map[id] { return there }
        let made = SwipePull()
        map[id] = made
        return made
    }
    func retain(_ ids: Set<String>) { map = map.filter { ids.contains($0.key) } }
}
