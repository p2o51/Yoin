import XCTest
@testable import Yoin

/// Android FocusInkTransitionTest: the enter / exit choreography and the per-window layouts (docs/FOCUS-V15.md).
final class FocusInkTransitionTests: XCTestCase {
    private let rest: [Float] = [24, 110, 300, 300]
    private let full: [Float] = [0, 0, 412, 412]

    func test_should_beTheAppCardAtRestAndFocusAtOne_when_settled() {
        let at0 = focusEntry(0)
        XCTAssertEqual(0, at0.geo)
        XCTAssertEqual(0, at0.melt)
        XCTAssertEqual(0, at0.fray)
        XCTAssertEqual(focusEntryRect(rest, full, at0), rest)
        let at1 = focusEntry(1)
        XCTAssertFalse(at1.on)
        XCTAssertEqual(1, at1.geo, accuracy: 1e-6)
        XCTAssertEqual(1, at1.melt)
        XCTAssertEqual(0, at1.soak, accuracy: 1e-5)
        XCTAssertEqual(0, at1.spin, accuracy: 1e-6)
        XCTAssertEqual(0, at1.stir, accuracy: 1e-5)
        XCTAssertEqual(focusEntryRect(rest, full, at1), full)
    }

    func test_should_runScriptAInItsOrder_when_entering() {
        func at(_ sec: Double) -> FocusEntry { focusEntry(Float(sec / focusEntryRefSec)) }
        // 0. touching the water: the card only yields (inward, down) and the chrome / list go early
        let r = focusEntryRect(rest, full, at(0.14))
        XCTAssertTrue(r[2] < rest[2] && r[1] > rest[1])
        XCTAssertEqual(1, at(0.30).chrome, accuracy: 1e-6)
        XCTAssertEqual(1, at(0.5 * focusEntryRefSec).oldLyrics, accuracy: 1e-6)
        XCTAssertEqual(0, at(0.05).oldLyrics, accuracy: 1e-6)
        // 1. the melt runs ahead of the geometry; the corners have frayed before the sinking is half done
        XCTAssertGreaterThan(at(0.6).melt, at(0.6).geo)
        XCTAssertEqual(1, at(0.45).fray, accuracy: 1e-6)
        // 2. one ease: no fast start, a soak wave
        XCTAssertLessThan(at(0.12).geo, 0.02)
        XCTAssertEqual(1, at(0.35 * focusEntryRefSec).soak, accuracy: 0.01)
        XCTAssertEqual(0, at(0.08).soak, accuracy: 1e-4)
        // the colour ink behind the damp front, both from the cover's edges
        for k in 1...19 {
            let en = focusEntry(Float(k) / 20)
            let f = focusEntryFronts(en, focusEntryRect(rest, full, en), 412, 915)
            XCTAssertGreaterThanOrEqual(f[0], f[1], "damp ahead of ink at \(Float(k) / 20)")
        }
        // 3. the lines: the current one first, its neighbours after
        let en = at(0.45)
        XCTAssertTrue(en.lyr(0) > en.lyr(1) && en.lyr(1) > en.lyr(2))
        XCTAssertEqual(at(0.45).lyr(0), at(0.45 + 0.06 * focusEntryRefSec).lyr(1), accuracy: 1e-4)
        // the app's list and the ink lines cross (no empty beat)
        XCTAssertTrue((1...99).contains { k in
            let x = focusEntry(Float(k) / 100)
            return (0.2...0.8).contains(x.oldLyrics) && (0.2...0.8).contains(x.lyr(0))
        })
    }

    func test_should_moveMonotonically_when_exitIsEnterInReverse() {
        var prev = focusEntry(0)
        for i in 1...200 {
            let en = focusEntry(Float(i) / 200)
            XCTAssertTrue(en.melt >= prev.melt - 1e-6 && en.geo >= prev.geo - 1e-6 && en.ink >= prev.ink - 1e-6
                          && en.damp >= prev.damp - 1e-6)
            prev = en
        }
    }

    func test_should_surfaceALineWithTheInkButNeverWaitForAFarFront_when_entering() {
        let line = FocusLineState(index: 3, rel: 0, cur: 1, scale: 1, y: 500, yCenter: 520, soak: 0, start: 0, entry: 0,
                                  opacityIn: 1, advX: 0, advY: 0, exitOn: false, trackEntry: false, tone: 0, pos: 0)
        let early = focusEntry(0.24)
        let cover = focusEntryRect(rest, full, early)
        let foot = cover[1] + cover[3]
        XCTAssertEqual(0, focusEntryLines([line], early, cover, inkFront: 0, dir: 1)[0].entryOp, accuracy: 1e-6)
        XCTAssertGreaterThan(focusEntryLines([line], early, cover, inkFront: 520 - foot + 200, dir: 1)[0].entryOp, 0)
        let later = focusEntry(0.5)
        let far = focusEntryLines([line], later, focusEntryRect(rest, full, later), inkFront: 0, dir: 1)[0]
        XCTAssertTrue(far.entryOp > 0.5 && far.entry > 0)
    }

