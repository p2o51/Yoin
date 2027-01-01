import Foundation
import Observation
import UIKit

/// The Inbox's rows and matches as one value, with Android InboxRepository's rules (every change below is one
/// write of the whole book, so it is as atomic as Android's Room transaction):
///
/// - [add] puts a draft on top. The same thing added again (`InboxDedupe`) is the same row brought to the top, not
///   a second one. Past the cap the oldest listed entries roll off, quietly: the add itself never fails for room.
/// - [markInLibrary] takes an entry out of the list once it went to a library; [restore] puts it back.
/// - [undo] reverts one [add]: a new entry goes, a re-added one goes back to where it was, what it pushed off returns.
/// - [archive] takes an entry out by hand: kept under 已归档 on the unlimited Inbox, gone on the free one.
///
/// Rows that leave the list keep their state, so 回响 can still say when something was found ([findsOn]).
struct InboxBook: Codable, Hashable, Sendable {
    var entries: [String: InboxEntry] = [:]
    /// entry id → profile id → match.
    var matches: [String: [String: InboxMatch]] = [:]
    /// A kept playlist's songs (YOI-63: a NetEase / QQ Music playlist; a list split from text), by entry id.
    var playlists: [String: InboxPlaylist] = [:]
    /// entry id → profile id → where that playlist's songs are in that account.
    var playlistMatches: [String: [String: InboxPlaylistMatch]] = [:]
    /// The audio an entry carries itself (Inbox phase 2: a Navidrome public share, a file shared in), by entry id
    /// (Android's `inbox_originals`). It follows its entry by id and goes once the entry leaves the list for good.
    var originals: [String: InboxOriginal] = [:]
    /// The picture entries' copies, what was read off each and the songs found in it (YOI-97), by the picture's id; an
    /// entry has one or more (YOI-226). They follow their entry and go once it leaves the list for good
    /// (`InboxImages.sweep`). In the file they are kept so that an older build still reads them (`InboxPictureFile`).
    var images: [String: InboxImage] = [:]
    /// The texts and links copied in another app and brought back to an entry's pictures (YOI-243), by their id. They go with
    /// the pictures, and are kept in a file of their own (`InboxCopiedFile`).
    var copied: [String: InboxCopied] = [:]

    private enum CodingKeys: String, CodingKey {
        case entries, matches, playlists, playlistMatches, originals, images
    }

    init(entries: [String: InboxEntry] = [:], matches: [String: [String: InboxMatch]] = [:],
         playlists: [String: InboxPlaylist] = [:], playlistMatches: [String: [String: InboxPlaylistMatch]] = [:],
         originals: [String: InboxOriginal] = [:], images: [String: InboxImage] = [:]) {
        self.entries = entries
        self.matches = matches
        self.playlists = playlists
        self.playlistMatches = playlistMatches
        self.originals = originals
        self.images = images
    }

    /// A file an older build wrote has no playlists, originals or pictures: read as none (every key may be missing). One
    /// thing that can't be read loses only itself (`InboxRead` keeps the file then).
    init(from decoder: any Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        entries = c.byId(InboxEntry.self, .entries, decoder)
        matches = c.byIds(InboxMatch.self, .matches, decoder)
        playlists = c.byId(InboxPlaylist.self, .playlists, decoder)
        playlistMatches = c.byIds(InboxPlaylistMatch.self, .playlistMatches, decoder)
        originals = c.byId(InboxOriginal.self, .originals, decoder)
        images = InboxPictureFile.read(c.byId(InboxImage.self, .images, decoder))
    }

    func encode(to encoder: any Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(entries, forKey: .entries)
        try c.encode(matches, forKey: .matches)
        try c.encode(playlists, forKey: .playlists)
        try c.encode(playlistMatches, forKey: .playlistMatches)
        try c.encode(originals, forKey: .originals)
        try c.encode(InboxPictureFile.written(images), forKey: .images)
    }

    // MARK: Reads

    /// The list, newest first.
    var listed: [InboxEntry] {
        entries.values.filter { $0.state == .inbox }
            .sorted { ($0.listedAt, $0.id) > ($1.listedAt, $1.id) }
    }

    /// The list, newest first, each entry with its matches.
    var items: [InboxItem] { listed.map { InboxItem(entry: $0, matches: matches[$0.id] ?? [:]) } }

