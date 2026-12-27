import SwiftUI
import UIKit

/*
 * The add panel's pieces (Android ui/addpanel/AddPanelParts.kt): the shape that looks, the rows of what was found, the
 * field, the bar's two halves, and the words of a stage.
 */

/// What is being looked for: one shape turning into the next, until the cover grows out of it.
struct AddLoader: View {
    var size: CGFloat = 40
    var color: Color?
    @Environment(\.addColors) private var colors
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let ink = color ?? colors.scheme.primary
        if reduceMotion {
            CookieShape(lobes: 9, depth: 0.14).fill(ink).frame(width: size, height: size)
        } else {
            AboutMorphIndicator(color: ink, size: size)
        }
    }
}

/// A line of what the panel found, under the photo or over the field.
enum AddRow: Equatable {
    /// Still being looked for.
    case seeking
    case song(Song)
    /// What went wrong, or another way on: words, with an action at their end.
    case words(Words)

    struct Song: Equatable {
        var key: String
        var title: String
        var line: String
        var kind: InboxKind
        var palette: CoverPalette
        /// In the Inbox already: the plus is a check.
        var added = false
        var onAdd: (() -> Void)?

        static func == (a: Song, b: Song) -> Bool {
            a.key == b.key && a.title == b.title && a.line == b.line && a.kind == b.kind && a.palette == b.palette
                && a.added == b.added && (a.onAdd == nil) == (b.onAdd == nil)
        }
    }

    struct Words: Equatable {
        var text: String
        var icon: AddIcon?
        var action: AddIcon?
        var actionLabel: String?
        var onClick: (() -> Void)?

        static func == (a: Words, b: Words) -> Bool {
            a.text == b.text && a.icon == b.icon && a.action == b.action && a.actionLabel == b.actionLabel
                && (a.onClick == nil) == (b.onClick == nil)
        }
    }

    fileprivate enum Kind { case seeking, song, words }
    fileprivate var type: Kind {
        switch self {
        case .seeking: .seeking
        case .song: .song
        case .words: .words
        }
    }
}

/// The name `AddPanelState.start(of:)` has for the row still looking.
let addSeekingStart = "seeking"

/// A row's height: 64, more once its two lines need it.
struct AddRowHeight: DynamicProperty {
    @ScaledMetric(relativeTo: .body) private var lines: CGFloat = 36
    var value: CGFloat { max(64, lines + 20) }
}

/// [rows], each coming in and going out on its own: the first keeps its place as what was looked for turns into what was
/// found, the cover growing out of the shape that was looking.
struct AddRows: View {
    var state: AddPanelState
    var rows: [AddRow]

    private struct Slot: Identifiable, Equatable {
        var id: Int
        var row: AddRow
        var leaving = false
    }

    @State private var slots: [Slot] = []
    @State private var next = 0
    private var height = AddRowHeight()

    init(state: AddPanelState, rows: [AddRow]) {
        self.state = state
        self.rows = rows
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 0) {
                ForEach(Array(slots.enumerated()), id: \.element.id) { index, slot in
                    AddSlot(state: state, row: slot.row, leaving: slot.leaving, index: index, height: height.value) {
                        slots.removeAll { $0.id == slot.id }
                    }
                }
            }
        }
        .scrollBounceBehavior(.basedOnSize)
        .scrollIndicators(.hidden)
        .addPanelScrolls("rows", CGFloat(rows.count) * height.value > (state.places?.rows.h ?? 0) + 1)
        .onChange(of: rows, initial: true) { _, rows in sort(rows) }
    }

    private func sort(_ rows: [AddRow]) {
        let live = slots.indices.filter { !slots[$0].leaving }
        for (i, row) in rows.enumerated() {
            if i < live.count {
                slots[live[i]].row = row
            } else {
                slots.append(Slot(id: next, row: row))
                next += 1
            }
        }
        for i in live.dropFirst(rows.count) { slots[i].leaving = true }
    }
}

