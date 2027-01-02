import Foundation
import YoinShared

/// What the Inbox's rows play (Inbox phase 2; Android InboxPlayback): an entry's own audio, as temporary tracks, or the
/// version one of the listener's accounts found. A share is read again before it plays (its track tokens fresh, and
/// whether it is still there): gone, its rows read 已失效 and a notice says so, offering the version an account found
/// when there is one; unreachable, it plays from what was read before. A file plays from its copy.
@MainActor
final class InboxPlayback {
    static let shared = InboxPlayback()

    var store: InboxStore = .shared
    var shares = NavidromeShareReader.live
    /// Starts temporary tracks on the player (`AppModel.playTemporary`).
    var playTemporary: @MainActor ([PlayableTrack], Int) -> Void = { tracks, start in
        AppModel.shared.playTemporary(tracks, startAt: start)
    }
    /// Plays what [profileId] found of an entry, switching to that account first.
    var playMatch: @MainActor (_ profileId: String, _ entry: InboxEntry, _ match: InboxMatch) async -> Bool = {
        await InboxPlayback.appPlayMatch(profileId: $0, entry: $1, match: $2)
    }
    var notify: @MainActor (String, PlaylistActions.ToastAction?) -> Void = { text, action in
        PlaylistActions.shared.show(text, action: action)
    }
    var accountName: @MainActor (String) -> String? = { id in
        InboxCoordinator.shared.accounts().first { $0.id == id }?.name
    }
    var clock: () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1000) }
    /// Fetches a share's download (Navidrome's zip) into a file; nil when it couldn't.
    var fetch: @Sendable (URL, String) async -> URL? = { url, name in await InboxPlayback.download(url, name: name) }

    /// How Now Playing and the queue name where an entry's own audio came from ("Navidrome 分享", "微信文件").
    static func fromLabel(_ original: InboxOriginal) -> String {
        switch original.type {
        case .navidromeShare: InboxOriginalCopy.share
        case .file: original.appName.map(InboxOriginalCopy.fileFrom) ?? InboxOriginalCopy.file
        }
    }

    /// [entryId]'s own audio from track [startIndex], as temporary tracks; false when it can't play now.
    @discardableResult
    func playOriginal(_ entryId: String, startIndex: Int = 0) async -> Bool {
        guard let entry = store.entry(entryId), var original = store.original(entryId) else { return false }
        switch original.type {
        case .navidromeShare:
            guard let link = original.share else { return false }
            switch await shares.read(link) {
            case .ok(let info):
                original = NavidromeShares.original(entryId, link, info, now: clock())
                store.refreshOriginal(original)
            case .gone, .notAShare:
                store.markOriginalExpired(entryId)
                sayExpired(entryId)
                return false
            case .unreachable:
                // Unreachable now: the tokens read before may still play.
                if original.expired {
                    sayExpired(entryId)
                    return false
                }
            }
        case .file:
            if !original.playable {
                notify(InboxOriginalCopy.fileMissing, nil)
                return false
            }
        }
        let latest = store.entry(entryId) ?? entry
        let tracks = InboxTemporaryTracks.of(latest, original, from: Self.fromLabel(original))
        guard !tracks.isEmpty else {
            notify(InboxOriginalCopy.playFailed, nil)
            return false
        }
        playTemporary(tracks, min(max(0, startIndex), tracks.count - 1))
        return true
    }

    /// The version [profileId] found of [entryId] (the account switched to first when it isn't in use).
    @discardableResult
    func playOn(_ entryId: String, profileId: String) async -> Bool {
        guard let entry = store.entry(entryId), let match = store.matches(entryId)[profileId],
              match.found != nil else { return false }
        let played = await playMatch(profileId, entry, match)
        if !played { notify(InboxOriginalCopy.playFailed, nil) }
        return played
    }

    /// 下载到手机文件: a downloadable share's audio as Navidrome sends it (the share's files in a zip, one song too),
    /// fetched to a file for the system's share sheet (Save to Files). nil when it can't be saved.
    func download(_ entryId: String) async -> URL? {
        guard let original = store.original(entryId), original.downloadable, let link = original.share,
              let url = URL(string: link.downloadUrl) else { return nil }
        let title = store.entry(entryId)?.title ?? link.shareId
        let file = await fetch(url, Self.downloadName(title))
        if file == nil { notify(InboxOriginalCopy.downloadFailed, nil) }
        return file
    }

    /// The file name 下载到手机文件 suggests: the entry's title, as the zip Navidrome sends.
    nonisolated static func downloadName(_ title: String) -> String {
        let cleaned = title.replacingOccurrences(of: #"[\\/:*?"<>|]"#, with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return (cleaned.isEmpty ? "Navidrome" : cleaned) + ".zip"
    }

    /// 分享链接已失效, with 播放 <account> 里的 when an account found it.
    private func sayExpired(_ entryId: String) {
        let found = store.matches(entryId).first { $0.value.found != nil }
        let name = found.flatMap { accountName($0.key) }
        let action: PlaylistActions.ToastAction? = if let found, let name {
            PlaylistActions.ToastAction(label: InboxOriginalCopy.playOn(name)) { [weak self] in
                Task { await self?.playOn(entryId, profileId: found.key) }
            }
        } else {
            nil
        }
        notify(InboxOriginalCopy.shareExpired, action)
    }

    // MARK: The app's player and network

    /// How long a switch to the account waits for its library before giving up (Android SWITCH_WAIT_MS).
    static let switchWait: Duration = .seconds(4)

    /// Puts [profileId]'s account in use, as playing from it does; false: it didn't come up.
    static func use(_ profileId: String, model: AppModel = .shared) async -> Bool {
        if model.profiles.activeId != profileId {
            await model.profiles.switchTo(profileId)
            let deadline = ContinuousClock.now + switchWait
            while model.profiles.activeId != profileId, ContinuousClock.now < deadline {
                try? await Task.sleep(for: .milliseconds(100))
            }
        }
        return model.profiles.activeId == profileId
    }

    static func appPlayMatch(profileId: String, entry: InboxEntry, match: InboxMatch, model: AppModel = .shared) async -> Bool {
        guard let found = match.found, await use(profileId, model: model) else { return false }
        switch entry.kind {
        case .album:
            let stub = Album(id: MediaId(provider: match.provider, rawId: found.mediaId), title: found.title, artist: "", year: 0,
                             palette: AppleMusicMapping.palette(nil, key: found.mediaId), tracks: [])
            let album = await model.store.fullAlbum(stub)
            guard !album.tracks.isEmpty else { return false }
            model.play(album.tracks.map { PlaylistEntry(album: album, track: $0) }, from: .album(album))
            return true
        default:
            guard let song = song(entry, match, profileId: profileId, store: model.store),
                  model.store.playable(song) != nil else { return false }
            model.play([song])
            return true
        }
    }

    /// The song [match] found of [entry], as the queue takes it: what the entry and the match say of it, at once. What
    /// neither says (an entry that came without a cover) the player asks the account for (`SongDetailsFill`).
    static func song(_ entry: InboxEntry, _ match: InboxMatch, profileId: String, store: LibraryStore) -> PlaylistEntry? {
        guard let found = match.found else { return nil }
        let id = found.mediaId
        // A file shared in has its cover in the app's own folder, which no kept row may name.
        let artwork = entry.artworkUrl.flatMap(URL.init(string:)).flatMap { ["http", "https"].contains($0.scheme) ? $0 : nil }
        let coverKey = entry.coverProfileId == profileId ? entry.coverKey : nil
        let palette = if let artwork {
            AppleMusicMapping.palette(artwork, key: id)
        } else if store.mapping != nil, let cover = coverKey ?? (match.provider == MediaRef.companion.PROVIDER_SUBSONIC ? id : nil) {
            store.placeholderPalette(coverId: cover)
        } else {
            AppleMusicMapping.palette(nil, key: id)
        }
        let artist = entry.artist.isUnsaid ? nil : entry.artist
        let album = Album(id: MediaId(provider: match.provider, rawId: "song:\(id)"), title: found.detail ?? entry.album ?? "",
                          artist: artist ?? "", year: 0, palette: palette, tracks: [])
        let track = Track(id: MediaId(provider: match.provider, rawId: id), number: 1,
                          title: found.title.isUnsaid ? entry.title : found.title, durationSec: entry.durationSec ?? 0,
                          rating: nil, artist: artist)
        return PlaylistEntry(album: album, track: track)
    }

    nonisolated static func download(_ url: URL, name: String) async -> URL? {
        do {
            let (temp, response) = try await NavidromeShareReader.session.download(from: url)
            guard ((response as? HTTPURLResponse)?.statusCode ?? 200) == 200 else { return nil }
            let dir = FileManager.default.temporaryDirectory.appendingPathComponent("InboxDownloads", isDirectory: true)
            try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            let target = dir.appendingPathComponent(name)
            try? FileManager.default.removeItem(at: target)
            try FileManager.default.moveItem(at: temp, to: target)
            return target
        } catch {
            return nil
        }
    }
}
