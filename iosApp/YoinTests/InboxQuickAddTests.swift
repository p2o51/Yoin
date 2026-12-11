import XCTest
import YoinShared
@testable import Yoin

/// 加入收件箱 in the song, album and artist menus (YOI-63 part 3; Android InboxQuickAddTest / InboxViewModelOpenTest,
/// #531): the draft from what the menu holds (the account in use's own match, nothing fetched), the dedupe's "moved
/// to the top" notice and its Undo, artists with and without a public link, and the new "added" origin read by a
/// build that doesn't know it.
@MainActor
final class InboxQuickAddTests: XCTestCase {
    private var clock: Int64 = 1_000_000
    private var ids = 0
    private var notices: [String] = []
    private var undos: [PlaylistActions.ToastAction] = []

    private func makeQuickAdd(activeId: String? = "p1") -> InboxQuickAdd {
        let defaults = UserDefaults(suiteName: "inbox-quick-\(UUID().uuidString)")!
        let store = InboxStore(fileURL: nil, entitlement: InboxEntitlement(defaults: defaults, mode: .cap10))
        store.clock = { [unowned self] in clock += 1_000; return clock }
        store.newId = { [unowned self] in ids += 1; return "e\(ids)" }
        let coordinator = InboxCoordinator(store: store)
        coordinator.accounts = { [] }
        coordinator.activeId = { activeId }
        let quick = InboxQuickAdd(coordinator: coordinator)
        quick.activeId = { activeId }
        quick.appleStorefront = { "jp" }
        quick.notify = { [unowned self] text, action in
            notices.append(text)
            if let action { undos.append(action) }
        }
        return quick
    }

    /// The first mock album as an account's (a Spotify id), so its drafts carry a known match.
    private func spotifyAlbum() -> Album {
        var a = MockLibrary.allAlbums[0]
        a.id = MediaId(provider: SpotifyMapping.provider, rawId: "4aawyAB9vmqN3uQ7FjRGTy")
        a.year = 2014
        a.tracks = a.tracks.map { t in
            var t = t
            t.id = MediaId(provider: SpotifyMapping.provider, rawId: "t\(t.number)")
            return t
        }
        return a
    }

    func test_should_keepTheSongWithTheAccountsOwnMatch_when_addedFromItsSheet() throws {
        let quick = makeQuickAdd()
        let album = spotifyAlbum()
        let entry = PlaylistEntry(album: album, track: album.tracks[0])
        let result = try XCTUnwrap(quick.song(entry))
        XCTAssertTrue(result.created)
        let kept = try XCTUnwrap(quick.coordinator.store.entry(result.entryId))
        XCTAssertEqual(kept.kind, .song)
        XCTAssertEqual(kept.title, album.tracks[0].title)
        XCTAssertEqual(kept.album, album.title)
        XCTAssertEqual(kept.origin, .added)
        let match = try XCTUnwrap(quick.coordinator.store.matches(result.entryId)["p1"]?.found)
        XCTAssertEqual(match.mediaId, "t\(album.tracks[0].number)")
        XCTAssertEqual(match.detail, album.title)
        XCTAssertEqual(notices, [InboxCopy.quickAdded])
    }

    func test_should_moveItToTheTop_andSaySo_when_itIsAlreadyListed() throws {
        let quick = makeQuickAdd()
        let album = spotifyAlbum()
        let first = try XCTUnwrap(quick.song(PlaylistEntry(album: album, track: album.tracks[0])))
        quick.add(InboxDraft(kind: .song, title: "Other", artist: "Someone", origin: .searched))
        let again = try XCTUnwrap(quick.song(PlaylistEntry(album: album, track: album.tracks[0])))
        XCTAssertFalse(again.created)
        XCTAssertTrue(again.wasListed)
        XCTAssertEqual(again.entryId, first.entryId)
        XCTAssertEqual(quick.coordinator.store.items.map(\.entry.id).first, first.entryId)
        XCTAssertEqual(quick.coordinator.store.items.count, 2, "no second row")
        XCTAssertEqual(notices.last, InboxCopy.quickMoved)
    }

    func test_should_sayAdded_when_anArchivedOneComesBack() throws {
        let quick = makeQuickAdd()
        let album = spotifyAlbum()
        let first = try XCTUnwrap(quick.album(album))
        _ = quick.coordinator.archive(first.entryId)
        let again = try XCTUnwrap(quick.album(album))
        XCTAssertFalse(again.created)
        XCTAssertFalse(again.wasListed, "it wasn't in the list: it was added, not moved")
        XCTAssertEqual(notices.last, InboxCopy.quickAdded)
    }

    func test_should_takeTheAddBack_when_undoIsTapped() throws {
        let quick = makeQuickAdd()
        let album = spotifyAlbum()
        quick.add(InboxDraft(kind: .song, title: "Older", artist: "Someone", origin: .searched))
        try XCTUnwrap(quick.song(PlaylistEntry(album: album, track: album.tracks[0])))
        XCTAssertEqual(quick.coordinator.store.items.count, 2)
        XCTAssertEqual(undos.last?.label, InboxCopy.undo)
        undos.last?.run()
        XCTAssertEqual(quick.coordinator.store.items.map(\.entry.title), ["Older"])
    }

    func test_should_keepTheAlbumAsThePageHasIt() throws {
        let quick = makeQuickAdd()
        let album = spotifyAlbum()
        let result = try XCTUnwrap(quick.album(album))
        let kept = try XCTUnwrap(quick.coordinator.store.entry(result.entryId))
        XCTAssertEqual(kept.kind, .album)
        XCTAssertEqual(kept.artist, album.artist)
        XCTAssertEqual(kept.origin, .added)
        let match = try XCTUnwrap(quick.coordinator.store.matches(result.entryId)["p1"]?.found)
        XCTAssertEqual(match.mediaId, album.id.rawId)
        XCTAssertEqual(match.year, 2014)
        XCTAssertEqual(match.trackCount, album.tracks.count)
    }

