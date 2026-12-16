import Foundation
import Observation
import SwiftUI
import YoinShared

/// Where a mention takes the reader (Android NoteDestination, by kind).
enum NoteMentionTarget: Equatable {
    /// An album: its scrapbook (page 2). [id] is the account's own album id.
    case albumScrapbook(provider: String, id: String, title: String, artist: String?)
    /// A song: its album opens on the song's scrapbook piece.
    case track(provider: String, id: String, title: String, artist: String?)
    case artist(provider: String, id: String, name: String)
}

/// The account mentions are read under: its provider (whose ids it understands) and its history scope; its
/// profile and account key (MentionAccountKeys, what a mention's `acc` names), nil when not known.
struct NoteMentionAccount: Equatable, Sendable {
    var provider: String
    var scope: String
    var profileId: String? = nil
    var key: String? = nil
}

/// Another account on this device, as a mention it may own sees it (YOI-94): its profile, provider, account
/// key, and the name the switch notice gives it.
struct NoteMentionOwner: Equatable, Sendable {
    var profileId: String
    var provider: String
    var key: String?
    var name: String
}

/// Where a mention resolves (Android MentionResolution): to an item of the account in use (its id here), to
/// another account's item on this device (tappable: it switches to that account first), or nowhere (plain).
enum NoteMentionResolution: Equatable {
    case here(String)
    case elsewhere(NoteMentionOwner)
    case unresolved
}

/// A name the account knows (a play or a note), to match another provider's mention against.
struct NoteMentionName: Sendable {
    var id: String
    var title: String
    var artist: String?
    var album: String?
}

/**
 * The mentions in drawn notes for the account in use (Android NoteMentionController + LocalMentionResolver,
 * owner 2026-11-22; YOI-94 for other accounts). A mention whose id fits the account in use (:shared's
 * MentionAccounts.idFits: its provider, and its `acc` names this account, says nothing, or the id is the same
 * everywhere) resolves at once (its id is the item). Any other is matched by name in the background against
 * what this account knows locally — its plays' songs and albums and its notes' songs ([YoinNoteReader] /
 * MentionMatcher, the playlist transfer's rules); an artist has nothing local to match. Failing that, a mention
 * another account on this device owns (MentionAccounts.owner) still opens: it switches to that account first,
 * behind the switch notice (AccountSwitchGate.everyTime: asked every time, YOI-100). Unresolved mentions draw as
 * plain words and take no tap. Answers are the account's: another account starts over.
 */
@MainActor
@Observable
final class NoteMentions {
    static let shared = NoteMentions(account: NoteMentions.currentAccount, names: NoteMentions.currentNames,
                                     navigate: NoteMentions.navigate, accountKey: NoteMentions.accountKey,
                                     others: NoteMentions.otherAccounts, gate: .everyTime(),
                                     switchAccount: NoteMentions.switchAccount)

    /// Asks before a mention switches accounts: every time in the app (YOI-100, `AccountSwitchGate.everyTime`);
    /// the notice Home's and Memories' other accounts show once.
    let gate: AccountSwitchGate

    /// Name-matched answers, by account scope and mention link: the matched raw id, or nil (no match).
    private(set) var answers: [String: String?] = [:]
    @ObservationIgnored private var asked: Set<String> = []
    @ObservationIgnored private let account: @MainActor () -> NoteMentionAccount?
    @ObservationIgnored private let names: @MainActor (NoteMentionAccount, MentionKind) -> [NoteMentionName]
    @ObservationIgnored private let navigate: @MainActor (NoteMentionTarget) -> Void
    @ObservationIgnored private let accountKey: @MainActor (NoteMentionAccount) -> String?
    @ObservationIgnored private let others: @MainActor () -> [NoteMentionOwner]
    @ObservationIgnored private let switchAccount: @MainActor (NoteMentionOwner) async -> Bool
    @ObservationIgnored private var openedAt: Date?

    /// How long after opening a page another tap is taken as the same one (Android OPEN_COOLDOWN_MS).
    static let openCooldown: TimeInterval = 1

    init(account: @escaping @MainActor () -> NoteMentionAccount?,
         names: @escaping @MainActor (NoteMentionAccount, MentionKind) -> [NoteMentionName],
         navigate: @escaping @MainActor (NoteMentionTarget) -> Void,
         accountKey: @escaping @MainActor (NoteMentionAccount) -> String? = { $0.key },
         others: @escaping @MainActor () -> [NoteMentionOwner] = { [] },
         gate: AccountSwitchGate = AccountSwitchGate(),
         switchAccount: @escaping @MainActor (NoteMentionOwner) async -> Bool = { _ in false }) {
        self.account = account
        self.names = names
        self.navigate = navigate
        self.accountKey = accountKey
        self.others = others
        self.gate = gate
        self.switchAccount = switchAccount
    }

