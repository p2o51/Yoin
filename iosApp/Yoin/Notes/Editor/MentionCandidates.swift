import Foundation
import YoinShared

/*
 * What the @ picker offers (YOI-94; Android ui/notes/editor/MentionCandidates.kt): before anything is typed, the
 * account in use's playing song (with its album and artist) and recent plays; then Library search's own rows for
 * the words typed, from whichever account on the device the picker is set to. Another account's library is read
 * through a client of the picker's own (as playlist backups read accounts not in use): the app's account in use
 * never changes while picking.
 */

/// One item the picker can pick: what it inserts, and the account it came from.
struct MentionRow: Hashable, Identifiable {
    var kind: MentionKind
    var provider: String
    var rawId: String
    var title: String
    /// A song's or album's artist; nil for an artist.
    var artist: String?
    /// A song's album.
    var album: String?
    var cover: CoverRef?
    var source: YoinMentionSource
    /// The account key of the account it was picked from (the mention's `acc`); nil when not known.
    var account: String? = nil

    var id: String { "\(kind.token)|\(provider)|\(rawId)" }

    /// What picking it inserts; nil when the provider or id can't make a mention.
    var mention: YoinNoteMention? {
        YoinNoteEditor.shared.mentionInAccount(kind: kind, provider: provider, id: rawId, title: title, artist: artist,
                                               album: album, account: account)
    }

    /// A song row of Library search's results.
    static func song(_ album: Album, _ track: Track, account: String?, source: YoinMentionSource = .search) -> MentionRow {
        MentionRow(kind: .track, provider: track.id.provider, rawId: track.id.rawId, title: track.title,
                   artist: (track.artist ?? album.artist).nonBlank, album: album.title.nonBlank,
                   cover: album.palette.cover, source: source, account: account)
    }

    static func album(_ album: Album, account: String?, source: YoinMentionSource = .search) -> MentionRow {
        MentionRow(kind: .album, provider: album.id.provider, rawId: album.id.rawId, title: album.title,
                   artist: album.artist.nonBlank, album: nil, cover: album.palette.cover, source: source, account: account)
    }

    static func artist(_ artist: SearchView.ArtistHit, account: String?, source: YoinMentionSource = .search) -> MentionRow {
        MentionRow(kind: .artist, provider: artist.id.provider, rawId: artist.serverId ?? artist.id.rawId,
                   title: artist.name, artist: nil, album: nil, cover: artist.palette.cover, source: source,
                   account: account)
    }
}

/// One account the picker can search: the one in use, or another this device can read without switching to it.
struct MentionPickerAccount: Identifiable, Equatable {
    var profileId: String
    var provider: String
    var name: String
    var service: Profile.Service
    /// Its avatar shape (ProfileManager.avatarShapes), for its mark.
    var shape: Int
    /// Its account key (MentionAccountKeys): written as the `acc` of what is picked from it.
    var key: String?
    var inUse: Bool

    var id: String { profileId }
}

/// Where the picker's rows come from.
@MainActor
protocol MentionRowSource {
    /// The accounts on this device the picker can search, the one in use first; empty signed out (the mock
    /// library, which the picker searches with no account).
    func accounts() -> [MentionPickerAccount]
    /// Before anything is typed: [account]'s playing song, album and artist (the one in use) and recent plays.
    func recent(_ account: MentionPickerAccount?) -> SearchResultSet
    /// [query] in [account]'s library, as Library search lists it.
    func search(_ query: String, in account: MentionPickerAccount?) async throws -> SearchResultSet
    /// Lets go of what reading other accounts opened (the picker has gone).
    func close()
}

/// Pinyin for Chinese names from the system's own transform (CFStringTransform Mandarin → Latin, marks
/// stripped), so Yoin carries no table: "纽约" → "niu yue". Nil for names without Han characters.
final class PinyinRomanizer: NSObject, YoinMentionRomanizer, @unchecked Sendable {
    static let shared = PinyinRomanizer()
    private let cache = NSCache<NSString, NSString>()

    func romanize(text: String) -> String? {
        guard text.unicodeScalars.contains(where: Self.isHan) else { return nil }
        if let hit = cache.object(forKey: text as NSString) { return hit as String }
        let s = NSMutableString(string: text)
        guard CFStringTransform(s, nil, kCFStringTransformMandarinLatin, false),
              CFStringTransform(s, nil, kCFStringTransformStripCombiningMarks, false) else { return nil }
        cache.setObject(s, forKey: text as NSString)
        return s as String
    }

