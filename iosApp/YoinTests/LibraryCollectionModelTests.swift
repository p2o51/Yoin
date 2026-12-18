import XCTest
@testable import Yoin

/// Library's collection (Android LibraryCollectionModelTest, LibraryMorphTextTest): each chip a filter over one
/// set of cells, keyed alike across views; the grid ↔ list morph's labels never crossing; the layout kept.
@MainActor
final class LibraryCollectionModelTests: XCTestCase {
    private let palette = CoverPalette(a: .red, b: .green, c: .blue)
    private lazy var artist = LibraryItemFactory.artist("a", palette)
    private lazy var album = LibraryItemFactory.album("b", .album, palette)
    private lazy var single = LibraryItemFactory.album("c", .single, palette)
    private lazy var mine = LibraryItemFactory.playlist("p1", ownedByMe: true, palette)
    private lazy var theirs = LibraryItemFactory.playlist("p2", ownedByMe: false, palette)
    private lazy var song = PlaylistEntry(
        album: album.album!,
        track: Track(id: MediaId(provider: "spotify", rawId: "s"), number: 1, title: "Song", durationSec: 200,
                     artist: "Artist"))

    private func state(_ tab: LibraryMemory.Tab, songsMore: LibraryStore.SongsMore = .none) -> LibraryCollectionState {
        LibraryCollectionState(
            tab: tab,
            allItems: [artist, album, mine],
            playlists: [mine, theirs],
            playlistsByYou: true,
            artists: [artist],
            albums: [album, single],
            songs: [song],
            favorites: LibraryFavorites(artists: [artist], albums: [], songs: [song]),
            songsMore: songsMore,
            scrollSections: [.albums: [LibraryFastScroller.Section(label: "A", start: 0)]]
        )
    }

    private func filters(_ s: LibraryCollectionState) -> [ReleaseMarks.Filter] {
        ReleaseMarks.offeredFilters((s.albums ?? []).map { $0.album?.releaseType })
    }

    private func keys(_ tab: LibraryMemory.Tab, kind: ReleaseMarks.Filter = .all) -> [String] {
        let s = state(tab)
        return LibraryCollection.model(s, kindFilters: filters(s), kindFilter: kind).cells.map(\.key)
    }

    private static let tabs: [LibraryMemory.Tab] = [.all, .playlists, .artists, .albums, .songs, .favorites]

    func test_should_key_each_thing_alike_when_it_shows_in_two_views() {
        let all = keys(.all)
        let artistKey = "artist:spotify:a", albumKey = "album:spotify:b", playlistKey = "playlist:spotify:p1"
        XCTAssertTrue(all.contains(artistKey) && keys(.artists).contains(artistKey))
        XCTAssertTrue(all.contains(albumKey) && keys(.albums).contains(albumKey))
        XCTAssertTrue(all.contains(playlistKey) && keys(.playlists).contains(playlistKey))
        XCTAssertTrue(keys(.songs).contains("song:spotify:s") && keys(.favorites).contains("song:spotify:s"))
    }

    func test_should_open_every_view_with_the_same_head_when_switching() {
        for tab in Self.tabs { XCTAssertEqual(keys(tab).first, LibraryCell.head.key, "\(tab)") }
    }

    func test_should_list_only_their_own_when_playlists_are_narrowed_to_by_you() {
        XCTAssertEqual(keys(.playlists), [LibraryCell.head.key, "playlist:spotify:p1"])
    }

    func test_should_narrow_to_the_kind_picked_when_albums_mix_kinds() {
        let s = state(.albums)
        let offered = filters(s)
        let whole = LibraryCollection.model(s, kindFilters: offered, kindFilter: .all)
        // The kinds are the chip row's split pill (YOI-92): the grid opens on its head alone.
        XCTAssertEqual(whole.cells.first, .head)
        XCTAssertEqual(whole.leadingItems, 1)
        XCTAssertEqual(whole.sections.count, 1)

        let singles = offered.first { $0 != .all && $0.accepts(.single) }!
        let narrowed = LibraryCollection.model(s, kindFilters: offered, kindFilter: singles)
        XCTAssertEqual(narrowed.cells.dropFirst(1).map(\.key), ["album:spotify:c"])
        // A narrowed shelf has no letter sections of its own.
        XCTAssertTrue(narrowed.sections.isEmpty)
        // A kind the shelf no longer offers reads as All.
        XCTAssertEqual(LibraryCollection.model(s, kindFilters: offered, kindFilter: .compilations).itemCount, 2)
    }

