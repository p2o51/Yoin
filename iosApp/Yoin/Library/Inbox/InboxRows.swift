import SwiftUI
import YoinShared

/// The Inbox's words (Android strings_inbox.xml, EN and zh-Hans as approved on 12-04), one place.
enum InboxCopy {
    static var tab: String { String(localized: "inbox.tab", defaultValue: "Inbox") }
    static var empty: String { String(localized: "inbox.empty", defaultValue: "Any song you want to hear can wait here") }
    static var addToLibrary: String { String(localized: "inbox.add_to_library", defaultValue: "Add to Library") }
    static var addedToLibrary: String { String(localized: "inbox.added_to_library", defaultValue: "Added to Library") }
    static var notFound: String { String(localized: "inbox.match.not_found", defaultValue: "Not found. Tap to search again") }
    static var searching: String { String(localized: "inbox.match.searching", defaultValue: "Searching…") }
    static var matchAdd: String { String(localized: "inbox.match.add", defaultValue: "Add") }
    static var inLibrary: String { String(localized: "inbox.match.in_library", defaultValue: "In Library") }
    static var matchesHeader: String { String(localized: "inbox.matches_header", defaultValue: "In your accounts") }
    static func tracks(_ n: Int) -> String {
        String.localizedStringWithFormat(NSLocalizedString("inbox.match.tracks %lld", value: "%lld songs", comment: ""), n)
    }
    static var albumKind: String { String(localized: "inbox.kind.album", defaultValue: "Album") }
    static var playlistKind: String { String(localized: "inbox.kind.playlist", defaultValue: "Playlist") }
    static var artistKind: String { String(localized: "inbox.kind.artist", defaultValue: "Artist") }
    static var openInYoin: String { String(localized: "inbox.open_in_yoin", defaultValue: "Open in Yoin") }
    static var matchLater: String { String(localized: "share_inbox.match_later", defaultValue: "Will match later") }

    /// The kind's word ("Album", "Playlist"); nil for a song, whose line starts with its artist.
    static func kind(_ kind: InboxKind) -> String? {
        switch kind {
        case .song: nil
        case .album: albumKind
        case .playlist: playlistKind
        case .artist: artistKind
        case .image: InboxImageCopy.kind
        }
    }

    /// The row's title; a link not read yet is named by its service ("Spotify link").
    static func title(_ entry: InboxEntry) -> String {
        entry.pending ? origin(.link, service: entry.originService).trimmingCharacters(in: .whitespaces) : entry.title
    }

    static func origin(_ origin: InboxOrigin, service: String?) -> String {
        switch origin {
        case .recognized: String(localized: "inbox.source.recognized", defaultValue: "Recognized")
        case .scanned: String(localized: "inbox.source.scanned", defaultValue: "Scanned")
        case .searched: String(localized: "inbox.source.searched", defaultValue: "Searched")
        case .shared: String(format: NSLocalizedString("inbox.source.shared %@", value: "Shared from %@", comment: ""), service ?? "")
        case .link: String(format: NSLocalizedString("inbox.source.link %@", value: "%@ link", comment: ""), service ?? "")
        case .added: String(localized: "inbox.source.added", defaultValue: "Added in Yoin")
        case .text: String(localized: "inbox.source.text", defaultValue: "From text")
        case .file: service.map(InboxOriginalCopy.fileFrom) ?? InboxOriginalCopy.file
        case .picked: InboxImageCopy.picked
        case .pasted: InboxImageCopy.pasted
        }
    }

    /// Android originIcon.
    static func originIcon(_ origin: InboxOrigin) -> String {
        switch origin {
        case .recognized: "mic"
        case .scanned: "qr"
        case .searched: "search"
        case .shared: "share"
        case .link: "link"
        case .added: "add"
        case .text: "article"
        case .file: "music_note"
        case .picked: "image"
        case .pasted: "copy"
        }
    }

    /// Android ageLabel: minutes, hours, yesterday, days, weeks.
    static func age(minutes: Int) -> String {
        func f(_ key: String, _ en: String, _ n: Int) -> String {
            String(format: NSLocalizedString(key, value: en, comment: ""), n)
        }
        if minutes < 60 { return f("inbox.time.minutes %lld", "%lld min ago", max(1, minutes)) }
        if minutes < 60 * 24 { return f("inbox.time.hours %lld", "%lld h ago", minutes / 60) }
        if minutes < 60 * 48 { return String(localized: "inbox.time.yesterday", defaultValue: "Yesterday") }
        if minutes < 60 * 24 * 7 { return f("inbox.time.days %lld", "%lld days ago", minutes / (60 * 24)) }
        return f("inbox.time.weeks %lld", "%lld wk ago", minutes / (60 * 24 * 7))
    }

