import XCTest
@testable import Yoin

/// Android FocusInkHandoffTest, plus the iOS timing checks: entering and leaving Focus frame by frame, the way the
/// stage runs it — the app's own focus spring (fast) against the stage's progress, which runs the script at its own
/// pace (round 7c: ~0.9 s in, ~0.5 s out, 0.35 s with Reduce Motion), every phase a function of that one progress.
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
            let en = focusEntry(e, outward: to < from)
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
            if f.t < 0.15 {
                XCTAssertLessThanOrEqual(f.cover[2], restCover[2] + 1e-3, "never wider than the card at \(f.t)")
                XCTAssertGreaterThanOrEqual(f.cover[1], restCover[1] - 1e-3, "never above the card at \(f.t)")
            }
        }
        XCTAssertTrue(frames.filter { $0.t >= 0.70 }.allSatisfy { $0.ho.lyricsOwned >= 0.999 })
        let home = frames.first { $0.e >= 1 }!.t
        XCTAssertTrue((0.88...1.05).contains(home), "arrived at \(home) s")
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
        XCTAssertTrue((0.48...0.65).contains(gone), "left in \(gone) s")
        XCTAssertLessThan(back[2].cover[2], full[2] - 0.5, "moving on frame 3")
        let appHome = back.firstIndex { $0.app < 0.01 }!
        XCTAssertTrue(back[appHome].ho.drawing)
        XCTAssertFalse(back.last!.ho.drawing)
    }

    func test_should_turnRoundMidWayWithoutASeam_when_reversed() {
        let h = FocusInkHandoff()
        h.step(0, dt, reduced: false, appCover: appCoverAt(0), appLyricsTop: 520)
        let enter = run(h, 0, 1, 0.6)
        let turned = run(h, enter.last!.app, 0, 1.5)
        let all = enter + turned
        for i in 1..<all.count {
            XCTAssertLessThanOrEqual(abs(all[i].e - all[i - 1].e), Float(dt / focusExitSec) * 1.05 + 1e-5)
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
        // 0.9 s at full rate, plus the 0.06 s velocity ease-in
        XCTAssertEqual(focusEntrySec + 0.06, inT, accuracy: 0.03)
        let outT = timeToSettle(h, target: 0)
        XCTAssertEqual(focusExitSec + 0.06, outT, accuracy: 0.03)
        let r = FocusInkHandoff()
        XCTAssertEqual(focusReducedSec + 0.06, timeToSettle(r, target: 1, reduced: true), accuracy: 0.03)
    }

    func test_should_keepTheProgressContinuous_when_reversedMidway() {
        let h = FocusInkHandoff()
        var prev: Float = 0
        var maxStep: Float = 0
        var maxAccel: Float = 0
        var prevStep: Float = 0
        for i in 0..<240 {
            let target: Float = i < 50 ? 1 : 0
            let e = h.step(target, dt, reduced: false, appCover: restCover, appLyricsTop: 0)
            let step = e - prev
            maxStep = max(maxStep, abs(step))
            // (landing at 0 stops it dead, as it should: measured only while under way)
            if i > 0 && prev > 0 && prev < 1 && e > 0 && e < 1 { maxAccel = max(maxAccel, abs(step - prevStep)) }
            prevStep = step
            prev = e
        }
        XCTAssertLessThanOrEqual(maxStep, Float(dt / focusExitSec) * 1.01 + 1e-5)
        // velocity-continuous: the turn-round eases (no instant flip of direction)
        XCTAssertLessThan(maxAccel, Float(dt / focusExitSec) * 0.25)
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
            XCTAssertEqual(e * e * e, out.geo, accuracy: 1e-6)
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
}
