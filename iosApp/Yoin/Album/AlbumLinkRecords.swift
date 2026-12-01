import Foundation
import YoinShared

/*
 * Album links on iOS (owner 51, 2026-11-29: "首先是智能提醒，然后是手动绑定"; Android PR #389): the rules are
 * :shared's (`YoinAlbumLinks`), the pairs are AlbumLinkStore's. This file holds what the album page reads: the
 * copies linked to it and how their records are laid onto this one (Android `mergeLinkedScrapbook`), and the albums
 * with records the hint and the 链接到… picker choose from (Android `AlbumLinkStore.options`). Records are never
 * rewritten or moved: a link is only what the page shows; new writes go to the copy being viewed.
 */

/// A copy linked to the album being viewed (Android `AlbumScrapbookLinked`): its id and name, its tracks (its records
/// are read like this album's) and [trackMap], which of this album's tracks each of its tracks is
/// (`YoinAlbumLinks.mapTracks`: by name, then by disc and number). A track the map doesn't place keeps its records
/// on its own copy only.
struct AlbumLinkedCopy: Equatable, Sendable {
    var provider: String
    var albumId: String
    var name: String
    var artist: String
    var tracks: [Track]
    /// Its track raw id → this album's track raw id.
    var trackMap: [String: String]

    /// This album's track raw id → its track raw id (the map is one to one).
    var reverseMap: [String: String] {
        var out: [String: String] = [:]
        for (other, here) in trackMap { out[here] = other }
        return out
    }
}

/// What the listener left on one album (Android `AlbumLinkCounts`): song notes + album notes + 1 for a review;
/// scored tracks + 1 for an album score; plays in Yoin.
struct AlbumLinkCounts: Equatable, Hashable, Sendable {
    var notes = 0
    var ratings = 0
    var plays = 0

    /// The ranking's weight: every note and score, and the plays as one.
    var records: Int { notes + ratings + (plays > 0 ? 1 : 0) }
    var isEmpty: Bool { notes == 0 && ratings == 0 && plays == 0 }

    /// "3 notes and a rating" (the hint), or "3 notes · a rating" ([list], a picker row): Android albumLinkRecords.
    /// [bundle]: the strings' language (tests pass an .lproj).
    func words(list: Bool = false, bundle: Bundle = .main) -> String {
        var parts: [String] = []
        if notes == 1 { parts.append(String(localized: "1 note", bundle: bundle)) }
        if notes > 1 { parts.append(String(localized: "\(notes) notes", bundle: bundle)) }
        if ratings == 1 { parts.append(String(localized: "a rating", bundle: bundle)) }
        if ratings > 1 { parts.append(String(localized: "album-link \(ratings) ratings", bundle: bundle)) }
        if plays == 1 { parts.append(String(localized: "1 play", bundle: bundle)) }
        if plays > 1 { parts.append(String(localized: "\(plays) plays", bundle: bundle)) }
        if list { return parts.joined(separator: " · ") }
        switch parts.count {
        case 0: return ""
        case 1: return parts[0]
        default:
            let head = parts.dropLast().joined(separator: String(localized: "album-link list separator", bundle: bundle))
            return String(localized: "\(head) and \(parts.last!)", bundle: bundle)
        }
    }
}

/// One album with records in the account in use, as the hint and the picker show it (Android `AlbumLinkOption`).
struct AlbumLinkOption: Identifiable, @unchecked Sendable {
    /// The album's raw id (same provider as the page).
    var id: String
    var name: String
    var artist: String
    var palette: CoverPalette?
    var year: Int?
    var counts: AlbumLinkCounts
    var candidate: AlbumLinkCandidate
}

/// The other copy the hint offers (Android `AlbumLinkHint`): its id, how it reads, and what was left there.
struct AlbumLinkHint: Equatable, Sendable {
    var albumId: String
    var name: String
    var artist: String
    var year: Int?
    var counts: AlbumLinkCounts

    /// "Lover · Taylor Swift · 2019".
    var subtitle: String {
        [name, artist.nonBlank, year.map(String.init)].compactMap { $0 }.joined(separator: " · ")
    }
}

enum AlbumLinkRules {
    private static var links: YoinAlbumLinks { YoinAlbumLinks.shared }

