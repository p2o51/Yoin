import XCTest
import YoinShared
@testable import Yoin

/// Android PR #390 (the AI About's generating → revealed motion) and PR #395 (clearing a rating by dropping it on the
/// clear button; Sing's bar drawn as the rating bar) on iOS: the reveal's bookkeeping and sums, "not rated" kept apart
/// from 0.0, the clear drop's rules, the clear reaching the store and cloud sync as a clear, and the column bar's fill.
@MainActor
final class AboutRatingParityTests: XCTestCase {
    private var dir: URL!

    override func setUp() async throws {
        dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
    }

    override func tearDown() async throws {
        LocalRatings.onLocalChange = nil
        try? FileManager.default.removeItem(at: dir)
    }

    private func track(_ id: String = "s1") -> PlayableTrack {
        PlayableTrack(id: id, provider: "subsonic", title: "T", artist: "A", album: "Al", albumId: nil,
                      durationSec: 200, streamURL: URL(string: "http://x/\(id)")!, coverURL: nil)
    }

    // MARK: Reveal (PR #390)

    func test_should_showContentAtOnce_when_firstShownWithText() {
        let phase = AboutRevealPhase(generating: false)
        XCTAssertTrue(phase.contentShown)
        XCTAssertFalse(phase.placeholderShown, "a cached About just shows, no reveal")
        XCTAssertEqual(phase.target, 1)
    }

    func test_should_drawBothSidesThenDropThePlaceholder_when_textArrives() {
        var phase = AboutRevealPhase(generating: true)
        XCTAssertEqual(phase, AboutRevealPhase(generating: true))
        XCTAssertFalse(phase.contentShown)
        XCTAssertTrue(phase.placeholderShown)
        let token = phase.begin(generating: false)
        XCTAssertTrue(phase.contentShown && phase.placeholderShown, "no blank beat: both drawn while the front runs")
        XCTAssertEqual(phase.target, 1)
        phase.settle(token)
        XCTAssertTrue(phase.contentShown)
        XCTAssertFalse(phase.placeholderShown)
    }

    func test_should_runTheFrontBackUp_when_regenerating() {
        var phase = AboutRevealPhase(generating: false)
        let token = phase.begin(generating: true)
        XCTAssertEqual(phase.target, 0)
        phase.settle(token)
        XCTAssertFalse(phase.contentShown)
        XCTAssertTrue(phase.placeholderShown)
    }

    func test_should_ignoreAnOlderFront_when_aNewerRevealBegan() {
        var phase = AboutRevealPhase(generating: true)
        let first = phase.begin(generating: false)
        let second = phase.begin(generating: true)
        phase.settle(first)
        XCTAssertTrue(phase.contentShown && phase.placeholderShown, "the stale settle changes nothing")
        phase.settle(second)
        XCTAssertFalse(phase.contentShown)
        XCTAssertTrue(phase.placeholderShown)
    }

    func test_should_swapAtOnce_when_reduceMotion() {
        var phase = AboutRevealPhase(generating: true)
        phase.swap(generating: false)
        XCTAssertTrue(phase.contentShown)
        XCTAssertFalse(phase.placeholderShown)
    }

    func test_should_revealTopDownUnderASoftEdge() {
        let h: CGFloat = 200, edge = AboutMotion.revealEdge
        XCTAssertEqual(edge, 44)
        // Front at 0: nothing of the content; at 1: all of it.
        XCTAssertEqual(AboutMotion.contentAlpha(y: 0, height: h, front: 0), 0)
        XCTAssertEqual(AboutMotion.contentAlpha(y: h, height: h, front: 1), 1)
        // Half way the front is at (h + edge) / 2 = 122: above its soft edge all content, below it none.
        XCTAssertEqual(AboutMotion.contentAlpha(y: 50, height: h, front: 0.5), 1)
        XCTAssertEqual(AboutMotion.contentAlpha(y: 150, height: h, front: 0.5), 0)
        XCTAssertEqual(AboutMotion.contentAlpha(y: 100, height: h, front: 0.5), 0.5, accuracy: 0.001)
    }

