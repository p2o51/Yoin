import XCTest
@testable import Yoin

/// Spotify's radios on Made For You (Android #483 `SpotifyRadiosTest`; sections and ids as the Pixel Tablet listed
/// them, 2026-12-05).
@MainActor
final class SpotifyRadiosTests: XCTestCase {
    private func playlist(_ id: String, _ title: String, _ subtitle: String = "", image: String? = nil) -> SpotifyContentItem {
        SpotifyContentItem(title: title, subtitle: subtitle, uri: "spotify:playlist:\(id)", imageIdentifier: image,
                           isPlayable: true, isContainer: false)
    }

    private func section(_ id: String, _ title: String, _ items: [SpotifyContentItem]) -> SpotifyContentContainer {
        SpotifyContentContainer(title: title, subtitle: "", uri: "spotify:section:\(id)", items: items)
    }

    private func radio(_ id: String, _ title: String, _ subtitle: String = "", image: String? = nil) -> SpotifyRadios.Radio {
        SpotifyRadios.Radio(rawId: id, title: title, subtitle: subtitle, image: image)
    }

    private func daily(_ n: Int) -> JBILibraryItem {
        SpotifyRadios.item(radio("37i9dQZF1E3600000000000\(n)", "Daily Mix \(n)"))
    }

    private var home: [SpotifyContentContainer] {
        [
            section("0JQ5DAIiKWzVFULQfUm85Y", "Good afternoon", [
                SpotifyContentItem(title: "Detour", subtitle: "Kim Petras", uri: "spotify:album:5z3r0mH5guiXBrN8z3iEWh",
                                   imageIdentifier: nil, isPlayable: true, isContainer: false),
                playlist("37i9dQZF1EP6YuccBxUcC1", "daylist"),
                playlist("37i9dQZF1E8NrE3co9wTLn", "More Radio", "ILLIT, CORTIS, NewJeans, Hearts2Hearts, A2O LITE"),
            ]),
            section("0JQ5DAUnp4wcj0bCb3wh3S", "Made For You", [
                playlist("37i9dQZF1E36GY2ncdnlLE", "Daily Mix 1", "DJ_Dave, Rebecca Black, 2hollis and more"),
            ]),
            section("0JQ5DAnM3wGh0gz1MXnu3R", "Recommended Stations", [
                playlist("37i9dQZF1E8LLxDWxGgfkT", "5:20AM Radio", "董唧唧, Winnie Jiang", image: "spotify:image:ab520"),
                playlist("37i9dQZF1E4nqqvBGCBXrj", "Caroline Polachek Radio", "Charli xcx, Hayley Williams"),
                playlist("37i9dQZF1E4AmdoYf3abXY", "Kim Petras Radio", "The Chainsmokers, Troye Sivan"),
            ]),
            section("0JQ5DAnM3wGh0gz1MXnu4S", "More like Kim Petras", [
                playlist("37i9dQZF1E4AmdoYf3abXY", "Kim Petras Radio", "The Chainsmokers, Troye Sivan"),
                playlist("37i9dQZF1DWXfwy0qpZrKJ", "Gay Music Video Night", "Lady Gaga, Britney Spears"),
            ]),
        ]
    }

    func test_should_tell_radios_by_id_prefix() {
        XCTAssertTrue(SpotifyRadios.isRadioId("37i9dQZF1E4nqqvBGCBXrj"))
        XCTAssertTrue(SpotifyRadios.isRadioId("37i9dQZF1E8NrE3co9wTLn"))
        XCTAssertFalse(SpotifyRadios.isRadioId("37i9dQZF1E36GY2ncdnlLE"), "Daily Mix")
        XCTAssertFalse(SpotifyRadios.isRadioId("4uLU6hMCjMI75M1A2tKUQC"))
    }

