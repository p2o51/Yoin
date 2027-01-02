import SwiftUI
import YoinShared

/// Debug: `-inboxDemo YES|few|empty|unlimited|originals` (with `-screen library-inbox`; `originals`: see
/// InboxOriginalsDemo) fills a memory-only Inbox from the mock
/// library and two made-up accounts, so the list, its per-account lines, the full mark and the footnote show
/// signed out. `-inboxSheetDemo pick|barcode|barcodefailed|identify` opens the "+" sheet (`paste`: a Spotify playlist link pasted, the
/// receipt; `pastefield`: an empty clipboard, the field; `pastebad`: text with no link in the field), `-inboxExpand YES`
/// opens the first row's account lines, `-inboxCapacityDemo YES` the capacity page; `-inboxSheetDemo pastelist` pastes a
/// song list (the text list's confirm page), `-inboxSeedTextList YES` keeps one in the device's Inbox (once), matched in
/// the real accounts, `-inboxSongsPageDemo YES` opens the first kept playlist's songs page. `-inboxDemoHears demo-0` has that
/// entry's song playing (`demo-tide`: the one the demo's tide code names; any other word: some other song), paused with
/// `-inboxDemoPause YES`. Release builds never read them.
@MainActor
enum InboxDemo {
    static var mode: String? {
        #if DEBUG
        UserDefaults.standard.string(forKey: "inboxDemo")
        #else
        nil
        #endif
    }

    static var sheet: String? {
        #if DEBUG
        UserDefaults.standard.string(forKey: "inboxSheetDemo")
        #else
        nil
        #endif
    }

    /// The paste `-inboxSheetDemo` makes on opening the sheet, as if off the clipboard (or typed into the field).
    static var paste: (text: String?, fromField: Bool)? {
        switch sheet {
        case "paste": ("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=demo", false)
        case "pastefield": (nil, false)
        case "pastebad": ("see you at the show tonight", true)
        case "pastelist": (demoList, false)
        default: nil
        }
    }

    /// A list as a friend might send it (Inbox phase 1's demo).
    static let demoList = """
        周末循环歌单：
        1. 晴天 - 周杰伦
        2. 红豆 - 王菲
        3. Creep - Radiohead
        4. 夜航星 - 不才
        5. Bohemian Rhapsody - Queen
        """

    /// `-inboxSeedTextList YES`: the demo list kept as a text playlist, once (screenshots of the row and its page).
    static func seedTextList() {
        #if DEBUG
        guard UserDefaults.standard.bool(forKey: "inboxSeedTextList"),
              !InboxStore.shared.items.contains(where: { $0.entry.origin == .text }),
              let draft = InboxTextListDraft.parse(demoList) else { return }
        InboxCoordinator.shared.keepTextPlaylist(name: draft.name ?? InboxTextListDraft.fallbackName(),
                                                 artistLine: draft.artistLine, tracks: draft.tracks)
        #endif
    }

    static var expandFirst: Bool {
        #if DEBUG
        UserDefaults.standard.bool(forKey: "inboxExpand")
        #else
        false
        #endif
    }

    static var capacity: Bool {
        #if DEBUG
        UserDefaults.standard.bool(forKey: "inboxCapacityDemo")
        #else
        false
        #endif
    }

    /// The song the demo's tide code names; with `-inboxDemoTideKept YES` one that is on the wall already (`demo-0`).
    static var tide: (title: String, artist: String) {
        #if DEBUG
        if UserDefaults.standard.bool(forKey: "inboxDemoTideKept"), let kept = InboxStore.shared.entry("demo-0") {
            return (kept.title, kept.artist)
        }
        #endif
        return ("Low Tide Static", "Kiri Ono")
    }

    static let accounts = [
        InboxAccount(id: "demo-navidrome", provider: MediaRef.companion.PROVIDER_SUBSONIC, name: "Navidrome"),
        InboxAccount(id: "demo-spotify", provider: SpotifyMapping.provider, name: "Spotify"),
    ]

