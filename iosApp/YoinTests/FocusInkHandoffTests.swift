import XCTest
@testable import Yoin

/// Android FocusInkHandoffTest, plus the iOS timing checks: entering and leaving Focus frame by frame, the way the
/// stage runs it — the app's own focus spring (fast) against the stage's progress, which runs the script at its own
/// pace (0.52 s in, out on the settle spring, 0.35 s with Reduce Motion), every phase a function of that one progress.
final class FocusInkHandoffTests: XCTestCase {
    private let dt = 1 / 120.0
    private let restCover: [Float] = [24, 110, 300, 300]
    private let focusCover: [Float] = [52, 70, 308, 308]
    private let full: [Float] = [0, 0, 412, 412]

    /// The app's stage settle spring: critically damped and stiff.
    private func appSpring(_ t: Double, _ from: Float, _ to: Float) -> Float {
        let w = 30.0
        return Float(Double(to) + Double(from - to) * (1 + w * t) * exp(-w * t))
    }

    private func appCoverAt(_ appFocus: Float) -> [Float] { (0..<4).map { restCover[$0] + (focusCover[$0] - restCover[$0]) * appFocus } }

    private struct Frame {
        var t: Double
        var app: Float
        var e: Float
        var ho: FocusHandover
        var cover: [Float]
        var en: FocusEntry
    }

    private func run(_ h: FocusInkHandoff, _ from: Float, _ to: Float, _ seconds: Double) -> [Frame] {
        var out: [Frame] = []
        var t = 0.0
        while t < seconds {
            t += dt
            let app = appSpring(t, from, to)
            let e = h.step(app, dt, reduced: false, appCover: appCoverAt(app), appLyricsTop: 440)
            let ho = focusHandover(e, artReady: true, hasLyrics: true, glyphsFailed: false, poolReady: true)
            let en = h.entry(reduced: false)
            out.append(Frame(t: t, app: app, e: e, ho: ho, cover: focusEntryRect(h.restCover!, full, en), en: en))
        }
        return out
    }

    func test_should_sinkTheAppCardFromTheFirstFrame_when_entering() {
        let h = FocusInkHandoff()
        h.step(0, dt, reduced: false, appCover: appCoverAt(0), appLyricsTop: 520)
        XCTAssertEqual(h.restCover, restCover)
        let frames = run(h, 0, 1, 2.2)
        let first = frames[0]
        XCTAssertTrue(first.ho.drawing, "the stage draws on frame 1")
        XCTAssertEqual(1, first.ho.coverOwned)
        for i in 0..<4 { XCTAssertEqual(restCover[i], first.cover[i], accuracy: 1) }
        for f in frames {
            if f.app > 0.001 { XCTAssertEqual(1, f.ho.coverOwned) }
            if f.t < 0.09 {
                XCTAssertLessThanOrEqual(f.cover[2], restCover[2] + 1e-3, "never wider than the card at \(f.t)")
                XCTAssertGreaterThanOrEqual(f.cover[1], restCover[1] - 1e-3, "never above the card at \(f.t)")
            }
        }
        XCTAssertTrue(frames.filter { $0.t >= 0.33 }.allSatisfy { $0.ho.lyricsOwned >= 0.999 })
        let home = frames.first { $0.e >= 1 }!.t
        XCTAssertTrue((0.52...0.60).contains(home), "arrived at \(home) s")
        XCTAssertEqual(frames.last!.cover, full)
        for i in 1..<frames.count {
            for k in 0..<4 { XCTAssertLessThan(abs(frames[i].cover[k] - frames[i - 1].cover[k]), 4) }
        }
    }

    func test_should_leaveFaster_when_runningTheScriptBack() {
        let h = FocusInkHandoff()
        h.step(0, dt, reduced: false, appCover: appCoverAt(0), appLyricsTop: 520)
        _ = run(h, 0, 1, 2.2)
        let back = run(h, 1, 0, 1.5)
        let lastDrawn = back.last { $0.ho.drawing }!
        for i in 0..<4 { XCTAssertEqual(restCover[i], lastDrawn.cover[i], accuracy: 2) }
        XCTAssertTrue(back.allSatisfy { !$0.ho.drawing || $0.ho.coverOwned == 1 })
        let gone = back.first { $0.e <= 0 }!.t
        XCTAssertTrue((0.15...0.30).contains(gone), "left in \(gone) s")
        XCTAssertLessThan(back[2].cover[2], full[2] - 0.5, "moving on frame 3")
        let appHome = back.firstIndex { $0.app < 0.01 }!
        XCTAssertTrue(back[appHome].ho.drawing)
        XCTAssertFalse(back.last!.ho.drawing)
    }

