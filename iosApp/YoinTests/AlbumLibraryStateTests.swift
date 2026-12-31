import XCTest
@testable import Yoin

/// The library row of an album's menu: Save to library / Remove from library on Spotify albums (B-F3, Android
/// DetailMenu), and whole albums into the Apple Music library (YOI-242), with a made-up library only.
@MainActor
final class AlbumLibraryStateTests: XCTestCase {
    /// A made-up Apple Music: catalog albums of `size` songs, and what the library has of them.
    @MainActor private final class Shop {
        var songs: [String: [String]] = ["900": ["1", "2", "3"]]
        /// Songs Apple lists and doesn't offer yet.
        var unreleased: Set<String> = []
        var library: [String: Set<String>] = [:]
        /// How many library reads it takes an accepted album to show; nil: it never does.
        var takes: Int? = 0
        var offline = false
        var refuses: Int?
        var libraryUnreachable = false
        private(set) var posts: [String] = []
        private(set) var waits: [Duration] = []
        private var due: [String: Int] = [:]
        var truncated = false

        func album(_ id: String) -> AppleMusicJSON.Object? {
            guard let list = songs[id] else { return nil }
            let all: [AppleMusicJSON.Object] = list.map { s in
                var a: AppleMusicJSON.Object = ["name": "Song \(s)", "artistName": "Nobody", "url": "https://music.apple.com/us/song/\(s)"]
                if !unreleased.contains(s) { a["playParams"] = ["id": s] }
                return ["id": s, "type": "songs", "attributes": a]
            }
            var tracks: AppleMusicJSON.Object = ["data": truncated ? Array(all.prefix(1)) : all]
            if truncated { tracks["next"] = "/more" }
            return ["id": id, "type": "albums", "attributes": ["name": "Album \(id)", "trackCount": list.count],
                    "relationships": ["tracks": tracks]]
        }

        private func fail(_ status: Int) -> Error { AppleMusicSource.RequestError(message: "no", status: status) }

        private func ids(_ id: String) throws -> [String] {
            if offline || libraryUnreachable && !posts.isEmpty { throw fail(503) }
            if let left = due[id] {
                if left <= 0 { library[id] = Set(songs[id] ?? []).subtracting(unreleased); due[id] = nil } else { due[id] = left - 1 }
            }
            return library[id]?.isEmpty == false ? ["l.\(id)"] : []
        }

        private func add(_ id: String) throws {
            if offline { throw fail(503) }
            posts.append(id)
            if let refuses { throw fail(refuses) }
            if let takes { due[id] = takes }
        }

        var saves: AppleMusicAlbumSaves {
            AppleMusicAlbumSaves(.init(
                libraryAlbumIds: { try self.ids($0) },
                libraryAlbumSongs: { Array(self.library[String($0.dropFirst(2))] ?? []) },
                catalogAlbum: { id in
                    if self.offline { throw self.fail(503) }
                    return self.album(id)
                },
                add: { try self.add($0) },
                wait: { self.waits.append($0) }))
        }

        /// The same through the whole source, as it asks Apple.
        lazy var source = AppleMusicSource(storefront: "us", writeTransport: { path, body in
            XCTAssertNil(body)
            let mark = "/v1/me/library?ids%5Balbums%5D="
            guard path.hasPrefix(mark) else { throw self.fail(500) }
            try self.add(String(path.dropFirst(mark.count)))
            return [:]
        }, transport: { path, _ in
            let parts = path.split(separator: "/").map(String.init)
            if path.hasSuffix("/library") {
                let found = try self.ids(parts[parts.count - 2])
                if found.isEmpty { throw self.fail(404) }
                return ["data": found.map { ["id": $0, "type": "library-albums"] }]
            }
            if path.hasSuffix("/tracks") {
                let id = String(parts[parts.count - 2].dropFirst(2))
                return ["data": (self.library[id] ?? []).map { s -> AppleMusicJSON.Object in
                    ["id": "i.\(s)", "type": "library-songs", "attributes": ["name": "Song \(s)", "playParams": ["id": "i.\(s)", "catalogId": s]]]
                }]
            }
            if path.hasPrefix("/v1/catalog/us/albums/") {
                guard let album = self.album(parts.last ?? "") else { throw self.fail(404) }
                return ["data": [album]]
            }
            if path.hasPrefix("/v1/me/library/albums/l.") {
                return ["data": [["id": parts.last ?? "", "type": "library-albums", "attributes": ["name": "A", "playParams": ["catalogId": "900"]]]]]
            }
            return [:]
        })
    }

