import Foundation

/*
 * Shared playlists from services Yoin has no account for (YOI-63, Android data/inbox/InboxPlaylist.kt): a NetEase
 * Cloud Music or QQ Music playlist (or a NetEase radio program) kept in the Inbox as one `.playlist` entry whose
 * songs are kept beside it ([InboxPlaylist]), and a song list split from pasted text (Inbox phase 1, #yoin:#120,
 * origin `.text`). The Inbox looks for every song in each of the listener's accounts the way a playlist backup's
 * restore does (`PlaylistRestore.resolve`, `InboxPlaylistMatcher`), one [InboxPlaylistMatch] per account.
 * Kept in the Inbox's own JSON file (`InboxBook.playlists` / `playlistMatches`): never synced, never exported.
 */

/// One song of a kept playlist, in playlist order (Android InboxPlaylistTrack).
struct InboxPlaylistTrack: Codable, Hashable, Sendable {
    var title: String
    var artists: [String] = []
    var album: String? = nil
    var durationSec: Int? = nil

    var artist: String { artists.joined(separator: ", ") }

    init(title: String, artists: [String] = [], album: String? = nil, durationSec: Int? = nil) {
        self.title = title
        self.artists = artists
        self.album = album
        self.durationSec = durationSec
    }

    init(from decoder: any Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        artists = try c.decodeIfPresent([String].self, forKey: .artists) ?? []
        album = try c.decodeIfPresent(String.self, forKey: .album)
        durationSec = try c.decodeIfPresent(Int.self, forKey: .durationSec)
    }
}

/// The songs kept with an Inbox entry (Android InboxPlaylist). [service] is the link's service
/// (`OpenInLink.Service` raw value) or [textService] for a list split from text; [owner] the playlist's creator or a
/// program's radio; [totalTracks] how many the service said it holds ([tracks] stops at
/// `SharedPlaylistReader.maxTracks`).
struct InboxPlaylist: Codable, Hashable, Sendable {
    var service: String?
    var owner: String? = nil
    var description: String? = nil
    var episode: Bool = false
    var totalTracks: Int
    var tracks: [InboxPlaylistTrack]
    /// Epoch ms.
    var readAt: Int64

    /// [service] of a list split from text (no `OpenInLink.Service` has this name).
    static let textService = "text"
    /// The placeholder provider of a kept song's source id: a shared playlist's songs, not any account's.
    static let provider = "inbox-shared"

    var linkService: OpenInLink.Service? { service.flatMap(OpenInLink.Service.init(rawValue:)) }

    init(service: String?, owner: String? = nil, description: String? = nil, episode: Bool = false,
         totalTracks: Int, tracks: [InboxPlaylistTrack], readAt: Int64) {
        self.service = service
        self.owner = owner
        self.description = description
        self.episode = episode
        self.totalTracks = totalTracks
        self.tracks = tracks
        self.readAt = readAt
    }

    init(from decoder: any Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        service = try c.decodeIfPresent(String.self, forKey: .service)
        owner = try c.decodeIfPresent(String.self, forKey: .owner)
        description = try c.decodeIfPresent(String.self, forKey: .description)
        episode = try c.decodeIfPresent(Bool.self, forKey: .episode) ?? false
        tracks = try c.decodeIfPresent([InboxPlaylistTrack].self, forKey: .tracks) ?? []
        totalTracks = try c.decodeIfPresent(Int.self, forKey: .totalTracks) ?? tracks.count
        readAt = try c.decodeIfPresent(Int64.self, forKey: .readAt) ?? 0
    }

    /// A playlist read from its link.
    static func shared(_ read: SharedPlaylist, now: Int64) -> InboxPlaylist {
        InboxPlaylist(service: read.service.rawValue, owner: read.owner, description: read.description,
                      episode: read.episode, totalTracks: max(read.totalTracks, read.tracks.count),
                      tracks: read.tracks, readAt: now)
    }

    /// A list split from text: no service, no owner.
    static func text(_ tracks: [InboxPlaylistTrack], now: Int64) -> InboxPlaylist {
        InboxPlaylist(service: textService, totalTracks: tracks.count, tracks: tracks, readAt: now)
    }

    /// Whether an entry kept from [linkUrl] has songs Yoin reads and keeps (Android `InboxPlaylist.readsSongs`): a
    /// NetEase / QQ Music playlist or a NetEase radio program. Opening one shows its songs, not the service's page.
    static func readsSongs(_ linkUrl: String?) -> Bool {
        guard let linkUrl, let link = OpenInLink.parse(linkUrl) ?? OpenInLink.findFirst(linkUrl) else { return false }
        return SharedPlaylistReader.readsSongs(link)
    }
}

/// One song's answer in one account (Android InboxPlaylistTrackMatch). [trackId] is `provider:rawId`.
struct InboxPlaylistTrackMatch: Codable, Hashable, Sendable {
    enum Status: String, Codable, Sendable {
        case matched, picked, uncertain
        case notFound = "not_found"
        case removed

        /// A word this build doesn't know (a later build's) reads as not found.
        init(from decoder: any Decoder) throws {
            let raw = try decoder.singleValueContainer().decode(String.self)
            self = Status(rawValue: raw) ?? .notFound
        }
    }

    var position: Int
    var status: Status
    var trackId: String? = nil
    var title: String? = nil
    var artist: String? = nil
    var album: String? = nil
    /// The album's raw id on that service, when the search said.
    var albumId: String? = nil
    var durationSec: Int? = nil
    /// Its cover, when the search said: a public URL, or a cover id only that account's server draws. Answers kept by
    /// a build before these have neither.
    var artworkUrl: String? = nil
    var coverKey: String? = nil

    var isPlayable: Bool { (status == .matched || status == .picked) && !(trackId ?? "").isEmpty }
    var isRemoved: Bool { status == .removed }
    var isUnmatched: Bool { status == .notFound || status == .uncertain }

    /// `provider` and raw id of [trackId].
    var provider: String? { trackId.flatMap { id in id.firstIndex(of: ":").map { String(id[..<$0]) } } }
    var rawId: String? {
        trackId.flatMap { id in id.firstIndex(of: ":").map { String(id[id.index(after: $0)...]) } }
    }
}

/// One account's answers for one kept playlist (Android InboxPlaylistMatch): the first [checkedCount] songs have
/// been looked for; [tracks] by position.
struct InboxPlaylistMatch: Codable, Hashable, Sendable {
    var profileId: String
    var provider: String
    var checkedCount: Int
    var totalTracks: Int
    var tracks: [InboxPlaylistTrackMatch]
    var completed: Bool
    var updatedAt: Int64

    var byPosition: [Int: InboxPlaylistTrackMatch] {
        Dictionary(tracks.map { ($0.position, $0) }, uniquingKeysWith: { _, last in last })
    }
    var playable: [InboxPlaylistTrackMatch] { tracks.filter(\.isPlayable).sorted { $0.position < $1.position } }
    var removedCount: Int { tracks.filter(\.isRemoved).count }
    var foundCount: Int { playable.count }
    var effectiveTotal: Int { max(0, totalTracks - removedCount) }
    var remainingUnchecked: Int { max(0, totalTracks - checkedCount) }
}