    func test_should_turnRoundMidWayWithoutASeam_when_reversed() {
        let h = FocusInkHandoff()
        h.step(0, dt, reduced: false, appCover: appCoverAt(0), appLyricsTop: 520)
        let enter = run(h, 0, 1, 0.27)
        let turned = run(h, enter.last!.app, 0, 1.5)
        let all = enter + turned
        for i in 1..<all.count {
            XCTAssertLessThanOrEqual(abs(all[i].e - all[i - 1].e), Float(dt) * 14)
        }
        XCTAssertFalse(turned.last!.ho.drawing)
    }

    func test_should_crossFadeQuickly_when_animationsAreOff() {
        let h = FocusInkHandoff()
        var t = 0.0
        var e: Float = 0
        while e < 1 && t < 2 {
            t += dt
            e = h.step(1, dt, reduced: true, appCover: restCover, appLyricsTop: 0)
        }
        XCTAssertTrue((0.33...0.5).contains(t), "a plain .35 s fade, took \(t) s")
    }

    // MARK: iOS: the stage follows the raw request (a step, not the app's spring)

    private func timeToSettle(_ h: FocusInkHandoff, target: Float, reduced: Bool = false) -> Double {
        var t = 0.0
        var e = h.e
        while (target > 0.5 ? e < 1 : e > 0) && t < 3 {
            t += dt
            e = h.step(target, dt, reduced: reduced, appCover: restCover, appLyricsTop: 0)
        }
        return t
    }

    func test_should_takeTheEntrysOwnTime_when_theRequestIsAStep() {
        let h = FocusInkHandoff()
        let inT = timeToSettle(h, target: 1)
        // 0.52 s at full rate, plus the velocity's ease-in
        XCTAssertEqual(focusEntrySec + focusEntryEase, inT, accuracy: 0.03)
        let outT = timeToSettle(h, target: 0)
        XCTAssertEqual(FocusExitSpring.duration, outT, accuracy: 0.03)
        let r = FocusInkHandoff()
        XCTAssertEqual(focusReducedSec + focusEntryEase, timeToSettle(r, target: 1, reduced: true), accuracy: 0.03)
    }

    func test_should_keepTheProgressContinuous_when_reversedMidway() {
        let h = FocusInkHandoff()
        var prev: Float = 0
        var maxStep: Float = 0
        var maxAccel: Float = 0
        var prevStep: Float = 0
        for i in 0..<240 {
            let target: Float = i < 30 ? 1 : 0
            let e = h.step(target, dt, reduced: false, appCover: restCover, appLyricsTop: 0)
            let step = e - prev
            maxStep = max(maxStep, abs(step))
            // (landing at 0 stops it dead, as it should: measured only while under way)
            if i > 0 && prev > 0 && prev < 1 && e > 0 && e < 1 { maxAccel = max(maxAccel, abs(step - prevStep)) }
            prevStep = step
            prev = e
        }
        XCTAssertLessThanOrEqual(maxStep, Float(dt) * 14)
        // velocity-continuous: the turn-round eases (no instant flip of direction)
        XCTAssertLessThan(maxAccel, Float(dt) * 5.5)
    }

    func test_should_placeEveryPhaseOnTheOneProgress_when_entering() {
        XCTAssertEqual(1, focusEntry(0.33).chrome, accuracy: 1e-6)
        XCTAssertEqual(0, focusEntry(0.18).lyr(0), accuracy: 1e-6)
        XCTAssertEqual(1, focusEntry(0.66).lyr(0), accuracy: 1e-6)
        XCTAssertEqual(0, focusEntry(0.12).oldLyrics, accuracy: 1e-6)
        XCTAssertEqual(1, focusEntry(0.50).oldLyrics, accuracy: 1e-6)
        XCTAssertEqual(0, focusEntry(0.08).geo, accuracy: 1e-6)
        XCTAssertEqual(1, focusEntry(0.82).geo, accuracy: 1e-6)
        XCTAssertEqual(1, focusEntry(0.55).melt, accuracy: 1e-6)
        XCTAssertEqual(1, focusEntry(0.92).ink, accuracy: 1e-6)
        for k in 0...20 {
            let e = Float(k) / 20
            let out = focusEntry(e, outward: true)
            XCTAssertEqual(e * e * (2 - e), out.geo, accuracy: 1e-6)
            XCTAssertEqual(0, out.sink)
            XCTAssertEqual(0, out.fray)
            XCTAssertEqual(0, out.soak)
        }
    }

    func test_should_latchTheRestCoverOnlyAtRest_when_theAppMoves() {
        let h = FocusInkHandoff()
        h.step(0, dt, reduced: false, appCover: restCover, appLyricsTop: 400)
        XCTAssertEqual(h.restCover, restCover)
        h.step(0.5, dt, reduced: false, appCover: focusCover, appLyricsTop: 420)
        XCTAssertEqual(h.restCover, restCover)
        XCTAssertTrue(h.focusLyricsTop.isNaN)
    }

