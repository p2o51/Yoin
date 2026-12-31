import Foundation
import YoinShared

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
    /// Reads Navidrome public shares (Inbox phase 2, Android `navidrome`).
    var navidrome = NavidromeShareReader.live
    /// The hosts of the listener's own Subsonic / Navidrome servers: a share there is in their library already.
    var ownHosts: @MainActor () -> Set<String> = { ShareToInbox.appOwnHosts() }
    /// Audio files shared in (Inbox phase 2): copied in and kept, playable at once.
    var audioFiles: @MainActor () -> InboxAudioFiles = { InboxAudioFiles.shared }
    /// Pictures shared in (YOI-97).
    var pictures: @MainActor () -> InboxImages = { InboxImages.shared }
    /// The tide code in a picture, and the Apple Music link of what one names (YOI-246).
    var tideIn: @Sendable (Data) async -> Int64? = { await InboxPictureReader.tide(in: $0) }
    var tideLink: @MainActor (Int64) async -> String? = { await TideCodes.shared.link($0) }
    /// The copies being read or taken in right now, by name.
    private var busy: Set<String> = []
    /// Says why a share the extension left wasn't kept (the extension had already said "Saved to Inbox").
    var onRefused: @MainActor (ShareRefusal) -> Void = { PlaylistActions.shared.show(InboxOriginalCopy.refusalTitle($0)) }

    /// Why a share read late wasn't kept (by the row's id while it was kept): the "+" sheet's paste says it.
    private(set) var refusals: [String: ShareRefusal] = [:]

    /// The entry a kept link turned out to be (by the link's own id), as it stood before the link joined it.
    private var joined: [String: InboxEntry] = [:]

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
        /// A link or file Yoin reads but doesn't keep, and why (Inbox phase 2, Android `ShareToInboxState.Refused`).
        case refused(ShareRefusal)
    }

    /// Takes everything the share extension left and saves each to the Inbox (and the audio files it copied: each
    /// imported, Inbox phase 2). A share refused now, or once read, says why in a toast.
    @discardableResult
    func takeShares(from defaults: UserDefaults? = OpenInInbox.defaults,
                    directory: URL? = OpenInInbox.incomingDirectory) -> [Outcome] {
        let outcomes = OpenInInbox.takeQueued(from: defaults).map { text -> Outcome in
            let kept = keep(text)
            if case .refused(let why) = kept.outcome { onRefused(why) }
            if kept.navidrome, let reading = kept.reading, case .saved(let id, _) = kept.outcome {
                Task { if await reading.value == nil, let why = refusals[id] { onRefused(why) } }
            }
            return kept.outcome
        }
        // The extension's queue has let go of them: on disk now, not a moment later.
        if !outcomes.isEmpty { Task { [store = coordinator.store] in await store.written() } }
        // A picture Yoin was closed over while it read it: kept as it is this time, so it can't happen twice.
        let left = OpenInInbox.leftReading(except: busy, in: defaults, directory: directory)
        let files = OpenInInbox.takeQueuedFiles(from: defaults, directory: directory)
        if !left.isEmpty || !files.isEmpty {
            let importer = audioFiles()
            let shares = Self.shares(of: files.filter(\.isImage))
            let alone = shares.filter { $0.count == 1 }.map { $0[0] }
            alone.forEach { OpenInInbox.startReading($0, in: defaults) }
            let taken = (left + alone).map(\.url.lastPathComponent)
            busy.formUnion(taken)
            Task {
                defer { busy.subtract(taken) }
                for file in left {
                    await take([file])
                    OpenInInbox.doneReading(file, in: defaults)
                }
                // Screenshots and photos (YOI-97): those of one share are one entry, read on the device. One alone with a
                // tide code is a Yoin share card: its song is kept, as its link shared would be (Android tideLinkOf).
                for share in shares {
                    if share.count == 1 {
                        if await !keepTide(share[0]) { await take(share) }
                        OpenInInbox.doneReading(share[0], in: defaults)
                    } else {
                        await take(share)
                    }
                }
                for file in files where !file.isImage {
                    let imported = await importer.importFile(file.url, name: file.name, move: true)
                    if let why = ShareRefusal(imported) { onRefused(why) }
                }
            }
        }
        return outcomes + files.map { _ in .saved(entryId: "", again: false) }
    }

    /// Keeps one share's pictures as one entry.
    private func take(_ share: [OpenInInbox.IncomingFile]) async {
        let kept = await pictures().importTogether(share.map { .file($0.url, name: $0.name, move: true) }, origin: .shared)
        if kept.entryId == nil { onRefused(.fileUnreadable) }
    }

    /// Keeps the song or album whose tide code is in [file]; false (none, or not looked up): the picture itself is wanted.
    private func keepTide(_ file: OpenInInbox.IncomingFile) async -> Bool {
        guard let data = try? Data(contentsOf: file.url, options: .mappedIfSafe), let id = await tideIn(data),
              let link = await tideLink(id), case .saved = keep(link).outcome else { return false }
        try? FileManager.default.removeItem(at: file.url)
        await coordinator.store.written()
        return true
    }

    /// [files] by the share they came with, in the order they came.
    static func shares(of files: [OpenInInbox.IncomingFile]) -> [[OpenInInbox.IncomingFile]] {
        files.reduce(into: []) { shares, file in
            if let share = file.share, let at = shares.lastIndex(where: { $0[0].share == share }) {
                shares[at].append(file)
            } else {
                shares.append([file])
            }
        }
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
        /// How to take the keep back (`InboxStore.undo`); see [undoAfterRead] once it was read.
        var result: InboxAddResult?
        var reading: Task<String?, Never>?
        /// A Navidrome public share (no music link Yoin opens: it plays as it is, Inbox phase 2).
        var navidrome = false
    }

    /// [save], for the Inbox's own 粘贴链接 (YOI-63): a pasted link goes in exactly as a shared one, and the "+" sheet's
    /// receipt follows its read.
    func keep(_ text: String) -> Kept {
        if let navidrome = keepNavidromeShare(text) { return navidrome }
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
        return Kept(outcome: .saved(entryId: entryId, again: !result.created), link: link, result: result, reading: reading)
    }

    /// The Undo of the keep [result] once its link was read: when it joined another entry, that one goes back as it
    /// was, with whatever the keep had moved.
    func undoAfterRead(_ result: InboxAddResult) -> InboxAddResult {
        guard let other = joined[result.entryId] else { return result }
        return InboxAddResult(entryId: other.id, created: false, previous: other,
                              evicted: result.evicted + [result.previous].compactMap { $0 })
    }

    /// Reads the links still waiting (the Inbox was shown), each at most once a [rereadInterval].
    func rereadPending() {
        let at = now()
        for entry in coordinator.store.pendingLinks {
            if let last = lastRead[entry.id], at.timeIntervalSince(last) < Self.rereadInterval { continue }
            if entry.originService == NavidromeShares.service, let url = entry.linkUrl,
               let share = YoinNavidromeShareParser.shared.parse(url: url) {
                Task { await readNavidromeShare(entry.id, share: share, added: nil) }
                continue
            }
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
        let before = coordinator.store.book.entries
        let id = coordinator.store.fillLink(entryId, kind: kind, title: meta.title ?? "", artist: meta.artist ?? "",
                                            album: kind == .song ? meta.album : nil,
                                            artworkUrl: meta.artworkUrl?.absoluteString, isrc: meta.isrc,
                                            durationSec: meta.durationSec, evicted: evicted,
                                            resolvedUrl: link.needsRedirectResolution ? resolved.canonicalUrl : nil)
        if id != entryId { joined[entryId] = before[id] }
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

    // MARK: Navidrome public shares (Inbox phase 2)

    /// A Navidrome public share link in [text] (Android `keepNavidromeShare`): kept at once as a link (as every shared
    /// link is here), then read: a song, an album or a playlist with its own audio, looked for in each account. A share
    /// on the listener's own server isn't kept (it is in their library already), nor a link into the web app (it needs
    /// the owner's login); a share found gone leaves again ("分享链接已失效"), and a page that isn't a share at all leaves
    /// quietly. Offline, the link stays and is read later. nil when [text] holds no such link.
    func keepNavidromeShare(_ text: String) -> Kept? {
        guard let share = NavidromeShares.find(text) else {
            guard let login = NavidromeShares.loginHost(text) else { return nil }
            return Kept(outcome: .refused(ownHosts().contains(login) ? .ownServer : .needsPublicShare), navidrome: true)
        }
        if ownHosts().contains(share.host) { return Kept(outcome: .refused(.ownServer), navidrome: true) }
        let draft = InboxDraft(kind: .song, title: "", artist: "", origin: .shared, originService: NavidromeShares.service,
                               linkUrl: share.pageUrl)
        let result = coordinator.store.addLink(draft)
        let entryId = result.entryId
        refusals[entryId] = nil
        var reading: Task<String?, Never>?
        if result.created || coordinator.store.entry(entryId)?.pending == true {
            reading = Task { await readNavidromeShare(entryId, share: share, added: result) }
        }
        return Kept(outcome: .saved(entryId: entryId, again: !result.created), reading: reading, navidrome: true)
    }

    /// Reads [share] for the kept row [entryId] (Android `readNavidromeShare`): filled in with its audio and songs, and
    /// matched; gone or not a share, the row leaves again (when this keep made it, [added]); unreachable, it stays a link.
    /// The row's id once filled in; nil when it wasn't.
    @discardableResult
    func readNavidromeShare(_ entryId: String, share: YoinNavidromeShareLink, added: InboxAddResult?) async -> String? {
        lastRead[entryId] = now()
        let read = await navidrome.read(share)
        let store = coordinator.store
        guard store.entry(entryId) != nil else { return nil }
        switch read {
        case .ok(let info):
            let keep = NavidromeShares.keep(share, info)
            guard let id = store.fillWithOriginal(entryId, draft: keep.draft, original: keep.original, songs: keep.songs,
                                                  evicted: added?.evicted ?? []) else { return nil }
            lastRead[entryId] = nil
            afterShareKept(id, kind: keep.draft.kind)
            return id
        case .gone, .notAShare:
            if case .gone = read { refusals[entryId] = .shareExpired }
            if store.entry(entryId)?.pending == true {
                if let added {
                    store.undo(added)
                } else {
                    // A later read (rereadPending) of a share kept offline: the dead link leaves too, and an expired
                    // share says so, instead of staying unread, taking room and being fetched on every visit.
                    store.discardPending(entryId)
                    if case .gone = read { onRefused(.shareExpired) }
                }
            }
            lastRead[entryId] = nil
            return nil
        case .unreachable:
            // Kept as the link, read again once the server answers (the Inbox shown again).
            return nil
        }
    }

    private func afterShareKept(_ entryId: String, kind: InboxKind) {
        if kind == .playlist { onPlaylistSaved(entryId) } else { coordinator.matchMissing(entryId) }
    }

    /// Why the share kept as [entryId] wasn't kept after all; nil when it was (or is still being read).
    func refusal(for entryId: String) -> ShareRefusal? { refusals[entryId] }

    /// The hosts of the listener's Subsonic / Navidrome servers.
    static func appOwnHosts(model: AppModel = .shared) -> Set<String> {
        Set(model.profiles.profiles.compactMap { p in
            guard p.service == .subsonic, let base = p.baseUrl else { return nil }
            return NavidromeShares.host(of: base.contains("://") ? base : "http://\(base)")
        })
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

/// A link or file Yoin reads but doesn't keep, and why (Inbox phase 2, Android `ShareToInboxState.Refused.Reason`).
enum ShareRefusal: String, Equatable, Sendable, Codable {
    /// A share on the listener's own server: in their library already.
    case ownServer
    /// A link into a Navidrome web app: it needs a login; a public share link plays.
    case needsPublicShare
    /// A Navidrome share that is gone.
    case shareExpired
    /// Not an audio file Yoin keeps.
    case notAudio
    /// Audio iOS can't play (Ogg Vorbis, Opus): "iOS 暂不支持这种格式" (iOS only).
    case unsupportedFormat
    /// The file couldn't be read.
    case fileUnreadable

    /// A file import's refusal; nil when it was kept.
    init?(_ imported: InboxAudioFiles.Imported) {
        switch imported {
        case .kept: return nil
        case .notAudio: self = .notAudio
        case .unsupportedFormat: self = .unsupportedFormat
        case .tooLarge, .failed: self = .fileUnreadable
        }
    }
}
