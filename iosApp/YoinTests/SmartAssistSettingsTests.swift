import XCTest
@testable import Yoin

/// Settings › Smart assist (Android SmartAssistPage / MusicLinksPage, owner 2026-12-02): the rows' summaries, the
/// two-pane routing, the Magic links & sharing switches and friends' apps, the header doodle's marks, and the copy
/// (Android's strings, in English and in Chinese).
@MainActor
final class SmartAssistSettingsTests: XCTestCase {
    private var suite = ""
    private var defaults: UserDefaults!

    override func setUp() {
        super.setUp()
        suite = "SmartAssistSettingsTests.\(UUID().uuidString)"
        defaults = UserDefaults(suiteName: suite)
    }

    override func tearDown() {
        defaults.removePersistentDomain(forName: suite)
        super.tearDown()
    }

    private var zh: Bool { Bundle.main.preferredLocalizations.first?.hasPrefix("zh") == true }

    // MARK: Routing

    func test_should_pickSmartAssistRow_when_aSmartAssistPageIsBesideTheList() {
        XCTAssertEqual(SettingsPane.smartAssist.listRow, .smartAssist)
        XCTAssertEqual(SettingsPane.musicLinks.listRow, .smartAssist,
                       "Magic links & sharing opened from another screen shows Smart assist as the picked row")
        XCTAssertEqual(SettingsPane.appearance.listRow, .appearance)
        XCTAssertEqual(SettingsPane.account("a").listRow, .account("a"))
        XCTAssertEqual(SettingsSplitLayout.reconciled(.smartAssist, old: ["a"], new: []), .smartAssist)
    }

    // MARK: Summaries

    func test_should_countTheAppsThatAreOn_when_linkServicesAreSummarised() {
        let all = OpenInLink.Service.allCases.count
        XCTAssertEqual(all, 9, "Deezer is the ninth")
        XCTAssertEqual(SmartAssistCopy.linkServicesSummary(off: []), zh ? "全部 9 个应用" : "All 9 apps")
        XCTAssertEqual(SmartAssistCopy.linkServicesSummary(off: ["Deezer", "QQMusic"]), zh ? "7/9 个应用" : "7 of 9 apps")
        XCTAssertEqual(SmartAssistCopy.linkServicesSummary(off: ["SomeFutureService"]), zh ? "全部 9 个应用" : "All 9 apps",
                       "a name this build doesn't know turns nothing off")
    }

    func test_should_sayItNeedsAppleIntelligence_when_theModelCantRunHere() {
        let name = loc("Home greeting")
        XCTAssertEqual(SmartAssistCopy.switchSummary(status: .unsupported, name: name, on: true),
                       zh ? "需要 Apple 智能" : "Needs Apple Intelligence")
        XCTAssertEqual(SmartAssistCopy.switchSummary(status: nil, name: name, on: true),
                       zh ? "需要 Apple 智能" : "Needs Apple Intelligence", "not known yet: as Android's null")
        XCTAssertEqual(SmartAssistCopy.switchSummary(status: .available, name: name, on: true),
                       zh ? "首页问候已开启" : "Home greeting on")
        XCTAssertEqual(SmartAssistCopy.switchSummary(status: .notEnabled, name: name, on: false),
                       zh ? "首页问候已关闭" : "Home greeting off")
        XCTAssertTrue(SmartAssistCopy.onDeviceHere(.notReady))
        XCTAssertFalse(SmartAssistCopy.onDeviceHere(.unsupported))
        XCTAssertFalse(SmartAssistCopy.onDeviceHere(nil))
    }

    func test_should_nameTheModelsState_when_onDeviceModelsIsSummarised() {
        XCTAssertEqual(SmartAssistCopy.onDeviceStatus(.available), zh ? "已就绪" : "Ready")
        XCTAssertEqual(SmartAssistCopy.onDeviceStatus(.notReady), zh ? "下载中" : "Downloading")
        XCTAssertEqual(SmartAssistCopy.onDeviceStatus(.unsupported), zh ? "不支持" : "Not supported")
        XCTAssertEqual(SmartAssistCopy.onDeviceStatus(nil), zh ? "检查中" : "Checking")
        XCTAssertEqual(SmartAssistCopy.onDeviceStatus(.notEnabled), zh ? "关" : "Off")
        XCTAssertEqual(SmartAssistCopy.singSummary(.ready(1)), zh ? "唱歌已就绪" : "Sing ready")
        XCTAssertEqual(SmartAssistCopy.singSummary(.notDownloaded), zh ? "唱歌模型未下载" : "Sing not downloaded")
        XCTAssertNil(SmartAssistCopy.singSummary(.checking))
    }

