import XCTest

/// YOI-21: the Write pill (Queue · Devices · Write, iPhone and iPad alike) reads 「写笔记」 in Chinese, not 「输入」
/// (the generic `Write` key, which the album scrapbook's track sheet keeps, as Android's detail_scrap_write).
final class NotePillCopyTests: XCTestCase {
    private func catalog() throws -> [String: Any] {
        let url = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("Yoin/Localizable.xcstrings")
        let json = try JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any]
        return try XCTUnwrap(json?["strings"] as? [String: Any])
    }

    private func value(_ entry: [String: Any]?, _ language: String) -> String? {
        let l = (entry?["localizations"] as? [String: Any])?[language] as? [String: Any]
        return (l?["stringUnit"] as? [String: Any])?["value"] as? String
    }

    func test_should_read写笔记_when_theWritePillIsInChinese() throws {
        let pill = try catalog()["np.pill.write"] as? [String: Any]
        XCTAssertEqual(value(pill, "zh-Hans"), "写笔记")
        XCTAssertEqual(value(pill, "en"), "Write")
        // Both the resting pills and the two columns' top-bar key use that key, never the generic `Write`.
        let source = try String(contentsOf: URL(fileURLWithPath: #filePath).deletingLastPathComponent()
            .deletingLastPathComponent().appendingPathComponent("Yoin/NowPlaying/NowPlayingView.swift"), encoding: .utf8)
        XCTAssertEqual(source.components(separatedBy: "String(localized: \"np.pill.write\"").count - 1, 2)
        XCTAssertFalse(source.contains("String(localized: \"Write\")"))
    }
}