private struct AddSlot: View {
    var state: AddPanelState
    var row: AddRow
    var leaving: Bool
    var index: Int
    var height: CGFloat
    var onGone: () -> Void

    @Environment(\.addColors) private var colors
    @State private var here: CGFloat = 0
    @State private var loader: CGFloat = 0
    @State private var cover: CGFloat = 0
    @State private var words: CGFloat = 0
    @State private var plus: CGFloat = 0
    @State private var task: Task<Void, Never>?

    private struct Turn: Equatable {
        var type: AddRow.Kind
        var leaving: Bool
    }

    var body: some View {
        ZStack {
            // What was looked for is on its way out of the panel already.
            AddLoader()
                .scaleEffect(max(loader, 0.001))
                .opacity(loader < 0.01 || state.taken != nil ? 0 : 1)
                .frame(width: 48, height: 48)
                .addFlightStart(state, addSeekingStart, row == .seeking)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.leading, 8)
                .accessibilityHidden(true)
            switch row {
            case .seeking:
                Color.clear
                    .accessibilityElement()
                    .accessibilityLabel(InboxImageCopy.looking)
            case .song(let song): songRow(song)
            case .words(let said): wordsRow(said)
            }
        }
        .frame(height: height)
        .frame(maxWidth: .infinity)
        .opacity(addRamp(0.05, 0.7, here))
        .offset(y: (1 - here) * 24)
        .onChange(of: Turn(type: row.type, leaving: leaving), initial: true) { _, turn in play(turn) }
        .onDisappear { task?.cancel() }
    }

    private func play(_ turn: Turn) {
        task?.cancel()
        if turn.leaving {
            withAnimation(state.reduced ? nil : Yoin.spatialFast) { loader = 0 }
            withAnimation(state.reduced ? nil : Yoin.effects) { here = 0 }
            task = Task {
                try? await Task.sleep(for: .milliseconds(Int((state.reduced ? 0 : 260) / LaunchConfig.animationSpeed)))
                if !Task.isCancelled { onGone() }
            }
            return
        }
        let seeking = turn.type == .seeking
        // Several found at once come one after another.
        let wait = seeking ? 0 : Double(index) * 0.09
        func go(_ spring: Animation, _ after: Double, _ change: () -> Void) {
            if state.reduced { change() } else { withAnimation(spring.delay(after / LaunchConfig.animationSpeed), change) }
        }
        go(Yoin.spatial, wait) { here = 1 }
        go(Yoin.spatialFast, seeking ? 0.09 : wait) { loader = seeking ? 1 : 0 }
        go(Yoin.spatialFast, wait + 0.06) { cover = turn.type == .song ? 1 : 0 }
        go(Yoin.spatial, wait + 0.11) { words = seeking ? 0 : 1 }
        go(Yoin.spatialFast, wait + 0.17) { plus = seeking ? 0 : 1 }
        if !seeking, UIAccessibility.isVoiceOverRunning {
            let said = switch row {
            case .song(let s): [s.title, s.line].filter { !$0.isEmpty }.joined(separator: ", ")
            case .words(let w): w.text
            case .seeking: ""
            }
            AccessibilityNotification.Announcement(said).post()
        }
    }

    private func songRow(_ song: AddRow.Song) -> some View {
        HStack(spacing: 0) {
            InboxFoundCover(kind: song.kind, palette: song.palette)
                .frame(width: 48, height: 48)
                .scaleEffect(max(cover, 0.001))
                .opacity(state.taken == song.key ? 0 : 1)
                .addFlightStart(state, song.key)
                .padding(.leading, 8)
            AddRowWords(title: song.title, line: song.line, shown: words)
                .padding(.leading, 16)
                .padding(.trailing, 8)
            AddPlusKey(title: song.title, added: song.added, shown: plus, onAdd: song.onAdd.map { add in { state.tap(add) } })
                .padding(.trailing, 8)
        }
    }

    private func wordsRow(_ said: AddRow.Words) -> some View {
        let content = HStack(spacing: 0) {
            if let icon = said.icon {
                AddIconView(icon).foregroundStyle(colors.scheme.onSurfaceVariant).padding(.trailing, 24)
            }
            Text(said.text)
                .yoinRole(Tokens.type.titleSmall)
                .foregroundStyle(colors.scheme.onSurface)
                .lineLimit(2)
                .minimumScaleFactor(0.8)
                .frame(maxWidth: .infinity, alignment: .leading)
            if let action = said.action {
                AddIconView(action).foregroundStyle(colors.scheme.primary)
            }
        }
        .padding(.horizontal, 16)
        .frame(maxHeight: .infinity)
        .opacity(addRamp(0.1, 0.9, words))
        .offset(x: (1 - words) * -16)
        return Group {
            if let tap = said.onClick {
                Button {
                    state.tap {
                        AddHaptics.tick()
                        tap()
                    }
                } label: { content.contentShape(.capsule) }
                    .buttonStyle(PressScale())
                    .accessibilityHint(said.actionLabel ?? "")
            } else {
                content
            }
        }
    }
}

