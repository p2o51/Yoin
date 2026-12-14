import Foundation

/// Debug (Inbox phase 2): `-inboxDemo originals` (with `-screen library-inbox`) adds to the demo Inbox a Navidrome song
/// share no account has, an album share the demo Navidrome found (downloadable), a WeChat FLAC file and a gone share,
/// read from a canned Navidrome at `-inboxDemoServer` (default `http://127.0.0.1:8765`, `scripts`-free: any server
/// that answers `/share/<id>`, `/share/s/<token>`, `/share/img/<token>` and `/share/d/<id>` as Navidrome does) and
/// the audio file `-inboxDemoFile <path>` (copied into the Inbox folder). `-inboxDemoExpand <entry id>` opens that row,
/// `-inboxDemoTop <entry id>` lists that row first, `-inboxDemoPlay <entry id>` plays its own audio once the Inbox shows (`-inboxDemoPause YES` then pauses it),
/// `-inboxDemoKeep YES` opens Now Playing's keep sheet. Release builds never read them.
@MainActor
enum InboxOriginalsDemo {
    static let songId = "demo-share-song"
    static let albumId = "demo-share-album"
    static let fileId = "demo-file"
    static let goneId = "demo-share-gone"

    private static func string(_ key: String) -> String? {
        #if DEBUG
        UserDefaults.standard.string(forKey: key)
        #else
        nil
        #endif
    }

    private static func flag(_ key: String) -> Bool {
        #if DEBUG
        UserDefaults.standard.bool(forKey: key)
        #else
        false
        #endif
    }

    static var server: String { string("inboxDemoServer") ?? "http://127.0.0.1:8765" }
    static var expandId: String? { string("inboxDemoExpand") }
    static var playId: String? { string("inboxDemoPlay") }
    static var pauses: Bool { flag("inboxDemoPause") }
    static var opensKeep: Bool { flag("inboxDemoKeep") }

