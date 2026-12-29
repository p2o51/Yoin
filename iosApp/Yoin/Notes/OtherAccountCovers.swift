import Foundation
import YoinShared

/**
 * Covers of another account's items (YOI-100, Android MentionArtwork): a mention another account on this device
 * owns, or a Mentioned in clipping written in another account. The account in use can't draw them, so they come
 * from that account's own plays (a server's cover id made into a URL on its own server, else the artwork URL kept),
 * else from that account's own service, asked once. Before, such a mention drew no cover at all.
 */
@MainActor
enum OtherAccountCovers {
    /// Other Subsonic accounts' clients, opened on first use (the picker's `LazySubsonicClient`).
    private static var clients: [String: LazySubsonicClient] = [:]

    static func subsonicClient(_ profileId: String) -> SubsonicClient? {
        if let open = clients[profileId] { return open.get() }
        guard let signIn = AppModel.shared.profiles.signIn(profileId) else { return nil }
        let lazy = LazySubsonicClient(signIn)
        clients[profileId] = lazy
        return lazy.get()
    }

    /// A cover key [owner]'s plays kept, as that account reads it; nil when there is none.
    static func palette(coverKey: String?, owner: NoteMentionOwner) -> CoverPalette? {
        guard let coverKey, !coverKey.isEmpty else { return nil }
        let palette: CoverPalette
        if owner.provider == MediaRef.companion.PROVIDER_SUBSONIC {
            guard let client = subsonicClient(owner.profileId) else { return nil }
            palette = SubsonicMapping(client: client).palette(coverId: coverKey)
        } else if owner.provider == PlexSource.provider {
            guard let plex = AppModel.shared.profiles.profile(owner.profileId)?.plexMapping else { return nil }
            palette = plex.palette(coverId: coverKey)
        } else {
            palette = AppleMusicMapping.palette(URL(string: coverKey), key: coverKey)
        }
        return palette.cover != nil ? palette : nil
    }

    /// The cover key [owner]'s latest play of [mention]'s song or album kept; nil when none did. Pure.
    nonisolated static func playedKey(_ mention: YoinNoteMention, plays: [PlayEvent]) -> String? {
        switch mention.kind {
        case .track: plays.last { $0.songId == mention.id && $0.coverKey?.isEmpty == false }?.coverKey
        case .album: plays.last { $0.albumId == mention.id && $0.coverKey?.isEmpty == false }?.coverKey
        default: nil
        }
    }

    /// What [owner]'s plays know of [mention]'s cover: no network.
    static func played(_ mention: YoinNoteMention, owner: NoteMentionOwner) -> CoverRef? {
        guard let profile = AppModel.shared.profiles.profile(owner.profileId),
              let account = MemoryLedgerSource.account(of: profile) else { return nil }
        let plays = HistoryStore.shared.plays(scope: MemoryLedgerSource.historyScope(account), provider: account.provider)
        return palette(coverKey: playedKey(mention, plays: plays), owner: owner)?.cover
    }

    enum ItemKind { case album, track, artist }

    /// Asks [owner]'s own service for [mention]'s cover (once per mention: the caller keeps the answer).
    static func load(_ mention: YoinNoteMention, owner: NoteMentionOwner) async -> CoverRef? {
        let kind: ItemKind
        switch mention.kind {
        case .album: kind = .album
        case .track: kind = .track
        case .artist: kind = .artist
        default: return nil
        }
        return await load(kind: kind, id: mention.id, owner: owner)
    }

    /// Asks [owner]'s own service for a backlink source's cover (unplayed synced albums or songs, YOI-100).
    static func load(source: BacklinkSource, owner: NoteMentionOwner) async -> CoverRef? {
        switch source {
        case .albumNote(_, let albumId, _, _), .review(let albumId, _, _):
            return await load(kind: .album, id: albumId, owner: owner)
        case .songNote(_, let trackId, _, _, _, let albumId, _):
            if let albumId, !albumId.isEmpty {
                return await load(kind: .album, id: albumId, owner: owner)
            }
            return await load(kind: .track, id: trackId, owner: owner)
        }
    }

    static func load(kind: ItemKind, id: String, owner: NoteMentionOwner) async -> CoverRef? {
        let model = AppModel.shared
        switch owner.provider {
        case MediaRef.companion.PROVIDER_SUBSONIC:
            guard let client = subsonicClient(owner.profileId) else { return nil }
            let coverId: String?
            switch kind {
            case .album: coverId = (try? await client.getAlbum(id: id))?.coverArtId
            case .track: coverId = (try? await client.getSong(id: id))?.coverArtId
            case .artist:
                let artist = try? await client.getArtist(id: id)
                coverId = artist?.coverArtId ?? artist?.albums.first?.coverArtId
            }
            guard let coverId else { return nil }
            return SubsonicMapping(client: client).palette(coverId: coverId).cover
        case PlexSource.provider:
            guard let source = model.profiles.plexSource(owner.profileId) else { return nil }
            switch kind {
            case .album: return (try? await source.album(id))?.palette.cover
            case .track: return source.mapping.palette(coverId: (try? await source.track(id))?.coverArtId).cover
            case .artist: return source.mapping.palette(coverId: (try? await source.artist(id))?.coverArtId).cover
            }
        case SpotifyMapping.provider:
            guard let source = model.spotifySource(forProfile: owner.profileId) else { return nil }
            switch kind {
            case .album: return (try? await source.album(id))?.palette.cover
            case .track: return (try? await source.track(id))?.album.palette.cover
            case .artist: return (try? await source.artist(id))?.palette.cover
            }
        case AppleMusicMapping.provider:
            switch kind {
            case .album: return (try? await model.store.appleMusic.album(id))?.palette.cover
            case .track: return await model.store.appleMusic.catalogEntry(id)?.album.palette.cover
            case .artist: return (try? await model.store.appleMusic.artist(id))?.palette.cover
            }
        default:
            return nil
        }
    }
}
