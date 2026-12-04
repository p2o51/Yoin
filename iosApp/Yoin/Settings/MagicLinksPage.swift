import SwiftUI

/*
 * Settings › Smart assist › Magic links & sharing (魔法链接与魔法分享; Android MusicLinksPage.kt, Carbon + Rebecca,
 * owner-approved 2026-11-24, under Smart assist since 2026-12-02; docs/open-in-yoin.md, docs/share-elsewhere.md).
 * The clipboard toggle on top, then each app whose links Yoin reads with its switch (all on by default;
 * `OpenInSettings.disabledServices`), then the friends' music apps that holding Share puts first, in the order
 * picked (`FriendsAppsStore`), then two read-only rows on how links reach Yoin.
 */
struct MagicLinksSettingsPage: View {
    private let settings = OpenInSettings.shared
    private let friends = FriendsAppsStore.shared

    var body: some View {
        SettingsPage(title: String(localized: "Magic links & sharing")) { app, row in
            MagicLinksPageBody(
                app: app, row: row,
                clipboard: Binding(get: { settings.clipboardDetectionEnabled },
                                   set: { on in withAnimation(Yoin.effects) { settings.setClipboardDetectionEnabled(on) } }),
                serviceEnabled: { service in
                    Binding(get: { settings.isServiceEnabled(service) },
                            set: { on in withAnimation(Yoin.effects) { settings.setServiceEnabled(service, on) } })
                },
                friends: friends.friendsApps,
                onToggleFriend: { service in
                    withAnimation(Yoin.effects) { MagicLinksSettingsPage.toggleFriend(service, in: friends) }
                })
        }
    }

    /// A tap on a friends' app row: picked last, or let go (the rest close up). Answered here, so the new-feature
    /// page has nothing left to ask (Android MusicLinksPageContent).
    static func toggleFriend(_ service: OpenInLink.Service, in store: FriendsAppsStore) {
        let now = store.friendsApps
        store.setFriendsApps(now.contains(service) ? now.filter { $0 != service } : now + [service])
        store.markPromptSeen()
    }
}

/// The page's groups on what it is given (Android MusicLinksPageBody): the stores' in Settings, the tip page's demo
/// phone's own there, so nothing a demo taps reaches the listener's settings.
struct MagicLinksPageBody: View {
    var app: CoverScheme
    var row: Color
    var clipboard: Binding<Bool>
    var serviceEnabled: (OpenInLink.Service) -> Binding<Bool>
    /// The friends' apps, in the order picked.
    var friends: [OpenInLink.Service]
    var onToggleFriend: (OpenInLink.Service) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 28) {
            AssistGroup(title: nil, app: app, row: row, rows: [
                AnyView(AssistSwitchRow(icon: "link", title: String(localized: "Detect music links in clipboard"),
                                        summary: String(localized: "Checks the clipboard only when you open Yoin. Only looks for music links; nothing else is uploaded or saved."),
                                        on: clipboard, app: app)),
            ])
            AssistGroup(title: String(localized: "Supported apps"), app: app, row: row,
                        rows: OpenInLink.Service.allCases.map { service in
                            AnyView(LinkServiceRow(service: service, app: app, on: serviceEnabled(service)))
                        },
                        note: String(localized: "Links from apps you turn off won't be detected from the clipboard or Open in Yoin."))
            AssistGroup(title: String(localized: "Your friends' music apps"), app: app, row: row,
                        rows: ShareElsewhereServices.order.map { service in
                            AnyView(FriendAppRow(service: service, rank: friends.firstIndex(of: service), app: app) {
                                onToggleFriend(service)
                            })
                        },
                        note: String(localized: "When you hold Share, these apps come first, in the order you picked them."))
            AssistGroup(title: nil, app: app, row: row, rows: [
                AnyView(AssistInfoRow(icon: "share", title: String(localized: "Open in Yoin"),
                                      body: String(localized: "Choose \"Open in Yoin\" from the share menu in other apps to send a song or link straight to Yoin."),
                                      app: app)),
                AnyView(AssistInfoRow(icon: "search", title: String(localized: "Open or search across services"),
                                      body: String(localized: "Links open or search in your current service by default. You can switch to another account from the card's menu."),
                                      app: app)),
            ])
        }
    }
}

/// An app's logo (or monogram) on a neutral circle, the same badge for every app, no brand colour (Android
/// LinkServiceBadge).
struct LinkServiceBadge: View {
    var service: OpenInLink.Service
    var app: CoverScheme

    var body: some View {
        ServiceLogo(service: service, size: 22, ink: app.onSurfaceVariant)
            .frame(width: 40, height: 40)
            .background(app.surfaceContainerHighest, in: .circle)
    }
}

/// An app whose links Yoin reads: its badge, its name, its switch (Android LinkServiceRow; the whole row
/// toggles, VoiceOver hears a switch).
private struct LinkServiceRow: View {
    var service: OpenInLink.Service
    var app: CoverScheme
    @Binding var on: Bool

    var body: some View {
        Toggle(isOn: $on) {
            HStack(spacing: 16) {
                LinkServiceBadge(service: service, app: app)
                Text(service.displayName).yoinRole(Tokens.type.bodyLarge).foregroundStyle(app.onSurface)
            }
        }
        .tint(app.primary)
        .padding(.horizontal, 16)
        .padding(.vertical, 14)
        .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
    }
}

/// A friends' app row (Android FriendAppRow): its badge, its name, and its place in the order (1, 2, …) once
/// picked; the whole row picks it or lets it go. A pick among several, not an on/off switch: VoiceOver hears it
/// selected, with its place as its value.
private struct FriendAppRow: View {
    var service: OpenInLink.Service
    /// Its place in the friends' apps, nil when not picked.
    var rank: Int?
    var app: CoverScheme
    var toggle: () -> Void

    var body: some View {
        Button(action: toggle) {
            HStack(spacing: 16) {
                LinkServiceBadge(service: service, app: app)
                Text(service.displayName).yoinRole(Tokens.type.bodyLarge).foregroundStyle(app.onSurface)
                Spacer(minLength: 16)
                ZStack {
                    Circle().strokeBorder(app.outline, lineWidth: 1.5).opacity(rank == nil ? 1 : 0)
                    Circle().fill(app.primary).opacity(rank == nil ? 0 : 1)
                    if let rank {
                        Text(verbatim: "\(rank + 1)")
                            .yoinRole(Tokens.type.labelMedium, weight: .bold)
                            .foregroundStyle(app.onPrimary)
                            .contentTransition(.numericText())
                    }
                }
                .frame(width: 26, height: 26)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 14)
            .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
            .contentShape(.rect)
        }
        .buttonStyle(.plain).pointerHighlight()
        .sensoryFeedback(.selection, trigger: rank)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(service.displayName)
        .accessibilityValue(rank.map { "\($0 + 1)" } ?? "")
        .accessibilityAddTraits(rank == nil ? .isButton : [.isButton, .isSelected])
        .demoTarget("friendApp-\(service.storageName)")
    }
}