    /// A memory-only store holding the demo's entries; nil outside the demo.
    static func store() -> InboxStore? {
        guard let mode else { return nil }
        let defaults = UserDefaults(suiteName: "inbox-demo") ?? .standard
        defaults.removePersistentDomain(forName: "inbox-demo")
        var entitlement = InboxEntitlement(defaults: defaults)
        if mode == "unlimited" { entitlement.mode = .unlimited }
        let store = InboxStore(fileURL: nil, entitlement: entitlement)
        store.replace(with: book(mode))
        return store
    }

    /// The demo's two accounts and answers: found in Navidrome, found or not in Spotify by turns.
    static func install(_ c: InboxCoordinator) {
        guard mode != nil else { return }
        c.accounts = { accounts }
        c.activeId = { accounts[0].id }
        c.find = { entry, account in
            try? await Task.sleep(for: .milliseconds(900))
            let found = account.provider == MediaRef.companion.PROVIDER_SUBSONIC || entry.title.count % 2 == 0
            return InboxFound(match: InboxMatch(provider: account.provider, state: found
                ? .found(mediaId: entry.title == "Low Tide Static" ? "demo-tide" : "demo-\(entry.id)", title: entry.title, detail: entry.album ?? entry.artist,
                         year: entry.kind == .album ? 2024 : nil, trackCount: entry.kind == .album ? 9 : nil)
                : .notFound))
        }
        installPlaylist(InboxPlaylistMatcher.shared)
        c.write = { _, _, _, _ in try? await Task.sleep(for: .milliseconds(400)) }
    }

    #if DEBUG
    /// The demo's links are read after a moment, all to the song its tide code names, without the network.
    private final class LinkLookup: MusicLinkLookup {
        func resolve(_ link: OpenInLink) async -> OpenInLink? { link }
        func metadata(_ link: OpenInLink) async -> MusicLinkMetadata? {
            try? await Task.sleep(for: .milliseconds(500))
            return MusicLinkMetadata(kind: .track, title: tide.title, artist: tide.artist)
        }
    }

    /// `-inboxDemoHears`: a demo song plays, in silence.
    static func hear(_ model: AppModel) {
        guard mode != nil else { return }
        ShareToInbox.shared.lookup = LinkLookup()
        guard let id = UserDefaults.standard.string(forKey: "inboxDemoHears") else { return }
        let entry = InboxStore.shared.entry(id)
        model.player.play(queue: [PlayableTrack(
            id: id, provider: accounts[0].provider, title: entry?.title ?? "Low Tide Static", artist: entry?.artist ?? "Kiri Ono",
            album: entry?.album ?? "", albumId: nil, durationSec: 60, streamURL: AppModel.demoSilence(), coverURL: nil)],
            paused: UserDefaults.standard.bool(forKey: "inboxDemoPause"))
    }
    #endif

