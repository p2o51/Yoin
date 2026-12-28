import XCTest
import YoinShared
@testable import Yoin

/// The lyrics search panel's state while a search is under way and the words change (`LyricsActions.runSearch`).
@MainActor
final class LyricsSearchTests: XCTestCase {
    /// Lyrics providers that answer when told to, and, like a slow network, whether or not they were cancelled.
    @MainActor
    private final class SlowRegistry {
        private(set) var asked: [String] = []
        private(set) var songs: [LyricsSearchSong?] = []
        private var waiting: [String: CheckedContinuation<Void, any Error>] = [:]

        func search(_ query: String, song: LyricsSearchSong?) async throws -> [ProviderSection] {
            asked.append(query)
            songs.append(song)
            try await withCheckedThrowingContinuation { waiting[query] = $0 }
            return [ProviderSection(providerName: "qq", candidates: [
                LyricsCandidate(providerName: "qq", songId: "id-\(query)", title: query, artist: "Artist"),
            ], errorMessage: nil)]
        }

        func answer(_ query: String, error: (any Error)? = nil) {
            guard let c = waiting.removeValue(forKey: query) else { return XCTFail("\(query) isn't waiting") }
            if let error { c.resume(throwing: error) } else { c.resume() }
        }
    }

    private struct Offline: Error {}

    private var registry: SlowRegistry!
    private var actions: LyricsActions!

    override func setUp() async throws {
        let slow = SlowRegistry()
        registry = slow
        actions = LyricsActions()
        actions.searchProviders = { try await slow.search($0, song: $1) }
    }

    private func open(_ title: String = "Lantern") async {
        actions.openSearch(PlayableTrack(id: "t", provider: "subsonic", title: title, artist: "", album: "Album",
                                         durationSec: 200, streamURL: URL(string: "https://example.invalid/s")!))
        await settle()
        XCTAssertEqual(registry.asked.last, title)
        XCTAssertTrue(actions.search.loading)
    }

    /// Lets the search's task run as far as it can.
    private func settle() async { for _ in 0..<50 { await Task.yield() } }

    private var titles: [String] { actions.search.sections.flatMap(\.candidates).map(\.title) }

    func test_should_showWhatWasFound_when_theWordsStayedTheSame() async {
        await open()
        registry.answer("Lantern")
        await settle()
        XCTAssertFalse(actions.search.loading)
        XCTAssertEqual(titles, ["Lantern"])
        XCTAssertTrue(actions.search.answered)
    }

    func test_should_nameTheSongItIsFor_when_searching() async {
        await open()
        actions.runSearch("Harbor")
        await settle()
        let song = LyricsSearchSong(title: "Lantern", artist: "", durationMs: 200_000)
        XCTAssertEqual(registry.songs, [song, song])
        XCTAssertEqual(song.query, "Lantern")
        registry.answer("Lantern")
        registry.answer("Harbor")
        await settle()
    }

    func test_should_stopLoadingAndDropTheResult_when_theWordsChangedDuringTheSearch() async {
        await open()
        actions.search.query = "Lanterns"
        registry.answer("Lantern")
        await settle()
        XCTAssertFalse(actions.search.loading, "the spinner stops")
        XCTAssertEqual(titles, [], "a result for the old words isn't shown")
        XCTAssertFalse(actions.search.answered, "nothing was searched for the new words: no \"No results\"")
        XCTAssertNil(actions.search.errorMessage)
        XCTAssertEqual(actions.search.query, "Lanterns", "what was typed stays")
    }

    func test_should_keepTheNewSearchLoading_when_anOlderOneEndsLate() async {
        for error in [nil, Offline(), CancellationError()] as [(any Error)?] {
            await open()
            actions.runSearch("Harbor")
            await settle()
            registry.answer("Lantern", error: error)
            await settle()
            XCTAssertTrue(actions.search.loading, "\(String(describing: error))")
            XCTAssertEqual(titles, [])
            XCTAssertNil(actions.search.errorMessage)
            registry.answer("Harbor")
            await settle()
            XCTAssertFalse(actions.search.loading)
            XCTAssertEqual(titles, ["Harbor"])
        }
    }

    func test_should_stayClosed_when_theSearchEndsAfterThePanelClosed() async {
        for error in [nil, Offline(), CancellationError()] as [(any Error)?] {
            await open()
            actions.dismissSearch()
            XCTAssertFalse(actions.search.loading)
            registry.answer("Lantern", error: error)
            await settle()
            XCTAssertFalse(actions.search.isOpen)
            XCTAssertFalse(actions.search.loading)
            XCTAssertEqual(titles, [])
            XCTAssertNil(actions.search.errorMessage)
        }
    }

    func test_should_stopLoadingWithoutAnError_when_theSearchItselfIsCancelled() async {
        await open()
        registry.answer("Lantern", error: CancellationError())
        await settle()
        XCTAssertFalse(actions.search.loading)
        XCTAssertNil(actions.search.errorMessage)
    }

    func test_should_sayItCouldNotSearchInTheAppsLanguage_when_theSearchFails() async {
        let zh = Bundle.main.preferredLocalizations.first?.hasPrefix("zh") ?? false
        await open()
        registry.answer("Lantern", error: Offline())
        await settle()
        XCTAssertFalse(actions.search.loading)
        XCTAssertEqual(actions.search.errorMessage, zh ? "无法搜索歌词" : "Couldn't search lyrics")
        XCTAssertFalse(actions.search.answered)
    }

    func test_should_dropTheFailure_when_theWordsChangedDuringTheSearch() async {
        await open()
        actions.search.query = "Lanterns"
        registry.answer("Lantern", error: Offline())
        await settle()
        XCTAssertFalse(actions.search.loading)
        XCTAssertNil(actions.search.errorMessage)
    }
}
