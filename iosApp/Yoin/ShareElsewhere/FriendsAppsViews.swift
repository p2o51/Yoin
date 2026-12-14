import SwiftUI

/*
 * "What do your friends listen on?" (owner 2026-12-02, 0.6.4; Android ui/shareelsewhere/FriendsApps.kt): the
 * landing's Friends step and the one-time new-feature page after the update pick the same thing as Settings ›
 * Smart assist › Magic links & sharing, the apps Share elsewhere puts first. The parts here are shared by the two
 * pages: both directions of 魔法链接与魔法分享, the friends' apps chips under the second.
 */

/// A service's name on a narrow chip or tile: "NetEase Cloud Music" would be cut, so it says "NetEase Music"
/// (Android ShareElsewhereParts.serviceName).
func shareServiceName(_ service: OpenInLink.Service) -> String {
    service == .netEaseMusic
        ? String(localized: "NetEase Music")
        : service.displayName
}

/// The service's logo (or monogram) on a faint wash of its colour: the one place its brand shows (Android
/// ShareElsewhereParts.ServiceBadge).
struct ServiceBadge: View {
    var service: OpenInLink.Service
    var scheme: CoverScheme
    var size: CGFloat = 28
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let ink = ServiceLogos.ink(service, onSurface: scheme.onSurface, dark: colorScheme == .dark)
        ServiceLogo(service: service, size: size * 0.55, ink: ink)
            .frame(width: size, height: size)
            .background(ink.opacity(0.16), in: .circle)
    }
}

/// Every app Share elsewhere can find a link on, as multi-select chips with their logos; picks keep their order
/// (Android FriendsAppsChips).
struct FriendsAppsChips: View {
    var selected: [OpenInLink.Service]
    var scheme: CoverScheme
    var onToggle: (OpenInLink.Service) -> Void

