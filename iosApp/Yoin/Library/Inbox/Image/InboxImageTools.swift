import SwiftUI

/// How the keys under the picture lie: one row; or, where the type is too large for that, the second key under the first.
struct ImageToolsLook: Equatable {
    var key: CGFloat
    var stacked: Bool
    static let gap: CGFloat = 4
    var height: CGFloat { stacked ? 2 * key + Self.gap : key }
}

/// What ⋯ holds, and what of it needs the page.
@MainActor
struct ImageMenuDoes {
    var savePicture: () -> Void
    var sharePicture: () -> Void
    var addPictures: () -> Void
    var lens: () -> Void
}

/// The keys under the picture: 分词, Google Lens and ⋯ (Android ImageTools). While words are chosen the first is the field
/// they come into and the second ↓, which sends them to the list ([beside]: it, or Done that takes them in its place, is at
/// the end side, and so does the arrow point); while one song is put right, its words and the way back. The keys turn into
/// each other where they are, and ⋯ stays.
struct InboxImageTools: View {
    var state: InboxImageScreenState
    var width: CGFloat
    var look: ImageToolsLook
    var beside: Bool
    /// The system's Paste stands in the words' field: the list it would stand on is out of sight.
    var pastes = false
    var looks: ImageLooks
    var page: InboxImagePageModel
    var does: ImageMenuDoes

    @State private var typing = false
    @FocusState private var focused: Bool

    /// Google Lens has the longer name.
    private static let lensPart: CGFloat = 0.56

    /// How wide the second key is.
    static func second(_ mode: ImageMode, wordless: Bool, width: CGFloat, look: ImageToolsLook) -> CGFloat {
        if look.stacked { return width }
        let room = width - look.key - 2 * ImageToolsLook.gap
        switch mode {
        case .words: return look.key * 1.7
        case .fix: return look.key
        default: return wordless ? max(0, room - look.key) : room * lensPart
        }
    }

    /// How wide the field is, for what falls out of it.
    static func field(_ mode: ImageMode, wordless: Bool, width: CGFloat, look: ImageToolsLook) -> CGFloat {
        let end = width - look.key - ImageToolsLook.gap
        return max(0, look.stacked ? end : end - second(mode, wordless: wordless, width: width, look: look) - ImageToolsLook.gap)
    }

