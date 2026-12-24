import XCTest
@testable import Yoin

/// Android FocusInkTextTest + FocusInkTilesTest: Focus v15's lyric wrap (the prototype's `buildAtlas` rules) and the
/// pre-baked paper tiles.
final class FocusInkTextTests: XCTestCase {
    /// 10 pt per character.
    private let mono: FocusTextMeasure = { Float($0.count) * 10 }

    func test_should_reduceOnlyPortraitPhoneType() {
        XCTAssertEqual(20.8, focusActiveSize(320, portraitPhone: true), accuracy: 0.001)
        XCTAssertEqual(18.2, focusActiveSize(320, portraitPhone: true) * FocusInkParams.fsRest / FocusInkParams.fsActive,
                       accuracy: 0.001)
        XCTAssertEqual(22.4, focusActiveSize(320), accuracy: 0.001)
        XCTAssertEqual(25.6, focusActiveSize(520), accuracy: 0.001)
    }

    func test_should_avoidStrandingAShortFinalWord() {
        XCTAssertEqual(["we turn", "the page"], focusWrap("we turn the page", 140, mono))
    }

    func test_should_evenEveryRow_when_aThreeRowLineStrandsItsLastWord() {
        let rows = focusWrap("I watch it drift beyond the bridge, past the cranes and the sleeping cargo ships", 390, mono)
        XCTAssertEqual(["I watch it drift beyond the", "bridge, past the cranes and", "the sleeping cargo ships"], rows)
    }

    func test_should_keepTheBreakInsideAWord_when_eveningTheRest() {
        XCTAssertEqual(["abcdefghij", "kl mn", "op qr"], focusWrap("abcdefghijkl mn op qr", 100, mono))
    }

    func test_should_avoidStrandingACharacterOrTwo_when_theLineIsChinese() {
        XCTAssertEqual(["我们把黄昏折成小船，", "顺着河流一直漂到看不见的地方"],
                       focusWrap("我们把黄昏折成小船，顺着河流一直漂到看不见的地方", 220, mono))
        // no comma near the middle: as even as it goes
        XCTAssertEqual(["顺着河流一直漂", "到看不见的地方"], focusWrap("顺着河流一直漂到看不见的地方", 120, mono))
        // three rows stay three, none of them short
        let three = focusWrap("我们把黄昏折成小船顺着河流一直漂到看不见的地方", 110, mono)
        XCTAssertEqual(3, three.count)
        XCTAssertTrue(three.allSatisfy { (7...8).contains($0.count) }, "\(three)")
    }

    func test_should_neverStartARowWithClosingPunctuation() {
        let lines = ["慢一点，再慢一点，让这首歌留在桥上。", "他说：「灯火一盏一盏熄灭」，只剩下我们！",
                     "「夜が明けるまで、ずっと歌っていたい」と、彼女は言った。", "ずっとそばにいて、キャンドルのひかりがきえるまで…",
                     "我把OK写在窗上（像从前一样），然后say goodbye。"]
        for line in lines {
            for chars in 5...24 {
                let rows = focusWrap(line, Float(chars) * 10, mono)
                XCTAssertEqual(line.filter { !$0.isWhitespace }, rows.joined().filter { !$0.isWhitespace })
                XCTAssertTrue(rows.dropFirst().allSatisfy { !"，。、！」）…っゃー".contains($0.first!) }, "\(rows)")
                XCTAssertTrue(rows.dropLast().allSatisfy { !"「（".contains($0.last!) }, "\(rows)")
                XCTAssertTrue(rows.allSatisfy { $0.count <= chars }, "\(chars): \(rows)")
            }
        }
    }

    func test_should_evenJapanese_when_itsLastRowIsShort() {
        XCTAssertEqual(["夜が明けるまで、", "ずっと歌っていたい"], focusWrap("夜が明けるまで、ずっと歌っていたい", 150, mono))
    }

    func test_should_keepEnglishWordsWhole_when_theyStandAmongChinese() {
        XCTAssertEqual(["今晚的harbour", "没有灯也没有人"], focusWrap("今晚的harbour没有灯也没有人", 150, mono))
        // with spaces, the phrases between them go together
        XCTAssertEqual(["晚风 paper", "lanterns 再见"], focusWrap("晚风 paper lanterns 再见", 170, mono))
    }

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

    func test_should_buildTheFirstLinesGlyphs_whenTheSongIsStillInItsIntro() {
        XCTAssertEqual(focusReadyWindow([], 10, current: -1), 0...1)
        XCTAssertEqual(focusReadyWindow([], 1, current: -1), 0...0)
        XCTAssertEqual(focusReadyWindow([], 10, current: 9), 9...9)
        XCTAssertNil(focusReadyWindow([], 0, current: -1))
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