    func test_should_keepThePhoneFullBleedAndTheLyricsRoom_when_nearSquare() {
        let phone = focusStageGeometry(widthDp: 412, heightDp: 915, twoColumn: false, lyricLeftDp: 28, lyricWidthDp: 356,
                                       controlsTopDp: 694, titleTopDp: 813, lyricsTopDp: .nan, lyricsBottomDp: .nan,
                                       appCoverRightDp: 0, appCoverBottomDp: 0)
        XCTAssertEqual(phone.coverFull, [0, 0, 412, 412])
        XCTAssertEqual(495, phone.frame.winTop, accuracy: 0.5)
        XCTAssertEqual(phone.layout.edges, [0, 0, 0, 1])
        XCTAssertNil(phone.spine)
        // an unfolded Fold: the cover top-left, big, with the spine on its right; right and bottom dissolve
        let square = focusStageGeometry(widthDp: 690, heightDp: 840, twoColumn: false, lyricLeftDp: 24, lyricWidthDp: 642,
                                        controlsTopDp: 640, titleTopDp: 760, lyricsTopDp: .nan, lyricsBottomDp: .nan,
                                        appCoverRightDp: 0, appCoverBottomDp: 0)
        let side = square.coverFull[2]
        XCTAssertGreaterThanOrEqual(side, 0.82 * 690)
        XCTAssertEqual(0, square.coverFull[0])
        XCTAssertEqual(square.layout.edges, [0, 0, 1, 1])
        let spine = square.spine!
        XCTAssertTrue(spine[0] >= side + focusSpineGap - 0.5 && spine[0] + spine[2] <= 690)
        XCTAssertTrue(spine[1] >= 0 && spine[1] + spine[3] <= side)
        XCTAssertGreaterThanOrEqual(square.frame.winBottom - square.frame.winTop, 2 * 38.4 + 13)
        XCTAssertTrue((square.frame.winTop + 80...760).contains(square.frame.emergeAt))
        let short = focusStageGeometry(widthDp: 475, heightDp: 751, twoColumn: false, lyricLeftDp: 24, lyricWidthDp: 427,
                                       controlsTopDp: 600, titleTopDp: 690, lyricsTopDp: .nan, lyricsBottomDp: .nan,
                                       appCoverRightDp: 0, appCoverBottomDp: 0)
        XCTAssertEqual((475 - 375.5) / 2, short.coverFull[0], accuracy: 0.5)
        XCTAssertNil(short.spine)
        XCTAssertEqual(Int.max, short.frame.ahead)
    }

    func test_should_putTheCoverTopLeftAndTheLyricsRight_when_twoColumns() {
        let g = focusStageGeometry(widthDp: 1280, heightDp: 800, twoColumn: true, lyricLeftDp: 724, lyricWidthDp: 480,
                                   controlsTopDp: .nan, titleTopDp: .nan, lyricsTopDp: 150, lyricsBottomDp: 716,
                                   appCoverRightDp: 600, appCoverBottomDp: 600)
        // a tall window's cover is its own size: .76 of the height, clear of the lyrics
        XCTAssertEqual(g.coverFull, [0, 0, 608, 608])
        XCTAssertNil(g.spine)
        let about = g.about!
        XCTAssertTrue(about[0] + about[2] <= 600)
        XCTAssertEqual(3, g.frame.history)
        XCTAssertEqual(724, g.frame.lyricX)
        XCTAssertEqual(-1, g.layout.dir)
        XCTAssertTrue(g.layout.general)
        let tight = focusStageGeometry(widthDp: 1000, heightDp: 800, twoColumn: true, lyricLeftDp: 520, lyricWidthDp: 440,
                                       controlsTopDp: .nan, titleTopDp: .nan, lyricsTopDp: 150, lyricsBottomDp: 716,
                                       appCoverRightDp: 700, appCoverBottomDp: 700)
        XCTAssertLessThanOrEqual(tight.coverFull[2], tight.frame.lyricX - 12)
    }

