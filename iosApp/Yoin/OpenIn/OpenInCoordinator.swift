import Foundation
import Observation

/// One account choice offered in the OpenIn prompt's Split Button menu (Android OpenInAccountChoice).
struct OpenInAccountChoice: Hashable, Sendable, Identifiable {
    var profileId: String
    var displayName: String
    var service: Profile.Service
    var isCurrent: Bool
    var directOpen: Bool

    var id: String { profileId }
}

/// The card at the bottom of the shell (Android OpenInPrompt). [paste]: the clipboard probably holds a web
/// link, not read yet; the card says "Link in clipboard" and offers the system Paste button. [noLink]: what was
/// pasted holds no supported music link; the card says so for a moment, then goes. Otherwise [link] as offered, then as followed
/// once a short link's target is known ([resolved]); [metadata] arrives a beat later, or never (the card shows
/// its plain line until then). A hit is drawn rich (cover, title, artist); a found link is text only ("title · artist").
/// [way] is where its button takes the link (`OpenInRouting.way`): what the button says ([action]) and what a tap does
/// both come from it. [accounts] lists the prompt's target account first, followed by other accounts; for a playlist or
/// an artist only those on its own service, so there may be none.
struct OpenInPrompt: Equatable, Sendable {
    var serial: Int
    var paste: Bool = false
    var noLink: Bool = false
    var link: OpenInLink?
    var target: OpenInTarget = .found(profileId: "", profileName: "", service: .subsonic)
    /// nil while there is no link.
    var way: OpenInWay?
    var metadata: MusicLinkMetadata?
    var resolved = true
    var accounts: [OpenInAccountChoice] = []
    var fromShare: Bool = false

    /// Listen for a song, Open for anything else (and for a short link whose target isn't known yet).
    var listens: Bool { link?.kind == .track }

    /// What the button does, and so what it says.
    var action: OpenInAction {
        switch way {
        case .hit: .open
        case .external: .outside
        case .routed, nil: target.isHit ? .open : .search
        }
    }
}

/// What the shell does next, from a share or a tapped card.
enum OpenInRequest: Equatable, Sendable {
    /// Open (or play) [link] on [profileId]'s account, switching to it first if another is in use.
    /// [metadata]: what was already read (an artist page's name before it loads).
    case openHit(OpenInLink, profileId: String, metadata: MusicLinkMetadata?)
    /// Open Search on [profileId]'s account with [query] (Catalog on Spotify/Apple Music, Library on Subsonic),
    /// carrying [metadata] so results can be ranked and pinned.
    case searchTarget(profileId: String, service: Profile.Service, query: String, metadata: MusicLinkMetadata? = nil, unresolvedLink: OpenInLink? = nil)
    /// Shared text that holds no music link: Library search with it.
    case searchLibrary(String)
    /// A playlist or artist nothing in Yoin opens (`OpenInWay.external`): open its URL in its app or browser.
    case openExternal(URL)
}

/// "Open in Yoin" (the share extension) and the clipboard card, behind one router (Android OpenInCoordinator):
/// a link goes to an account on its own service when the user has one (hit), else it is searched on the
/// account in use (found). Holds no clipboard text: only the parsed link.
@MainActor
@Observable
final class OpenInCoordinator {
    @ObservationIgnored private let _$observationRegistrar = StoreFirst()
    private(set) var prompt: OpenInPrompt?
    /// QA screenshots only (`-openInDemo share-confirm`): the share extension's confirmation over the app.
    var demoShareConfirm = false

    @ObservationIgnored var lookup: MusicLinkLookup = MusicLinkResolver()
    @ObservationIgnored var profiles: @MainActor () -> [Profile] = { [] }
    @ObservationIgnored var activeId: @MainActor () -> String? = { nil }
    /// The Magic links switches (`OpenInSettings.isServiceEnabled`): whether links from a service are read at
    /// all (all on by default). One that is off is left alone by the clipboard card and by the share.
    @ObservationIgnored var serviceEnabled: @MainActor (OpenInLink.Service) -> Bool = { _ in true }
    /// The shell's hand: set once it is up. Requests made before (a share that starts Yoin cold, the
    /// landing) wait for it.
    @ObservationIgnored var perform: (@MainActor (OpenInRequest) -> Void)? {
        didSet { flush() }
    }
    @ObservationIgnored private var pending: [OpenInRequest] = []
    @ObservationIgnored private var serial = 0
    @ObservationIgnored private var fillTask: Task<Void, Never>?
    @ObservationIgnored private var activeFill: FillSession?
    /// How long "No music link found" stays before the card goes (Rebecca 2026-11-24).
    @ObservationIgnored var noLinkHold: Duration = .milliseconds(2500)
    @ObservationIgnored private static let tapResolveWait: Duration = .milliseconds(2500)
    @ObservationIgnored private static let tapMetadataWait: Duration = .milliseconds(1500)