/// A title over its line, coming in from the left behind its cover.
struct AddRowWords: View {
    var title: String
    var line: String
    var shown: CGFloat = 1
    @Environment(\.addColors) private var colors

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(title).yoinRole(Tokens.type.titleSmall).foregroundStyle(colors.scheme.onSurface).lineLimit(1)
            if !line.trimmingCharacters(in: .whitespaces).isEmpty {
                Text(line).yoinRole(Tokens.type.bodySmall).foregroundStyle(colors.scheme.onSurfaceVariant).lineLimit(1)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .opacity(addRamp(0.1, 0.9, shown))
        .offset(x: (1 - shown) * -16)
        .accessibilityElement(children: .combine)
    }
}

/// The plus of a found song; once it is in, a check on the primary colour.
struct AddPlusKey: View {
    var title: String
    var added: Bool
    var shown: CGFloat = 1
    var onAdd: (() -> Void)?
    @Environment(\.addColors) private var colors
    @State private var pop: CGFloat = 1

    var body: some View {
        let live = !added && onAdd != nil
        Button {
            AddHaptics.confirm()
            onAdd?()
        } label: {
            YoinIcon(added ? "check" : "add", size: 24)
                .contentTransition(.identity)
                .foregroundStyle(added ? colors.scheme.onPrimary : colors.onButton)
                .frame(width: 48, height: 48)
                .background(added ? colors.scheme.primary : colors.button, in: .circle)
                .animation(Yoin.slowEffects, value: added)
        }
        .buttonStyle(PressScale())
        .scaleEffect(max(shown * pop, 0.001))
        .allowsHitTesting(live)
        .accessibilityLabel(added ? "\(InboxCopy.sheetAdded), \(title)" : "\(InboxCopy.sheetAdd), \(title)")
        .accessibilityRemoveTraits(added ? .isButton : [])
        .onChange(of: added) {
            var now = Transaction()
            now.disablesAnimations = true
            withTransaction(now) { pop = 0.7 }
            withAnimation(Yoin.spatialFast) { pop = 1 }
        }
    }
}

/// The panel's field: [placeholder] while empty with [paste] at its end; with words, the round key that hands them on
/// (the keyboard's Done and a hardware Enter too).
struct AddField: View {
    var state: AddPanelState
    @Binding var text: String
    var placeholder: String
    var submitIcon: AddIcon
    var submitLabel: String
    var enabled: Bool
    var leading: AddIcon?
    var multiline = false
    var capitalization: TextInputAutocapitalization = .never
    var paste: AnyView?
    var focus: FocusState<Bool>.Binding
    var onSubmit: () -> Void

    @Environment(\.addColors) private var colors
    @Environment(\.dynamicTypeSize) private var typeSize