    /// The demo's own-audio entries laid over [book] (newest first: they top the list).
    static func add(to book: inout InboxBook, accounts: [InboxAccount]) {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        func entry(_ id: String, _ kind: InboxKind, _ title: String, _ artist: String, album: String? = nil,
                   artwork: String?, origin: InboxOrigin, service: String?, link: String?, minutes: Int64) -> InboxEntry {
            let at = now - minutes * 60_000
            return InboxEntry(id: id, kind: kind, title: title, artist: artist, album: album, artworkUrl: artwork,
                              coverKey: nil, coverProfileId: nil, isrc: nil, upc: nil, durationSec: 30, origin: origin,
                              originService: service, originProvider: nil, originId: nil, linkUrl: link,
                              dedupeKey: InboxDedupe.key(kind, title, artist), state: .inbox, addedAt: at, listedAt: at,
                              updatedAt: at)
        }
        let base = server
        // A song share no account has: 仅此分享可播.
        book.entries[songId] = entry(songId, .song, "夜航星", "不才", album: "夜航星", artwork: "\(base)/share/img/tok-song?size=600&square=true",
                                     origin: .shared, service: NavidromeShares.service, link: "\(base)/share/SongShare01", minutes: 2)
        book.originals[songId] = InboxOriginal(
            entryId: songId, type: .navidromeShare, pageUrl: "\(base)/share/SongShare01",
            tracks: [InboxOriginalTrack(title: "夜航星", artist: "不才", album: "夜航星", durationSec: 30, source: "tok-song")],
            coverUrl: "\(base)/share/img/SongShare01", downloadable: false, readAt: now)
        book.matches[songId] = Dictionary(uniqueKeysWithValues: accounts.map {
            ($0.id, InboxMatch(provider: $0.provider, state: .notFound))
        })
        // An album share the demo Navidrome found, downloadable.
        let albumTracks = ["序曲", "海边", "晚风", "灯塔"]
        book.entries[albumId] = entry(albumId, .album, "海边的灯塔", "Lumen", artwork: "\(base)/share/img/AlbumShare01",
                                      origin: .shared, service: NavidromeShares.service, link: "\(base)/share/AlbumShare01",
                                      minutes: 25)
        book.originals[albumId] = InboxOriginal(
            entryId: albumId, type: .navidromeShare, pageUrl: "\(base)/share/AlbumShare01",
            tracks: albumTracks.enumerated().map { i, t in
                InboxOriginalTrack(title: t, artist: "Lumen", album: "海边的灯塔", durationSec: 30, source: "tok-album-\(i + 1)")
            },
            coverUrl: "\(base)/share/img/AlbumShare01", downloadable: true, readAt: now)
        book.playlists[albumId] = NavidromeShares.playlist(albumTracks.map {
            InboxPlaylistTrack(title: $0, artists: ["Lumen"], album: "海边的灯塔", durationSec: 30)
        }, now: now)
        if let first = accounts.first {
            book.matches[albumId] = [first.id: InboxMatch(provider: first.provider, state: .found(
                mediaId: "demo-album", title: "海边的灯塔", detail: "Lumen", year: 2024, trackCount: 4))]
        }
        // A WeChat FLAC (its copy from -inboxDemoFile).
        var fileName: String?
        if let path = string("inboxDemoFile"), FileManager.default.fileExists(atPath: path) {
            let ext = (path as NSString).pathExtension.lowercased()
            let name = "demo-file.\(ext)"
            let target = InboxAudioFiles.directory.appendingPathComponent(name)
            try? FileManager.default.createDirectory(at: InboxAudioFiles.directory, withIntermediateDirectories: true)
            try? FileManager.default.removeItem(at: target)
            if (try? FileManager.default.copyItem(at: URL(fileURLWithPath: path), to: target)) != nil { fileName = name }
        }
        book.entries[fileId] = entry(fileId, .song, "02 晴天 (live)", "", artwork: nil, origin: .file, service: "微信",
                                     link: nil, minutes: 70)
        book.originals[fileId] = InboxOriginal(
            entryId: fileId, type: .file,
            tracks: [InboxOriginalTrack(title: "02 晴天 (live)", durationSec: 30, source: fileName ?? "demo-file.flac")],
            format: "flac", appName: "微信", filePath: fileName ?? "demo-file.flac", sizeBytes: 1_200_000, readAt: now)
        book.matches[fileId] = Dictionary(uniqueKeysWithValues: accounts.map {
            ($0.id, InboxMatch(provider: $0.provider, state: .notFound))
        })
        // A share gone since: 已失效, the account's version offered.
        book.entries[goneId] = entry(goneId, .song, "Bohemian Rhapsody", "Queen", album: "A Night at the Opera",
                                     artwork: nil, origin: .shared, service: NavidromeShares.service,
                                     link: "\(base)/share/GoneShare01", minutes: 3_000)
        book.originals[goneId] = InboxOriginal(
            entryId: goneId, type: .navidromeShare, pageUrl: "\(base)/share/GoneShare01",
            tracks: [InboxOriginalTrack(title: "Bohemian Rhapsody", artist: "Queen", durationSec: 354, source: "tok-gone")],
            expiredAt: now - 60_000, readAt: now - 3_000 * 60_000)
        if let first = accounts.first {
            book.matches[goneId] = [first.id: InboxMatch(provider: first.provider, state: .found(
                mediaId: "demo-gone", title: "Bohemian Rhapsody", detail: "A Night at the Opera"))]
        }
        // `-inboxDemoTop <entry id>`: that row first (its opened panel in one screen).
        if let top = string("inboxDemoTop"), var row = book.entries[top] {
            row.listedAt = now + 1
            book.entries[top] = row
        }
    }

    /// `-inboxDemoPlay`: the entry's own audio, once the Inbox shows.
    static func playIfAsked(model: AppModel) async {
        guard let id = playId else { return }
        try? await Task.sleep(for: .milliseconds(600))
        guard await InboxPlayback.shared.playOriginal(id) else { return }
        if pauses {
            try? await Task.sleep(for: .seconds(2))
            model.player.pause()
        }
    }
}
