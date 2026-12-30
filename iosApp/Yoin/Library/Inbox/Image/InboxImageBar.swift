import SwiftUI

/// The page's bar, under the thumb (Android ImageBar): its keys (`InboxImageScreenState.keys`), the first the widest; the
/// field a new playlist's name is typed in, with the way back beside it; the turning shape while the picture is read.
struct InboxImageBar: View {
    var state: InboxImageScreenState
    var width: CGFloat
    /// The songs in Done that have fallen into it.
    var counted: Int
    /// It gives a little under one.
    var stirs: Bool
    var looks: ImageLooks
    var page: InboxImagePageModel

    static let height = ImageLook.barHeight
    private static let gap: CGFloat = 4

    @State private var sources = false

    var body: some View {
        let keys = state.keys
        let small = keys.isEmpty ? 0 : min(Self.height, (width - Self.gap * CGFloat(keys.count - 1)) / CGFloat(keys.count))
        ZStack {
            InboxSeekingShape(shown: state.busy && !state.gone, color: looks.scheme.primary).frame(width: 44, height: 44)
            HStack(spacing: Self.gap) {
                ForEach(Array(keys.enumerated()), id: \.element) { i, key in
                    let first = i == 0
                    KeyPlate(fill: filled(key) ? looks.scheme.primary : looks.quiet, first: first, last: i == keys.count - 1) { pressed in
                        BarKey(state: state, key: key, first: first, counted: counted, filled: filled(key), looks: looks, pressed: pressed) { press(key) }
                    }
                    .frame(width: first ? width - CGFloat(keys.count - 1) * (small + Self.gap) : small)
                    .scaleEffect(key == .done && stirs ? 0.96 : 1)
                    .popover(isPresented: Binding(get: { sources && key == .source }, set: { if !$0 { sources = false } })) {
                        ImageSources(state: state, looks: looks) { id in
                            page.chooseSource(id)
                            sources = false
                        }
                        .presentationCompactAdaptation(.popover)
                    }
                    .transition(.asymmetric(
                        insertion: .scale(scale: 0.6).combined(with: .opacity)
                            .animation(looks.springs.animation(looks.springs.place, delay: looks.springs.reduced ? 0 : 0.04 + 0.036 * Double(i))),
                        removal: .scale(scale: 0.6).combined(with: .opacity).animation(looks.springs.animation(looks.springs.close))))
                }
            }
            .frame(width: width, alignment: .leading)
            if state.mode == .playlists {
                BarField(canCreate: state.playlists?.canCreate == true, width: width, looks: looks, page: page)
                    .transition(.asymmetric(insertion: .identity, removal: .opacity.animation(looks.springs.animation(looks.springs.close))))
            }
        }
        .frame(width: width, height: Self.height)
        .animation(looks.springs.animation(looks.springs.place), value: keys)
        .animation(Yoin.effects, value: state.words?.query.isEmpty)
        .onChange(of: state.mode) { sources = false }
    }

    /// While words are chosen it is ↓ that is wanted most; Done once there are none.
    private func filled(_ key: ImageKey) -> Bool {
        key == .play || key == .done && state.words?.query.allSatisfy(\.isWhitespace) != false
    }

    private func press(_ key: ImageKey) {
        switch key {
        case .play: page.playAll()
        case .source:
            page.openSources()
            sources = true
        case .saveAll: page.saveAll()
        case .toPlaylist: page.openPlaylists()
        case .done: page.done()
        }
    }
}

private struct BarKey: View {
    var state: InboxImageScreenState
    var key: ImageKey
    var first: Bool
    var counted: Int
    var filled: Bool
    var looks: ImageLooks
    @Binding var pressed: Bool
    var action: () -> Void

    init(state: InboxImageScreenState, key: ImageKey, first: Bool, counted: Int, filled: Bool, looks: ImageLooks, pressed: Binding<Bool>,
         action: @escaping () -> Void) {
        (self.state, self.key, self.first, self.counted, self.filled, self.looks, self.action) = (state, key, first, counted, filled, looks, action)
        _pressed = pressed
    }

