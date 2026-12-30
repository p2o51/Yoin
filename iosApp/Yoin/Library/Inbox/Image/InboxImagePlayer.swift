import Foundation
import Network

/// The player, as a picture's page uses it (YOI-226; Android ImagePlayer): its songs are one list, started from here and
/// put right while it plays.
@MainActor
protocol ImagePlayer {
    var now: InboxNowPlaying? { get }
    /// What the player has was started as this picture's list.
    var hasList: Bool { get }
    var positionSec: Double { get }
    /// This picture's list, [songs] of [profileId]'s account (put in use first), from [start], [sec] into it.
    func playList(_ profileId: String, _ songs: [ImageMatch], start: Int, sec: Double, paused: Bool) async -> Bool
    /// One song to hear whether it is the right one; not the list.
    func hear(_ profileId: String, _ song: ImageMatch) async -> Bool
    /// [song] in the place of the one with the id [old], if this list is what the player has.
    func replace(_ old: String, with song: ImageMatch)
    func togglePause()
}

/// The app's player; the list is known by the picture it came from.
@MainActor
struct AppImagePlayer: ImagePlayer {
    let origin: String
    let model: AppModel

    init(entryId: String, model: AppModel) {
        origin = "picture:\(entryId)"
        self.model = model
    }

    var now: InboxNowPlaying? { InboxNowPlaying(model.player.currentTrack, isPlaying: model.player.isPlaying) }
    var hasList: Bool { model.player.playsFrom(origin) }
    var positionSec: Double { model.player.progress.positionSec }

    func playList(_ profileId: String, _ songs: [ImageMatch], start: Int, sec: Double, paused: Bool) async -> Bool {
        await play(profileId, songs, start: start, sec: sec, paused: paused, origin: origin)
    }

    func hear(_ profileId: String, _ song: ImageMatch) async -> Bool { await play(profileId, [song], start: 0) }

    private func play(_ profileId: String, _ songs: [ImageMatch], start: Int, sec: Double = 0, paused: Bool = false, origin: String? = nil) async -> Bool {
        guard songs.indices.contains(start), await InboxPlayback.use(profileId, model: model) else { return false }
        let entries = songs.compactMap { $0.entry(model.store) }
        guard entries.count == songs.count, entries.contains(where: { model.store.playable($0) != nil }) else { return false }
        model.play(entries, startAt: start, startSec: sec, paused: paused, origin: origin)
        return true
    }

    func replace(_ old: String, with song: ImageMatch) {
        guard let provider = song.provider, let track = song.entry(model.store).flatMap(model.store.playable) else { return }
        model.player.replace(from: origin, provider: provider, id: old, with: track)
    }

    func togglePause() { model.player.togglePlayPause() }
}

extension ImageMatch {
    /// This song as the queue and the playlists take it: its album is only named, so its page is found by the song.
    @MainActor
    func entry(_ store: LibraryStore) -> PlaylistEntry? {
        guard let provider, let mediaId else { return nil }
        let palette = artworkUrl.flatMap(URL.init(string:)).map { AppleMusicMapping.palette($0, key: mediaId) }
            ?? (store.mapping != nil ? store.placeholderPalette(coverId: coverKey ?? mediaId) : AppleMusicMapping.palette(nil, key: mediaId))
        let album = Album(id: MediaId(provider: provider, rawId: "song:\(mediaId)"), title: album ?? "", artist: artist ?? "", year: 0,
                          palette: palette, tracks: [])
        let track = Track(id: MediaId(provider: provider, rawId: mediaId), number: 1, title: title ?? "", durationSec: durationSec ?? 0,
                          rating: nil, artist: artist)
        return PlaylistEntry(album: album, track: track)
    }
}

extension ImageSong {
    /// The song it is in the account it is looked at in; nil: none.
    var answer: ImageMatch? { profileId.flatMap { answers[$0] }.flatMap { $0.mediaId == nil ? nil : $0 } }
}

/// Whether there is a network at all, for what a page says when no account answered.
@MainActor
@Observable
final class NetworkPresence {
    static let shared = NetworkPresence()
    private(set) var offline = false
    @ObservationIgnored private let monitor = NWPathMonitor()

    private init() {
        monitor.pathUpdateHandler = { [weak self] path in
            let offline = path.status != .satisfied
            Task { @MainActor in
                guard let self, self.offline != offline else { return }
                self.offline = offline
            }
        }
        monitor.start(queue: DispatchQueue(label: "com.gpo.yoin.network-presence"))
    }
}
