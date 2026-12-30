import XCTest
@testable import Yoin

/// Where words and names are on the picture, from the recognizer's lines (Android InboxImageWordsTest).
final class InboxImageWordSpotsTests: XCTestCase {
    private func line(_ text: String, _ left: Int, _ top: Int, _ right: Int, _ bottom: Int, angle: Float? = nil) -> InboxImageLine {
        InboxImageLine(text: text, left: left, top: top, right: right, bottom: bottom, angle: angle)
    }

    private lazy var lines = [
        line("最近在听", 0, 0, 400, 100),
        line("糸 - 中島みゆき", 100, 200, 900, 300),
        line("Night Swim", 100, 400, 700, 500),
        line("by The Meridians", 100, 520, 700, 580),
    ]

    private func box(_ line: InboxImageLine, _ from: Int, _ to: Int) -> TiltedBox {
        ImageWords.spots([line], [ImageTile(index: 0, text: "", start: from, end: to, line: 0)])[0].box
    }

    private func words(_ spans: [ImageSpan], in lines: [InboxImageLine]) -> [String] {
        spans.map { (lines[$0.line].text as NSString).substring(with: NSRange(location: $0.start, length: $0.end - $0.start)) }
    }

    func test_should_lieAlongTheLine_when_thePictureWasTakenAtAnAngle() {
        let c = CGFloat(cos(10 * Double.pi / 180)), s = CGFloat(sin(10 * Double.pi / 180))
        let line = line("最近在听", 100, 100, Int(100 + 400 * c + 40 * s), Int(100 + 400 * s + 40 * c), angle: 10)
        let first = box(line, 0, 1), last = box(line, 3, 4)
        XCTAssertEqual(last.center.y - first.center.y, 300 * s, accuracy: 3, "three letters apart along the line")
        XCTAssertEqual(last.center.x - first.center.x, 300 * c, accuracy: 3)
        XCTAssertEqual(first.tilt, 10)
        let mark = ImageWords.mark(line, ImageSpan(line: 0, start: 0, end: 4))
        let end = CGPoint(x: mark.center.x + 190 * c, y: mark.center.y + 190 * s)
        XCTAssertEqual(mark.distance(end), 0)
        XCTAssertGreaterThan(mark.distance(CGPoint(x: end.x, y: end.y - 60)), 10, "what is right above it isn't on it")
    }

    func test_should_keepWordsApart_when_theyTouch_andFindTheOneUnderTheFinger() {
        let spots = ImageWords.spots([line("晚风电台", 0, 0, 400, 100)],
                                     [ImageTile(index: 0, text: "晚风", start: 0, end: 2, line: 0), ImageTile(index: 1, text: "电台", start: 2, end: 4, line: 0)])
        XCTAssertLessThan(spots[0].box.rect.maxX, spots[1].box.rect.minX)
        XCTAssertEqual(ImageWords.at(spots, CGPoint(x: 100, y: 50), reach: 10)?.text, "晚风")
        XCTAssertEqual(ImageWords.at(spots, CGPoint(x: 405, y: 50), reach: 10)?.text, "电台", "the one beside it")
        XCTAssertNil(ImageWords.at(spots, CGPoint(x: 2_000, y: 2_000), reach: 10))
    }

    func test_should_markTheName_andNoMoreThanIt() {
        XCTAssertEqual(words(ImageWords.nameSpans(lines, at: [1], title: "糸", artist: "中島みゆき"), in: lines), ["糸 - 中島みゆき"])
        XCTAssertEqual(words(ImageWords.nameSpans(lines, at: [2, 3], title: "night swim", artist: "The Meridians"), in: lines), ["Night Swim"])
        let said = [line("今天一直在听 Night Swim，停不下来", 0, 0, 900, 50)]
        XCTAssertEqual(words(ImageWords.nameSpans(said, at: [0], title: "Night Swim", artist: nil), in: said), ["Night Swim"])
        let apart = [line("听 YOASOBI 的《アイドル！》吧", 0, 0, 900, 50)]
        XCTAssertEqual(words(ImageWords.nameSpans(apart, at: [0], title: "アイドル", artist: "YOASOBI"), in: apart), ["YOASOBI", "アイドル！"])
        XCTAssertEqual(words(ImageWords.nameSpans(lines, at: [3], title: "Meridian Song", artist: nil), in: lines), ["by The Meridians"], "read otherwise: its line")
        XCTAssertTrue(ImageWords.nameSpans(lines, at: [], title: "Nowhere", artist: nil).isEmpty, "nothing to go by")
    }

    func test_should_markANameThatGoesOnInTheNextLine() {
        let broken = [line("听到水野ハル的《また明日の駅", 0, 0, 900, 50), line("で》，前奏一出来", 0, 60, 900, 110), line("また明日の駅で - 水野ハル", 0, 300, 700, 350)]
        XCTAssertEqual(words(ImageWords.nameSpans(broken, at: [0, 1], title: "また明日の駅で", artist: nil), in: broken), ["また明日の駅", "で"])
        XCTAssertEqual(words(ImageWords.nameSpans(broken, at: [0, 1, 2], title: "また明日の駅で", artist: "水野ハル"), in: broken),
                       ["また明日の駅", "で", "また明日の駅で - 水野ハル"], "both places")
    }
}
