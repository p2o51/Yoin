import UIKit
import XCTest
@testable import Yoin

/// Android FocusCoverMatteTest and FocusCoverCutTest: covers printed with white or black bars show the picture inside
/// them (and every other cover is left alone), and where a wide layout's dissolving right edge stands.
final class FocusCoverMatteTests: XCTestCase {
    private let size = 600

    private func pixels(_ image: CGImage) -> [UInt32] {
        var bytes = [UInt8](repeating: 0, count: size * size * 4)
        let ctx = CGContext(data: &bytes, width: size, height: size, bitsPerComponent: 8, bytesPerRow: size * 4,
                            space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
        ctx.interpolationQuality = .none
        ctx.draw(image, in: CGRect(x: 0, y: 0, width: size, height: size))
        return (0..<(size * size)).map {
            0xFF00_0000 | UInt32(bytes[$0 * 4]) << 16 | UInt32(bytes[$0 * 4 + 1]) << 8 | UInt32(bytes[$0 * 4 + 2])
        }
    }

    /// Drawn art through a real JPEG (quality `q`; nil: as drawn).
    private func cover(_ q: CGFloat? = 0.8, _ draw: (CGContext) -> Void) -> [UInt32] {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        format.preferredRange = .standard
        let image = UIGraphicsImageRenderer(size: CGSize(width: size, height: size), format: format).image { draw($0.cgContext) }
        guard let q, let data = image.jpegData(compressionQuality: q) else { return pixels(image.cgImage!) }
        return pixels(UIImage(data: data)!.cgImage!)
    }

    private func fill(_ ctx: CGContext, _ c: (Int, Int, Int), _ r: CGRect? = nil) {
        ctx.setFillColor(CGColor(srgbRed: CGFloat(c.0) / 255, green: CGFloat(c.1) / 255, blue: CGFloat(c.2) / 255, alpha: 1))
        ctx.fill(r ?? CGRect(x: 0, y: 0, width: size, height: size))
    }

    private func oval(_ ctx: CGContext, _ c: (Int, Int, Int), _ r: CGRect) {
        ctx.setFillColor(CGColor(srgbRed: CGFloat(c.0) / 255, green: CGFloat(c.1) / 255, blue: CGFloat(c.2) / 255, alpha: 1))
        ctx.fillEllipse(in: r)
    }

    /// A harbour at dusk: a gradient, a pale moon, dark hills.
    private func picture(_ ctx: CGContext, _ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ h: CGFloat) {
        ctx.saveGState()
        ctx.clip(to: CGRect(x: x, y: y, width: w, height: h))
        let colours = [CGColor(srgbRed: 214 / 255, green: 92 / 255, blue: 60 / 255, alpha: 1),
                       CGColor(srgbRed: 40 / 255, green: 52 / 255, blue: 110 / 255, alpha: 1)] as CFArray
        ctx.drawLinearGradient(CGGradient(colorsSpace: CGColorSpace(name: CGColorSpace.sRGB), colors: colours, locations: nil)!,
                               start: CGPoint(x: x, y: y), end: CGPoint(x: x, y: y + h), options: [])
        oval(ctx, (250, 244, 232), CGRect(x: x + w * 0.55, y: y + h * 0.2, width: w * 0.16, height: w * 0.16))
        oval(ctx, (28, 34, 60), CGRect(x: x + w * 0.05, y: y + h * 0.75, width: w * 0.7, height: h * 0.5))
        ctx.restoreGState()
    }

    private func framed(_ bar: (Int, Int, Int), _ l: CGFloat, _ t: CGFloat, _ r: CGFloat, _ b: CGFloat, _ q: CGFloat? = 0.8) -> [UInt32] {
        let s = CGFloat(size)
        return cover(q) { c in
            fill(c, bar)
            picture(c, l * s, t * s, (1 - l - r) * s, (1 - t - b) * s)
        }
    }

    private let white = (255, 255, 255), black = (0, 0, 0)
    private func read(_ px: [UInt32]) -> FocusCoverMatte { focusCoverMatte(px, size, size) }

    private func assertBars(_ m: FocusCoverMatte, _ l: Float, _ t: Float, _ r: Float, _ b: Float, line: UInt = #line) {
        // never short of the bar (a sliver of white), at most a few pixels into the picture
        for (got, want) in [(m.left, l), (m.top, t), (m.right, r), (m.bottom, b)] {
            if want == 0 { XCTAssertEqual(0, got, "\(m)", line: line) } else {
                XCTAssertTrue(got >= want && got <= want + 0.018, "\(m): \(got) for \(want)", line: line)
            }
        }
    }

    func test_should_findThinWhiteBars_onAllFourSides() {
        for q: CGFloat? in [nil, 0.95, 0.8, 0.6] {
            let m = read(framed(white, 0.02, 0.02, 0.02, 0.02, q))
            assertBars(m, 0.02, 0.02, 0.02, 0.02)
            XCTAssertFalse(m.wide)
        }
    }

    func test_should_findWideBars_andStandInsideThem() {
        let m = read(framed(white, 0.12, 0.12, 0.12, 0.12))
        assertBars(m, 0.12, 0.12, 0.12, 0.12)
        XCTAssertTrue(m.wide)
        XCTAssertEqual(m.picture, m.window)
    }

    func test_should_findBars_onTwoSidesOnly() {
        for d: CGFloat in [0.03, 0.125, 0.22] { assertBars(read(framed(black, 0, d, 0, d)), 0, Float(d), 0, Float(d)) }
        for d: CGFloat in [0.03, 0.15, 0.25] { assertBars(read(framed((250, 249, 246), d, 0, d, 0)), Float(d), 0, Float(d), 0) }
    }

    func test_should_takeUnevenBars_when_roughlyAlikeOrAWholeFrame() {
        assertBars(read(framed(white, 0.10, 0, 0.12, 0)), 0.10, 0, 0.12, 0)
        // an instant print: its foot is deeper
        assertBars(read(framed(white, 0.05, 0.05, 0.05, 0.16)), 0.05, 0.05, 0.05, 0.16)
    }

    private func softened(_ sharp: [UInt32]) -> [UInt32] {
        (0..<(size * size)).map { i in
            let x = i % size, y = i / size
            func ch(_ s: UInt32) -> UInt32 {
                var sum: UInt32 = 0
                for dy in -1...1 { for dx in -1...1 {
                    sum += sharp[min(max(y + dy, 0), size - 1) * size + min(max(x + dx, 0), size - 1)] >> s & 0xFF
                } }
                return sum / 9
            }
            return 0xFF00_0000 | ch(16) << 16 | ch(8) << 8 | ch(0)
        }
    }

    func test_should_takeASoftEdgeWithTheBar() {
        assertBars(read(softened(framed(white, 0.0407, 0.0407, 0.0407, 0.0407, nil))), 0.0407, 0.0407, 0.0407, 0.0407)
    }

    func test_should_leaveNoTraceOfTheBar_when_theCoverWasScaledUp() {
        let n = 1600
        let small = softened(framed(white, 0.14, 0, 0.14, 0, nil))
        let big = focusBilinearResample(small, size, size, 0, 0, Float(size), Float(size), n, n)
        let x = Int(focusCoverMatte(big, n, n).left * Float(n))
        for y in [n / 8, n / 3] {
            for s: UInt32 in [16, 8, 0] {
                XCTAssertEqual(Float(big[y * n + x + 6] >> s & 0xFF), Float(big[y * n + x] >> s & 0xFF), accuracy: 4, "row \(y)")
            }
        }
    }

    private func assertLeftAlone(_ name: String, _ px: [UInt32], line: UInt = #line) {
        XCTAssertEqual(read(px), .none, name, line: line)
    }

    func test_should_leaveACoverAlone_when_nothingFramesIt() {
        assertLeftAlone("borderless", cover { picture($0, 0, 0, 600, 600) })
        assertLeftAlone("solid white", cover { fill($0, white) })
        assertLeftAlone("solid black", cover { fill($0, black) })
        assertLeftAlone("one light side", framed(white, 0.12, 0, 0, 0))
        assertLeftAlone("one light top", framed(white, 0, 0.15, 0, 0))
        assertLeftAlone("sides that differ", framed(white, 0.08, 0, 0.24, 0))
        assertLeftAlone("white over, black under", cover {
            fill($0, white)
            fill($0, black, CGRect(x: 0, y: 500, width: 600, height: 100))
            picture($0, 0, 100, 600, 400)
        })
        assertLeftAlone("a coloured frame is the design", framed((196, 30, 40), 0.08, 0.08, 0.08, 0.08))
    }

    func test_should_leaveACoverAlone_when_itsPaperIsTheBarsColour() {
        assertLeftAlone("a drawing on white", cover {
            fill($0, white)
            oval($0, (200, 40, 40), CGRect(x: 180, y: 180, width: 240, height: 240))
            fill($0, black, CGRect(x: 80, y: 60, width: 300, height: 26))
        })
        assertLeftAlone("a white sheet with a ruled line", cover {
            fill($0, white)
            $0.setStrokeColor(CGColor(srgbRed: 0, green: 0, blue: 0, alpha: 1))
            $0.setLineWidth(4)
            $0.stroke(CGRect(x: 36, y: 36, width: 528, height: 528))
            oval($0, black, CGRect(x: 260, y: 260, width: 80, height: 80))
        })
        assertLeftAlone("words across black", cover {
            fill($0, black)
            fill($0, (230, 200, 60), CGRect(x: 40, y: 270, width: 520, height: 60))
        })
        // a square plate in the middle of a white cover: the white is the design
        assertLeftAlone("a plate on white", framed(white, 0.25, 0.25, 0.25, 0.25))
    }

    func test_should_readThePictureOnly_when_thePaletteIsTaken() {
        func inked(_ px: [UInt32], _ m: FocusCoverMatte) -> FocusInkPalette {
            let w = m.window
            let x = Int(w[0] * Float(size)), y = Int(w[1] * Float(size)), n = Int(w[2] * Float(size))
            let inside = (0..<(n * n)).map { px[(y + $0 / n) * size + x + $0 % n] }
            return focusCoverInk(FocusInkSource.from(pixels: inside, width: n, height: n)!)
        }
        let bare = inked(cover { picture($0, 0, 0, 600, 600) }, .none)
        let bars = framed(white, 0.12, 0.12, 0.12, 0.12)
        let read = inked(bars, read(bars)), naive = inked(bars, .none)
        func far(_ a: FocusRgb, _ b: FocusRgb) -> Double { (0..<3).reduce(0) { $0 + abs(a[$1] - b[$1]) } }
        XCTAssertLessThan(far(bare.paper, read.paper), 0.12)
        XCTAssertGreaterThan(far(bare.paper, naive.paper), 0.5, "(the white used to be the paper)")
    }

    func test_should_paintTheBarsOver_when_theBlurredCopiesAreMade() {
        let px = framed(white, 0.12, 0.03, 0.12, 0.03)
        let filled = focusMatteFilled(px, size, size, read(px))
        let rim = (0..<size).flatMap { [$0, (size - 1) * size + $0, $0 * size, $0 * size + size - 1] }
        XCTAssertFalse(rim.contains { i in [16, 8, 0].allSatisfy { filled[i] >> UInt32($0) & 0xFF > 225 } })
        XCTAssertEqual(px[300 * size + 300], filled[300 * size + 300])
    }

    private let zero: [Float] = [0, 0, 0, 0]

    func test_should_keepAPlainCoverExactlyAsItWas() {
        for k: Float in [0, 0.37, 1] { XCTAssertEqual(focusMatteSampling(.none, zero, k), [0, 0, 1, 1, 0, 0, 1, 1]) }
        XCTAssertEqual(focusMatteRect([0, 20, 400, 400], zero, 1), [0, 20, 400, 400])
        let layout = FocusInkLayout.phone(411, 914)
        XCTAssertEqual(layout, layout.withMatte(zero, 1, 0.4))
    }

    /// Where the screen shows the cover's point (`u`, `v`), for the rect and the sampling of one frame.
    private func onScreen(_ u: Float, _ v: Float, _ m: FocusCoverMatte, _ inset: [Float], _ k: Float) -> (x: Float, y: Float) {
        let r = focusMatteRect([0, 0, 400, 400], inset, k)
        let s = focusMatteSampling(m, inset, k)
        return (r[0] + (u - s[0]) / s[2] * r[2], r[1] + (v - s[1]) / s[3] * r[3])
    }

    func test_should_easeTheBarsOff_withoutMovingThePictureUnderThem_when_theyAreWide() {
        let m = FocusCoverMatte(left: 0.12, top: 0, right: 0.14, bottom: 0)
        for step in 0...20 {
            let p = onScreen(0.4, 0.7, m, m.inset, Float(step) / 20)
            XCTAssertEqual(160, p.x, accuracy: 0.01)
            XCTAssertEqual(280, p.y, accuracy: 0.01)
        }
        // settled: nothing of the bars is left on the sheet, nor within the sampling's reach
        for (a, b) in zip(focusMatteSampling(m, m.inset, 1), [0.12, 0, 0.74, 1, 0.12, 0, 0.86, 1] as [Float]) {
            XCTAssertEqual(a, b, accuracy: 1e-5)
        }
    }

    func test_should_growThePictureSmoothlyAndEvenly_when_theBarsAreThin() {
        let m = FocusCoverMatte(left: 0.05, top: 0.02, right: 0.05, bottom: 0.02)
        var last = onScreen(0.8, 0.2, m, m.inset, 0)
        XCTAssertEqual(320, last.x, accuracy: 0.01)
        for step in 1...50 {
            let s = focusMatteSampling(m, m.inset, Float(step) / 50)
            XCTAssertEqual(s[2], s[3], accuracy: 1e-5, "undistorted")
            let now = onScreen(0.8, 0.2, m, m.inset, Float(step) / 50)
            XCTAssertLessThan(hypot(now.x - last.x, now.y - last.y), 1.2)
            last = now
        }
        let s = focusMatteSampling(m, m.inset, 1)
        XCTAssertTrue(s[0] >= 0.05 && s[1] >= 0.02 && s[0] + s[2] <= 0.95001 && s[1] + s[3] <= 0.98001)
    }

    func test_should_holdBothCoversInPlace_when_aBorderedOneGivesWayToAPlainOne() {
        let m = FocusCoverMatte(left: 0, top: 0.15, right: 0, bottom: 0.15)
        for step in 0...10 {
            let gliding = m.inset.map { $0 * (1 - Float(step) / 10) }
            for c in [m, .none] {
                let p = onScreen(0.5, 0.3, c, gliding, 1)
                XCTAssertEqual(200, p.x, accuracy: 0.01)
                XCTAssertEqual(120, p.y, accuracy: 0.01)
            }
            // the leaving one never shows its bars again, though the rect opens past them
            for (a, b) in zip(focusMatteSampling(m, gliding, 1)[4...], [0, 0.15, 1, 0.85] as [Float]) { XCTAssertEqual(a, b, accuracy: 1e-5) }
        }
    }

    func test_should_dissolveTheSidesThatDrewIn_andOnlyThose() {
        let phone = FocusInkLayout.phone(411, 914)
        let m = FocusCoverMatte(left: 0.12, top: 0, right: 0.12, bottom: 0)
        let lay = phone.withMatte(m.inset, 1, 0.4)
        XCTAssertEqual(lay.edges, [0.4, 0, 0.4, 1])
        XCTAssertEqual(lay.far, zero)
        // and they come up with the melt, from nothing
        XCTAssertLessThan(phone.withMatte(m.inset, 0.01, 0.4).edges[0], 0.02)
    }

    // MARK: where the right edge stands

    private let band = focusWideBand

    private func assertMostlyClear(_ cut: FocusCoverCut) {
        XCTAssertGreaterThanOrEqual(cut.k - band, focusWideClear - 1e-4)
        XCTAssertLessThanOrEqual(cut.k, 1.0001)
        XCTAssertEqual(1, focusCutAlpha(focusWideClear, cut.k, band), accuracy: 1e-4)
    }

    func test_should_softenOnlyTheOverlapAndKeepFacesClear() {
        XCTAssertEqual(band, focusRightBand(.none, lyricLeft: 720, side: 680, edge: 0.96))
        XCTAssertGreaterThan(focusRightBand(.none, lyricLeft: 520, side: 680, edge: 0.96), 0.30)
        let portrait = FocusCoverSubjects(faces: [FocusFace(cx: 0.75, cy: 0.42, halfW: 0.06)])
        XCTAssertEqual(0.15, focusRightBand(portrait, lyricLeft: 520, side: 680, edge: 0.96), accuracy: 1e-4)
    }

    func test_should_keepTheBandNarrowAtTheEdge_when_nothingIsKnownOfTheCover() {
        let cut = focusCoverCut(.none)
        XCTAssertEqual(focusCutDefault, cut.k, accuracy: 0.006)
        assertMostlyClear(cut)
    }

    func test_should_keepANineInARowGroupClear_exceptTheOuterStrip() {
        let nine = (0..<9).map { FocusFace(cx: 0.06 + Float($0) * 0.11, cy: 0.45, halfW: 0.035) }
        let cut = focusCoverCut(FocusCoverSubjects(faces: nine))
        assertMostlyClear(cut)
        for face in nine.dropLast() { XCTAssertEqual(1, focusCutAlpha(face.cx + face.halfW, cut.k, band), accuracy: 0.02) }
    }

    func test_should_shiftTheBandOffAFaceAtTheEdge_neverWidenIt() {
        let face = FocusFace(cx: 0.86, cy: 0.4, halfW: 0.04)
        let plain = focusCoverCut(.none), cut = focusCoverCut(FocusCoverSubjects(faces: [face]))
        assertMostlyClear(cut)
        XCTAssertGreaterThan(cut.k, plain.k)
        XCTAssertGreaterThan(focusCutAlpha(face.cx + face.halfW, cut.k, band), focusCutAlpha(face.cx + face.halfW, plain.k, band))
    }

    func test_should_readAQuietStretchOfTheCover_fromItsColumnDetail() {
        let argb = (0..<(64 * 64)).map { i -> UInt32 in i % 64 < 32 && (i % 64 + i / 64) % 2 == 0 ? 0xFFFF_FFFF : 0xFF20_2020 }
        let cols = focusColumnDetail(argb, 64, 64)
        XCTAssertEqual(1, cols.reduce(0, +) / Float(cols.count), accuracy: 1e-3)
        XCTAssertGreaterThan(cols.first!, 1.5)
        XCTAssertLessThan(cols.last!, 0.2)
    }
}
