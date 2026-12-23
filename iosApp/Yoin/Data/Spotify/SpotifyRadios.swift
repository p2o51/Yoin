import Foundation
import Observation

/*
 * Spotify's radios on Home's Made For You (Android SpotifyRadios.kt, #483; owner 2026-12-05,
 * 「这几个可以一起放到 made for you 里面」): the artist and song radios Spotify lists for the account, after its
 * own Made For You playlists.
 *
 * Read through the Spotify iOS SDK's public content API (`SPTAppRemoteContentAPI`), the same reads Made For You
 * already makes: `fetchRecommendedContentItems(forType: default)` lists Spotify's Home as `spotify:section:…`
 * containers and `fetchChildren(of:)` their cards (SDKAppRemoteLink.fetchRecommendedContainers). "Recommended
 * Stations" holds the radios — `spotify:playlist:37i9dQZF1E4…` / `37i9dQZF1E8…`, titled "<Name> Radio", the subtitle
 * five of its artists — and a radio played lately shows up in other sections too. Section ids differ per account
 * and titles per language, so neither is hard-coded: every section is looked through, a radio is told by its id
 * prefix or its title, and a section whose title says stations gives all its Spotify-made playlists. Nothing here
 * plays, queues or skips; no Web API (it won't serve Spotify-made playlists to a Development Mode app).
 *
 * The radio Spotify plays now (its player context, which App Remote's player state already carries) comes
 * first, and is remembered for the account so it stays once Spotify moves on.
 */
enum SpotifyRadios {
    /// How many radios Made For You shows, after the account's own playlists (Android HOME_RADIO_MAX).
    static let homeMax = 8
    /// How many radios played in Spotify are remembered per account (Android REMEMBERED_RADIO_MAX).
    static let rememberedMax = 4

    /// One radio as a listing gave it. [image]: App Remote's `spotify:image:…` or an https URL; nil when none.
    struct Radio: Codable, Equatable, Sendable {
        var rawId: String
        var title: String
        var subtitle: String
        var image: String?
    }

    /// Playlists Spotify makes for one account (Made For You, radios), as opposed to its editorial ones.
    static let personalPrefix = "37i9dQZF1E"
    static let playlistURIPrefix = "spotify:playlist:"
    private static let spotifyMadePrefix = "37i9dQZ"

    /// An artist (F1E4) or song (F1E8) radio by its id (Android `madeForYouKind` → Radio; seen 2026-12-05).
    static func isRadioId(_ rawId: String) -> Bool {
        guard rawId.hasPrefix(spotifyMadePrefix) else { return false }
        let rest = rawId.dropFirst(spotifyMadePrefix.count)
        return rest.hasPrefix("F1E4") || rest.hasPrefix("F1E8")
    }

    /// A Made For You kind the id names (daylist, Discover Weekly, Release Radar, On Repeat, Daily Mix, Blend,
    /// the genre / mood mixes, the radios); false for an unknown prefix (Android `MadeForYouKind.Other`).
    static func hasKnownKind(_ rawId: String) -> Bool {
        guard rawId.hasPrefix(spotifyMadePrefix) else { return false }
        let rest = rawId.dropFirst(spotifyMadePrefix.count)
        return ["EVXc", "EVXb", "F1EP", "F1Ep", "F1E3", "F1EJ", "F1EQ", "F1EV", "F1EI", "F1E4", "F1E8"]
            .contains { rest.hasPrefix($0) }
    }

    /// [item] as a radio, or nil when it isn't one: a playlist Spotify makes for the account (`37i9dQZF1E…`) that
    /// is a radio by its id, or one of no known kind titled "… Radio" (电台, ラジオ, 라디오) or listed in a stations
    /// section ([inStations]) (Android `toRadio`).
    static func radio(_ item: SpotifyContentItem, inStations: Bool) -> Radio? {
        guard item.uri.hasPrefix(playlistURIPrefix) else { return nil }
        let rawId = String(item.uri.dropFirst(playlistURIPrefix.count))
        let title = item.title.trimmingCharacters(in: .whitespacesAndNewlines)
        guard rawId.hasPrefix(personalPrefix), !title.isEmpty else { return nil }
        let radio = isRadioId(rawId) || (!hasKnownKind(rawId) && (inStations || titleSaysRadio(title)))
        guard radio else { return nil }
        return Radio(rawId: rawId, title: item.title,
                     subtitle: item.subtitle.trimmingCharacters(in: .whitespacesAndNewlines),
                     image: item.imageIdentifier.flatMap { $0.isEmpty ? nil : $0 })
    }

