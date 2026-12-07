import SwiftUI
import UniformTypeIdentifiers

/// The clipboard / share card (Android OpenInCard): small, non-modal, at the bottom of the shell over the
/// bar, on glass like the shell's toasts. Three looks, kept visibly apart:
///
/// - **Paste** (iOS only): "Link in clipboard": the clipboard probably holds a web link, not read yet. The
///   system Paste button reads it without the "pasted from" banner; nothing is read before the tap. Pasted text
///   with no supported link turns the card into "No music link found" for a moment.
/// - **Hit** (default target account is on the link's service): cover, the service's name, title, artist, and
///   an Expressive Split Button ("Open") whose menu switches between all configured accounts.
/// - **Found** (default target account is on another service): text only, "title · artist", and the same Split
///   Button ("Search") with account switcher.
///
/// Until the link's title is read the card says "<service> link in clipboard" (or "Shared <service> link").
/// It leaves on its own after 12 s while its menu is closed (not while VoiceOver runs), and hides only during
/// the first-run landing so it stays visible over Home, Library, Detail, Now Playing, and Search.
struct OpenInCardLayer: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @State private var menuOpen = false

    private var coordinator: OpenInCoordinator { model.openIn }

    private var app: CoverScheme {
        model.isIdle ? .brand(dark: colorScheme == .dark) : CoverScheme(album: model.playback.album, dark: colorScheme == .dark)
    }

    private var covered: Bool { model.landing != nil }

    private var bottomPadding: CGFloat {
        (model.isPad || model.npExpanded || model.searchActive) ? 24 : 96
    }

    var body: some View {
        ZStack(alignment: .bottom) {
            if let prompt = coordinator.prompt, !covered {
                OpenInCard(prompt: prompt, app: app, currentService: prompt.target.service.name,
                           menuOpen: $menuOpen,
                           onAccept: { coordinator.accept() },
                           onAcceptProfile: { coordinator.acceptProfile($0) },
                           onPaste: { coordinator.pasted($0) },
                           onDismiss: { withAnimation(Yoin.spatial) { coordinator.dismiss() } },
                           inbox: inboxAction(prompt))
                    .frame(maxWidth: 420)
                    .padding(.horizontal, 16)
                    .padding(.bottom, bottomPadding)
                    .transition(.asymmetric(insertion: .move(edge: .bottom).combined(with: .scale(scale: 0.92)).combined(with: .opacity),
                                            removal: .move(edge: .bottom).combined(with: .opacity)))
                    .id(prompt.serial)
                    .onChange(of: prompt.serial) { _, _ in menuOpen = false }
                    // The countdown starts again when the card turns into its Inbox receipt.
                    .task(id: "\(prompt.serial)|\(menuOpen)|\(OpenInToInbox.shared.added?.serial == prompt.serial)") {
                        guard !menuOpen else { return }
                        try? await Task.sleep(for: .seconds(12))
                        guard !Task.isCancelled, !menuOpen, !UIAccessibility.isVoiceOverRunning,
                              coordinator.prompt?.serial == prompt.serial else { return }
                        withAnimation(Yoin.spatial) { coordinator.dismiss() }
                    }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
        .animation(Yoin.spatial, value: coordinator.prompt?.serial)
        .animation(Yoin.spatial, value: covered)
        .animation(Yoin.effects, value: coordinator.prompt)
    }

    /// 加入收件箱 on a song or album link (Android OpenInCardInbox); nil draws the card without it.
    private func inboxAction(_ prompt: OpenInPrompt) -> OpenInCard.InboxAction? {
        let inbox = OpenInToInbox.shared
        let added = inbox.added.flatMap { $0.serial == prompt.serial ? $0 : nil }
        guard added != nil || inbox.canAdd(prompt) else { return nil }
        return OpenInCard.InboxAction(
            added: added.map { [$0.title, $0.artist].filter { !$0.isEmpty }.joined(separator: " · ") },
            onAdd: { withAnimation(Yoin.spatial) { inbox.add(prompt, serviceName: prompt.link?.serviceName ?? "") } },
            onUndo: { withAnimation(Yoin.spatial) { inbox.undo(prompt.serial) } })
    }
}

struct OpenInCard: View {
    var prompt: OpenInPrompt
    var app: CoverScheme
    /// Target account's service: a found link's Search names it to VoiceOver ("Search on Subsonic").
    var currentService: String
    @Binding var menuOpen: Bool
    var onAccept: () -> Void
    var onAcceptProfile: (String) -> Void
    var onPaste: (String) -> Void
    var onDismiss: () -> Void
    /// The tip page's demo phone: the made-up album's cover, drawn where a real link's artwork loads.
    var demoCover: Album? = nil
    /// The Inbox's 加入收件箱 beside the Split Button, and the receipt the card turns into (Android #472).
    var inbox: InboxAction? = nil

    struct InboxAction {
        /// "title · artist" once kept: the card reads 已在收件箱 with an Undo.
        var added: String?
        var onAdd: () -> Void
        var onUndo: () -> Void
    }

    private var hit: Bool { prompt.target.isHit }

    private var currentChoice: OpenInAccountChoice {
        prompt.accounts.first(where: \.isCurrent)
            ?? OpenInAccountChoice(
                profileId: prompt.target.profileId,
                displayName: prompt.target.profileName.isEmpty ? prompt.target.service.name : prompt.target.profileName,
                service: prompt.target.service,
                isCurrent: true,
                directOpen: hit
            )
    }

    private var otherChoices: [OpenInAccountChoice] {
        prompt.accounts.filter { $0.profileId != currentChoice.profileId }
    }

    var body: some View {
        Group {
            if let added = inbox?.added {
                // Kept in the Inbox: the card turns into its receipt in place (same surface, same slot).
                HStack(spacing: 12) {
                    YoinIcon("check", size: 22)
                        .foregroundStyle(app.onPrimary)
                        .frame(width: 40, height: 40)
                        .background(app.primary, in: .circle)
                    VStack(alignment: .leading, spacing: 0) {
                        Text(InboxCopy.cardAdded).yoinRole(Tokens.type.titleSmall).foregroundStyle(app.onSurface)
                        Text(added).yoinRole(Tokens.type.bodyMedium).foregroundStyle(app.onSurfaceVariant).lineLimit(1)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    Button(InboxCopy.undo) { inbox?.onUndo() }
                        .font(.gsf(14, .medium))
                        .foregroundStyle(app.primary)
                        .padding(.horizontal, 8)
                    dismissButton
                }
                .accessibilityElement(children: .contain)
                .transition(.opacity)
            } else if prompt.paste || prompt.noLink {
                HStack(spacing: 12) {
                    // Before the tap: "Link in clipboard" and the system's Paste. After a paste with no music link in
                    // it: "No music link found", a moment, then the card goes (copy: Rebecca 2026-11-24).
                    linkMark
                    Text(prompt.noLink ? String(localized: "No music link found") : String(localized: "Link in clipboard"))
                        .yoinRole(Tokens.type.bodyLarge)
                        .foregroundStyle(app.onSurface)
                        .lineLimit(2)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .contentTransition(.opacity)
                        // VoiceOver hears it, as the card leaves on its own.
                        .onAppear {
                            if prompt.noLink { AccessibilityNotification.Announcement(String(localized: "No music link found")).post() }
                        }
                    if prompt.paste { pasteButton }
                    dismissButton
                }
            } else {
                VStack(alignment: .leading, spacing: 10) {
                    HStack(spacing: 12) {
                        if hit { cover } else { linkMark }
                        lines
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .contentTransition(.opacity)
                        dismissButton
                    }
                    HStack(spacing: 10) {
                        HStack(spacing: 6) {
                            YoinIcon(currentChoice.service.glyph, size: 15)
                                .foregroundStyle(app.onSurfaceVariant)
                                .accessibilityHidden(true)
                            let accountName = currentChoice.displayName.trimmingCharacters(in: .whitespacesAndNewlines)
                            let label = accountName.isEmpty ? currentChoice.service.name : accountName
                            let hint = hit ? String(localized: "Open") : String(localized: "Search")
                            Text("\(label) · \(hint)")
                                .yoinRole(Tokens.type.labelMedium)
                                .foregroundStyle(app.onSurfaceVariant)
                                .lineLimit(1)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        if let inbox {
                            Button(action: inbox.onAdd) {
                                YoinIcon("watch_later", size: 20)
                                    .foregroundStyle(app.primary)
                                    .frame(width: 40, height: 40)
                                    .background(app.surfaceContainerHighest, in: .circle)
                                    .contentShape(.circle)
                            }
                            .buttonStyle(PressScale())
                            .accessibilityLabel(InboxCopy.cardAdd)
                            .sensoryFeedback(.success, trigger: inbox.added != nil)
                        }
                        splitAcceptButton
                    }
                }
            }
        }
        .padding(.leading, 14)
        .padding(.trailing, 8)
        .padding(.vertical, 12)
        // Tinted nearly opaque: the card holds words over whatever the shell scrolls under it.
        .yGlassEffect(.regular.tint(app.surfaceContainerHigh.opacity(0.9)), in: .rect(cornerRadius: 28, style: .continuous),
                      solid: app.surfaceContainerHigh)
        .accessibilityElement(children: .contain)
        .sensoryFeedback(.impact(weight: .light), trigger: prompt.serial)
    }

    private var dismissButton: some View {
        Button(action: onDismiss) {
            YoinIcon("close", size: 20)
                .foregroundStyle(app.onSurfaceVariant)
                .frame(width: 40, height: 40)
                .contentShape(.circle)
        }
        .buttonStyle(.plain).pointerHighlight()
        .accessibilityLabel(String(localized: "Close"))
    }

    // MARK: Pieces

    private var serviceName: String { prompt.link?.serviceName ?? "" }

    private var title: String? { prompt.metadata?.title.flatMap { $0.isEmpty ? nil : $0 } }
    private var artist: String? { prompt.metadata?.artist.flatMap { $0.isEmpty ? nil : $0 } }
    private var fallback: String {
        prompt.fromShare
            ? String(localized: "Shared \(serviceName) link")
            : String(localized: "\(serviceName) link in clipboard")
    }

    @ViewBuilder
    private var lines: some View {
        if hit {
            VStack(alignment: .leading, spacing: 2) {
                Text(serviceName)
                    .yoinRole(Tokens.type.labelMedium)
                    .foregroundStyle(app.primary)
                    .lineLimit(1)
                Text(title ?? fallback)
                    .yoinRole(Tokens.type.titleMedium)
                    .foregroundStyle(app.onSurface)
                    .lineLimit(1)
                if title != nil, let artist {
                    Text(artist)
                        .yoinRole(Tokens.type.bodyMedium)
                        .foregroundStyle(app.onSurfaceVariant)
                        .lineLimit(1)
                }
            }
        } else {
            // Found: text only, "title · artist".
            Text(title.map { t in artist.map { "\(t) · \($0)" } ?? t } ?? fallback)
                .yoinRole(Tokens.type.bodyLarge)
                .foregroundStyle(app.onSurface)
                .lineLimit(2)
        }
    }

    /// A hit's cover (the item on the user's own service); an artist's is round.
    private var cover: some View {
        let round = prompt.link?.kind == .artist
        let shape = round ? AnyShape(.circle) : AnyShape(.rect(cornerRadius: Tokens.shape.THUMB.cg, style: .continuous))
        return ZStack {
            shape.fill(app.surfaceContainerHighest)
            YoinIcon(glyph, size: 24).foregroundStyle(app.onSurfaceVariant)
            if let demoCover {
                CoverArt(palette: demoCover.palette, cornerRadius: 0, seed: demoCover.seed)
            } else if let url = prompt.metadata?.artworkUrl {
                RemoteCover(ref: CoverRef(url: url), placeholder: .clear)
                    .transition(.opacity)
            }
        }
        .frame(width: 56, height: 56)
        .clipShape(shape)
        .accessibilityHidden(true)
    }

    private var glyph: String {
        switch prompt.link?.kind {
        case .artist: "artist"
        case .playlist: "playlist"
        case .track: "music_note"
        default: "album"
        }
    }

    /// A found link's lead (and the Paste card's): the link glyph, no cover.
    private var linkMark: some View {
        YoinIcon("link", size: 20)
            .foregroundStyle(app.onSurfaceVariant)
            .frame(width: 40, height: 40)
            .background(app.surfaceContainerHighest, in: .circle)
            .accessibilityHidden(true)
    }

    private var splitAcceptButton: some View {
        let primaryShape = UnevenRoundedRectangle(
            cornerRadii: RectangleCornerRadii(topLeading: 20, bottomLeading: 20, bottomTrailing: 6, topTrailing: 6),
            style: .continuous
        )
        let trailingShape = UnevenRoundedRectangle(
            cornerRadii: RectangleCornerRadii(
                topLeading: menuOpen ? 20 : 6,
                bottomLeading: menuOpen ? 20 : 6,
                bottomTrailing: 20,
                topTrailing: 20
            ),
            style: .continuous
        )
        return HStack(spacing: 2) {
            Button(action: onAccept) {
                Text(hit ? String(localized: "Open") : String(localized: "Search"))
                    .yoinRole(Tokens.type.labelLarge, weight: .semibold)
                    .foregroundStyle(app.onPrimary)
                    .padding(.horizontal, 16)
                    .frame(height: 40)
                    .background(app.primary, in: primaryShape)
                    .frame(minHeight: 44)
                    .contentShape(.rect)
            }
            .buttonStyle(.plain).pointerHighlight()
            .accessibilityLabel(hit ? Text(String(localized: "Open")) : Text(String(localized: "Search on \(currentService)")))
            .demoTarget("openInAccept")

            Button { menuOpen.toggle() } label: {
                YoinIcon("chevron_down", size: 18)
                    .rotationEffect(.degrees(menuOpen ? 180 : 0))
                    .foregroundStyle(app.onPrimary)
                    .frame(width: 40, height: 40)
                    .background(app.primary, in: trailingShape)
                    .frame(minWidth: 44, minHeight: 44)
                    .contentShape(.rect)
            }
            .buttonStyle(.plain).pointerHighlight()
            .accessibilityLabel(String(localized: "More account options"))
            .popover(isPresented: $menuOpen, arrowEdge: .bottom) {
                accountMenu
                    .presentationCompactAdaptation(.popover)
            }
        }
        .animation(Yoin.effects, value: menuOpen)
    }

    private var accountMenu: some View {
        VStack(alignment: .leading, spacing: 4) {
            menuHeader(String(localized: "Current account"))
            accountMenuRow(currentChoice)
            if !otherChoices.isEmpty {
                Divider().padding(.vertical, 4)
                menuHeader(String(localized: "Other accounts"))
                ForEach(otherChoices) { choice in
                    accountMenuRow(choice)
                }
            }
        }
        .padding(.vertical, 8)
        .frame(minWidth: 230)
    }

    private func menuHeader(_ title: String) -> some View {
        Text(title)
            .yoinRole(Tokens.type.labelMedium)
            .foregroundStyle(app.onSurfaceVariant)
            .padding(.horizontal, 16)
            .padding(.top, 4)
            .accessibilityAddTraits(.isHeader)
    }

    private func accountMenuRow(_ choice: OpenInAccountChoice) -> some View {
        Button {
            menuOpen = false
            onAcceptProfile(choice.profileId)
        } label: {
            HStack(spacing: 12) {
                YoinIcon(choice.service.glyph, size: 20)
                    .foregroundStyle(app.onSurface)
                Text(choice.displayName.isEmpty ? choice.service.name : choice.displayName)
                    .yoinRole(Tokens.type.titleMedium)
                    .foregroundStyle(app.onSurface)
                    .lineLimit(1)
                Spacer(minLength: 12)
                Text(choice.directOpen ? String(localized: "Open") : String(localized: "Search"))
                    .yoinRole(Tokens.type.labelMedium)
                    .foregroundStyle(choice.directOpen ? app.primary : app.onSurfaceVariant)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .contentShape(.rect)
        }
        .buttonStyle(.plain).pointerHighlight()
    }

    /// The system's Paste control: reads the clipboard on the user's tap, without the paste banner.
    private var pasteButton: some View {
        PasteButton(payloadType: PastedLink.self) { items in
            Task { @MainActor in
                // Nothing readable pasted counts as no music link.
                onPaste(items.first?.text ?? "")
            }
        }
        .buttonBorderShape(.capsule)
        .labelStyle(.titleAndIcon)
        .tint(app.primary)
    }
}

/// What Paste hands over: a URL (a link copied from Spotify or Apple Music) or text (a chat), as text.
struct PastedLink: Transferable {
    var text: String

    static var transferRepresentation: some TransferRepresentation {
        ProxyRepresentation(importing: { (url: URL) in PastedLink(text: url.absoluteString) })
        ProxyRepresentation(importing: { (text: String) in PastedLink(text: text) })
    }
}
