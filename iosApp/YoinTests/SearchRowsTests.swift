import SwiftUI
import XCTest
import YoinShared
@testable import Yoin

/// What a search chip lists while the next words are searched (Android LibrarySearchRowsTest), and the Inbox's
/// replace search.
@MainActor
final class SearchRowsTests: XCTestCase {
    private func hits(_ query: String, songs: Int = 1, scope: LibraryStore.SearchScope = .library) -> LibraryStore.SearchHits {
        let artists = (0..<songs).map {
            LibraryItem(id: MediaId(provider: "subsonic", rawId: "a\($0)"), kind: .artist, title: "A\($0)", subtitle: "",
                        palette: CoverPalette(a: .red, b: .blue, c: .green))
        }
        return LibraryStore.SearchHits(query: query, scope: scope, artists: artists)
    }

    private func read(_ query: String, notes: Bool = false) -> SearchMemories {
        let m = SearchMemories()
        let album = YoinLedgerAlbum(profileId: "p", provider: "subsonic", albumId: "al", name: "Night", artist: "A", coverKey: nil)
        let entries = notes ? [YoinLedgerEntry(id: "n", kind: .songnote, at: 1, profileId: "p", album: album, text: "night drive",
                                               trackTitle: "T", songId: "s", songProvider: "subsonic", positionMs: nil, score: nil)] : []
        m.run(query, ledger: MemorySearchLedger(snapshot: SearchLedgerSnapshot(entries: entries)), activeProfileId: "p")
        return m
    }

    func test_should_keepTheRowsFound_until_theWordsTypedAreAnswered() {
        let old = read("nigh"), new = read("night")
        let rows = SearchRows.service(typed: "night", scope: .library, hits: hits("nigh"), memories: new, kept: old)
        XCTAssertEqual(rows.query, "nigh")
        XCTAssertEqual(rows.hits?.artists.count, 1)
        XCTAssertTrue(rows.memories === old, "the notes that came with them")
        let answered = SearchRows.service(typed: "night", scope: .library, hits: hits("night", songs: 2), memories: new, kept: old)
        XCTAssertEqual(answered.query, "night")
        XCTAssertTrue(answered.memories === new)
    }

    func test_should_showTheNotesAhead_when_nothingIsKept() {
        let new = read("night", notes: true)
        XCTAssertFalse(new.isEmpty)
        // The query before found nothing: its emptiness isn't kept.
        let rows = SearchRows.service(typed: "night", scope: .library, hits: hits("nigx", songs: 0), memories: new, kept: read("nigx"))
        XCTAssertEqual(rows.query, "night")
        XCTAssertNil(rows.hits)
        XCTAssertTrue(rows.memories === new)
        // A failure leaves no rows, and the notes stay.
        let failed = SearchRows.service(typed: "night", scope: .library, hits: nil, memories: new, kept: nil)
        XCTAssertFalse(SearchView.isEmpty(.all, results: failed.hits?.resultSet ?? SearchResultSet(), memories: failed.memories))
        XCTAssertTrue(SearchView.isEmpty(.songs, results: SearchResultSet(), memories: failed.memories))
    }

    func test_should_dropTheRows_when_theyAreAnotherScopes_orNothingIsTyped() {
        let new = read("night")
        XCTAssertNil(SearchRows.service(typed: "night", scope: .catalog, hits: hits("night"), memories: new, kept: nil).hits)
        XCTAssertNil(SearchRows.service(typed: "", scope: .library, hits: hits("night"), memories: new, kept: nil).hits)
    }

    func test_should_changeTheMemoriesChipAsSoonAsTheLedgerIsRead() {
        let old = read("nigh", notes: true), new = read("nightx", notes: true)
        let rows = SearchRows.memories(typed: "nightx", scope: .library, hits: hits("nigh"), memories: new, kept: old)
        XCTAssertEqual(rows.query, "nightx")
        XCTAssertNil(rows.hits, "the service's rows of another query don't join")
        let back = SearchRows.memories(typed: "nigh", scope: .library, hits: hits("nigh"), memories: new, kept: old)
        XCTAssertTrue(back.memories === old)
    }

    func test_should_goBackToAll_when_theAccountHasNoSuchChip() {
        XCTAssertEqual(SearchView.keptFilter(.playlists, among: [.all, .songs, .albums, .memories, .artists]), .all)
        XCTAssertEqual(SearchView.keptFilter(.songs, among: [.all, .songs]), .songs)
    }

    func test_should_nameEveryRowOnce_when_aSongComesTwice() {
        let a = MediaId(provider: "p", rawId: "1"), b = MediaId(provider: "p", rawId: "2")
        XCTAssertEqual(searchRowKeys([a, b, a]), ["p|1|0", "p|2|0", "p|1|1"])
    }

    func test_should_askServersForMoreOnly_when_theyGaveAllAsked() {
        XCTAssertEqual(LibraryStore.serverSearchMore([.songs: 40, .albums: 3, .artists: 0], asked: LibraryStore.serverSearchCounts), [.songs])
        XCTAssertEqual(LibraryStore.serverSearchMore([.songs: 500], asked: [.songs: 500]), [], "the ceiling")
    }

    // MARK: The Inbox's replace search

    private static func track(_ title: String) -> CatalogTrack {
        CatalogTrack(track: MatchTrack(id: "subsonic:\(title)", title: title, artist: nil, album: nil, durationSec: nil, isrc: nil),
                     albumProvider: "subsonic", albumId: nil)
    }

    func test_should_neverSayNoSongs_while_theNextWordsAreSearched() async {
        let search = InboxReplaceSearch(pause: .milliseconds(40)) { _, q in
            try await Task.sleep(for: .milliseconds(q == "first" ? 5000 : 30))
            return []
        }
        let first = Task { await search.run("first", in: "p") }
        try? await Task.sleep(for: .milliseconds(20))
        XCTAssertTrue(search.loading)
        first.cancel()
        let second = Task { await search.run("second", in: "p") }
        for _ in 0..<4 {
            try? await Task.sleep(for: .milliseconds(5))
            XCTAssertTrue(search.loading)
            XCTAssertFalse(search.foundNothing)
        }
        await second.value
        XCTAssertTrue(search.foundNothing)
    }

    func test_should_sayItFailed_andFindOnRetry_when_theAccountCantBeReached() async {
        var offline = true
        let search = InboxReplaceSearch(pause: .zero) { _, _ in
            if offline { throw URLError(.notConnectedToInternet) }
            return [Self.track("Song")]
        }
        await search.run("song", in: "p")
        XCTAssertTrue(search.failed)
        XCTAssertFalse(search.foundNothing)
        offline = false
        await search.run("song", now: true, in: "p")
        XCTAssertFalse(search.failed)
        XCTAssertEqual(search.results.count, 1)
    }

    func test_should_searchAtOnce_when_theSheetFillsItsWordsIn() async {
        // The sheet opens with no words, then fills in the song's title: that search is the first one.
        let search = InboxReplaceSearch(pause: .seconds(3)) { _, _ in [Self.track("Song")] }
        await search.run("", in: "p")
        let filled = Task { await search.run("song", in: "p") }
        try? await Task.sleep(for: .milliseconds(200))
        XCTAssertEqual(search.results.count, 1)
        // Words changed after an answer wait a beat.
        filled.cancel()
        let typed = Task { await search.run("song a", in: "p") }
        try? await Task.sleep(for: .milliseconds(200))
        XCTAssertTrue(search.loading)
        XCTAssertEqual(search.answered, "song")
        typed.cancel()
    }
}
