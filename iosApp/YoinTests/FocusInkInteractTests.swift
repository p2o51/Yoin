import XCTest
@testable import Yoin

/// Android FocusInkInteractTest: the interaction layer (focus-interact) — impulses, the paused pool's pace, the
/// seek's glide.
final class FocusInkInteractTests: XCTestCase {
    private var imp = FocusInkImpulses()
    private func a(_ k: Int) -> Float { imp.values[k / 4][k % 4] }
    private func b(_ k: Int) -> Float { imp.values[6 + k / 4][k % 4] }
    private func c(_ k: Int) -> Float { imp.values[12 + k / 4][k % 4] }

    private func line(_ i: Int, _ rel: Int, _ y: Float) -> FocusLineState {
        FocusLineState(index: i, rel: rel, cur: rel == 0 ? 1 : 0, scale: 1, y: y, yCenter: y + 17, soak: 0, start: 0,
                       entry: 0, opacityIn: 1, advX: 0, advY: 0, exitOn: false, trackEntry: false, tone: 0, pos: 0)
    }

    private let frame = FocusLyricFrame(winTop: 500, winBottom: 800, row1: 700, lyricX: 28, lyricWidth: 356)
    private let metrics = [FocusLineMetric](repeating: FocusLineMetric(heightDp: 34, widthDp: 300), count: 20)

    func test_should_spreadARingFromTheKey_when_playOrPauseIsTapped() {
        let ix = FocusInkInteractions()
        ix.ripple(100, 700, "play")
        ix.step(0.5, playing: true)
        ix.fill(&imp)
        XCTAssertEqual(2, b(0))
        // the ring's radius: 240 pt/s × 0.5 s; wavelength 46 pt
        XCTAssertEqual(120, a(2), accuracy: 0.5)
        XCTAssertEqual(46, a(3))
        XCTAssertGreaterThan(b(2), 0, "play pushes outward")
        let p = FocusInkInteractions()
        p.ripple(100, 700, "pause")
        p.step(0.5, playing: false)
        p.fill(&imp)
        XCTAssertLessThan(b(2), 0, "pause draws in")
    }

    func test_should_sweepRightForNextAndLeftForPrevious_when_skipping() {
        let ix = FocusInkInteractions()
        ix.ripple(200, 700, "next")
        ix.ripple(200, 700, "prev")
        ix.step(0.25, playing: true)
        ix.fill(&imp)
        XCTAssertEqual(240 * 2.2 * 0.25, a(2), accuracy: 0.5)
        XCTAssertGreaterThan(c(0), 0)
        XCTAssertLessThan(c(4), 0)
    }

    func test_should_dragTheInkWithTheLyrics_when_aLineIsTapped() {
        let ix = FocusInkInteractions()
        let lines = (4...9).map { line($0, $0 - 5, 500 + Float($0 - 4) * 47) }
        ix.seek(lines, metrics, frame, fromIdx: 5, toIdx: 8, settledY: { 547 + Float($0 - 8) * 47 }, reduced: false)
        let glide = ix.seek!
        XCTAssertEqual(FocusInkParams.scrollSec + 0.07 * 2, glide.period, accuracy: 1e-9)
        ix.fill(&imp)
        XCTAssertEqual(1, b(0))
        XCTAssertEqual(118, a(2))
        XCTAssertLessThan(b(1), 0, "forward: the jet goes up")
        XCTAssertGreaterThan(b(2), 0, "forward: the eddy turns clockwise")
        XCTAssertLessThanOrEqual(abs(b(2)), 2.6 * 2 / Float(glide.period + 0.6) + 1e-3)
        let far = FocusInkInteractions()
        far.seek(lines, metrics, frame, fromIdx: 5, toIdx: 19, settledY: { _ in nil }, reduced: false)
        XCTAssertEqual(FocusInteractParams.seekMaxSec, far.seek!.period, accuracy: 1e-9)
    }

    func test_should_glideTheLinesFromWhereTheyWere_when_seeking() {
        let ix = FocusInkInteractions()
        let before = (4...9).map { line($0, $0 - 5, 500 + Float($0 - 4) * 47) }
        ix.seek(before, metrics, frame, fromIdx: 5, toIdx: 7, settledY: { 547 + Float($0 - 7) * 47 }, reduced: false)
        let after = (6...11).map { line($0, $0 - 7, 500 + Float($0 - 6) * 47) }
        let t0 = focusSeekLines(after, ix.seek)
        XCTAssertEqual(before.first { $0.index == 7 }!.y, t0.first { $0.index == 7 }!.y, accuracy: 1e-3)
        XCTAssertGreaterThan(t0.first { $0.index == 11 }!.y, after.first { $0.index == 11 }!.y)
        for _ in 0..<200 { ix.step(1 / 120.0, playing: true) }
        let done = focusSeekLines(after, ix.seek)
        for l in after { XCTAssertEqual(l.y, done.first { $0.index == l.index }!.y, accuracy: 0.5) }
    }

    func test_should_slowThePoolToAQuarter_when_paused() {
        let ix = FocusInkInteractions()
        for _ in 0..<144 { ix.step(1 / 120.0, playing: false) }
        XCTAssertTrue(ix.flowK < 0.3 && ix.flowK > 0.25, "\(ix.flowK)")
        for _ in 0..<600 { ix.step(1 / 120.0, playing: false) }
        XCTAssertEqual(Float(FocusInteractParams.pauseFlow), ix.flowK, accuracy: 1e-3)
        for _ in 0..<600 { ix.step(1 / 120.0, playing: true) }
        XCTAssertEqual(1, ix.flowK, accuracy: 1e-3)
    }

    func test_should_cutWithAFadeInAndMoveNoInk_when_motionIsReduced() {
        let ix = FocusInkInteractions()
        let lines = (4...9).map { line($0, $0 - 5, 500 + Float($0 - 4) * 47) }
        ix.seek(lines, metrics, frame, fromIdx: 5, toIdx: 8, settledY: { _ in 0 }, reduced: true)
        XCTAssertFalse(ix.active)
        XCTAssertNil(ix.seek)
        XCTAssertEqual(0, ix.reducedFade)
        for _ in 0..<42 { ix.step(1 / 120.0, playing: true) }
        XCTAssertEqual(1, ix.reducedFade, accuracy: 1e-6)
    }

    func test_should_keepAtMostSixImpulsesAndLetThemGo_when_tappedOften() {
        let ix = FocusInkInteractions()
        for k in 0..<9 { ix.push(10 * Float(k), 100, total: 24, sg: 70, period: 0.6) }
        XCTAssertEqual(FocusInteractParams.maxImpulses, ix.count)
        for _ in 0..<1500 { ix.step(1 / 120.0, playing: true) }
        XCTAssertFalse(ix.active)
    }
}
