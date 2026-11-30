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
/// [accounts] lists the prompt's target account first, followed by other accounts.
struct OpenInPrompt: Equatable, Sendable {
    var serial: Int
    var paste: Bool = false
    var noLink: Bool = false
    var link: OpenInLink?
    var target: OpenInTarget = .found(profileId: "", profileName: "", service: .subsonic)
    var metadata: MusicLinkMetadata?
    var resolved = true
    var accounts: [OpenInAccountChoice] = []
    var fromShare: Bool = false

    /// Listen for a song, Open for anything else (and for a short link whose target isn't known yet).
    var listens: Bool { link?.kind == .track }
}

/// What the shell does next, from a share or a tapped card.
enum OpenInRequest: Equatable, Sendable {
    /// Open (or play) [link] on [profileId]'s account, switching to it first if another is in use.
    /// [metadata]: what was already read (an artist page's name before it loads).
    case openHit(OpenInLink, profileId: String, metadata: MusicLinkMetadata?)
    /// Open Search on [profileId]'s account with [query] (Catalog on Spotify/Apple Music, Library on Subsonic).
    case searchTarget(profileId: String, service: Profile.Service, query: String)
    /// Shared text that holds no music link: Library search with it.
    case searchLibrary(String)
}

/// "Open in Yoin" (the share extension) and the clipboard card, behind one router (Android OpenInCoordinator):
/// a link goes to an account on its own service when the user has one (hit), else it is searched on the
/// account in use (found). Holds no clipboard text: only the parsed link.
@MainActor
@Observable
final class OpenInCoordinator {
    private(set) var prompt: OpenInPrompt?
    /// QA screenshots only (`-openInDemo share-confirm`): the share extension's confirmation over the app.
    var demoShareConfirm = false

    @ObservationIgnored var lookup: MusicLinkLookup = MusicLinkResolver()
    @ObservationIgnored var profiles: @MainActor () -> [Profile] = { [] }
    @ObservationIgnored var activeId: @MainActor () -> String? = { nil }
    /// The shell's hand: set once it is up. Requests made before (a share that starts Yoin cold, the
    /// landing) wait for it.
    @ObservationIgnored var perform: (@MainActor (OpenInRequest) -> Void)? {
        didSet { flush() }
    }
    @ObservationIgnored private var pending: [OpenInRequest] = []
    @ObservationIgnored private var serial = 0
    @ObservationIgnored private var fillTask: Task<Void, Never>?
    /// How long "No music link found" stays before the card goes (Rebecca 2026-11-24).
    @ObservationIgnored var noLinkHold: Duration = .milliseconds(2500)

    /// The clipboard probably holds a web link: the card offers Paste.
    func offerPaste() {
        serial += 1
        fillTask?.cancel()
        prompt = OpenInPrompt(serial: serial, paste: true)
    }

    /// What the system Paste button gave. A supported link becomes the card proper; anything else says "No
    /// music link found" for a moment, then the card goes.
    func pasted(_ text: String) {
        guard let link = OpenInLink.findFirst(text) else {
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
        let card = OpenInPrompt(serial: serial, link: link, target: target, resolved: !link.needsRedirectResolution,
                                accounts: choices, fromShare: fromShare)
        prompt = card
        fillTask?.cancel()
        fillTask = Task { [weak self] in await self?.fill(card) }
        return true
    }

    /// The card's way to its link's target and title: the short link followed, then its metadata read.
    private func fill(_ card: OpenInPrompt) async {
        guard let first = card.link else { return }
        let link = await lookup.resolve(first)
        guard !Task.isCancelled else { return }
        let effective = link ?? first
        let liveProfiles = profiles()
        update(card.serial) { current in
            let updatedTarget = OpenInRouting.route(effective, profiles: liveProfiles, activeId: current.target.profileId)
                ?? current.target
            current.link = effective
            current.resolved = true
            current.target = updatedTarget
            current.accounts = Self.buildAccountChoices(effective, profiles: liveProfiles, currentProfileId: updatedTarget.profileId)
        }
        guard let link, let metadata = await lookup.metadata(link), !Task.isCancelled else { return }
        update(card.serial) { $0.metadata = metadata }
    }

    private static func buildAccountChoices(_ link: OpenInLink, profiles: [Profile], currentProfileId: String) -> [OpenInAccountChoice] {
        let ordered = profiles.filter { $0.id == currentProfileId } + profiles.filter { $0.id != currentProfileId }
        return ordered.map { profile in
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
        fillTask?.cancel()
        prompt = card
    }

    /// The card's primary button: execute on the prompt's default account. The card goes either way.
    func accept() {
        executePrompt(expectedProfileId: nil)
    }

    /// Execute the prompt against one explicit [profileId] from the Split Button menu.
    func acceptProfile(_ profileId: String) {
        executePrompt(expectedProfileId: profileId)
    }

    private func executePrompt(expectedProfileId: String?) {
        guard let card = prompt, let first = card.link else { return }
        prompt = nil
        fillTask?.cancel()
        Task { [weak self] in
            guard let self else { return }
            let resolvedLink: OpenInLink? = card.resolved ? first : await lookup.resolve(first)
            guard let link = resolvedLink else { return }
            let available = profiles()
            let target: OpenInTarget? = if let expectedProfileId {
                available.first { $0.id == expectedProfileId }.map { OpenInRouting.routeToProfile(link, profile: $0) }
            } else {
                OpenInRouting.route(link, profiles: available, activeId: card.target.profileId)
                    ?? OpenInRouting.route(link, profiles: available, activeId: activeId())
            }
            guard let target else { return }
            switch target {
            case .hit(let profileId, _, _):
                send(.openHit(link, profileId: profileId, metadata: card.metadata))
            case .found(let profileId, _, let service):
                let metadata: MusicLinkMetadata? = if let cached = card.metadata {
                    cached
                } else {
                    await lookup.metadata(link)
                }
                let query = OpenInMatcher.searchKeyword(metadata)
                    ?? OpenInMatcher.offlineKeyword(for: link)
                    ?? ""
                send(.searchTarget(profileId: profileId, service: service, query: query))
            }
        }
    }

    func dismiss() {
        fillTask?.cancel()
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