    func test_should_restThenSweep_when_shimmering() {
        XCTAssertEqual(AboutMotion.shimmerSweep, 1.4)
        XCTAssertEqual(AboutMotion.shimmerRest, 0.45)
        XCTAssertEqual(AboutMotion.shimmerBand, 0.55)
        XCTAssertEqual(AboutMotion.shimmerAlpha, 0.22)
        XCTAssertEqual(AboutMotion.shimmerPhase(at: 0.2), 0, "resting before the pass")
        XCTAssertEqual(AboutMotion.shimmerPhase(at: 0.45 + 1.4 - 0.0001), 1, accuracy: 0.001)
        let mid = AboutMotion.shimmerPhase(at: 0.45 + 0.7)
        XCTAssertGreaterThan(mid, 0.5, "FastOutSlowIn is past half way at half the time")
        XCTAssertLessThan(mid, 1)
        XCTAssertEqual(AboutMotion.shimmerPhase(at: 1.85 + 0.2), 0, "every cycle rests again")
        XCTAssertEqual(AboutMotion.fastOutSlowIn(0), 0, accuracy: 0.0001)
        XCTAssertEqual(AboutMotion.fastOutSlowIn(1), 1, accuracy: 0.0001)
    }

    func test_should_pickTheCardForWritingAndWritten_when_onThePaper() {
        XCTAssertEqual(AlbumAboutPiece.pending.paperForm, .card)
        XCTAssertEqual(AlbumAboutPiece.paragraph(text: "x", fromService: false, asks: []).paperForm, .card,
                       "the same card, so the text reveals in place")
        XCTAssertEqual(AlbumAboutPiece.empty.paperForm, .empty)
    }

    // MARK: Not rated vs 0.0 (PR #395)

    func test_should_keepUnratedApartFromZero() {
        XCTAssertNil(RatingBar.label(nil), "not rated: an empty bar, no number")
        XCTAssertEqual(RatingBar.label(0), "0.0", "0.0 is a score")
        let ratings = LocalRatings(fileURL: dir.appendingPathComponent("ratings.json"), scopes: AccountScope())
        ratings.set(0, provider: "subsonic", songId: "s1")
        XCTAssertEqual(ratings.rating(provider: "subsonic", songId: "s1"), 0)
        ratings.clear(provider: "subsonic", songId: "s1")
        XCTAssertNil(ratings.rating(provider: "subsonic", songId: "s1"), "cleared: not rated, not 0.0")
        XCTAssertTrue(ratings.hasRow(key: LocalRatings.key(provider: "subsonic", songId: "s1")),
                      "the row stays, so the clear syncs")
    }

    func test_should_giveZeroNotUnrated_when_draggedToTheBottom() {
        // The bar's bottom end is a score: a drag there is 0.0, never the clear button (onBar is never a hit).
        XCTAssertFalse(RatingClear.hit(button: CGRect(x: 0, y: 0, width: 44, height: 44), point: CGPoint(x: 22, y: 22),
                                       onBar: true))
        XCTAssertEqual(ColumnBar.fillHeight(fraction: 0, length: 300, inset: 0, cap: 48), 48,
                       "a 0.0 still shows its rounded cap")
    }

    // MARK: The clear drop

    func test_should_armOnlyOnAHoldOrADrag_neverOnATap() {
        XCTAssertFalse(RatingClear.arms(moved: 2, heldFor: 0.1), "a tap never arms")
        XCTAssertTrue(RatingClear.arms(moved: 2, heldFor: 0.22), "a still press of 220 ms")
        XCTAssertTrue(RatingClear.arms(moved: 11, heldFor: 0), "a drag past slop")
        XCTAssertEqual(RatingClear.armDelaySeconds, 0.22)
    }