    static var sheetTitle: String { String(localized: "inbox.sheet.title", defaultValue: "Add to Inbox") }
    // 粘贴链接 (YOI-63, Android #528): the "+" sheet's paste-a-link way in, and the line of services whose links it reads.
    static var paste: String { String(localized: "inbox.sheet.paste", defaultValue: "Paste link") }
    static var pasteHint: String { String(localized: "inbox.sheet.paste_hint", defaultValue: "Paste a music link") }
    static var pasteClipboardEmpty: String {
        String(localized: "inbox.sheet.paste_clipboard_empty", defaultValue: "No music link on the clipboard. Paste one here.")
    }
    static var pasteNoLink: String {
        String(localized: "inbox.sheet.paste_no_link",
               defaultValue: "No music link found. Copy the link from the music app's Share menu.")
    }
    static var sourcesSeparator: String { String(localized: "inbox.sheet.paste_sources_separator", defaultValue: ", ") }
    /// "Works with links from Spotify, Apple Music" (every service named).
    static func sources(_ names: String) -> String {
        String(format: NSLocalizedString("inbox.sheet.paste_sources %@", value: "Works with links from %@", comment: ""), names)
    }
    /// "… and 5 more" (EN counts the rest, [more]) / 「…等 9 个平台的链接」 (zh counts them all, [total]): which one
    /// is the language's own word, `inbox.sheet.paste_sources_count` ("rest" or "all").
    static func sourcesMore(_ names: String, more: Int, total: Int) -> String {
        let counts = String(localized: "inbox.sheet.paste_sources_count", defaultValue: "rest")
        return String(format: NSLocalizedString("inbox.sheet.paste_sources_more %1$@ %2$lld",
                                                value: "Works with links from %1$@ and %2$lld more", comment: ""),
                      names, counts == "all" ? total : more)
    }
    static var songKind: String { String(localized: "inbox.kind.song", defaultValue: "Song") }
    // The share receipt (Android strings_share_inbox.xml), shown in the sheet after a paste.
    static var receiptSaved: String { String(localized: "share_inbox.saved", defaultValue: "Saved to Inbox") }
    static var receiptAlready: String { String(localized: "share_inbox.already", defaultValue: "Already in your Inbox") }
    static var receiptReading: String { String(localized: "share_inbox.reading", defaultValue: "Reading the link…") }
    static var receiptDone: String { String(localized: "share_inbox.done", defaultValue: "Done") }
    static var scan: String { String(localized: "inbox.sheet.scan", defaultValue: "Scan album barcode") }
    static var scanHint: String { String(localized: "inbox.sheet.scan_hint", defaultValue: "CD or vinyl barcode") }
    static var sheetAdd: String { String(localized: "inbox.sheet.add", defaultValue: "Add to Inbox") }
    static var barcodeFound: String { String(localized: "inbox.sheet.barcode_found", defaultValue: "Matched by barcode") }
    static var sheetAdded: String { String(localized: "inbox.sheet.added", defaultValue: "In your Inbox") }
    /// MusicBrainz couldn't be reached: not "no album" (Android inbox_file_offline).
    static var barcodeFailed: String { String(localized: "inbox.sheet.barcode_failed", defaultValue: "Couldn't connect. Try again.") }
    static var barcodeNone: String { String(localized: "inbox.sheet.barcode_none", defaultValue: "No album found for this barcode") }
    static var scanAgain: String { String(localized: "inbox.sheet.scan_again", defaultValue: "Scan again") }
    static var barcodeType: String { String(localized: "inbox.sheet.barcode_type", defaultValue: "Enter barcode digits") }
    /// The typed-digits field's button (not "Scan album barcode": nothing is scanned there).
    static var barcodeLookup: String { String(localized: "inbox.sheet.barcode_lookup", defaultValue: "Look up") }
    static var cardAdd: String { String(localized: "inbox.card.add", defaultValue: "Add to Inbox") }
    static var cardAdded: String { String(localized: "inbox.card.added", defaultValue: "In your Inbox") }
    static var undo: String { String(localized: "inbox.card.undo", defaultValue: "Undo") }