    private var plays: Bool { state.playing && state.fromHere }

    var body: some View {
        let scheme = looks.scheme
        let marked = key == .saveAll && state.allSaved || key == .toPlaylist && state.listed
        let ink = filled ? scheme.onPrimary : marked ? scheme.primary : scheme.onSurface
        Button {
            ImageFeel.tick()
            action()
        } label: {
            HStack(spacing: 8) {
                if key == .source, let account = state.account {
                    InboxAccountEmblem(profileId: account.id, provider: account.provider, ink: ink, ground: looks.quiet, size: 36)
                } else {
                    ImageTurningGlyph(icon: icon, tint: ink, size: 28)
                }
                if first, let word {
                    Text(word)
                        .yoinRole(Tokens.type.titleMedium)
                        .foregroundStyle(ink)
                        .lineLimit(2)
                        .contentTransition(looks.springs.reduced ? .opacity : .numericText(value: Double(counted)))
                        .animation(looks.springs.animation(looks.springs.quick), value: counted)
                }
            }
            .padding(.horizontal, first && word != nil ? 16 : 0)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .buttonStyle(ImagePressing(pressed: $pressed)).pointerHighlight()
        .disabled(key == .saveAll && state.allSaved)
        .accessibilityLabel(label)
        .accessibilityValue(key == .source ? state.account?.name ?? "" : key == .saveAll && state.allSaved ? InboxImageCopy.saved
            : key == .toPlaylist && state.listed ? InboxImageCopy.inList : "")
        .accessibilityIdentifier("inboxImageBar-\(key)")
    }

    private var icon: ImageIcon {
        switch key {
        case .play: .yoin(plays ? "pause_filled" : "play_filled")
        case .source: .yoin("person")
        case .saveAll: .yoin(state.allSaved ? "library_added" : "library_add")
        case .toPlaylist: .yoin(state.listed ? "check" : "playlist")
        case .done: .yoin("check")
        }
    }

    /// Said in words where there is room for them: as the first key.
    private var word: String? {
        switch key {
        case .play, .done: label
        case .source: state.account?.name
        default: nil
        }
    }

    private var label: String {
        switch key {
        case .play: plays ? InboxOriginalCopy.pause : InboxImageCopy.play
        case .source: InboxImageCopy.source
        case .saveAll: InboxImageCopy.saveAll
        case .toPlaylist: InboxImageCopy.addAll
        case .done: counted > 0 ? InboxImageCopy.doneWith(counted) : InboxImageCopy.done
        }
    }
}

/// The accounts, each with how many of the songs it has; it is asked as this opens.
private struct ImageSources: View {
    var state: InboxImageScreenState
    var looks: ImageLooks
    var onChoose: (String) -> Void