    var body: some View {
        let mode = state.mode
        let scheme = looks.scheme
        let words = state.words != nil
        let wordless = state.picture?.wordless != false
        let lead = state.leadingTool
        let full = !(state.words?.query.allSatisfy(\.isWhitespace) ?? true)
        let b = Self.second(mode, wordless: wordless, width: width, look: look)
        let a = Self.field(mode, wordless: wordless, width: width, look: look)
        let filled = mode == .words && full || lead == .lens
        ZStack(alignment: .topLeading) {
            KeyPlate(fill: words ? scheme.surfaceContainerHighest : lead == .words ? scheme.primary : looks.quiet, first: true, last: false) { pressed in
                ZStack {
                    if words {
                        ImageWordsField(state: state, pastes: pastes, page: page, looks: looks, focused: $focused).transition(.opacity)
                    } else {
                        ToolKey(icon: wordless ? .yoin("edit") : .words, word: wordless ? nil : InboxImageCopy.toolsWords,
                                label: wordless ? InboxImageCopy.typeName : InboxImageCopy.toolsWords,
                                ink: lead == .words ? scheme.onPrimary : scheme.onSurface, id: "words", pressed: pressed) {
                            typing = wordless
                            page.openWords()
                        }
                        .transition(.opacity)
                    }
                }
            }
            .frame(width: a, height: look.key)
            KeyPlate(fill: filled ? scheme.primary : looks.quiet, first: look.stacked, last: look.stacked) { pressed in
                ZStack {
                    let ink = filled ? scheme.onPrimary : scheme.onSurface
                    switch mode {
                    case .words:
                        ToolKey(icon: beside ? .next : .down, label: InboxImageCopy.addToList, ink: ink, id: "drop", pressed: pressed) { page.drop() }
                            .disabled(!full)
                            .transition(.opacity)
                    case .fix:
                        ToolKey(icon: .yoin("close"), label: InboxOriginalCopy.renameCancel, ink: ink, id: "cancel", pressed: pressed) { page.showSongs() }
                            .transition(.opacity)
                    default:
                        ToolKey(icon: .lens, word: InboxImageCopy.lens, label: InboxImageCopy.lens, ink: ink, id: "lens", pressed: pressed, action: does.lens)
                            .transition(.opacity)
                    }
                }
            }
            .frame(width: b, height: look.key)
            .offset(x: look.stacked ? 0 : a + ImageToolsLook.gap, y: look.stacked ? look.key + ImageToolsLook.gap : 0)
            KeyPlate(fill: looks.quiet, first: false, last: true) { _ in
                ImageMoreMenu(state: state, page: page, does: does) {
                    ImageGlyph(icon: .yoin("more_horizontal")).foregroundStyle(scheme.onSurface)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .contentShape(.rect)
                }
            }
            .frame(width: look.key, height: look.key)
            .offset(x: width - look.key)
        }
        .frame(width: width, height: look.height, alignment: .topLeading)
        .animation(looks.springs.animation(looks.springs.place), value: mode)
        .animation(looks.springs.animation(looks.springs.place), value: wordless)
        .animation(Yoin.effects, value: filled)
        .animation(Yoin.effects, value: lead)
        // A picture without words: the name is typed, so the field is ready for it.
        .onChange(of: words) { _, now in
            if now, typing { Task { focused = true } } else { focused = false }
            typing = false
        }
        // Another song's words: they are looked for already, and the keyboard would come up over what they find.
        .onChange(of: state.words?.target) { focused = false }
    }
}

/// A key's ground, its corners rounder while it is pressed; what is on it changes where it is.
struct KeyPlate<Content: View>: View {
    var fill: Color
    var first: Bool
    var last: Bool
    @ViewBuilder var content: (Binding<Bool>) -> Content
    @State private var pressed = false

    var body: some View {
        let shape = ImageKeyShape(first: first, last: last, press: pressed ? 1 : 0)
        content($pressed)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background { shape.fill(fill) }
            .clipShape(shape)
            .scaleEffect(pressed ? 0.97 : 1)
            .animation(Yoin.spatialFast, value: pressed)
    }
}

private struct ToolKey: View {
    var icon: ImageIcon
    var word: String?
    var label: String
    var ink: Color
    var id: String
    @Binding var pressed: Bool
    var action: () -> Void

    init(icon: ImageIcon, word: String? = nil, label: String, ink: Color, id: String, pressed: Binding<Bool>, action: @escaping () -> Void) {
        (self.icon, self.word, self.label, self.ink, self.id, self.action) = (icon, word, label, ink, id, action)
        _pressed = pressed
    }

    var body: some View {
        Button {
            ImageFeel.tick()
            action()
        } label: {
            HStack(spacing: 8) {
                ImageTurningGlyph(icon: icon, tint: ink)
                if let word { Text(word).yoinRole(Tokens.type.titleMedium).foregroundStyle(ink).lineLimit(1).minimumScaleFactor(0.8) }
            }
            .padding(.horizontal, 8)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .buttonStyle(ImagePressing(pressed: $pressed)).pointerHighlight()
        .accessibilityLabel(label)
        .accessibilityIdentifier("inboxImageTool-\(id)")
    }
}

/// The words chosen, or typed.
private struct ImageWordsField: View {
    var state: InboxImageScreenState
    var pastes: Bool
    var page: InboxImagePageModel
    var looks: ImageLooks
    @FocusState.Binding var focused: Bool