    private struct FillSession: Sendable {
        let serial: Int
        let resolve: Task<OpenInLink?, Never>
        let metadata: Task<MusicLinkMetadata?, Never>
    }

    /// The clipboard probably holds a web link: the card offers Paste.
    func offerPaste() {
        serial += 1
        fillTask?.cancel()
        prompt = OpenInPrompt(serial: serial, paste: true)
    }

    /// What the system Paste button gave. A supported link becomes the card proper; anything else says "No
    /// music link found" for a moment, then the card goes. So does a link from a service that is switched off:
    /// the user tapped Paste, so the card answers rather than vanishing (Android shows nothing, having read the
    /// clipboard unasked).
    func pasted(_ text: String) {
        guard let link = OpenInLink.findFirst(text), serviceEnabled(link.service) else {
            showNoLink()
            return
        }
        if !offer(link) { dismiss() }
    }

    private func showNoLink() {
        serial += 1
        let card = OpenInPrompt(serial: serial, noLink: true)
        prompt = card
        fillTask?.cancel()
        let hold = noLinkHold
        fillTask = Task { [weak self] in
            try? await Task.sleep(for: hold)
            guard !Task.isCancelled, let self, self.prompt?.serial == card.serial else { return }
            self.prompt = nil
        }
    }

    /// Show the card for [link]. False when there is no account to open or search it in (before the first
    /// one is added): nothing is shown.
    @discardableResult
    func offer(_ link: OpenInLink, fromShare: Bool = false) -> Bool {
        let accounts = profiles()
        guard let target = OpenInRouting.route(link, profiles: accounts, activeId: activeId()) else { return false }
        serial += 1
        let choices = Self.buildAccountChoices(link, profiles: accounts, currentProfileId: target.profileId)
        let card = OpenInPrompt(serial: serial, link: link, target: target,
                                way: OpenInRouting.way(link, profiles: accounts, activeId: target.profileId),
                                resolved: !link.needsRedirectResolution, accounts: choices, fromShare: fromShare)
        prompt = card
        fillTask?.cancel()
        activeFill = nil
        let lookup = self.lookup
        let resolveTask = Task<OpenInLink?, Never> { [weak self] in
            let resolved = await lookup.resolve(link)
            guard !Task.isCancelled, let self else { return nil }
            let effective = resolved ?? link
            let liveProfiles = self.profiles()
            self.update(card.serial) { current in
                let updatedTarget = OpenInRouting.route(effective, profiles: liveProfiles, activeId: current.target.profileId)
                    ?? current.target
                current.link = effective
                current.resolved = true
                current.target = updatedTarget
                current.way = OpenInRouting.way(effective, profiles: liveProfiles, activeId: updatedTarget.profileId)
                current.accounts = Self.buildAccountChoices(effective, profiles: liveProfiles, currentProfileId: updatedTarget.profileId)
            }
            return resolved
        }
        let metadataTask = Task<MusicLinkMetadata?, Never> { [weak self] in
            guard let resolved = await resolveTask.value, !Task.isCancelled else { return nil }
            let meta = await lookup.metadata(resolved)
            guard !Task.isCancelled, let self else { return meta }
            if let meta { self.update(card.serial) { $0.metadata = meta } }
            return meta
        }
        let session = FillSession(serial: card.serial, resolve: resolveTask, metadata: metadataTask)
        activeFill = session
        fillTask = Task {
            _ = await metadataTask.value
        }
        return true
    }

    private static func buildAccountChoices(_ link: OpenInLink, profiles: [Profile], currentProfileId: String) -> [OpenInAccountChoice] {
        let ordered = profiles.filter { $0.id == currentProfileId } + profiles.filter { $0.id != currentProfileId }
        return ordered.filter { OpenInRouting.takes(link, profile: $0) }.map { profile in
            let routed = OpenInRouting.routeToProfile(link, profile: profile)
            let name = profile.title.trimmingCharacters(in: .whitespacesAndNewlines)
            return OpenInAccountChoice(
                profileId: profile.id,
                displayName: name.isEmpty ? profile.service.name : name,
                service: profile.service,
                isCurrent: profile.id == currentProfileId,
                directOpen: routed.isHit
            )
        }
    }