    private var filled: Bool { !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }

    var body: some View {
        let lines = multiline && typeSize < .accessibility1 ? 2 : 1
        AddFaded(state: state, alpha: { now in
            let m = now.moment
            return addRamp(0.4, 0.9, m.open) * (1 - addRamp(0, 0.3, m.shutter)) * (1 - addRamp(0, 0.3, m.hush)) * (1 - addRamp(0, 0.3, now.split))
        }) {
            HStack(spacing: 0) {
                if let leading {
                    AddIconView(leading).foregroundStyle(colors.scheme.onSurfaceVariant).padding(.leading, 20).padding(.trailing, 16)
                }
                TextField(placeholder, text: Binding(get: { text }, set: typed),
                          prompt: Text(placeholder).foregroundStyle(colors.scheme.onSurfaceVariant),
                          axis: multiline ? .vertical : .horizontal)
                    .lineLimit(lines)
                    .font(.gsf(Tokens.type.bodyLarge.size.cg))
                    .foregroundStyle(colors.scheme.onSurface)
                    .tint(colors.scheme.primary)
                    .focused(focus)
                    .textInputAutocapitalization(capitalization)
                    .autocorrectionDisabled(multiline)
                    .submitLabel(.done)
                    .onSubmit(onSubmit)
                    .accessibilityLabel(placeholder)
                    .accessibilityIdentifier("add-field")
                    .padding(.leading, leading == nil ? 24 : 0)
                    .padding(.trailing, 4)
                    .frame(maxHeight: .infinity)
                ZStack {
                    if let paste {
                        paste
                            .scaleEffect(filled ? 0.001 : 1)
                            .allowsHitTesting(!filled)
                            .accessibilityHidden(filled || !enabled)
                    }
                    AddRoundKey(icon: submitIcon, label: submitLabel, filled: true, onClick: onSubmit)
                        .scaleEffect(filled ? 1 : 0.001)
                        .allowsHitTesting(filled)
                        .accessibilityIdentifier("add-field-submit")
                        // Last, and by the field's own state too: an inner one outlives the outer one's.
                        .accessibilityHidden(!filled || !enabled)
                }
                .animation(state.reduced ? nil : Yoin.spatialFast, value: filled)
                .padding(.trailing, 8)
            }
        }
        .allowsHitTesting(enabled)
        .disabled(!enabled)
        .accessibilityElement(children: enabled ? .contain : .ignore)
        .accessibilityHidden(!enabled)
    }

    /// A field of more than one line gives its Return as a new line: that one, typed at the end, is Done.
    private func typed(_ next: String) {
        if multiline, next == text + "\n" { return onSubmit() }
        if next != text { text = next }
    }
}

/// A round 48 pt key; [filled] on the primary colour.
struct AddRoundKey: View {
    var icon: AddIcon
    var label: String
    var filled = false
    var onClick: () -> Void
    @Environment(\.addColors) private var colors

    var body: some View {
        Button(action: onClick) {
            AddIconView(icon)
                .foregroundStyle(filled ? colors.scheme.onPrimary : colors.scheme.onSurfaceVariant)
                .frame(width: 48, height: 48)
                .background(filled ? colors.scheme.primary : .clear, in: .circle)
                .contentShape(.circle)
        }
        .buttonStyle(PressScale())
        .accessibilityLabel(label)
    }
}

/// One of the bar's two halves: a capsule with an icon and a word, or a round key with an icon.
struct AddAction {
    var icon: AddIcon
    var label: String
    var onClick: () -> Void
}

/// The bar in two: [first] a capsule with its word on the primary colour, [second] a round key beside it, both drawn out
/// of the bar as it parts.
struct AddSplitBar: View {
    var state: AddPanelState
    var first: AddAction
    var second: AddAction?
    var enabled: Bool
    @State private var word: CGFloat = 128

