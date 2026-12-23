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

    func test_should_keyRows_by_songAndCopy() {
        let keys = SpotifyQueueRead.rowKeys(queue("a", "b", "a"))
        XCTAssertEqual(Set(keys).count, 3, "the same song queued twice is two rows")
    }

    func test_should_keepTheRowsLeft_when_spotifyGoesOnToTheNext() {
        let all = queue("a", "b", "a", "c")
        guard case .loaded(let left) = SpotifyQueueRead.loaded(all).moved(to: "a") else { return XCTFail("emptied") }
        XCTAssertEqual(left.map(\.title), ["b", "a", "c"])
        XCTAssertEqual(SpotifyQueueRead.rowKeys(left), Array(SpotifyQueueRead.rowKeys(all).dropFirst()), "each is still its own row")
    }

    func test_should_startOver_when_spotifyGoesToASongNotInTheList() {
        XCTAssertEqual(SpotifyQueueRead.loaded(queue("a", "b")).moved(to: "z"), .loading)
        XCTAssertEqual(SpotifyQueueRead.loaded(queue("a", "b")).moved(to: "b"), .loading, "nothing left of it")
        XCTAssertEqual(SpotifyQueueRead.failed.moved(to: "a"), .loading)
    }
}
