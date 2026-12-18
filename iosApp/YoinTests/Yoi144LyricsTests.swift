import XCTest
@testable import Yoin

/// YOI-144: Home's lyric card (its height and its quotation marks) and the lyrics following a progress-bar drag.
@MainActor
final class Yoi144LyricsTests: XCTestCase {
    // MARK: Lyric card

    func test_should_dropLoneClosingQuote_when_passageStartsInsideAQuote() {
        XCTAssertEqual(LyricCardText.shown("and you just say, baby,\ndon't think twice\""),
                       "and you just say, baby,\ndon't think twice")
        XCTAssertEqual(LyricCardText.shown("she said “stay\nuntil the light"), "she said stay\nuntil the light")
        XCTAssertEqual(LyricCardText.shown("the light comes in”\nand we're gone"), "the light comes in\nand we're gone")
    }

    func test_should_dropLeadingQuote_when_passageEndsInsideAQuote() {
        XCTAssertEqual(LyricCardText.shown("\"Leave the porch light on,\nI'm walking home"), "Leave the porch light on,\nI'm walking home")
    }

    func test_should_keepPairedQuotesAndApostrophes() {
        let paired = "you said \"forever\"\nand I said “maybe”\n「夜」 isn't over"
        XCTAssertEqual(LyricCardText.shown(paired), paired)
        XCTAssertEqual(LyricCardText.shown("  don't stop  \n"), "don't stop")
        XCTAssertEqual(LyricCardText.shown(nil), "")
    }

    func test_should_holdFourLines_inEveryCard() {
        XCTAssertEqual(LyricCardText.maxLines, 4, "Android LyricHighlightCard: two to four lines")
        XCTAssertEqual(LyricCardText.template.split(separator: "\n").count, LyricCardText.maxLines,
                       "the passage's box is the same four lines on every card")
    }

    // MARK: Scrub follow

    func test_should_giveShareOfActiveLine_when_scrubbingBetweenLines() {
        let times: [Int64] = [3_000, 9_000, 15_000]
        XCTAssertEqual(LyricScrubFollow.fraction(times: times, active: 0, positionMs: 3_000), 0)
        XCTAssertEqual(LyricScrubFollow.fraction(times: times, active: 0, positionMs: 6_000), 0.5)
        XCTAssertEqual(LyricScrubFollow.fraction(times: times, active: 1, positionMs: 14_999)!, 1, accuracy: 0.001)
        XCTAssertNil(LyricScrubFollow.fraction(times: times, active: -1, positionMs: 1_000), "before the first line")
        XCTAssertNil(LyricScrubFollow.fraction(times: times, active: 2, positionMs: 20_000), "the last line")
        XCTAssertEqual(LyricScrubFollow.fraction(times: [3_000, 3_000], active: 0, positionMs: 3_000), 0, "a zero-length line")
    }

    func test_should_moveContinuously_through_lineBoundaries() {
        // The list's lead grows with the finger and the next row reaches the anchor as it lights: the step from the
        // end of one line to the start of the next is the row itself, so the anchored row never jumps.
        let row: CGFloat = 30
        XCTAssertEqual(LyricScrubFollow.lead(nil, row: row), 0)
        XCTAssertEqual(LyricScrubFollow.lead(0.5, row: row), 15)
        XCTAssertEqual(LyricScrubFollow.lead(1.4, row: row), 30, "held to the row")
        XCTAssertEqual(LyricScrubFollow.between(100, 160, fraction: 0.25), 115)
        XCTAssertEqual(LyricScrubFollow.between(100, nil, fraction: 0.25), 100, "no next line")
        XCTAssertEqual(LyricScrubFollow.between(100, 160, fraction: nil), 100)
    }
}
