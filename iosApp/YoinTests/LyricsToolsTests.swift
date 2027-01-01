import CoreText
import SwiftUI
import XCTest
import YoinShared
@testable import Yoin

final class LyricsToolsTests: XCTestCase {
    // MARK: Select mode (Android LyricsSelectionTest)

    func test_should_toggleAndRefuseAtCap_when_tappingLines() {
        var pick: Set<Int> = []
        pick = LyricsRules.nextSelection(pick, tapped: 3).selected
        pick = LyricsRules.nextSelection(pick, tapped: 5).selected
        XCTAssertEqual(pick, [3, 5])
        XCTAssertEqual(LyricsRules.nextSelection(pick, tapped: 3).selected, [5])
        let full = Set(0..<15)
        let refused = LyricsRules.nextSelection(full, tapped: 20)
        XCTAssertTrue(refused.hitLimit)
        XCTAssertEqual(refused.selected, full)
        XCTAssertFalse(LyricsRules.nextSelection(full, tapped: 2).hitLimit, "letting go is never refused")
    }

    func test_should_labelPick_when_counting() {
        XCTAssertEqual(LyricsRules.selectionLabel(0), loc("Select lines"))
        XCTAssertEqual(LyricsRules.selectionLabel(2), "2 / 15")
        XCTAssertEqual(LyricsRules.selectionLabel(3, limitNudge: true), "15 / 15")
    }

    func test_should_formatClipboardWithPassagesAndCredit_when_copying() {
        let starts = LyricsRules.passageStarts([1, 2, 6], lineCount: 10)
        XCTAssertEqual(starts, [2])
        let text = LyricsRules.clipboardText(lines: ["a", "b", "c"], translations: [nil, "B", nil],
                                             passageStarts: starts, title: "Song", artist: "Artist")
        XCTAssertEqual(text, "a\nb\nB\n\nc\n\n— Song · Artist")
        XCTAssertEqual(LyricsRules.clipboardText(lines: ["a"], translations: [nil], passageStarts: [],
                                                 title: " ", artist: "x"), "a")
    }

    // MARK: Key row (Android lyricsKeyWidths)

    func test_should_widenPressedKeyFromNeighbours_when_pressed() {
        let rest = LyricsRules.keyWidths(count: 4, key: 52) { _ in 0 }
        XCTAssertEqual(rest, [52, 52, 52, 52])
        let middle = LyricsRules.keyWidths(count: 4, key: 52) { $0 == 1 ? 1 : 0 }
        XCTAssertEqual(middle[1], 52 * 1.15, accuracy: 0.001)
        XCTAssertEqual(middle[0], 52 - 52 * 0.075, accuracy: 0.001)
        XCTAssertEqual(middle[2], 52 - 52 * 0.075, accuracy: 0.001)
        XCTAssertEqual(middle.reduce(0, +), 208, accuracy: 0.001)
        let end = LyricsRules.keyWidths(count: 4, key: 52) { $0 == 3 ? 1 : 0 }
        XCTAssertEqual(end[2], 52 - 52 * 0.15, accuracy: 0.001)
    }

    // MARK: Translation (Android GeminiService / YoinRepository)

    func test_should_parseTaggedTranslations_when_geminiAnswers() {
        let raw = "[L0]你好[/L0]\n[L1] 1. 世界 [/L1]\n[L7]out of range[/L7]"
        XCTAssertEqual(GeminiClient.parseLineTranslations(raw, lineCount: 2), [0: "你好", 1: "世界"])
        XCTAssertEqual(GeminiClient.parseLineTranslations("一\n二", lineCount: 2), [0: "一", 1: "二"])
        XCTAssertEqual(GeminiClient.parseLineTranslations("一", lineCount: 2), [:])
    }

    func test_should_listOnlyWordedLinesWithoutTranslation_when_findingMissingLines() {
        let lines = ["今すぐ会いたいけど", "", "そう手のひら私色", "カバンやポケットの中"]
        XCTAssertEqual(GeminiClient.missingLyricLines(lines, translated: [0: "真想马上见面", 2: " "]), [2, 3])
    }

