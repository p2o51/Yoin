import XCTest
@testable import Yoin

/// Android FocusTextGroundTest and FocusLyricGroundTest: dark type never sinks into a dark foot, nor light type into a
/// bright one; the ink's bed and the sung line's ground follow the lines without a jump.
final class FocusTextGroundTests: XCTestCase {
    private let black: FocusRgb = [0.025, 0.035, 0.055]

    private func lum(_ c: FocusRgb) -> Double { FocusInkColor.relativeLuminance(c) }
    private func mix(_ a: FocusRgb, _ b: FocusRgb, _ t: Double) -> FocusRgb { zip(a, b).map { $0 + ($1 - $0) * t } }

    /// The shader's textGround at the middle of the type (its reach at 1), on `under`.
    private func carried(_ under: FocusRgb, _ need: Double, _ ground: FocusRgb, dark: Bool = false) -> FocusRgb {
        func l2(_ c: FocusRgb) -> Double { 0.2126 * c[0] * c[0] + 0.7152 * c[1] * c[1] + 0.0722 * c[2] * c[2] }
        let g = focusGroundLum(need), u = l2(under)
        let t: Double
        if dark {
            let low = g * 0.7
            if u <= low { return under }
            t = (u - g * (1 - 0.3 * pow(low / u, 2.33))) / max(u - l2(ground), 0.001)
        } else {
            let top = g * 1.3
            if u >= top { return under }
            t = (g * (1 + 0.3 * pow(u / top, 4.33)) - u) / max(l2(ground) - u, 0.001)
        }
        let d = min(max(t, 0), 1)
        return (0..<3).map { (under[$0] * under[$0] * (1 - d) + ground[$0] * ground[$0] * d).squareRoot() }
    }

    private func carried(_ under: FocusRgb, paper: FocusRgb, ink: FocusRgb, dark: Bool = false) -> FocusRgb {
        let need = focusTextNeed(ink, dark: dark)
        return carried(under, need, focusTextPaper(paper, need, dark: dark), dark: dark)
    }

    private let feet: [FocusRgb] = {
        let s = stride(from: 0.0, through: 255, by: 51).map { $0 / 255 }
        return s.flatMap { r in s.flatMap { g in s.map { [r, g, $0] } } }
    }()

    func test_should_carryTheFaintestType_onAnyLightPaperAndAnyFoot() {
        for paper in feet where lum(paper) >= 0.18 {
            let ink = mix(mix(black, paper, 0.085), paper, 0.16)
            let need = focusTextNeed(ink, dark: false), ground = focusTextPaper(paper, need, dark: false)
            let least = feet.map { (lum(carried($0, need, ground)) + 0.05) / (lum(ink) + 0.05) }.min()!
            XCTAssertGreaterThanOrEqual(least, 4.5, "paper \(paper)")
        }
    }

    func test_should_carryTheFaintestLightType_onAnyDarkPaperAndAnyFoot() {
        for ink: FocusRgb in [[0.84, 0.82, 0.79], [0.79, 0.82, 0.87]] {
            for paper in feet where lum(paper) < 0.18 {
                let need = focusTextNeed(ink, dark: true), ground = focusTextPaper(paper, need, dark: true)
                let least = feet.map { (lum(ink) + 0.05) / (lum(carried($0, need, ground, dark: true)) + 0.05) }.min()!
                XCTAssertGreaterThanOrEqual(least, 4.5, "paper \(paper)")
            }
        }
    }

    func test_should_leaveAGroundThatCarriesTheTypeAlone_andKeepItsShading() {
        let paper: FocusRgb = [0.92, 0.88, 0.80], ink = mix(mix(black, paper, 0.085), paper, 0.16)
        for foot in [paper, [0.95, 0.78, 0.74], [0.80, 0.84, 0.90], [1, 1, 1]] {
            XCTAssertEqual(foot, carried(foot, paper: paper, ink: ink))
        }
        let night: FocusRgb = [0.12, 0.16, 0.34], light: FocusRgb = [0.84, 0.82, 0.79], navy: FocusRgb = [0.10, 0.12, 0.24]
        XCTAssertEqual(navy, carried(navy, paper: night, ink: light, dark: true))
        var last = 0.0, lastDark = 0.0
        for k in 0...100 {
            let grey = FocusRgb(repeating: Double(k) / 100, count: 3)
            let l = lum(carried(grey, paper: paper, ink: ink)), d = lum(carried(grey, paper: night, ink: light, dark: true))
            XCTAssertGreaterThanOrEqual(l, last - 0.004, "grey \(k)")
            XCTAssertGreaterThanOrEqual(d, lastDark - 0.004, "grey \(k)")
            last = l
            lastDark = d
        }
    }

    func test_should_takeInTheAboutFactsAsTheyShow_andRunOffTheWindow() {
        func at(_ shown: Float, left: Float = 24) -> FocusTextGround {
            focusTextGround(left: left, top: 560, bottom: 617, width: 180, about: (512, 260), aboutShown: shown,
                            windowWidth: 841, shown: 1, ink: black)!
        }
        XCTAssertEqual(560, at(0).top)
        XCTAssertEqual(204, at(0).right)
        XCTAssertEqual(536, at(0.5).top, accuracy: 0.01)
        XCTAssertEqual(512, at(1).top)
        XCTAssertEqual(284, at(1).right)
        XCTAssertTrue(at(1).left < -200 && at(1).bottom > 841, "no end of it at the side it stands at, or at the foot")
        let far = at(1, left: 560)
        XCTAssertEqual(560, far.left)
        XCTAssertGreaterThan(far.right, 1041)
        XCTAssertNil(focusTextGround(left: .nan, top: 560, bottom: 617, width: 180, windowWidth: 841, shown: 1, ink: black))
        XCTAssertNotEqual(at(0), at(0.5))
    }