    /// The radios in Spotify's Home sections, in their order, each once, at most [max] (Android `spotifyRadios`;
    /// iOS reads every section's children in one go, so there is no early stop).
    static func radios(in containers: [SpotifyContentContainer], max: Int = homeMax) -> [Radio] {
        var found: [Radio] = []
        for c in containers {
            let stations = sectionSaysStations(c.title)
            for item in c.items {
                if let r = radio(item, inStations: stations) { found.append(r) }
            }
        }
        return Array(merged(found).prefix(max))
    }

    /// The radio Spotify plays in the context [uri] titled [title] (its player state), or nil when it plays
    /// something else (or nothing) (Android `radioPlaying`).
    static func playing(contextURI uri: String?, title: String?) -> Radio? {
        guard let uri, !uri.isEmpty else { return nil }
        return radio(SpotifyContentItem(title: title ?? "", subtitle: "", uri: uri, imageIdentifier: nil,
                                        isPlayable: true, isContainer: false), inStations: false)
    }

    /// [remembered] with [radio] first (keeping what was known of it), at most [max] (Android `rememberRadio`).
    static func remember(_ remembered: [Radio], _ radio: Radio, max: Int = rememberedMax) -> [Radio] {
        Array(merged([radio] + remembered).prefix(max))
    }

    /// Home's Made For You shelf (Android `madeForYouShelf`): the account's own playlists ([own], in their order),
    /// then its radios — the one Spotify plays now, those played before (latest first), then those Spotify
    /// recommends — each once, none that is already one of [own], at most [max].
    static func shelf(own: [LibraryItem], playing: Radio?, remembered: [Radio], recommended: [Radio],
                      max: Int = homeMax) -> [LibraryItem] {
        var ownIds = Set<String>()
        let ownOnce = own.filter { ownIds.insert($0.id.rawId).inserted }
        let radios = merged([playing].compactMap { $0 } + remembered + recommended)
            .filter { !ownIds.contains($0.rawId) }
            .prefix(max)
        return ownOnce + radios.map(item)
    }

    /// Each radio once, where it first appears, with the subtitle and cover any listing of it had.
    static func merged(_ radios: [Radio]) -> [Radio] {
        var order: [String] = []
        var byId: [String: Radio] = [:]
        for r in radios {
            guard var kept = byId[r.rawId] else {
                order.append(r.rawId)
                byId[r.rawId] = r
                continue
            }
            if kept.subtitle.isEmpty, !r.subtitle.isEmpty { kept.subtitle = r.subtitle }
            if kept.image == nil, let image = r.image { kept.image = image }
            byId[r.rawId] = kept
        }
        return order.compactMap { byId[$0] }
    }

    /// The radio as a Made For You card: its name, and five of its artists under it (Spotify's subtitle; one
    /// Spotify plays gives none: "Spotify", Android `cardSubtitle`).
    static func item(_ r: Radio) -> LibraryItem {
        let ref = coverURL(r.image).map(CoverRef.init(url:))
        let (a, b, c) = SubsonicMapping.placeholder(ref?.key ?? r.rawId)
        return LibraryItem(id: MediaId(provider: SpotifyMapping.provider, rawId: r.rawId), kind: .playlist,
                           title: r.title, subtitle: r.subtitle.isEmpty ? "Spotify" : r.subtitle,
                           palette: CoverPalette(a: a, b: b, c: c, cover: ref, letterName: r.title), owner: "Spotify", ownedByMe: false)
    }

