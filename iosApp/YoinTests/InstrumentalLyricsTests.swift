import XCTest
import YoinShared
@testable import Yoin

/// Lyrics that only say the song has no words are no lyrics (owner 2026-12-01, shared core `InstrumentalLyrics`):
/// the shared golden vectors (shared/src/commonTest/resources/golden/instrumental-lyrics.json) through YoinShared,
/// then the parser iOS reads every lyric with.
@MainActor
final class InstrumentalLyricsTests: XCTestCase {

    private static let golden: [String: Any] = {
        let url = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("shared/src/commonTest/resources/golden/instrumental-lyrics.json")
        let data = try! Data(contentsOf: url)
        return try! JSONSerialization.jsonObject(with: data) as! [String: Any]
    }()

    private func vectors(_ section: String) -> [[String: Any]] {
        let v = Self.golden[section] as! [[String: Any]]
        XCTAssertFalse(v.isEmpty, section)
        return v
    }

    func test_should_answerEveryGoldenCase_when_askedWhetherTheLinesAreAPlaceholder() {
        for v in vectors("lines") {
            let lines = v["lines"] as! [String]
            XCTAssertEqual(InstrumentalLyrics.shared.isPlaceholder(lines: lines), v["placeholder"] as! Bool,
                           v["name"] as! String)
        }
    }

    func test_should_answerEveryGoldenPhrase_when_askedWhetherALineIsAPlaceholderPhrase() {
        for v in vectors("phrases") {
            let line = v["line"] as! String
            XCTAssertEqual(InstrumentalLyrics.shared.isPlaceholderPhrase(line: line), v["phrase"] as! Bool, line)
        }
    }

    func test_should_leaveTheGoldenLines_when_eachLrcIsParsed() {
        for v in vectors("lrc") {
            let parsed = LrcParser.shared.parse(raw: v["lrc"] as! String)
            XCTAssertEqual(parsed.lines.map(\.text), v["lines"] as! [String], v["name"] as! String)
            let credits = (parsed.credits?.roles ?? []).map { "\($0.role)|\($0.names)" }
            let expected = (v["credits"] as! [[String: Any]]).map { "\($0["role"] as! String)|\($0["names"] as! String)" }
            XCTAssertEqual(credits, expected, v["name"] as! String)
        }
    }

    /// NetEase's lyric for Ludovico Einaudi's "Nuvole Bianche": no lines (the no-lyrics state), the composer kept.
    func test_should_showNoLyrics_when_neteaseSendsTheInstrumentalPlaceholder() {
        let parsed = LrcParser.shared.parse(raw: "[00:00.000] 作曲 : Ludovico Einaudi\n[99:00.00]纯音乐，请欣赏\n")
        XCTAssertTrue(parsed.lines.isEmpty)
        XCTAssertEqual(parsed.credits?.roles.first?.names, "Ludovico Einaudi")
    }
}