    func test_should_takeInTheTimesOverTheTitle_whileTheControlsShow() {
        func at(_ shown: Float, _ times: (Float, Float) = (480, 500)) -> FocusTextGround {
            focusTextGround(left: 24, top: 560, bottom: 617, width: 180, about: (512, 260), aboutShown: 1 - shown,
                            windowWidth: 1280, shown: 1, ink: black, times: (times.0, times.1), timesShown: shown)!
        }
        XCTAssertEqual([480, 524], [at(1).top, at(1).right])
        XCTAssertEqual([512, 284], [at(0).top, at(0).right])
        // times under the title are on its ground already: it is only as wide as they are
        XCTAssertEqual([560, 524], [at(1, (640, 500)).top, at(1, (640, 500)).right])
    }

    func test_should_thinOutSooner_whenTheCoverStandsBesideTheTitle() {
        func at(_ beside: Float) -> FocusTextGround {
            focusTextGround(left: 24, top: 740, bottom: 800, width: 300, windowWidth: 1280, shown: 1, ink: black, beside: beside)!
        }
        XCTAssertGreaterThan(150 / at(0).thinning, 400)
        XCTAssertLessThanOrEqual(150 / at(1).thinning, 300)
    }

    func test_should_standUnderTheFactsOwnLetters_notTheWholeStrip() {
        XCTAssertEqual([546, 430, 564, 500], focusSpineInk([533, 8, 44, 512], 70))
        XCTAssertEqual(28, focusSpineInk([533, 8, 44, 512], 900)[1], "one that pans is as long as the strip shows of it")
        let none = focusTextGround(left: 24, top: 740, bottom: 800, width: 300, windowWidth: 701, shown: 1, ink: black, asideShown: 1)!
        XCTAssertEqual(0, none.asideShown)
    }

    func test_should_lightAPaperInItsOwnHue() {
        let ochre: FocusRgb = [0.715, 0.53, 0.261], lit = focusPaperLit(ochre, 0.38)
        XCTAssertEqual(0.38, lum(lit), accuracy: 0.002)
        XCTAssertEqual(ochre[2] / ochre[0], lit[2] / lit[0], accuracy: 1e-6)
        XCTAssertEqual([0.9, 0.86, 0.78], focusPaperLit([0.9, 0.86, 0.78], 0.4))
        XCTAssertEqual(0.6, lum(focusPaperLit([1, 0.5, 0.4], 0.6)), accuracy: 0.002)
    }

    // MARK: the lyrics

    private let frame = FocusLyricFrame(winTop: 442, winBottom: 813, row1: 694, lyricX: 24, lyricWidth: 364, emergeAt: 797, topGone: 430)
    private struct Clock: FocusSongClock {
        let lineCount = 12
        func startSec(_ i: Int) -> Double { Double(i) * 4 }
    }
    private let metrics: [FocusLineMetric] = (0..<12).map {
        let h = Float(FocusInkParams.fsActive * FocusInkParams.lineHeight)
        return FocusLineMetric(heightDp: $0 % 3 == 1 ? 2 * h : h, widthDp: 300)
    }

    func test_should_carryTheCurrentLine_onAnyPaper() {
        for paper in feet {
            let dark = lum(paper) < 0.18
            let ink: FocusRgb = dark ? [1, 0.99, 0.965] : black
            XCTAssertGreaterThanOrEqual(FocusInkColor.contrastRatio(ink, focusSungGround(paper, dark: dark)), 4.5, "\(paper)")
        }
        XCTAssertEqual([0.9, 0.85, 0.8], focusSungGround([0.9, 0.85, 0.8], dark: false))
    }

    func test_should_runTheBedAndTheGroundUnderTheLines_withoutAJump() {
        XCTAssertNil(focusInkBed([], frame))
        var lastBed: [Float]?, lastBox: [Float]?
        for tick in 60...1200 {
            let lines = focusLineStates(Clock(), metrics, frame, Double(tick) / 60)
            let current = lines.first { $0.rel == 0 }!
            let bed = focusInkBed(lines, frame)!, box = focusSungBox(lines, metrics, [], frame)!
            XCTAssertLessThan(bed[0], bed[1])
            if current.cur > 0.99 { XCTAssertLessThanOrEqual(bed[1], current.y, "whole under the current line at \(tick)") }
            for l in lines where l.cur > 0.5 && l.opacityIn > 0.5 {
                XCTAssertTrue(box[1] <= l.y + 1 && box[3] >= l.y + metrics[l.index].heightDp * l.scale - 1, "tick \(tick)")
            }
            if let b = lastBed { XCTAssertLessThan(abs(bed[1] - b[1]), 12, "the bed jumps at \(tick)") }
            if let b = lastBox { XCTAssertTrue(abs(box[1] - b[1]) < 12 && abs(box[3] - b[3]) < 12, "the ground jumps at \(tick)") }
            lastBed = bed
            lastBox = box
        }
        XCTAssertEqual(1, lastBox![4], accuracy: 0.01)
    }

    func test_should_takeTheBedNoFurtherUpTheCover_when_aLineGlidesAway() {
        var a = focusLineStates(Clock(), metrics, frame, 10).first { $0.rel == 0 }!
        a.opacityIn = 1
        var high = a
        high.y = 200
        a.y = 442
        XCTAssertGreaterThan(focusInkBed([high, a], frame)![1], 425)
    }
}
