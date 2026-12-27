import SwiftUI

/// Library's 新建 as the panel (Android ui/newname/NewNamePanel.kt): the cover the name makes, over a field for the name.
/// iOS makes playlists only (no Blend), so there is no choice above the cover. The keyboard opens with the panel; Done,
/// Enter and the check create.
@MainActor @Observable
final class NewPlaylistModel {
    var open = false
    var name = ""

    func start() {
        name = ""
        open = true
    }
}

struct NewPlaylistPanel: View {
    var state: AddPanelState
    var model: NewPlaylistModel
    var onCreate: (String) -> Void
    @FocusState private var focused: Bool

    private func create() {
        let picked = model.name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !picked.isEmpty, model.open else { return }
        AddHaptics.confirm()
        focused = false
        model.open = false
        onCreate(picked)
    }

    var body: some View {
        @Bindable var model = model
        let title = String(localized: "New playlist")
        AddPanelFrame(
            state: state,
            title: title,
            spec: AddPanelSpec(open: model.open, layout: AddLayout(stage: .new, keys: [])),
            onClose: {
                focused = false
                model.open = false
            },
            bar: AnyView(
                AddField(state: state, text: $model.name, placeholder: title, submitIcon: .yoin("check"),
                         submitLabel: String(localized: "Create"), enabled: model.open, leading: .yoin("edit"),
                         capitalization: .sentences, focus: $focused, onSubmit: create)
                    .onAppear { focused = true }
            ),
            cover: AnyView(NewPlaylistCover(name: model.name))
        )
    }
}

/// The cover the name makes: Library's bare letter cover with its tinted shadow (Android sets it on the Ghostish shape).
private struct NewPlaylistCover: View {
    var name: String
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let letter = LetterCover.letter(name)
        let colors = LetterCover.colors(letter, scheme: LetterTheme.shared.scheme(dark: colorScheme == .dark))
        ZStack {
            LetterCoverFace(name: name)
                .id(letter)
                .transition(.scale(scale: 0.6).combined(with: .opacity))
        }
        .animation(Yoin.spatialFast, value: letter)
        .frame(width: 168, height: 168)
        .background(colors.face.animation(Yoin.effects, value: letter))
        .clipShape(.rect(cornerRadius: 20, style: .continuous))
        .shadow(color: colors.backdrop.opacity(0.5), radius: 12, y: 6)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}
