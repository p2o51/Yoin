import Foundation
import YoinShared

/// Play and Save playlist for a kept playlist's songs found in one account (Android InboxPlaylistActions, YOI-63):
/// used from the row's per-account lines and from the songs page.
@MainActor
enum InboxPlaylistActions {
    /// How long a switch to the account waits for its library before giving up.
    static let switchWait: Duration = .seconds(4)

    /// Plays [entryId]'s songs found in [profileId], in playlist order, from the song at [startPosition] (the first
    /// when nil). Switches to [profileId] first when another account is in use; makes no playlist anywhere.
    @discardableResult
    static func play(_ entryId: String, profileId: String, startPosition: Int? = nil,
                     model: AppModel = .shared, store: InboxStore = .shared) async -> Bool {
        guard let match = store.playlistMatch(entryId, profileId: profileId) else { return false }
        let found = match.playable
        guard !found.isEmpty else { return false }
        if model.profiles.activeId != profileId {
            await model.profiles.switchTo(profileId)
            let deadline = ContinuousClock.now + switchWait
            while model.profiles.activeId != profileId, ContinuousClock.now < deadline {
                try? await Task.sleep(for: .milliseconds(100))
            }
        }
        let entries = found.enumerated().compactMap { i, m in Self.entry(m, number: i + 1, store: model.store) }
        guard model.profiles.activeId == profileId, let first = entries.first, model.store.playable(first) != nil else {
            PlaylistActions.shared.show(InboxPlaylistCopy.playFailed)
            return false
        }
        let start = startPosition.flatMap { p in found.firstIndex { $0.position == p } }
        model.play(entries, startAt: start)
        return true
    }

    /// A found song as a queue entry: its album when the search named one (a loose song's stand-in otherwise).
    static func entry(_ m: InboxPlaylistTrackMatch, number: Int, store: LibraryStore) -> PlaylistEntry? {
        guard m.isPlayable, let provider = m.provider, let rawId = m.rawId else { return nil }
        let albumId = m.albumId.flatMap { $0.isEmpty ? nil : $0 }
        let palette = provider == PlexSource.provider ? store.placeholderPalette(coverId: m.coverKey)
            : provider == MediaRef.companion.PROVIDER_SUBSONIC
            ? store.placeholderPalette(coverId: albumId ?? rawId)
            : AppleMusicMapping.palette(m.artworkUrl.flatMap(URL.init(string:)), key: albumId ?? rawId)
        let album = Album(id: MediaId(provider: provider, rawId: albumId ?? "song:\(rawId)"), title: m.album ?? "",
                          artist: m.artist ?? "", year: 0, palette: palette, tracks: [])
        let track = Track(id: MediaId(provider: provider, rawId: rawId), number: number, title: m.title ?? "",
                          durationSec: m.durationSec ?? 0, rating: nil, artist: m.artist)
        return PlaylistEntry(album: album, track: track)
    }

    /// Makes a playlist named as the entry in [profileId] holding every song found there (Android saveAsPlaylist),
    /// the restore's write (`PlaylistRestore.write`); a toast says how it went.
    @discardableResult
    static func save(_ entryId: String, profileId: String, accounts: BackupAccounts = LiveBackupAccounts.shared,
                     store: InboxStore = .shared) async -> Bool {
        guard let entry = store.entry(entryId), let match = store.playlistMatch(entryId, profileId: profileId) else {
            return false
        }
        let ids = match.playable.compactMap(\.trackId)
        guard !ids.isEmpty else { return false }
        guard let destination = accounts.destination(profileId) else {
            PlaylistActions.shared.show(InboxPlaylistCopy.saveFailed)
            return false
        }
        defer { destination.close() }
        let write = await PlaylistRestore.write(name: entry.title, description: store.playlist(entryId)?.description,
                                                trackIds: ids, to: destination)
        guard write.created || write.added > 0 else {
            PlaylistActions.shared.show(InboxPlaylistCopy.saveFailed)
            return false
        }
        let name = InboxCoordinator.shared.accounts().first { $0.id == profileId }?.name ?? match.provider
        PlaylistActions.shared.show(InboxPlaylistCopy.saved(account: name, title: entry.title, count: Int(write.added)))
        return true
    }
}