    func test_should_countTheSlopAroundTheButton() {
        let button = CGRect(x: 100, y: 400, width: 44, height: 44)
        XCTAssertEqual(RatingClear.slop, 12)
        XCTAssertTrue(RatingClear.hit(button: button, point: CGPoint(x: 122, y: 422), onBar: false))
        XCTAssertTrue(RatingClear.hit(button: button, point: CGPoint(x: 90, y: 395), onBar: false), "within 12 pt")
        XCTAssertFalse(RatingClear.hit(button: button, point: CGPoint(x: 80, y: 422), onBar: false), "20 pt off")
        XCTAssertFalse(RatingClear.hit(button: .null, point: CGPoint(x: 122, y: 422), onBar: false), "not laid out")
    }

    func test_should_mapTheFingerThroughTheScaledBar() {
        // Held, the bar is drawn 6 % larger about its centre.
        let frame = CGRect(x: 297, y: 91, width: 48 * 1.06, height: 300 * 1.06)
        let p = RatingClear.global(CGPoint(x: 24, y: 300), localSize: CGSize(width: 48, height: 300), barFrame: frame)
        XCTAssertEqual(p.x, frame.midX, accuracy: 0.001)
        XCTAssertEqual(p.y, frame.maxY, accuracy: 0.001)
    }

    func test_should_clearOnlyWhenLiftedOnTheArmedButton() {
        XCTAssertEqual(RatingClear.release(armed: true, over: true), .clear)
        XCTAssertEqual(RatingClear.release(armed: true, over: false), .commit, "lifted elsewhere: saved as before")
        XCTAssertEqual(RatingClear.release(armed: false, over: false), .commit)
    }

    func test_should_resetTheTarget_when_released() {
        let target = RatingClearTarget()
        target.arm()
        target.over = true
        target.reset()
        XCTAssertFalse(target.armed)
        XCTAssertFalse(target.over)
    }

    func test_should_storeNotRatedWithUndo_when_droppedOnTheClearButton() {
        let url = dir.appendingPathComponent("ratings.json")
        let ratings = LocalRatings(fileURL: url, scopes: AccountScope())
        let data = NowPlayingData(ratings: ratings, outbox: RatingOutbox(fileURL: nil))
        let t = track()
        data.dragRating(7.6, t)
        data.commitRating(t, client: nil)
        XCTAssertEqual(data.rating(t), 7.6)
        // The next press drags to 0.0 and on onto the button: the held value is dropped, the song not rated.
        data.dragRating(0, t)
        let was = data.clearRating(t, client: nil)
        XCTAssertEqual(was, 7.6, "Undo gets the score it had")
        XCTAssertNil(data.rating(t), "not 0.0")
        XCTAssertNil(LocalRatings(fileURL: url, scopes: AccountScope()).rating(provider: "subsonic", songId: "s1"))
        data.commitRating(t, client: nil)
        XCTAssertNil(data.rating(t), "the release after the clear commits nothing")
        data.restoreRating(was!, t, client: nil)
        XCTAssertEqual(data.rating(t), 7.6)
        XCTAssertNil(data.clearRating(track("s2"), client: nil), "nothing to clear: nothing changes")
    }

    func test_should_reportALocalChange_when_cleared() {
        let ratings = LocalRatings(fileURL: dir.appendingPathComponent("ratings.json"), scopes: AccountScope())
        ratings.set(5, provider: "subsonic", songId: "s1")
        var changes = 0
        LocalRatings.onLocalChange = { changes += 1 }
        ratings.clear(provider: "subsonic", songId: "s1")
        XCTAssertEqual(changes, 1, "cloud sync uploads the clear")
    }

    // MARK: Sync sends a clear

