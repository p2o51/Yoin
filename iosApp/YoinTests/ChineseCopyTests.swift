import XCTest
import YoinShared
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

    // MARK: - No new English

    /// The iosApp folder this was built from.
    private let iosApp = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()

    /// Meant to read the same on a Chinese phone. A new name goes here; any other new text goes into the catalogue
    /// with its zh-Hans.
    private let staysEnglish: Set<String> = [
        // Names.
        "Yoin", "Apple Music", "NeoDB", "Plex", "Safari", "Spotify", "Subsonic", "Lyra Sing",
        "Apache License 2.0", "CC0 1.0 Universal", "MIT License", "SIL Open Font License 1.1",
        // Marks, units, and what to type or look for in somebody else's page.
        "E", "Q", "%@ ms", "%@ ms · %@", "AIza…", "gpt-4o-mini / claude-sonnet", "iOS bundle ID",
        // What a sample listener wrote, in demos (Android keeps them too).
        "Bought on a rainy Tuesday in Shimokitazawa.", "Paper moons and late buses", "Sounds like a harbor at 6 a.m.",
        "That piano drop, every single time", "The echo stays after the song is gone", "Late rain against the glass",
        "Late summer, the last light on the water", "Play it right after %@", "Play right after @%@", "Play right after @Har",
        "Blue Rooms • Warm analog tape feel with restrained room reverb.",
    ]

    /// Our own benches, never on a listener's screen.
    private let benches: Set<String> = ["EmblemAwardLab.swift", "GlassLab.swift", "QAProbe.swift", "WavyProgress.swift", "YoinFont.swift"]

    /// The catalogue's keys, as the scanner writes them, and whether each has a zh-Hans.
    private func catalogue(_ path: String) throws -> [String: Bool] {
        let root = try JSONSerialization.jsonObject(with: Data(contentsOf: iosApp.appending(path: path))) as? [String: Any]
        let strings = try XCTUnwrap(root?["strings"] as? [String: [String: Any]])
        return Dictionary(strings.map { key, entry in
            (CopyKeyScanner.plain(key), (entry["localizations"] as? [String: Any])?["zh-Hans"] != nil)
        }, uniquingKeysWith: { $0 || $1 })
    }

    /// A new text key without Chinese fails here.
    func test_should_haveChineseForEveryTextKey_exceptTheNames() throws {
        let tables = try ["Localizable": catalogue("Yoin/Localizable.xcstrings"), "Share": catalogue("YoinShare/Share.xcstrings")]
        var seen = 0, english: Set<String> = [], benchKeys: Set<String> = []
        for folder in ["Yoin", "YoinWidgets", "YoinShare"] {
            let files = try XCTUnwrap(FileManager.default.enumerator(at: iosApp.appending(path: folder), includingPropertiesForKeys: nil))
            for case let file as URL in files where file.pathExtension == "swift" {
                let keys = CopyKeyScanner.keys(in: try String(contentsOf: file, encoding: .utf8))
                if benches.contains(file.lastPathComponent) {
                    benchKeys.formUnion(keys.map(\.text))
                    continue
                }
                seen += keys.count
                for key in keys where tables[key.table]?[CopyKeyScanner.plain(key.text)] != true && !isChinese(key.text) {
                    english.insert(key.text)
                    XCTAssertTrue(staysEnglish.contains(key.text),
                                  "\(file.lastPathComponent): \"\(key.text)\" has no zh-Hans in the \(key.table) catalogue")
                }
            }
        }
        // It did read the source.
        XCTAssertGreaterThan(seen, 1500)
        for (name, table) in tables {
            for (key, hasChinese) in table where !hasChinese && key.replacingOccurrences(of: "%@", with: "").contains(where: \.isLetter) {
                if !benchKeys.contains(key) { english.insert(key) }
                XCTAssertTrue(staysEnglish.contains(key) || benchKeys.contains(key), "\(name).xcstrings: \"\(key)\" has no zh-Hans")
            }
        }
        XCTAssertEqual(staysEnglish.subtracting(english), [], "No longer English, or gone: take them off the list")
    }

    func test_should_readTheKeysAsWritten_when_scanningSource() {
        let source = #"""
        // Text("a comment")
        Text("Hello \(name.isEmpty ? "nobody" : name), \(n) songs")
        Text(verbatim: "left alone")
        Text(on ? "On" : "Off").accessibilityLabel("Switch")
        Text("Saved", tableName: "Share", comment: "why")
        let why = String(localized: "Couldn't \"play\"", comment: "a comment")
        static let title: LocalizedStringResource = "Next Song"
        Button("50% off") { print("not copy") }
        #if DEBUG
        Text("debug only")
        #else
        Text("release")
        #endif
        """#
        XCTAssertEqual(CopyKeyScanner.keys(in: source), Set([
            "Hello %@, %@ songs", "On", "Off", "Switch", "Couldn't \"play\"", "Next Song", "50% off", "release",
        ].map { CopyKeyScanner.Key(text: $0, table: "Localizable") } + [CopyKeyScanner.Key(text: "Saved", table: "Share")]))
        XCTAssertEqual(CopyKeyScanner.plain("%1$@ of %2$lld, 50%%"), "%@ of %@, 50%")
    }

    /// An error's text handed on as a plain String goes past every catalogue.
    func test_should_localizeTheTextOfErrors_thatAreShown() throws {
        // Nobody is shown these: the Inbox says its own sentence, the others go to the log.
        let silentTypes: Set<String> = ["InboxWriteError"]
        let silentFiles: Set<String> = ["SingModelODRProvider.swift", "SingQuadMixer.swift", "NeoDBVoicesService.swift", "ElsewhereLinks.swift"]
        for folder in ["Yoin", "YoinWidgets", "YoinShare"] {
            let files = try XCTUnwrap(FileManager.default.enumerator(at: iosApp.appending(path: folder), includingPropertiesForKeys: nil))
            for case let file as URL in files where file.pathExtension == "swift" && !silentFiles.contains(file.lastPathComponent) {
                let plain = CopyKeyScanner.plainMessages(in: try String(contentsOf: file, encoding: .utf8), except: silentTypes)
                XCTAssertEqual(plain, [], "\(file.lastPathComponent): an error's text isn't in the catalogue")
            }
        }
        let source = #"""
        throw Failure(message: "Plain \(why)")
        throw Failure(message: String(localized: "Fine"))
        throw QuietError(message: "Logged")
        var message: String {
            switch self {
            case .a: return "Returned"
            case .b: text.isEmpty ? "Chosen" : String(localized: "Fine", comment: "Why")
            case .c(let m): m
            }
        }
        var other: String { "Not an error" }
        """#
        XCTAssertEqual(CopyKeyScanner.plainMessages(in: source, except: ["QuietError"]), ["Plain %@", "Returned", "Chosen"])
    }

    func test_should_sayWhyTheAiDidNotAnswer_inPlainChinese() throws {
        let zh = table("Localizable", "zh-Hans")
        func said(_ key: String, _ name: String, _ others: String...) throws -> String {
            let args = [name] + others
            return YoinAlbumAbout.shared.tightenCjkSpaces(text: String(format: try XCTUnwrap(zh[key]), arguments: args))
        }
        let qwen = try XCTUnwrap(zh["ai.provider.qwen"])
        XCTAssertEqual(try said("%@ couldn't answer. Try again.", qwen), "千问没能回答，再试一次")
        XCTAssertEqual(try said("%@ timed out", qwen), "千问响应超时")
        XCTAssertEqual(try said("%@ error (%@): %@", "Gemini API", "403", "Permission denied"), "Gemini API 出错（403）：Permission denied")
        XCTAssertEqual(try said("%@ error: %@", try XCTUnwrap(zh["Doubao"]), "Daily limit"), "豆包出错：Daily limit")
        // The Sing model's download: our own errors in a sentence, the system's as the system says them.
        XCTAssertEqual(SingModelLabsController.said(SingModelODRProvider.ODRError.timedOut(tag: "t", seconds: 45)), loc("the download timed out"))
        XCTAssertEqual(SingModelLabsController.said(NSError(domain: "SingZipExtractor", code: 2)), loc("the model file can't be used"))
        XCTAssertEqual(SingModelLabsController.said(URLError(.notConnectedToInternet)), URLError(.notConnectedToInternet).localizedDescription)
    }

    // MARK: - Said by other parts

    private func chinese() throws -> Bundle {
        try XCTUnwrap(Bundle(path: try XCTUnwrap(Bundle.main.path(forResource: "zh-Hans", ofType: "lproj"))))
    }

    /// Every sentence the shared sync core can hand to the screen, read from its source.
    func test_should_sayTheSyncCoresSentencesInChinese() throws {
        let file = iosApp.deletingLastPathComponent().appending(path: "shared/src/commonMain/kotlin/com/gpo/yoin/shared/sync/CloudSyncCore.kt")
        let source = try String(contentsOf: file, encoding: .utf8).split(separator: "\n")
            .filter { !["//", "*", "/*"].contains(where: $0.trimmingCharacters(in: .whitespaces).hasPrefix) }.joined(separator: "\n")
        let literal = try NSRegularExpression(pattern: #""((?:[^"\\$\n]|\$\{[^}]*\}|\$\w+)*)""#)
        // A name, and the reason inside an Unauthorized error, which the core says in its own words.
        let leftOut = ["Google Drive", "Token belongs to a different Google account"]
        let zh = try chinese()
        var checked = 0
        for match in literal.matches(in: source, range: NSRange(source.startIndex..., in: source)) {
            let raw = String(source[try XCTUnwrap(Range(match.range(at: 1), in: source))])
                .replacingOccurrences(of: #"\$\{[^}]*\}|\$\w+"#, with: "X7", options: .regularExpression)
            guard raw.first?.isUppercase == true || raw.hasPrefix("iCloud"), raw.split(separator: " ").count > 1, !leftOut.contains(raw) else { continue }
            checked += 1
            XCTAssertTrue(isChinese(CloudSyncTexts.said(raw, in: zh)), raw)
        }
        XCTAssertGreaterThan(checked, 50)
        XCTAssertEqual(CloudSyncTexts.said("iCloud error (503).", in: zh), "iCloud 出错（503）。")
        XCTAssertEqual(CloudSyncTexts.said("Couldn't read 3 sync file(s) in Drive yet; this device stays read-only.", in: zh),
                       "暂时无法读取 Drive 中的 3 个同步文件，此设备保持只读。")
        // English as the core says it; anyone else's words untouched.
        let en = try XCTUnwrap(Bundle(path: try XCTUnwrap(Bundle.main.path(forResource: "en", ofType: "lproj"))))
        XCTAssertEqual(CloudSyncTexts.said("iCloud error (503).", in: en), "iCloud error (503).")
        XCTAssertEqual(CloudSyncTexts.said("The request timed out.", in: zh), "The request timed out.")
    }

    /// The share card's service by its name on a Chinese phone (Android open_in_service_*).
    func test_should_nameTheSharedLinksServiceInChinese() throws {
        for bundle in try bundles() where bundle.path(forResource: "Share", ofType: "strings", inDirectory: nil, forLocalization: "zh-Hans") != nil {
            let zh = table("Share", "zh-Hans", in: bundle)
            let names = ["https://y.qq.com/n/ryqq/songDetail/1", "https://music.163.com/song?id=1"].map { zh[OpenInInbox.glance($0)?.service ?? ""] }
            XCTAssertEqual(names, ["QQ 音乐", "网易云音乐"], bundle.bundleURL.lastPathComponent)
        }
    }

    /// Siri takes a phrase only with the app's name in it, once.
    func test_should_giveSiriChinesePhrases_eachWithTheAppsName() throws {
        let root = try JSONSerialization.jsonObject(with: Data(contentsOf: iosApp.appending(path: "Yoin/App/AppShortcuts.xcstrings"))) as? [String: Any]
        let strings = try XCTUnwrap(root?["strings"] as? [String: [String: Any]])
        XCTAssertEqual(strings.count, YoinShortcutsProvider.appShortcuts.count)
        for (key, entry) in strings {
            for language in ["en", "zh-Hans"] {
                let set = ((entry["localizations"] as? [String: Any])?[language] as? [String: Any])?["stringSet"] as? [String: Any]
                let phrases = try XCTUnwrap(set?["values"] as? [String], "\(key): no \(language)")
                XCTAssertFalse(phrases.isEmpty)
                for phrase in phrases {
                    XCTAssertEqual(phrase.components(separatedBy: "${applicationName}").count, 2, phrase)
                    if language == "zh-Hans" { XCTAssertTrue(isChinese(phrase), phrase) }
                }
            }
        }
    }
}
