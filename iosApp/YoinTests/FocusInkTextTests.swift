import XCTest
@testable import Yoin

/// Android FocusInkTextTest + FocusInkTilesTest: Focus v15's lyric wrap (the prototype's `buildAtlas` rules) and the
/// pre-baked paper tiles.
final class FocusInkTextTests: XCTestCase {
    /// 10 pt per character.
    private let mono: FocusTextMeasure = { Float($0.count) * 10 }

    func test_should_wrapAtWords_when_theLineHasSpaces() {
        XCTAssertEqual(["we let the", "lanterns go"], focusWrap("we let the lanterns go", 110, mono))
    }

    func test_should_wrapAtCharacters_when_theLineHasNoSpaces() {
        XCTAssertEqual(["把今天折成", "一张薄纸"], focusWrap("把今天折成一张薄纸", 50, mono))
    }

    func test_should_breakAWordWiderThanTheColumn_when_itCannotFit() {
        XCTAssertEqual(["ab cd", "efghi", "j"], focusWrap("ab cdefghij", 50, mono))
    }

    func test_should_measureTheBlock_when_laidOut() {
        let laid = focusLayoutLines(["one two three", "x"], 80, 27, mono)
        XCTAssertEqual(2, laid[0].rows.count)
        XCTAssertEqual(2 * 27 * Float(FocusInkParams.lineHeight), laid[0].metric.heightDp, accuracy: 1e-4)
        XCTAssertEqual(1, laid[1].rows.count)
        XCTAssertEqual(10, laid[1].metric.widthDp)
    }

    func test_should_holdTheNeighbours_when_choosingAtlasWindows() {
        XCTAssertEqual(3...6, focusBoldWindow(4, 20))
        XCTAssertEqual(0...2, focusBoldWindow(0, 20))
        XCTAssertNil(focusAtlasWindow([], 10))
    }

    func test_should_bakeTriangularGrainAroundMidGrey_when_baked() {
        let t = focusGrainTile()
        XCTAssertEqual(focusGrainTileSize * focusGrainTileSize, t.count)
        let mean = Double(t.reduce(0) { $0 + Int($1) }) / Double(t.count)
        XCTAssertEqual(127.5, mean, accuracy: 4)
    }

    func test_should_repeatTheGranulationWithoutASeam_when_tiled() {
        let t = focusGranTile()
        let n = focusGranTileSize
        XCTAssertEqual(n * n, t.count)
        var inside = 0.0
        var across = 0.0
        for y in 0..<n {
            inside += abs(Double(t[y * n + n / 2]) - Double(t[y * n + n / 2 - 1]))
            across += abs(Double(t[y * n]) - Double(t[y * n + n - 1]))
        }
        XCTAssertLessThan(across, inside * 2.5 + Double(n), "seam \(across) vs \(inside)")
    }
}
