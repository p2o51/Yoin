import Observation
import SwiftUI
import XCTest
@testable import Yoin

/// The shared state that changes along with an animation tells its readers once the change is stored (StoreFirst).
/// SwiftUI draws right inside the notice while another change waits: told beforehand, a view drew the old value, and
/// where the change that waited was an animated `@State`, it never heard again (iOS 27.2; YOI-224, YOI-229).
@MainActor
final class StoreFirstTests: XCTestCase {
    /// One shared value: how it reads, and something that changes it as the app does.
    private struct Case {
        var name: String
        var read: @MainActor () -> String
        var change: @MainActor () -> Void

        init(_ name: String, _ read: @escaping @MainActor () -> Any?, _ change: @escaping @MainActor () -> Void) {
            self.name = name
            self.read = { String(describing: read()) }
            self.change = change
        }
    }

    private func appCases() -> [Case] {
        func model() -> AppModel {
            let m = AppModel()
            m.isPad = false
            m.path = []
            return m
        }
        let m = model(), np = NowPlayingPresentation(), memories = MemoriesPresentation()
        let peeks = MentionPeekModel(), openIn = OpenInCoordinator(), about = SongAboutLoader(), toasts = PlaylistActions.shared
        let memory = LibraryMemory(), hearts = FavoritesStore()
        memory.defaults = UserDefaults(suiteName: "StoreFirstTests")!
        let album = MockLibrary.allAlbums[0]
        return [
            Case("path", { m.path }) { m.path = [.album(album)] },
            Case("section", { m.section }) { m.section = .library },
            Case("npExpanded", { m.npExpanded }) { m.setNowPlaying(expanded: true) },
            Case("npPanel", { m.npPanel }) { m.npPanel = true },
            Case("searchActive", { m.searchActive }) { m.openSearch(from: .bar) },
            Case("searchActive, plainly", { m.searchActive }) { m.searchActive = false },
            Case("padSelection", { m.padSelection?.id }) { m.padSelection = album },
            Case("landing", { m.landing?.id }) { m.landing = LandingSession(mode: .firstRun, persists: false, fadesIn: true) },
            Case("friendsPrompt", { m.friendsPrompt?.id }) { m.friendsPrompt = FriendsPromptSession(persists: false) },
            Case("peek", { peeks.peek }) {
                withAnimation(Yoin.spatialFast) {
                    peeks.peek = .init(title: "Paper", artist: nil, album: nil, kind: .track, cover: nil, anchor: .zero)
                }
            },
            Case("MemoriesPresentation.mounted", { memories.mounted }) { memories.prewarm() },
            Case("NowPlayingPresentation.mounted", { np.mounted }) { np.prewarm() },
            Case("toast", { toasts.toast?.text }) { toasts.show("StoreFirstTests \(UUID())") },
            Case("Open in's card", { openIn.prompt?.serial }) { openIn.offerPaste() },
            Case("the Ask bar", { about.askState }) { about.askFocused() },
            Case("Library's order", { memory.sorts }) { withAnimation(Yoin.spatial) { memory.sorts[.all] = .alphabetical } },
            Case("a heart", { hearts.isFavorite(provider: "p", songId: "s") }) {
                hearts.write(provider: "p", songId: "s", target: true, was: false, send: nil)
            },
        ]
    }

    // MARK: Inside the notice

    /// Reads as a view does, and again inside each notice, as SwiftUI does when it draws there.
    @MainActor private final class Reader {
        private let read: @MainActor () -> String
        private(set) var shown = ""
        private(set) var draws = 0

        init(_ read: @escaping @MainActor () -> String) {
            self.read = read
            draw()
        }

        private func draw() {
            draws += 1
            shown = withObservationTracking { read() } onChange: { [weak self] in
                MainActor.assumeIsolated { self?.draw() }
            }
        }
    }

    func test_should_readTheNewValue_when_aViewDrawsInsideTheNotice() {
        for c in appCases() {
            let reader = Reader(c.read), before = reader.shown
            c.change()
            XCTAssertNotEqual(c.read(), before, "\(c.name) did not change")
            XCTAssertEqual(reader.shown, c.read(), c.name)
        }
    }

    // MARK: On screen

    /// A few of the page's views read the value: which of them SwiftUI draws too soon changes from run to run.
    private static let readers = 6

    private struct Shown: View {
        let read: @MainActor () -> String
        let seen: @MainActor (String) -> Void
        var body: some View {
            let now = read()
            let _ = seen(now)
            Text(now).lineLimit(1)
        }
    }

    @MainActor @Observable final class Start { var go = false }

    /// A page with something of its own that moves first, then what the tap changes in the app.
    private struct Page: View {
        let start: Start
        let read: @MainActor () -> String
        let change: @MainActor () -> Void
        let seen: @MainActor (Int, String) -> Void
        let first: String
        @State private var moved = false

        var body: some View {
            NavigationStack {
                VStack {
                    ForEach(0..<StoreFirstTests.readers, id: \.self) { i in Shown(read: read) { seen(i, $0) } }
                    Text(moved ? "moved" : "still")
                    // As the shell does with most of these: something is there or not by it.
                    if read() != first { Color.gray.frame(width: 40, height: 40).transition(.opacity) }
                }
            }
            .onChange(of: start.go) { _, _ in
                withAnimation(.spring) { moved.toggle() }
                change()
            }
        }
    }

    /// Whether every view of the page ends up showing what [c] made of its value.
    private func shows(_ c: Case) async throws -> Bool {
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        var last = [String](repeating: "", count: Self.readers)
        let start = Start()
        window.windowLevel = .alert + 1
        window.rootViewController = UIHostingController(rootView: Page(start: start, read: c.read, change: c.change,
                                                                    seen: { last[$0] = $1 }, first: c.read()))
        window.isHidden = false
        defer { window.isHidden = true }
        try await Task.sleep(for: .milliseconds(150))
        start.go = true
        try await Task.sleep(for: .milliseconds(350))
        return last.allSatisfy { $0 == c.read() }
    }

