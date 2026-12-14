import Foundation
import YoinShared

/*
 * Inbox phase 2, the "temporary source" (Rebecca's plan; Android data/inbox/InboxOriginal.kt): the Inbox holds things
 * that flow through, the library is what the listener keeps. An entry can carry audio of its own, playable before it
 * is kept anywhere: a friend's Navidrome public share, or an audio file shared in from another app or Files. That
 * audio plays as temporary tracks (`PlayableTrack.isTemporary`): in the queue beside any other song, on the lock
 * screen, with lyrics looked up by title and artist, but never in listening history, stats, recently played or taste,
 * never scrobbled, and never rated, liked or noted until it is kept in a library.
 *
 * Kept in the Inbox's own JSON file beside the entry (`InboxBook.originals`, Android's Room `inbox_originals`):
 * local to this device, never synced or exported.
 */

/// One track of an entry's own audio (Android InboxOriginalTrack). [source] is a share track's token, or a file's
/// name in the Inbox's audio folder.
struct InboxOriginalTrack: Codable, Hashable, Sendable {
    var title: String
    var artist: String = ""
    var album: String? = nil
    var durationSec: Int? = nil
    var source: String

    init(title: String, artist: String = "", album: String? = nil, durationSec: Int? = nil, source: String) {
        self.title = title
        self.artist = artist
        self.album = album
        self.durationSec = durationSec
        self.source = source
    }

    init(from decoder: any Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        artist = try c.decodeIfPresent(String.self, forKey: .artist) ?? ""
        album = try c.decodeIfPresent(String.self, forKey: .album)
        durationSec = try c.decodeIfPresent(Int.self, forKey: .durationSec)
        source = try c.decodeIfPresent(String.self, forKey: .source) ?? ""
    }
}

/// The audio entry [entryId] carries itself (Android InboxOriginal / InboxOriginalRow, the same fields).
struct InboxOriginal: Codable, Hashable, Sendable {
    enum Kind: String, Codable, Sendable {
        /// Played from the share's own streams (Android `navidrome_share`).
        case navidromeShare = "navidrome_share"
        /// Copied into the app's Inbox audio folder (Android `file`).
        case file

        /// A token this build doesn't know reads as a file, as Android's `Type.of` does.
        init(from decoder: any Decoder) throws {
            let raw = try decoder.singleValueContainer().decode(String.self)
            self = Kind(rawValue: raw) ?? .file
        }
    }

    var entryId: String
    var type: Kind
    /// A share's page (`<base>/share/<id>`); nil for a file.
    var pageUrl: String?
    /// In play order.
    var tracks: [InboxOriginalTrack]
    /// A share's cover URL, or a file's embedded cover saved beside it (`InboxAudioFiles.ref`, never an absolute path:
    /// the app's container moves between installs).
    var coverUrl: String?
    /// The share's owner allows downloading it.
    var downloadable: Bool
    /// A file's extension, lower case ("flac"); nil for a share.
    var format: String?
    /// The app a file was shared from, as it names itself ("微信"); nil when unknown (iOS doesn't say).
    var appName: String?
    /// A file's copy, by name in the Inbox's audio folder (Android keeps an absolute path; iOS can't: see [coverUrl]).
    var filePath: String?
    var sizeBytes: Int64?
    /// When the share last answered "not found" or "expired" (epoch ms); nil while it plays.
    var expiredAt: Int64?
    /// Epoch ms.
    var readAt: Int64

    init(entryId: String, type: Kind, pageUrl: String? = nil, tracks: [InboxOriginalTrack], coverUrl: String? = nil,
         downloadable: Bool = false, format: String? = nil, appName: String? = nil, filePath: String? = nil,
         sizeBytes: Int64? = nil, expiredAt: Int64? = nil, readAt: Int64) {
        self.entryId = entryId
        self.type = type
        self.pageUrl = pageUrl
        self.tracks = tracks
        self.coverUrl = coverUrl
        self.downloadable = downloadable
        self.format = format
        self.appName = appName
        self.filePath = filePath
        self.sizeBytes = sizeBytes
        self.expiredAt = expiredAt
        self.readAt = readAt
    }