    var body: some View {
        let part = state.now.split
        let width = state.frame?.bar.w ?? 0, full = max(state.places?.bar.w ?? width, 1)
        // Both draw in with the bar (back's preview), and neither leaves it.
        let share = min(width / full, 1)
        let room = max(full - (second == nil ? 0 : 72), 128)
        let fits = min(max(word, 128), room)
        let half = second == nil ? width : width / 2
        HStack(spacing: 8 * share * max(part, 0)) {
            AddHalf(state: state, action: first, wide: true, room: room, onWord: { word = $0 })
                .frame(width: max(addMix(half, fits * share, part), 0))
            if let second {
                AddHalf(state: state, action: second, wide: false, room: room)
                    .frame(width: max(addMix(half, 64 * share, part), 0))
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .opacity(part < 0.01 ? 0 : 1)
        .allowsHitTesting(enabled)
        .accessibilityHidden(!enabled)
    }
}

private struct AddHalf: View {
    var state: AddPanelState
    var action: AddAction
    var wide: Bool
    var room: CGFloat
    var onWord: (CGFloat) -> Void = { _ in }
    @Environment(\.addColors) private var colors
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var pressed = false

    var body: some View {
        let split = state.now.split
        let large = typeSize >= .accessibility1
        Button {
            state.tap {
                AddHaptics.tick()
                action.onClick()
            }
        } label: {
            (wide ? AddPanelColors.lerp(colors.button, colors.scheme.primary, split) : colors.button)
                .overlay {
                    HStack(spacing: large ? 4 : 8) {
                        AddIconView(action.icon)
                        if wide {
                            Text(action.label).yoinRole(Tokens.type.titleMedium).lineLimit(1).minimumScaleFactor(0.6)
                        }
                    }
                    .foregroundStyle(wide ? colors.scheme.onPrimary : colors.onButton)
                    .padding(.horizontal, wide ? (large ? 14 : 24) : 0)
                    // Its word laid out as it is at rest: never cut short in the moment the key swings under its size.
                    .frame(maxWidth: room)
                    .fixedSize()
                    .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { onWord($0) }
                    .opacity(addRamp(0.45, 0.95, split) * addRamp(0.35, 0.85, state.now.moment.open))
                }
                .clipShape(AddCorners(pressed ? 20 : 32))
                .contentShape(.capsule)
        }
        .buttonStyle(AddPressStyle { on in withAnimation(Yoin.spatialFast) { pressed = on } })
        .accessibilityLabel(action.label)
    }
}

/// What went wrong, or what has to be decided, in the stage: words, nothing else.
struct AddStageWords: View {
    var text: String
    var body_: String?
    var icon: AddIcon?
    @Environment(\.addColors) private var colors
    @State private var here: CGFloat = 0
    @State private var tall = false

    init(_ text: String, body: String? = nil, icon: AddIcon? = nil) {
        self.text = text
        body_ = body
        self.icon = icon
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 8) {
                if let icon { AddIconView(icon, size: 32).padding(.bottom, 4) }
                Text(text).yoinRole(Tokens.type.titleMedium)
                if let body_ { Text(body_).yoinRole(Tokens.type.bodyMedium).opacity(0.8) }
            }
            .foregroundStyle(colors.onButton)
            .multilineTextAlignment(.center)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: 320)
            .padding(24)
            .frame(maxWidth: .infinity)
        }
        .scrollBounceBehavior(.basedOnSize)
        .defaultScrollAnchor(.center, for: .alignment)
        .opacity(addRamp(0.05, 0.7, here))
        .offset(y: (1 - here) * 24)
        .onAppear { withAnimation(Yoin.spatial) { here = 1 } }
    }
}

extension View {
    /// Remembers where this is on screen under [key], for what flies off from it.
    func addFlightStart(_ state: AddPanelState, _ key: String, _ on: Bool = true) -> some View {
        onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { if on { state.setAnchor(key, $0) } }
            .onDisappear { if on { state.setAnchor(key, nil) } }
    }
}
