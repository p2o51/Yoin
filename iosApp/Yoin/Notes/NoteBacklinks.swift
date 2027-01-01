import Foundation
import YoinShared

/*
 * 被提及 / Mentioned in (Android data/notes/NoteBacklinks.kt): for an album, every song note, album note and
 * album review of the account in use that mentions the album or one of its songs, newest first. A mention on
 * the album's own provider counts by id (and, on Spotify / Apple Music, by name when the id differs: library vs
 * catalogue ids, reissues); one on another provider by name (MentionMatcher through YoinNoteReader). Writings
 * on the album itself (its review, its album notes, its songs' notes) are left out: they are on that page.
 *
 * YOI-100: another account's writings on this device count too, but only for a mention that clearly names this
 * account's item ([countsAcrossAccounts]: the same service and a catalogue id, or an `acc` naming this account);
 * such a clipping carries its account ([BacklinkElsewhere]): its cover is read there and a tap switches there first.
 */

/// The album a Mentioned in section is for; [tracks] count toward it.
struct BacklinkAlbum: Equatable {
    struct Song: Equatable {
        var id: String
        var title: String
        var artist: String?
    }

    var provider: String
    var id: String
    var title: String
    var artist: String?
    var tracks: [Song]
}

/// The song a track-level Mentioned in hint is for (Android BacklinkTarget.Track).
struct BacklinkTrack: Equatable {
    var provider: String
    var id: String
    var title: String
    var artist: String?
    var album: String? = nil
}

/// Where a backlink was written (all on the account's own provider).
enum BacklinkSource: Hashable {
    /// [albumId]: the song's album when Yoin knows it (a play); [coverKey]: a play's stored cover.
    case songNote(noteId: String, trackId: String, title: String, artist: String, positionMs: Int64?,
                  albumId: String?, coverKey: String?)
    case albumNote(noteId: String, albumId: String, albumName: String, artist: String)
    /// [albumName] / [artist]: as the loaded album, Yoin's plays or album notes know them; nil when none does.
    case review(albumId: String, albumName: String?, artist: String?)

    /// The album it sits on, when known.
    var albumId: String? {
        switch self {
        case .songNote(_, _, _, _, _, let albumId, _): albumId
        case .albumNote(_, let albumId, _, _): albumId
        case .review(let albumId, _, _): albumId
        }
    }

    /// A stable order for writings written at the same moment.
    var sortKey: String {
        switch self {
        case .songNote(let id, _, _, _, _, _, _): "n:\(id)"
        case .albumNote(let id, _, _, _): "a:\(id)"
        case .review(let albumId, _, _): "r:\(albumId)"
        }
    }
}

/// Another account a writing was written in (YOI-100): who it is (the switch notice names it) and the cover key
/// that account's plays kept for the writing's song or album.
struct BacklinkElsewhere: Equatable {
    var owner: NoteMentionOwner
    var coverKey: String?
}

/// One writing as the backlink search reads it. [elsewhere]: another account's; nil: the account in use's.
struct BacklinkWriting: Equatable {
    var source: BacklinkSource
    var text: String
    /// Epoch ms.
    var at: Int64
    var elsewhere: BacklinkElsewhere? = nil
    /// When a note's words were last changed ([at] is when it was written).
    var editedAt: Int64? = nil
}

/// One Mentioned in clipping: the writing, a one-line [snippet] and where the names pointing here sit in it
/// ([marks], UTF-16 offsets into [snippet]).
struct NoteBacklink: Identifiable, Equatable {
    var source: BacklinkSource
    var text: String
    var snippet: String
    var at: Int64
    var marks: [Range<Int>]
    /// Written in another account (YOI-100); nil: the account in use's.
    var elsewhere: BacklinkElsewhere? = nil

    var id: String { (elsewhere.map { "\($0.owner.profileId)|" } ?? "") + source.sortKey }
}

enum NoteBacklinks {
    /// Services whose same-service mentions with another id are matched by name too (Android BacklinkNameMatchedServices).
    static let nameMatchedServices: Set<String> = [SpotifyMapping.provider, AppleMusicMapping.provider]

    /// The writings among [writings] that mention [album], newest first. Pure. [accountKey]: the account in use's
    /// key (MentionAccountKeys), what another account's mention has to name ([countsAcrossAccounts]).
    static func find(_ writings: [BacklinkWriting], album: BacklinkAlbum, accountKey: String? = nil) -> [NoteBacklink] {
        find(writings, owns: { owns(album, $0) }) { writing, mention in
            (writing.elsewhere == nil || countsAcrossAccounts(mention, provider: album.provider, accountKey: accountKey))
                && isMentioned(album, by: mention)
        }
    }

