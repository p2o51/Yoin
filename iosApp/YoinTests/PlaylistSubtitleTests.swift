import XCTest
import YoinShared
@testable import Yoin

/// A playlist row's second line is the same words from every source, in the app's language (run with
/// `-testLanguage en` and `-testLanguage zh-Hans`).
@MainActor
final class PlaylistSubtitleTests: XCTestCase {
    private var zh: Bool { Bundle.main.preferredLocalizations.first?.hasPrefix("zh") ?? false }
    private var none: String { zh ? "播放列表" : "Playlist" }
    private var one: String { zh ? "1 首歌" : "1 song" }
    private var twelve: String { zh ? "12 首歌" : "12 songs" }

    private func apple(_ count: Int?) -> String {
        AppleMusicMapping.playlistItem(AMPlaylist(resourceId: "p.1", isLibrary: true, name: "Mix", curator: nil,
                                                  description: nil, artwork: nil, trackCount: count)).subtitle
    }

    private func subsonic(_ count: Int32) -> String {
        let p = PlaylistSummary(ref: MediaRef(provider: "subsonic", rawId: "p1"), id: "p1", name: "Mix", owner: nil,
                                isPublic: nil, comment: nil, coverArtId: nil, songCount: KotlinInt(int: count),
                                durationSec: nil, created: nil, changed: nil, canWrite: true, ownedByMe: nil)
        return SubsonicMapping { _ in nil }.playlistItem(p).subtitle
    }

    func test_should_sayTheCountInTheAppsLanguage_when_mappingAnAppleMusicPlaylist() {
        XCTAssertEqual(apple(nil), none)
        XCTAssertEqual(apple(1), one)
        XCTAssertEqual(apple(12), twelve)
    }

    func test_should_sayTheCountInTheAppsLanguage_when_mappingASubsonicPlaylist() {
        XCTAssertEqual(subsonic(1), one)
        XCTAssertEqual(subsonic(12), twelve)
    }

    func test_should_sayTheCountInTheAppsLanguage_when_theCountIsAnything() {
        XCTAssertEqual(AppLibraryItem.playlistSubtitle(nil), none)
        XCTAssertEqual(AppLibraryItem.playlistSubtitle(1), one)
        XCTAssertEqual(AppLibraryItem.playlistSubtitle(12), twelve)
    }

    /// A playlist made here, then one song taken out and more put in: its row's words follow the count.
    func test_should_keepTheSameWords_when_songsAreAddedToOrTakenOutOfAPlaylist() async throws {
        let defaults = UserDefaults(suiteName: "playlist-subtitle-\(UUID().uuidString)")!
        let store = LibraryStore(session: ServerSession(), sources: SourceSelection(subsonicSignedIn: false, defaults: defaults),
                                 appleMusic: AppleMusicSource())
        let actions = PlaylistActions()
        let entries = MockLibrary.allAlbums.flatMap { a in a.tracks.map { PlaylistEntry(album: a, track: $0) } }
        guard case .made(let id) = await actions.createNow("Mix", with: Array(entries.prefix(1)), store: store) else {
            return XCTFail("not made")
        }
        XCTAssertEqual(store.playlists.first?.subtitle, one)
        _ = await actions.addNow(Array(entries.dropFirst().prefix(11)), to: id, store: store)
        XCTAssertEqual(store.playlists.first?.count, 12)
        XCTAssertEqual(store.playlists.first?.subtitle, twelve)
    }

    /// Both languages' words are in the string table, whichever the tests run in.
    func test_should_haveTheChineseWords() throws {
        let path = try XCTUnwrap(Bundle.main.path(forResource: "zh-Hans", ofType: "lproj"))
        let table = try XCTUnwrap(Bundle(path: path))
        for (key, words) in [("Playlist", "播放列表"), ("1 song", "1 首歌"), ("%lld songs", "%lld 首歌"),
                             ("Couldn't search lyrics", "无法搜索歌词"), ("Couldn't apply lyrics", "无法应用歌词")] {
            XCTAssertEqual(table.localizedString(forKey: key, value: nil, table: nil), words)
        }
    }
}
