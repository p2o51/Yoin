import Foundation
import YoinShared

/// 加入收件箱 from a menu (YOI-63 part 3, Android `InboxQuickAdd` #531): a song's sheet (TrackMenuSheet), the album
/// and artist pages' ▾, and an album's or artist's menu in Library and Search (the hold on an iPhone, the secondary
/// click everywhere). Searching for something to keep happens in Library now, so its results and every page put
/// things in the Inbox directly.
///
/// What the menu holds is already resolved, so nothing is fetched: the draft is built from it the way the "+"
/// sheet's search built its hits, the account in use's own match kept ([songDraft], [albumDraft]). It goes in through
/// `InboxCoordinator.add`, which dedupes as every way in does (the same item moves to the top), and a toast says which
/// happened, with Undo. Entries made here read "Added in Yoin" (`InboxOrigin.added`).
///
/// An artist is kept as a shared artist link is: not matched per account. With a public page (Spotify, Apple Music)
/// it keeps that link and its row opens it through Open in Yoin; without one (a Navidrome artist) it keeps its match
/// in the account it was added from and its row opens Yoin's own artist page there ([openArtist]).
@MainActor
final class InboxQuickAdd {
    static let shared = InboxQuickAdd(coordinator: .shared)

    let coordinator: InboxCoordinator
    /// The account in use (its id is where a known match is kept).
    var activeId: @MainActor () -> String? = { AppModel.shared.profiles.activeId }
    /// The Apple Music storefront an artist's public link names.
    var appleStorefront: @MainActor () async -> String? = { await AppModel.shared.store.apple?.webStorefront() }
    /// The notice (the app's toast), with its Undo.
    var notify: @MainActor (String, PlaylistActions.ToastAction?) -> Void = { text, action in
        PlaylistActions.shared.show(text, action: action)
    }

    init(coordinator: InboxCoordinator) {
        self.coordinator = coordinator
    }

    // MARK: Adds

    /// A song from its sheet.
    @discardableResult
    func song(_ entry: PlaylistEntry) -> InboxAddResult? {
        add(Self.songDraft(entry, activeId: activeId()))
    }

    /// An album: a menu's, or the page's (pass the loaded album the page holds).
    @discardableResult
    func album(_ album: Album) -> InboxAddResult? {
        add(Self.albumDraft(album, activeId: activeId()))
    }

    /// An artist ([id] nil: the demo library's, no account to find it in). Its public link is read first (Apple
    /// Music's names the storefront), so the add lands a moment later.
    @discardableResult
    func artist(name: String, id: MediaId?, palette: CoverPalette? = nil) async -> InboxAddResult? {
        guard !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
        var shop: String?
        if id?.provider == AppleMusicMapping.provider { shop = await appleStorefront() }
        let link = id.flatMap { WebLinks.url(kind: .artist, id: $0, appleStorefront: shop) }
        return add(Self.artistDraft(name: name, id: id, palette: palette, link: link?.absoluteString,
                                    activeId: activeId()))
    }

    /// An artist as a menu or page names it ([id]: the account in use's raw id): the page as loaded, for its cover.
    func artist(_ ref: ArtistRef, model: AppModel) {
        let id = model.store.isReal ? ref.id.map { MediaId(provider: model.store.provider, rawId: $0) } : nil
        let page = model.artistPage(ref)
        let name = page.name.isEmpty ? ref.name : page.name
        Task { await artist(name: name, id: id, palette: page.palette) }
    }

    /// Whether the detail page [route] can be put in the Inbox (the ▾ menu's row): an album's or an artist's.
    static func canAdd(_ route: Route?) -> Bool {
        switch route {
        case .album, .artist: true
        default: false
        }
    }

    /// The ▾ menu's 加入收件箱 on [route]'s page; [root] is the album picked into the iPad's column when nothing is
    /// pushed. An album as the page has loaded it.
    func page(_ route: Route?, root: Album? = nil, model: AppModel) {
        switch route {
        case .album(let a): album(model.store.album(a.id.rawId) ?? a)
        case .artist(let ref): artist(ref, model: model)
        case nil: if let root { album(model.store.album(root.id.rawId) ?? root) }
        default: break
        }
    }

    /// Adds [draft] (nothing without one) and says what happened: "Added to Inbox", or, when it was listed
    /// already, "Already in your Inbox, moved to the top"; Undo puts things back as they were.
    @discardableResult
    func add(_ draft: InboxDraft?) -> InboxAddResult? {
        guard let draft else { return nil }
        let result = coordinator.add(draft)
        let coordinator = coordinator
        notify(result.wasListed ? InboxCopy.quickMoved : InboxCopy.quickAdded,
               PlaylistActions.ToastAction(label: InboxCopy.undo) { coordinator.undo(result) })
        return result
    }

    // MARK: Opening