    func test_should_nameTheTierBesideTheService_when_onlineAIIsSummarised() {
        var prefs = AiProviderPrefs()
        prefs.provider = .gemini
        prefs.tier = .best
        XCTAssertEqual(SmartAssistCopy.serviceWithTier(prefs, zh: false), zh ? "Gemini（Best）" : "Gemini (Best)")
        XCTAssertEqual(SmartAssistCopy.serviceWithTier(prefs, zh: true), zh ? "Gemini（最佳）" : "Gemini (最佳)")
        prefs.provider = .custom
        prefs.customModel = "  "
        XCTAssertEqual(SmartAssistCopy.serviceWithTier(prefs, zh: false), "Custom", "no model: the service alone")
        prefs.customModel = "llama-3"
        XCTAssertEqual(SmartAssistCopy.serviceWithTier(prefs, zh: false), zh ? "Custom（llama-3）" : "Custom (llama-3)")
    }

    func test_should_showTheAnswerLanguageInTheAppsLanguage_when_namingIt() {
        XCTAssertEqual(SmartAssistCopy.answerLanguageName("Japanese"), zh ? "日语" : "Japanese")
        XCTAssertEqual(SmartAssistCopy.answerLanguageName("Simplified Chinese"), zh ? "简体中文" : "Simplified Chinese")
        XCTAssertEqual(SmartAssistCopy.answerLanguageName("Klingon"), "Klingon", "a language it doesn't know: as kept")
        for language in GeminiSettings.languages {
            XCTAssertFalse(SmartAssistCopy.answerLanguageName(language).isEmpty)
        }
    }

    // MARK: Magic links & sharing

    func test_should_keepEachAppsSwitch_when_toggledOnMagicLinks() {
        let settings = OpenInSettings(defaults: defaults)
        XCTAssertTrue(OpenInLink.Service.allCases.allSatisfy(settings.isServiceEnabled), "all on by default")
        settings.setServiceEnabled(.deezer, false)
        XCTAssertEqual(SmartAssistCopy.linkServicesSummary(off: OpenInSettings(defaults: defaults).disabledServices),
                       zh ? "8/9 个应用" : "8 of 9 apps")
    }

    func test_should_pickInOrderAndCloseUp_when_friendsAppsAreTapped() {
        let store = FriendsAppsStore(defaults: defaults)
        MagicLinksSettingsPage.toggleFriend(.netEaseMusic, in: store)
        MagicLinksSettingsPage.toggleFriend(.deezer, in: store)
        MagicLinksSettingsPage.toggleFriend(.spotify, in: store)
        XCTAssertEqual(store.friendsApps, [.netEaseMusic, .deezer, .spotify], "the order picked")
        XCTAssertTrue(store.promptSeen, "answered here: the new-feature page won't ask")
        MagicLinksSettingsPage.toggleFriend(.deezer, in: store)
        XCTAssertEqual(store.friendsApps, [.netEaseMusic, .spotify], "let go: the rest close up")
        XCTAssertEqual(FriendsAppsStore(defaults: defaults).friendsApps, [.netEaseMusic, .spotify], "kept across launches")
        XCTAssertEqual(ShareElsewhereServices.order.count, 9, "every service, Deezer included, can be a friend's app")
    }

    func test_should_nameEveryService_when_listedOnMagicLinks() {
        XCTAssertEqual(OpenInLink.Service.deezer.displayName, "Deezer")
        XCTAssertEqual(OpenInLink.Service.qqMusic.displayName, zh ? "QQ 音乐" : "QQ Music")
        XCTAssertEqual(OpenInLink.Service.netEaseMusic.displayName, zh ? "网易云音乐" : "NetEase Cloud Music")
        XCTAssertEqual(Set(OpenInLink.Service.allCases.map(\.displayName)).count, OpenInLink.Service.allCases.count)
    }

    // MARK: Copy