    private func update(_ serial: Int, _ change: (inout OpenInPrompt) -> Void) {
        guard var p = prompt, p.serial == serial else { return }
        change(&p)
        prompt = p
    }

    /// Fills the card as it would be once read (QA screenshots).
    func show(_ card: OpenInPrompt) {
        cancelFill()
        prompt = card
    }

    /// Opens [link] through the card's routing without showing or replacing any card on screen (an Inbox entry or
    /// paste receipt): playlists/artists open on their own service or externally, songs/albums route normally.
    func open(_ link: OpenInLink, metadata: MusicLinkMetadata? = nil) {
        let accounts = profiles()
        let target = OpenInRouting.route(link, profiles: accounts, activeId: activeId())
            ?? .found(profileId: "", profileName: "", service: .subsonic)
        serial += 1
        let card = OpenInPrompt(
            serial: serial,
            link: link,
            target: target,
            way: OpenInRouting.way(link, profiles: accounts, activeId: activeId()),
            metadata: metadata,
            resolved: !link.needsRedirectResolution,
            fromShare: true
        )
        executePrompt(card: card, expectedProfileId: nil, fromCard: false)
    }

    /// The card's primary button: execute on the prompt's default account. The card goes either way.
    func accept() {
        guard let card = prompt else { return }
        executePrompt(card: card, expectedProfileId: nil, fromCard: true)
    }

    /// Execute the prompt against one explicit [profileId] from the Split Button menu.
    func acceptProfile(_ profileId: String) {
        guard let card = prompt else { return }
        executePrompt(card: card, expectedProfileId: profileId, fromCard: true)
    }

    private func cancelFill() {
        activeFill?.resolve.cancel()
        activeFill?.metadata.cancel()
        activeFill = nil
        fillTask?.cancel()
        fillTask = nil
    }

    private nonisolated static func awaitWithLimit<T: Sendable>(
        _ limit: Duration,
        _ operation: @escaping @Sendable () async -> T?
    ) async -> T? {
        await withTaskGroup(of: T?.self) { group in
            group.addTask { await operation() }
            group.addTask {
                try? await Task.sleep(for: limit)
                return nil
            }
            let first = await group.next() ?? nil
            group.cancelAll()
            return first
        }
    }

