import XCTest
@testable import Yoin

@MainActor
final class SpotifyQueueReadTests: XCTestCase {
    private let entry = SpotifySource.QueueEntry(id: 0, uri: "spotify:track:a", title: "A", artist: "", coverURL: nil)

    func test_should_sayItFailed_notEmpty_when_theFirstReadFails() {
        XCTAssertEqual(SpotifyQueueRead.loading.afterFailedRead, .failed)
        XCTAssertEqual(SpotifyQueueRead.failed.afterFailedRead, .failed)
    }

    func test_should_keepTheListShown_when_aLaterReadFails() {
        XCTAssertEqual(SpotifyQueueRead.loaded([entry]).afterFailedRead, .loaded([entry]))
        XCTAssertEqual(SpotifyQueueRead.loaded([]).afterFailedRead, .loaded([]))
    }

    private func queue(_ ids: String...) -> [SpotifySource.QueueEntry] {
        ids.enumerated().map { .init(id: $0, uri: "spotify:track:\($1)", title: $1, artist: "", coverURL: nil) }
    }

    private func rows(_ read: SpotifyQueueRead) -> [SpotifySource.QueueEntry] {
        if case .loaded(let entries) = read { return entries }
        return []
    }

    func test_should_keepTheRowsLeft_when_spotifyGoesOnToTheNext() {
        let all = queue("a", "b", "a", "c")
        let left = rows(SpotifyQueueRead.loaded(all).moved(to: "a"))
        XCTAssertEqual(left.map(\.title), ["b", "a", "c"])
        XCTAssertEqual(left.map(\.id), Array(all.map(\.id).dropFirst()), "each is still its own row")
    }

    /// A short playlist on repeat: the read after a song change lists its songs again at the end.
    func test_should_keepTheRowsLeft_when_theNextReadRepeatsASong() {
        let left = SpotifyQueueRead.loaded(queue("a", "b", "c")).moved(to: "a")
        let now = rows(left.read(queue("b", "c", "b", "c", "b")))
        XCTAssertEqual(now.map(\.title), ["b", "c", "b", "c", "b"])
        XCTAssertEqual(Array(now.prefix(2)).map(\.id), rows(left).map(\.id), "the rows shown stay on top")
        XCTAssertEqual(Set(now.map(\.id)).count, 5, "the same song queued again is a row of its own")
    }

    func test_should_moveTheRowsDown_when_aSongIsQueuedBeforeThem() {
        let shown = SpotifyQueueRead.loaded(queue("b", "a"))
        let now = rows(shown.read(queue("a", "b", "a")))
        XCTAssertEqual(Array(now.dropFirst()).map(\.id), rows(shown).map(\.id))
        XCTAssertEqual(Set(now.map(\.id)).count, 3)
    }

    func test_should_keepEachRow_when_theListIsReorderedOrReadAgain() {
        let shown = SpotifyQueueRead.loaded(queue("a", "b", "c"))
        XCTAssertEqual(shown.read(queue("a", "b", "c")), shown)
        let now = rows(shown.read(queue("c", "a", "b")))
        XCTAssertEqual(now.map(\.title), ["c", "a", "b"])
        XCTAssertEqual(now.map(\.id), [2, 0, 1])
        XCTAssertEqual(rows(SpotifyQueueRead.loading.read(queue("a"))).map(\.id), [0])
        XCTAssertEqual(rows(shown.read([])).count, 0)
    }

    func test_should_startOver_when_spotifyGoesToASongNotInTheList() {
        XCTAssertEqual(SpotifyQueueRead.loaded(queue("a", "b")).moved(to: "z"), .loading)
        XCTAssertEqual(SpotifyQueueRead.loaded(queue("a", "b")).moved(to: "b"), .loading, "nothing left of it")
        XCTAssertEqual(SpotifyQueueRead.failed.moved(to: "a"), .loading)
    }
}