    func test_should_showTheChange_when_somethingOnThePageMovesFirst() async throws {
        var missed: [String] = []
        for c in appCases() where try await !shows(c) { missed.append(c.name) }
        // Without any motion of its own, as a page opened by a link or a key is.
        for c in appCases() {
            let still = Case(c.name, c.read) {
                var t = Transaction()
                t.disablesAnimations = true
                withTransaction(t) { c.change() }
            }
            if try await !shows(still) { missed.append("\(c.name), without motion") }
        }
        XCTAssertEqual(missed, [], "drawn with the old value and never told again")
    }

    // MARK: Library

    /// A Spotify library with one liked song, answered here.
    private func library() async throws -> LibraryStore {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("store-first-\(UUID().uuidString)")
        addTeardownBlock {
            try? FileManager.default.removeItem(at: dir)
            await MainActor.run { FavoritesStore.shared.reset() }
        }
        FavoritesStore.shared.reset()
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [LikedSongAnswers.self]
        let api = SpotifyWebAPI(token: { "tok" }, session: URLSession(configuration: config), maxRetries: 0, sleep: { _ in })
        let sources = SourceSelection(subsonicSignedIn: false, defaults: UserDefaults(suiteName: "StoreFirstTests")!)
        sources.use(.spotify)
        let store = LibraryStore(session: ServerSession(), sources: sources, appleMusic: AppleMusicSource(storefront: "us") { _, _ in [:] },
                                 history: HistoryStore(fileURL: nil), notes: NotesStore(fileURL: dir.appendingPathComponent("n.json")),
                                 ratings: LocalRatings(fileURL: dir.appendingPathComponent("r.json")),
                                 disk: DetailDiskCache(directory: dir), spotifyAccount: (SpotifySource(api: api), "sp-test"))
        await store.loadAlbums()
        await store.loadSongs()
        await store.loadFavorites()
        await store.loadArtists()
        XCTAssertEqual(store.songs.map(\.track.id.rawId), ["t1"])
        XCTAssertEqual(store.favorites.map(\.track.id.rawId), ["t1"])
        return store
    }

    func test_should_showLibrarysListsAsEdited() async throws {
        let store = try await library()
        var saved = MockLibrary.allAlbums[0]
        saved.id = MediaId(provider: SpotifyMapping.provider, rawId: "saved")
        let row = LibraryItem(id: MediaId(provider: SpotifyMapping.provider, rawId: "list"), kind: .playlist, title: "List",
                              subtitle: "", palette: saved.palette)
        let unlike: @MainActor () -> Void = {
            FavoritesStore.shared.write(provider: SpotifyMapping.provider, songId: "t1", target: false, was: true, send: nil)
        }
        let artist = ArtistPage(id: MediaId(provider: SpotifyMapping.provider, rawId: "ar9"), name: "Nine", starred: false, palette: saved.palette,
                                releases: [], mostPlayed: [])
        // The lists an edit writes, watched together from inside each notice.
        let songs = Reader { "\(store.songs.map(\.track.id))" }, favorites = Reader { "\(store.favorites.map(\.track.id))" }
        let albums = Reader { "\(store.albums.map(\.id))" }, artists = Reader { "\(store.artists.map(\.id))" }
        let playlists = Reader { "\(store.playlists.map(\.id)) \(store.playlistDetails.count)" }

        store.toggleStar(artist: artist)
        let deadline = Date().addingTimeInterval(10)
        while !store.artists.contains(where: { $0.id == artist.id }), Date() < deadline { try await Task.sleep(for: .milliseconds(10)) }
        XCTAssertEqual(artists.shown, "\(store.artists.map(\.id))", "an artist followed")
        XCTAssertTrue(store.artists.contains { $0.id == artist.id })

        let shown = try await shows(Case("albums", { store.albums.map(\.id) }) { store.patchSavedAlbum(saved, saved: true) })
        XCTAssertTrue(shown, "an album saved, on screen")
        XCTAssertEqual(albums.shown, "\([saved.id])", "an album saved")
        let gone = try await shows(Case("songs", { store.songs.map(\.track.id) + store.favorites.map(\.track.id) }, unlike))
        XCTAssertTrue(gone, "a song unliked, on screen")
        XCTAssertEqual([songs.shown, favorites.shown], ["[]", "[]"], "a song unliked")
        store.patchPlaylists { rows, _ in rows.insert(row, at: 0) }
        XCTAssertEqual(playlists.shown, "\([row.id]) \(store.playlistDetails.count)", "a playlist made")
    }
}

/// Every Spotify read: the one liked song, nothing else; every write lands.
private final class LikedSongAnswers: URLProtocol {
    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func stopLoading() {}

    override func startLoading() {
        let track = #"""
        {"id":"t1","name":"One","type":"track","duration_ms":1000,"track_number":1,"disc_number":1,
         "artists":[{"id":"ar1","name":"Artist"}],
         "album":{"id":"al1","name":"Album","album_type":"album","total_tracks":1,"release_date":"2024-01-01",
                  "artists":[{"id":"ar1","name":"Artist"}]}}
        """#
        let items = request.url!.path.hasSuffix("me/tracks") ? #"[{"added_at":"2026-01-01T00:00:00Z","track":\#(track)}]"# : "[]"
        let body = #"{"items":\#(items),"total":1,"next":null,"artists":{"items":[],"total":0,"next":null}}"#
        client?.urlProtocol(self, didReceive: HTTPURLResponse(url: request.url!, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: [:])!,
                            cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }
}