    private func executePrompt(card: OpenInPrompt, expectedProfileId: String?, fromCard: Bool) {
        guard let first = card.link else { return }
        let session = fromCard && activeFill?.serial == card.serial ? activeFill : nil
        let pendingFill = fromCard ? fillTask : nil
        if fromCard {
            prompt = nil
            activeFill = nil
            fillTask = nil
        }
        Task { [weak self] in
            guard let self else { return }
            let resolvedLink: OpenInLink?
            if card.resolved {
                resolvedLink = first
            } else if let session {
                resolvedLink = await Self.awaitWithLimit(Self.tapResolveWait) { await session.resolve.value }
            } else {
                let lookup = self.lookup
                resolvedLink = await Self.awaitWithLimit(Self.tapResolveWait) { @MainActor in
                    await lookup.resolve(first)
                }
            }
            guard let link = resolvedLink else {
                session?.resolve.cancel()
                session?.metadata.cancel()
                pendingFill?.cancel()
                let available = profiles()
                let fallback: OpenInTarget? = if let expectedProfileId {
                    available.first { $0.id == expectedProfileId }.map { OpenInRouting.routeToProfile(first, profile: $0) }
                } else {
                    OpenInRouting.route(first, profiles: available, activeId: card.target.profileId)
                        ?? OpenInRouting.route(first, profiles: available, activeId: activeId())
                }
                switch fallback {
                case .found(let profileId, _, let service):
                    send(.searchTarget(profileId: profileId, service: service, query: "", metadata: nil, unresolvedLink: first))
                case .hit, nil:
                    if case .found(let profileId, _, let service) = card.target,
                       available.contains(where: { $0.id == profileId }) {
                        send(.searchTarget(profileId: profileId, service: service, query: "", metadata: nil, unresolvedLink: first))
                    }
                }
                return
            }
            let available = profiles()
            let picked = available.first { $0.id == expectedProfileId }
            // Open (no account picked, or one picked while a short link hadn't yet turned out a playlist it can't open):
            // playlists and artists open on their own service's account or externally by their URL, never by searching
            // their name. The way the card said, unless its account is gone or the link was only followed now.
            if expectedProfileId == nil || picked.map({ !OpenInRouting.takes(link, profile: $0) }) == true {
                var said = card.resolved ? card.way : nil
                if case .hit(let target) = said, !available.contains(where: { $0.id == target.profileId }) { said = nil }
                switch said ?? OpenInRouting.way(link, profiles: available, activeId: activeId()) {
                case .routed:
                    break
                case .hit(let hitTarget):
                    session?.resolve.cancel()
                    session?.metadata.cancel()
                    pendingFill?.cancel()
                    send(.openHit(link, profileId: hitTarget.profileId, metadata: card.metadata))
                    return
                case .external(let urlString):
                    session?.resolve.cancel()
                    session?.metadata.cancel()
                    pendingFill?.cancel()
                    if let url = URL(string: urlString),
                       let scheme = url.scheme?.lowercased(),
                       scheme == "http" || scheme == "https" {
                        send(.openExternal(url))
                    }
                    return
                }
            }
            let target: OpenInTarget? = if expectedProfileId != nil {
                picked.map { OpenInRouting.routeToProfile(link, profile: $0) }
            } else {
                OpenInRouting.route(link, profiles: available, activeId: card.target.profileId)
                    ?? OpenInRouting.route(link, profiles: available, activeId: activeId())
            }
            guard let target else {
                session?.resolve.cancel()
                session?.metadata.cancel()
                pendingFill?.cancel()
                return
            }
            switch target {
            case .hit(let profileId, _, _):
                session?.resolve.cancel()
                session?.metadata.cancel()
                pendingFill?.cancel()
                send(.openHit(link, profileId: profileId, metadata: card.metadata))
            case .found(let profileId, _, let service):
                let metadata: MusicLinkMetadata? = if let cached = card.metadata {
                    cached
                } else if let session {
                    await Self.awaitWithLimit(Self.tapMetadataWait) { await session.metadata.value }
                } else {
                    await Self.awaitWithLimit(Self.tapMetadataWait) { @MainActor in
                        await self.lookup.metadata(link)
                    }
                }
                session?.resolve.cancel()
                session?.metadata.cancel()
                pendingFill?.cancel()
                let query = OpenInMatcher.searchKeyword(metadata)
                    ?? OpenInMatcher.offlineKeyword(for: link)
                    ?? ""
                send(.searchTarget(profileId: profileId, service: service, query: query, metadata: metadata,
                                   unresolvedLink: query.isEmpty ? link : nil))
            }
        }
    }

    func dismiss() {
        cancelFill()
        prompt = nil
    }

    /// Text shared to "Open in Yoin". When it holds a music link, shows the same prompt card with account
    /// switcher so the user can open or search in any configured account; other text (or a dead short link
    /// with surrounding text) opens Library search.
    func offerShared(_ text: String) {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        Task { [weak self] in
            guard let self else { return }
            let found = OpenInLink.findFirst(trimmed)
            // A service turned off: its link is left alone, as a link that led nowhere (the rest is searched).
            if let found, !serviceEnabled(found.service) {
                if let query = Self.searchQuery(trimmed, deadLink: found) { send(.searchLibrary(query)) }
                return
            }
            if let found {
                let resolved = found.needsRedirectResolution ? await lookup.resolve(found) : found
                if let resolved {
                    offer(resolved, fromShare: true)
                    return
                }
            }
            if let query = Self.searchQuery(trimmed, deadLink: found) { send(.searchLibrary(query)) }
        }
    }

    /// Library search with [text], minus a link that led nowhere; nil when only that link was shared.
    nonisolated static func searchQuery(_ text: String, deadLink: OpenInLink?) -> String? {
        var query = deadLink.map { text.replacingOccurrences(of: $0.url, with: " ") } ?? text
        query = query.split(whereSeparator: \.isWhitespace).joined(separator: " ")
        query = String(query.prefix(200))
        return query.isEmpty ? nil : query
    }

    private func send(_ request: OpenInRequest) {
        if let perform { perform(request) } else { pending.append(request) }
    }

    private func flush() {
        guard let perform, !pending.isEmpty else { return }
        let waiting = pending
        pending = []
        waiting.forEach(perform)
    }
}