    /// Whether [mention], written in another account on this device, names an item of the account in use (YOI-100,
    /// Android BacklinkTarget.countsAcrossAccounts): [provider]'s service, and an id that is the same item on every
    /// account (Spotify, an Apple Music catalogue id) or an `acc` naming this account. A Subsonic id without `acc`
    /// meant the writer's own server; another service's item is another account's thing, never matched by name.
    static func countsAcrossAccounts(_ mention: YoinNoteMention, provider: String, accountKey: String?) -> Bool {
        guard mention.provider == provider else { return false }
        if MentionAccounts.shared.idIsGlobal(provider: mention.provider, id: mention.id) { return true }
        guard let accountKey else { return false }
        return mention.account == accountKey
    }

    /// The writings that [points] at, newest first; one on the target's own page ([owns]) only when it is another
    /// account's.
    private static func find(_ writings: [BacklinkWriting], owns: (BacklinkSource) -> Bool,
                             points: (BacklinkWriting, YoinNoteMention) -> Bool) -> [NoteBacklink] {
        let reader = YoinNoteReader.shared
        let links = writings
            .filter { ($0.elsewhere != nil || !owns($0.source)) && reader.hasMentions(text: $0.text) }
            .compactMap { writing -> NoteBacklink? in
                guard reader.mentions(text: writing.text).contains(where: { points(writing, $0) }) else { return nil }
                let snippet = reader.snippetWithMentions(text: writing.text)
                let marks = snippet.mentions.filter { points(writing, $0.mention) }
                    .map { Int($0.start)..<Int($0.end) }
                return NoteBacklink(source: writing.source, text: writing.text, snippet: snippet.text, at: writing.at,
                                    marks: marks, elsewhere: writing.elsewhere)
            }
            .sorted { $0.at != $1.at ? $0.at > $1.at : $0.id < $1.id }
        return withoutCopies(links, among: writings)
    }

    /// Whether [mention] points at [album] or one of its songs (Android BacklinkTarget.isMentionedBy).
    static func isMentioned(_ album: BacklinkAlbum, by mention: YoinNoteMention) -> Bool {
        let sameProvider = mention.provider == album.provider
        if sameProvider {
            switch mention.kind {
            case .album where mention.id == album.id: return true
            case .track where album.tracks.contains(where: { $0.id == mention.id }): return true
            default: break
            }
            if !nameMatchedServices.contains(album.provider) { return false }
        }
        let reader = YoinNoteReader.shared
        switch mention.kind {
        case .album:
            return reader.namesMatchAlbum(mention: mention, title: album.title, artist: album.artist)
        case .track:
            return reader.trackMentionOnAlbum(mention: mention, albumTitle: album.title, albumArtist: album.artist)
                || album.tracks.contains {
                    reader.namesMatchTrack(mention: mention, title: $0.title, artist: $0.artist ?? album.artist,
                                           album: album.title)
                }
        default:
            return false
        }
    }

    /// The writings among [writings] that mention [track], newest first. Pure.
    static func find(_ writings: [BacklinkWriting], track: BacklinkTrack, accountKey: String? = nil) -> [NoteBacklink] {
        find(writings, owns: { owns(track, $0) }) { writing, mention in
            (writing.elsewhere == nil || countsAcrossAccounts(mention, provider: track.provider, accountKey: accountKey))
                && isMentioned(track, by: mention)
        }
    }

    /// Whether [mention] points at [track] (Android BacklinkTarget.Track.isMentionedBy).
    static func isMentioned(_ track: BacklinkTrack, by mention: YoinNoteMention) -> Bool {
        guard mention.kind == .track else { return false }
        let sameProvider = mention.provider == track.provider
        if sameProvider {
            if mention.id == track.id { return true }
            if !nameMatchedServices.contains(track.provider) { return false }
        }
        return YoinNoteReader.shared.namesMatchTrack(mention: mention, title: track.title,
                                                     artist: track.artist, album: track.album)
    }

    /// A writing already on the track's own note page.
    private static func owns(_ track: BacklinkTrack, _ source: BacklinkSource) -> Bool {
        if case .songNote(_, let trackId, _, _, _, _, _) = source {
            return trackId == track.id
        }
        return false
    }

    /// A writing already on the album's own page.
    private static func owns(_ album: BacklinkAlbum, _ source: BacklinkSource) -> Bool {
        switch source {
        case .albumNote(_, let albumId, _, _), .review(let albumId, _, _):
            return albumId == album.id
        case .songNote(_, let trackId, _, _, _, let albumId, _):
            return albumId == album.id || album.tracks.contains { $0.id == trackId }
        }
    }