    func test_should_collect_radios_from_every_section_in_spotifys_order_once_each() {
        let radios = SpotifyRadios.radios(in: home)
        XCTAssertEqual(radios.map(\.title), ["More Radio", "5:20AM Radio", "Caroline Polachek Radio", "Kim Petras Radio"])
        XCTAssertEqual(radios.first?.subtitle, "ILLIT, CORTIS, NewJeans, Hearts2Hearts, A2O LITE")
        XCTAssertEqual(radios[1].image, "spotify:image:ab520")
        XCTAssertEqual(SpotifyRadios.radios(in: home, max: 2).map(\.title), ["More Radio", "5:20AM Radio"])
        XCTAssertEqual(SpotifyRadios.radios(in: []), [])
    }

    func test_should_accept_localized_radios_and_every_personal_playlist_in_a_stations_section() {
        let containers = [
            section("other", "下午好", [
                playlist("37i9dQZF1EZzzzzzzzzzzzzz", "周杰伦 电台"),
                playlist("37i9dQZF1EYyyyyyyyyyyyyy", "ヨルシカ ラジオ"),
                playlist("37i9dQZF1EXxxxxxxxxxxxxx", "아이유 라디오"),
                // daylist's title may end in "radio": its id says daylist.
                playlist("37i9dQZF1EP6YuccBxUcC1", "talk radio"),
                // An editorial playlist titled like a radio isn't the account's.
                playlist("37i9dQZF1DX0000000000000", "Pop Radio"),
            ]),
            section("zh", "推荐电台", [playlist("37i9dQZF1EWwwwwwwwwwwwww", "陶喆")]),
        ]
        XCTAssertEqual(SpotifyRadios.radios(in: containers).map(\.title), ["周杰伦 电台", "ヨルシカ ラジオ", "아이유 라디오", "陶喆"])
    }

    func test_should_tell_the_playing_radio_from_spotifys_player_context() {
        let more = SpotifyRadios.playing(contextURI: "spotify:playlist:37i9dQZF1E8NrE3co9wTLn", title: "More Radio")
        XCTAssertEqual(more?.rawId, "37i9dQZF1E8NrE3co9wTLn")
        XCTAssertEqual(more?.title, "More Radio")
        XCTAssertNil(SpotifyRadios.playing(contextURI: "spotify:playlist:37i9dQZF1E36GY2ncdnlLE", title: "Daily Mix 1"))
        XCTAssertNil(SpotifyRadios.playing(contextURI: "spotify:album:5z3r0mH5guiXBrN8z3iEWh", title: "Detour Radio"))
        XCTAssertNil(SpotifyRadios.playing(contextURI: "spotify:playlist:4uLU6hMCjMI75M1A2tKUQC", title: "My Radio"))
        XCTAssertNil(SpotifyRadios.playing(contextURI: nil, title: nil))
    }

    func test_should_remember_played_radios_latest_first_keeping_what_was_known() {
        let kim = radio("37i9dQZF1E4AmdoYf3abXY", "Kim Petras Radio", "The Chainsmokers", image: "https://i.scdn.co/kim")
        let yves = radio("37i9dQZF1E4ve3cX73IjxB", "Yves Radio")
        let more = radio("37i9dQZF1E8NrE3co9wTLn", "More Radio")
        var remembered = SpotifyRadios.remember([], kim)
        remembered = SpotifyRadios.remember(remembered, yves)
        remembered = SpotifyRadios.remember(remembered, more)
        // Kim Petras Radio plays again, as its player context gives it: no subtitle, no cover.
        remembered = SpotifyRadios.remember(remembered, radio(kim.rawId, kim.title), max: 3)
        XCTAssertEqual(remembered.map(\.rawId), [kim.rawId, more.rawId, yves.rawId])
        XCTAssertEqual(remembered.first?.image, "https://i.scdn.co/kim")
        XCTAssertEqual(remembered.first?.subtitle, "The Chainsmokers")

        let capped = (1...6).reduce([SpotifyRadios.Radio]()) { list, n in
            SpotifyRadios.remember(list, radio("37i9dQZF1E8000000000000\(n)", "Song \(n) Radio"))
        }
        XCTAssertEqual(capped.count, SpotifyRadios.rememberedMax)
        XCTAssertEqual(capped.first?.title, "Song 6 Radio")
    }