    static var fullBadge: String { String(localized: "inbox.full.badge_cd", defaultValue: "Inbox is full") }
    static var fullTitle: String { String(localized: "inbox.full.title", defaultValue: "Inbox capacity") }
    static func fullBody(_ n: Int) -> String {
        String.localizedStringWithFormat(NSLocalizedString("inbox.full.body %lld",
            value: "The free Inbox holds %lld songs. Once it's full, each new one replaces the oldest.",
            comment: ""), n)
    }
    static var fullOK: String { String(localized: "inbox.full.ok", defaultValue: "OK") }
    static var fullBack: String { String(localized: "inbox.full.back", defaultValue: "Back") }
    static func footnoteCount(_ n: Int, _ limit: Int) -> String {
        String(format: NSLocalizedString("inbox.footnote.count %1$lld %2$lld", value: "%1$lld/%2$lld", comment: ""), n, limit)
    }
    static func footnoteCountSpoken(_ n: Int, _ limit: Int) -> String {
        String(format: NSLocalizedString("inbox.footnote.count_cd %1$lld %2$lld", value: "%1$lld in your Inbox, room for %2$lld",
                                         comment: ""), n, limit)
    }
    static var footnoteLearn: String { String(localized: "inbox.footnote.learn", defaultValue: "Learn more about Yoin Inbox capacity") }
    static var addFailed: String { String(localized: "inbox.add_failed", defaultValue: "Couldn't add to Library") }
    static var archive: String { String(localized: "inbox.archive", defaultValue: "Archive") }
    static var archived: String { String(localized: "inbox.archived", defaultValue: "Archived") }
    static var unarchive: String { String(localized: "inbox.unarchive", defaultValue: "Back to Inbox") }
    static var archiveNote: String {
        String(localized: "inbox.archive_note",
               defaultValue: "Archived items aren't kept in the free Inbox. You can still undo for a few seconds.")
    }
    static var archiveNoteOK: String { String(localized: "inbox.archive_note_ok", defaultValue: "Got it") }
    static var debugUnlimited: String { String(localized: "inbox.debug_unlimited", defaultValue: "Debug · Unlimited Inbox") }

    // YOI-63 (Android #531): 加入收件箱 in the song, album and artist menus, and the notice after it.
    static var menuAdd: String { String(localized: "inbox.menu_add", defaultValue: "Add to Inbox") }
    static var quickAdded: String { String(localized: "inbox.quick_add.added", defaultValue: "Added to Inbox") }
    static var quickMoved: String {
        String(localized: "inbox.quick_add.moved", defaultValue: "Already in your Inbox, moved to the top")
    }
    static var artistOtherAccount: String {
        String(localized: "inbox.artist_other_account",
               defaultValue: "This artist is in another account. Switch to it to open the page.")
    }
}

/// One account's line under an entry (Android InboxAccountState).
enum InboxAccountState: Hashable, Sendable {
    case found(title: String, detail: String?, year: Int?, trackCount: Int?, inLibrary: Bool)
    case notFound
    case searching
}

struct InboxAccountUI: Hashable, Sendable, Identifiable {
    var profileId: String
    var name: String
    var provider: String
    var isActive: Bool
    var state: InboxAccountState
    var id: String { profileId }

    var isFound: Bool { if case .found = state { true } else { false } }
}

/// One account's line under a kept playlist (Android InboxPlaylistAccountUi): "Spotify · Found 62/64", Play, Save.
struct InboxPlaylistAccountUI: Hashable, Sendable, Identifiable {
    var profileId: String
    var name: String
    var provider: String
    var isActive: Bool
    var foundCount: Int
    var totalCount: Int
    var checkedCount: Int
    var isMatching: Bool
    var isQueued: Bool
    var saving: Bool = false
    var id: String { profileId }

    /// Android InboxPlaylistAccountRow's second line.
    var line: String {
        if isMatching { return InboxPlaylistCopy.matchingCount(checkedCount, totalCount) }
        if isQueued { return InboxPlaylistCopy.queued }
        if foundCount > 0 { return InboxPlaylistCopy.foundCount(foundCount, totalCount) }
        if checkedCount > 0 { return InboxPlaylistCopy.noneFound }
        return InboxPlaylistCopy.queued
    }
}

/// The audio an entry carries itself (Inbox phase 2; Android InboxOriginalUi), as its row shows it: a Navidrome share
/// ([from]: its server) or a file ([from]: the app it came from, nil when unknown; [format] "FLAC").
struct InboxOriginalUI: Hashable, Sendable {
    var type: InboxOriginal.Kind
    var from: String?
    var format: String?
    var trackCount: Int
    var downloadable: Bool
    var expired: Bool
    var playable: Bool

    init(_ original: InboxOriginal) {
        type = original.type
        from = original.from
        format = original.format?.uppercased()
        trackCount = original.tracks.count
        downloadable = original.downloadable
        expired = original.expired
        playable = original.playable
    }