    var body: some View {
        ScrollView {
            VStack(spacing: 2) {
                ForEach(state.sources) { source in
                    let on = source.id == state.source
                    Button {
                        ImageFeel.tick()
                        onChoose(source.id)
                    } label: {
                        HStack(spacing: 12) {
                            InboxAccountEmblem(profileId: source.id, provider: source.account.provider, ink: looks.scheme.onSurface, ground: .clear, size: 40)
                            VStack(alignment: .leading, spacing: 0) {
                                Text(source.account.name).yoinRole(Tokens.type.titleSmall).foregroundStyle(looks.scheme.onSurface)
                                Text(InboxImageCopy.songs(source.songs))
                                    .yoinRole(Tokens.type.bodySmall)
                                    .foregroundStyle(looks.scheme.onSurfaceVariant)
                                    .contentTransition(.numericText(value: Double(source.songs)))
                                    .animation(looks.springs.animation(looks.springs.quick), value: source.songs)
                            }
                            .lineLimit(1)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            ZStack {
                                InboxSeekingShape(shown: source.asking, color: looks.scheme.primary).frame(width: 24, height: 24)
                                if on, !source.asking { YoinIcon("check", size: 24).foregroundStyle(looks.scheme.primary).transition(.scale(scale: 0.4).combined(with: .opacity)) }
                            }
                            .animation(Yoin.spatialFast, value: source.asking)
                            .frame(width: 24, height: 24)
                        }
                        .padding(.horizontal, 12)
                        .frame(minHeight: 56)
                        .background(on ? looks.quiet : .clear, in: .rect(cornerRadius: 20, style: .continuous))
                        .contentShape(.rect)
                    }
                    .buttonStyle(ImagePress(by: 0.03)).pointerHighlight()
                    .accessibilityElement(children: .combine)
                    .accessibilityAddTraits(on ? .isSelected : [])
                    .accessibilityIdentifier("inboxImageSource-\(source.id)")
                }
            }
            .padding(8)
        }
        .scrollBounceBehavior(.basedOnSize)
        .frame(width: 280)
        .frame(maxHeight: 400)
        .fixedSize(horizontal: false, vertical: true)
    }
}

/// The bar as a field, grown from its middle: a new playlist's name; and the round key back to the songs.
private struct BarField: View {
    var canCreate: Bool
    var width: CGFloat
    var looks: ImageLooks
    var page: InboxImagePageModel

    @State private var open: CGFloat = 0
    @State private var name = ""
    @FocusState private var focused: Bool

    var body: some View {
        let high = InboxImageBar.height
        let room = max(0, width - high - 8)
        let hint = String(localized: "New playlist")
        HStack(spacing: 8) {
            ZStack {
                if canCreate {
                    HStack(spacing: 0) {
                        YoinIcon("add", size: 24).foregroundStyle(looks.scheme.onSurfaceVariant).padding(.leading, 20)
                        TextField(hint, text: $name, prompt: Text(hint).foregroundStyle(looks.scheme.onSurfaceVariant))
                            .yoinRole(Tokens.type.bodyLarge)
                            .foregroundStyle(looks.scheme.onSurface)
                            .tint(looks.scheme.primary)
                            .submitLabel(.done)
                            .focused($focused)
                            .onSubmit(submit)
                            .padding(.leading, 12)
                            .frame(maxHeight: .infinity)
                            .accessibilityIdentifier("inboxImageNewList")
                        Button(action: submit) {
                            YoinIcon("check", size: 24).foregroundStyle(looks.scheme.onSurfaceVariant).frame(width: 48, height: 48).contentShape(.circle)
                        }
                        .buttonStyle(ImagePress())
                        .padding(.trailing, 8)
                        .accessibilityLabel(String(localized: "Create"))
                    }
                    .frame(width: room, height: high)
                    .opacity(imageStep(0.4, 0.9, open))
                    .frame(width: max(high, high + (room - high) * open))
                    .background(looks.scheme.surfaceContainerHighest)
                    .clipShape(.capsule)
                    .opacity(imageStep(0, 0.3, open))
                    .transition(.opacity)
                }
            }
            .frame(width: room, height: high)
            Button {
                ImageFeel.tick()
                page.showSongs()
            } label: {
                YoinIcon("close", size: 28).foregroundStyle(looks.scheme.onSurface).frame(width: high, height: high).background(looks.quiet, in: .circle)
            }
            .buttonStyle(ImagePress())
            .scaleEffect(0.4 + 0.6 * open)
            .opacity(imageStep(0.1, 0.7, open))
            .accessibilityLabel(InboxOriginalCopy.renameCancel)
            .accessibilityIdentifier("inboxImageListsClose")
        }
        .animation(looks.springs.animation(looks.springs.close), value: canCreate)
        .onAppear { withAnimation(looks.springs.animation(looks.springs.place)) { open = 1 } }
    }

    private func submit() {
        focused = false
        page.newPlaylist(name)
        name = ""
    }
}