    func test_should_order_the_shelf_own_first_then_playing_played_recommended_once_each_capped() {
        let own = [daily(1), daily(2)]
        let playing = radio("37i9dQZF1E8NrE3co9wTLn", "More Radio")
        let played = [radio("37i9dQZF1E4ve3cX73IjxB", "Yves Radio"), playing]
        let recommended = [
            radio("37i9dQZF1E8LLxDWxGgfkT", "5:20AM Radio"),
            radio("37i9dQZF1E8NrE3co9wTLn", "More Radio", "ILLIT, CORTIS", image: "https://i.scdn.co/more"),
            radio("37i9dQZF1E4ve3cX73IjxB", "Yves Radio"),
            radio("37i9dQZF1E4AmdoYf3abXY", "Kim Petras Radio"),
        ]
        let shelf = SpotifyRadios.shelf(own: own, playing: playing, remembered: played, recommended: recommended)
        XCTAssertEqual(shelf.map(\.title), ["Daily Mix 1", "Daily Mix 2", "More Radio", "Yves Radio", "5:20AM Radio", "Kim Petras Radio"])
        // The playing radio carries what Recommended Stations knew of it.
        XCTAssertEqual(shelf[2].palette.cover?.url.absoluteString, "https://i.scdn.co/more")
        XCTAssertEqual(shelf[2].subtitle, "ILLIT, CORTIS")
        // One Spotify plays gives no subtitle: "Spotify" (Android cardSubtitle).
        XCTAssertEqual(shelf[3].subtitle, "Spotify")
        XCTAssertTrue(shelf.allSatisfy { $0.kind == .playlist && $0.id.provider == SpotifyMapping.provider })

        XCTAssertEqual(SpotifyRadios.shelf(own: own, playing: playing, remembered: played, recommended: recommended, max: 2).map(\.title),
                       ["Daily Mix 1", "Daily Mix 2", "More Radio", "Yves Radio"])
        XCTAssertEqual(SpotifyRadios.shelf(own: own, playing: nil, remembered: [], recommended: recommended).map(\.title),
                       ["Daily Mix 1", "Daily Mix 2", "5:20AM Radio", "More Radio", "Yves Radio", "Kim Petras Radio"])
        let many = (1...20).map { radio("37i9dQZF1E8000000000\(String(format: "%03d", $0))", "Song \($0) Radio") }
        XCTAssertEqual(SpotifyRadios.shelf(own: own, playing: nil, remembered: [], recommended: many).count,
                       own.count + SpotifyRadios.homeMax)
        // A radio that is already one of the account's own isn't listed twice.
        let ownRadio = SpotifyRadios.item(radio("37i9dQZF1E8LLxDWxGgfkT", "5:20AM Radio"))
        XCTAssertEqual(SpotifyRadios.shelf(own: [ownRadio], playing: nil, remembered: [], recommended: recommended).map(\.title),
                       ["5:20AM Radio", "More Radio", "Yves Radio", "Kim Petras Radio"])
    }

    func test_should_keep_radios_off_the_accounts_own_playlists_when_made_for_you_maps_them() {
        // Made For You's own mapping never takes a radio in, the shelf adds them after.
        let own = SpotifySource.madeForYouItems(from: home)
        XCTAssertFalse(own.contains { SpotifyRadios.isRadioId($0.id.rawId) })
        let shelf = SpotifyRadioShelf(defaults: UserDefaults(suiteName: "radios-\(UUID())")!)
            .read(account: "sp1", own: own, containers: home)
        XCTAssertEqual(shelf.suffix(4).map(\.title), ["More Radio", "5:20AM Radio", "Caroline Polachek Radio", "Kim Petras Radio"])
    }