    // MARK: The account's writings

    /// The account in use's song notes, album notes and reviews on [provider] (read in a body: a change redraws).
    @MainActor
    static func writings(provider: String, scope: String) -> [BacklinkWriting] {
        let history = HistoryStore.shared
        let plays = history.plays(scope: scope, provider: provider)
        var out: [BacklinkWriting] = []
        for n in NotesStore.shared.notes where n.provider == provider && YoinNoteReader.shared.hasMentions(text: n.content) {
            let play = history.mostRecentPlay(scope: scope, provider: provider, songId: n.trackId)
            let albumId = play?.albumId.flatMap { $0.isEmpty || $0.hasPrefix("song:") ? nil : $0 }
            out.append(BacklinkWriting(source: .songNote(noteId: n.id, trackId: n.trackId, title: n.title, artist: n.artist,
                                                         positionMs: n.positionMs, albumId: albumId, coverKey: play?.coverKey),
                                       text: n.content, at: n.createdAt, editedAt: n.updatedAt))
        }
        let albumNotes = AlbumNotesStore.shared.notes(provider: provider)
        for n in albumNotes where YoinNoteReader.shared.hasMentions(text: n.content) {
            out.append(BacklinkWriting(source: .albumNote(noteId: n.id, albumId: n.albumId, albumName: n.albumName,
                                                          artist: n.artist),
                                       text: n.content, at: n.createdAt, editedAt: n.updatedAt))
        }
        for r in AlbumMemoryStore.shared.albums.values where r.provider == provider {
            guard let review = r.review, YoinNoteReader.shared.hasMentions(text: review) else { continue }
            let loaded = AppModel.shared.store.album(r.albumId)
            let play = plays.last { $0.albumId == r.albumId }
            let note = albumNotes.first { $0.albumId == r.albumId }
            let name = loaded?.title ?? play?.album ?? note?.albumName
            let artist = loaded?.artist ?? play?.artist ?? note?.artist
            out.append(BacklinkWriting(source: .review(albumId: r.albumId, albumName: name?.isEmpty == false ? name : nil,
                                                       artist: artist?.isEmpty == false ? artist : nil),
                                       text: review, at: r.reviewUpdatedAt ?? r.updatedAt))
        }
        return out
    }

    /// Every other account's song notes, album notes and reviews holding a mention (YOI-100), each marked with its
    /// account. [here]: the account in use's own writings (another account's review on the same album id stays).
    @MainActor
    static func elsewhereWritings(excluding here: [BacklinkWriting]) -> [BacklinkWriting] {
        let model = AppModel.shared
        guard model.store.isReal else { return [] }
        let profiles = model.profiles
        let history = HistoryStore.shared
        var seenAccounts: Set<LedgerAccount> = []
        if let active = profiles.active.flatMap(MemoryLedgerSource.account(of:)) {
            seenAccounts.insert(active)
        }
        var out: [BacklinkWriting] = []
        for p in profiles.profiles where p.id != profiles.activeId {
            guard let account = MemoryLedgerSource.account(of: p),
                  seenAccounts.insert(account).inserted else { continue }
            let owner = NoteMentionOwner(profileId: p.id, provider: PlaylistBackups.provider(of: p),
                                         key: MentionAccountKeys.key(of: p), name: p.title)
            out += writings(owner: owner, account: account, notes: NotesStore.shared.everyAccount,
                            albumNotes: AlbumNotesStore.shared.everyAccount, reviews: AlbumMemoryStore.shared.everyAlbum,
                            plays: history.plays(scope: MemoryLedgerSource.historyScope(account), provider: account.provider))
        }
        return dedupElsewhere(out, excluding: here, activeProfileId: profiles.activeId)
    }

    /// Drops only writings that match both account and source in [here]; another account's review with the same
    /// album id (`r:<albumId>`) is a distinct account's writing and stays (YOI-100). Pure.
    static func dedupElsewhere(_ other: [BacklinkWriting], excluding here: [BacklinkWriting],
                               activeProfileId: String?) -> [BacklinkWriting] {
        let seen = Set(here.map { "\(activeProfileId ?? "")|\($0.source.sortKey)" })
        return other.filter { w in
            let scope = w.elsewhere?.owner.profileId ?? activeProfileId ?? ""
            return !seen.contains("\(scope)|\(w.source.sortKey)")
        }
    }