    func test_should_offer_the_groups_and_kinds_held_when_two_or_more() {
        XCTAssertEqual(LibraryCollection.favoritesSectionsOffered(nil), [])
        XCTAssertEqual(LibraryCollection.inboxKindsOffered([.playlist, .song, .song]), [.song, .playlist])
        XCTAssertEqual(LibraryCollection.inboxKindsOffered([.album]), [])
    }

    func test_should_show_loading_then_empty_when_the_views_list_is_missing_or_empty() {
        var s = state(.artists)
        s.artists = nil
        XCTAssertEqual(LibraryCollection.model(s, kindFilters: [], kindFilter: .all).cells.last, .status(loading: true))
        s.artists = []
        XCTAssertEqual(LibraryCollection.model(s, kindFilters: [], kindFilter: .all).cells.last, .status(loading: false))
        // One key for every view's: a switch cross-fades the message in place.
        XCTAssertEqual(LibraryCell.status(loading: false).key, "library-status-empty")
    }

    func test_should_group_favorites_under_titles_when_favorites_is_on() {
        let cells = LibraryCollection.model(state(.favorites), kindFilters: [], kindFilter: .all).cells
        XCTAssertEqual(cells, [.head, .section(.artists), .artist(artist), .section(.songs),
                               .song(song, index: 0, favorite: true)])
    }

    func test_should_end_songs_with_its_foot_when_more_pages_follow() {
        let cells = LibraryCollection.model(state(.songs, songsMore: .available), kindFilters: [], kindFilter: .all).cells
        XCTAssertEqual(cells.last, .foot(.available))
    }

    func test_should_keep_random_mix_on_the_head_line_when_songs_are_a_sample() {
        var s = state(.songs)
        s.canReshuffleSongs = true
        let model = LibraryCollection.model(s, kindFilters: [], kindFilter: .all)
        // Random mix is the head line's order now (YOI-92): no line of its own.
        XCTAssertEqual(model.cells.first, .head)
        XCTAssertEqual(model.leadingItems, 1)
    }

    func test_should_list_only_the_group_picked_when_favorites_is_narrowed() {
        let s = state(.favorites)
        XCTAssertEqual(LibraryCollection.favoritesSectionsOffered(s.favorites), [.artists, .songs])
        let cells = LibraryCollection.model(s, kindFilters: [], kindFilter: .all, favoritesSection: .songs).cells
        XCTAssertEqual(cells, [.head, .song(song, index: 0, favorite: true)])
        // A group the favorites don't hold reads as all of them.
        XCTAssertEqual(LibraryCollection.model(s, kindFilters: [], kindFilter: .all, favoritesSection: .albums).cells,
                       LibraryCollection.model(s, kindFilters: [], kindFilter: .all).cells)
    }

    func test_should_key_a_song_listed_twice_as_two_cells() {
        var s = state(.songs)
        s.songs = [song, song]
        let cells = LibraryCollection.model(s, kindFilters: [], kindFilter: .all).cells
        XCTAssertEqual(cells.dropFirst().map(\.key), ["song:spotify:s", "song:spotify:s#2"])
    }

    func test_should_lay_out_head_items_and_status_in_their_places() {
        let favorites = LibraryCollection.groups(
            LibraryCollection.model(state(.favorites), kindFilters: [], kindFilter: .all).cells)
        XCTAssertEqual(favorites.leading, [.head])
        XCTAssertEqual(favorites.groups.map(\.title), [.artists, .songs])
        // Every other view is one group, so its cells keep one identity across a switch.
        let all = LibraryCollection.groups(LibraryCollection.model(state(.all), kindFilters: [], kindFilter: .all).cells)
        XCTAssertEqual(all.groups.map(\.id), ["library-items"])
        var empty = state(.artists)
        empty.artists = []
        XCTAssertEqual(LibraryCollection.groups(LibraryCollection.model(empty, kindFilters: [], kindFilter: .all).cells)
            .trailing, [.status(loading: false)])
    }

    // MARK: Morph labels (Android LibraryMorphTextTest)

    private let steps = (0...100).map { CGFloat($0) / 100 }