    func test_should_put_the_radio_spotify_plays_first_and_remember_it_per_account() {
        let defaults = UserDefaults(suiteName: "radios-\(UUID())")!
        let shelf = SpotifyRadioShelf(defaults: defaults)
        XCTAssertNil(shelf.current(account: "sp1"), "no read yet: the cached shelf stays")
        _ = shelf.read(account: "sp1", own: [daily(1)], containers: home)

        let before = shelf.revision
        shelf.heard(contextURI: "spotify:playlist:37i9dQZF1E4ve3cX73IjxB", title: "Yves Radio", account: "sp1")
        XCTAssertEqual(shelf.revision, before + 1)
        XCTAssertEqual(shelf.current(account: "sp1")?.map(\.title).prefix(3), ["Daily Mix 1", "Yves Radio", "More Radio"])
        XCTAssertEqual(shelf.remembered("sp1").map(\.title), ["Yves Radio"])
        XCTAssertEqual(shelf.remembered("sp2"), [])

        // The same context again changes nothing; an album clears the playing radio, the remembered one stays.
        shelf.heard(contextURI: "spotify:playlist:37i9dQZF1E4ve3cX73IjxB", title: "Yves Radio", account: "sp1")
        XCTAssertEqual(shelf.revision, before + 1)
        shelf.heard(contextURI: "spotify:album:5z3r0mH5guiXBrN8z3iEWh", title: "Detour", account: "sp1")
        XCTAssertNil(shelf.playing)
        XCTAssertEqual(shelf.current(account: "sp1")?[1].title, "Yves Radio")

        // A cover found later (its first song's) is kept.
        let covered = shelf.covered(["37i9dQZF1E4ve3cX73IjxB": "spotify:image:yves"], account: "sp1")
        XCTAssertEqual(covered?[1].palette.cover?.url.absoluteString, "https://i.scdn.co/image/yves")
        XCTAssertEqual(shelf.remembered("sp1").first?.image, "spotify:image:yves")

        // Another account reads nothing of this one.
        XCTAssertNil(shelf.current(account: "sp2"))
        shelf.reset()
        XCTAssertNil(shelf.current(account: "sp1"))
    }

    func test_should_read_a_spotify_made_playlists_songs_from_app_remote_when_the_web_api_wont() {
        let items = [
            SpotifyContentItem(title: "More", subtitle: "ILLIT", uri: "spotify:track:43qlhwe1QGcr1T7eeXcRqn",
                               imageIdentifier: "spotify:image:more", isPlayable: true, isContainer: false),
            SpotifyContentItem(title: "Magnetic", subtitle: "ILLIT", uri: "spotify:track:1L3YAhsEMrGVvCgDXj2TYn",
                               imageIdentifier: nil, isPlayable: true, isContainer: false),
            // Not a song, and a repeat: left out.
            SpotifyContentItem(title: "Episode", subtitle: "", uri: "spotify:episode:abc", imageIdentifier: nil,
                               isPlayable: true, isContainer: false),
            SpotifyContentItem(title: "More", subtitle: "ILLIT", uri: "spotify:track:43qlhwe1QGcr1T7eeXcRqn",
                               imageIdentifier: nil, isPlayable: true, isContainer: false),
        ]
        let row = SpotifyRadios.item(radio("37i9dQZF1E8NrE3co9wTLn", "More Radio", "ILLIT, CORTIS"))
        let info = SpotifySource.madePlaylist("37i9dQZF1E8NrE3co9wTLn", items: items, row: row)
        XCTAssertEqual(info?.title, "More Radio")
        XCTAssertEqual(info?.description, "ILLIT, CORTIS")
        XCTAssertEqual(info?.owner, "Spotify")
        XCTAssertEqual(info?.ownedByMe, false)
        XCTAssertEqual(info?.tracksUnavailable, false)
        XCTAssertEqual(info?.entries.map(\.track.title), ["More", "Magnetic"])
        XCTAssertEqual(info?.entries.map(\.track.number), [1, 2])
        XCTAssertEqual(info?.entries.first?.track.artist, "ILLIT")
        XCTAssertEqual(info?.entries.first?.album.palette.cover?.url.absoluteString, "https://i.scdn.co/image/more")
        XCTAssertTrue(info?.entries.first?.album.id.rawId.hasPrefix("song:") == true, "no album page to open")
        XCTAssertNil(SpotifySource.madePlaylist("37i9dQZF1E8NrE3co9wTLn", items: [], row: row))
        XCTAssertEqual(SpotifySource.madePlaylist("x", items: items, row: nil)?.title, "Spotify")
    }
}