    /// What the rules weigh of [album] (Android `Album.toAlbumCopy`): name, artist, date at its precision, track
    /// count, length, rating and kind; unknown fields nil.
    static func copy(_ album: Album) -> AlbumCopy {
        let date = album.releaseDate?.nonBlank ?? (album.year > 0 ? String(album.year) : nil)
        let count = [album.songCount, album.tracks.isEmpty ? nil : album.tracks.count].compactMap { $0 }.max()
        let length = album.durationSec.flatMap { $0 > 0 ? $0 : nil }
            ?? (!album.tracks.isEmpty && album.tracks.allSatisfy { $0.durationSec > 0 }
                ? album.tracks.reduce(0) { $0 + $1.durationSec } : nil)
        return AlbumCopy(name: album.title, artist: album.artist.nonBlank, releaseDate: date,
                         trackCount: count.map { KotlinInt(int: Int32($0)) },
                         durationSec: length.map { KotlinInt(int: Int32($0)) },
                         rating: album.contentRating.map { $0 == .explicit ? ContentRating.explicit_ : ContentRating.clean },
                         kind: ReleaseMarks.shared(album.releaseType))
    }

    /// A copy known only by its name and artist (an album no page of which Yoin kept).
    static func copy(name: String, artist: String) -> AlbumCopy {
        AlbumCopy(name: name, artist: artist.nonBlank, releaseDate: nil, trackCount: nil, durationSec: nil, rating: nil,
                  kind: nil)
    }

    static func titles(_ album: Album) -> [String] { album.tracks.compactMap { $0.title.nonBlank } }

    static func ref(_ album: Album) -> AlbumRef { AlbumRef(provider: album.id.provider, albumId: album.id.rawId) }

    /// Other copy's track raw id → [current]'s (Android `AlbumLinks.mapTracks` over the two track lists).
    static func trackMap(current: [Track], other: [Track]) -> [String: String] {
        func tracks(_ list: [Track]) -> [AlbumLinkTrack] {
            list.map { links.track(id: $0.id.rawId, title: $0.title, number: Int32($0.number), disc: Int32($0.disc ?? 0)) }
        }
        return links.mapTracks(current: tracks(current), other: tracks(other))
    }

    /// The track on [other] that is [songId] on [current] (raw ids, by `trackMap`: name, then disc and number);
    /// nil when the map doesn't place it. Now Playing's linked score (Android `LinkedSongRatings.counterparts`).
    static func counterpart(of songId: String, current: [Track], other: [Track]) -> String? {
        trackMap(current: current, other: other).first { $0.value == songId }?.key
    }

    // MARK: The listener's own records on an album

    /// Anything of the listener's on [album] itself, before any linked copy (Android `hasListenerRecords`): an album
    /// score or review, a track score or note, an album note, a question asked (about a track or the album), or a
    /// play. The AI's own About (credits, paragraph, a track's facts) is not the listener's. The hint only asks on an
    /// album without.
    @MainActor
    static func ownHasRecords(_ album: Album, plays: LibraryStore.AlbumHistory?, ratings: LocalRatings = .shared,
                              memories: AlbumMemoryStore = .shared, notes: NotesStore = .shared,
                              albumNotes: AlbumNotesStore = .shared, abouts: SongAboutStore = .shared,
                              albumAbouts: AlbumAboutStore = .shared) -> Bool {
        let provider = album.id.provider
        if let r = memories.album(provider: provider, albumId: album.id.rawId),
           r.rating > 0 || r.review?.nonBlank != nil { return true }
        if (plays?.playCount ?? 0) > 0 || plays?.songPlays.values.contains(where: { $0 > 0 }) == true { return true }
        if !albumNotes.notes(provider: provider, albumId: album.id.rawId).isEmpty { return true }
        if !albumAbouts.content(AlbumAboutStore.key(album)).asks.isEmpty { return true }
        for t in album.tracks {
            if ratings.rating(provider: t.id.provider, songId: t.id.rawId) != nil { return true }
            if notes.notes(provider: t.id.provider, trackId: t.id.rawId)
                .contains(where: { $0.content.nonBlank != nil }) { return true }
            let k = abouts.filed(title: t.title, artist: t.artist ?? album.artist, album: album.title)
            if abouts.entries(SongAboutStore.key(title: k.title, artist: k.artist, album: k.album))
                .contains(where: { $0.kind != SongAboutStore.Kind.canonical && !$0.isBlank }) { return true }
        }
        return false
    }