    /// Where a linkless artist's row goes: its page in the account it was added from when that one is in use; the
    /// account isn't in use, a notice says so (switching accounts is the listener's call).
    enum ArtistTarget: Equatable {
        case page(name: String, id: String)
        case otherAccount
        case none
    }

    nonisolated static func artistTarget(_ entry: InboxEntry, matches: [String: InboxMatch],
                                         activeId: String?) -> ArtistTarget {
        guard entry.opensArtistPage else { return .none }
        if let activeId, let found = matches[activeId]?.found { return .page(name: entry.title, id: found.mediaId) }
        return matches.values.contains { $0.found != nil } ? .otherAccount : .none
    }

    func openArtist(_ entry: InboxEntry, model: AppModel) {
        switch Self.artistTarget(entry, matches: coordinator.store.matches(entry.id), activeId: activeId()) {
        case .page(let name, let id): model.openArtist(name, id: id)
        case .otherAccount: notify(InboxCopy.artistOtherAccount, nil)
        case .none: break
        }
    }

    // MARK: Drafts (Android inboxSongDraft / inboxAlbumDraft / artistDraft)

    /// A public cover URL to keep, or a server's cover id (its URL carries credentials, or names this device's account).
    static func cover(_ palette: CoverPalette?, provider: String) -> (url: String?, key: String?) {
        guard let url = palette?.cover?.url else { return (nil, nil) }
        if OwnServer.has(provider) { return (nil, LibraryStore.coverKey(url, provider: provider)) }
        return (url.absoluteString, nil)
    }

    /// The song as its sheet has it, with the account in use's own match (no search needed there).
    static func songDraft(_ e: PlaylistEntry, activeId: String?) -> InboxDraft? {
        let t = e.track
        let title = t.title.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !title.isEmpty else { return nil }
        let provider = t.id.provider
        let real = !t.id.rawId.isEmpty && provider != "mock"
        let album = e.album.title.isEmpty ? nil : e.album.title
        let (url, key) = cover(e.album.palette, provider: provider)
        return InboxDraft(
            kind: .song, title: title, artist: t.artist ?? e.album.artist, album: album,
            artworkUrl: url, coverKey: key, coverProfileId: key == nil ? nil : activeId,
            durationSec: t.durationSec > 0 ? t.durationSec : nil, origin: .added,
            originProvider: provider, originId: t.id.rawId,
            known: real ? activeId.map {
                InboxKnownMatch(profileId: $0, match: InboxMatch(provider: provider, state: .found(
                    mediaId: t.id.rawId, title: title, detail: album,
                    year: e.album.year > 0 ? e.album.year : nil, inLibrary: t.starred)))
            } : nil)
    }

    static func albumDraft(_ a: Album, activeId: String?) -> InboxDraft? {
        let title = a.title.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !title.isEmpty else { return nil }
        let provider = a.id.provider
        // A loose song's stand-in album ("song:…") is no album of the account's own.
        let real = !a.id.rawId.isEmpty && !a.id.rawId.hasPrefix("song:") && provider != "mock"
        let (url, key) = cover(a.palette, provider: provider)
        return InboxDraft(
            kind: .album, title: title, artist: a.artist, artworkUrl: url, coverKey: key,
            coverProfileId: key == nil ? nil : activeId, origin: .added, originProvider: provider,
            originId: a.id.rawId,
            known: real ? activeId.map {
                InboxKnownMatch(profileId: $0, match: InboxMatch(provider: provider, state: .found(
                    mediaId: a.id.rawId, title: title, detail: a.artist, year: a.year > 0 ? a.year : nil,
                    trackCount: a.tracks.isEmpty ? nil : a.tracks.count, inLibrary: a.starred)))
            } : nil)
    }

    /// An artist: its public page as the row's link when it has one; its place in the account in use either way, so
    /// a linkless one can open its page there.
    static func artistDraft(name: String, id: MediaId?, palette: CoverPalette?, link: String?,
                            activeId: String?) -> InboxDraft? {
        let title = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !title.isEmpty else { return nil }
        let real = id.map { !$0.rawId.isEmpty && $0.provider != "mock" } ?? false
        let provider = id?.provider
        let (url, key) = provider.map { cover(palette, provider: $0) } ?? (nil, nil)
        return InboxDraft(
            kind: .artist, title: title, artist: "", artworkUrl: url, coverKey: key,
            coverProfileId: key == nil ? nil : activeId, origin: .added,
            originProvider: real ? provider : nil, originId: real ? id?.rawId : nil,
            known: real ? activeId.flatMap { profile in
                id.map { InboxKnownMatch(profileId: profile, match: InboxMatch(provider: $0.provider, state: .found(
                    mediaId: $0.rawId, title: title, detail: nil))) }
            } : nil,
            linkUrl: real ? link : nil)
    }
}