    private func album(_ provider: String, _ id: String = "al1", tracks: [String] = []) -> Album {
        Album(id: MediaId(provider: provider, rawId: id), title: "A", artist: "B", year: 2020,
              palette: CoverPalette(a: .red, b: .green, c: .blue), tracks: tracks.enumerated().map { i, s in
                  Track(id: MediaId(provider: provider, rawId: s), number: i + 1, title: s, durationSec: 1)
              })
    }

    private func store(_ active: ActiveSource, _ apple: AppleMusicSource? = nil) -> LibraryStore {
        let defaults = UserDefaults(suiteName: "alstate-\(UUID().uuidString)")!
        let sources = SourceSelection(subsonicSignedIn: false, defaults: defaults)
        sources.use(active)
        let disk = DetailDiskCache(directory: FileManager.default.temporaryDirectory.appendingPathComponent("alstate-\(UUID().uuidString)"))
        return LibraryStore(session: ServerSession(), sources: sources, appleMusic: apple ?? AppleMusicSource(storefront: "us") { _, _ in [:] },
                            history: HistoryStore(fileURL: nil), disk: disk)
    }

    private func settle(_ until: @MainActor () -> Bool) async {
        for _ in 0..<400 where !until() { try? await Task.sleep(for: .milliseconds(5)) }
    }

    // MARK: The row

    func test_should_offer_the_row_where_a_whole_album_can_be_saved() {
        XCTAssertTrue(AlbumLibraryState.applies(album(SpotifyMapping.provider)))
        XCTAssertTrue(AlbumLibraryState.applies(album(AppleMusicMapping.provider)))
        XCTAssertFalse(AlbumLibraryState.applies(album("subsonic")))
        XCTAssertFalse(AlbumLibraryState.applies(album(PlexSource.provider)))
    }

    func test_should_wait_for_the_state_before_showing_the_row() async {
        let state = AlbumLibraryState(hearts: FavoritesStore())
        let store = store(.spotify)
        let a = album(SpotifyMapping.provider)
        await state.load(a, store: store)
        XCTAssertNil(state.row(for: a, store: store))
        state.set(true, for: "al1")
        XCTAssertEqual(state.row(for: a, store: store), .remove)
        state.set(false, for: "al1")
        XCTAssertEqual(state.row(for: a, store: store), .save)
    }

    func test_should_forget_the_last_accounts_state_when_the_store_resets() async {
        let store = store(.spotify)
        let state = AlbumLibraryState(hearts: FavoritesStore())
        let a = album(SpotifyMapping.provider)
        await state.load(a, store: store)
        state.set(true, for: "al1")
        XCTAssertEqual(state.row(for: a, store: store), .remove)
        // Another account: the old state never shows before the new read (audit 11-15 #72).
        store.reset()
        XCTAssertNil(state.row(for: a, store: store))
    }

    func test_should_offer_to_save_show_it_on_its_way_then_only_say_it_is_there() async {
        let shop = Shop()
        let store = store(.appleMusic, shop.source), hearts = FavoritesStore(), state = AlbumLibraryState(hearts: hearts)
        let a = album(AppleMusicMapping.provider, "900", tracks: ["1", "2", "3"])
        await state.load(a, store: store)
        XCTAssertEqual(state.row(for: a, store: store), .save)
        XCTAssertFalse(hearts.isFavorite(provider: AppleMusicMapping.provider, songId: "2"))
        state.act(a, store: store)
        XCTAssertEqual(state.row(for: a, store: store), .saving)
        // A second tap does nothing while it is on its way.
        state.act(a, store: store)
        await settle { state.row(for: a, store: store) == .inLibrary }
        XCTAssertEqual(state.row(for: a, store: store), .inLibrary)
        XCTAssertFalse(AlbumLibraryRow.inLibrary.acts)
        XCTAssertEqual(shop.posts, ["900"])
        XCTAssertTrue(hearts.isFavorite(provider: AppleMusicMapping.provider, songId: "2"))
        // There is no way out of it here.
        state.act(a, store: store)
        XCTAssertEqual(state.row(for: a, store: store), .inLibrary)
        XCTAssertEqual(shop.posts, ["900"])
    }

