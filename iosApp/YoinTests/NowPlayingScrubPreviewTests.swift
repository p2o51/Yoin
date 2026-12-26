import XCTest
@testable import Yoin

/// YOI-70: the progress bar's drag preview (what Now Playing shows as the song's time) and its × (Android
/// NowPlayingTransportSignal.shownPositionMs and WaveProgressBar's cancelMark).
@MainActor
final class NowPlayingScrubPreviewTests: XCTestCase {
    // MARK: The shown-position rule

    func test_should_showTheLiveTime_when_nothingIsDragged() {
        XCTAssertEqual(ScrubPreviewRules.shownSec(live: 42, preview: nil, releasedAt: nil, now: 100), 42)
        XCTAssertEqual(ScrubPreviewRules.shownSec(live: 42, preview: nil, releasedAt: 99, now: 100), 42)
    }

    func test_should_showTheFingersTime_when_aDragRuns() {
        XCTAssertEqual(ScrubPreviewRules.shownSec(live: 42, preview: 120, releasedAt: nil, now: 100), 120)
        // however long the finger stays
        XCTAssertEqual(ScrubPreviewRules.shownSec(live: 42, preview: 120, releasedAt: nil, now: 10_000), 120)
    }

    func test_should_holdTheReleasedTime_until_thePlayerGetsThere() {
        // released at 100 s (clock) on 120 s of song; the player still reports where it was
        XCTAssertEqual(ScrubPreviewRules.shownSec(live: 42, preview: 120, releasedAt: 100, now: 100.4), 120)
        XCTAssertEqual(ScrubPreviewRules.shownSec(live: 119.0, preview: 120, releasedAt: 100, now: 100.6), 120)
        // within 0.9 s of it: the live time takes over
        XCTAssertEqual(ScrubPreviewRules.shownSec(live: 119.2, preview: 120, releasedAt: 100, now: 100.6), 119.2)
        XCTAssertEqual(ScrubPreviewRules.shownSec(live: 120.5, preview: 120, releasedAt: 100, now: 100.6), 120.5)
    }

    func test_should_giveUpTheHold_after2_5s() {
        // a seek the player refused: the song's own time comes back
        XCTAssertEqual(ScrubPreviewRules.shownSec(live: 42, preview: 120, releasedAt: 100, now: 102.4), 120)
        XCTAssertEqual(ScrubPreviewRules.shownSec(live: 42, preview: 120, releasedAt: 100, now: 102.6), 42)
    }

    // MARK: The preview object

    private func preview(at now: @escaping () -> Double) -> NowPlayingScrubPreview {
        let p = NowPlayingScrubPreview()
        p.clock = now
        return p
    }

    func test_should_followTheFinger_and_goBack_when_itLeavesForTheX() {
        var now = 10.0
        let p = preview { now }
        XCTAssertEqual(p.shownSec(30), 30)
        p.preview(90)
        XCTAssertEqual(p.shownSec(30), 90)
        p.preview(95)
        XCTAssertEqual(p.shownSec(30.25), 95)
        // the finger on the ×: the song's own time
        p.preview(nil)
        XCTAssertEqual(p.shownSec(30.5), 30.5)
        now += 5
        XCTAssertEqual(p.shownSec(35.5), 35.5)
    }

    func test_should_neverBringTheDraggedTimeBack_once_theSeekLanded() {
        var now = 10.0
        let p = preview { now }
        p.preview(90)
        p.released(90)
        XCTAssertEqual(p.shownSec(30), 90, "the seek hasn't landed: the lyrics stay")
        now += 0.3
        XCTAssertEqual(p.shownSec(90.1), 90.1, "landed")
        // a tap on a lyric line seeks elsewhere within the hold: the live time, not the drag's
        now += 0.3
        XCTAssertEqual(p.shownSec(12), 12)
    }

