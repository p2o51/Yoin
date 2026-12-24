import XCTest
@testable import Yoin

/// Android FocusInkUniformsTest, for the Metal contract: the Swift uniform blocks (FocusInkGPUTypes.swift) match
/// FocusInk.metal's structs field for field, every field is a float4 (16-byte stride, no padding), and a frame's
/// uniforms are all finite and land where the passes read them.
final class FocusInkUniformsTests: XCTestCase {
    private struct EvenClock: FocusSongClock {
        var lineCount = 10
        func startSec(_ i: Int) -> Double { Double(i) * 3 }
    }

    private func input(track: FocusTrackChange? = nil) -> FocusInkFrameInput {
        let sample = (0..<1600).map { $0 % 40 < 20 ? UInt32(0xFF2E_8B57) : UInt32(0xFFE0_C060) }
        let source = FocusInkSource(sample40: sample, small32: [UInt32](repeating: 0xFF55_7766, count: 1024),
                                    topLuminance: 0.3)
        let pal = focusInkPalette(source, dark: false)
        let metrics = [FocusLineMetric](repeating: FocusLineMetric(heightDp: 33.5, widthDp: 220), count: 10)
        let frame = FocusLyricFrame(winTop: 495, winBottom: 808, row1: 694, lyricX: 28, lyricWidth: 356)
        let lines = focusLineStates(EvenClock(), metrics, frame, 13.2)
        return FocusInkFrameInput(
            widthDp: 412, heightDp: 915, density: 3, poolPx: 0.35, dark: false,
            fieldTime: 20, spin: 0, poolSeed: SIMD2(1, 2), shown: FocusInkShown(pal),
            lingering: nil, paletteSpread: 2, paletteSeed: 0,
            cover: [0, 0, 412, 412], coverOn: true, coverSizeA: SIMD2(1080, 1080), coverSizeB: SIMD2(1080, 1080),
            edge: FocusEdgeShape.of("x"), coverTopLuminance: 0.3, track: track, trackSeed: 3,
            frame: frame, lines: lines, metrics: metrics,
            slots: { i in
                FocusAtlasSlot(regular: SIMD4(0, Float(i) * 0.1, 1, 0.1), bold: (3...5).contains(i) ? SIMD4(0, 0, 1, 0.2) : nil)
            },
            stirs: focusStirs(lines, metrics, frame, trackOn: false)
        )
    }

    private func finite<T>(_ value: T, _ name: String, file: StaticString = #filePath, line: UInt = #line) {
        for child in Mirror(reflecting: value).children {
            guard let v = child.value as? SIMD4<Float> else { return XCTFail("\(name).\(child.label ?? "?") is not a float4") }
            for k in 0..<4 { XCTAssertTrue(v[k].isFinite, "\(name).\(child.label ?? "?")[\(k)]", file: file, line: line) }
        }
    }

    private func check(_ u: FocusInkUniformSet) {
        finite(u.pool, "pool")
        finite(u.comp, "comp")
        for l in u.lines { finite(l, "line") }
        for v in u.impulses.values { for k in 0..<4 { XCTAssertTrue(v[k].isFinite) } }
        XCTAssertLessThanOrEqual(u.lines.count, focusInkMaxLines)
    }