    var body: some View {
        SyncMetaFlow(spacing: 8, lineSpacing: 8) {
            ForEach(ShareElsewhereServices.order, id: \.self) { service in
                FriendAppChip(service: service, selected: selected.contains(service), scheme: scheme) {
                    onToggle(service)
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

private struct FriendAppChip: View {
    var service: OpenInLink.Service
    var selected: Bool
    var scheme: CoverScheme
    var onTap: () -> Void

    var body: some View {
        Button(action: onTap) {
            HStack(spacing: 8) {
                ServiceBadge(service: service, scheme: scheme, size: 30)
                Text(shareServiceName(service))
                    .yoinRole(Tokens.type.labelLarge)
                    .foregroundStyle(selected ? scheme.onSecondaryContainer : scheme.onSurface)
                    .lineLimit(1)
                if selected {
                    YoinIcon("check", size: 16)
                        .foregroundStyle(scheme.onSecondaryContainer)
                        .transition(.scale(scale: 0.01, anchor: .leading).combined(with: .opacity))
                }
            }
            .padding(.leading, 6)
            .padding(.trailing, 14)
            .padding(.vertical, 6)
            .background(selected ? scheme.secondaryContainer : scheme.surfaceContainerHigh, in: .capsule)
            .overlay { Capsule().strokeBorder(scheme.outlineVariant, lineWidth: 1).opacity(selected ? 0 : 1) }
            .contentShape(.capsule)
            .animation(Yoin.effects, value: selected)
        }
        .buttonStyle(PressScale())
        .pointerHighlight()
        .sensoryFeedback(.selection, trigger: selected)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(service.displayName)
        .accessibilityAddTraits(selected ? [.isButton, .isSelected] : .isButton)
        .demoTarget("friendChip-\(service.storageName)")
    }
}

/// The feature in one picture: a Share button held (a press ring breathing around the finger), then the panel's
/// tiles with the friends' apps first. [apps]: what to show on the tiles (the picks, or two examples). Android
/// HoldShareIllustration; Reduce Motion: the ring rests.
struct HoldShareIllustration: View {
    var apps: [OpenInLink.Service]
    var scheme: CoverScheme
    var container: Color
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.colorScheme) private var colorScheme

    /// Android: a 1400 ms tween (FastOutSlowIn), restarting.
    static let ringPeriod: Double = 1.4

    var body: some View {
        let shown = Array((apps.isEmpty ? [.qqMusic, .appleMusic] : apps).prefix(3))
        HStack(spacing: 14) {
            heldButton
            YoinIcon("chevron_right", size: 20).foregroundStyle(scheme.onSurfaceVariant)
            VStack(spacing: 6) {
                ForEach(Array(shown.enumerated()), id: \.element) { i, service in
                    HStack(spacing: 8) {
                        ServiceBadge(service: service, scheme: scheme, size: 22)
                        Text(shareServiceName(service))
                            .yoinRole(Tokens.type.labelMedium)
                            .foregroundStyle(scheme.onSurface)
                            .lineLimit(1)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        YoinIcon("share", size: 10)
                            .foregroundStyle(scheme.onPrimary)
                            .frame(width: 18, height: 18)
                            .background(scheme.primary, in: .circle)
                    }
                    .padding(.horizontal, 8)
                    .padding(.vertical, 6)
                    .background(i == 0 ? wash(service) : scheme.surfaceContainerLow, in: .rect(cornerRadius: 12))
                }
            }
            .frame(maxWidth: .infinity)
            .animation(Yoin.spatial, value: shown)
        }
        .padding(14)
        .frame(maxWidth: .infinity)
        .background(container, in: .rect(cornerRadius: 20))
        .accessibilityHidden(true)
    }

    private var heldButton: some View {
        ZStack {
            if reduceMotion {
                ring(0.6)
            } else {
                TimelineView(.animation) { context in
                    let t = context.date.timeIntervalSinceReferenceDate
                    let linear = t.truncatingRemainder(dividingBy: Self.ringPeriod) / Self.ringPeriod
                    ring(UnitCurve.easeInOut.value(at: linear))
                }
            }
            YoinIcon("share", size: 20)
                .foregroundStyle(scheme.onPrimary)
                .frame(width: 44, height: 44)
                .background(scheme.primary, in: .circle)
        }
        .frame(width: 64, height: 64)
    }

    private func ring(_ p: Double) -> some View {
        Circle()
            .fill(scheme.primary.opacity(0.35))
            .frame(width: 64, height: 64)
            .scaleEffect(0.7 + 0.3 * p)
            .opacity(1 - p)
    }

    /// A faint wash of the brand colour over the tile (Android serviceWash, 0.16).
    private func wash(_ service: OpenInLink.Service) -> Color {
        let ink = ServiceLogos.ink(service, onSurface: scheme.onSurface, dark: colorScheme == .dark)
        return scheme.surfaceContainerLow.mix(with: ink, by: 0.16)
    }
}

/// A link coming in, in one picture: a chat message holding a friend's link, then Yoin's card for it (the
/// clipboard card) with its Open in Yoin button (Android ReceiveLinkIllustration). The share menu's entry is Save to
/// Inbox since #493 (iOS #522), which the text beside it names.
struct ReceiveLinkIllustration: View {
    var scheme: CoverScheme
    var container: Color

    var body: some View {
        HStack(spacing: 10) {
            // The friend's message: a link, with its app's logo.
            HStack(spacing: 6) {
                ServiceBadge(service: .spotify, scheme: scheme, size: 22)
                Text(verbatim: "open.spotify.com/track/…") // a link, the same in every language
                    .yoinRole(Tokens.type.labelSmall)
                    .foregroundStyle(scheme.primary)
                    .lineLimit(1)
                    .truncationMode(.tail)
            }
            .padding(10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(scheme.surfaceContainerLowest,
                        in: UnevenRoundedRectangle(topLeadingRadius: 16, bottomLeadingRadius: 4,
                                                   bottomTrailingRadius: 16, topTrailingRadius: 16))
            YoinIcon("chevron_right", size: 18).foregroundStyle(scheme.onSurfaceVariant)
            // Yoin's card for it.
            VStack(spacing: 6) {
                HStack(spacing: 6) {
                    YoinIcon("music_note", size: 13)
                        .foregroundStyle(scheme.onTertiaryContainer)
                        .frame(width: 22, height: 22)
                        .background(scheme.tertiaryContainer, in: .rect(cornerRadius: 6))
                    VStack(alignment: .leading, spacing: 3) {
                        Capsule().fill(scheme.onSurface.opacity(0.55)).frame(width: 46, height: 5)
                        Capsule().fill(scheme.onSurface.opacity(0.3)).frame(width: 30, height: 4)
                    }
                    Spacer(minLength: 0)
                }
                Text("Open in Yoin")
                    .yoinRole(Tokens.type.labelSmall)
                    .foregroundStyle(scheme.onPrimary)
                    .lineLimit(1)
                    .padding(.vertical, 4)
                    .frame(maxWidth: .infinity)
                    .background(scheme.primary, in: .capsule)
            }
            .padding(8)
            .frame(maxWidth: .infinity)
            .background(scheme.surfaceContainerLowest, in: .rect(cornerRadius: 16))
        }
        .padding(14)
        .frame(maxWidth: .infinity)
        .background(container, in: .rect(cornerRadius: 20))
        .accessibilityHidden(true)
    }
}

/// 魔法链接与魔法分享 in two directions, one page (Android MagicTwoWays): (1) links you get open in Yoin, (2) links
/// you send go out as your friends' apps' links, with the friends' apps question attached to (2) (its chips are the
/// page's action). [question]: show the question above the chips (the landing asks it in the mascot's bubble).
struct MagicTwoWays: View {
    var friends: [OpenInLink.Service]
    var scheme: CoverScheme
    var question = true
    var container: Color? = nil
    var onToggle: (OpenInLink.Service) -> Void

    var body: some View {
        let outer = container ?? scheme.surfaceContainer
        // The pictures sit one step up from their section.
        let inner = outer == scheme.surfaceContainerHigh ? scheme.surfaceContainerHighest : scheme.surfaceContainerHigh
        VStack(spacing: 12) {
            WaySection(container: outer, icon: "link", scheme: scheme,
                       label: String(localized: "Links you get"),
                       text: String(localized: "Spotify, Apple Music, QQ Music, NetEase or TIDAL links from friends play in Yoin: copy one and open Yoin, or pick Save to Inbox in the share menu.")) {
                ReceiveLinkIllustration(scheme: scheme, container: inner)
            }
            WaySection(container: outer, icon: "share", scheme: scheme,
                       label: String(localized: "Links you send"),
                       text: String(localized: "Hold Share to send a link that opens in your friend's app.")) {
                HoldShareIllustration(apps: friends, scheme: scheme, container: inner)
                if question {
                    Text("What do your friends listen on?")
                        .yoinRole(Tokens.type.titleMedium, weight: .semibold)
                        .foregroundStyle(scheme.onSurface)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.top, 6)
                        .accessibilityAddTraits(.isHeader)
                }
                FriendsAppsChips(selected: friends, scheme: scheme, onToggle: onToggle)
                    .padding(.top, question ? 0 : 4)
            }
        }
        .frame(maxWidth: .infinity)
    }
}

/// One direction: its symbol and label, one plain line, then its picture (and, for sending, the question).
private struct WaySection<Content: View>: View {
    var container: Color
    var icon: String
    var scheme: CoverScheme
    var label: String
    var text: String
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 10) {
                YoinIcon(icon, size: 16)
                    .foregroundStyle(scheme.onPrimaryContainer)
                    .frame(width: 28, height: 28)
                    .background(scheme.primaryContainer, in: .circle)
                Text(label)
                    .yoinRole(Tokens.type.titleSmall, weight: .semibold)
                    .foregroundStyle(scheme.onSurface)
                    .accessibilityAddTraits(.isHeader)
            }
            Text(text)
                .yoinRole(Tokens.type.bodyMedium)
                .lineSpacing(YoinType.lineSpacing(Tokens.type.bodyMedium))
                .foregroundStyle(scheme.onSurfaceVariant)
                .fixedSize(horizontal: false, vertical: true)
            content
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(container, in: .rect(cornerRadius: 24))
    }
}