    func test_should_goBackAlongItsOwnPath_when_anEntryIsInterrupted() {
        let h = FocusInkHandoff()
        h.step(0, dt, reduced: false, appCover: restCover, appLyricsTop: .nan)
        for _ in 0..<30 { h.step(1, dt, reduced: false, appCover: restCover, appLyricsTop: .nan) }
        XCTAssertFalse(h.entry(reduced: false).outward)
        for _ in 0..<5 { h.step(0, dt, reduced: false, appCover: restCover, appLyricsTop: .nan) }
        XCTAssertFalse(h.entry(reduced: false).outward, "still the entry's own path")
        for _ in 0..<240 { h.step(1, dt, reduced: false, appCover: restCover, appLyricsTop: .nan) }
        h.step(0, dt, reduced: false, appCover: restCover, appLyricsTop: .nan)
        XCTAssertTrue(h.entry(reduced: false).outward)
    }

    func test_should_keepItsProgressAndLatchTheNewWindow_when_theWindowTurns() {
        let h = FocusInkHandoff()
        h.step(0, dt, reduced: false, appCover: restCover, appLyricsTop: 500)
        for _ in 0..<120 { h.step(1, dt, reduced: false, appCover: focusCover, appLyricsTop: 500) }
        XCTAssertEqual(1, h.e)
        XCTAssertEqual(500, h.focusLyricsTop)
        h.relayout()
        XCTAssertNil(h.restCover, "the old window's card is no place to fly back to")
        h.step(1, dt, reduced: false, appCover: focusCover, appLyricsTop: 96)
        XCTAssertEqual(1, h.e, "Focus stays open")
        XCTAssertEqual(96, h.focusLyricsTop)
    }

    func test_should_startFromTheNewestCard_when_theStageSleptWhileItMoved() {
        let h = FocusInkHandoff()
        h.step(0, dt, reduced: false, appCover: restCover, appLyricsTop: .nan)
        h.step(1, dt, reduced: false, appCover: focusCover, appLyricsTop: .nan)
        XCTAssertEqual(h.restCover, focusCover)
        h.step(1, dt, reduced: false, appCover: restCover, appLyricsTop: .nan)
        XCTAssertEqual(h.restCover, focusCover, "and no later one")
    }

    func test_should_wantTheShownCoverAgain_when_skippedAwayAndBack() {
        func held(_ key: String, _ pending: String?, _ shown: String?) -> String? {
            focusHeldArt(key, pending: pending, shown: shown) { $0 }
        }
        XCTAssertEqual("first", held("first", "next", "first"))
        XCTAssertEqual("next", held("next", "next", "first"))
        XCTAssertNil(held("third", "next", "first"))
    }

    func test_should_landTheLinesOnTheListsRows_when_leaving() {
        func line(_ rel: Int, _ y: Float) -> FocusLineState {
            FocusLineState(index: rel + 3, rel: rel, cur: rel == 0 ? 1 : 0, scale: 1, y: y - 10, yCenter: y, soak: 0, start: 0,
                           entry: 0, opacityIn: 1, advX: 0, advY: 0, exitOn: false, trackEntry: false, tone: 0, pos: 0)
        }
        let lines = [line(-1, 100), line(0, 150), line(1, 200), line(2, 250)]
        let rows: [Int: Float] = [-1: 300, 0: 360, 1: 420]
        let there = focusReturnLines(lines, 1) { rows[$0] ?? .nan }
        XCTAssertEqual(there.map(\.yCenter), [300, 360, 420, 470], "the last goes with its neighbour")
        XCTAssertEqual(focusReturnLines(lines, 0) { rows[$0] ?? .nan }, lines)
        XCTAssertEqual(focusReturnLines(lines, 1) { _ in .nan }, lines)
        // landed before the list takes over
        XCTAssertEqual(focusEntry(0.4, outward: true).lyricReturnProgress, 1, accuracy: 1e-6)
        XCTAssertEqual(focusReturnInkShare(0.4), 1, accuracy: 1e-6)
        XCTAssertEqual(focusReturnInkShare(0.15), 0, accuracy: 1e-6)
    }

    func test_should_stepTheAppAside_whenTheStageDrawsBeforeTheGlyphsAreBuilt() {
        XCTAssertTrue(focusDrives(eligible: true, prepared: false, poolReady: true, driving: false, showing: true))
        // at rest only a prepared song drives; nothing to draw yet: the app keeps its own look
        XCTAssertFalse(focusDrives(eligible: true, prepared: false, poolReady: true, driving: false, showing: false))
        XCTAssertFalse(focusDrives(eligible: true, prepared: false, poolReady: false, driving: false, showing: true))
        // a track change in the middle of Focus keeps it
        XCTAssertTrue(focusDrives(eligible: true, prepared: false, poolReady: false, driving: true, showing: true))
        XCTAssertFalse(focusDrives(eligible: false, prepared: true, poolReady: true, driving: true, showing: true))
    }
}
