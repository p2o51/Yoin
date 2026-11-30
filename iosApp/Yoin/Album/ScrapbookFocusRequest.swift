import Foundation
import Observation

/// "Manage in Scrapbook" from Now Playing's About (Android
/// ScrapbookFocusRequest): the sheet leaves this request and opens the album
/// the usual way; the album page that lists the song takes it, moves to page 2
/// and opens the song's track sheet at that row's editor. Observable, so a
/// page already open behind Now Playing takes it too. A request nobody takes
/// within `freshFor` is dropped, so it can't hijack a later visit.
///
/// A note's album mention asks for page 2 on no particular song
/// (`requestAlbum`, Android requestAlbum): the album page that is that album
/// moves there.
@MainActor
@Observable
final class ScrapbookFocusRequest {
    static let shared = ScrapbookFocusRequest()

    struct Pending: Equatable {
        var songId: MediaId
        var at: Date
        /// The About row whose editor opens (nil: just the song's sheet).
        var edit: SongAboutStore.Entry.Ref?
        /// The song's sheet opens (Now Playing's Manage); false: the page only scrolls to the song's
        /// piece and points it out (the song menu's View in Scrapbook, Android onViewInScrapbook).
        var openSheet = true
        /// The album the asker opens for the song, when it knows it: that page opens on its scrapbook even before
        /// its tracks are in (`waits`).
        var albumId: MediaId? = nil
    }

    static let freshFor: TimeInterval = 10

    private(set) var pending: Pending?

    func request(songId: MediaId, album: MediaId? = nil, edit: SongAboutStore.Entry.Ref? = nil, openSheet: Bool = true,
                 now: Date = Date()) {
        pending = Pending(songId: songId, at: now, edit: edit, openSheet: openSheet || edit != nil, albumId: album)
    }

    struct PendingAlbum: Equatable {
        var albumId: MediaId
        var at: Date
    }

    /// The album-level request waiting to be taken, if any.
    private(set) var pendingAlbum: PendingAlbum?

    /// Page 2 of the album `albumId`, on no particular song.
    func requestAlbum(_ albumId: MediaId, now: Date = Date()) {
        pendingAlbum = PendingAlbum(albumId: albumId, at: now)
    }

    /// Whether the album-level request is for `albumId` and still fresh; leaves it in place (safe in a body).
    func wantsAlbum(_ albumId: MediaId, now: Date = Date()) -> Bool {
        guard let request = pendingAlbum else { return false }
        return request.albumId == albumId && now.timeIntervalSince(request.at) <= Self.freshFor
    }

    /// Whether a fresh request is waiting for this album page as it opens (Android `waitsFor`): album-level for
    /// `albumId`, or for a song asked for on `albumId` or listed in `songIds`. Only looks (safe in an init or a
    /// body): the page's own paths still take it. A page that opens on such a request starts on its scrapbook
    /// instead of sliding there from page 1 (owner 2026-11-30: 「能不能直接到目的地」); a page already open slides.
    func waits(for albumId: MediaId, songIds: [MediaId], now: Date = Date()) -> Bool {
        if wantsAlbum(albumId, now: now) { return true }
        guard let request = pending, now.timeIntervalSince(request.at) <= Self.freshFor else { return false }
        return request.albumId == albumId || songIds.contains(request.songId)
    }

    /// Takes the album-level request when it is for `albumId` and still fresh.
    func takeAlbum(_ albumId: MediaId, now: Date = Date()) -> Bool {
        guard let request = pendingAlbum else { return false }
        if now.timeIntervalSince(request.at) > Self.freshFor {
            pendingAlbum = nil
            return false
        }
        guard request.albumId == albumId else { return false }
        pendingAlbum = nil
        return true
    }

    /// Takes the request when it is for one of `songIds` and still fresh; nil otherwise.
    func take(for songIds: [MediaId], now: Date = Date()) -> Pending? {
        guard let request = pending else { return nil }
        if now.timeIntervalSince(request.at) > Self.freshFor {
            pending = nil
            return nil
        }
        guard songIds.contains(request.songId) else { return nil }
        pending = nil
        return request
    }
}