    /// Where its audio came from ("Navidrome 分享", "微信文件", "本地文件").
    var sourceLabel: String {
        switch type {
        case .navidromeShare: InboxOriginalCopy.share
        case .file: from.map(InboxOriginalCopy.fileFrom) ?? InboxOriginalCopy.file
        }
    }

    /// What can be done with it now: "可直接播", "已失效", or a file's format ("FLAC").
    var stateLabel: String {
        if expired { return InboxOriginalCopy.expired }
        if type == .file, let format { return format }
        return InboxOriginalCopy.plays
    }

    var icon: String { type == .navidromeShare ? "share" : "music_note" }
}

/// Whether a row's entry is what plays now: its cover shows the playing or paused mark (Android InboxPlayState).
enum InboxPlayState: Hashable, Sendable { case idle, playing, paused }

/// What plays now, as the Inbox needs it (Android InboxNowPlaying): the entry a temporary track plays from
/// ([entryId]), else the track's own id ([provider] and [rawId], a matched own-account version).
struct InboxNowPlaying: Hashable, Sendable {
    var entryId: String?
    var provider: String?
    var rawId: String?
    var isPlaying: Bool

    init?(_ track: PlayableTrack?, isPlaying: Bool) {
        guard let track else { return nil }
        entryId = InboxTemporaryTracks.entryId(of: track)
        provider = track.provider
        rawId = track.id
        self.isPlaying = isPlaying
    }
}

/// One row as the page shows it (Android InboxRowUi): the entry with one line per account, the one in use first.
struct InboxRowUI: Hashable, Sendable, Identifiable {
    var entry: InboxEntry
    var accounts: [InboxAccountUI]
    /// A playlist whose songs are kept (`InboxEntry.keepsSongs`): one line per account, the one in use first.
    var playlistAccounts: [InboxPlaylistAccountUI] = []
    /// Its songs being matched now: the row's ring ("32/64").
    var progress: InboxPlaylistProgress? = nil
    /// Audio of its own (a Navidrome share, a file shared in): it plays before it is kept anywhere (Inbox phase 2).
    var original: InboxOriginalUI? = nil
    /// It is what plays now.
    var playState: InboxPlayState = .idle
    var id: String { entry.id }

    /// The account in use has it: the row's 加入资料库 (button and pull) is on.
    /// Only a song or an album goes to a library (an artist put in from a menu keeps its own account's match, to
    /// open its page there, not to add it).
    var canAddHere: Bool { entry.kind.matchable && (accounts.first(where: \.isActive)?.isFound ?? false) }

    /// A tap on its cover plays it: its own audio, else the version the account in use has.
    var canPlay: Bool {
        original?.playable == true || (canAddHere && (entry.kind == .song || entry.kind == .album)) || playState != .idle
    }

    /// One of the accounts found it: there is a library to keep it in (收到我的资料库 lists it).
    var hasDestination: Bool {
        accounts.contains(where: \.isFound) || playlistAccounts.contains { $0.foundCount > 0 }
    }

    /// Its own audio is several songs (an album or a playlist shared): ▶ opens their list.
    var opensTrackList: Bool { (original?.trackCount ?? 0) > 1 }

    /// Android inboxRows: an account the entry hasn't been looked for in yet, or is being looked for in now,
    /// reads as searching. [originals] and [nowPlaying] give a row its own audio and its playing mark (Inbox phase 2).
    static func rows(_ items: [InboxItem], accounts: [InboxAccount], activeId: String?,
                     searching: Set<InboxSearchKey>,
                     playlistMatches: [String: [String: InboxPlaylistMatch]] = [:],
                     active: InboxPlaylistProgress? = nil, pending: Set<String> = [],
                     saving: Set<InboxSearchKey> = [], originals: [String: InboxOriginal] = [:],
                     nowPlaying: InboxNowPlaying? = nil) -> [InboxRowUI] {
        let ordered = accounts.filter { $0.id == activeId } + accounts.filter { $0.id != activeId }
        return items.map { item in
            let live = active?.entryId == item.entry.id ? active : nil
            let known = playlistMatches[item.entry.id] ?? [:]
            let playlistAccounts: [InboxPlaylistAccountUI] = !item.entry.keepsSongs ? [] : ordered.map { account in
                let match = known[account.id]
                let matching = live?.profileId == account.id
                return InboxPlaylistAccountUI(
                    profileId: account.id, name: account.name, provider: account.provider,
                    isActive: account.id == activeId, foundCount: match?.foundCount ?? 0,
                    totalCount: matching ? (live?.total ?? 0) : (match?.effectiveTotal ?? 0),
                    checkedCount: matching ? (live?.done ?? 0) : (match?.checkedCount ?? 0),
                    isMatching: matching, isQueued: !matching && match == nil && pending.contains(item.entry.id),
                    saving: saving.contains(InboxSearchKey(entryId: item.entry.id, profileId: account.id)))
            }
            return InboxRowUI(entry: item.entry, accounts: ordered.map { account in
                let match = item.matches[account.id]
                let state: InboxAccountState
                if searching.contains(InboxSearchKey(entryId: item.entry.id, profileId: account.id)) || match == nil {
                    state = .searching
                } else if let f = match?.found {
                    state = .found(title: f.title, detail: f.detail, year: f.year, trackCount: f.trackCount, inLibrary: f.inLibrary)
                } else {
                    state = .notFound
                }
                return InboxAccountUI(profileId: account.id, name: account.name, provider: account.provider,
                                      isActive: account.id == activeId, state: state)
            }, playlistAccounts: playlistAccounts, progress: live,
               original: originals[item.entry.id].map(InboxOriginalUI.init),
               playState: playState(item, activeId: activeId, nowPlaying: nowPlaying))
        }
    }