    /// How [mention] draws here; read in a view's body, so an answer landing later redraws it.
    func draw(_ mention: YoinNoteMention, links: Bool) -> NoteMentionDraw {
        guard resolution(mention) != .unresolved else { return .plain }
        guard links, let url = URL(string: mention.link) else { return .styled }
        return .linked(url)
    }

    /// The account's id for what [mention] names; nil while unresolved here (a name match may still be running,
    /// or it is another account's).
    func resolvedId(_ mention: YoinNoteMention) -> String? {
        if case .here(let id) = resolution(mention) { return id }
        return nil
    }

    /// Where [mention] leads: here (its id fits the account in use, or a name matched), else to the account on
    /// this device that owns it, else nowhere. The other account is only looked for once the name match has
    /// answered (an artist has none).
    func resolution(_ mention: YoinNoteMention) -> NoteMentionResolution {
        guard var current = account() else { return .unresolved }
        // The account in use's key matters only to a mention that names its account (read only then).
        if mention.account != nil, current.key == nil { current.key = accountKey(current) }
        if Self.fits(mention, current) { return .here(mention.id) }
        switch nameMatch(mention, current) {
        case .some(.some(let id)): return .here(id)
        case .some(.none): return Self.owner(mention, among: others()).map { .elsewhere($0) } ?? .unresolved
        case .none: return .unresolved
        }
    }

    /// The name match on the account in use: nil while it runs (it is asked the first time), else its answer.
    private func nameMatch(_ mention: YoinNoteMention, _ current: NoteMentionAccount) -> String?? {
        // An artist has nothing local to match.
        if mention.kind == .artist { return .some(nil) }
        let key = Self.key(current, mention)
        if let answer = answers[key] { return .some(answer) }
        guard asked.insert(key).inserted else { return nil }
        let rows = names(current, mention.kind)
        // A Kotlin data class: immutable, and Kotlin/Native objects may cross threads.
        nonisolated(unsafe) let asking = mention
        Task { [weak self] in
            let found = await Task.detached(priority: .utility) { Self.match(asking, in: rows) }.value
            // Kept under the account it was asked for; another account's answers are dropped on read.
            self?.answers[key] = .some(found)
        }
        return nil
    }

    /// A tapped link from a note's text: a resolved mention in [text] opens what it names. Any other `yoin:`
    /// link is swallowed (never handed to the system); other links go to the system as usual. [anchor] is the
    /// text's own (`accountSwitchNotice(gate, anchor:)`): the switch notice comes out of it.
    func handle(_ url: URL, in text: String, anchor: String = NoteMentions.defaultAnchor) -> OpenURLAction.Result {
        take(url, in: text, anchor: anchor) ? .handled : .systemAction
    }

    /// [handle]'s decision: true when Yoin takes the link (a mention opened, or a `yoin:` link dropped).
    func take(_ url: URL, in text: String, anchor: String = NoteMentions.defaultAnchor) -> Bool {
        guard url.scheme?.lowercased() == "yoin" else { return false }
        if let mention = Self.mention(for: url, in: text) { open(mention, anchor: anchor) }
        return true
    }

    static let defaultAnchor = "noteMention"

    /// Opens what [mention] names: an album's scrapbook, a song's album at its piece, an artist. One open at a
    /// time. Another account's switches to it first, behind the switch notice ([gate], from [anchor]).
    func open(_ mention: YoinNoteMention, anchor: String = NoteMentions.defaultAnchor) {
        if let at = openedAt, Date().timeIntervalSince(at) < Self.openCooldown { return }
        guard let current = account() else { return }
        switch resolution(mention) {
        case .here(let id):
            guard let target = Self.target(mention, id: id, provider: current.provider) else { return }
            openedAt = Date()
            navigate(target)
        case .elsewhere(let owner):
            guard let target = Self.target(mention, id: mention.id, provider: owner.provider) else { return }
            openedAt = Date()
            let navigate = navigate, switchAccount = switchAccount
            gate.request(from: anchor, account: owner.name, subject: mention.title, opensAlbum: true) {
                Task { @MainActor in
                    guard await switchAccount(owner) else { return }
                    navigate(target)
                }
            }
        case .unresolved:
            return
        }
    }