    func test_should_takeAndroidsSizes_when_anIPadLiesOnItsSide() {
        // (measured on Android at these windows: cover 638 and 594, lyrics from 729 and 641)
        for (w, h, side, x) in [(1376, 1032, 638, 729), (1210, 834, 594, 641)] as [(Float, Float, Float, Float)] {
            let left = (w / 2).rounded()
            let g = stage(w, h, two: true, left: left, width: focusWideLyricWidth(w, h, min(600, w - left - 96)),
                          title: h - 130, top: 96, bottom: h - 100, app: h * 0.54)
            XCTAssertEqual(side, g.coverFull[2], accuracy: 4, "\(w) x \(h)")
            XCTAssertEqual(x, g.frame.lyricX, accuracy: 2, "\(w) x \(h)")
            XCTAssertLessThanOrEqual(g.frame.lyricX + g.frame.lyricWidth, w - focusTabletLyricMargin + 0.01)
        }
    }

    private func stage(_ w: Float, _ h: Float, two: Bool = false, left: Float = 24, width: Float, controls: Float = .nan,
                       title: Float = .nan, top: Float = .nan, bottom: Float = .nan, app: Float = 0,
                       inset: Float = 0) -> FocusStageGeometry {
        focusStageGeometry(widthDp: w, heightDp: h, twoColumn: two, lyricLeftDp: left, lyricWidthDp: width,
                           controlsTopDp: controls, titleTopDp: title, lyricsTopDp: top, lyricsBottomDp: bottom,
                           appCoverRightDp: app, appCoverBottomDp: app, coverInsetDp: inset)
    }

    func test_should_keepTheLyricsOffTheCover_when_theCoverIsSetDown() {
        for (w, h) in [(411, 914), (427, 952), (360, 640), (480, 1066), (800, 1280)] as [(Float, Float)] {
            let inset = 0.05 * h
            let g = stage(w, h, width: w - 48, controls: h - 220, title: h - 110, top: h * 0.48, bottom: h - 230, inset: inset)
            let foot = g.coverFull[1] + g.coverFull[3] + inset
            XCTAssertGreaterThanOrEqual(g.frame.winTop, foot + focusBigCoverLyricGap, "\(w) x \(h)")
            XCTAssertLessThan(g.frame.topGone, g.frame.winTop, "\(w) x \(h)")
            // a short phone's lyrics keep their half: the current line must still clear the controls
            if w < focusSpineMinWindow, w > h / 2 { XCTAssertEqual(h / 2, foot, accuracy: 0.01, "\(w) x \(h)") }
        }
    }

    func test_should_leaveAirBetweenTheCoverAndTheLyrics_when_nearSquare() {
        let square = stage(701, 841, width: 653, controls: 593, title: 737, top: 412, inset: 42.05)
        XCTAssertEqual(587, square.frame.winTop, accuracy: 0.01)
        XCTAssertEqual(520.95, square.coverFull[2], accuracy: 0.01)
        XCTAssertEqual(focusCoverLyricGap, square.frame.winTop - square.coverFull[3] - 42.05, accuracy: 0.01)
        // growing the window never makes the air, or the cover, jump (from 5:4 on iOS caps the cover's height)
        var last = stage(700, 780, width: 652, controls: 536, title: 680, inset: 39)
        for h in stride(from: Float(781), to: 875, by: 1) {
            let g = stage(700, h, width: 652, controls: h - 244, title: h - 100, inset: h * 0.05)
            XCTAssertLessThanOrEqual(abs(g.coverFull[2] - last.coverFull[2]), 2.01, "\(h)")
            let gap = g.frame.winTop - g.coverFull[3] - h * 0.05
            XCTAssertTrue((focusBigCoverLyricGap - 0.01...focusCoverLyricGap + 0.01).contains(gap), "\(h): \(gap)")
            last = g
        }
    }

    func test_should_endTheCoversInkAtTheLyrics_when_twoColumns() {
        for (w, h, left, width) in [(841, 701, 438, 355), (1000, 800, 520, 440), (1280, 800, 638, 540)]
            as [(Float, Float, Float, Float)] {
            let g = stage(w, h, two: true, left: left, width: width, top: 40, bottom: h - 90, app: h * 0.6)
            for fade in [0.2, 0.4, 0.9] as [Float] {
                let reach = focusCoverReach(g.coverFull, g.layout, fade, 1)
                XCTAssertLessThanOrEqual(reach[0] + reach[2], max(g.frame.lyricX + 8.01, g.coverFull[2] + focusCardFrayPad + 0.01))
                XCTAssertGreaterThan(reach[0] + reach[2], g.coverFull[0] + g.coverFull[2])
            }
            XCTAssertGreaterThan(focusFloatingLayout(g.layout, 1).inkEnd, 2 * w)
        }
    }
}