    func test_should_offer_it_again_when_the_add_fails() async {
        let shop = Shop()
        shop.refuses = 404
        let store = store(.appleMusic, shop.source), state = AlbumLibraryState(hearts: FavoritesStore())
        let a = album(AppleMusicMapping.provider, "900")
        await state.load(a, store: store)
        state.act(a, store: store)
        await settle { state.row(for: a, store: store) == .save }
        XCTAssertEqual(state.row(for: a, store: store), .save)
    }

    func test_should_follow_what_was_done_in_the_music_app_when_asked_again() async {
        let shop = Shop()
        shop.library["900"] = ["1", "2", "3"]
        let store = store(.appleMusic, shop.source), hearts = FavoritesStore(), state = AlbumLibraryState(hearts: hearts)
        let a = album(AppleMusicMapping.provider, "900", tracks: ["1", "2", "3"])
        await state.load(a, store: store)
        XCTAssertEqual(state.row(for: a, store: store), .inLibrary)
        shop.library["900"] = ["1"]
        await state.load(a, store: store)
        XCTAssertEqual(state.row(for: a, store: store), .save)
        XCTAssertTrue(hearts.isFavorite(provider: AppleMusicMapping.provider, songId: "1"))
        XCTAssertFalse(hearts.isFavorite(provider: AppleMusicMapping.provider, songId: "2"))
        // A read that fails leaves what was known.
        shop.offline = true
        await state.load(a, store: store)
        XCTAssertEqual(state.row(for: a, store: store), .save)
    }

    func test_should_ask_about_the_catalog_album_when_it_was_opened_from_the_library() async throws {
        let shop = Shop()
        shop.library["900"] = ["1"]
        let store = store(.appleMusic, shop.source), state = AlbumLibraryState(hearts: FavoritesStore())
        let a = album(AppleMusicMapping.provider, "library:l.900")
        await state.load(a, store: store)
        XCTAssertEqual(state.row(for: a, store: store), .save, "one song of it isn't the album")
        state.act(a, store: store)
        await settle { state.row(for: a, store: store) == .inLibrary }
        XCTAssertEqual(shop.posts, ["900"])
        // Its page in Apple Music is the catalog album's: the way to take it out.
        let link = DetailWebLinkState()
        await link.load(DetailLinkTarget(kind: .album, id: a.id, title: "A"), apple: shop.source)
        XCTAssertEqual(link.url?.absoluteString, "https://music.apple.com/us/album/900")
    }

    // MARK: The add (Android AppleMusicAlbumSaveTest)

    func test_should_send_the_album_in_one_request_and_wait_for_all_of_it() async throws {
        let shop = Shop()
        shop.takes = 2
        let result = try await shop.saves.save("900")
        XCTAssertEqual(result, .added)
        XCTAssertEqual(shop.posts, ["900"])
        XCTAssertEqual(shop.waits, [.seconds(1), .seconds(2)])
    }

    func test_should_send_nothing_when_all_of_it_is_there() async throws {
        let shop = Shop()
        shop.library["900"] = ["1", "2", "3"]
        let result = try await shop.saves.save("900")
        XCTAssertEqual(result, .added)
        XCTAssertEqual(shop.posts, [])
    }