    /// App Remote's `spotify:image:<id>` or an https URL as a cover URL.
    static func coverURL(_ image: String?) -> URL? {
        guard let image, !image.isEmpty else { return nil }
        if let resolved = SpotifyAudioOutput.coverURL(imageIdentifier: image) { return resolved }
        if image.hasPrefix("https://") || image.hasPrefix("http://") { return URL(string: image) }
        return nil
    }

    /// "<Name> Radio" and its translations at the end of the title (Android RADIO_TITLE).
    static func titleSaysRadio(_ title: String) -> Bool {
        title.trimmingCharacters(in: .whitespacesAndNewlines).contains(radioTitle)
    }

    /// A section of stations, in any of the languages seen (Android STATIONS_TITLE).
    static func sectionSaysStations(_ title: String) -> Bool {
        title.contains(stationsTitle)
    }

    // Compiled once, not on every title looked at. `Regex` isn't Sendable; these are only read.
    nonisolated(unsafe) private static let radioTitle = try! Regex("(\\bradio|电台|電台|ラジオ|라디오)$").ignoresCase()
    nonisolated(unsafe) private static let stationsTitle = try! Regex("station|radio|电台|電台|ラジオ|라디오|ステーション").ignoresCase()
}

/// Made For You's radios between reads (Android MadeForYouViewModel's radio state + MadeForYouStore.loadRadios):
/// the account's own playlists and Spotify's recommended radios from the last read, the radio Spotify plays now
/// (heard from App Remote's player state, never read for it), and the radios played before, kept per account in
/// UserDefaults (latest first, at most four).
@MainActor
@Observable
final class SpotifyRadioShelf {
    static let shared = SpotifyRadioShelf()

    /// The radio Spotify plays now; nil when it plays something else.
    private(set) var playing: SpotifyRadios.Radio?
    /// The account [playing] was heard for: another account's shelf never shows it (nil: none in use).
    @ObservationIgnored private var playingFor: String?
    /// The Spotify account in use, as the app last bound it (AppModel.syncSpotifyAccount); nil: none.
    @ObservationIgnored private(set) var account: String?
    /// Bumped when the shelf's radios changed without a read (a radio started playing).
    private(set) var revision = 0

    @ObservationIgnored private var own: [LibraryItem] = []
    @ObservationIgnored private var recommended: [SpotifyRadios.Radio] = []
    @ObservationIgnored private var readFor: String?
    @ObservationIgnored let defaults: UserDefaults

    init(defaults: UserDefaults = .standard) { self.defaults = defaults }

    private static func key(_ account: String) -> String { "yoin_spotify_radios.\(account)" }

    /// The radios played in Spotify on [account], latest first.
    func remembered(_ account: String) -> [SpotifyRadios.Radio] {
        guard let data = defaults.data(forKey: Self.key(account)),
              let list = try? JSONDecoder().decode([SpotifyRadios.Radio].self, from: data) else { return [] }
        return list
    }

    private func saveRemembered(_ list: [SpotifyRadios.Radio], _ account: String) {
        defaults.set(try? JSONEncoder().encode(list), forKey: Self.key(account))
    }

    /// A read of Spotify's Home for [account]: its own playlists ([own]), the radios its sections list. Returns
    /// the shelf to show.
    func read(account: String, own: [LibraryItem], containers: [SpotifyContentContainer]) -> [LibraryItem] {
        readFor = account
        self.own = own.filter { !SpotifyRadios.isRadioId($0.id.rawId) }
        recommended = SpotifyRadios.radios(in: containers)
        return shelf(account)
    }

    /// The shelf for [account] from what is known; nil before the first read for it this session (the cached
    /// shelf stays).
    func current(account: String) -> [LibraryItem]? {
        guard readFor == account else { return nil }
        return shelf(account)
    }

    private func shelf(_ account: String) -> [LibraryItem] {
        SpotifyRadios.shelf(own: own, playing: playingFor == account ? playing : nil,
                            remembered: remembered(account), recommended: recommended)
    }

