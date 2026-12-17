import XCTest
import YoinShared
@testable import Yoin

/// YOI-21 (owner 2026-12-18): the resting poster in a regular-width portrait iPad window is cover → title →
/// transport, then the tabs and the lyric window down to the pills; nothing else changes.
final class NowPlayingPosterTests: XCTestCase {
    func test_should_setTitleUnderCover_when_regularWidthPortraitPadOnly() {
        func rule(isPad: Bool = true, panel: Bool = false, wide: Bool = false, regular: Bool = true,
                  _ w: CGFloat, _ h: CGFloat, oneLine: Bool = false) -> Bool {
            NowPlayingPoster.titleUnderCover(isPad: isPad, panel: panel, wide: wide, regularWidth: regular,
                                             width: w, height: h, lyricOneLine: oneLine)
        }
        // 13" and 11" portrait; 13" landscape Split View 1/2 and 2/3, 11" landscape 2/3 (all regular, portrait-shaped).
        XCTAssertTrue(rule(1032, 1332))
        XCTAssertTrue(rule(834, 1166))
        XCTAssertTrue(rule(678, 988))
        XCTAssertTrue(rule(902, 988))
        XCTAssertTrue(rule(790, 790))
        // Unchanged: the two-column landscape player, a landscape-shaped window, compact width (Slide Over, 1/3),
        // the side panel, the iPhone, a short window whose lyrics fold to one line.
        XCTAssertFalse(rule(wide: true, 1376, 988))
        XCTAssertFalse(rule(900, 430))
        XCTAssertFalse(rule(regular: false, 320, 988))
        XCTAssertFalse(rule(panel: true, 360, 1332))
        XCTAssertFalse(rule(isPad: false, 402, 818))
        XCTAssertFalse(rule(1032, 1332, oneLine: true))
    }

    /// The real budget of an enlarged iPad column, as NowPlayingView builds it.
    private func poster(width: CGFloat, height: CGFloat) -> (NowPlayingPoster.Slots, NowPlayingPoster.Rest) {
        let column = NowPlayingPadFrame.enlargedColumnWidth(windowWidth: width)
        let rating = NowPlayingPadFrame.enlargedRatingColumn(column: column)
        let control = NowPlayingPadFrame.enlargedControlSize(column: column)
        let budget = NowPlayingBudget(width: width, height: height, forceShort: false,
                                      enlarged: EnlargedSpec(columnWidth: Float(column), ratingColumn: Float(rating),
                                                             controlSize: Float(control)))
        let r = budget.rest
        let slots = NowPlayingPoster.Slots(
            topBar: r.topBar, cover: r.cover, coverGap: r.coverGap, tabs: r.tabs, tabGap: r.tabGap,
            lyrics: r.lyricWindow, transport: r.transport, slack: r.slack, hero: r.hero,
            transportContent: control * 2 + Tokens.np.CONTROL_ROW_GAP.cg + Tokens.type.labelLarge.lineHeight.cg,
            heroContent: CGFloat(budget.inlineHero ? NowPlayingBudget.metrics.heroOneLine : NowPlayingBudget.metrics.hero))
        XCTAssertFalse(r.oneLineLyric, "a portrait iPad window keeps the lyric list")
        return (slots, NowPlayingPoster.rest(slots))
    }

    func test_should_stackCoverTitleTransportThenLyricsToThePills_when_iPadPortraitAndSplitView() {
        // Page sizes (the window less its status bar and home indicator): 13" and 11" portrait, 13" landscape
        // Split View 1/2 and 2/3.
        for (w, h) in [(1032.0, 1332.0), (834.0, 1166.0), (678.0, 988.0), (902.0, 988.0)] as [(CGFloat, CGFloat)] {
            let (s, rest) = poster(width: w, height: h)
            let coverFoot = s.topBar + s.cover
            let naturalTabs = coverFoot + s.coverGap
            let naturalWindow = naturalTabs + s.tabs + s.tabGap
            let naturalHero = naturalWindow + s.lyrics + s.transport + s.slack
            let pillsTop = naturalHero + s.hero
            let titleTop = naturalHero + rest.heroShift
            let transportTop = naturalWindow + rest.windowShift + s.lyrics + rest.transportShift
            let tabsTop = naturalTabs + rest.windowShift
            let windowTop = naturalWindow + rest.windowShift
            // The two columns' left-block gaps: cover → title 20, title → transport 12; the cover gap to the tabs.
            XCTAssertEqual(titleTop - coverFoot, 20, accuracy: 0.01, "\(w)×\(h)")
            XCTAssertEqual(transportTop - (titleTop + s.heroContent), 12, accuracy: 0.01, "\(w)×\(h)")
            XCTAssertEqual(tabsTop - (transportTop + s.transportContent), s.coverGap, accuracy: 0.01, "\(w)×\(h)")
            // The lyric window runs from under the tabs to the pills, which stay where they were, and keeps room
            // for at least three lines.
            XCTAssertEqual(windowTop + rest.lyrics, pillsTop, accuracy: 0.01, "\(w)×\(h)")
            XCTAssertGreaterThanOrEqual(rest.lyrics, 3 * 32, "\(w)×\(h)")
        }
    }

    func test_should_keepThePillsWhereTheyWere_when_columnHasNoSlack() {
        // A degenerate column (no slack, the slots their content): the maths still lands the pills' top.
        let s = NowPlayingPoster.Slots(topBar: 56, cover: 400, coverGap: 16, tabs: 44, tabGap: 4, lyrics: 300,
                                       transport: 144, slack: 0, hero: 70, transportContent: 144, heroContent: 70)
        let r = NowPlayingPoster.rest(s)
        XCTAssertEqual(r.windowShift, 20 + 70 + 12 + 144)
        XCTAssertEqual(r.lyrics, 300 - 20 - 12)
        XCTAssertEqual(r.heroShift, (56 + 400 + 20) - (56 + 400 + 16 + 44 + 4 + 300 + 144))
    }
}