    /// Archived entries (the unlimited Inbox's 已归档), newest archived first.
    var archived: [InboxEntry] {
        entries.values.filter { $0.state == .archived }.sorted { ($0.updatedAt, $0.id) > ($1.updatedAt, $1.id) }
    }

    var listedKeys: Set<String> { Set(listed.map(\.dedupeKey)) }

    func isListed(_ kind: InboxKind, _ title: String, _ artist: String) -> Bool {
        listedKeys.contains(InboxDedupe.key(kind, title, artist))
    }

    /// Archived entries whose title, artist or album hold every word of [query].
    func searchArchived(_ query: String) -> [InboxEntry] {
        guard !query.trimmingCharacters(in: .whitespaces).isEmpty else { return [] }
        return archived.filter { InboxDedupe.matches(query, $0.title, $0.artist, $0.album) }
    }

    private func byKey(_ key: String) -> InboxEntry? { entries.values.first { $0.dedupeKey == key } }

    // MARK: Writes

    mutating func add(_ draft: InboxDraft, limit: Int?, now: Int64, newId: () -> String) -> InboxAddResult {
        let key = InboxDedupe.key(draft.kind, draft.title, draft.artist)
        let existing = byKey(key)
        let id = existing?.id ?? newId()
        let row = InboxEntry(
            id: id, kind: draft.kind,
            title: draft.title.trimmingCharacters(in: .whitespacesAndNewlines),
            artist: draft.artist.trimmingCharacters(in: .whitespacesAndNewlines),
            album: draft.album ?? existing?.album,
            artworkUrl: draft.artworkUrl ?? existing?.artworkUrl,
            coverKey: draft.coverKey != nil ? draft.coverKey : existing?.coverKey,
            coverProfileId: draft.coverKey != nil ? draft.coverProfileId : existing?.coverProfileId,
            isrc: draft.isrc ?? existing?.isrc,
            upc: draft.upc ?? existing?.upc,
            durationSec: draft.durationSec ?? existing?.durationSec,
            origin: draft.origin,
            originService: draft.originService,
            originProvider: draft.originProvider ?? existing?.originProvider,
            originId: draft.originId ?? existing?.originId,
            linkUrl: draft.linkUrl ?? existing?.linkUrl,
            dedupeKey: key, state: .inbox,
            // First found stays first found: 回响's date.
            addedAt: existing?.addedAt ?? now, listedAt: now, updatedAt: now)
        entries[id] = row
        if let known = draft.known { matches[id, default: [:]][known.profileId] = known.match }
        return InboxAddResult(entryId: id, created: existing == nil, previous: existing,
                              evicted: evictOverflow(limit: limit, now: now))
    }

    // MARK: Shared links (Android ShareToInbox, #493 / YOI-46)

    /// The key a shared link is kept under until it is read.
    static func linkKey(_ url: String) -> String { "link|\(url)" }

    /// A shared link, kept at once, before it is read: the same link shared again is the same row brought back to
    /// the top (created false: "Already in your Inbox"); otherwise a new row named by its service until it is read.
    mutating func addLink(_ draft: InboxDraft, limit: Int?, now: Int64, newId: () -> String) -> InboxAddResult {
        guard let url = draft.linkUrl else { return add(draft, limit: limit, now: now, newId: newId) }
        if var same = entries.values.first(where: { $0.linkUrl == url }) {
            let previous = same
            same.state = .inbox
            same.listedAt = now
            same.updatedAt = now
            same.origin = draft.origin
            same.originService = draft.originService ?? same.originService
            entries[same.id] = same
            return InboxAddResult(entryId: same.id, created: false, previous: previous,
                                  evicted: evictOverflow(limit: limit, now: now))
        }
        let id = newId()
        entries[id] = InboxEntry(
            id: id, kind: draft.kind, title: draft.title, artist: draft.artist, album: draft.album,
            artworkUrl: draft.artworkUrl, coverKey: nil, coverProfileId: nil, isrc: draft.isrc, upc: nil,
            durationSec: draft.durationSec, origin: draft.origin, originService: draft.originService,
            originProvider: draft.originProvider, originId: draft.originId, linkUrl: url,
            dedupeKey: draft.title.isEmpty ? Self.linkKey(url) : InboxDedupe.key(draft.kind, draft.title, draft.artist),
            state: .inbox, addedAt: now, listedAt: now, updatedAt: now)
        return InboxAddResult(entryId: id, created: true, previous: nil, evicted: evictOverflow(limit: limit, now: now))
    }

