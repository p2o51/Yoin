#if DEBUG
import Foundation

/// `-madeForYouDemo radios` (DEBUG, with `-screen home`, signed out): Home's Made For You as a Spotify account
/// sees it (Android #483's tablet shot): its own mixes, then its radios — the one "playing", then Recommended
/// Stations — built from a made-up App Remote Home through the real rules, on the mock covers.
enum SpotifyRadiosDemo {
    static var isOn: Bool { UserDefaults.standard.string(forKey: "madeForYouDemo") == "radios" }

    static func containers() -> [SpotifyContentContainer] {
        func pl(_ id: String, _ title: String, _ sub: String = "") -> SpotifyContentItem {
            SpotifyContentItem(title: title, subtitle: sub, uri: "spotify:playlist:\(id)", imageIdentifier: nil,
                               isPlayable: true, isContainer: false)
        }
        return [
            SpotifyContentContainer(title: "Made For You", subtitle: "", uri: "spotify:section:0JQ5DAt0tbjZptfcdMSKl3", items: [
                pl("37i9dQZF1EP6YuccBxUcC1", "daylist"),
                pl("37i9dQZEVXcJZyENOWUFo7", "Discover Weekly"),
                pl("37i9dQZF1E36GY2ncdnlLE", "Daily Mix 1", "Mina Asahi, Kaito Mori and more"),
            ]),
            SpotifyContentContainer(title: "Recommended Stations", subtitle: "", uri: "spotify:section:stations", items: [
                pl("37i9dQZF1E8LLxDWxGgfkT", "Midnight Radio", "Sora Hayama, Kiri Ono, The Meridians"),
                pl("37i9dQZF1E4nqqvBGCBXrj", "Mina Asahi Radio", "Kaito Mori, Kiri Ono, Sora Hayama"),
                pl("37i9dQZF1E4AmdoYf3abXY", "Kiri Ono Radio", "The Meridians, Mina Asahi"),
            ]),
        ]
    }

    /// The shelf, with "Neon Saints Radio" playing in Spotify (no subtitle: a player context gives none).
    static func shelf() -> [LibraryItem] {
        let c = containers()
        let playing = SpotifyRadios.playing(contextURI: "spotify:playlist:37i9dQZF1E8NrE3co9wTLn", title: "Neon Saints Radio")
        let items = SpotifyRadios.shelf(own: SpotifySource.madeForYouItems(from: c), playing: playing, remembered: [],
                                        recommended: SpotifyRadios.radios(in: c))
        let covers = MockLibrary.allAlbums.map(\.palette)
        return items.enumerated().map { i, item in
            var item = item
            item.palette = covers[(i + 2) % covers.count]
            return item
        }
    }
}
#endif