    func test_should_buildAndroidPrompt_when_translating() {
        let p = GeminiClient.lyricsTranslationPrompt(title: "T", artist: "A", lines: ["x", "y"],
                                                     targetLanguage: "Japanese")
        XCTAssertTrue(p.hasPrefix("Translate these lyric lines into Japanese.\n\nSong: T\nArtist: A\n"))
        XCTAssertTrue(p.hasSuffix("Lines:\n[0] x\n[1] y"))
    }

    func test_should_skipChineseTarget_when_lyricsAlreadyChinese() {
        let zh = ["我把黄昏折成纸灯笼", "让它们漂向海港与天空相接的地方"]
        XCTAssertTrue(LyricsRules.alreadyTargetLanguage(zh, target: "Simplified Chinese"))
        XCTAssertFalse(LyricsRules.alreadyTargetLanguage(zh, target: "English"))
        XCTAssertFalse(LyricsRules.alreadyTargetLanguage(["午後のソーダが好きです", "夏の海岸通り"], target: "Simplified Chinese"))
    }

    // MARK: LRCLIB and the editor

    func test_should_parseLrclib_when_searchingAndFetching() {
        let search = Data(#"[{"id":3204719,"trackName":"Bohemian Rhapsody","artistName":"Queen"},{"name":"no id"}]"#.utf8)
        XCTAssertEqual(LrclibClient.parseSearch(search, fallbackTitle: "q"),
                       [.init(id: "3204719", title: "Bohemian Rhapsody", artist: "Queen")])
        XCTAssertEqual(LrclibClient.parseLyric(Data(#"{"syncedLyrics":"[00:01.00]a","plainLyrics":"a"}"#.utf8)), "[00:01.00]a")
        XCTAssertEqual(LrclibClient.parseLyric(Data(#"{"syncedLyrics":null,"plainLyrics":"a"}"#.utf8)), "a")
        XCTAssertNil(LrclibClient.parseLyric(Data(#"{"syncedLyrics":"","plainLyrics":" "}"#.utf8)))
    }

    func test_should_roundTripLrc_when_editing() {
        let lyrics = LrcParser.shared.parse(raw: "[01:02.50]Hello\n[00:05.00]World")
        let text = LyricsRules.editableText(lyrics)
        XCTAssertEqual(text, "[00:05.00]World\n[01:02.50]Hello")
        XCTAssertEqual(LrcParser.shared.parse(raw: text).lines.map(\.text), ["World", "Hello"])
    }

    @MainActor
    func test_should_keepChosenLyricsAndDropStaleTranslations_when_choosing() throws {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("lyrics-user-\(UUID()).json")
        defer { try? FileManager.default.removeItem(at: url) }
        let store = LyricsUserStore(fileURL: url)
        store.saveTranslations(["x"], key: "subsonic:1", language: "English", lines: ["a"])
        store.choose("[00:01.00]a", for: "subsonic:1")
        let reopened = LyricsUserStore(fileURL: url)
        XCTAssertEqual(reopened.chosen("subsonic:1"), "[00:01.00]a")
        XCTAssertNil(reopened.translations("subsonic:1", language: "English", lines: ["a"]))
        reopened.saveTranslations(["y"], key: "subsonic:1", language: "English", lines: ["a"])
        XCTAssertEqual(LyricsUserStore(fileURL: url).translations("subsonic:1", language: "English", lines: ["a"]), ["y"])
    }

    // MARK: Android lyrics_translation_cache identity (cloud sync)

    @MainActor
    private func tempStore() -> (LyricsUserStore, URL) {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("lyrics-user-\(UUID()).json")
        addTeardownBlock { try? FileManager.default.removeItem(at: url) }
        return (LyricsUserStore(fileURL: url), url)
    }

    func test_should_matchAndroidSourceHash_when_hashingFromSwift() {
        // Android YoinRepository.buildLyricsTranslationSourceHash on the JVM for the same input (UTF-16 lengths).
        XCTAssertEqual(LyricsTranslationIdentity.shared.geminiSourceHash(
            title: "夜に駆ける", artist: "YOASOBI", lines: ["沈むように溶けてゆくように", "Hello 🌙 world", "a:b"]),
                       "7683870ed73d9ab40dd19a98fe5a28a629f7ef22452ef10fb253b285b599a05e")
        XCTAssertEqual(GeminiClient.model, "gemini-3.1-flash-lite", "Android GeminiService.MODEL")
    }

    @MainActor
    func test_should_writeAndroidRows_when_savingGeminiTranslations() {
        let (store, url) = tempStore()
        var changes = 0
        LyricsUserStore.onLocalChange = { changes += 1 }
        defer { LyricsUserStore.onLocalChange = nil }
        let lines = ["沈むように溶けてゆくように", "Hello 🌙 world", "a:b"]
        store.saveGeminiTranslations(["像沉没一样", "", "say \"hi\""], provider: "subsonic", rawId: "s1",
                                     title: "夜に駆ける", artist: "YOASOBI", language: "Simplified Chinese",
                                     model: GeminiClient.model, lines: lines, now: Date(timeIntervalSince1970: 1_793_000_000))

        let row = LyricsUserStore(fileURL: url).paidTranslations.first
        XCTAssertEqual(row, .init(trackProvider: "subsonic", trackRawId: "s1",
                                  sourceHash: "7683870ed73d9ab40dd19a98fe5a28a629f7ef22452ef10fb253b285b599a05e",
                                  targetLanguage: "Simplified Chinese", model: "gemini-3.1-flash-lite",
                                  translationsJson: #"["像沉没一样","","say \"hi\""]"#, cachedAt: 1_793_000_000_000))
        XCTAssertEqual(changes, 1)
        XCTAssertEqual(store.geminiTranslations(provider: "subsonic", rawId: "s1", title: "夜に駆ける", artist: "YOASOBI",
                                                language: "Simplified Chinese", model: GeminiClient.model, lines: lines),
                       ["像沉没一样", "", "say \"hi\""])
        XCTAssertNil(store.geminiTranslations(provider: "subsonic", rawId: "s1", title: "夜に駆ける", artist: "YOASOBI",
                                              language: "Japanese", model: GeminiClient.model, lines: lines))
        // A new text of the song keeps the rows (Android keys them by source hash and never drops them).
        store.choose("[00:01.00]x", for: "subsonic:s1")
        XCTAssertEqual(store.paidTranslations.count, 1)
    }

    @MainActor
    func test_should_moveOldTranslationToAndroidRow_when_itsLinesAreSeenAgain() {
        let (store, url) = tempStore()
        var changes = 0
        LyricsUserStore.onLocalChange = { changes += 1 }
        defer { LyricsUserStore.onLocalChange = nil }
        store.saveTranslations(["一", "二"], key: "subsonic:s1", language: "Japanese", lines: ["one", "two"])

        let got = store.geminiTranslations(provider: "subsonic", rawId: "s1", title: "T", artist: "A",
                                           language: "Japanese", model: GeminiClient.model, lines: ["one", "two"])
        XCTAssertEqual(got, ["一", "二"])
        let reopened = LyricsUserStore(fileURL: url)
        XCTAssertNil(reopened.translations("subsonic:s1", language: "Japanese", lines: ["one", "two"]))
        let row = reopened.paidTranslations.first
        XCTAssertEqual(row?.sourceHash, LyricsTranslationIdentity.shared.sourceHash(title: "T", artist: "A", lines: ["one", "two"]))
        XCTAssertEqual(row?.translationsJson, #"["一","二"]"#)
        XCTAssertEqual(changes, 1)
    }

    @MainActor
    func test_should_readAndSeedLyricsAsAndroidCacheRows_when_syncing() {
        let (store, _) = tempStore()
        store.choose("[00:01.00]typed", for: "subsonic:typed")
        store.choose("[00:01.00]picked", for: "subsonic:picked", source: LyricsSource(provider: "qq", songId: "9"))
        store.saveAuto("[00:01.00]auto", source: LyricsSource(provider: "lrclib", songId: "7"), for: "subsonic:auto",
                       now: Date(timeIntervalSince1970: 1_000))
        XCTAssertEqual(store.cachedLyrics("subsonic:typed")?.lyricsProvider, "manual")
        XCTAssertEqual(store.cachedLyrics("subsonic:picked")?.lyricsProviderSongId, "user|9")
        XCTAssertEqual(store.cachedLyrics("subsonic:auto"),
                       .init(lyricsProvider: "lrclib", lyricsProviderSongId: "7", lrc: "[00:01.00]auto", cachedAt: 1_000_000))

        XCTAssertTrue(store.syncWriteLyrics(.init(lyricsProvider: "netease", lyricsProviderSongId: "user|5",
                                                  lrc: "[00:01.00]n", cachedAt: 2), for: "subsonic:new"))
        XCTAssertEqual(store.chosen("subsonic:new"), "[00:01.00]n")
        XCTAssertEqual(store.chosenSource("subsonic:new"), LyricsSource(provider: "netease", songId: "5"))
        XCTAssertTrue(store.syncWriteLyrics(.init(lyricsProvider: "qq", lyricsProviderSongId: "3",
                                                  lrc: "[00:01.00]q", cachedAt: 2_000), for: "subsonic:auto"))
        XCTAssertEqual(store.cachedLyrics("subsonic:auto")?.lrc, "[00:01.00]q")
    }

    @MainActor
    func test_should_reportOnlyTheUsersLanguageChange_when_saving() {
        let defaults = UserDefaults(suiteName: "lyrics-tools-\(UUID())")!
        let settings = GeminiSettings(keychain: GeminiKeychain(service: "test.\(UUID())"), defaults: defaults)
        var changes = 0
        GeminiSettings.onLocalChange = { changes += 1 }
        defer { GeminiSettings.onLocalChange = nil }
        settings.saveLanguage("Korean")
        settings.saveLanguage("Korean")
        XCTAssertTrue(settings.syncSetLanguage("French"))
        XCTAssertFalse(settings.syncSetLanguage("Klingon"))
        XCTAssertEqual(settings.targetLanguage, "French")
        XCTAssertEqual(changes, 1)
    }

    /// #185: the sung line's centre at 40 % of the window, wherever the lyric page sits.
    @MainActor
    func test_should_seatTheLineAtFortyPercentOfTheScreen() {
        // A full-screen page (top 0, 800 tall in an 800 window): 0.4·800 − 16 = 304 of a 720 band ≈ 0.42.
        XCTAssertEqual(ExpandedLyricsList.screenSeatFraction(windowTop: 0, window: 800, screen: 800), 0.42, accuracy: 0.001)
        // A page starting below the seat keeps a few lines above the row (held at 0.2).
        XCTAssertEqual(ExpandedLyricsList.screenSeatFraction(windowTop: 500, window: 300, screen: 800), 0.2, accuracy: 0.001)
        // One ending above it never sinks past the band's middle.
        XCTAssertEqual(ExpandedLyricsList.screenSeatFraction(windowTop: -400, window: 400, screen: 800), 0.5, accuracy: 0.001)
        // Nothing known: the middle, as before.
        XCTAssertEqual(ExpandedLyricsList.screenSeatFraction(windowTop: 0, window: 400, screen: 0), 0.5, accuracy: 0.001)
    }

    /// The two columns' list (owner 2026-11-28): soft 48 / 96 edges, the seat kept between them, rows with more air.
    @MainActor
    func test_should_seatBetweenTheWideEdges_when_twoColumns() {
        let wide = ExpandedLyricsList.wideEdges
        // 13" landscape: the page 96 below the window's top, 840 tall: (0.4·1032 − 96 − 48) / (840 − 144) ≈ 0.386.
        XCTAssertEqual(ExpandedLyricsList.screenSeatFraction(windowTop: 96, window: 840, screen: 1032, stepped: false,
                                                             edges: wide), 0.386, accuracy: 0.001)
        // A row seated at 0.5 sits mid-band, between the edges.
        let rows = [0: CGRect(x: 0, y: 1000, width: 500, height: 60)]
        let y = ExpandedLyricsList.seatOffset(for: 0, rows: rows, viewport: 840, contentHeight: 3000, seatShare: 0.5,
                                              edges: wide)
        let seatedTop: CGFloat = 48 + (840 - 48 - 96) * 0.5 - 30
        XCTAssertEqual(y, 1000 - seatedTop)
        XCTAssertEqual(ExpandedLyricsList.rowPadding(lineSize: 24), 6)
        XCTAssertEqual(ExpandedLyricsList.rowPadding(lineSize: 37), 9)
        XCTAssertEqual(ExpandedLyricsList.rowPadding(lineSize: 16), 6)
    }

    // MARK: CJK fallback script & CoreText cascade (Bug 3)

    func test_should_preferAppLocalizationOverJapaneseSystemLanguage_when_resolvingAppDefaultScript() {
        // 51's exact device setup: system language ja > zh-Hant-TW > zh-Hans > en,
        // while Yoin's bundle resolves to zh-Hans UI.
        let script = YoinCJKScript.resolvedAppDefault(
            bundleLocalizations: ["zh-Hans"],
            preferredLanguages: ["ja-JP", "zh-Hant-TW", "zh-Hans-CN", "en-US"]
        )
        XCTAssertEqual(script, .simplifiedChinese)

        // English UI falls back to the user's preferred CJK language.
        XCTAssertEqual(
            YoinCJKScript.resolvedAppDefault(
                bundleLocalizations: ["en"],
                preferredLanguages: ["en-US", "ja-JP", "zh-Hans-CN"]
            ),
            .japanese
        )
        XCTAssertEqual(
            YoinCJKScript.resolvedAppDefault(
                bundleLocalizations: ["en"],
                preferredLanguages: ["en-US", "zh-Hant-TW"]
            ),
            .traditionalChinese
        )
    }

    func test_should_detectLyricCJKScriptAccurately_acrossChineseAndJapanese() {
        let jpFirst = ["ja-JP", "zh-Hant-TW", "zh-Hans-CN", "en-US"]
        // Simplified Chinese lyrics (from 51's recording) even under ja-primary system.
        XCTAssertEqual(
            YoinCJKScript.detect(
                forLines: ["我不问 我不吵 我没情绪", "我不知道你为什么离开", "记忆里的画面那么清晰"],
                bundleLocalizations: ["zh-Hans"],
                preferredLanguages: jpFirst
            ),
            .simplifiedChinese
        )
        // Simplified Chinese lyrics even when app UI is English + system primary is Japanese.
        XCTAssertEqual(
            YoinCJKScript.detect(
                forLines: ["我不问 我不吵 我没情绪", "动听的旋律"],
                bundleLocalizations: ["en"],
                preferredLanguages: jpFirst
            ),
            .simplifiedChinese
        )
        // Traditional Chinese title/artist & lyrics.
        XCTAssertEqual(
            YoinCJKScript.detect(
                forLines: ["羅大佑，音樂工廠", "時間都去哪兒了"],
                bundleLocalizations: ["zh-Hans"],
                preferredLanguages: jpFirst
            ),
            .traditionalChinese
        )
        // Japanese lyrics (Kana + Kanji) and pure Katakana artist.
        XCTAssertEqual(
            YoinCJKScript.detect(
                forLines: ["沈むように溶けてゆくように", "二人だけの空が広がる夜に"],
                bundleLocalizations: ["zh-Hans"],
                preferredLanguages: jpFirst
            ),
            .japanese
        )
        XCTAssertEqual(
            YoinCJKScript.detect(
                for: "カーリー・レイ・ジェプセン",
                bundleLocalizations: ["zh-Hans"],
                preferredLanguages: jpFirst
            ),
            .japanese
        )
        // Neutral Hanzi with Chinese app UI stays Simplified Chinese (never leaks to Japanese).
        XCTAssertEqual(
            YoinCJKScript.detect(
                for: "海上花",
                bundleLocalizations: ["zh-Hans"],
                preferredLanguages: jpFirst
            ),
            .simplifiedChinese
        )
        // Chinese lyrics with a single decorative "の" stay Simplified Chinese.
        XCTAssertEqual(
            YoinCJKScript.detect(
                forLines: ["最爱の你", "我不知道为什么记忆这么清晰", "我不问我不吵我没情绪"],
                bundleLocalizations: ["zh-Hans"],
                preferredLanguages: jpFirst
            ),
            .simplifiedChinese
        )
    }

    func test_should_cacheCJKScriptDetection_forShortAndLongInputs() {
        YoinCJKScript.clearDetectCache()
        let jpFirst = ["ja-JP", "zh-Hant-TW", "zh-Hans-CN", "en-US"]
        let before = YoinCJKScript.detectCacheCounts()
        XCTAssertEqual(before.short, 0)
        XCTAssertEqual(before.hanTransform, 0)

        let first = YoinCJKScript.detect(forLines: ["羅大佑，音樂工廠", "時間都去哪兒了"],
                                         bundleLocalizations: ["zh-Hans"], preferredLanguages: jpFirst)
        XCTAssertEqual(first, .traditionalChinese)
        let afterShort = YoinCJKScript.detectCacheCounts()
        XCTAssertEqual(afterShort.short, 1)
        XCTAssertEqual(afterShort.hanTransform, 1)

        // Repeated call hits the short cache with identical output and no new cache entries.
        let second = YoinCJKScript.detect(forLines: ["羅大佑，音樂工廠", "時間都去哪兒了"],
                                          bundleLocalizations: ["zh-Hans"], preferredLanguages: jpFirst)
        XCTAssertEqual(second, .traditionalChinese)
        XCTAssertEqual(YoinCJKScript.detectCacheCounts().short, 1)

        // Long lyric sheet (> 512 UTF-8 bytes) bypasses short cache and hits Han transform cache.
        let longLines = Array(repeating: "我不问 我不吵 我没情绪 记忆里的画面那么清晰", count: 20)
        let longFirst = YoinCJKScript.detect(forLines: longLines, bundleLocalizations: ["en"], preferredLanguages: jpFirst)
        let longSecond = YoinCJKScript.detect(forLines: longLines, bundleLocalizations: ["en"], preferredLanguages: jpFirst)
        XCTAssertEqual(longFirst, .simplifiedChinese)
        XCTAssertEqual(longSecond, .simplifiedChinese)
        XCTAssertEqual(YoinCJKScript.detectCacheCounts().hanTransform, 2)
    }

    func test_should_resolveUniformCJKCascadeFont_forVariableAndStaticGoogleSansFlex() {
        func resolvedFamily(_ font: UIFont, for sample: String) -> String {
            let ct = CTFontCreateForString(font as CTFont, sample as CFString, CFRange(location: 0, length: sample.utf16.count))
            return CTFontCopyPostScriptName(ct) as String
        }

        // Variable rounded font (active lyric line): preserves Google Sans Flex for Latin
        // and maps BOTH shared Hanzi ("我") and Simplified-only ("问") to PingFangSC.
        let varSC = YoinFont.uiFont(size: 24, YoinFont.Axes(weight: 600, round: 100), script: .simplifiedChinese)
        XCTAssertTrue(varSC.familyName.contains("Google Sans"), "got \(varSC.familyName)")
        XCTAssertTrue(resolvedFamily(varSC, for: "A").contains("GoogleSansFlex"), "got \(resolvedFamily(varSC, for: "A"))")
        let varSCWo = resolvedFamily(varSC, for: "我")
        let varSCWen = resolvedFamily(varSC, for: "问")
        XCTAssertTrue(varSCWo.hasPrefix("PingFangSC"), "expected PingFangSC for 我, got \(varSCWo)")
        XCTAssertEqual(varSCWo, varSCWen, "all Simplified Chinese glyphs must resolve to the exact same face")

        // Static font (inactive lyric line / UI text): same guarantee!
        let staticSC = YoinFont.staticUIFont(size: 24, weight: .medium, script: .simplifiedChinese)
        XCTAssertTrue(resolvedFamily(staticSC, for: "A").contains("GoogleSansFlex"))
        let staticSCWo = resolvedFamily(staticSC, for: "我")
        let staticSCWen = resolvedFamily(staticSC, for: "问")
        XCTAssertTrue(staticSCWo.hasPrefix("PingFangSC"), "expected PingFangSC for 我, got \(staticSCWo)")
        XCTAssertEqual(staticSCWo, staticSCWen)

        // Traditional Chinese resolves to PingFangTC.
        let varTC = YoinFont.uiFont(size: 24, YoinFont.Axes(weight: 600, round: 100), script: .traditionalChinese)
        XCTAssertTrue(resolvedFamily(varTC, for: "我").hasPrefix("PingFangTC"))
        XCTAssertTrue(resolvedFamily(varTC, for: "樂").hasPrefix("PingFangTC"))

        // Japanese resolves to HiraginoSans.
        let varJP = YoinFont.uiFont(size: 24, YoinFont.Axes(weight: 600, round: 100), script: .japanese)
        XCTAssertTrue(resolvedFamily(varJP, for: "私").hasPrefix("HiraginoSans"))
        XCTAssertTrue(resolvedFamily(varJP, for: "お").hasPrefix("HiraginoSans"))
    }

    // MARK: Dark mode + Solid Surfaces contrast (Bug 1)

    @MainActor
    func test_should_useOnPrimaryAndOnPrimaryContainer_when_solidSurfacesOrDenseDarkAccent() {
        let lab = GlassLab.shared
        let savedSolid = lab.solidSurfaces
        let savedPreset = lab.preset
        defer {
            lab.solidSurfaces = savedSolid
            lab.apply(savedPreset)
        }

        // Solid Surfaces + Dark mode: opaque M3 primary (Tone 80 light cream) MUST use onPrimary,
        // and opaque primaryContainer (Tone 30 dark) MUST use onPrimaryContainer.
        lab.apply(.world)
        lab.solidSurfaces = true
        XCTAssertTrue(lab.usesAccentOnColor("npFloating", dark: true))
        XCTAssertTrue(lab.usesAccentOnColor("npPills", dark: true))
        XCTAssertTrue(lab.usesAccentOnColor("transportPrimary", dark: true))
        XCTAssertTrue(lab.usesContainerOnColor("npFloating", dark: true))

        // Light mode always uses scheme on* colors regardless of glass preset.
        lab.solidSurfaces = false
        lab.apply(.balanced)
        XCTAssertTrue(lab.usesAccentOnColor("npPills", dark: false))
        XCTAssertTrue(lab.usesContainerOnColor("npFloating", dark: false))

        // Balanced dark translucent glass (tintOpacity 0.55 < 0.75) keeps white ink.
        XCTAssertFalse(lab.usesAccentOnColor("npPills", dark: true))
        XCTAssertFalse(lab.usesContainerOnColor("npFloating", dark: true))
        // Emphasized key (1.5x strength -> dense >= 0.75) uses onPrimary.
        XCTAssertTrue(lab.usesAccentOnColor("npPills", dark: true, strength: 1.5))

        // World dark dense accent (npFloating 0.78 * 1.12 = 0.87 >= 0.75) uses onPrimary.
        lab.apply(.world)
        XCTAssertTrue(lab.usesAccentOnColor("npFloating", dark: true))
        // World dark translucent container still keeps white when not solid.
        XCTAssertFalse(lab.usesContainerOnColor("npFloating", dark: true))

        // Apple HIG (variant == .none) is opaque, so dark uses on* colors.
        lab.apply(.appleHIG)
        XCTAssertTrue(lab.usesAccentOnColor("npPills", dark: true))
        XCTAssertTrue(lab.usesContainerOnColor("npFloating", dark: true))
    }

    // MARK: Translation toggle re-seat (iphone17pro ticket)

    func test_should_reseatActiveLine_when_translationsExpandAboveWhileFollowing() {
        let viewport: CGFloat = 520
        let seatShare: CGFloat = 0.4
        // 30 lines before translation: 44pt each + 4pt spacing, starting at y=48.
        var preRows: [Int: CGRect] = [:]
        for i in 0..<30 {
            preRows[i] = CGRect(x: 0, y: 48 + CGFloat(i) * 48, width: 360, height: 44)
        }
        let preHeight: CGFloat = 48 + 30 * 48 + 144
        let preY = ExpandedLyricsList.seatOffset(for: 25, rows: preRows, viewport: viewport,
                                                 contentHeight: preHeight, seatShare: seatShare)!

        // Translations toggle ON: each line grows by +26pt (70pt tall + 4pt spacing = 74pt stride).
        var postRows: [Int: CGRect] = [:]
        for i in 0..<30 {
            postRows[i] = CGRect(x: 0, y: 48 + CGFloat(i) * 74, width: 360, height: 70)
        }
        let postHeight: CGFloat = 48 + 30 * 74 + 144

        // Without re-seating, keeping preY shoves row 25 completely past the bottom of the 520pt viewport.
        XCTAssertGreaterThan(postRows[25]!.minY - preY, viewport)

        let postY = ExpandedLyricsList.translationReseatOffset(
            follow: true,
            active: 25,
            firstSeat: 0,
            lineCount: 30,
            anchor: ExpandedLyricsList.viewportAnchor(rows: preRows, contentOffsetY: preY),
            rows: postRows,
            viewport: viewport,
            contentHeight: postHeight,
            seatShare: seatShare
        )
        XCTAssertNotNil(postY)
        // Active line 25 is cleanly re-seated inside the clean band [16, 520 - 64].
        let visualTop = postRows[25]!.minY - postY!
        let visualBottom = postRows[25]!.maxY - postY!
        XCTAssertGreaterThanOrEqual(visualTop, ExpandedLyricsList.fadeTop)
        XCTAssertLessThanOrEqual(visualBottom, viewport - ExpandedLyricsList.fadeBottom)
    }

    func test_should_preserveReadingAnchor_when_translationsToggleWhileManualBrowsing() {
        let viewport: CGFloat = 520
        var preRows: [Int: CGRect] = [:]
        for i in 0..<30 {
            preRows[i] = CGRect(x: 0, y: 48 + CGFloat(i) * 48, width: 360, height: 44)
        }
        // User manually scrolled so line 8 (minY=432, maxY=476) is the first visible line past fadeTop (420+16=436).
        let manualY: CGFloat = 420
        let anchor = ExpandedLyricsList.viewportAnchor(rows: preRows, contentOffsetY: manualY)
        XCTAssertEqual(anchor?.row, 8)

        // Translations turn ON: every row grows by +26pt.
        var postRows: [Int: CGRect] = [:]
        for i in 0..<30 {
            postRows[i] = CGRect(x: 0, y: 48 + CGFloat(i) * 74, width: 360, height: 70)
        }
        let postHeight: CGFloat = 48 + 30 * 74 + 144

        let postY = ExpandedLyricsList.translationReseatOffset(
            follow: false,
            active: 25,
            firstSeat: 0,
            lineCount: 30,
            anchor: anchor,
            rows: postRows,
            viewport: viewport,
            contentHeight: postHeight,
            seatShare: 0.4
        )
        XCTAssertNotNil(postY)
        // Line 8 stays at the exact same visual Y in the viewport (does not jump to active line 25).
        XCTAssertEqual(postRows[8]!.minY - postY!, anchor!.visualTop, accuracy: 0.001)
    }
}