    /// What reading the link found, laid over the kept row [id]. A link that turns out to be a song or album kept
    /// another way joins that entry (brought to the top, the link on it), and whatever the kept row had pushed off a
    /// full Inbox comes back ([evicted]). Returns the id the entry lives under now.
    mutating func fillLink(_ id: String, kind: InboxKind, title: String, artist: String, album: String?,
                           artworkUrl: String?, isrc: String?, durationSec: Int?, evicted: [InboxEntry],
                           resolvedUrl: String? = nil, now: Int64) -> String {
        guard var row = entries[id] else { return id }
        let title = title.trimmingCharacters(in: .whitespacesAndNewlines)
        let artist = artist.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !title.isEmpty else { return id }
        let key = InboxDedupe.key(kind, title, artist)
        if var other = entries.values.first(where: { $0.dedupeKey == key && $0.id != id }) {
            other.linkUrl = other.linkUrl ?? row.linkUrl
            other.artworkUrl = other.artworkUrl ?? artworkUrl
            other.state = .inbox
            other.listedAt = max(row.listedAt, now)
            other.updatedAt = now
            entries[other.id] = other
            entries[id] = nil
            matches[id] = nil
            // Songs read with it go with the entry it joined (unless that one has its own).
            if playlists[other.id] == nil, let songs = playlists[id] { playlists[other.id] = songs }
            playlists[id] = nil
            // Audio of its own (a share read late) goes with it too, unless [other] has its own.
            if originals[other.id] == nil, var own = originals[id] {
                own.entryId = other.id
                originals[other.id] = own
            }
            originals[id] = nil
            playlistMatches[id] = nil
            // The room the kept row took goes back to what it pushed off.
            for e in evicted where entries[e.id]?.state == .evicted { entries[e.id] = e }
            return other.id
        }
        row.kind = kind
        row.title = title
        row.artist = artist
        row.album = album ?? row.album
        row.artworkUrl = artworkUrl ?? row.artworkUrl
        row.isrc = isrc ?? row.isrc
        row.durationSec = durationSec ?? row.durationSec
        // A short link (a NetEase / QQ Music share code) is kept as what it led to, so the entry knows it's a
        // playlist whose songs Yoin reads (keepsSongs) and opens that, not the short link again.
        if let resolvedUrl, Self.isShortLink(row.linkUrl) { row.linkUrl = resolvedUrl }
        row.dedupeKey = key
        row.updatedAt = now
        entries[id] = row
        return id
    }

    static func isShortLink(_ url: String?) -> Bool {
        guard let url, let link = OpenInLink.parse(url) ?? OpenInLink.findFirst(url) else { return false }
        return link.needsRedirectResolution
    }

    /// Rolls the oldest listed entries off until the list fits the cap; returns them as they were.
    mutating func evictOverflow(limit: Int?, now: Int64) -> [InboxEntry] {
        guard let limit else { return [] }
        let oldestFirst = listed.reversed()
        var load = oldestFirst.reduce(0) { $0 + InboxCapacity.weight($1.kind) }
        var evicted: [InboxEntry] = []
        for row in oldestFirst {
            if load <= limit { break }
            setState(row.id, .evicted, now)
            evicted.append(row)
            load -= InboxCapacity.weight(row.kind)
        }
        return evicted
    }

    private mutating func setState(_ id: String, _ state: InboxEntry.State, _ now: Int64) {
        guard var row = entries[id] else { return }
        row.state = state
        row.updatedAt = now
        entries[id] = row
    }

    mutating func undo(_ result: InboxAddResult) {
        if result.created {
            matches[result.entryId] = nil
            playlists[result.entryId] = nil
            playlistMatches[result.entryId] = nil
            originals[result.entryId] = nil
            deleteImages(of: result.entryId)
            entries[result.entryId] = nil
        } else if var previous = result.previous {
            // A link not read yet when it was kept again, and read since, keeps what it names: only its place, and how
            // it came in, go back (Android `keepingWhatWasRead`).
            if previous.pending, var read = entries[previous.id], !read.pending {
                read.state = previous.state
                read.origin = previous.origin
                read.originService = previous.originService
                read.listedAt = previous.listedAt
                read.updatedAt = previous.updatedAt
                previous = read
            }
            entries[previous.id] = previous
        }
        for row in result.evicted { entries[row.id] = row }
    }