    /// The field names of `struct name { float4 a, b, …; }` in FocusInk.metal, in order.
    private func metalFields(_ name: String) throws -> [String] {
        let url = URL(fileURLWithPath: #filePath).deletingLastPathComponent()
            .appendingPathComponent("../Yoin/NowPlaying/FocusInk/FocusInk.metal")
        let src = try String(contentsOf: url, encoding: .utf8)
        guard let start = src.range(of: "struct \(name) {"), let end = src.range(of: "};", range: start.upperBound..<src.endIndex)
        else { throw XCTSkip("FocusInk.metal has no struct \(name)") }
        let body = src[start.upperBound..<end.lowerBound]
        return body.split(separator: ";").flatMap { decl -> [String] in
            let d = decl.trimmingCharacters(in: .whitespacesAndNewlines)
            guard d.hasPrefix("float4") else { return [] }
            return d.dropFirst("float4".count).split(separator: ",").map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
        }
    }

    private func labels<T>(_ value: T) -> [String] { Mirror(reflecting: value).children.compactMap(\.label) }

    func test_should_matchTheMetalStructsFieldForField_when_bound() throws {
        let pairs: [(String, [String], Int)] = [
            ("PoolU", labels(FocusInkPoolU()), MemoryLayout<FocusInkPoolU>.stride),
            ("CompU", labels(FocusInkCompU()), MemoryLayout<FocusInkCompU>.stride),
            ("LineU", labels(FocusInkLineU()), MemoryLayout<FocusInkLineU>.stride),
        ]
        for (name, swift, stride) in pairs {
            XCTAssertEqual(try metalFields(name), swift, name)
            XCTAssertEqual(stride, swift.count * 16, "\(name) is packed float4s")
        }
    }

    func test_should_setFiniteUniforms_when_atRest() {
        var u = FocusInkUniformSet()
        let i = input()
        focusInkUniforms(i, into: &u)
        check(u)
        // every line on screen the atlas holds is drawn; at rest none of the entry runs
        XCTAssertEqual(min(i.lines.count, focusInkMaxLines), u.lines.count)
        XCTAssertTrue(i.lines.contains { $0.exitOn })
        XCTAssertEqual(0, u.comp.uEntA.x)
        XCTAssertEqual(u.coverReachPx, u.comp.uCovX)
        XCTAssertEqual(SIMD2<Float>(412 * 3, 915 * 3), SIMD2(u.comp.uScr.x, u.comp.uScr.y))
        XCTAssertEqual(log2(1080 / 1024), u.comp.uCovLod.x, accuracy: 1e-6)
        // the atlas rects pass through normalised; a line without a bold slot has none
        let line3 = i.lines.firstIndex { $0.index == 3 }
        if let line3, line3 < u.lines.count { XCTAssertEqual(SIMD4(0, 0, 1, 0.2), u.lines[line3].uUvB) }
        let line7 = i.lines.firstIndex { $0.index == 7 }
        if let line7, line7 < u.lines.count { XCTAssertEqual(SIMD4<Float>(), u.lines[line7].uUvB) }
        // the pool in its own pixels, the composite in screen pixels
        XCTAssertEqual(412 * 0.35, u.pool.uRes.x, accuracy: 1e-3)
        XCTAssertEqual(412 * 3, u.comp.uCovR.z, accuracy: 1e-3)
    }

    func test_should_setFiniteUniforms_when_aTrackChanges() {
        let tc = FocusTrackChange()
        tc.begin(reducedMotion: false)
        for _ in 0..<20 { tc.step(1 / 30.0) }
        var u = FocusInkUniformSet()
        focusInkUniforms(input(track: tc), into: &u)
        check(u)
        XCTAssertGreaterThan(u.comp.uTr.x, 0)
        XCTAssertGreaterThan(u.pool.uStirK2.x, 0)
    }

    func test_should_setTheEntryAndTheImpulses_when_laidOutWideMidTransition() {
        var i = input()
        i.widthDp = 1280
        i.heightDp = 800
        i.density = 2
        i.dark = true
        i.cover = [0, 0, 600, 600]
        i.poolMix = 0.4
        i.quality = 0
        i.layout = FocusInkLayout.wide(724, 1280, 800)
        i.entry = focusEntry(0.4)
        i.entryFronts = [200, 120]
        i.focusCover = [0, 0, 600, 600]
        i.coverCorner = 20
        i.melt = 0.3
        i.lyricsAlpha = 0.2
        let ix = FocusInkInteractions()
        ix.ripple(300, 600, "play")
        ix.step(0.2, playing: true)
        i.interactions = ix
        var u = FocusInkUniformSet()
        focusInkUniforms(i, into: &u)
        check(u)
        XCTAssertEqual(1, u.comp.uEntA.x)
        XCTAssertEqual(120, u.comp.uEntA.w)
        XCTAssertEqual(0, u.comp.uGran.x)
        XCTAssertEqual(0.4, u.comp.uPoolMix.x)
        XCTAssertEqual(1, u.pool.uAdv.x)
        XCTAssertEqual(2, u.impulses[b: 0].x)
        // the same set again, settled: no entry; the line list is reused
        i.entry = nil
        i.interactions = nil
        focusInkUniforms(i, into: &u)
        XCTAssertEqual(0, u.comp.uEntA.x)
        XCTAssertEqual(0, u.pool.uAdv.x)
        XCTAssertEqual(0, u.impulses[b: 0].x)
    }

    func test_should_endTheInkInPoolPixels_when_aLayoutNamesItsEnd() {
        var i = input()
        var u = FocusInkUniformSet()
        focusInkUniforms(i, into: &u)
        XCTAssertGreaterThan(u.pool.uBleedEnd.x, 412 * 0.35, "a phone's ink has no end on screen")
        i.layout = FocusInkLayout.wide(724, 1280, 800)
        i.layout!.inkEnd = 732
        focusInkUniforms(i, into: &u)
        XCTAssertEqual(732 * 0.35, u.pool.uBleedEnd.x, accuracy: 1e-3)
    }

    func test_should_startTheSpillAtTheCutEdge_when_theCoverIsCutShort() {
        var i = input()
        i.layout = FocusInkLayout.wide(724, 1280, 800)
        i.cover = [0, 0, 600, 600]
        var whole = FocusInkUniformSet(), short = FocusInkUniformSet()
        focusInkUniforms(i, into: &whole)
        i.coverCut = FocusCoverCut(k: 0.9, f: 0.5, bottom: 0.11)
        focusInkUniforms(i, into: &short)
        XCTAssertEqual(whole.pool.uBleed.z - 60 * 0.35, short.pool.uBleed.z, accuracy: 0.05)
        XCTAssertEqual(SIMD2<Float>(0.9, 0.5), SIMD2(short.comp.uSubj.x, short.comp.uSubj.y))
        XCTAssertEqual(0.11, short.comp.uFB.x, accuracy: 1e-6)
        XCTAssertEqual(SIMD2<Float>(1, 1), SIMD2(whole.comp.uSubj.x, whole.comp.uSubj.y))
    }

    func test_should_sampleInsideTheBars_when_aCoverHasThem() {
        var i = input()
        var u = FocusInkUniformSet()
        focusInkUniforms(i, into: &u)
        XCTAssertEqual(SIMD4<Float>(0, 0, 1, 1), u.comp.uCovMapA)
        XCTAssertEqual(SIMD4<Float>(0, 0, 1, 1), u.comp.uCovClipB)
        i.coverMapB = [0, 0.125, 1, 0.75, 0, 0.13, 1, 0.87]
        focusInkUniforms(i, into: &u)
        XCTAssertEqual(SIMD4<Float>(0, 0.125, 1, 0.75), u.comp.uCovMapB)
        XCTAssertEqual(SIMD4<Float>(0, 0.13, 1, 0.87), u.comp.uCovClipB)
    }

    func test_should_groundTheTypeInScreenPixels_when_itStandsOnTheInk() throws {
        var i = input()
        var u = FocusInkUniformSet()
        focusInkUniforms(i, into: &u)
        XCTAssertEqual(0, u.comp.uTextK.x)
        XCTAssertEqual(0, u.comp.uTextBK.x)
        // the line being sung has its box, in pixels
        XCTAssertGreaterThan(u.comp.uSungK.x, 0.5)
        XCTAssertGreaterThan(u.comp.uSung.z, u.comp.uSung.x)
        let text = try XCTUnwrap(focusTextGround(left: 24, top: 700, bottom: 780, width: 200, windowWidth: 412, shown: 0.5,
                                                 ink: [0.1, 0.1, 0.1], aside: [300, 100, 318, 300], asideShown: 1))
        i.textGround = text
        i.melt = 0.5
        focusInkUniforms(i, into: &u)
        XCTAssertEqual(SIMD4(text.left, text.top, text.right, text.bottom) * 3, u.comp.uText)
        XCTAssertEqual(0.25, u.comp.uTextK.x, accuracy: 1e-6)
        XCTAssertEqual(0.5, u.comp.uTextBK.x, accuracy: 1e-6)
        XCTAssertEqual(SIMD4<Float>(900, 300, 954, 900), u.comp.uTextB)
        XCTAssertGreaterThan(u.comp.uTextG.w, 0)
    }

    func test_should_quietenThePapersTexture_when_theCoverIsOneFlatColour() {
        let i = input()
        var u = FocusInkUniformSet()
        focusInkUniforms(i, into: &u)
        let grain = u.comp.uGrain.x, gran = u.comp.uGran.x, rough = u.pool.uRough.x
        i.shown.solid = 1
        i.shown.water = [0.9, 0.2, 0.2]
        focusInkUniforms(i, into: &u)
        let t = focusPaperTexture(1, [0.9, 0.2, 0.2])
        XCTAssertLessThan(t, 0.6)
        let was = focusPaperTexture(0, [0.9, 0.2, 0.2])
        XCTAssertEqual(grain * t / was, u.comp.uGrain.x, accuracy: 1e-6)
        XCTAssertEqual(gran * t * t / was / was, u.comp.uGran.x, accuracy: 1e-6)
        XCTAssertEqual(rough * t / was, u.pool.uRough.x, accuracy: 1e-6)
    }

    func test_should_standOverTheArtist_when_aPhoneHasNoLyrics() {
        XCTAssertEqual(CGRect(x: 24, y: 636, width: 354, height: 56), focusPortraitAbout(24, 700, 402))
        XCTAssertNil(focusPortraitAbout(.nan, 700, 402))
        XCTAssertNil(focusPortraitAbout(24, 60, 402))
        XCTAssertNil(focusPortraitAbout(210, 700, 402))
    }

    func test_should_leaveBehindWhatIsInThePool_when_skippedOnEarly() {
        let old: FocusInks = ([[0, 0, 0]], [0, 0, 0], [0, 0, 0]), new: FocusInks = ([[1, 1, 1]], [1, 1, 1], [1, 1, 1])
        XCTAssertEqual([[0, 0, 0]], focusInksInPool(old, new, -0.15).area)
        XCTAssertEqual([0.25, 0.25, 0.25], focusInksInPool(old, new, 0.25).cum)
        XCTAssertEqual([1, 1, 1], focusInksInPool(old, new, 2).accent)
    }
}