    static func book(_ mode: String) -> InboxBook {
        guard mode != "empty" else { return InboxBook() }
        // `originals` (Inbox phase 2): a few rows, and the entries with audio of their own on top.
        // `pictures` (YOI-97): the few rows, and screenshots and a photo already read (InboxImagesDemo).
        if mode == "pictures" {
            var book = book("few")
            InboxImagesDemo.add(to: &book, accounts: accounts)
            return book
        }
        if mode == "playlist" {
            var book = book("few")
            addPlaylist(to: &book)
            return book
        }
        if mode == "originals" {
            var book = book("few")
            InboxOriginalsDemo.add(to: &book, accounts: accounts)
            return book
        }
        let albums = MockLibrary.allAlbums
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let origins: [(InboxOrigin, String?)] = [(.searched, nil), (.link, "Spotify"), (.scanned, nil), (.shared, "QQ 音乐"),
                                                 (.added, nil), (.link, "Apple Music")]
        let count = mode == "few" ? 3 : InboxCapacity.freeLimit
        var book = InboxBook()
        let ages: [Int64] = [3, 47, 180, 1_500, 2_900, 5_000, 9_000, 12_000, 20_000, 30_000]
        for i in 0..<count {
            let album = albums[i % albums.count]
            let song = i % 3 != 2
            let title = song ? album.tracks[i % album.tracks.count].title : album.title
            let (origin, service) = origins[i % origins.count]
            let at = now - ages[i % ages.count] * 60_000
            let id = "demo-\(i)"
            book.entries[id] = InboxEntry(
                id: id, kind: song ? .song : .album, title: title, artist: album.artist,
                album: song ? album.title : nil, artworkUrl: nil, coverKey: nil, coverProfileId: nil, isrc: nil, upc: nil,
                durationSec: nil, origin: origin, originService: service, originProvider: "mock", originId: album.id.rawId,
                dedupeKey: InboxDedupe.key(song ? .song : .album, title, album.artist), state: .inbox,
                addedAt: at, listedAt: at, updatedAt: at)
            var matches: [String: InboxMatch] = [
                accounts[0].id: InboxMatch(provider: accounts[0].provider, state: .found(
                    mediaId: "demo-\(i)", title: title, detail: song ? album.title : album.artist,
                    year: song ? nil : album.year, trackCount: song ? nil : album.tracks.count, inLibrary: i == 4)),
            ]
            if i % 4 != 1 {
                matches[accounts[1].id] = InboxMatch(provider: accounts[1].provider, state: i % 4 == 3 ? .notFound : .found(
                    mediaId: "sp-\(i)", title: title, detail: song ? album.title : album.artist,
                    year: song ? nil : album.year, trackCount: song ? nil : album.tracks.count))
            }
            book.matches[id] = matches
        }
        if mode == "unlimited", let first = albums.last {
            let at = now - 90_000_000
            book.entries["demo-archived"] = InboxEntry(
                id: "demo-archived", kind: .album, title: first.title, artist: first.artist, album: nil, artworkUrl: nil,
                coverKey: nil, coverProfileId: nil, isrc: nil, upc: nil, durationSec: nil, origin: .searched,
                originService: nil, originProvider: "mock", originId: first.id.rawId,
                dedupeKey: InboxDedupe.key(.album, first.title, first.artist), state: .archived,
                addedAt: at, listedAt: at, updatedAt: at)
        }
        return book
    }

    // MARK: `playlist`: a kept playlist on top of the few rows

    static let playlistId = "demo-playlist"
    private static let playlistCap = 22

    /// Two songs of each mock album.
    private static var playlistSongs: [(album: Album, track: Track)] {
        MockLibrary.allAlbums.prefix(13).flatMap { album in album.tracks.prefix(2).map { (album, $0) } }
    }

    private static func demoMatch(_ position: Int, _ account: InboxAccount, _ status: InboxPlaylistTrackMatch.Status = .matched)
        -> InboxPlaylistTrackMatch {
        let song = playlistSongs[position]
        return InboxPlaylistTrackMatch(position: position, status: status, trackId: "\(account.provider):demo-\(position)",
                                       title: song.track.title, artist: song.album.artist, album: song.album.title,
                                       albumId: song.album.id.rawId, durationSec: song.track.durationSec)
    }