    /// Drops [id] and what it holds when it is still a link that was never read (a share found dead later).
    mutating func discardPending(_ id: String) {
        guard entries[id]?.pending == true else { return }
        matches[id] = nil
        playlists[id] = nil
        playlistMatches[id] = nil
        originals[id] = nil
        deleteImages(of: id)
        entries[id] = nil
    }

    mutating func markInLibrary(_ id: String, now: Int64) { setState(id, .library, now) }

    /// Back in the list where it was (a library write that failed).
    mutating func restore(_ id: String, limit: Int?, now: Int64) {
        setState(id, .inbox, now)
        _ = evictOverflow(limit: limit, now: now)
    }

    /// Takes [id] out of the list: kept under 已归档 when [unlimited], gone for good otherwise (the row stays only
    /// as 回响's date). Nil when it wasn't listed.
    mutating func archive(_ id: String, unlimited: Bool, now: Int64) -> InboxArchiveResult? {
        guard let row = entries[id], row.state == .inbox else { return nil }
        let previousMatches = matches[id] ?? [:]
        setState(id, unlimited ? .archived : .discarded, now)
        if !unlimited { matches[id] = nil }
        return InboxArchiveResult(entryId: id, kept: unlimited, previous: row, previousMatches: previousMatches)
    }

    /// Takes [id] out of the list for good (Android delete): kept as it is, out of sight, until its Undo has had its
    /// time, then [purge]d. An older build reads a file written meanwhile as one archived on the free Inbox.
    mutating func delete(_ id: String, now: Int64) -> InboxArchiveResult? {
        guard let row = entries[id], row.state == .inbox else { return nil }
        setState(id, .discarded, now)
        return InboxArchiveResult(entryId: id, kept: false, previous: row, previousMatches: matches[id] ?? [:])
    }

    /// Everything a deleted entry held, gone; nothing when it is listed again (undone, or added once more).
    mutating func purge(_ id: String) {
        guard entries[id]?.state == .discarded else { return }
        matches[id] = nil
        playlists[id] = nil
        playlistMatches[id] = nil
        originals[id] = nil
        deleteImages(of: id)
        entries[id] = nil
    }

    /// The archive undone: the entry back where it was in the list (the cap applied again), with the matches the
    /// free Inbox dropped. A match saved since (none should be) wins over the one kept.
    mutating func undoArchive(_ result: InboxArchiveResult, limit: Int?, now: Int64) {
        entries[result.entryId] = result.previous
        if !result.previousMatches.isEmpty {
            matches[result.entryId] = result.previousMatches.merging(matches[result.entryId] ?? [:]) { _, saved in saved }
        }
        _ = evictOverflow(limit: limit, now: now)
    }

    /// An archived entry back on top of the list.
    mutating func unarchive(_ id: String, limit: Int?, now: Int64) {
        guard var row = entries[id], row.state == .archived else { return }
        row.state = .inbox
        row.listedAt = now
        row.updatedAt = now
        entries[id] = row
        _ = evictOverflow(limit: limit, now: now)
    }

    mutating func saveMatch(_ entryId: String, profileId: String, _ match: InboxMatch) {
        guard entries[entryId] != nil else { return }
        matches[entryId, default: [:]][profileId] = match
    }

    /// Fills a cover in when an entry had none it could show (a match found one).
    mutating func fillArtwork(_ entryId: String, _ url: String) {
        guard var row = entries[entryId], row.artworkUrl == nil else { return }
        row.artworkUrl = url
        entries[entryId] = row
    }

    /// Drops what accounts since removed had matched.
    mutating func forgetProfiles(except ids: Set<String>) {
        for (entry, byProfile) in matches {
            let kept = byProfile.filter { ids.contains($0.key) }
            matches[entry] = kept.isEmpty ? nil : kept
        }
        for (entry, byProfile) in playlistMatches {
            let kept = byProfile.filter { ids.contains($0.key) }
            playlistMatches[entry] = kept.isEmpty ? nil : kept
        }
    }

    // MARK: Kept playlists' songs (YOI-63; Inbox phase 1, #yoin:#120)