    /// App Remote's player state named its context: a radio goes first among the radios and is remembered for
    /// [account] (nil: no Spotify account in use, nothing is kept).
    func heard(contextURI: String?, title: String?, account: String?) {
        let radio = SpotifyRadios.playing(contextURI: contextURI, title: title)
        let heardFor = radio == nil ? nil : account
        guard radio?.rawId != playing?.rawId || heardFor != playingFor else { return }
        playing = radio
        playingFor = heardFor
        if let radio, let account {
            saveRemembered(SpotifyRadios.remember(remembered(account), radio), account)
        }
        revision += 1
    }

    /// Covers found for radios that had none ([covers]: raw id → App Remote image), kept for the radios played
    /// before too. The shelf, or nil before a read for [account].
    func covered(_ covers: [String: String], account: String) -> [LibraryItem]? {
        func fill(_ r: SpotifyRadios.Radio) -> SpotifyRadios.Radio {
            var r = r
            if r.image == nil { r.image = covers[r.rawId] }
            return r
        }
        recommended = recommended.map(fill)
        if let p = playing, p.image == nil, covers[p.rawId] != nil { playing = fill(p) }
        let kept = remembered(account)
        let filled = kept.map(fill)
        if filled != kept { saveRemembered(filled, account) }
        return current(account: account)
    }

    /// The Spotify account in use is now [id] (nil: signed out, or another service's account): a different one
    /// forgets the last read and the radio heard playing, so account B's shelf never carries account A's.
    func bind(account id: String?) {
        guard id != account else { return }
        account = id
        reset()
    }

    /// The account changed or signed out: forget the last read (the remembered radios stay on disk).
    func reset() {
        own = []
        recommended = []
        readFor = nil
        playing = nil
        playingFor = nil
    }
}

extension SpotifySource {
    /// A Spotify-made playlist (a Made For You mix, a radio) read from App Remote's content API, for when the Web API
    /// won't serve it to a Development Mode app (Android `spotifyMadePlaylist`): its songs (no length or album, which
    /// the content API doesn't give), named as Made For You listed it ([row]). Nil when it has no songs.
    nonisolated static func madePlaylist(_ rawId: String, items: [SpotifyContentItem], row: LibraryItem?) -> PlaylistInfo? {
        let trackPrefix = "spotify:track:"
        var seen = Set<String>()
        let entries: [PlaylistEntry] = items.compactMap { item in
            guard item.uri.hasPrefix(trackPrefix) else { return nil }
            let id = String(item.uri.dropFirst(trackPrefix.count))
            guard !id.isEmpty, seen.insert(id).inserted else { return nil }
            let artist = item.subtitle.trimmingCharacters(in: .whitespacesAndNewlines)
            let ref = SpotifyRadios.coverURL(item.imageIdentifier).map(CoverRef.init(url:))
            let (a, b, c) = SubsonicMapping.placeholder(ref?.key ?? id)
            let album = Album(id: MediaId(provider: SpotifyMapping.provider, rawId: "song:\(id)"), title: "",
                              artist: artist, year: 0, palette: CoverPalette(a: a, b: b, c: c, cover: ref), tracks: [])
            let track = Track(id: MediaId(provider: SpotifyMapping.provider, rawId: id), number: seen.count,
                              title: item.title, durationSec: 0, rating: nil, artist: artist.isEmpty ? nil : artist)
            return PlaylistEntry(album: album, track: track)
        }.prefix(madePlaylistReadMax).map { $0 }
        guard !entries.isEmpty else { return nil }
        var palette = row?.palette ?? entries[0].album.palette
        palette.letterName = row?.title ?? "Spotify"
        var info = PlaylistInfo(id: MediaId(provider: SpotifyMapping.provider, rawId: rawId),
                                title: row?.title ?? "Spotify", owner: "Spotify", isPublic: nil,
                                description: row.flatMap { $0.subtitle == "Spotify" || $0.subtitle.isEmpty ? nil : $0.subtitle },
                                palette: palette, entries: entries)
        info.ownedByMe = false
        info.songCount = entries.count
        info.canWrite = false
        return info
    }

    /// Android CONTENT_READ_MAX.
    nonisolated static let madePlaylistReadMax = 200
}