    var body: some View {
        let adding = state.mode == .words
        let query = state.words?.query ?? ""
        let clears = !pastes && adding && !query.allSatisfy(\.isWhitespace)
        HStack(spacing: 0) {
            TextField("", text: Binding(get: { state.words?.query ?? "" }, set: { page.setQuery($0) }))
                .yoinRole(Tokens.type.titleMedium)
                .foregroundStyle(looks.scheme.onSurface)
                .tint(looks.scheme.primary)
                .autocorrectionDisabled()
                .textInputAutocapitalization(.never)
                .submitLabel(adding ? .done : .search)
                .focused($focused)
                .onSubmit {
                    // One name after another can be typed: the keyboard stays.
                    guard adding else { return }
                    page.drop()
                    focused = true
                }
                .padding(.leading, 24)
                .padding(.trailing, clears || pastes ? 0 : 16)
                .frame(maxHeight: .infinity)
                .accessibilityLabel(InboxImageCopy.wordsChosen)
                .accessibilityIdentifier("inboxImageWords")
            if pastes {
                InboxPasteKey(tint: looks.scheme.onPrimary, ground: looks.scheme.primary, wordsOnly: true) { _, text in page.pasted(text ?? "") }
                    .frame(width: 48, height: 48)
                    .padding(.trailing, 4)
                    .transition(.scale(scale: 0.01))
            }
            if clears {
                Button { page.setQuery("") } label: {
                    YoinIcon("close", size: 20).foregroundStyle(looks.scheme.onSurfaceVariant).frame(width: 48, height: 48).contentShape(.circle)
                }
                .buttonStyle(ImagePress())
                .padding(.trailing, 4)
                .accessibilityLabel(InboxImageCopy.clearWords)
                .transition(.scale(scale: 0.01))
            }
        }
        .animation(looks.springs.animation(looks.springs.quick), value: clears)
        .animation(looks.springs.animation(looks.springs.quick), value: pastes)
    }
}

/// ⋯ (Android's panel out of the same key): what the page can do with the picture, or with the words chosen on it.
private struct ImageMoreMenu<Key: View>: View {
    var state: InboxImageScreenState
    var page: InboxImagePageModel
    var does: ImageMenuDoes
    @ViewBuilder var key: Key

    var body: some View {
        Menu {
            if let words = state.words {
                let some = !words.query.allSatisfy(\.isWhitespace)
                Toggle(isOn: Binding(get: { words.letters }, set: { page.byLetter($0) })) { Text(InboxImageCopy.byLetter) }
                Button { page.copy(words.query) } label: { item(InboxImageCopy.copyWords, "copy") }.disabled(!some)
                Button { page.google(words.query) } label: { item(InboxImageCopy.googleSearch, "search") }.disabled(!some)
                Section { out }
            } else {
                Section { out }
                Section {
                    Button { does.addPictures() } label: { item(InboxImageCopy.addPictures, "add") }
                    Button(role: .destructive) { page.takeOut() } label: { item(InboxImageCopy.takeOut, "delete") }
                }
                Section {
                    if let text = page.textHere { Button { page.copy(text) } label: { item(InboxImageCopy.copyText, "copy") } }
                    Button { page.reread() } label: { item(InboxImageCopy.reread, "refresh") }.disabled(state.picture?.working == true)
                    if state.picture.map({ $0.image.textState != .cleared && !$0.working }) == true {
                        Button { page.clearReading() } label: { item(InboxImageCopy.clear, "delete_sweep") }
                    }
                } footer: {
                    if state.textSent { Text(InboxImageCopy.privacyCloud) }
                }
            }
        } label: { key }
            .menuOrder(.fixed)
            .accessibilityLabel(InboxImageCopy.more)
            .accessibilityIdentifier("inboxImageMore")
    }

    @ViewBuilder private var out: some View {
        Button { does.savePicture() } label: { item(InboxImageCopy.savePicture, "download") }
        Button { does.sharePicture() } label: { item(InboxImageCopy.sharePicture, "share") }
    }

    private func item(_ text: String, _ icon: String) -> some View { Label { Text(text) } icon: { YoinIcon(icon) } }
}
