import Foundation

/*
 * The Inbox (收件箱, docs/design.md › Inbox; Android data/inbox/InboxModels.kt): a short to-listen list living as
 * the first chip of Library. Local to this device only: it never syncs, and neither cloud sync nor a backup
 * export reads it (owner 2026-12-04). What is kept is provider-neutral; where each entry is in each of the
 * listener's accounts is an [InboxMatch], one per account.
 */

enum InboxKind: String, Codable, Sendable, CaseIterable {
    case song, album
    /// A shared playlist or artist link (Android #493, YOI-46): kept as one entry, never matched per account as a
    /// whole (it lives on one service), opened in Yoin from its row. A NetEase / QQ Music playlist's songs, and a list
    /// split from text, are kept beside it and matched song by song (`InboxEntry.keepsSongs`, YOI-63).
    case playlist, artist
    /// A screenshot or photo (YOI-97, the Inbox as a scrapbook): kept as a picture, its text read on the device and the
    /// songs it names found in the listener's accounts (`InboxImage`). Not matched itself, and not added to a library:
    /// the songs found in it are.
    case image

    /// Matched in every account and taken into a library (a song or an album).
    var matchable: Bool { self == .song || self == .album }

    /// A kind this build doesn't know (one a later build wrote) reads as a song, as Android's `fromToken` does, so
    /// one new kind never makes the whole Inbox unreadable.
    init(from decoder: any Decoder) throws {
        let raw = try decoder.singleValueContainer().decode(String.self)
        self = InboxKind(rawValue: raw) ?? .song
    }
}

/// How an entry came in: its small mark and word on the row ("搜索 · 12 分钟前").
enum InboxOrigin: String, Codable, Sendable, CaseIterable {
    /// Typed into the "+" sheet's search.
    case searched
    /// An album's barcode, scanned from the "+" sheet.
    case scanned
    /// Shared into Yoin from another app's share sheet.
    case shared
    /// A music link Yoin noticed on the clipboard.
    case link
    /// Heard around the listener (song recognition, ShazamKit).
    case recognized
    /// Put in from one of Yoin's own menus (a song's, an album's or an artist's 加入收件箱, YOI-63 / Android #531):
    /// "Added in Yoin".
    case added
    /// An audio file shared in from another app or Files (Inbox phase 2, Android `file`): copied into the app's Inbox
    /// folder and playable at once, its title and artist from the file's tags (else its name). A build before it
    /// reads the token as Searched.
    case file
    /// A song list pasted or shared in as plain text and split into songs on the phone (Inbox phase 1, #yoin:#120):
    /// kept as a playlist entry with its songs, matched like a shared NetEase / QQ Music playlist. "From text". A
    /// build before it reads the token as Searched.
    case text
    /// Picked from the device's photos in the Inbox itself (YOI-97).
    case picked
    /// Pasted from the clipboard in the Inbox itself (an image copied, YOI-97).
    case pasted
    /// A photo taken in the add panel (YOI-182, Android `camera`): kept as a picture unless a code in it named what it
    /// is. A build before it reads the token as Searched.
    case camera
    /// Typed into the add panel's field (YOI-182, Android `typed`): words that were no link and no song list, a song
    /// found for them. A build before it reads the token as Searched.
    case typed

    /// A token this build doesn't know (one a later build wrote) reads as Searched, as Android's `fromToken` does,
    /// so one new way in never makes the whole Inbox unreadable.
    init(from decoder: any Decoder) throws {
        let raw = try decoder.singleValueContainer().decode(String.self)
        self = InboxOrigin(rawValue: raw) ?? .searched
    }
}

/// How the Inbox ships while there is no purchase (Android InboxReleaseMode, #473): the one switch,
/// `InboxRelease.mode`.
enum InboxReleaseMode: Sendable {
    /// The free rolling Inbox of `InboxCapacity.freeLimit`: full state, footnote and capacity page, no purchase.
    case cap10
    /// No cap at all: nothing evicted, no full mark, footnote or capacity page; archived entries are kept.
    case unlimited
}

