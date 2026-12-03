import XCTest
@testable import Yoin
import YoinShared

@MainActor
final class HeroAndScrapbookPagerTests: XCTestCase {
    private func stubAlbum(provider: String = "spotify", year: Int = 0, songCount: Int? = nil,
                           tracks: [Track] = []) -> Album {
        Album(id: MediaId(provider: provider, rawId: "al-test"),
              title: "Pán",
              artist: "Prairie WWWW",
              year: year,
              palette: CoverPalette(a: .red, b: .green, c: .blue),
              tracks: tracks,
              songCount: songCount)
    }

    func test_heroMeta_skipsZeroSongCountForUnloadedPlayHistoryAlbum() {
        let stub = stubAlbum(year: 0, songCount: nil, tracks: [])
        XCTAssertTrue(HomeHeroMeta.groups(for: stub).isEmpty)

        let zeroCount = stubAlbum(year: 2024, songCount: 0, tracks: [])
        let groups = HomeHeroMeta.groups(for: zeroCount)
        XCTAssertEqual(groups.map(\.0), ["2024"])
        XCTAssertEqual(groups.map(\.1), [nil])
    }

    func test_heroMeta_includesYearSongsAndMinutesOnceHydrated() {
        let tracks = [
            Track(id: MediaId(provider: "spotify", rawId: "t1"), number: 1, title: "A", durationSec: 210),
            Track(id: MediaId(provider: "spotify", rawId: "t2"), number: 2, title: "B", durationSec: 190),
        ]
        let loaded = stubAlbum(year: 2024, songCount: 2, tracks: tracks)
        let groups = HomeHeroMeta.groups(for: loaded)
        XCTAssertEqual(groups.map(\.0), ["2024", "2", "6"])
        XCTAssertEqual(groups.count, 3)
        XCTAssertNil(groups[0].1)
        XCTAssertNotNil(groups[1].1)
        XCTAssertNotNil(groups[2].1)
    }

    func test_albumSpring_finishCompletesImmediatelyAtTarget() {
        let spring = AlbumSpring()
        var latest: CGFloat = 0
        var completed = false

        spring.run(from: 0, to: 1, velocity: 0, apply: { latest = $0 }, completion: { completed = true })
        XCTAssertTrue(spring.isRunning)

        spring.finish()
        XCTAssertFalse(spring.isRunning)
        XCTAssertEqual(latest, 1, accuracy: 0.0001)
        XCTAssertTrue(completed)
    }

    func test_motionState_settleIfStrandedSnapsFrozenMidPageValue() {
        let motion = AlbumDetailMotionState(p: 0, page: 0)
        motion.pageTarget = 1
        motion.pageMoving = true
        motion.page = 0.28

        // Active spring should not be snapped early.
        motion.settleIfStranded(springRunning: true)
        XCTAssertEqual(motion.page, 0.28, accuracy: 0.0001)

        // Stopped spring with no active drag must snap cleanly to target.
        motion.settleIfStranded(springRunning: false)
        XCTAssertEqual(motion.page, 1, accuracy: 0.0001)
        XCTAssertFalse(motion.pageMoving)
        XCTAssertTrue(motion.isScrapbookSettled)
    }

    func test_motionState_cancelDragAndSettleSnapsToNearestPage() {
        let left = AlbumDetailMotionState(p: 0, page: 0)
        left.pageBase = 0
        left.page = 0.28
        left.cancelDragAndSettle()
        XCTAssertNil(left.pageBase)
        XCTAssertEqual(left.page, 0, accuracy: 0.0001)
        XCTAssertEqual(left.pageTarget, 0, accuracy: 0.0001)

        let right = AlbumDetailMotionState(p: 0, page: 1)
        right.pageBase = 1
        right.page = 0.72
        right.cancelDragAndSettle()
        XCTAssertNil(right.pageBase)
        XCTAssertEqual(right.page, 1, accuracy: 0.0001)
        XCTAssertEqual(right.pageTarget, 1, accuracy: 0.0001)
        XCTAssertTrue(right.isScrapbookSettled)
    }

    func test_albumPopGate_backgroundPageCannotHijackOrClearTopOwner() {
        let first = UUID()
        let second = UUID()
        defer {
            AlbumPopGate.release(by: second)
            AlbumPopGate.release(by: first)
        }

        AlbumPopGate.claim(true, by: first) { _, _, _ in }
        XCTAssertTrue(AlbumPopGate.blocksPop)

        // Second album page pushes on top (on scrapbook).
        AlbumPopGate.claim(true, by: second) { _, _, _ in }
        XCTAssertTrue(AlbumPopGate.blocksPop)

        // Backgrounded first page updating or disappearing must not alter second's gate.
        AlbumPopGate.set(false, by: first)
        XCTAssertTrue(AlbumPopGate.blocksPop)
        AlbumPopGate.release(by: first)
        XCTAssertTrue(AlbumPopGate.blocksPop)
        XCTAssertNotNil(AlbumPopGate.edgeDrag)

        // Top page can update and release its own gate.
        AlbumPopGate.set(false, by: second)
        XCTAssertFalse(AlbumPopGate.blocksPop)
        AlbumPopGate.release(by: second)
        XCTAssertNil(AlbumPopGate.edgeDrag)
    }

    func test_noteMentions_recentlyOpenedGuardsEnclosingRowButton() {
        var navigated: [NoteMentionTarget] = []
        let mentions = NoteMentions(
            account: { NoteMentionAccount(provider: "mock", scope: "") },
            names: { _, _ in [] },
            navigate: { navigated.append($0) }
        )
        XCTAssertFalse(mentions.recentlyOpened())

        let editor = YoinNoteEditor.shared
        let serialized = editor.mention(kind: .album, provider: "mock", id: "al4", title: "Neon Garden",
                                        artist: "Kaito Mori", album: nil).flatMap(editor.serializeMention) ?? ""
        let parsed = YoinNoteReader.shared.mentions(text: serialized).first
        XCTAssertNotNil(parsed)

        mentions.open(parsed!)
        XCTAssertEqual(navigated.count, 1)
        XCTAssertTrue(mentions.recentlyOpened(within: 0.4))
        XCTAssertFalse(mentions.recentlyOpened(within: 0.4, now: Date().addingTimeInterval(0.5)))
    }
}