    func test_should_syncAClearNotAZero_when_ratingCleared() async throws {
        let scope = "https://a|me"
        let ratings = LocalRatings(fileURL: dir.appendingPathComponent("ratings.json"), scopes: .shared)
        AccountScope.shared.reading(asSubsonic: scope, asSpotify: nil) {
            ratings.set(7, provider: "subsonic", songId: "cleared")
            ratings.clear(provider: "subsonic", songId: "cleared")
            ratings.set(0, provider: "subsonic", songId: "zero")
        }
        let bridge = SyncDomainBridge(accounts: {
            .init(subsonic: [.init(profileId: "pa", url: "https://a", username: "me", scope: scope)],
                  appleMusic: false, storefront: nil)
        }, ratings: { ratings })

        let cleared = try XCTUnwrap(bridge.trackRating(profileId: "pa", provider: "subsonic", songId: "cleared"),
                                    "a clear keeps its row (track ratings never sync deletes)")
        XCTAssertNil(cleared.rating)
        XCTAssertEqual(bridge.trackRating(profileId: "pa", provider: "subsonic", songId: "zero")?.rating?.doubleValue, 0)

        let rows = try await TrackRatingSyncAdapter(domain: bridge).readAll(localProfileId: "pa")
        let clearedWire = try XCTUnwrap(rows.first { $0.key.hasSuffix("cleared") }).projection
        let zeroWire = try XCTUnwrap(rows.first { $0.key.hasSuffix("zero") }).projection
        XCTAssertEqual(clearedWire["rating"].map { "\($0)" }, "0.0", "\(clearedWire)")
        XCTAssertNil(clearedWire["zero"], "a clear is the bare rating 0: \(clearedWire)")
        XCTAssertEqual(zeroWire["zero"].map { "\($0)" }, "true", "a real 0.0 is marked: \(zeroWire)")
    }

    // MARK: The column bar (Sing bar = rating bar)

    func test_should_shareOneFill_when_ratingOrSing() {
        // The rating keeps its 48 pt cap; Sing's level is the plain share of the bar; both inset alike when held.
        XCTAssertEqual(ColumnBar.fillHeight(fraction: 0.5, length: 300, inset: 0, cap: 48), 150)
        XCTAssertEqual(ColumnBar.fillHeight(fraction: 0.05, length: 300, inset: 0, cap: 48), 48)
        XCTAssertEqual(ColumnBar.fillHeight(fraction: 0.05, length: 300, inset: 0, cap: nil), 15)
        XCTAssertEqual(ColumnBar.fillHeight(fraction: 1, length: 300, inset: 4, cap: nil), 292)
        XCTAssertEqual(ColumnBar.fillHeight(fraction: 2, length: 300, inset: 0, cap: nil), 300, "clamped")
        let shape = ColumnBarFillShape(height: 0, inset: 0)
        XCTAssertTrue(shape.path(in: CGRect(x: 0, y: 0, width: 48, height: 300)).isEmpty, "unrated: no fill at all")
    }

    func test_should_morphCircleToSquareToCookie() {
        let s: CGFloat = 22
        // At rest it is the heart's circle.
        for theta in stride(from: 0.0, to: 2 * .pi, by: 0.3) {
            XCTAssertEqual(RatingClearShape.radius(theta, half: s, armed: 0, over: 0), s, accuracy: 0.0001)
        }
        // Armed: a rounded square, further out on the diagonal than on the axis.
        XCTAssertGreaterThan(RatingClearShape.radius(.pi / 4, half: s, armed: 1, over: 0),
                             RatingClearShape.radius(0, half: s, armed: 1, over: 0))
        // Over: the cookie's scallops.
        let peak = RatingClearShape.radius(0, half: s, armed: 1, over: 1)
        let dip = RatingClearShape.radius(.pi / 9, half: s, armed: 1, over: 1)
        XCTAssertGreaterThan(peak, dip)
        XCTAssertEqual(RatingClear.overSwell, 0.14)
    }

    // MARK: The tip

    func test_should_carryRebeccasClearRatingTip() throws {
        let tip = try XCTUnwrap(Tips.catalog.first { $0.id == "ClearRating" })
        XCTAssertEqual(tip.title, "Clear a rating")
        XCTAssertEqual(tip.text, "Hold the rating bar and drag onto the clear button below to remove it")
        XCTAssertEqual(tip.titleZhHans, "清除评分")
        XCTAssertEqual(tip.textZhHans, "按住评分条，拖到下方清除图标上，松手即可清除评分")
        XCTAssertTrue(TipIllustration.has("ClearRating"))
    }
}