/// The Inbox's release settings (Android InboxRelease). 0.6.4 / 0.6.5 ship without any payment UI (owner 12-04):
/// [showsPurchase] is off, so the capacity page only explains the rolling Inbox. A debug build can flip unlimited
/// on and off (`InboxEntitlement.setDebugUnlimited`).
enum InboxRelease {
    static let mode: InboxReleaseMode = .cap10
    /// The capacity page's price line, unlock button and "you could unlock" line. Off until billing is wired.
    static let showsPurchase = false
}

/// Ways in not offered yet, each behind one switch (Android InboxFeatures).
enum InboxFeatures {
    /// Song recognition (听歌识曲): ShazamKit, native on iOS (Android #488). The demo recognizer is DEBUG only.
    static let recognitionEnabled = true
}

/// How much the Inbox holds (Android InboxCapacity). The free Inbox is a rolling queue of [freeLimit]: adding past
/// it quietly lets the oldest go, never blocking the add. [weight] is what one entry counts for (owner 2026-12-04:
/// an album counts as one, like a song).
enum InboxCapacity {
    static let freeLimit = 10

    static func weight(_ kind: InboxKind) -> Int {
        switch kind {
        // A screenshot is one thing in the scrapbook, like a song.
        case .song, .album, .playlist, .artist, .image: 1
        }
    }

    /// The cap in force, or nil for none.
    static func limit(unlimited: Bool) -> Int? { unlimited ? nil : freeLimit }
}

/// Where an entry is in one account (Android InboxMatch).
struct InboxMatch: Codable, Hashable, Sendable {
    enum State: Codable, Hashable, Sendable {
        /// [mediaId] raw in the provider's namespace; [detail] the album (a song) or artist (an album).
        case found(mediaId: String, title: String, detail: String?, year: Int? = nil, trackCount: Int? = nil,
                   inLibrary: Bool = false)
        case notFound
    }

    var provider: String
    var state: State

    var found: (mediaId: String, title: String, detail: String?, year: Int?, trackCount: Int?, inLibrary: Bool)? {
        if case let .found(m, t, d, y, c, l) = state { return (m, t, d, y, c, l) }
        return nil
    }

    /// The same match, marked as in that account's library.
    func inLibrary() -> InboxMatch {
        guard case let .found(m, t, d, y, c, _) = state else { return self }
        return InboxMatch(provider: provider, state: .found(mediaId: m, title: t, detail: d, year: y, trackCount: c,
                                                            inLibrary: true))
    }
}

/// The account a draft was found in and the match there (a search hit on the account in use).
struct InboxKnownMatch: Hashable, Sendable {
    var profileId: String
    var match: InboxMatch
}

/// Something about to be added (Android InboxDraft).
struct InboxDraft: Hashable, Sendable {
    var kind: InboxKind
    var title: String
    var artist: String
    var album: String? = nil
    /// A public cover URL (a link's artwork, Spotify / Apple Music covers); never one carrying credentials.
    var artworkUrl: String? = nil
    /// A Subsonic cover id in [coverProfileId]'s server (its URL carries the credentials, so it isn't kept).
    var coverKey: String? = nil
    var coverProfileId: String? = nil
    var isrc: String? = nil
    var upc: String? = nil
    var durationSec: Int? = nil
    var origin: InboxOrigin
    var originService: String? = nil
    var originProvider: String? = nil
    var originId: String? = nil
    var known: InboxKnownMatch? = nil
    /// The link it was shared as (canonical), for Open in Yoin and the share's dedupe.
    var linkUrl: String? = nil
}

/// One thing kept in the Inbox (Android InboxEntryRow). A row outlives its time in the list: [state] says whether
/// it is still listed, went to a library, rolled off the bottom of a full Inbox, was archived on the unlimited
/// Inbox (kept under 已归档) or on the free one (gone from the listener's view, kept only as a date for 回响).
/// [addedAt] (first found) stays put; [listedAt] is its place in the list, newest first.
struct InboxEntry: Codable, Hashable, Sendable, Identifiable {
    enum State: String, Codable, Sendable {
        case inbox, library, evicted, archived, discarded
    }

