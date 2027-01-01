import XCTest
@testable import Yoin

/// What a Chinese phone reads, whatever language the tests run in: read from the built app's zh-Hans tables.
@MainActor
final class ChineseCopyTests: XCTestCase {
    private func table(_ name: String, _ language: String, in bundle: Bundle = .main) -> [String: String] {
        bundle.path(forResource: name, ofType: "strings", inDirectory: nil, forLocalization: language)
            .flatMap { NSDictionary(contentsOfFile: $0) as? [String: String] } ?? [:]
    }

    private func isChinese(_ text: String) -> Bool {
        text.unicodeScalars.contains { (0x4E00...0x9FFF).contains($0.value) }
    }

    /// The app, its widgets and its share extension.
    private func bundles() throws -> [Bundle] {
        let plugIns = try XCTUnwrap(Bundle.main.builtInPlugInsURL)
        let extensions = try FileManager.default.contentsOfDirectory(at: plugIns, includingPropertiesForKeys: nil)
            .filter { $0.pathExtension == "appex" }.compactMap(Bundle.init(url:))
        XCTAssertGreaterThanOrEqual(extensions.count, 2)
        return [.main] + extensions
    }

    func test_should_askForPermissionInChinese_when_thePhoneIsChinese() throws {
        var checked = 0
        for bundle in try bundles() {
            // The file itself: `infoDictionary` may be localized already.
            let info = try XCTUnwrap(NSDictionary(contentsOf: bundle.bundleURL.appending(path: "Info.plist")) as? [String: Any])
            let (zh, en) = (table("InfoPlist", "zh-Hans", in: bundle), table("InfoPlist", "en", in: bundle))
            for (key, value) in info where key.hasSuffix("UsageDescription") {
                checked += 1
                let name = "\(bundle.bundleURL.lastPathComponent) \(key)"
                XCTAssertTrue(isChinese(zh[key] ?? ""), "\(name) has no zh-Hans in InfoPlist.xcstrings")
                XCTAssertEqual(en[key], value as? String, "\(name): project.yml and InfoPlist.xcstrings differ")
            }
        }
        XCTAssertGreaterThanOrEqual(checked, 5)
    }

    func test_should_nameTheLyricsSourceAsAndroidDoes_when_inChinese() throws {
        let zh = table("Localizable", "zh-Hans")
        let names = try ["QQ Music", "NetEase", "Huawei Music"].map { try XCTUnwrap(zh[$0]) }
        XCTAssertEqual(names, ["QQ 音乐", "网易云", "华为音乐"])
        XCTAssertEqual(["qq", "netease", "huawei"].map(LyricsSource.label),
                       [loc("QQ Music"), loc("NetEase"), loc("Huawei Music")])
        XCTAssertEqual(["lrclib", "plex"].map(LyricsSource.label), ["LRCLIB", "Plex"])

        // Each sentence as Android's own string for that source.
        func said(_ key: String, _ name: String) throws -> String { AiProviderName.copy(try XCTUnwrap(zh[key]), name) }
        XCTAssertEqual(try said("Lyrics applied from %@", names[0]), "已应用来自 QQ 音乐的歌词")
        XCTAssertEqual(try said("Lyrics applied from %@", names[1]), "已应用来自网易云的歌词")
        XCTAssertEqual(try said("Lyrics applied from %@", "LRCLIB"), "已应用来自 LRCLIB 的歌词")
        XCTAssertEqual(try said("Lyrics translated from %@", names[1]), "已使用网易云翻译")
        XCTAssertEqual(try said("%@ translation is available", names[2]), "有可用的华为音乐翻译")
        XCTAssertEqual(try said("Couldn't search %@", names[1]), "无法搜索网易云")
        XCTAssertEqual(LyricsSource.copy(loc("Lyrics applied from %@"), "netease"),
                       AiProviderName.copy(loc("Lyrics applied from %@"), loc("NetEase")))
    }

    /// Words that were English on a Chinese phone.
    func test_should_haveChinese_when_readAloudOrShown() {
        let zh = table("Localizable", "zh-Hans")
        for key in ["Resize columns", "Rating %@", "Track %lld, %@, rated %@", "Note at %@: %@", "Select lines",
                    "Restore AI title", "Google didn't allow Drive access.", "Local File", "Try a song", "tip.key.space"] {
            XCTAssertTrue(isChinese(zh[key] ?? ""), key)
        }
        XCTAssertEqual(MemoryTitles.restoreLabel, loc("Restore AI title"))
    }
}
