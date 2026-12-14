import Foundation

/// Share to Yoin saves to the Inbox (Android `ShareToInbox`, #493 / YOI-46). The share extension keeps what was
/// shared in the App Group (`OpenInInbox.enqueue`) and says "Saved to Inbox"; Yoin takes it the next time it comes
/// to the front (or at once when it is already in front: the extension's Darwin notification) and:
///
/// 1. finds the first music link in it (the shared `YoinMusicLinkParser`), none: nothing is kept;
/// 2. **saves it at once**, origin Shared, the canonical link on the row (`InboxEntry.linkUrl`), named by its
///    service until read ("Spotify link · Will match later"); the same link again comes back to the top;
/// 3. reads it (`MusicLinkLookup`: follows a short link, then title, artist, cover);
/// 4. fills the row in and matches a song or an album in every account (`InboxCoordinator.matchMissing`). A link
///    that turns out to be something already kept another way joins that entry.
///
/// A playlist or an artist counts as one entry; it isn't matched per account (it lives on one service) and opens
/// in Yoin from its row. A link that can't be read stays "will match later" and is read again when the Inbox is
/// shown, at most once a minute per link.
@MainActor
final class ShareToInbox {
    static let shared = ShareToInbox(coordinator: .shared)

    let coordinator: InboxCoordinator
    var lookup: MusicLinkLookup = MusicLinkResolver()
    /// Reads a NetEase / QQ Music playlist's songs (YOI-63): kept beside its entry and matched song by song.
    var playlists: SharedPlaylistReading = SharedPlaylistReader.shared
    /// A playlist's songs were kept: they are looked for in every account (`InboxPlaylistMatcher`).
    var onPlaylistSaved: @MainActor (String) -> Void = { InboxPlaylistMatcher.shared.enqueue($0) }
    var serviceEnabled: @MainActor (OpenInLink.Service) -> Bool = { OpenInSettings.shared.isServiceEnabled($0) }
    var now: () -> Date = Date.init

    /// When each pending link was last read (by entry id), so the Inbox re-reads at most once a minute.
    private var lastRead: [String: Date] = [:]
    static let rereadInterval: TimeInterval = 60

    init(coordinator: InboxCoordinator) {
        self.coordinator = coordinator
    }

    /// What one share did.
    enum Outcome: Equatable {
        /// Kept (new, or brought back: [again]); its row's id.
        case saved(entryId: String, again: Bool)
        /// No music link in it (or its service's links are turned off).
        case noLink
    }

    /// Takes everything the share extension left and saves each to the Inbox.
    @discardableResult
    func takeShares(from defaults: UserDefaults? = OpenInInbox.defaults) -> [Outcome] {
        OpenInInbox.takeQueued(from: defaults).map { save($0) }
    }

    /// Saves [text]'s first music link to the Inbox (kept before it is read), then reads it in the background.
    @discardableResult
    func save(_ text: String) -> Outcome { keep(text).outcome }

    /// What [keep] did: the outcome, the link it found, and its read while one is under way (its answer: the row's
    /// id once read, which can be another entry's when the link turns out to be something already kept; nil when
    /// the link couldn't be read).
    struct Kept {
        var outcome: Outcome
        var link: OpenInLink?
        var reading: Task<String?, Never>?
    }

    /// [save], for the Inbox's own 粘贴链接 (YOI-63): a pasted link goes in exactly as a shared one, and the "+" sheet's
    /// receipt follows its read.
    func keep(_ text: String) -> Kept {
        guard let link = OpenInLink.findFirst(text), serviceEnabled(link.service) else { return Kept(outcome: .noLink) }
        let kind = Self.kind(link.kind) ?? .song
        let draft = InboxDraft(kind: kind, title: "", artist: "", origin: .shared,
                               originService: link.service.displayName, linkUrl: link.canonicalUrl)
        let result = coordinator.store.addLink(draft)
        let entryId = result.entryId
        var reading: Task<String?, Never>?
        if result.created || coordinator.store.entry(entryId)?.pending == true {
            reading = Task { await read(entryId, link: link, evicted: result.evicted) }
        }
        return Kept(outcome: .saved(entryId: entryId, again: !result.created), link: link, reading: reading)
    }