    func test_should_beAndroidsApprovedStrings_when_smartAssistIsShown() {
        XCTAssertEqual(loc("Smart assist"), zh ? "智慧辅助" : "Smart assist")
        XCTAssertEqual(loc("Magic links & sharing"), zh ? "魔法链接与魔法分享" : "Magic links & sharing")
        XCTAssertEqual(loc("While you listen"), zh ? "听歌时" : "While you listen")
        XCTAssertEqual(loc("Models and services"), zh ? "模型与服务" : "Models and services")
        XCTAssertEqual(loc("About and Ask"), zh ? "关于与提问" : "About and Ask")
        XCTAssertEqual(loc("Home and Memories"), zh ? "首页与 Memories" : "Home and Memories")
        XCTAssertEqual(loc("On-device models"), zh ? "本机模型" : "On-device models")
        XCTAssertEqual(loc("Online AI"), zh ? "在线 AI" : "Online AI")
        XCTAssertEqual(loc("A little help while you listen"), zh ? "听歌时，帮你一点小忙" : "A little help while you listen")
        XCTAssertEqual(loc("Translation, About, Magic links and more"), zh ? "歌词翻译、关于、魔法链接等" : "Translation, About, Magic links and more")
        XCTAssertEqual(loc("Supported apps"), zh ? "支持的应用" : "Supported apps")
        XCTAssertEqual(loc("Your friends' music apps"), zh ? "朋友常用的音乐 App" : "Your friends' music apps")
        XCTAssertEqual(loc("When you hold Share, these apps come first, in the order you picked them."),
                       zh ? "长按「分享」时，这些 App 按你选的顺序排在最前面。"
                          : "When you hold Share, these apps come first, in the order you picked them.")
        XCTAssertEqual(AiProviderName.copy(String(localized: "Translation by %@", bundle: .main), "千问"),
                       zh ? "千问翻译" : "Translation by 千问", "the space by a Chinese name dropped, as on Android")
        XCTAssertEqual(AiProviderName.copy(String(localized: "Tap Translate on the lyrics page. %1$@ translates into %2$@", bundle: .main),
                                           "Gemini", SmartAssistCopy.answerLanguageName("Japanese")),
                       zh ? "在歌词页轻点「翻译」，由 Gemini 译成日语" : "Tap Translate on the lyrics page. Gemini translates into Japanese")
    }

    func test_should_sayTheNewPathInTips_when_aTipNamesTheOldAIPage() {
        let tips = Tips.catalog.filter { ["AiServices", "Labs"].contains($0.id) }
        XCTAssertEqual(tips.count, 2)
        for tip in tips {
            XCTAssertTrue(tip.text.contains("Settings › Smart assist"), tip.id)
            XCTAssertTrue(tip.textZhHans.contains("智慧辅助"), tip.id)
            XCTAssertFalse(tip.text.contains("AI features"), tip.id)
            XCTAssertFalse(tip.textZhHans.contains("AI 功能"), tip.id)
        }
    }

    // MARK: Header

    /// The header's marks are Android's resting doodle (SmartAssistHeader.kt): the same draw-in delays, and the
    /// same geometry as its constants.
    func test_should_drawAndroidsRestingDoodle_when_theHeaderShows() throws {
        let url = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("app/src/main/java/com/gpo/yoin/ui/settings/SmartAssistHeader.kt")
        guard let kotlin = try? String(contentsOf: url, encoding: .utf8) else { throw XCTSkip("Android source not found") }
        let order = try XCTUnwrap(kotlin.range(of: "private val DrawOrder = listOf(")).upperBound
        let end = try XCTUnwrap(kotlin[order...].range(of: "\n)")).lowerBound
        let delays = try NSRegularExpression(pattern: #"Part\(([\d_]+)"#)
            .matches(in: String(kotlin[order..<end]), range: NSRange(location: 0, length: kotlin[order..<end].utf16.count))
            .map { m -> Int in
                let s = String(kotlin[order..<end]) as NSString
                return Int(s.substring(with: m.range(at: 1)).replacingOccurrences(of: "_", with: ""))!
            }
        XCTAssertEqual(SmartAssistDoodle.marks.map(\.delayMs), delays)
        for constant in ["Offset(30f, 34f), Offset(142f, 24f), Offset(150f, 138f), Offset(40f, 148f)",
                         "cubics(128f, 140f, 130f, 130f, 134f, 124f, 149f, 121f)",
                         "SparkleCenter = Offset(156f, 20f)", "SparkleRadius = 12f", "DotCenter = Offset(177.5f, 38f)",
                         "NoteCenter = Offset(206f, 122f)", "TranslationWeight = 2.2f", "HeaderMaxWidth: Dp = 340.dp"] {
            XCTAssertTrue(kotlin.contains(constant), constant)
        }
        XCTAssertEqual(SmartAssistDoodle.maxWidth, 340)
        XCTAssertEqual(SmartAssistDoodle.translationWeight, 2.2)
    }
}