    static func isHan(_ u: Unicode.Scalar) -> Bool {
        u.properties.isIdeographic || (0x3400...0x9FFF).contains(u.value) || (0x20000...0x323AF).contains(u.value)
    }
}

/// The device's accounts: the one in use through the library's own sources, the others through clients of the
/// picker's own (Subsonic: the account's sign-in; Spotify: its tokens; Apple Music: this device's), opened at
/// their first search and closed with the picker. Subsonic and Plex search their library (as Library search does);
/// Apple Music and Spotify their catalogue, which holds whatever a note may name.
@MainActor
final class AccountMentionRows: MentionRowSource {
    /// Recent plays offered before anything is typed.
    static let recentLimit = 40
    static let recentAlbumLimit = 24

    private var subsonic: [String: LazySubsonicClient] = [:]
    private var spotify: [String: SpotifySource] = [:]

    func accounts() -> [MentionPickerAccount] {
        let model = AppModel.shared
        guard model.store.isReal else { return [] }
        let profiles = model.profiles
        let shapes = profiles.avatarShapes
        let all = profiles.profiles.compactMap { p -> MentionPickerAccount? in
            let inUse = p.id == profiles.activeId
            guard inUse || LiveBackupAccounts.shared.canRead(p.id) else { return nil }
            return MentionPickerAccount(profileId: p.id, provider: PlaylistBackups.provider(of: p), name: p.title,
                                        service: p.service, shape: shapes[p.id] ?? 0,
                                        key: MentionAccountKeys.key(of: p), inUse: inUse)
        }
        return all.filter(\.inUse) + all.filter { !$0.inUse }
    }

    func recent(_ account: MentionPickerAccount?) -> SearchResultSet {
        let model = AppModel.shared
        guard model.store.isReal else { return Self.mockRecent() }
        guard let account else { return SearchResultSet() }
        var set = account.inUse ? Self.playing() : SearchResultSet()
        let scope = account.inUse ? model.store.historyScope
            : model.profiles.profile(account.profileId).flatMap { model.libraryScope(of: $0) }
        guard let scope else { return set }
        var songs = Set(set.tracks.map(\.1.id.rawId))
        var albums = Set(set.albums.map(\.id.rawId))
        for p in HistoryStore.shared.plays(scope: scope, provider: account.provider).reversed() {
            guard !p.songId.isEmpty, !p.title.isEmpty else { continue }
            let albumId = p.albumId.flatMap { $0.isEmpty || $0.hasPrefix("song:") ? nil : $0 }
            let palette = palette(coverKey: p.coverKey, id: p.albumId ?? p.songId, account: account)
            let album = Album(id: MediaId(provider: p.provider, rawId: albumId ?? ""), title: p.album,
                              artist: p.artist, year: 0, palette: palette, tracks: [])
            if set.tracks.count < Self.recentLimit, songs.insert(p.songId).inserted {
                let track = Track(id: MediaId(provider: p.provider, rawId: p.songId), number: 1, title: p.title,
                                  durationSec: max(1, Int(p.durationSec)), artist: p.artist.nonBlank)
                set.tracks.append((album, track))
            }
            if let albumId, !p.album.isEmpty, set.albums.count < Self.recentAlbumLimit, albums.insert(albumId).inserted {
                set.albums.append(album)
            }
            if set.tracks.count >= Self.recentLimit, set.albums.count >= Self.recentAlbumLimit { break }
        }
        return set
    }