    /// A song list split from text (Android `keepTextPlaylist`): a new playlist entry named [name] on top, its songs
    /// kept with it, never merged into another entry (two lists can share a name: its dedupe key is its own id).
    /// [artistLine] is the row's second line (the list's first artists). The cap applies as for any add.
    mutating func keepTextPlaylist(name: String, artistLine: String, tracks: [InboxPlaylistTrack], limit: Int?,
                                   now: Int64, newId: () -> String) -> InboxAddResult {
        let id = newId()
        entries[id] = InboxEntry(
            id: id, kind: .playlist, title: name.trimmingCharacters(in: .whitespacesAndNewlines),
            artist: artistLine.trimmingCharacters(in: .whitespacesAndNewlines), album: nil, artworkUrl: nil,
            coverKey: nil, coverProfileId: nil, isrc: nil, upc: nil, durationSec: nil, origin: .text,
            originService: nil, originProvider: nil, originId: nil, linkUrl: nil, dedupeKey: "text|\(id)",
            state: .inbox, addedAt: now, listedAt: now, updatedAt: now)
        playlists[id] = InboxPlaylist.text(tracks, now: now)
        return InboxAddResult(entryId: id, created: true, previous: nil, evicted: evictOverflow(limit: limit, now: now))
    }

    /// Keeps [playlist]'s songs with entry [entryId] (replacing what was kept); nothing when there's no such entry.
    mutating func savePlaylist(_ entryId: String, _ playlist: InboxPlaylist) {
        guard entries[entryId] != nil else { return }
        playlists[entryId] = playlist
    }

    /// One account's answers for [entryId]'s songs; nothing when the entry is gone.
    mutating func savePlaylistMatch(_ entryId: String, _ match: InboxPlaylistMatch) {
        guard entries[entryId] != nil else { return }
        playlistMatches[entryId, default: [:]][match.profileId] = match
    }

    /// The song at [position] for [profileId], as the listener picked it ([track], status picked) or dropped it
    /// (nil: removed). Counts as looked at (Android replacePlaylistTrack / removePlaylistTrack).
    mutating func setPlaylistTrack(_ entryId: String, profileId: String, provider: String, position: Int,
                                   _ track: InboxPlaylistTrackMatch?, now: Int64) {
        guard let playlist = playlists[entryId], entries[entryId] != nil else { return }
        let existing = playlistMatches[entryId]?[profileId]
        var byPosition = existing?.byPosition ?? [:]
        var picked = track ?? InboxPlaylistTrackMatch(position: position, status: .removed)
        picked.position = position
        if track != nil { picked.status = .picked }
        byPosition[position] = picked
        let total = existing?.totalTracks ?? playlist.tracks.count
        let checked = min(total, max(existing?.checkedCount ?? 0, position + 1))
        playlistMatches[entryId, default: [:]][profileId] = InboxPlaylistMatch(
            profileId: profileId, provider: existing?.provider ?? provider, checkedCount: checked, totalTracks: total,
            tracks: byPosition.values.sorted { $0.position < $1.position },
            completed: existing?.completed ?? (checked >= total), updatedAt: now)
    }

    /// Entries first found on [date]'s month-day in an earlier year (Feb 29 finds show on a common year's Feb 28),
    /// the most recent year first.
    func findsOn(_ date: Date, calendar: Calendar) -> [InboxFind] {
        let day = calendar.dateComponents([.year, .month, .day], from: date)
        guard let y = day.year, let m = day.month, let d = day.day else { return [] }
        let leap = calendar.range(of: .day, in: .year, for: date)?.count == 366
        let leapFallback = m == 2 && d == 28 && !leap
        return entries.values.compactMap { row -> InboxFind? in
            let found = calendar.dateComponents([.year, .month, .day],
                                                from: Date(timeIntervalSince1970: TimeInterval(row.addedAt) / 1000))
            guard let fy = found.year, found.month == m, fy < y,
                  found.day == d || (leapFallback && found.day == 29) else { return nil }
            return InboxFind(entry: row, yearsAgo: y - fy)
        }
        .sorted { ($0.yearsAgo, $0.entry.id) < ($1.yearsAgo, $1.entry.id) }
    }
}

/// Whether the Inbox is unlimited (Android InboxEntitlementStore): the release mode decides; a debug build can
/// flip it either way (kept in this device's defaults, read nowhere else). Also whether the free Inbox's one-time
/// "archived items aren't kept" note has been read.
struct InboxEntitlement {
    var defaults: UserDefaults
    var debug: Bool
    var mode: InboxReleaseMode

