import XCTest
import YoinShared
@testable import Yoin

/// Now Playing's chrome rules (Android PRs #377 / #382 / #383, shared core `NowPlayingChrome`): the shared
/// golden vectors (shared/src/commonTest/resources/golden/now-playing-chrome.json) replayed from Swift through
/// the wrapper iOS lays Now Playing out with (`NPChrome`) — the sections iOS uses: the rating number at rest,
/// the time labels, the tabs in the top bar, the lyrics page's bottom row and the spine's two lines.
@MainActor
final class NowPlayingChromeGoldenTests: XCTestCase {

    private static let golden: [String: Any] = {
        let url = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("shared/src/commonTest/resources/golden/now-playing-chrome.json")
        let data = try! Data(contentsOf: url)
        return try! JSONSerialization.jsonObject(with: data) as! [String: Any]
    }()

    private func vectors(_ section: String) -> [[String: Any]] {
        let v = Self.golden[section] as! [[String: Any]]
        XCTAssertFalse(v.isEmpty, section)
        return v
    }

    private static func cg(_ o: Any?) -> CGFloat? { (o as? NSNumber).map { CGFloat($0.doubleValue) } }
    private static func bool(_ o: Any?) -> Bool { (o as! NSNumber).boolValue }
    /// JSON null = an unbounded row (Kotlin's +infinity).
    private static func width(_ o: Any?) -> CGFloat? { o is NSNull ? nil : cg(o) }

    private static func name(_ k: NPChrome.LyricsKey) -> String {
        switch k {
        case .search: "Search"
        case .translate: "Translate"
        case .recenter: "Recenter"
        case .select: "Select"
        }
    }

    func test_should_matchGoldenConstants_when_iosReadsThem() {
        let c = Self.golden["constants"] as! [String: Any]
        let rules = NowPlayingChrome.shared
        XCTAssertEqual(Self.cg(c["ratingColumn"]), CGFloat(rules.RATING_COLUMN))
        XCTAssertEqual(Self.cg(c["ratingColumn"]), Tokens.np.PHONE_RATING_COLUMN.cg)
        XCTAssertEqual(Self.cg(c["ratingLabelMinVertical"]), CGFloat(rules.RATING_LABEL_MIN_VERTICAL))
        XCTAssertEqual(Self.cg(c["ratingLabelMinHorizontal"]), CGFloat(rules.RATING_LABEL_MIN_HORIZONTAL))
        XCTAssertEqual(Self.cg(c["lyricsKeyGap"]), CGFloat(rules.LYRICS_KEY_GAP))
        XCTAssertEqual(Self.cg(c["lyricsKeyGap"]), LyricKeyRow.gap)
        XCTAssertEqual(Self.cg(c["lyricsKeyMinGap"]), CGFloat(rules.LYRICS_KEY_MIN_GAP))
        XCTAssertEqual(Self.cg(c["lyricsKeyMinWidth"]), CGFloat(rules.LYRICS_KEY_MIN_WIDTH))
        XCTAssertEqual(Self.cg(c["spineTwoLineAir"]), CGFloat(rules.SPINE_TWO_LINE_AIR))
        XCTAssertEqual(c["lyricsKeyOrder"] as? [String], NPChrome.LyricsKey.allCases.map(Self.name))
    }

    func test_should_answerRatingLabelFitsAsTheGoldenSays() {
        for v in vectors("ratingLabelFits") {
            XCTAssertEqual(NPChrome.ratingLabelFits(length: Self.cg(v["length"])!, vertical: Self.bool(v["vertical"])),
                           Self.bool(v["fits"]), "\(v)")
        }
    }

    func test_should_placeTimeLabelsAndTabsAsTheGoldenSays() {
        for v in vectors("timeLabelsBeside") {
            XCTAssertEqual(NPChrome.timeLabelsBeside(twoColumns: Self.bool(v["twoColumns"])), Self.bool(v["beside"]), "\(v)")
        }
        for v in vectors("tabsInTopBar") {
            XCTAssertEqual(NPChrome.tabsInTopBar(lyricOneLine: Self.bool(v["lyricOneLine"])), Self.bool(v["inTopBar"]), "\(v)")
        }
    }

    func test_should_sizeTheSingCapsuleAsTheGoldenSays() {
        for v in vectors("singCapsuleWidth") {
            let icon = Self.cg(v["iconSize"])!
            XCTAssertEqual(CGFloat(NowPlayingChrome.shared.singCapsuleWidth(iconSize: Float(icon))), Self.cg(v["width"]), "\(v)")
            XCTAssertEqual(SingLyricsCapsuleKey.naturalExpandedWidth(keySize: icon), Self.cg(v["width"]), "\(v)")
        }
    }

    func test_should_showTheLyricKeysAsTheGoldenSays() {
        for v in vectors("lyricsVisibleKeys") {
            let keys = NPChrome.lyricsVisibleKeys(maxWidth: Self.width(v["maxWidth"]), iconSize: Self.cg(v["iconSize"])!,
                                                  singSupported: Self.bool(v["singSupported"]))
            XCTAssertEqual(keys.map(Self.name), v["keys"] as? [String], "\(v)")
        }
    }

    func test_should_fitTheLyricKeysAsTheGoldenSays() {
        for v in vectors("lyricsKeyFit") {
            let fit = NPChrome.lyricsKeyFit(maxWidth: Self.width(v["maxWidth"]), iconSize: Self.cg(v["iconSize"])!,
                                            keyCount: (v["keyCount"] as! NSNumber).intValue,
                                            singSupported: Self.bool(v["singSupported"]),
                                            singExpanded: Self.bool(v["singExpanded"]))
            XCTAssertEqual(fit.keyWidth, Self.cg(v["keyWidth"])!, accuracy: 1e-3, "\(v)")
            XCTAssertEqual(fit.gap, Self.cg(v["gap"])!, accuracy: 1e-3, "\(v)")
            XCTAssertEqual(fit.capsuleMax, Self.cg(v["capsuleMax"])!, accuracy: 1e-3, "\(v)")
            // Touch targets never give way.
            XCTAssertGreaterThanOrEqual(fit.keyWidth, min(44, Self.cg(v["iconSize"])!) - 1e-3, "\(v)")
        }
    }

    func test_should_fitTheSpineAsTheGoldenSays() {
        for v in vectors("spineTwoLineRoom") {
            XCTAssertEqual(NPChrome.spineTwoLineRoom(thickness: Self.cg(v["thickness"])!, lineHeight: Self.cg(v["lineHeight"])!),
                           Self.bool(v["room"]), "\(v)")
        }
        for v in vectors("spineFit") {
            let fit = NPChrome.spineFit(oneLineWidth: Self.cg(v["oneLineWidth"])!, usable: Self.cg(v["usable"])!,
                                        twoLineRoom: Self.bool(v["twoLineRoom"]), twoLinesFit: Self.bool(v["twoLinesFit"]),
                                        labelOverValueFits: Self.bool(v["labelOverValueFits"]))
            let name = switch fit {
            case .oneLine: "OneLine"
            case .labelOverValue: "LabelOverValue"
            case .twoLines: "TwoLines"
            case .pan: "Pan"
            }
            XCTAssertEqual(name, v["fit"] as? String, "\(v)")
        }
    }
}
