import AppKit
import Vision
import XCTest
@testable import YoinMacPlayer

/// The Inbox's picture reader (TextReading.swift, YOI-97): one Vision pass that detects the language, so a Chinese line
/// stays Chinese. Forced passes per script, merged, let the Korean pass write "在晴天 - 周杰伦" as "1커 - 몸☆1".
final class TextReadingTests: XCTestCase {
    private let languages = "zh-Hans,zh-Hant,ja-JP,ko-KR,en-US"

    func testSeveralLanguagesAreOnePassThatDetectsTheLanguage() {
        let request = textRequest(["zh-Hans", "zh-Hant", "ja-JP", "ko-KR", "en-US"])
        XCTAssertTrue(request.automaticallyDetectsLanguage)
        XCTAssertFalse(request.usesLanguageCorrection)
        XCTAssertEqual(request.recognitionLevel, .accurate)
        XCTAssertEqual(request.recognitionLanguages, ["zh-Hans", "zh-Hant", "ja-JP", "ko-KR", "en-US"])
        XCTAssertFalse(textRequest(["ko-KR"]).automaticallyDetectsLanguage)
    }

    func testAChineseLineIsReadAsChinese_notAsHangul() throws {
        let path = try picture(lines: ["在晴天 - 周杰伦", "夜曲 - 周杰伦"])
        let text = try read(path)
        XCTAssertFalse(text.contains { ("\u{AC00}"..."\u{D7A3}").contains($0) }, "no Hangul in \(text)")
        XCTAssertTrue(text.contains("周杰伦"), text)
    }

    func testEachScriptKeepsItsOwnLetters() throws {
        let path = try picture(lines: ["晴天 - 周杰伦", "빌려온 고양이", "花火とカセット"])
        let text = try read(path)
        XCTAssertTrue(text.contains("周杰伦"), text)
        XCTAssertTrue(text.contains { ("\u{AC00}"..."\u{D7A3}").contains($0) }, "the Korean line in Hangul: \(text)")
        XCTAssertTrue(text.contains("カセット"), text)
    }

    // MARK: - Helpers

    private func read(_ path: String) throws -> String {
        let raw = try XCTUnwrap(yoin_text_read(path, languages))
        defer { free(raw) }
        let data = Data(String(cString: raw).utf8)
        let json = try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: Any])
        let lines = try XCTUnwrap(json["lines"] as? [[String: Any]])
        return lines.compactMap { $0["text"] as? String }.joined(separator: "\n")
    }

    /// Black text on white, one line per entry, large enough for Vision's accurate recognizer; a PNG in a temp file.
    private func picture(lines: [String]) throws -> String {
        let width = 1200, lineHeight = 110
        let height = lineHeight * lines.count + 80
        let rep = try XCTUnwrap(NSBitmapImageRep(
            bitmapDataPlanes: nil, pixelsWide: width, pixelsHigh: height, bitsPerSample: 8, samplesPerPixel: 4,
            hasAlpha: true, isPlanar: false, colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0
        ))
        NSGraphicsContext.saveGraphicsState()
        NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: rep)
        NSColor.white.setFill()
        NSRect(x: 0, y: 0, width: width, height: height).fill()
        let attributes: [NSAttributedString.Key: Any] = [
            .font: NSFont.systemFont(ofSize: 64),
            .foregroundColor: NSColor.black,
        ]
        for (i, line) in lines.enumerated() {
            let y = height - 40 - lineHeight * (i + 1)
            (line as NSString).draw(at: NSPoint(x: 40, y: y), withAttributes: attributes)
        }
        NSGraphicsContext.restoreGraphicsState()
        let png = try XCTUnwrap(rep.representation(using: .png, properties: [:]))
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("yoin-text-\(UUID().uuidString).png")
        try png.write(to: url)
        addTeardownBlock { try? FileManager.default.removeItem(at: url) }
        return url.path
    }
}