    func test_should_not_call_a_part_of_it_the_album_and_still_add_the_rest() async throws {
        let shop = Shop()
        shop.library["900"] = ["2"]
        let saves = shop.saves
        let before = try await saves.inLibrary("900")
        XCTAssertEqual(before, AlbumInLibrary(membership: .notAdded, songs: ["2"]))
        let result = try await saves.save("900")
        XCTAssertEqual(result, .added)
        XCTAssertEqual(shop.posts, ["900"])
    }

    func test_should_count_only_what_can_be_in_a_library_when_some_songs_are_still_to_come_out() async throws {
        let shop = Shop()
        shop.unreleased = ["3"]
        let saves = shop.saves
        let result = try await saves.save("900")
        XCTAssertEqual(result, .added)
        // The third came out since: it isn't whole any more.
        shop.unreleased = []
        let now = try await saves.inLibrary("900")
        XCTAssertEqual(now.membership, .notAdded)
    }

    func test_should_count_by_apples_total_when_the_songs_did_not_all_come_along() async throws {
        let shop = Shop()
        shop.truncated = true
        shop.library["900"] = ["1", "2"]
        let now = try await shop.saves.inLibrary("900")
        XCTAssertEqual(now.membership, .notAdded)
    }

    func test_should_fail_then_say_it_cannot_be_saved_when_apple_accepts_it_and_leaves_it_out() async {
        let shop = Shop()
        shop.takes = nil
        let saves = shop.saves
        await expect(.unconfirmed) { try await saves.save("900") }
        XCTAssertEqual(shop.waits.count, 5)
        await expect(.notSavable) { try await saves.save("900") }
        XCTAssertEqual(shop.posts, ["900"])
    }

    func test_should_be_done_when_it_shows_after_the_wait_and_is_asked_for_again() async throws {
        let shop = Shop()
        shop.takes = 6
        let saves = shop.saves
        await expect(.unconfirmed) { try await saves.save("900") }
        let again = try await saves.save("900")
        XCTAssertEqual(again, .added)
        XCTAssertEqual(shop.posts, ["900"])
    }

    func test_should_say_it_cannot_be_saved_when_the_storefront_does_not_have_it_or_apple_refuses() async {
        let shop = Shop()
        await expect(.notSavable) { try await shop.saves.save("901") }
        await expect(.notSavable) { try await shop.saves.save("pl.x") }
        XCTAssertEqual(shop.posts, [])
        shop.refuses = 400
        await expect(.notSavable) { try await shop.saves.save("900") }
    }

    func test_should_send_nothing_when_offline_and_be_pending_when_the_library_cannot_be_asked_after() async throws {
        let shop = Shop()
        shop.offline = true
        do { _ = try await shop.saves.save("900"); XCTFail("offline") } catch { XCTAssertNil(error as? AppleMusicAlbumSaves.Failure) }
        XCTAssertEqual(shop.posts, [])
        shop.offline = false
        shop.libraryUnreachable = true
        let result = try await shop.saves.save("900")
        XCTAssertEqual(result, .pending)
    }

    func test_should_send_once_when_saved_twice_at_once() async throws {
        let shop = Shop()
        let saves = shop.saves
        async let a = saves.save("900")
        async let b = saves.save("900")
        let both = try await [a, b]
        XCTAssertEqual(both, [.added, .added])
        XCTAssertEqual(shop.posts, ["900"])
    }

    func test_should_never_write_from_a_source_with_made_up_answers_only() async {
        let source = AppleMusicSource(storefront: "us") { path, _ in
            if path.hasSuffix("/library") { return ["data": []] }
            return ["data": [["id": "900", "type": "albums", "attributes": ["name": "A", "trackCount": 1]]]]
        }
        do { _ = try await source.saveAlbum("900"); XCTFail("it has no way to write") } catch {}
    }

    private func expect(_ failure: AppleMusicAlbumSaves.Failure, _ call: @MainActor () async throws -> LibraryMembership,
                        line: UInt = #line) async {
        do { _ = try await call(); XCTFail("should fail", line: line) } catch {
            XCTAssertEqual(error as? AppleMusicAlbumSaves.Failure, failure, line: line)
        }
    }
}