    // MARK: Candidates (the hint's and the picker's)

    /// The account in use's records in one provider, as the candidate list reads them.
    struct OptionInputs {
        /// The account's plays (any order).
        var plays: [PlayEvent] = []
        var albumNotes: [AlbumNote] = []
        var albumRecords: [AlbumMemoryStore.AlbumRecord] = []
        var songNotes: [SongNote] = []
        /// Rated songs (raw id), each once.
        var ratedSongs: [String] = []
        /// A song's album raw id and title, as plays, loaded track lists and lookups know it.
        var song: (String) -> (albumId: String?, title: String?)? = { _ in nil }
        /// An album's name, artist and cover key when only a lookup names it (an album visit, a resolved song).
        var named: (String) -> LedgerAlbum? = { _ in nil }
    }

    /// Android `AlbumLinkStore.MAX_OPTIONS`: the picker never reads more albums than this.
    static let maxOptions = 600

    /// The albums with any record (a note, a score, a review, a play), each named from its plays, an album note, a
    /// lookup or [detail] (an album none of them names is left out: the picker couldn't show it), in first-seen order
    /// (plays, then notes, then scores). [detail] is the album's kept page (memory or disk): it also gives the date,
    /// track count, length and rating the likely-same rule weighs. Never the network.
    static func options(provider: String, inputs x: OptionInputs, detail: (String) -> Album?,
                        palette: (String, String?) -> CoverPalette?) -> [AlbumLinkOption] {
        final class Acc {
            var name: String?
            var artist: String?
            var coverKey: String?
            var counts = AlbumLinkCounts()
            var titles: [String] = []
        }
        var order: [String] = []
        var acc: [String: Acc] = [:]
        func at(_ id: String?) -> Acc? {
            guard let id = id?.nonBlank else { return nil }
            if let a = acc[id] { return a }
            let a = Acc()
            acc[id] = a
            order.append(id)
            return a
        }
        for p in x.plays.sorted(by: { $0.startedAt > $1.startedAt }) where p.provider == provider {
            guard let a = at(p.albumId) else { continue }
            a.counts.plays += 1
            a.name = a.name ?? p.album.nonBlank
            a.artist = a.artist ?? p.artist.nonBlank
            a.coverKey = a.coverKey ?? p.coverKey?.nonBlank
        }
        for n in x.albumNotes where n.provider == provider && n.content.nonBlank != nil {
            guard let a = at(n.albumId) else { continue }
            a.counts.notes += 1
            a.name = a.name ?? n.albumName.nonBlank
            a.artist = a.artist ?? n.artist.nonBlank
        }
        for r in x.albumRecords where r.provider == provider {
            guard r.rating > 0 || r.review?.nonBlank != nil, let a = at(r.albumId) else { continue }
            if r.rating > 0 { a.counts.ratings += 1 }
            if r.review?.nonBlank != nil { a.counts.notes += 1 }
        }
        for n in x.songNotes where n.provider == provider && n.content.nonBlank != nil {
            guard let song = x.song(n.trackId), let a = at(song.albumId) else { continue }
            a.counts.notes += 1
            if let t = n.title.nonBlank ?? song.title?.nonBlank { a.titles.append(t) }
        }
        for id in x.ratedSongs {
            guard let song = x.song(id), let a = at(song.albumId) else { continue }
            a.counts.ratings += 1
            if let t = song.title?.nonBlank { a.titles.append(t) }
        }
        return order.prefix(maxOptions).compactMap { id -> AlbumLinkOption? in
            guard let a = acc[id] else { return nil }
            let kept = detail(id)
            let named = x.named(id)
            guard let name = a.name ?? named?.name.nonBlank ?? kept?.title.nonBlank else { return nil }
            let artist = a.artist ?? named?.artist.nonBlank ?? kept?.artist ?? ""
            var shown: AlbumCopy
            if let kept {
                var k = kept
                k.title = name
                k.artist = artist
                shown = copy(k)
            } else {
                shown = copy(name: name, artist: artist)
            }
            if artist.isEmpty, let kept { shown = copy(kept) }
            var seen = Set<String>()
            let titles = a.titles.filter { seen.insert($0).inserted }
            return AlbumLinkOption(
                id: id, name: name, artist: artist,
                palette: kept?.palette ?? palette(id, a.coverKey ?? named?.coverKey),
                year: kept.flatMap { $0.year > 0 ? $0.year : nil },
                counts: a.counts,
                candidate: links.candidate(ref: AlbumRef(provider: provider, albumId: id), album: shown,
                                           trackTitles: titles, records: Int32(a.counts.records)))
        }
    }