    func search(_ query: String, in account: MentionPickerAccount?) async throws -> SearchResultSet {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines)
        let model = AppModel.shared
        let store = model.store
        guard store.isReal else { return Self.mockSearch(q) }
        guard !q.isEmpty, let account, let profile = model.profiles.profile(account.profileId) else { return SearchResultSet() }
        switch profile.service {
        case .subsonic:
            guard let client = account.inUse ? store.client : subsonicClient(profile.id) else { return SearchResultSet() }
            let mapping = SubsonicMapping(client: client)
            // Library search's counts (LibraryStore.runSearch).
            let r = try await client.search3(query: q, artistCount: 20, albumCount: 30, songCount: 40)
            return Self.results(artists: r.artists.map(mapping.artistItem), albums: r.albums.map(mapping.album),
                                songs: r.songs.enumerated().map { mapping.entry($1, index: $0) })
        case .plex:
            guard let source = account.inUse ? store.plex : model.profiles.plexSource(profile.id) else { return SearchResultSet() }
            let r = try await source.search(q)
            return Self.results(artists: r.artists, albums: r.albums, songs: r.songs)
        case .appleMusic:
            let apple = account.inUse ? (store.apple ?? store.appleMusic) : store.appleMusic
            let r = try await apple.search(q)
            return Self.results(artists: r.artists, albums: r.albums, songs: r.songs)
        case .spotify:
            guard let source = account.inUse ? store.spotify : spotifySource(profile.id) else { return SearchResultSet() }
            let r = try await source.search(q, kinds: [.songs, .albums, .artists])
            return Self.results(artists: r.artists, albums: r.albums, songs: r.songs)
        }
    }

    func close() {
        for client in subsonic.values { client.close() }
        subsonic = [:]
        spotify = [:]
    }

    // MARK: Pieces

    private func subsonicClient(_ profileId: String) -> SubsonicClient? {
        if let open = subsonic[profileId] { return open.get() }
        guard let signIn = AppModel.shared.profiles.signIn(profileId) else { return nil }
        let lazy = LazySubsonicClient(signIn)
        subsonic[profileId] = lazy
        return lazy.get()
    }

    private func spotifySource(_ profileId: String) -> SpotifySource? {
        if let open = spotify[profileId] { return open }
        let made = AppModel.shared.spotifySource(forProfile: profileId)
        spotify[profileId] = made
        return made
    }

    /// A play's cover in [account] (Subsonic, Plex: its cover id on that server; other services: the artwork URL kept).
    private func palette(coverKey: String?, id: String, account: MentionPickerAccount) -> CoverPalette {
        if account.provider == AccountScope.subsonicProvider,
           let client = account.inUse ? AppModel.shared.store.client : subsonicClient(account.profileId) {
            return SubsonicMapping(client: client).palette(coverId: coverKey ?? id)
        }
        if let plex = AppModel.shared.profiles.profile(account.profileId)?.plexMapping { return plex.palette(coverId: coverKey) }
        return AppleMusicMapping.palette(coverKey.flatMap(URL.init(string:)), key: id)
    }

    /// The service's rows as Library search holds them.
    static func results(artists: [LibraryItem], albums: [Album], songs: [PlaylistEntry]) -> SearchResultSet {
        SearchResultSet(artists: artists.map {
                            SearchView.ArtistHit(id: $0.id, name: $0.title, serverId: $0.id.rawId, palette: $0.palette,
                                                 seed: 0, albumCount: $0.count)
                        },
                        albums: albums, playlists: [], tracks: songs.map { ($0.album, $0.track) })
    }

    /// What is playing: the song, its album and its artist.
    private static func playing() -> SearchResultSet {
        let playback = AppModel.shared.playback
        let album = playback.album, track = playback.track
        guard !track.title.isEmpty, !track.id.rawId.isEmpty else { return SearchResultSet() }
        var set = SearchResultSet(tracks: [(album, track)])
        if !album.id.rawId.isEmpty, !album.id.rawId.hasPrefix("song:"), !album.title.isEmpty { set.albums = [album] }
        if let artistId = album.artistId, !artistId.isEmpty, !album.artist.isEmpty {
            set.artists = [SearchView.ArtistHit(id: MediaId(provider: album.id.provider, rawId: artistId), name: album.artist,
                                                serverId: artistId, palette: album.palette, seed: album.seed, albumCount: nil)]
        }
        return set
    }

    /// The mock library (screenshots, signed out): its songs as recent plays.
    static func mockRecent() -> SearchResultSet {
        let albums = Array(MockLibrary.allAlbums.prefix(6))
        return SearchResultSet(albums: albums,
                               tracks: albums.flatMap { album in album.tracks.prefix(2).map { (album, $0) } })
    }

    /// The mock "service" matches like a search would: names holding the words, accents and case folded.
    static func mockSearch(_ q: String) -> SearchResultSet {
        guard !q.isEmpty else { return mockRecent() }
        let ranking = YoinMentionRanking.shared
        func hit(_ title: String, _ artist: String?) -> Bool {
            ranking.tier(query: q, title: title, artist: artist, romanizer: PinyinRomanizer.shared) != .none
        }
        let albums = MockLibrary.allAlbums
        return SearchResultSet(albums: albums.filter { hit($0.title, $0.artist) },
                               tracks: albums.flatMap { album in
                                   album.tracks.filter { hit($0.title, $0.artist ?? album.artist) }.map { (album, $0) }
                               })
    }
}
