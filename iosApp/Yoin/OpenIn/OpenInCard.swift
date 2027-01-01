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
/// The button says what its tap does (`OpenInPrompt.action`). A playlist or an artist is never searched: its menu has
/// only the accounts on its own service, and with none the button has no menu.
///
/// Until the link's title is read the card says "<service> link in clipboard" (or "Shared <service> link").
/// It leaves on its own after 12 s while its menu is closed (not while VoiceOver runs), and hides only during
/// the first-run landing so it stays visible over Home, Library, Detail, Now Playing, and Search.
struct OpenInCardLayer: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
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
                    .transition(reduceMotion ? .opacity
                        : .asymmetric(insertion: .move(edge: .bottom).combined(with: .scale(scale: 0.92)).combined(with: .opacity),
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

    /// 加入收件箱 on a link the Inbox can keep (Android OpenInCardInbox); nil draws the card without it.
    private func inboxAction(_ prompt: OpenInPrompt) -> OpenInCard.InboxAction? {
        let inbox = OpenInToInbox.shared
        let added = inbox.added.flatMap { $0.serial == prompt.serial ? $0 : nil }
        guard added != nil || inbox.canAdd(prompt) else { return nil }
        return OpenInCard.InboxAction(
            // A link kept before it could be read: "QQ Music link", as the Inbox lists it.
            added: added.map {
                $0.title.isEmpty ? InboxCopy.origin(.link, service: prompt.link?.serviceName)
                    : [$0.title, $0.artist].filter { !$0.isEmpty }.joined(separator: " · ")
            },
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

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var typeSize

    struct InboxAction {
        /// "title · artist" once kept: the card reads 已在收件箱 with an Undo.
        var added: String?
        var onAdd: () -> Void
        var onUndo: () -> Void
    }

    /// What the button says, from where its tap goes.
    private var actionLabel: String {
        switch prompt.action {
        case .open: String(localized: "Open")
        case .search: String(localized: "Search")
        case .outside: outsideLabel
        }
    }

    private var outsideLabel: String {
        guard case .external(let url) = prompt.way, let label = WebLinks.openInLabel(URL(string: url)) else {
            return String(localized: "Open in browser")
        }
        return label
    }

    /// The account in use, when it is one the link can be asked of: a playlist's or artist's menu is only the accounts
    /// on its own service.
    private var currentChoice: OpenInAccountChoice? {
        if let current = prompt.accounts.first(where: \.isCurrent) { return current }
        switch prompt.way {
        case .hit, .external: return nil
        case .routed, nil:
            return OpenInAccountChoice(
                profileId: prompt.target.profileId,
                displayName: prompt.target.profileName.isEmpty ? prompt.target.service.name : prompt.target.profileName,
                service: prompt.target.service,
                isCurrent: true,
                directOpen: prompt.target.isHit
            )
        }
    }

    private var otherChoices: [OpenInAccountChoice] {
        prompt.accounts.filter { $0.profileId != currentChoice?.profileId }
    }

    private var hasMenu: Bool { currentChoice != nil || !otherChoices.isEmpty }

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
                        // What was added scrolls rather than ending in "…" (YOI-71, Android InboxAddedCard).
                        MarqueeText.card(added, role: Tokens.type.bodyMedium, color: app.onSurfaceVariant)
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
                    // Option A eyebrow: source platform logo + "来自剪贴板 / 来自分享" + close.
                    HStack(spacing: 7) {
                        if let service = prompt.link?.service {
                            ServiceLogo(
                                service: service,
                                size: 15,
                                ink: ServiceLogos.ink(service, onSurface: app.onSurface, dark: colorScheme == .dark)
                            )
                        }
                        Text(prompt.fromShare ? String(localized: "Shared link") : String(localized: "From clipboard"))
                            .yoinRole(Tokens.type.labelMedium)
                            .foregroundStyle(app.onSurfaceVariant)
                            .lineLimit(1)
                        Spacer(minLength: 8)
                        dismissButton
                    }
                    // Unified 54pt artwork with smooth spring-fade reveal + high-contrast title/artist.
                    HStack(spacing: 12) {
                        cover
                        lines
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .contentTransition(.opacity)
                    }
                    // Option A dedicated bottom row: full-width Split Button + explicit tonal "加入收件箱".
                    let keys = typeSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 4))
                                                            : AnyLayout(HStackLayout(spacing: 8))
                    keys {
                        splitAcceptButton
                            .frame(maxWidth: .infinity)
                        if let inbox {
                            Button(action: inbox.onAdd) {
                                HStack(spacing: 6) {
                                    YoinIcon("watch_later", size: 17)
                                    Text(InboxCopy.cardAdd)
                                        .yoinRole(Tokens.type.labelLarge, weight: .semibold)
                                        .lineLimit(1)
                                        .fixedSize(horizontal: true, vertical: false)
                                }
                                .foregroundStyle(app.onSurface)
                                .padding(.horizontal, 12)
                                .frame(minHeight: 40)
                                .background(app.surfaceContainerHighest, in: .capsule)
                                .contentShape(.capsule)
                            }
                            .buttonStyle(PressScale())
                            .accessibilityLabel(InboxCopy.cardAdd)
                            .sensoryFeedback(.success, trigger: inbox.added != nil)
                        }
                    }
                }
            }
        }
        // Once kept, one even gap round the check (YOI-181).
        .padding(.leading, inbox?.added == nil ? 14 : 12)
        .padding(.trailing, 12)
        .padding(.top, inbox?.added == nil ? 10 : 12)
        .padding(.bottom, inbox?.added == nil ? 13 : 12)
        .background {
            if inbox?.added == nil && !prompt.noLink {
                OpenInCausticVeil(
                    pulseKey: prompt.serial,
                    loading: !prompt.paste && prompt.metadata == nil,
                    app: app
                )
            }
        }
        .clipShape(.rect(cornerRadius: 28, style: .continuous))
        // Tinted nearly opaque: the card holds words over whatever the shell scrolls under it.
        .yGlassEffect(.regular.tint(app.surfaceContainerHigh.opacity(0.9)), in: .rect(cornerRadius: 28, style: .continuous),
                      solid: app.surfaceContainerHigh)
        .accessibilityElement(children: .contain)
        .sensoryFeedback(.impact(weight: .light), trigger: prompt.serial)
    }

    private var dismissButton: some View {
        Button(action: onDismiss) {
            YoinIcon("close", size: 18)
                .foregroundStyle(app.onSurfaceVariant)
                .frame(width: 32, height: 32)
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
        VStack(alignment: .leading, spacing: 2) {
            if let title {
                // The song and its artist scroll rather than ending in "…" (YOI-71, Android OpenInCard).
                MarqueeText.card(title, role: Tokens.type.titleMedium, color: app.onSurface)
                if let artist {
                    MarqueeText.card(artist, role: Tokens.type.bodyMedium, color: app.onSurfaceVariant)
                }
            } else {
                Text(fallback)
                    .yoinRole(Tokens.type.titleMedium)
                    .foregroundStyle(app.onSurface)
                    .lineLimit(typeSize.isAccessibilitySize ? 3 : 1)
            }
        }
    }

    /// Unified 54pt artwork with smooth spring-scale + opacity reveal when loaded (never hard-cuts in).
    private var cover: some View {
        let round = prompt.link?.kind == .artist
        let shape = round ? AnyShape(.circle) : AnyShape(.rect(cornerRadius: Tokens.shape.THUMB.cg, style: .continuous))
        let artworkURL = prompt.metadata?.artworkUrl
        let loaded = artworkURL.flatMap { CoverArtwork.shared.image(CoverRef(url: $0)) }
        let hasArt = demoCover != nil || loaded != nil
        return ZStack {
            shape.fill(app.surfaceContainerHighest)
            YoinIcon(glyph, size: 22)
                .foregroundStyle(app.onSurfaceVariant)
                .opacity(hasArt ? 0 : 1)
            if let demoCover {
                CoverArt(palette: demoCover.palette, cornerRadius: 0, seed: demoCover.seed)
            } else if let loaded {
                Image(uiImage: loaded)
                    .resizable()
                    .scaledToFill()
                    .transition(reduceMotion ? .opacity : .opacity.combined(with: .scale(scale: 0.90)))
            }
        }
        .frame(width: 54, height: 54)
        .clipShape(shape)
        .animation(reduceMotion ? nil : .spring(response: 0.36, dampingFraction: 0.78), value: hasArt)
        .task(id: artworkURL) {
            if let artworkURL { await CoverArtwork.shared.load(CoverRef(url: artworkURL)) }
        }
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

    /// The Split Button; a plain pill when there is no account to pick.
    private var splitAcceptButton: some View {
        let inner: CGFloat = hasMenu ? 6 : 20
        let primaryShape = UnevenRoundedRectangle(
            cornerRadii: RectangleCornerRadii(topLeading: 20, bottomLeading: 20, bottomTrailing: inner, topTrailing: inner),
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
                HStack(spacing: 6) {
                    YoinIcon("launch", size: 17)
                    Text(actionLabel)
                        .yoinRole(Tokens.type.labelLarge, weight: .semibold)
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                        .contentTransition(.opacity)
                }
                .foregroundStyle(app.onPrimary)
                .padding(.horizontal, 12)
                .frame(maxWidth: .infinity, minHeight: 40)
                .background(app.primary, in: primaryShape)
                .frame(minHeight: 44)
                .contentShape(.rect)
            }
            .buttonStyle(.plain).pointerHighlight()
            .accessibilityLabel(prompt.action == .search ? String(localized: "Search on \(currentService)") : actionLabel)
            .demoTarget("openInAccept")

            if hasMenu {
                Button { menuOpen.toggle() } label: {
                    YoinIcon("chevron_down", size: 18)
                        .rotationEffect(.degrees(menuOpen ? 180 : 0))
                        .foregroundStyle(app.onPrimary)
                        .frame(width: 34)
                        .frame(minHeight: 40, maxHeight: .infinity)
                        .background(app.primary, in: trailingShape)
                        .frame(minWidth: 38, minHeight: 44)
                        .contentShape(.rect)
                }
                .buttonStyle(.plain).pointerHighlight()
                .accessibilityLabel(String(localized: "More account options"))
                .popover(isPresented: $menuOpen, arrowEdge: .bottom) {
                    accountMenu
                        .presentationCompactAdaptation(.popover)
                }
                .transition(.opacity)
            }
        }
        .fixedSize(horizontal: false, vertical: true)
        .animation(Yoin.effects, value: menuOpen)
    }

    private var accountMenu: some View {
        VStack(alignment: .leading, spacing: 4) {
            if let currentChoice {
                menuHeader(String(localized: "Current account"))
                accountMenuRow(currentChoice)
            }
            if !otherChoices.isEmpty {
                if currentChoice != nil { Divider().padding(.vertical, 4) }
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