    /// The hint for [album] (Android `linkHint`): this album holds nothing of the listener's ([ownEmpty]), it is
    /// linked to nothing, and another album with records looks like the same release (`suggest`). Nil otherwise.
    static func hint(for album: Album, ownEmpty: Bool, options: [AlbumLinkOption], edges: [AlbumLinkEdge]) -> AlbumLinkHint? {
        guard ownEmpty, !album.tracks.isEmpty || album.songCount != nil else { return nil }
        let me = ref(album)
        guard links.linkedTo(edges: edges, album: me).isEmpty,
              let pick = links.suggest(current: me, currentCopy: copy(album), currentTitles: titles(album),
                                       candidates: options.map(\.candidate), edges: edges),
              let option = options.first(where: { $0.id == pick.candidate.ref.albumId }) else { return nil }
        return AlbumLinkHint(albumId: option.id, name: option.name, artist: option.artist, year: option.year,
                             counts: option.counts)
    }

    /// One picker row: the option and whether it is a likely match (listed first).
    struct PickerRow: Identifiable {
        var option: AlbumLinkOption
        var likely: Bool
        var id: String { option.id }
    }

    /// The 链接到… picker's rows for [album] (Android `pickerRows`): likely matches first, then the rest, filtered by
    /// [query]; the album itself and the copies already linked to it are left out.
    static func pickerRows(for album: Album, options: [AlbumLinkOption], edges: [AlbumLinkEdge], query: String) -> [PickerRow] {
        let byId = Dictionary(options.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        return links.pickerRows(current: ref(album), currentCopy: copy(album), currentTitles: titles(album),
                                candidates: options.map(\.candidate), edges: edges, query: query)
            .compactMap { pick in
                byId[pick.candidate.ref.albumId].map { PickerRow(option: $0, likely: pick.match != AlbumLinkMatch.other) }
            }
    }
}

// MARK: Laying a linked copy's records onto this album (Android mergeLinkedScrapbook)

@MainActor
enum AlbumLinkMerge {
    /// The album's own review, else the first linked copy's (Android: this album's own come first).
    static func review(_ album: Album, linked: [AlbumLinkedCopy],
                       memories: AlbumMemoryStore = .shared) -> (text: String, at: Int64?)? {
        let ids = [album.id.rawId] + linked.map(\.albumId)
        for id in ids {
            if let r = memories.album(provider: album.id.provider, albumId: id),
               let text = r.review?.trimmingCharacters(in: .whitespacesAndNewlines), !text.isEmpty {
                return (text, r.reviewUpdatedAt)
            }
        }
        return nil
    }

    /// The album's own score (> 0), else the first linked copy's.
    static func albumRating(_ album: Album, linked: [AlbumLinkedCopy], memories: AlbumMemoryStore = .shared) -> Double? {
        for id in [album.id.rawId] + linked.map(\.albumId) {
            if let r = memories.album(provider: album.id.provider, albumId: id)?.rating, r > 0 { return r }
        }
        return nil
    }

    /// Each of [album]'s tracks' score: its own, else the first linked copy's track it maps to.
    static func trackScores(_ album: Album, linked: [AlbumLinkedCopy], ratings: LocalRatings = .shared) -> [Double?] {
        let reverse = linked.map { ($0, $0.reverseMap) }
        return album.tracks.map { t in
            if let own = ratings.rating(provider: t.id.provider, songId: t.id.rawId) { return own }
            for (copy, back) in reverse {
                if let other = back[t.id.rawId], let r = ratings.rating(provider: copy.provider, songId: other) { return r }
            }
            return nil
        }
    }

