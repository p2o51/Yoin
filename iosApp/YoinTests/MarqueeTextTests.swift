import XCTest
@testable import Yoin

/// The bar's scrolling title (Theme/MarqueeText, Compose basicMarquee as Android's pill sets it, parity C-U9).
final class MarqueeTextTests: XCTestCase {
    private func x(_ t: Double) -> CGFloat {
        // A 300-wide line in a 150 box: travel 300 + 50 at 30/s = 11.67 s, then 2 s still.
        MarqueeText.offset(at: t, natural: 300, box: 150, velocity: 30, initialDelay: 2.5, repeatDelay: 2)
    }

    func test_should_holdStill_through_theFirstDelay() {
        XCTAssertEqual(x(0), 0)
        XCTAssertEqual(x(2.4), 0)
    }

    func test_should_travelLeftAtItsVelocity_when_running() {
        XCTAssertEqual(x(3.5), -30, accuracy: 0.001)
        XCTAssertEqual(x(12.5), -300, accuracy: 0.001)
    }

    func test_should_restThenGoAgain_when_theCopyArrives() {
        // Moving ends at 2.5 + 11.67 = 14.17; still until 16.17; then again.
        XCTAssertEqual(x(15), 0)
        XCTAssertEqual(x(17.1667), -30, accuracy: 0.01)
    }

    func test_should_leaveAGapOfAThirdOfTheBox() {
        XCTAssertEqual(MarqueeText.spacing(150), 50)
    }

    func test_should_pauseActivity_when_notOverflowingOrObscuredOrScrolling() {
        XCTAssertTrue(MarqueeText.isActive(overflow: true, reduceMotion: false, paused: false,
                                           envPaused: false, scrollVisible: true, scrolling: false))
        XCTAssertFalse(MarqueeText.isActive(overflow: false, reduceMotion: false, paused: false,
                                            envPaused: false, scrollVisible: true, scrolling: false))
        XCTAssertFalse(MarqueeText.isActive(overflow: true, reduceMotion: true, paused: false,
                                            envPaused: false, scrollVisible: true, scrolling: false))
        XCTAssertFalse(MarqueeText.isActive(overflow: true, reduceMotion: false, paused: true,
                                            envPaused: false, scrollVisible: true, scrolling: false))
        XCTAssertFalse(MarqueeText.isActive(overflow: true, reduceMotion: false, paused: false,
                                            envPaused: true, scrollVisible: true, scrolling: false))
        XCTAssertFalse(MarqueeText.isActive(overflow: true, reduceMotion: false, paused: false,
                                            envPaused: false, scrollVisible: false, scrolling: false))
        XCTAssertFalse(MarqueeText.isActive(overflow: true, reduceMotion: false, paused: false,
                                            envPaused: false, scrollVisible: true, scrolling: true))
    }

    func test_should_computeLapDuration_fromTravelAndVelocity() {
        // 300 + 50 = 350 pt at 30 pt/s = 11.6667 s
        XCTAssertEqual(MarqueeText.lapDuration(natural: 300, box: 150, velocity: 30), 350.0 / 30.0, accuracy: 0.0001)
        XCTAssertEqual(MarqueeText.lapDuration(natural: 0, box: 0, velocity: 30), 0)
        XCTAssertEqual(MarqueeText.lapDuration(natural: 300, box: 150, velocity: 0), 0)
    }

    func test_should_keepFadedMarqueeFaceMountedAcrossPauseAndResume() {
        // Overflowing marquees keep their faded-edge face mounted whenever Reduce Motion is off,
        // even when motion is paused by Now Playing or scrolling (zero ellipsis ↔ fade jump on collapse).
        XCTAssertTrue(MarqueeText.showsMarqueeFace(overflow: true, reduceMotion: false))
        XCTAssertFalse(MarqueeText.showsMarqueeFace(overflow: false, reduceMotion: false))
        XCTAssertFalse(MarqueeText.showsMarqueeFace(overflow: true, reduceMotion: true))
        XCTAssertFalse(MarqueeText.showsMarqueeFace(overflow: false, reduceMotion: true))
    }

    func test_should_resumeSameSongMidLap_andResetOnTrackTagOrWidthChange() {
        let songA = MarqueeText.ResumeKey(text: "First Long Song", tagCount: 0, box: 180)
        let songB = MarqueeText.ResumeKey(text: "Second Long Song", tagCount: 0, box: 180)
        let widerA = MarqueeText.ResumeKey(text: "First Long Song", tagCount: 0, box: 260)
        let subpixelA = MarqueeText.ResumeKey(text: "First Long Song", tagCount: 0, box: 180.3)
        let taggedA = MarqueeText.ResumeKey(text: "First Long Song", tagCount: 1, box: 180)

        // Same song + same width resumes from frozen mid-lap offset (including sub-0.5pt rounding).
        XCTAssertEqual(MarqueeText.resumeOffset(savedOffset: -84, savedKey: songA, currentKey: songA), -84)
        XCTAssertEqual(MarqueeText.resumeOffset(savedOffset: -84, savedKey: songA, currentKey: subpixelA), -84)
        XCTAssertTrue(MarqueeText.canContinueLap(active: true, scrollingLap: true, lapKey: songA, currentKey: songA))

        // Switching songs resets to 0 and immediately blocks the old lap's TimelineView branch.
        XCTAssertEqual(MarqueeText.resumeOffset(savedOffset: -84, savedKey: songA, currentKey: songB), 0)
        XCTAssertFalse(MarqueeText.canContinueLap(active: true, scrollingLap: true, lapKey: songA, currentKey: songB))

        // Width change (rotation / Dynamic Type) or tag change resets to 0.
        XCTAssertEqual(MarqueeText.resumeOffset(savedOffset: -84, savedKey: songA, currentKey: widerA), 0)
        XCTAssertFalse(MarqueeText.canContinueLap(active: true, scrollingLap: true, lapKey: songA, currentKey: widerA))
        XCTAssertEqual(MarqueeText.resumeOffset(savedOffset: -84, savedKey: songA, currentKey: taggedA), 0)
        XCTAssertFalse(MarqueeText.canContinueLap(active: true, scrollingLap: true, lapKey: songA, currentKey: taggedA))

        // Resting / nil key never resumes mid-lap.
        XCTAssertEqual(MarqueeText.resumeOffset(savedOffset: 0, savedKey: songA, currentKey: songA), 0)
        XCTAssertEqual(MarqueeText.resumeOffset(savedOffset: -84, savedKey: nil, currentKey: songA), 0)
        XCTAssertFalse(MarqueeText.canContinueLap(active: false, scrollingLap: true, lapKey: songA, currentKey: songA))
    }

    @MainActor
    func test_should_notPauseHomeMarqueesDuringTouchDownPrewarm() {
        XCTAssertFalse(ShellMarqueePause.shouldPause(npMounted: true, npWarming: true,
                                                     searchActive: false, memoriesOpen: false, sheetActive: false))
        XCTAssertTrue(ShellMarqueePause.shouldPause(npMounted: true, npWarming: false,
                                                    searchActive: false, memoriesOpen: false, sheetActive: false))
        XCTAssertFalse(ShellMarqueePause.shouldPause(npMounted: false, npWarming: false,
                                                     searchActive: false, memoriesOpen: false, sheetActive: false))
    }
}
