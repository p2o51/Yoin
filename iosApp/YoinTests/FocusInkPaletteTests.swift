import XCTest
@testable import Yoin

/// Android FocusInkPaletteTest: Focus v15's colours against the owner's prototype — the goldens are what
/// yoin-focus-v15.html's `palette()` computed from the very same 40×40 / 32×32 pixels (Fixtures/focusink-palette-golden.txt,
/// copied from Android's app/src/test/resources/focusink/palette-golden.txt).
final class FocusInkPaletteTests: XCTestCase {
    private struct Golden {
        var key: String
        var sample: [UInt32] = []
        var small: [UInt32] = []
        var edge: [Double] = []
        var seed: [Double] = []
        var values: [String: [Double]] = [:]
    }

    private func goldens() throws -> [Golden] {
        let url = Bundle(for: Self.self).url(forResource: "focusink-palette-golden", withExtension: "txt")
            ?? URL(fileURLWithPath: #filePath).deletingLastPathComponent()
            .appendingPathComponent("Fixtures/focusink-palette-golden.txt")
        let text = try String(contentsOf: url, encoding: .utf8)
        var out: [Golden] = []
        for line in text.split(separator: "\n", omittingEmptySubsequences: false) {
            if line.trimmingCharacters(in: .whitespaces).isEmpty || line.hasPrefix("#") { continue }
            let parts = line.split(separator: " ").map(String.init)
            switch parts[0] {
            case "cover": out.append(Golden(key: parts[1]))
            case "sample": out[out.count - 1].sample = parts.dropFirst().map { 0xFF00_0000 | UInt32($0, radix: 16)! }
            case "small": out[out.count - 1].small = parts.dropFirst().map { 0xFF00_0000 | UInt32($0, radix: 16)! }
            case "edge": out[out.count - 1].edge = parts.dropFirst().map { Double($0)! }
            case "seed": out[out.count - 1].seed = parts.dropFirst().map { Double($0)! }
            default: out[out.count - 1].values["\(parts[0]) \(parts[1])"] = parts.dropFirst(2).map { Double($0)! }
            }
        }
        return out
    }

    private func assertClose(_ msg: String, _ expected: [Double]?, _ actual: [Double], _ tol: Double,
                             file: StaticString = #filePath, line: UInt = #line) {
        guard let expected else { return XCTFail("\(msg) missing", file: file, line: line) }
        XCTAssertEqual(expected.count, actual.count, "\(msg) size", file: file, line: line)
        for i in 0..<min(expected.count, actual.count) {
            XCTAssertEqual(expected[i], actual[i], accuracy: tol, "\(msg)[\(i)]", file: file, line: line)
        }
    }

    func test_should_matchThePrototypesPalette_when_givenTheSamePixels() throws {
        let gs = try goldens()
        XCTAssertGreaterThanOrEqual(gs.count, 4)
        for g in gs {
            let source = FocusInkSource(sample40: g.sample, small32: g.small, topLuminance: 0.5)
            for theme in ["light", "dark"] {
                let p = focusInkPalette(source, dark: theme == "dark")
                let tag = "\(g.key)/\(theme)"
                let head = g.values["\(theme) mono"]!
                XCTAssertEqual(head[0] == 1.0, p.mono, "\(tag) mono")
                XCTAssertEqual(head[1], p.primaryHue, accuracy: 1e-6, "\(tag) primary hue")
                XCTAssertEqual(head[2], p.primaryChroma, accuracy: 1e-9, "\(tag) primary chroma")
                assertClose("\(tag) area", g.values["\(theme) area"], p.area.flatMap { $0 }, 1e-6)
                assertClose("\(tag) cum", g.values["\(theme) cum"], p.cum, 1e-9)
                assertClose("\(tag) accent", g.values["\(theme) acc"], p.accent, 1e-6)
                assertClose("\(tag) base", g.values["\(theme) base"], p.base, 1e-6)
                assertClose("\(tag) paper", g.values["\(theme) paper"], p.paper, 1e-6)
                assertClose("\(tag) lyrA", g.values["\(theme) lyrA"], p.lyricActive, 1e-6)
                assertClose("\(tag) lyrR", g.values["\(theme) lyrR"], p.lyricRest, 1e-6)
                assertClose("\(tag) title", g.values["\(theme) title"], p.title, 1e-6)
                assertClose("\(tag) pig", g.values["\(theme) pig"], p.pigment, 1e-6)
                assertClose("\(tag) pigRim", g.values["\(theme) pigRim"], p.pigmentRim, 1e-6)
            }
        }
    }

    func test_should_seedTheEdgeAndThePoolLikeThePrototype_when_keyedByTrack() throws {
        for g in try goldens() {
            let e = FocusEdgeShape.of(g.key)
            let v = FocusInkParams.edgeVar
            XCTAssertEqual(g.edge[0], Double(e.seedX), accuracy: 1e-3)
            XCTAssertEqual(g.edge[1], Double(e.seedY), accuracy: 1e-3)
            XCTAssertEqual(g.edge[2] * v + (1 - v), Double(e.undulation), accuracy: 1e-5)
            XCTAssertEqual((g.edge[3] * v + (1 - v)) * FocusInkParams.edgeTen, Double(e.tendrils), accuracy: 1e-5)
            XCTAssertEqual(g.edge[4] * v + (1 - v), Double(e.depth), accuracy: 1e-5)
            let s = focusPoolSeed(g.key)
            XCTAssertEqual(g.seed[0], Double(s.x), accuracy: 1e-4)
            XCTAssertEqual(g.seed[1], Double(s.y), accuracy: 1e-4)
        }
    }

    func test_should_keepTheLyricsReadable_when_overThePoolsLightnessFloor() throws {
        for g in try goldens() {
            let source = FocusInkSource(sample40: g.sample, small32: g.small, topLuminance: 0.5)
            let light = focusInkPalette(source, dark: false)
            let floorLight = FocusInkColor.lch(FocusInkParams.lmin, 0, 0)
            XCTAssertGreaterThanOrEqual(FocusInkColor.contrastRatio(light.lyricActive, floorLight), 4.5, "\(g.key) light")
            let dark = focusInkPalette(source, dark: true)
            let ceilDark = FocusInkColor.lch(0.44 + (dark.darkMean - 0.30), 0, 0)
            XCTAssertGreaterThanOrEqual(FocusInkColor.contrastRatio(dark.lyricActive, ceilDark), 4.5, "\(g.key) dark")
        }
    }

    func test_should_readAPlainCover_when_built() {
        let white = [UInt32](repeating: 0xFFFF_FFFF, count: 64 * 64)
        let s = FocusInkSource.from(pixels: white, width: 64, height: 64)!
        XCTAssertEqual(0xFFFF_FFFF, s.sample40[0])
        XCTAssertEqual(1, s.topLuminance, accuracy: 1e-4)
        let p = focusInkPalette(s, dark: false)
        XCTAssertTrue(p.mono)
        XCTAssertEqual(4, p.area.count)
    }

    func test_should_roundTripOklab_when_converting() {
        let c: FocusRgb = [0.2, 0.6, 0.9]
        let back = FocusInkColor.labToRgb(FocusInkColor.toLab(c))
        for i in 0...2 { XCTAssertEqual(c[i], back[i], accuracy: 1e-6) }
    }
}