    /// Reads the links still waiting (the Inbox was shown), each at most once a [rereadInterval].
    func rereadPending() {
        let at = now()
        for entry in coordinator.store.pendingLinks {
            if let last = lastRead[entry.id], at.timeIntervalSince(last) < Self.rereadInterval { continue }
            guard let url = entry.linkUrl, let link = OpenInLink.findFirst(url) else { continue }
            Task { await read(entry.id, link: link, evicted: []) }
        }
    }

    /// Reads [link] and fills row [entryId] in; matches a song or an album. Unreadable: the row stays as it is (nil).
    /// The row's id once filled in: another entry's when the link joined something already kept. A NetEase / QQ
    /// Music playlist is read whole (YOI-63): its songs are kept with the entry and looked for in every account.
    @discardableResult
    func read(_ entryId: String, link: OpenInLink, evicted: [InboxEntry]) async -> String? {
        lastRead[entryId] = now()
        let resolved = link.needsRedirectResolution ? await lookup.resolve(link) : link
        guard let resolved else { return nil }
        let songs = await readSongs(resolved)
        let meta: MusicLinkMetadata
        if let songs {
            meta = MusicLinkMetadata(kind: .playlist, title: songs.title, artist: songs.owner,
                                     artworkUrl: songs.artworkUrl.flatMap(URL.init(string:)))
        } else {
            guard let read = await lookup.metadata(resolved), !read.isEmpty else { return nil }
            meta = read
        }
        guard let kind = Self.kind(meta.kind) ?? Self.kind(resolved.kind),
              coordinator.store.entry(entryId) != nil else { return nil }
        let id = coordinator.store.fillLink(entryId, kind: kind, title: meta.title ?? "", artist: meta.artist ?? "",
                                            album: kind == .song ? meta.album : nil,
                                            artworkUrl: meta.artworkUrl?.absoluteString, isrc: meta.isrc,
                                            durationSec: meta.durationSec, evicted: evicted,
                                            resolvedUrl: link.needsRedirectResolution ? resolved.canonicalUrl : nil)
        lastRead[entryId] = nil
        if let songs, coordinator.store.entry(id) != nil {
            coordinator.store.savePlaylist(id, InboxPlaylist.shared(songs, now: coordinator.store.clock()))
            onPlaylistSaved(id)
        }
        coordinator.matchMissing(id)
        return id
    }

    private func readSongs(_ link: OpenInLink) async -> SharedPlaylist? {
        guard SharedPlaylistReader.readsSongs(link) else { return nil }
        return await playlists.read(link)
    }

    /// The songs kept with [entryId], read from its link now when they weren't (kept before this build, or the
    /// share's read had its title but not its songs): what opening a shared NetEase / QQ Music playlist shows
    /// (Android `playlistOf`). nil when its link names no playlist Yoin reads whole, or it can't be read now.
    func playlistOf(_ entryId: String) async -> InboxPlaylist? {
        let store = coordinator.store
        if let kept = store.playlist(entryId) { return kept }
        guard let entry = store.entry(entryId), entry.kind == .playlist, let url = entry.linkUrl,
              let link = OpenInLink.parse(url) ?? OpenInLink.findFirst(url), !link.needsRedirectResolution,
              let songs = await readSongs(link), store.entry(entryId) != nil else { return nil }
        store.savePlaylist(entryId, InboxPlaylist.shared(songs, now: store.clock()))
        return store.playlist(entryId)
    }

    nonisolated static func kind(_ kind: OpenInLink.Kind) -> InboxKind? {
        switch kind {
        case .track: .song
        case .album: .album
        case .playlist: .playlist
        case .artist: .artist
        case .shortLink: nil
        }
    }
}