    static let debugUnlimitedKey = "inbox.debugUnlimited"
    static let archiveNoteSeenKey = "inbox.archiveNoteSeen"

    init(defaults: UserDefaults = .standard, mode: InboxReleaseMode = InboxRelease.mode) {
        self.defaults = defaults
        self.mode = mode
        #if DEBUG
        debug = true
        #else
        debug = false
        #endif
    }

    var unlimited: Bool {
        if debug, defaults.object(forKey: Self.debugUnlimitedKey) != nil { return defaults.bool(forKey: Self.debugUnlimitedKey) }
        return mode == .unlimited
    }

    func setDebugUnlimited(_ on: Bool) {
        guard debug else { return }
        defaults.set(on, forKey: Self.debugUnlimitedKey)
    }

    var archiveNoteSeen: Bool { defaults.bool(forKey: Self.archiveNoteSeenKey) }
    func markArchiveNoteSeen() { defaults.set(true, forKey: Self.archiveNoteSeenKey) }
}

/// The Inbox's store on this device (Android InboxRepository over Room): [book] in a JSON file under Application
/// Support, written off the main thread a moment after a change ([InboxBookWriter]) and at once when Yoin leaves the
/// screen. Never synced: CloudSync and the backup export don't know it. No other process reads the file (the share
/// extension leaves its shares in the App Group, the Inbox widget only opens Yoin), so what is in memory is the truth.
@MainActor
@Observable
final class InboxStore {
    @ObservationIgnored private let _$observationRegistrar = StoreFirst()
    /// The device's Inbox; the demo's (memory only) under `-inboxDemo` in a debug build.
    static let shared: InboxStore = InboxDemo.store() ?? InboxStore()

    private(set) var book = InboxBook()
    /// Bumps when the debug switch flips (the cap and the archive read it).
    private(set) var entitlementRevision = 0