    func test_should_show_each_layouts_labels_whole_when_at_rest() {
        XCTAssertEqual(LibraryMorph.titleAlpha(0), 1)
        XCTAssertEqual(LibraryMorph.titleAlpha(1), 1)
        XCTAssertEqual(LibraryMorph.gridOnlyAlpha(0), 1)
        XCTAssertEqual(LibraryMorph.listOnlyAlpha(0), 0)
        XCTAssertEqual(LibraryMorph.gridOnlyAlpha(1), 0)
        XCTAssertEqual(LibraryMorph.listOnlyAlpha(1), 1)
    }

    func test_should_hide_every_label_when_the_cells_are_mid_way() {
        for p in steps where p >= 0.3 && p <= 0.7 {
            XCTAssertEqual(LibraryMorph.titleAlpha(p), 0, accuracy: 1e-6, "title at \(p)")
            XCTAssertEqual(LibraryMorph.gridOnlyAlpha(p), 0, "grid subtitle at \(p)")
            XCTAssertEqual(LibraryMorph.listOnlyAlpha(p), 0, "list subtitle at \(p)")
        }
    }

    func test_should_never_show_both_subtitles_when_morphing_either_way() {
        for p in steps + [-0.1, 1.1] {
            XCTAssertTrue(LibraryMorph.gridOnlyAlpha(p) == 0 || LibraryMorph.listOnlyAlpha(p) == 0, "both at \(p)")
        }
    }

    // MARK: Layout store (Android LibraryLayoutStore)

    func test_should_open_on_the_grid_and_keep_the_layout_picked() {
        let defaults = UserDefaults(suiteName: "LibraryCollectionModelTests")!
        defaults.removePersistentDomain(forName: "LibraryCollectionModelTests")
        XCTAssertEqual(LibraryLayoutStore.layout(defaults: defaults), .grid)
        LibraryLayoutStore.setLayout(.list, defaults: defaults)
        XCTAssertEqual(LibraryLayoutStore.layout(defaults: defaults), .list)
        // A value a later build dropped reads as the default.
        defaults.set("carousel", forKey: LibraryLayoutStore.key)
        XCTAssertEqual(LibraryLayoutStore.layout(defaults: defaults), .grid)
    }

    func test_should_lay_list_rows_side_by_side_only_past_a_phone() {
        XCTAssertEqual(LibraryCollection.listColumns(width: 402, compact: true), 1)
        XCTAssertEqual(LibraryCollection.listColumns(width: 834, compact: false), 2)
        XCTAssertEqual(LibraryCollection.listColumns(width: 1194, compact: false), 3)
        XCTAssertEqual(LibraryCollection.listColumns(width: 300, compact: false), 1)
    }

    func test_should_computeStableGroupSignature_thatChangesOnReorder() {
        let p = CoverPalette.placeholder("s")
        let a = LibraryCell.album(LibraryItemFactory.album("a", .album, p))
        let b = LibraryCell.album(LibraryItemFactory.album("b", .album, p))
        let g1 = LibraryCollection.groups([.head, a, b])
        let g2 = LibraryCollection.groups([.head, a, b])
        let g3 = LibraryCollection.groups([.head, b, a])
        XCTAssertEqual(g1.signature, g2.signature)
        XCTAssertNotEqual(g1.signature, g3.signature)
    }
}

/// `LibraryItem` is ambiguous with YoinShared's as a type name in tests: built by inference.
enum LibraryItemFactory {
    static func artist(_ id: String, _ palette: CoverPalette) -> LibraryCollectionState.Item {
        .init(id: MediaId(provider: "spotify", rawId: id), kind: .artist, title: "Artist", subtitle: "", palette: palette,
              count: 2)
    }

    static func album(_ id: String, _ kind: ReleaseKind, _ palette: CoverPalette) -> LibraryCollectionState.Item {
        var album = Album(id: MediaId(provider: "spotify", rawId: id), title: "Album \(id)", artist: "Artist", year: 2020,
                          palette: palette, tracks: [])
        album.kind = kind
        return .init(id: album.id, kind: .album, title: album.title, subtitle: album.artist, palette: palette,
                     album: album)
    }

    static func playlist(_ id: String, ownedByMe: Bool, _ palette: CoverPalette) -> LibraryCollectionState.Item {
        .init(id: MediaId(provider: "spotify", rawId: id), kind: .playlist, title: id, subtitle: "", palette: palette,
              owner: ownedByMe ? "me" : "them", ownedByMe: ownedByMe)
    }
}