    /// [track]'s notes and the linked copies' notes on the tracks it maps to, each once, in timeline order.
    static func notes(_ track: Track, linked: [AlbumLinkedCopy], notes store: NotesStore = .shared) -> [SongNote] {
        var list = store.notes(provider: track.id.provider, trackId: track.id.rawId)
        guard !linked.isEmpty else { return list }
        var ids = Set(list.map(\.id))
        for copy in linked {
            guard let other = copy.reverseMap[track.id.rawId] else { continue }
            for n in store.notes(provider: copy.provider, trackId: other) where ids.insert(n.id).inserted { list.append(n) }
        }
        return NotesStore.timeline(list)
    }

    /// The album's notes and the linked copies', each once, oldest first (by creation).
    static func albumNotes(_ album: Album, linked: [AlbumLinkedCopy], store: AlbumNotesStore = .shared) -> [AlbumNote] {
        var list = store.notes(provider: album.id.provider, albumId: album.id.rawId)
        guard !linked.isEmpty else { return list }
        var ids = Set(list.map(\.id))
        for copy in linked {
            for n in store.notes(provider: copy.provider, albumId: copy.albumId) where ids.insert(n.id).inserted {
                list.append(n)
            }
        }
        return AlbumNotesStore.oldestFirst(list)
    }

    /// The Memory title: the album's own (the listener's, else the AI's), else the first linked copy's.
    static func memoryTitle(_ album: Album, linked: [AlbumLinkedCopy], memories: AlbumMemoryStore = .shared) -> String? {
        for id in [album.id.rawId] + linked.map(\.albumId) {
            if let t = memories.memoryTitle(provider: album.id.provider, albumId: id) { return t }
        }
        return nil
    }

    /// The album's About when it has one, else the first linked copy's (Android: `albumAbout == None`).
    static func aboutContent(_ album: Album, linked: [AlbumLinkedCopy], store: AlbumAboutStore = .shared) -> AlbumAboutContent {
        let own = store.content(AlbumAboutStore.key(album))
        guard !linked.isEmpty, !hasAbout(own) else { return own }
        for copy in linked {
            let other = store.content(AlbumAboutStore.AlbumKey(provider: copy.provider, albumId: copy.albumId))
            if hasAbout(other) { return other }
        }
        return own
    }

    private static func hasAbout(_ c: AlbumAboutContent) -> Bool { c != YoinAlbumAbout.shared.content(rows: []) }

    /// [track]'s song About rows when it has any, else those of the linked track it maps to (filed under that copy's
    /// names).
    static func aboutEntries(_ track: Track, album: Album, linked: [AlbumLinkedCopy],
                             store: SongAboutStore = .shared) -> [SongAboutStore.Entry] {
        let k = store.filed(title: track.title, artist: track.artist ?? album.artist, album: album.title)
        let own = store.entries(SongAboutStore.key(title: k.title, artist: k.artist, album: k.album))
        guard own.isEmpty, !linked.isEmpty else { return own }
        for copy in linked {
            guard let otherId = copy.reverseMap[track.id.rawId],
                  let t = copy.tracks.first(where: { $0.id.rawId == otherId }) else { continue }
            let ok = store.filed(title: t.title, artist: t.artist ?? copy.artist, album: copy.name)
            let rows = store.entries(SongAboutStore.key(title: ok.title, artist: ok.artist, album: ok.album))
            if !rows.isEmpty { return rows }
        }
        return own
    }

    /// The album's plays in Yoin with the linked copies' added (the receipt, Last Play): counts add up, the first
    /// play is the earliest and the last the latest; per-song plays land on the tracks they map to.
    static func plays(_ own: LibraryStore.AlbumHistory?, linked: [(LibraryStore.AlbumHistory?, AlbumLinkedCopy)]) -> LibraryStore.AlbumHistory? {
        guard var out = own else { return nil }
        for (h, copy) in linked {
            guard let h else { continue }
            out.playCount += h.playCount
            out.firstPlayedAt = [out.firstPlayedAt, h.firstPlayedAt].compactMap { $0 }.min()
            out.lastPlayedAt = [out.lastPlayedAt, h.lastPlayedAt].compactMap { $0 }.max()
            for (song, n) in h.songPlays {
                let here = copy.trackMap[song] ?? song
                out.songPlays[here, default: 0] += n
            }
        }
        return out
    }
}
