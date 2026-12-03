import Foundation
import Observation

/// One-shot focus request for opening an album directly on a specific track row (for example from a
/// song link in Open in Yoin or Library Search) without auto-playing it (Android `AlbumTrackFocusRequest`).
@MainActor
@Observable
final class AlbumTrackFocusRequest {
    static let shared = AlbumTrackFocusRequest()

    struct Pending: Equatable {
        var albumId: MediaId
        var songId: MediaId
        var at: Date
    }

    static let freshFor: TimeInterval = 10

    private(set) var pending: Pending?

    func request(songId: MediaId, albumId: MediaId, now: Date = Date()) {
        pending = Pending(albumId: albumId, songId: songId, at: now)
    }

    /// True when a fresh request is waiting for [albumId] as the album page initializes.
    func waits(for albumId: MediaId, now: Date = Date()) -> Bool {
        guard let request = pending, now.timeIntervalSince(request.at) <= Self.freshFor else { return false }
        return request.albumId == albumId
    }

    /// Consumes and returns the pending song ID when fresh, targeting [albumId], and present in [songIds].
    func take(for albumId: MediaId, songIds: [MediaId], now: Date = Date()) -> MediaId? {
        guard let request = pending else { return nil }
        if now.timeIntervalSince(request.at) > Self.freshFor {
            pending = nil
            return nil
        }
        guard request.albumId == albumId, songIds.contains(request.songId) else { return nil }
        pending = nil
        return request.songId
    }
}