    /// Whether [item] is what plays now: its own audio, or the version its active account found (Android playStateOf).
    static func playState(_ item: InboxItem, activeId: String?, nowPlaying: InboxNowPlaying?) -> InboxPlayState {
        guard let nowPlaying else { return .idle }
        let here: Bool
        if let entryId = nowPlaying.entryId {
            here = entryId == item.entry.id
        } else if let activeId, let match = item.matches[activeId], let found = match.found {
            here = item.entry.kind == .song && match.provider == nowPlaying.provider && found.mediaId == nowPlaying.rawId
        } else {
            here = false
        }
        guard here else { return .idle }
        return nowPlaying.isPlaying ? .playing : .paused
    }

    /// "Title · album" for a song; "Title · year · 14 songs" for an album (Android foundLine).
    static func foundLine(title: String, detail: String?, year: Int?, trackCount: Int?) -> String {
        let count = trackCount.map(InboxCopy.tracks)
        let parts: [String?] = count != nil || (year != nil && (detail ?? "").isEmpty)
            ? [title, year.map(String.init), count] : [title, detail]
        return parts.compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · ")
    }
}

/// An entry's cover: a public one, else a Subsonic cover the account in use can draw, else a quiet placeholder.
@MainActor
enum InboxCovers {
    static func palette(_ entry: InboxEntry, store: LibraryStore, activeId: String?) -> CoverPalette {
        if let demo = InboxDemo.palette(entry) { return demo }
        var palette = cover(entry, store: store, activeId: activeId)
        // A playlist with no artwork: its letter cover (Android's Inbox rows).
        if entry.kind == .playlist { palette.letterName = InboxCopy.title(entry) }
        return palette
    }

    private static func cover(_ entry: InboxEntry, store: LibraryStore, activeId: String?) -> CoverPalette {
        // A file shared in keeps its embedded cover beside its copy (`InboxAudioFiles.resolve`).
        if let url = InboxAudioFiles.resolve(entry.artworkUrl) { return AppleMusicMapping.palette(url, key: entry.id) }
        if let key = entry.coverKey, entry.coverProfileId == activeId, store.client != nil {
            return store.placeholderPalette(coverId: key)
        }
        return AppleMusicMapping.palette(nil, key: entry.dedupeKey)
    }

    /// The provider's service glyph (Android providerGlyph).
    static func glyph(_ provider: String) -> String {
        switch provider {
        case SpotifyMapping.provider: Profile.Service.spotify.glyph
        case AppleMusicMapping.provider: Profile.Service.appleMusic.glyph
        default: Profile.Service.subsonic.glyph
        }
    }
}

/// The cover on its shape: a song's circle, an album's rounded square (the iOS bare-cover rule, as in Library).
struct InboxCover: View {
    var kind: InboxKind
    var palette: CoverPalette
    /// Nil: as wide as it is given, square (a scrapbook sticker).
    var size: CGFloat?
    var stroke: Color

    var body: some View {
        // A song and an artist round, an album and a playlist the rounded square (Library's shapes).
        let shape = LibraryCoverShape(round: kind == .song || kind == .artist)
        Color.clear
            .frame(width: size, height: size)
            .aspectRatio(1, contentMode: .fit)
            .overlay { CoverArt(palette: palette, cornerRadius: 0, seed: 0) }
            .clipShape(shape)
            .overlay { shape.strokeBorder(stroke.opacity(0.08), lineWidth: 0.5) }
            .accessibilityHidden(true)
    }
}
