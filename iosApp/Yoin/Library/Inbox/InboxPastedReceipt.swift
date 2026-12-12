import SwiftUI

/// The "+" sheet after 粘贴链接 (Android `ShareToInboxSheetContent` with `inInbox`, YOI-63): what was kept — its cover,
/// title, artist and kind once read, the service's name and "Reading the link…" until then — and the receipt tile,
/// Saved to Inbox (or Already in your Inbox), with Will match later when the link couldn't be read. Then Open in
/// Yoin and Done. It reads the row live from the Inbox, so it follows the read as the row does.
///
/// Motion: the cover settles (a slight scale-up into place) as it arrives, and the tile's check pops in; with
/// Reduce Motion both only fade.
struct InboxPastedReceipt: View {
    @Environment(AppModel.self) private var model
    var pasted: InboxPasted
    var scheme: CoverScheme
    var reduceMotion: Bool
    var onOpen: () -> Void
    var onDone: () -> Void
    @State private var checked = false

    static let cover: CGFloat = 72

    var body: some View {
        let entry = InboxStore.shared.entry(pasted.entryId)
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 16) {
                cover(entry)
                VStack(alignment: .leading, spacing: 2) {
                    Text(Self.title(entry, link: pasted.link))
                        .yoinRole(Tokens.type.titleMedium)
                        .foregroundStyle(scheme.onSurface)
                        .lineLimit(2)
                        .contentTransition(.opacity)
                    if let subtitle = Self.subtitle(entry, reading: pasted.reading) {
                        Text(subtitle)
                            .yoinRole(Tokens.type.bodyMedium)
                            .foregroundStyle(scheme.onSurfaceVariant)
                            .lineLimit(1)
                            .contentTransition(.opacity)
                    }
                    Text(Self.kindLine(entry, link: pasted.link))
                        .yoinRole(Tokens.type.labelMedium)
                        .foregroundStyle(scheme.onSurfaceVariant.opacity(0.78))
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 8)
            .accessibilityElement(children: .combine)
            tile(entry)
                .padding(.horizontal, 16)
                .padding(.top, 8)
            buttons
                .padding(.horizontal, 16)
                .padding(.top, 12)
        }
        .animation(reduceMotion ? Yoin.effects : Yoin.spatial, value: entry)
        .animation(Yoin.effects, value: pasted.reading)
        .sensoryFeedback(.success, trigger: checked) { _, now in now }
        .onAppear {
            withAnimation(reduceMotion ? Yoin.effects : .spring(response: 0.35, dampingFraction: 0.55).delay(0.12)) {
                checked = true
            }
        }
    }

    // MARK: Words (pure, for tests)

    /// Its title once read; until then the service's link ("Spotify link").
    static func title(_ entry: InboxEntry?, link: OpenInLink?) -> String {
        if let entry, !entry.pending { return entry.title }
        let service = link?.service.displayName ?? NavidromeShares.service
        return InboxCopy.origin(.link, service: service).trimmingCharacters(in: .whitespaces)
    }

    /// "Reading the link…" while it is read, then the artist (nothing when there is none, or it couldn't be read).
    static func subtitle(_ entry: InboxEntry?, reading: Bool) -> String? {
        if reading { return InboxCopy.receiptReading }
        guard let entry, !entry.pending, !entry.artist.isEmpty else { return nil }
        return entry.artist
    }

    /// The kind (once known) and where the link is from: "Playlist · Spotify".
    static func kindLine(_ entry: InboxEntry?, link: OpenInLink?) -> String {
        // A Navidrome share (no music link, Inbox phase 2): its kind once read, and "Navidrome".
        guard let link else {
            let kind = entry.flatMap { $0.pending ? nil : kindWord($0.kind) }
            return [kind, NavidromeShares.service].compactMap { $0 }.joined(separator: " · ")
        }
        let known = (entry.map { !$0.pending } ?? false) || link.kind != .shortLink
        let kind = known ? (entry?.kind ?? ShareToInbox.kind(link.kind)).map(kindWord) : nil
        return [kind, link.service.displayName].compactMap { $0 }.joined(separator: " · ")
    }

    static func kindWord(_ kind: InboxKind) -> String {
        InboxCopy.kind(kind) ?? InboxCopy.songKind
    }

    // MARK: Pieces

    private func cover(_ entry: InboxEntry?) -> some View {
        let kind = entry?.kind ?? pasted.link.flatMap { ShareToInbox.kind($0.kind) } ?? .song
        let palette = entry.map { InboxCovers.palette($0, store: model.store, activeId: model.profiles.activeId) }
            ?? AppleMusicMapping.palette(nil, key: pasted.link?.key ?? pasted.entryId)
        let arrived = entry?.artworkUrl != nil || !pasted.reading
        return InboxCover(kind: kind, palette: palette, size: Self.cover, stroke: scheme.onSurface)
            .overlay {
                if pasted.reading {
                    ProgressView().tint(scheme.onSurface).transition(.opacity)
                }
            }
            .scaleEffect(arrived || reduceMotion ? 1 : 0.86)
            .accessibilityHidden(true)
    }

    /// The receipt: the Inbox tile with its badge; the check pops in once kept. The line says it will be matched
    /// later when the link couldn't be read ("Find it in Library › Inbox" goes without saying here).
    private func tile(_ entry: InboxEntry?) -> some View {
        let later = !pasted.reading && (entry?.pending ?? true)
        return HStack(spacing: 16) {
            YoinIcon("check", size: 26)
                .foregroundStyle(scheme.onSecondary)
                .scaleEffect(checked ? 1 : 0.4)
                .opacity(checked ? 1 : 0)
                .frame(width: 48, height: 48)
                .background(scheme.secondary, in: .rect(cornerRadius: 16, style: .continuous))
            VStack(alignment: .leading, spacing: 2) {
                Text(pasted.again ? InboxCopy.receiptAlready : InboxCopy.receiptSaved)
                    .yoinRole(Tokens.type.titleMedium)
                    .fontWeight(.semibold)
                if later {
                    Text(InboxCopy.matchLater)
                        .yoinRole(Tokens.type.bodySmall)
                        .opacity(0.78)
                        .transition(.opacity)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .foregroundStyle(scheme.onSecondaryContainer)
        .padding(16)
        .frame(minHeight: 80)
        .background(scheme.secondaryContainer, in: .rect(cornerRadius: 24, style: .continuous))
        .accessibilityElement(children: .combine)
    }

    private var buttons: some View {
        HStack(spacing: 8) {
            Button(action: onOpen) {
                HStack(spacing: 6) {
                    YoinIcon("launch", size: 18)
                    Text(InboxCopy.openInYoin).lineLimit(1)
                }
                .yoinRole(Tokens.type.labelLarge)
                .foregroundStyle(scheme.primary)
                .frame(maxWidth: .infinity, minHeight: 48)
                .overlay(Capsule().strokeBorder(scheme.outline, lineWidth: 1))
                .contentShape(.capsule)
            }
            .buttonStyle(PressScale())
            Button(action: onDone) {
                Text(InboxCopy.receiptDone)
                    .yoinRole(Tokens.type.labelLarge)
                    .lineLimit(1)
                    .foregroundStyle(scheme.onPrimary)
                    .frame(maxWidth: .infinity, minHeight: 48)
                    .background(scheme.primary, in: .capsule)
                    .contentShape(.capsule)
            }
            .buttonStyle(PressScale())
        }
    }
}
