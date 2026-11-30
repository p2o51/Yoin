import XCTest
import YoinShared
@testable import Yoin

/// Android's 2026-11-30 owner notes on iOS: Now Playing's score follows album links (Android LinkedSongRatings,
/// 3e141db06) and the resting one-line lyric sits midway between the cover and the PLAY row (a56df33e3).
@MainActor
final class Notes1130ParityTests: XCTestCase {
    private var dir: URL!

    override func setUp() async throws {
        dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
    }

    override func tearDown() async throws {
        LocalRatings.onLocalChange = nil
        try? FileManager.default.removeItem(at: dir)
    }

    // MARK: Linked song scores (Android LinkedSongRatingsTest)

    private func tracks(_ album: String, _ titles: [String]) -> [Track] {
        titles.enumerated().map { i, title in
            Track(id: MediaId(provider: "spotify", rawId: "\(album)-t\(i + 1)"), number: i + 1, title: title, durationSec: 200)
        }
    }

    private func playing(_ id: String, album: String?) -> PlayableTrack {
        PlayableTrack(id: id, provider: "spotify", title: "T", artist: "A", album: "Al", albumId: album,
                      durationSec: 200, streamURL: URL(string: "http://x/\(id)")!, coverURL: nil)
    }

    private func setUpLinked() -> (NowPlayingData, LocalRatings, [String: [Track]]) {
        let ratings = LocalRatings(fileURL: dir.appendingPathComponent("ratings.json"), scopes: AccountScope())
        let data = NowPlayingData(ratings: ratings, outbox: RatingOutbox(fileURL: nil))
        // The deluxe copy lists a bonus track first: the pairing goes by name, not position.
        let albums = [
            "std": tracks("std", ["Lover", "Cruel Summer", "The Man"]),
            "dlx": tracks("dlx", ["Intro (Bonus)", "Lover", "Cruel Summer", "The Man"]),
        ]
        return (data, ratings, albums)
    }

    func test_should_showTheLinkedCopysScore_when_thePlayingSongHasNone() async {
        let (data, ratings, albums) = setUpLinked()
        ratings.set(8.4, provider: "spotify", songId: "std-t2")
        let t = playing("dlx-t3", album: "dlx")
        XCTAssertNil(data.rating(t), "not linked yet")
        await data.resolveLinkedSongs(t, linkedAlbumIds: ["std"]) { albums[$0] }
        XCTAssertEqual(data.linkedSongs[NowPlayingData.key(t)], ["std-t2"])
        XCTAssertEqual(data.rating(t), 8.4, "Cruel Summer's score on the linked copy")
        XCTAssertNil(data.rating(playing("dlx-t1", album: "dlx")), "the bonus track has no counterpart")
    }

    func test_should_keepItsOwnScoreAndWriteOnThePlayingSong_when_linked() async {
        let (data, ratings, albums) = setUpLinked()
        ratings.set(8.4, provider: "spotify", songId: "std-t2")
        let t = playing("dlx-t3", album: "dlx")
        await data.resolveLinkedSongs(t, linkedAlbumIds: ["std"]) { albums[$0] }
        // A score given in Now Playing lands on the playing song, never on the linked copy's.
        data.dragRating(6.1, t)
        XCTAssertEqual(data.rating(t), 6.1, "the finger's value while held")
        data.commitRating(t, client: nil)
        XCTAssertEqual(ratings.rating(provider: "spotify", songId: "dlx-t3"), 6.1)
        XCTAssertEqual(ratings.rating(provider: "spotify", songId: "std-t2"), 8.4)
        XCTAssertEqual(data.rating(t), 6.1, "its own score wins")
        // Cleared, the linked one shows again.
        data.clearRating(t, client: nil)
        XCTAssertEqual(data.rating(t), 8.4)
    }

    func test_should_dropTheLinkedScore_when_unlinkedOrUnreadable() async {
        let (data, ratings, albums) = setUpLinked()
        ratings.set(8.4, provider: "spotify", songId: "std-t2")
        let t = playing("dlx-t3", album: "dlx")
        await data.resolveLinkedSongs(t, linkedAlbumIds: ["std"]) { albums[$0] }
        XCTAssertEqual(data.rating(t), 8.4)
        await data.resolveLinkedSongs(t, linkedAlbumIds: []) { albums[$0] }
        XCTAssertNil(data.rating(t), "unlinked")
        await data.resolveLinkedSongs(t, linkedAlbumIds: ["std"]) { _ in nil }
        XCTAssertNil(data.rating(t), "the albums can't be read")
        await data.resolveLinkedSongs(playing("dlx-t3", album: nil), linkedAlbumIds: ["std"]) { albums[$0] }
        XCTAssertNil(data.rating(playing("dlx-t3", album: nil)), "no album")
    }

    func test_should_pairByDiscAndNumber_when_theNamesDiffer() async {
        let ratings = LocalRatings(fileURL: dir.appendingPathComponent("ratings.json"), scopes: AccountScope())
        let data = NowPlayingData(ratings: ratings, outbox: RatingOutbox(fileURL: nil))
        // The same release under two names (romanised titles): same count, so disc + number.
        let albums = ["jp": tracks("jp", ["夜に駆ける", "群青"]), "en": tracks("en", ["Into the Night", "Gunjou"])]
        ratings.set(9.0, provider: "spotify", songId: "jp-t2")
        let t = playing("en-t2", album: "en")
        await data.resolveLinkedSongs(t, linkedAlbumIds: ["jp"]) { albums[$0] }
        XCTAssertEqual(data.rating(t), 9.0)
        XCTAssertEqual(AlbumLinkRules.counterpart(of: "en-t1", current: albums["en"]!, other: albums["jp"]!), "jp-t1")
    }

    // MARK: The resting one-line lyric, midway between the cover and PLAY (Android NowPlayingSingleColumnTest)

    /// The single column's slots as NowPlayingView stacks them at rest: the top bar, the cover row, the cover gap,
    /// the tab row and its gap, then the lyric slot, which ends on the transport's PLAY row.
    func test_should_centreTheOneLineLyric_when_aShortColumnRests() {
        var checked = 0
        for width in [320, 360, 375, 393, 402] as [CGFloat] {
            for height in stride(from: 480, through: 900, by: 10).map({ CGFloat($0) }) {
                let pose = NowPlayingBudget(width: width, height: height, forceShort: false).rest
                guard pose.oneLineLyric else { continue }
                checked += 1
                let coverBottom = pose.topBar + pose.cover
                let slotTop = coverBottom + pose.coverGap + pose.tabs + pose.tabGap
                let clear = pose.lyricWindow
                let rise = NowPlayingView.oneLineRestRise(coverGap: pose.coverGap, tabs: pose.tabs, tabGap: pose.tabGap)
                // The anchor is the text line's top; the 32 pt row centres it.
                let centre = slotTop + NowPlayingView.oneLineAnchor(clear) + Tokens.type.bodyLarge.lineHeight.cg / 2 - rise
                let playTop = slotTop + clear
                let above = centre - coverBottom, below = playTop - centre
                XCTAssertEqual(above, below, accuracy: 0.5, "\(width)×\(height): above \(above), below \(below)")
                XCTAssertGreaterThan(above, Tokens.type.bodyLarge.lineHeight.cg / 2, "\(width)×\(height): no air above")
            }
        }
        XCTAssertGreaterThan(checked, 0, "some short column folds its lyrics to one line")
    }
}