    /// [account]'s writings holding a mention among every account's rows, marked as [owner]'s. Pure.
    static func writings(owner: NoteMentionOwner, account: LedgerAccount, notes: [SongNote],
                         albumNotes: [AlbumNote], reviews: [AlbumMemoryStore.AlbumRecord],
                         plays: [PlayEvent]) -> [BacklinkWriting] {
        let reader = YoinNoteReader.shared
        func mine(_ provider: String, _ scope: String?) -> Bool { provider == account.provider && scope == account.scope }
        func album(_ id: String?) -> String? { id.flatMap { $0.isEmpty || $0.hasPrefix("song:") ? nil : $0 } }
        let lastSongPlay = Dictionary(plays.map { ($0.songId, $0) }, uniquingKeysWith: { a, b in a.startedAt >= b.startedAt ? a : b })
        let lastAlbumPlay = Dictionary(plays.compactMap { p in album(p.albumId).map { ($0, p) } },
                                       uniquingKeysWith: { a, b in a.startedAt >= b.startedAt ? a : b })
        var out: [BacklinkWriting] = []
        for n in notes where mine(n.provider, n.scope) && reader.hasMentions(text: n.content) {
            let play = lastSongPlay[n.trackId]
            out.append(BacklinkWriting(source: .songNote(noteId: n.id, trackId: n.trackId, title: n.title, artist: n.artist,
                                                         positionMs: n.positionMs, albumId: album(play?.albumId),
                                                         coverKey: play?.coverKey),
                                       text: n.content, at: n.createdAt,
                                       elsewhere: BacklinkElsewhere(owner: owner, coverKey: play?.coverKey), editedAt: n.updatedAt))
        }
        let ownNotes = albumNotes.filter { mine($0.provider, $0.scope) }
        for n in ownNotes where reader.hasMentions(text: n.content) {
            out.append(BacklinkWriting(source: .albumNote(noteId: n.id, albumId: n.albumId, albumName: n.albumName,
                                                          artist: n.artist),
                                       text: n.content, at: n.createdAt,
                                       elsewhere: BacklinkElsewhere(owner: owner, coverKey: lastAlbumPlay[n.albumId]?.coverKey),
                                       editedAt: n.updatedAt))
        }
        for r in reviews where mine(r.provider, r.scope) {
            guard let review = r.review, reader.hasMentions(text: review) else { continue }
            let play = lastAlbumPlay[r.albumId]
            let note = ownNotes.first { $0.albumId == r.albumId }
            let name = play?.album.nonBlank ?? note?.albumName.nonBlank
            let artist = play?.artist.nonBlank ?? note?.artist.nonBlank
            out.append(BacklinkWriting(source: .review(albumId: r.albumId, albumName: name, artist: artist),
                                       text: review, at: r.reviewUpdatedAt ?? r.updatedAt,
                                       elsewhere: BacklinkElsewhere(owner: owner, coverKey: play?.coverKey)))
        }
        return out
    }

    /// The account in use's key (what another account's mention names with `acc`); nil when not known.
    @MainActor
    private static func activeKey() -> String? {
        let profiles = AppModel.shared.profiles
        return profiles.activeId.flatMap { profiles.profile($0) }.flatMap { MentionAccountKeys.key(of: $0) }
    }

    /// The Mentioned in clippings for [album] on the account in use (the mock library reads its own "mock" notes),
    /// other accounts' writings that name it included (YOI-100).
    @MainActor
    static func current(_ album: Album) -> [NoteBacklink] {
        let store = AppModel.shared.store
        let provider = album.id.provider
        guard provider == (store.isReal ? store.provider : "mock") else { return [] }
        let target = BacklinkAlbum(provider: provider, id: album.id.rawId, title: album.title, artist: album.artist,
                                   tracks: album.tracks.map { .init(id: $0.id.rawId, title: $0.title, artist: $0.artist) })
        let here = writings(provider: provider, scope: store.isReal ? store.historyScope : "")
        return find(here + elsewhereWritings(excluding: here), album: target, accountKey: activeKey())
    }

    /// The Mentioned in clippings for a single track on the account in use (Now Playing empty Note pane).
    @MainActor
    static func currentTrack(provider: String, id: String, title: String, artist: String?, album: String?) -> [NoteBacklink] {
        let store = AppModel.shared.store
        guard !id.isEmpty, provider == (store.isReal ? store.provider : "mock") else { return [] }
        let target = BacklinkTrack(provider: provider, id: id, title: title, artist: artist, album: album)
        let here = writings(provider: provider, scope: store.isReal ? store.historyScope : "")
        return find(here + elsewhereWritings(excluding: here), track: target, accountKey: activeKey())
    }
}
