import SwiftUI

/// The servers or music libraries a Plex sign-in found, to choose one from (Android PlexChoices): on the setup page and in
/// the first-run landing. Shown only when there is more than one.
struct PlexChoices: View {
    var signIn: PlexSignIn
    var scheme: CoverScheme
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        switch signIn.state {
        case .pickServer(let servers, let problem):
            VStack(alignment: .leading, spacing: 12) {
                list(String(localized: "Choose a server"), servers.map { s in
                    Row(id: s.id, icon: LandingService.plex.glyph, title: s.name, note: s.owned ? nil : String(localized: "Shared with you"))
                }, pick: signIn.pickServer)
                if let problem {
                    Text(problem.text)
                        .yoinRole(Tokens.type.bodyMedium)
                        .foregroundStyle(scheme.error)
                        .padding(.horizontal, 8)
                }
                buttons(other: false)
            }
        case .pickLibrary(let libraries, let others):
            VStack(alignment: .leading, spacing: 12) {
                list(String(localized: "Choose a music library"), libraries.map { Row(id: $0.id, icon: "library", title: $0.title) },
                     pick: signIn.pickLibrary)
                buttons(other: others)
            }
        default: EmptyView()
        }
    }

    private struct Row: Identifiable {
        var id: String
        var icon: String
        var title: String
        var note: String?
    }

    private func list(_ title: String, _ rows: [Row], pick: @escaping (String) -> Void) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title)
                .yoinRole(Tokens.type.labelLarge)
                .foregroundStyle(scheme.primary)
                .padding(.horizontal, 8)
                .accessibilityAddTraits(.isHeader)
            VStack(spacing: 2) {
                ForEach(Array(rows.enumerated()), id: \.element.id) { i, row in
                    Button { pick(row.id) } label: {
                        HStack(spacing: 16) {
                            YoinIcon(row.icon, size: 22)
                                .foregroundStyle(scheme.onSecondaryContainer)
                                .frame(width: 40, height: 40)
                                .background(scheme.secondaryContainer, in: .circle)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(row.title)
                                    .yoinRole(Tokens.type.titleMedium)
                                    .foregroundStyle(scheme.onSurface)
                                if let note = row.note {
                                    Text(note)
                                        .yoinRole(Tokens.type.bodyMedium)
                                        .foregroundStyle(scheme.onSurfaceVariant)
                                }
                            }
                            Spacer(minLength: 8)
                            YoinIcon("chevron_right", size: 20).foregroundStyle(scheme.onSurfaceVariant)
                        }
                        .padding(.horizontal, 16)
                        .padding(.vertical, 14)
                        .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
                        .contentShape(.rect)
                    }
                    .buttonStyle(.plain).pointerHighlight()
                    .background(scheme.surfaceBright, in: CloudSyncView.segment(i, rows.count))
                }
            }
        }
    }

    /// Out of the sign-in, and back to the servers when there are more.
    private func buttons(other: Bool) -> some View {
        // One above the other when the text is too large for two in a row.
        let layout = typeSize.isAccessibilitySize ? AnyLayout(VStackLayout(spacing: 12)) : AnyLayout(HStackLayout(spacing: 12))
        return layout {
            button(String(localized: "Cancel"), signIn.cancel)
            if other { button(String(localized: "Other servers"), signIn.otherServers) }
        }
    }

    private func button(_ title: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .yoinRole(Tokens.type.labelLarge)
                .lineLimit(1)
                .minimumScaleFactor(0.85)
                .foregroundStyle(scheme.onSecondaryContainer)
                .padding(.horizontal, 12)
                .frame(maxWidth: .infinity, minHeight: 48)
                .background(scheme.secondaryContainer, in: .capsule)
                .contentShape(.capsule)
        }
        .buttonStyle(PressScale())
    }
}

enum PlexSignInTexts {
    /// What the button says while the sign-in runs; nil when it can be tapped.
    static func busy(_ state: PlexSignIn.State) -> String? {
        switch state {
        case .inBrowser: String(localized: "Finish signing in on the Plex page")
        case .opening, .connecting: String(localized: "Connecting…")
        default: nil
        }
    }
}