    @ObservationIgnored let fileURL: URL?
    @ObservationIgnored var entitlement: InboxEntitlement
    @ObservationIgnored var clock: () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1000) }
    @ObservationIgnored var newId: () -> String = { UUID().uuidString.lowercased() }

    @ObservationIgnored let lists = InboxPictureLists()
    @ObservationIgnored private let writer: InboxBookWriter?
    @ObservationIgnored private var observers: InboxObservers?
    /// Whether Yoin is in the background, where it may be stopped as soon as nothing holds it; what holds it then.
    @ObservationIgnored var isAway: @MainActor () -> Bool = { UIApplication.shared.applicationState == .background }
    @ObservationIgnored var stayAwake: @MainActor () -> InboxAwake = { InboxAwake() }
    @ObservationIgnored private var awake: InboxAwake?
    @ObservationIgnored private var changedAway = false
    /// False while the file is there and can't be read yet (Yoin started before the first unlock): [book] is only what was
    /// added since, and nothing is written.
    @ObservationIgnored private(set) var isRead = true
    @ObservationIgnored private var writes = true
    @ObservationIgnored private var damaged = false
    @ObservationIgnored private let unlocked: @MainActor () -> Bool
    /// Whether what [book] doesn't hold is nobody's: not when the file couldn't be read, or not all of it.
    var knowsItsFiles: Bool { isRead && !damaged }

    /// [fileURL] nil: memory only (tests, the demo). The file is read here, on the main thread: read later, the Inbox
    /// would show empty first, and an add made meanwhile would have to be merged into what was read.
    init(fileURL: URL? = InboxStore.defaultURL, entitlement: InboxEntitlement = InboxEntitlement(),
         write: @escaping InboxBookWriter.Write = InboxBookWriter.toDisk, center: NotificationCenter = .default,
         unlocked: @escaping @MainActor () -> Bool = InboxStore.isUnlocked) {
        self.fileURL = fileURL
        self.entitlement = entitlement
        writer = fileURL.map { InboxBookWriter(url: $0, write: write) }
        self.unlocked = unlocked
        guard let writer, let fileURL else { return }
        if let read = InboxRead.from(fileURL, unlocked: unlocked) { take(read) } else { isRead = false }
        // On its way out: written now, so that nothing is left to wait for in the background, but surely there by then.
        observers = InboxObservers(center, [
            (UIApplication.willResignActiveNotification, { @Sendable in Task { await writer.written() } }),
            (UIApplication.didEnterBackgroundNotification, { @Sendable in writer.flush() }),
            (UIApplication.willTerminateNotification, { @Sendable in writer.flush() }),
        ] + (isRead ? [] : [UIApplication.protectedDataDidBecomeAvailableNotification, UIApplication.didBecomeActiveNotification].map { name in
            (name, { @Sendable [weak self] in Task { @MainActor in self?.readAgain() } })
        }))
    }

    private func take(_ read: InboxRead) {
        book = read.book
        (damaged, writes) = (read.damaged, read.writes)
        if read.stale, writes { writer?.save(book) }
    }

    /// The phone was unlocked: what the file has, and what was added before.
    private func readAgain() {
        guard !isRead, let fileURL, let read = InboxRead.from(fileURL, unlocked: unlocked) else { return }
        isRead = true
        let added = book
        take(read)
        mutate { $0.takeIn(added) }
    }

    /// Asked before there is an application, it isn't known: then the file is read once Yoin is in front.
    static func isUnlocked() -> Bool {
        (UIApplication.value(forKey: "sharedApplication") as? UIApplication)?.isProtectedDataAvailable ?? false
    }

    nonisolated static var defaultURL: URL? {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first?
            .appendingPathComponent("Inbox", isDirectory: true).appendingPathComponent("inbox.json")
    }

    // MARK: Reads

    var unlimited: Bool {
        _ = entitlementRevision
        return entitlement.unlimited
    }

    /// The cap in force now, or nil for the unlimited Inbox.
    var limit: Int? { InboxCapacity.limit(unlimited: unlimited) }

    var items: [InboxItem] { book.items }

    /// The unlimited Inbox's archive; always empty on the free Inbox.
    var archived: [InboxEntry] { unlimited ? book.archived : [] }

    func entry(_ id: String) -> InboxEntry? { book.entries[id] }
    func matches(_ id: String) -> [String: InboxMatch] { book.matches[id] ?? [:] }
    func isListed(_ kind: InboxKind, _ title: String, _ artist: String) -> Bool { book.isListed(kind, title, artist) }
    var listedKeys: Set<String> { book.listedKeys }

    func searchArchived(_ query: String) -> [InboxEntry] { unlimited ? book.searchArchived(query) : [] }

    func findsOn(_ date: Date, calendar: Calendar = .current) -> [InboxFind] { book.findsOn(date, calendar: calendar) }

    /// What the rows count for, and whether the next add rolls the oldest off.
    var load: Int { book.listed.reduce(0) { $0 + InboxCapacity.weight($1.kind) } }
    var full: Bool { limit.map { load >= $0 } ?? false }

    // MARK: Writes

    @discardableResult
    func add(_ draft: InboxDraft) -> InboxAddResult {
        let limit = limit
        let now = clock()
        let result = change { $0.add(draft, limit: limit, now: now, newId: newId) }
        return result
    }

    func undo(_ result: InboxAddResult) { change { $0.undo(result) } }

    func discardPending(_ id: String) { change { $0.discardPending(id) } }

    @discardableResult
    func addLink(_ draft: InboxDraft) -> InboxAddResult {
        let (limit, now) = (limit, clock())
        return change { $0.addLink(draft, limit: limit, now: now, newId: newId) }
    }

    @discardableResult
    func fillLink(_ id: String, kind: InboxKind, title: String, artist: String, album: String?, artworkUrl: String?,
                  isrc: String?, durationSec: Int?, evicted: [InboxEntry], resolvedUrl: String? = nil) -> String {
        let now = clock()
        return change {
            $0.fillLink(id, kind: kind, title: title, artist: artist, album: album, artworkUrl: artworkUrl, isrc: isrc,
                        durationSec: durationSec, evicted: evicted, resolvedUrl: resolvedUrl, now: now)
        }
    }

    /// Kept links not read yet (the Inbox reads them again when it is shown).
    var pendingLinks: [InboxEntry] { book.listed.filter(\.pending) }

    func markInLibrary(_ id: String) {
        let now = clock()
        change { $0.markInLibrary(id, now: now) }
    }

    func restore(_ id: String) {
        let (limit, now) = (limit, clock())
        change { $0.restore(id, limit: limit, now: now) }
    }

    /// The same, for one that is still out for its library (not one listed again meanwhile, or let go of since).
    func restoreHeld(_ id: String) { if entry(id)?.state == .library { restore(id) } }

    func archive(_ id: String) -> InboxArchiveResult? {
        let (unlimited, now) = (unlimited, clock())
        return change { $0.archive(id, unlimited: unlimited, now: now) }
    }

    func delete(_ id: String) -> InboxArchiveResult? {
        let now = clock()
        return change { $0.delete(id, now: now) }
    }

    func purge(_ id: String) { change { $0.purge(id) } }

    func undoArchive(_ result: InboxArchiveResult) {
        let (limit, now) = (limit, clock())
        change { $0.undoArchive(result, limit: limit, now: now) }
    }

    func unarchive(_ id: String) {
        let (limit, now) = (limit, clock())
        change { $0.unarchive(id, limit: limit, now: now) }
    }

    func saveMatch(_ entryId: String, profileId: String, _ match: InboxMatch) {
        change { $0.saveMatch(entryId, profileId: profileId, match) }
    }

    func fillArtwork(_ entryId: String, _ url: String) { change { $0.fillArtwork(entryId, url) } }

    func forgetProfiles(except ids: Set<String>) { change { $0.forgetProfiles(except: ids) } }

    // MARK: Kept playlists' songs

    func playlist(_ entryId: String) -> InboxPlaylist? { book.playlists[entryId] }
    func playlistMatches(_ entryId: String) -> [String: InboxPlaylistMatch] { book.playlistMatches[entryId] ?? [:] }
    func playlistMatch(_ entryId: String, profileId: String) -> InboxPlaylistMatch? {
        book.playlistMatches[entryId]?[profileId]
    }

    @discardableResult
    func keepTextPlaylist(name: String, artistLine: String, tracks: [InboxPlaylistTrack]) -> InboxAddResult {
        let (limit, now) = (limit, clock())
        return change {
            $0.keepTextPlaylist(name: name, artistLine: artistLine, tracks: tracks, limit: limit, now: now, newId: newId)
        }
    }

    func savePlaylist(_ entryId: String, _ playlist: InboxPlaylist) { change { $0.savePlaylist(entryId, playlist) } }

    func savePlaylistMatch(_ entryId: String, _ match: InboxPlaylistMatch) {
        change { $0.savePlaylistMatch(entryId, match) }
    }

    /// The listener's pick for a song not found ([track]), or nil: the song dropped.
    func setPlaylistTrack(_ entryId: String, profileId: String, provider: String, position: Int,
                          _ track: InboxPlaylistTrackMatch?) {
        let now = clock()
        change { $0.setPlaylistTrack(entryId, profileId: profileId, provider: provider, position: position, track, now: now) }
    }

    func setDebugUnlimited(_ on: Bool) {
        entitlement.setDebugUnlimited(on)
        entitlementRevision += 1
    }

    /// Everything gone (the demo, tests).
    func replace(with book: InboxBook) { change { $0 = book } }

    /// One change of the whole book, written once (the originals' half, `InboxStore+Originals.swift`).
    @discardableResult
    func mutate<T>(_ body: (inout InboxBook) -> T) -> T { change(body) }

    @discardableResult
    private func change<T>(_ body: (inout InboxBook) -> T) -> T {
        var next = book
        let out = body(&next)
        if next != book {
            book = next
            persist()
        }
        return out
    }

    private func persist() {
        guard let writer, isRead, writes else { return }
        writer.save(book)
        guard isAway() else { return }
        changedAway = true
        guard awake == nil else { return }
        awake = stayAwake()
        Task {
            while changedAway {
                changedAway = false
                try? await Task.sleep(for: .milliseconds(InboxBookWriter.windowMs))
                await writer.written()
            }
            awake?.end()
            awake = nil
        }
    }

    /// Writes what waits now, off the main thread; returns once every change made before the call is on disk.
    func written() async { await writer?.written() }
}

/// Notification observers, gone with their owner.
private final class InboxObservers: @unchecked Sendable {
    private let center: NotificationCenter
    private let tokens: [NSObjectProtocol]

    init(_ center: NotificationCenter, _ all: [(Notification.Name, @Sendable () -> Void)]) {
        self.center = center
        tokens = all.map { name, body in center.addObserver(forName: name, object: nil, queue: nil) { _ in body() } }
    }

    deinit { tokens.forEach(center.removeObserver) }
}