    init(from decoder: any Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        entryId = try c.decodeIfPresent(String.self, forKey: .entryId) ?? ""
        type = try c.decodeIfPresent(Kind.self, forKey: .type) ?? .file
        pageUrl = try c.decodeIfPresent(String.self, forKey: .pageUrl)
        tracks = (try? c.decodeIfPresent([InboxOriginalTrack].self, forKey: .tracks)) ?? []
        coverUrl = try c.decodeIfPresent(String.self, forKey: .coverUrl)
        downloadable = try c.decodeIfPresent(Bool.self, forKey: .downloadable) ?? false
        format = try c.decodeIfPresent(String.self, forKey: .format)
        appName = try c.decodeIfPresent(String.self, forKey: .appName)
        filePath = try c.decodeIfPresent(String.self, forKey: .filePath)
        sizeBytes = try c.decodeIfPresent(Int64.self, forKey: .sizeBytes)
        expiredAt = try c.decodeIfPresent(Int64.self, forKey: .expiredAt)
        readAt = try c.decodeIfPresent(Int64.self, forKey: .readAt) ?? 0
    }

    var expired: Bool { expiredAt != nil }

    /// The share it plays from; nil for a file.
    var share: YoinNavidromeShareLink? { pageUrl.flatMap { YoinNavidromeShareParser.shared.parse(url: $0) } }

    /// The server a share is on ("music.example.com"); nil for a file.
    var host: String? { share?.host }

    /// A file's copy where it is now; nil for a share.
    var fileURL: URL? { filePath.flatMap { InboxAudioFiles.url(ofName: $0) } }

    /// It can play now: a share not known to be gone, a file still in the Inbox folder.
    var playable: Bool {
        guard !tracks.isEmpty else { return false }
        switch type {
        case .navidromeShare: return !expired && share != nil
        case .file: return fileURL.map { FileManager.default.fileExists(atPath: $0.path) } ?? false
        }
    }

    /// Track [index]'s stream: a share's stream URL, a file's copy; nil when there's none.
    func stream(of index: Int) -> URL? {
        guard tracks.indices.contains(index) else { return nil }
        switch type {
        case .navidromeShare: return share.flatMap { URL(string: $0.streamUrl(token: tracks[index].source)) }
        case .file: return fileURL
        }
    }

    /// Track [index]'s cover: a share track's own, else the share's or the file's.
    func cover(of index: Int) -> URL? {
        switch type {
        case .navidromeShare:
            if tracks.indices.contains(index), let share {
                return URL(string: share.coverUrl(token: tracks[index].source, size: YoinNavidromeShareLink.companion.COVER_PX))
            }
            return coverUrl.flatMap(URL.init(string:))
        case .file:
            return InboxAudioFiles.resolve(coverUrl)
        }
    }

    /// What the original is from as the rows name it: the share's server, else the app a file came from.
    var from: String? {
        switch type {
        case .navidromeShare: host
        case .file: appName
        }
    }
}

/// The player's read-only "temporary source" (Android InboxTemporarySource / InboxTemporaryTracks): an Inbox entry's
/// own audio as tracks the engine plays like any other, in any queue. Not an account: never a profile, never in
/// Settings › Sources or any library-wide list, no favourites, ratings, play reports, downloads or Sing.
enum InboxTemporaryTracks {
    /// The provider of a temporary track (Android `MediaId.PROVIDER_INBOX`).
    static let provider = "inbox"

    /// [original]'s tracks as the player takes them, in order. A single song takes [entry]'s title and artist (a file
    /// renamed in the Inbox plays under its new name); a share of several keeps each track's own. [from] is how Now
    /// Playing names where it came from ("Navidrome 分享", "微信文件").
    static func of(_ entry: InboxEntry, _ original: InboxOriginal, from: String?) -> [PlayableTrack] {
        let single = original.tracks.count == 1
        return original.tracks.enumerated().compactMap { index, track in
            guard let stream = original.stream(of: index) else { return nil }
            let cover = original.cover(of: index) ?? InboxAudioFiles.resolve(entry.artworkUrl)
            var t = PlayableTrack(
                id: "\(entry.id):\(index)", provider: provider,
                title: single && !entry.title.isEmpty ? entry.title : track.title,
                artist: single && !entry.artist.isEmpty ? entry.artist : track.artist,
                album: track.album ?? entry.album ?? "",
                albumId: nil, durationSec: Double(track.durationSec ?? entry.durationSec ?? 0),
                streamURL: stream, coverURL: cover)
            t.inboxFrom = from
            return t
        }
    }

    /// The Inbox entry a temporary track plays from; nil for any other track.
    static func entryId(of track: PlayableTrack?) -> String? {
        guard let track, track.isTemporary else { return nil }
        guard let colon = track.id.lastIndex(of: ":") else { return track.id }
        return String(track.id[..<colon])
    }
}

extension PlayableTrack {
    /// A temporary track (Inbox phase 2): audio an Inbox entry carries itself, played as it is and never recorded as
    /// listening (history, stats, recently played, taste), scrobbled, liked, rated or noted.
    var isTemporary: Bool { provider == InboxTemporaryTracks.provider }
}