    /// Opens where a Mentioned in clipping was written ([provider]: the account in use's). One written in another
    /// account (YOI-100) switches there first, behind the switch notice (from [anchor]), as a mention does.
    func openBacklink(_ link: NoteBacklink, provider: String, anchor: String) {
        guard let elsewhere = link.elsewhere else {
            navigate(ScrapBacklinkCard.target(link.source, provider: provider))
            return
        }
        if let at = openedAt, Date().timeIntervalSince(at) < Self.openCooldown { return }
        let owner = elsewhere.owner
        let target = ScrapBacklinkCard.target(link.source, provider: owner.provider)
        openedAt = Date()
        let navigate = navigate, switchAccount = switchAccount
        gate.request(from: anchor, account: owner.name, subject: ScrapBacklinkCard.name(link.source), opensAlbum: true) {
            Task { @MainActor in
                guard await switchAccount(owner) else { return }
                navigate(target)
            }
        }
    }

    /// Whether a mention link just navigated within `window`: enclosing `Button` rows (notes/reviews)
    /// check this so tapping a mention pill never also fires the row's sheet presentation.
    func recentlyOpened(within window: TimeInterval = 0.4, now: Date = Date()) -> Bool {
        guard let at = openedAt else { return false }
        let dt = now.timeIntervalSince(at)
        return dt >= 0 && dt < window
    }

    // MARK: Pure parts

    /// The mention in [text] whose link [url] is.
    nonisolated static func mention(for url: URL, in text: String) -> YoinNoteMention? {
        let link = url.absoluteString
        return YoinNoteReader.shared.mentions(text: text).first { $0.link == link }
    }

    /// Whether [mention]'s own id names the item on [account] (:shared's MentionAccounts.idFits).
    nonisolated static func fits(_ mention: YoinNoteMention, _ account: NoteMentionAccount) -> Bool {
        guard let shared = shared(mention) else { return false }
        let ref = MentionAccountRef(profileId: account.profileId ?? "", provider: account.provider, key: account.key)
        return MentionAccounts.shared.idFits(mention: shared, account: ref)
    }

    /// The account among [others] that owns [mention]'s item (:shared's MentionAccounts.owner).
    nonisolated static func owner(_ mention: YoinNoteMention, among others: [NoteMentionOwner]) -> NoteMentionOwner? {
        guard !others.isEmpty, let shared = shared(mention) else { return nil }
        let refs = others.map { MentionAccountRef(profileId: $0.profileId, provider: $0.provider, key: $0.key) }
        guard let found = MentionAccounts.shared.owner(mention: shared, others: refs) else { return nil }
        return others.first { $0.profileId == found.profileId }
    }

    /// The facade's mention as :shared's own (whose init checks its fields; a parsed mention always passes).
    nonisolated private static func shared(_ m: YoinNoteMention) -> NoteMention? {
        guard NoteMention.companion.isValidProvider(provider: m.provider), !m.id.isEmpty else { return nil }
        return NoteMention(kind: m.kind, provider: m.provider, id: m.id, title: m.title, artist: m.artist,
                           album: m.album, account: m.account)
    }

    nonisolated static func target(_ mention: YoinNoteMention, id: String, provider: String) -> NoteMentionTarget? {
        switch mention.kind {
        case .album: .albumScrapbook(provider: provider, id: id, title: mention.title, artist: mention.artist)
        case .track: .track(provider: provider, id: id, title: mention.title, artist: mention.artist)
        case .artist: .artist(provider: provider, id: id, name: mention.title)
        default: nil
        }
    }

    /// Android LocalMentionResolver.byName: the first name that matches (for a song, one naming the same
    /// album first); nil when none does.
    nonisolated static func match(_ mention: YoinNoteMention, in rows: [NoteMentionName]) -> String? {
        let reader = YoinNoteReader.shared
        if mention.kind == .album {
            return rows.first { reader.namesMatchAlbum(mention: mention, title: $0.title, artist: $0.artist) }?.id
        }
        guard mention.kind == .track else { return nil }
        let hits = rows.filter { reader.namesMatchTrack(mention: mention, title: $0.title, artist: $0.artist, album: $0.album) }
        let sameAlbum = !(mention.album ?? "").isEmpty
        return (hits.first { sameAlbum && !($0.album ?? "").isEmpty } ?? hits.first)?.id
    }

    private static func key(_ account: NoteMentionAccount, _ mention: YoinNoteMention) -> String {
        "\(account.provider)|\(account.scope)|\(mention.link)"
    }

    // MARK: The app's account, names and pages

    private static func currentAccount() -> NoteMentionAccount? {
        let model = AppModel.shared
        let store = model.store
        // The mock library (screenshots, signed out) reads its own "mock" ids.
        guard store.isReal else { return NoteMentionAccount(provider: "mock", scope: "") }
        return NoteMentionAccount(provider: store.provider, scope: store.historyScope, profileId: model.profiles.activeId)
    }

    /// The account in use's key (MentionAccountKeys), asked only for a mention that names an account.
    private static func accountKey(_ account: NoteMentionAccount) -> String? {
        account.profileId.flatMap { AppModel.shared.profiles.profile($0) }.flatMap { MentionAccountKeys.key(of: $0) }
    }