    /// Looked at in the first account but for its last songs, three not found and one not for sure; the other account
    /// is looked in as the page opens.
    private static func addPlaylist(to book: inout InboxBook) {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let songs = playlistSongs.map { InboxPlaylistTrack(title: $0.track.title, artists: [$0.album.artist], album: $0.album.title,
                                                           durationSec: $0.track.durationSec) }
        book.entries[playlistId] = InboxEntry(
            id: playlistId, kind: .playlist, title: "Late Trains and Long Roads", artist: "Mina", album: nil, artworkUrl: nil,
            coverKey: nil, coverProfileId: nil, isrc: nil, upc: nil, durationSec: nil, origin: .link, originService: "网易云音乐",
            originProvider: nil, originId: nil, linkUrl: "https://music.163.com/playlist?id=2829883282",
            dedupeKey: "demo-playlist", state: .inbox, addedAt: now, listedAt: now, updatedAt: now)
        book.playlists[playlistId] = InboxPlaylist(service: OpenInLink.Service.netEaseMusic.rawValue, owner: "Mina", totalTracks: songs.count,
                                                   tracks: songs, readAt: now)
        let tracks = (0..<playlistCap).map { i in
            switch i {
            case 3, 9, 14: InboxPlaylistTrackMatch(position: i, status: .notFound)
            case 6: demoMatch(i, accounts[0], .uncertain)
            default: demoMatch(i, accounts[0])
            }
        }
        book.playlistMatches[playlistId] = [accounts[0].id: InboxPlaylistMatch(
            profileId: accounts[0].id, provider: accounts[0].provider, checkedCount: playlistCap, totalTracks: songs.count,
            tracks: tracks, completed: false, updatedAt: now)]
    }

    /// The demo's searches: a song every so often; all but one are found when looked for again.
    private static func installPlaylist(_ matcher: InboxPlaylistMatcher) {
        matcher.accounts = { accounts }
        matcher.autoCap = playlistCap
        matcher.write = { _, _ in
            try? await Task.sleep(for: .milliseconds(1_400))
            return true
        }
        matcher.resolve = { tracks, account, onResolved in
            for (i, track) in tracks.enumerated() {
                try await Task.sleep(for: .milliseconds(140))
                let position = Int(track.id.split(separator: ":").last ?? "") ?? 0
                let m = demoMatch(position, account)
                let missing = position == 9 || (account.id == accounts[1].id && position % 7 == 2)
                let found = MatchTrack(id: m.trackId ?? "", title: m.title, artist: m.artist, album: m.album, durationSec: nil, isrc: nil)
                onResolved(TrackResolution(position: Int32(i), source: track, decision: missing ? MatchDecisionNotFound.shared
                                               : MatchDecisionMatched(track: found, method: .search)),
                           CatalogTrack(track: found, albumProvider: nil, albumId: m.albumId))
            }
            return true
        }
    }

    /// The demo's replace search: the mock library's own songs.
    static func search(_ query: String) -> [CatalogTrack]? {
        guard mode == "playlist" else { return nil }
        let words = query.lowercased().split(separator: " ").map(String.init)
        return playlistSongs.enumerated().filter { _, song in
            let text = "\(song.track.title) \(song.album.artist)".lowercased()
            return words.contains { text.contains($0) }
        }.map { i, song in
            CatalogTrack(track: MatchTrack(id: "demo:\(i)", title: song.track.title, artist: song.album.artist, album: song.album.title,
                                           durationSec: KotlinInt(int: Int32(song.track.durationSec)), isrc: nil),
                         albumProvider: nil, albumId: song.album.id.rawId)
        }
    }

    /// A demo match's cover: its mock album's.
    static func palette(_ match: InboxPlaylistTrackMatch) -> CoverPalette? {
        guard mode == "playlist", let id = match.albumId else { return nil }
        return MockLibrary.allAlbums.first { $0.id.rawId == id }?.palette
    }

    /// The mock album a demo entry names, for its page.
    static func album(_ entry: InboxEntry) -> Album? {
        guard mode != nil, entry.originProvider == "mock", let id = entry.originId else { return nil }
        return MockLibrary.allAlbums.first { $0.id.rawId == id }
    }

    /// The mock album's own palette for a demo entry (its mesh cover).
    static func palette(_ entry: InboxEntry) -> CoverPalette? {
        guard mode != nil, entry.originProvider == "mock", let id = entry.originId else { return nil }
        return MockLibrary.allAlbums.first { $0.id.rawId == id }?.palette
    }
}