    /// The seek shows its time at once, then the player reports where it was for a moment more: the times and the
    /// lyrics ran back there and through every line between.
    func test_should_keepTheReleasedTime_when_aLateReportOfTheOldTimeFollowsTheSeek() {
        var now = 10.0
        let p = preview { now }
        p.preview(189)
        p.released(189)
        XCTAssertEqual(p.shownSec(189), 189)
        now += 0.03
        XCTAssertEqual(p.shownSec(11), 189, "a late report")
        now += 0.03
        XCTAssertEqual(p.shownSec(189.05), 189.05)
    }

    /// Codex review on #556: Focus's clock stands still while the shown time is held by hand.
    func test_should_holdTheClock_whileAPreviewOrAnUnlandedReleaseHoldsTheTime() {
        let scrub = NowPlayingScrubPreview()
        var now = 100.0
        scrub.clock = { now }
        XCTAssertFalse(scrub.holdsTime)
        scrub.preview(120)
        XCTAssertTrue(scrub.holdsTime, "a finger held on the bar")
        scrub.released(120)
        XCTAssertTrue(scrub.holdsTime, "the seek hasn't landed")
        now = 100.5
        _ = scrub.shownSec(119.8)
        XCTAssertFalse(scrub.holdsTime, "landed: the clock runs on the live time")
    }

    func test_should_countTheHandMadeJumps() {
        let p = preview { 0 }
        let e0 = p.epoch
        p.preview(10)
        p.preview(10)
        XCTAssertEqual(p.epoch, e0 + 1, "the same time twice is no jump")
        p.preview(nil)
        p.released(20)
        XCTAssertEqual(p.epoch, e0 + 3)
        p.reset()
        XCTAssertEqual(p.epoch, e0 + 4)
        XCTAssertNil(p.previewSec)
        XCTAssertEqual(p.shownSec(7), 7)
    }

    func test_should_dropTheHold_when_itRunsOutWithNothingRedrawing() async throws {
        let p = NowPlayingScrubPreview()
        p.released(120)
        XCTAssertEqual(p.previewSec, 120)
        try await Task.sleep(for: .seconds(ScrubPreviewRules.holdMaxSec + 0.4))
        XCTAssertNil(p.previewSec)
    }

    // MARK: The ×

    func test_should_putTheFingerOnTheX_once_itIsHigherThan42ptAboveTheBar() {
        XCTAssertFalse(ScrubCancelMark.isOn(fingerY: 20), "on the bar")
        XCTAssertFalse(ScrubCancelMark.isOn(fingerY: -10), "a little above it, still scrubbing")
        XCTAssertFalse(ScrubCancelMark.isOn(fingerY: -41.9))
        XCTAssertTrue(ScrubCancelMark.isOn(fingerY: -42))
        XCTAssertTrue(ScrubCancelMark.isOn(fingerY: -72), "its centre")
        XCTAssertTrue(ScrubCancelMark.isOn(fingerY: -300), "anywhere above it")
    }

    func test_should_rideOverTheFinger_keptOnTheBar() {
        XCTAssertEqual(ScrubCancelMark.centerX(fingerX: 150, barWidth: 300), 150)
        XCTAssertEqual(ScrubCancelMark.centerX(fingerX: 5, barWidth: 300), 32)
        XCTAssertEqual(ScrubCancelMark.centerX(fingerX: 299, barWidth: 300), 268)
        XCTAssertEqual(ScrubCancelMark.centerX(fingerX: 10, barWidth: 40), 20, "a bar narrower than the ×: its middle")
    }

    func test_should_matchAndroidsGeometry() {
        XCTAssertEqual(ScrubCancelMark.lift, 72)
        XCTAssertEqual(ScrubCancelMark.reach, 30)
        XCTAssertEqual(ScrubCancelMark.width, 64)
        XCTAssertEqual(ScrubCancelMark.height, 44)
        XCTAssertEqual(ScrubPreviewRules.landedSec, 0.9)
        XCTAssertEqual(ScrubPreviewRules.holdMaxSec, 2.5)
    }
}