    /// This device's other accounts (signed out: none).
    private static func otherAccounts() -> [NoteMentionOwner] {
        let model = AppModel.shared
        guard model.store.isReal else { return [] }
        let profiles = model.profiles
        return profiles.profiles.filter { $0.id != profiles.activeId }.map {
            NoteMentionOwner(profileId: $0.id, provider: PlaylistBackups.provider(of: $0),
                             key: MentionAccountKeys.key(of: $0), name: $0.title)
        }
    }

    /// Switches to [owner]'s account and waits until the library reads from it (as another account's memory does).
    private static func switchAccount(_ owner: NoteMentionOwner) async -> Bool {
        let model = AppModel.shared
        if model.npExpanded { model.setNowPlaying(expanded: false) }
        return await model.switchAccount(to: owner.profileId, provider: owner.provider)
    }

    /// One row per song (or album) this account played, then its noted songs.
    private static func currentNames(_ account: NoteMentionAccount, _ kind: MentionKind) -> [NoteMentionName] {
        let plays = HistoryStore.shared.plays(scope: account.scope, provider: account.provider)
        var seen: Set<String> = []
        var rows: [NoteMentionName] = []
        if kind == .album {
            for p in plays.reversed() {
                guard let id = p.albumId, !id.isEmpty, !id.hasPrefix("song:"), seen.insert(id).inserted else { continue }
                rows.append(NoteMentionName(id: id, title: p.album, artist: p.artist, album: nil))
            }
            return rows
        }
        for p in plays.reversed() where seen.insert(p.songId).inserted {
            rows.append(NoteMentionName(id: p.songId, title: p.title, artist: p.artist, album: p.album))
        }
        for n in NotesStore.shared.notes where n.provider == account.provider && seen.insert(n.trackId).inserted {
            rows.append(NoteMentionName(id: n.trackId, title: n.title, artist: n.artist, album: nil))
        }
        return rows
    }

    /// Opens [target] on the scrapbook the way the song menu's View in Scrapbook does (an album on no
    /// particular song, Android requestAlbum), or an artist as Go to artist does.
    static func navigate(_ target: NoteMentionTarget) {
        let model = AppModel.shared
        withAnimation(Yoin.spatial) { model.searchActive = false }
        if model.npExpanded { model.setNowPlaying(expanded: false) }
        switch target {
        case let .artist(provider, id, name):
            model.openArtist(name, id: provider == "mock" ? nil : id)
        case let .albumScrapbook(provider, id, title, artist):
            ScrapbookFocusRequest.shared.requestAlbum(MediaId(provider: provider, rawId: id))
            model.open(album(provider: provider, id: id, title: title, artist: artist))
        case let .track(provider, id, title, artist):
            Task { await openTrack(provider: provider, id: id, title: title, artist: artist) }
        }
    }

    /// A song opens its album's scrapbook on the song's piece (Android: ScrapbookFocusRequest, newPageOnly).
    private static func openTrack(provider: String, id: String, title: String, artist: String?) async {
        let model = AppModel.shared
        let songId = MediaId(provider: provider, rawId: id)
        if provider == "mock" {
            guard let album = MockLibrary.allAlbums.first(where: { $0.tracks.contains { $0.id == songId } }) else { return }
            ScrapbookFocusRequest.shared.request(songId: songId, album: album.id, openSheet: false)
            return model.open(album)
        }
        let store = model.store
        let play = HistoryStore.shared.mostRecentPlay(scope: store.historyScope, provider: provider, songId: id)
        var albumId = play?.albumId.flatMap { $0.isEmpty || $0.hasPrefix("song:") ? nil : $0 }
        if albumId == nil {
            let track = Track(id: songId, number: 1, title: title, durationSec: 1, artist: artist)
            albumId = await store.loadSongLinks(for: track).albumId
        }
        guard let albumId else { return }
        ScrapbookFocusRequest.shared.request(songId: songId, album: MediaId(provider: provider, rawId: albumId),
                                             openSheet: false)
        model.open(album(provider: provider, id: albumId, title: play?.album ?? title, artist: play?.artist ?? artist))
    }

    /// The loaded album, else a placeholder its page loads (as All Memories opens one).
    private static func album(provider: String, id: String, title: String, artist: String?) -> Album {
        if provider == "mock", let mock = MockLibrary.allAlbums.first(where: { $0.id.rawId == id }) { return mock }
        let store = AppModel.shared.store
        return store.album(id) ?? Album(id: MediaId(provider: provider, rawId: id), title: title, artist: artist ?? "",
                                        year: 0, palette: store.placeholderPalette(coverId: nil), tracks: [])
    }
}
