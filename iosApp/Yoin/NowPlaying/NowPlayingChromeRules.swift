import CoreGraphics
import YoinShared

/// Now Playing's chrome rules from Android's restructure (PRs #377 / #382 / #383, owner 2026-11-27), read
/// from the shared Kotlin (`NowPlayingChrome`, YoinShared) so iOS places the same pieces the same way:
/// the rating number at rest, where the time labels sit, the tabs in the top bar by height, the lyrics
/// page's bottom row and the spine's two lines. Golden vectors:
/// shared/src/commonTest/resources/golden/now-playing-chrome.json (`NowPlayingChromeGoldenTests`).
enum NPChrome {
    /// The lyric tools after Sing, in their order on the row (Select at the far right).
    enum LyricsKey: CaseIterable {
        case search, translate, recenter, select
    }

    private static var rules: NowPlayingChrome { NowPlayingChrome.shared }

    /// A bar `length` long along its fill axis shows its number at rest (else only while held).
    static func ratingLabelFits(length: CGFloat, vertical: Bool) -> Bool {
        rules.ratingLabelFits(length: Float(length), vertical: vertical)
    }

    /// The time labels sit beside the wave in two columns, under it in every single column.
    static func timeLabelsBeside(twoColumns: Bool) -> Bool {
        rules.timeLabelsBeside(twoColumns: twoColumns)
    }

    /// The Lyrics / About / Note tabs ride the top bar's end only where the resting lyrics fold to one line.
    static func tabsInTopBar(lyricOneLine: Bool) -> Bool {
        rules.tabsInTopBar(lyricOneLine: lyricOneLine)
    }

    /// The keys a lyrics row `maxWidth` wide shows (nil: unbounded): Back to the current line hides
    /// first, then Translate; Search and Select always stay.
    static func lyricsVisibleKeys(maxWidth: CGFloat?, iconSize: CGFloat, singSupported: Bool) -> [LyricsKey] {
        rules.lyricsVisibleKeys(maxWidth: maxWidth.map(Float.init) ?? .infinity, iconSize: Float(iconSize),
                                singSupported: singSupported)
            .compactMap(key)
    }

    /// How the row spends its width: each key's width (never under 44), the gap (8 → 4) and the most the
    /// open Sing capsule may take.
    static func lyricsKeyFit(maxWidth: CGFloat?, iconSize: CGFloat, keyCount: Int, singSupported: Bool,
                             singExpanded: Bool) -> (keyWidth: CGFloat, gap: CGFloat, capsuleMax: CGFloat) {
        let fit = rules.lyricsKeyFit(maxWidth: maxWidth.map(Float.init) ?? .infinity, iconSize: Float(iconSize),
                                     keyCount: Int32(keyCount), singSupported: singSupported,
                                     singExpanded: singExpanded)
        return (CGFloat(fit.keyWidth), CGFloat(fit.gap), CGFloat(fit.capsuleMax))
    }

    /// A spine band `thickness` across holds two lines of `lineHeight` (two lines + 4).
    static func spineTwoLineRoom(thickness: CGFloat, lineHeight: CGFloat) -> Bool {
        rules.spineTwoLineRoom(thickness: Float(thickness), lineHeight: Float(lineHeight))
    }

    enum SpineFit { case oneLine, labelOverValue, twoLines, pan }

    /// How a fact sits on the spine: whole on one line; else, where the band holds two, the label over the
    /// value or wrapped where it must; else it pans.
    static func spineFit(oneLineWidth: CGFloat, usable: CGFloat, twoLineRoom: Bool, twoLinesFit: Bool,
                         labelOverValueFits: Bool) -> SpineFit {
        switch rules.spineFit(oneLineWidth: Float(oneLineWidth), usable: Float(usable), twoLineRoom: twoLineRoom,
                              twoLinesFit: twoLinesFit, labelOverValueFits: labelOverValueFits) {
        case .oneline: .oneLine
        case .labelovervalue: .labelOverValue
        case .twolines: .twoLines
        default: .pan
        }
    }

    private static func key(_ k: NowPlayingChrome.LyricsKey) -> LyricsKey? {
        switch k {
        case .search: .search
        case .translate: .translate
        case .recenter: .recenter
        case .select: .select
        default: nil
        }
    }
}