    var id: String
    var kind: InboxKind
    var title: String
    var artist: String
    var album: String?
    var artworkUrl: String?
    var coverKey: String?
    var coverProfileId: String?
    var isrc: String?
    var upc: String?
    var durationSec: Int?
    var origin: InboxOrigin
    var originService: String?
    var originProvider: String?
    var originId: String?
    /// The music link it was shared as (canonical URL; Android `linkUrl`, Room v42). nil for every other way in.
    var linkUrl: String? = nil
    var dedupeKey: String
    var state: State
    /// Epoch ms.
    var addedAt: Int64
    var listedAt: Int64
    var updatedAt: Int64

    /// A shared link not read yet: named by its service ("Spotify link"), "Will match later".
    var pending: Bool { linkUrl != nil && title.isEmpty }
    /// Opens in Yoin from its row instead of going to a library: a playlist, an artist, a link not read yet.
    var opensFromLink: Bool { linkUrl != nil && (pending || !kind.matchable) }
    /// An artist put in from a menu with no public link (a Navidrome artist, YOI-63): its row opens Yoin's own
    /// artist page in the account it was added from.
    var opensArtistPage: Bool { kind == .artist && linkUrl == nil && originId != nil }
    /// The row's end button and 在 Yoin 中打开 open it in Yoin (a link, or an artist's own page).
    var opensInYoin: Bool { opensFromLink || opensArtistPage }
    /// A playlist whose songs Yoin keeps beside it (`InboxPlaylist`) and looks for in each account (Android
    /// `keepsSongs`): a NetEase / QQ Music playlist read from its link, or a list split from text. It opens as its
    /// songs' page, not the service's.
    var keepsSongs: Bool {
        kind == .playlist && !pending && (origin == .text || InboxPlaylist.readsSongs(linkUrl) || fromNavidromeShare)
    }
}

/// A listed entry with its matches by profile id.
struct InboxItem: Hashable, Sendable, Identifiable {
    var entry: InboxEntry
    var matches: [String: InboxMatch]
    var id: String { entry.id }
}

/// What an add did, for its Undo: the entry's id, whether it is new, what it was before (a re-add), what rolled off.
struct InboxAddResult: Hashable, Sendable {
    var entryId: String
    var created: Bool
    var previous: InboxEntry?
    var evicted: [InboxEntry]
    var evictedIds: [String] { evicted.map(\.id) }
    /// It was in the list already (not archived, not gone to a library): the add only moved it to the top
    /// (Android `wasListed`).
    var wasListed: Bool { previous?.state == .inbox }
}

/// What an archive did, for its Undo: the row as it was, and whether it is kept (unlimited) or gone (free).
struct InboxArchiveResult: Hashable, Sendable {
    var entryId: String
    var kept: Bool
    var previous: InboxEntry
    /// The entry's matches before the archive (the free Inbox drops them), so Undo brings them back too.
    var previousMatches: [String: InboxMatch] = [:]
}

/// An entry found on this month-day [yearsAgo] years ago (回响 / Echoes: "N 年前的今天 · 你发现了"; data only).
struct InboxFind: Hashable, Sendable {
    var entry: InboxEntry
    var yearsAgo: Int
}

/// The same thing added twice is one entry: kind, title and artist folded (case, width, accents, spaces).
enum InboxDedupe {
    static func key(_ kind: InboxKind, _ title: String, _ artist: String) -> String {
        "\(kind.rawValue)|\(fold(title))|\(fold(artist))"
    }

    /// Whether [query]'s words all appear in [fields] (folded the same way): the archive's search.
    static func matches(_ query: String, _ fields: String?...) -> Bool {
        let words = fold(query).split(separator: " ").map(String.init).filter { !$0.isEmpty }
        guard !words.isEmpty else { return false }
        let haystack = fields.compactMap { $0 }.map(fold).joined(separator: " ")
        return words.allSatisfy { haystack.contains($0) }
    }

    /// NFKD, combining marks dropped, lower-cased, runs of white space as one space (Android `fold`).
    static func fold(_ text: String) -> String {
        let decomposed = text.decomposedStringWithCompatibilityMapping
        let scalars = decomposed.unicodeScalars.filter { $0.properties.generalCategory != .nonspacingMark }
        let lowered = String(String.UnicodeScalarView(scalars)).lowercased()
        return lowered.split(whereSeparator: { $0.isWhitespace }).joined(separator: " ")
    }
}