    func test_should_notMatchTheDemoLibrary_orALooseSongsStandIn() {
        XCTAssertNil(InboxQuickAdd.albumDraft(MockLibrary.allAlbums[0], activeId: "p1")?.known, "mock")
        var loose = spotifyAlbum()
        loose.id = MediaId(provider: SpotifyMapping.provider, rawId: "song:abc")
        XCTAssertNil(InboxQuickAdd.albumDraft(loose, activeId: "p1")?.known)
        XCTAssertNil(InboxQuickAdd.albumDraft(spotifyAlbum(), activeId: nil)?.known, "signed out")
    }

    func test_should_addNothing_when_theMenuHoldsNoTitle() async {
        let quick = makeQuickAdd()
        var album = spotifyAlbum()
        album.title = "  "
        XCTAssertNil(quick.album(album))
        var track = spotifyAlbum().tracks[0]
        track.title = ""
        XCTAssertNil(quick.song(PlaylistEntry(album: spotifyAlbum(), track: track)))
        let artist = await quick.artist(name: " ", id: MediaId(provider: SpotifyMapping.provider, rawId: "a1"))
        XCTAssertNil(artist)
        XCTAssertNil(quick.add(nil))
        XCTAssertTrue(quick.coordinator.store.items.isEmpty)
        XCTAssertTrue(notices.isEmpty)
    }

    func test_should_keepAnArtistWithItsPublicLink_soItsRowOpensThroughOpenInYoin() async throws {
        let quick = makeQuickAdd()
        let spotifyAdd = await quick.artist(name: "Alvvays",
                                            id: MediaId(provider: SpotifyMapping.provider, rawId: "3IunaFjvNKj98JW89JYv9u"))
        let spotify = try XCTUnwrap(spotifyAdd)
        let kept = try XCTUnwrap(quick.coordinator.store.entry(spotify.entryId))
        XCTAssertEqual(kept.kind, .artist)
        XCTAssertEqual(kept.linkUrl, "https://open.spotify.com/artist/3IunaFjvNKj98JW89JYv9u")
        XCTAssertTrue(kept.opensFromLink)
        XCTAssertFalse(kept.opensArtistPage)
        let appleAdd = await quick.artist(name: "Fishmans", id: MediaId(provider: AppleMusicMapping.provider, rawId: "40139"))
        let apple = try XCTUnwrap(appleAdd)
        XCTAssertEqual(quick.coordinator.store.entry(apple.entryId)?.linkUrl, "https://music.apple.com/jp/artist/40139")
    }

    func test_should_openALinklessArtistsPage_inTheAccountItCameFrom() async throws {
        let quick = makeQuickAdd(activeId: "nav")
        let added = await quick.artist(name: "Alvvays",
                                       id: MediaId(provider: MediaRef.companion.PROVIDER_SUBSONIC, rawId: "ar-12"))
        let result = try XCTUnwrap(added)
        let kept = try XCTUnwrap(quick.coordinator.store.entry(result.entryId))
        XCTAssertNil(kept.linkUrl)
        XCTAssertTrue(kept.opensArtistPage)
        XCTAssertTrue(kept.opensInYoin)
        let matches = quick.coordinator.store.matches(result.entryId)
        XCTAssertEqual(InboxQuickAdd.artistTarget(kept, matches: matches, activeId: "nav"),
                       .page(name: "Alvvays", id: "ar-12"))
        XCTAssertEqual(InboxQuickAdd.artistTarget(kept, matches: matches, activeId: "spotify"), .otherAccount)
        XCTAssertEqual(InboxQuickAdd.artistTarget(kept, matches: [:], activeId: "nav"), .none)
        // Never offered to a library, though its account has it.
        let row = InboxRowUI(entry: kept, accounts: [InboxAccountUI(profileId: "nav", name: "Navidrome",
                                                                    provider: MediaRef.companion.PROVIDER_SUBSONIC,
                                                                    isActive: true,
                                                                    state: .found(title: "Alvvays", detail: nil, year: nil,
                                                                                  trackCount: nil, inLibrary: false))])
        XCTAssertFalse(row.canAddHere)
    }

    func test_should_readTheAddedOrigin_andAnUnknownOneAsSearched() throws {
        let entry = InboxEntry(id: "e1", kind: .song, title: "T", artist: "A", origin: .added,
                               dedupeKey: InboxDedupe.key(.song, "T", "A"), state: .inbox,
                               addedAt: 1, listedAt: 1, updatedAt: 1)
        let book = InboxBook(entries: ["e1": entry])
        let data = try JSONEncoder().encode(book)
        XCTAssertEqual(try JSONDecoder().decode(InboxBook.self, from: data).entries["e1"]?.origin, .added)
        // A later build's way in: the book still reads, the row says Searched.
        let later = try XCTUnwrap(String(data: data, encoding: .utf8)).replacingOccurrences(of: "\"added\"", with: "\"futureWay\"")
        let read = try JSONDecoder().decode(InboxBook.self, from: Data(later.utf8))
        XCTAssertEqual(read.entries["e1"]?.origin, .searched)
        XCTAssertEqual(InboxCopy.originIcon(.added), "add")
        XCTAssertFalse(InboxCopy.origin(.added, service: nil).isEmpty)
    }
}

