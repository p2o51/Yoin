import Foundation

// An entry's own audio (Inbox phase 2; Android InboxRepository's originals half): kept beside the entry in the same
// book, so every change is still one write of the whole Inbox.

extension InboxBook {
    /// [draft] added as any add is ([add]: the same thing again is the same entry, brought to the top), carrying
    /// [original] (built for the entry's id) and, for several tracks, [songs] kept as its playlist.
    mutating func keepWithOriginal(_ draft: InboxDraft, original: (String, Int64) -> InboxOriginal,
                                   songs: [InboxPlaylistTrack]?, limit: Int?, now: Int64,
                                   newId: () -> String) -> InboxAddResult {
        let result = add(draft, limit: limit, now: now, newId: newId)
        originals[result.entryId] = original(result.entryId, now)
        if let songs { playlists[result.entryId] = NavidromeShares.playlist(songs, now: now) }
        return result
    }

    /// A kept link read as a share at last ([fillLink]), carrying [original] and its [songs]. The id the entry lives
    /// under now (another entry's when the share joined one kept another way); nil when the row is gone.
    mutating func fillWithOriginal(_ id: String, draft: InboxDraft, original: (String, Int64) -> InboxOriginal,
                                   songs: [InboxPlaylistTrack]?, evicted: [InboxEntry], now: Int64) -> String? {
        guard entries[id] != nil else { return nil }
        let kept = fillLink(id, kind: draft.kind, title: draft.title, artist: draft.artist, album: draft.album,
                            artworkUrl: draft.artworkUrl, isrc: draft.isrc, durationSec: draft.durationSec,
                            evicted: evicted, now: now)
        guard entries[kept] != nil else { return nil }
        originals[kept] = original(kept, now)
        if let songs { playlists[kept] = NavidromeShares.playlist(songs, now: now) }
        return kept
    }

    /// A share read again: its tracks (fresh tokens) and cover, and it plays again.
    mutating func refreshOriginal(_ original: InboxOriginal) {
        guard entries[original.entryId] != nil else { return }
        var fresh = original
        fresh.expiredAt = nil
        originals[original.entryId] = fresh
    }

    /// The share answered "not found" or "expired": its rows read 已失效 until it plays again.
    mutating func markOriginalExpired(_ entryId: String, now: Int64) {
        guard var original = originals[entryId] else { return }
        original.expiredAt = now
        originals[entryId] = original
    }

    mutating func deleteOriginal(_ entryId: String) { originals[entryId] = nil }

    /// 改名 (Android `rename`): [id] now reads [title] by [artist] (a file shared in with no tags, or wrong ones). What
    /// its accounts had found goes (it is looked for again under the new name). When another entry already has that
    /// name, this one keeps a key of its own rather than merging. False when there's no such entry or no title.
    mutating func rename(_ id: String, title: String, artist: String, now: Int64) -> Bool {
        guard var row = entries[id] else { return false }
        let newTitle = title.trimmingCharacters(in: .whitespacesAndNewlines)
        let newArtist = artist.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !newTitle.isEmpty else { return false }
        if newTitle == row.title && newArtist == row.artist { return true }
        let key = InboxDedupe.key(row.kind, newTitle, newArtist)
        let taken = entries.values.contains { $0.dedupeKey == key && $0.id != id }
        row.title = newTitle
        row.artist = newArtist
        row.dedupeKey = taken ? "\(key)|\(id)" : key
        row.updatedAt = now
        entries[id] = row
        matches[id] = nil
        playlistMatches[id] = nil
        return true
    }

    /// The listed entries' own audio, by entry id.
    var listedOriginals: [String: InboxOriginal] {
        originals.filter { entries[$0.key]?.state == .inbox }
    }
}

extension InboxStore {
    func original(_ entryId: String) -> InboxOriginal? { book.originals[entryId] }

    /// The listed entries' own audio, by entry id.
    var originals: [String: InboxOriginal] { book.listedOriginals }

    @discardableResult
    func keepWithOriginal(_ draft: InboxDraft, original: (String, Int64) -> InboxOriginal,
                          songs: [InboxPlaylistTrack]? = nil) -> InboxAddResult {
        let (limit, now) = (limit, clock())
        return mutate { $0.keepWithOriginal(draft, original: original, songs: songs, limit: limit, now: now, newId: newId) }
    }

    @discardableResult
    func fillWithOriginal(_ id: String, draft: InboxDraft, original: (String, Int64) -> InboxOriginal,
                          songs: [InboxPlaylistTrack]? = nil, evicted: [InboxEntry] = []) -> String? {
        let now = clock()
        return mutate { $0.fillWithOriginal(id, draft: draft, original: original, songs: songs, evicted: evicted, now: now) }
    }

    func refreshOriginal(_ original: InboxOriginal) { mutate { $0.refreshOriginal(original) } }

    func markOriginalExpired(_ entryId: String) {
        let now = clock()
        mutate { $0.markOriginalExpired(entryId, now: now) }
    }

    func deleteOriginal(_ entryId: String) { mutate { $0.deleteOriginal(entryId) } }

    @discardableResult
    func rename(_ id: String, title: String, artist: String) -> Bool {
        let now = clock()
        return mutate { $0.rename(id, title: title, artist: artist, now: now) }
    }

    /// Every entry's own audio with its entry as it is now (nil: the entry is gone), for the file sweep.
    var originalsWithEntries: [(InboxOriginal, InboxEntry?)] {
        book.originals.values.map { ($0, book.entries[$0.entryId]) }
    }
}
