import XCTest
@testable import Yoin

/// Android FocusInkTransportClearanceTest (its stage half): the current line is whole over the title and clear of the
/// controls; the others are whole or gone, never sliced; every line in sight takes its tap. And the two-column layout
/// without lyrics (FocusSoloLayoutTest). The windows' controls and titles are the app's own places at those sizes.
final class FocusLyricRoomTests: XCTestCase {
    private struct Clock: FocusSongClock {
        var lineCount: Int
        func startSec(_ i: Int) -> Double { Double(i) * 5 }
    }

    /// The mock song's longest lines, long ones back to back.
    private let longLines = [
        "The harbour lights are coming on",
        "We fold the evening into boats and send them all the way down where the river goes",
        "I watch it drift beyond the bridge, past the cranes and the sleeping cargo ships",
        "We fold the evening into boats and send them all the way down where the river goes",
        "Your name is written on the sail",
        "Somebody is singing on the other shore, I can almost hear the words",
        "I watch it drift beyond the bridge, past the cranes and the sleeping cargo ships",
        "The tide comes in, the tide goes out",
        "Paper lanterns, paper lanterns",
        "Hold the light a little longer",
        "I don't want the night to end before you finish the line",
        "We fold the evening into boats and send them all the way down where the river goes",
    ]

    private struct Window {
        var w: Float, h: Float, controls: Float, title: Float
        var two = false
        /// The system type's share (the stage takes up to 1.3).
        var type: Float = 1
    }

    /// The current line at rest and its neighbours, long lines before and after it, with and without the controls.
    private func check(_ win: Window, file: StaticString = #filePath, line at: UInt = #line) {
        let (w, h) = (win.w, win.h)
        let phone = !win.two && w < focusSpineMinWindow
        let left: Float = win.two ? (w / 2).rounded() : phone ? 18 : max(24, (w * 0.075).rounded())
        let width = win.two ? focusWideLyricWidth(w, h, min(600, w - left - 96)) : w - left * 2
        let size = Float(focusActiveSize(width, portraitPhone: phone && h > w)) * win.type
        let laid = focusLayoutLines(longLines, width, size, { Float($0.count) * size * 0.5 })
        let metrics = laid.map(\.metric)
        let inset = win.two ? 0 : 0.05 * h
        let geo = focusStageGeometry(widthDp: w, heightDp: h, twoColumn: win.two, lyricLeftDp: left, lyricWidthDp: width,
                                     controlsTopDp: win.controls, titleTopDp: win.title, lyricsTopDp: win.two ? 96 : .nan,
                                     lyricsBottomDp: win.two ? h - 90 : .nan, appCoverRightDp: 0, appCoverBottomDp: 0,
                                     coverInsetDp: inset)
        let clock = Clock(lineCount: longLines.count)
        var frame = geo.frame
        frame.rowDp = size * Float(FocusInkParams.lineHeight)
        if win.two {
            for rows in 1...4 {
                // (every line as long, and long ones among short ones)
                let row = metrics.map(\.heightDp).min()!
                let tall = metrics.enumerated().map {
                    FocusLineMetric(heightDp: row * Float($0.offset % 3 == 1 ? 1 : rows), widthDp: $0.element.widthDp)
                }
                columnEndsBetweenLines("\(w) x \(h), \(rows) rows", clock, tall, frame, file, at)
            }
        } else {
            noSlicedLine("\(w) x \(h)", clock, metrics, frame, file, at)
        }
        for shown in [0, 1] as [Float] {
            for i in longLines.indices {
                let t = Double(i) * 5 + 4.5
                let room = focusLineRoom(clock, metrics, frame, t, shown)
                let lines = focusLineStates(clock, metrics, frame, t, controlsShown: shown)
                let current = lines.first { $0.rel == 0 }!
                let top = current.y, bottom = current.y + metrics[i].heightDp
                let what = "\(w) x \(h), controls \(shown), line \(i) (\(laid[i].rows.count) rows, \(top)...\(bottom))"
                XCTAssertEqual(1, current.cur, accuracy: 0.001, what, file: file, line: at)
                XCTAssertLessThanOrEqual(bottom, frame.winBottom, what, file: file, line: at)
                everyLineTakesItsTap(what, lines, metrics, frame, file, at)
                if win.two { continue }
                if shown == 1 { XCTAssertLessThan(bottom, win.controls, what, file: file, line: at) }
                let drawn = frame.withRoom(room)
                for y in stride(from: top, through: bottom, by: 1) {
                    XCTAssertGreaterThanOrEqual(focusLyricCut(y, drawn), 0.84, "\(what) at \(y)", file: file, line: at)
                }
                let cover = focusCoverGiving(geo.coverFull, inset, room.coverGive)
                XCTAssertGreaterThanOrEqual(top, min(cover[1] + cover[3], frame.winTop - room.coverGive) - 0.5,
                                            "\(what) runs onto the cover", file: file, line: at)
                XCTAssertGreaterThanOrEqual(top, drawn.winTop - 0.5, what, file: file, line: at)
            }
        }
    }

    /// Frame by frame with the controls up: a line shows once it is off the keys, whole; and as they come and go.
    private func noSlicedLine(_ what: String, _ clock: Clock, _ metrics: [FocusLineMetric], _ frame: FocusLyricFrame,
                              _ file: StaticString, _ at: UInt) {
        let limit = frame.row1 - Float(FocusInkParams.lyricCutGap), keys = frame.row1 - 2
        func foot(_ l: FocusLineState) -> Float { l.y + metrics[l.index].heightDp * l.scale }
        for tick in 0..<(clock.lineCount * 5 * 30) {
            for l in focusLineStates(clock, metrics, frame, Double(tick) / 30, controlsShown: 1)
            where !l.exitOn && l.opacityIn >= 0.02 {
                XCTAssertLessThanOrEqual(foot(l), l.cur > 0 ? keys : limit, "\(what) at \(Double(tick) / 30): line \(l.index)",
                                         file: file, line: at)
            }
        }
        // the controls coming in over a line at rest: the one sung is never away
        for k in 0..<clock.lineCount {
            for tick in 0...20 {
                let l = focusLineStates(clock, metrics, frame, clock.startSec(k) + 2.5, controlsShown: Float(tick) / 20)
                    .first { $0.rel == 0 }!
                XCTAssertGreaterThan(l.opacityIn, 0.25, "\(what): line \(k) at \(tick)", file: file, line: at)
            }
        }
        // a tapped line's glide, and a finger on the progress bar
        let from = 4
        for to in [3, 5, 6, 7] {
            let before = focusLineStates(clock, metrics, frame, clock.startSec(from) + 2.5, controlsShown: 1)
            var settled: [Int: Float] = [:]
            for l in focusLineStates(clock, metrics, frame, clock.startSec(to) + 2.5, reducedMotion: true, controlsShown: 1) {
                settled[l.index] = l.y
            }
            let ix = FocusInkInteractions()
            ix.seek(before, metrics, frame, fromIdx: from, toIdx: to, settledY: { settled[$0] }, reduced: false)
            for tick in 0...60 {
                let raw = focusLineStates(clock, metrics, frame, clock.startSec(to) + Double(tick) / 60, controlsShown: 1, whole: false)
                for l in focusWholeLines(focusSeekLines(raw, ix.seek), metrics, frame, 1)
                where !l.exitOn && l.opacityIn * l.entryOp >= 0.02 {
                    XCTAssertLessThanOrEqual(foot(l), l.cur > 0 ? keys : limit, "\(what) tapped \(to): line \(l.index)",
                                             file: file, line: at)
                }
                ix.step(1 / 60, playing: true)
            }
        }
        for place in stride(from: Float(1), to: Float(clock.lineCount - 1), by: 0.03) {
            for l in focusLineStates(clock, metrics, frame, Double(place), controlsShown: 1, scroll: place)
            where l.opacityIn * l.entryOp >= 0.02 {
                XCTAssertLessThanOrEqual(foot(l), l.cur > 0 ? keys : limit, "\(what) dragged to \(place): line \(l.index)",
                                         file: file, line: at)
            }
        }
        // a track change carries the song's lines up onto the cover: each goes whole at its foot, the one sung too
        for lift in stride(from: Float(0), through: 160, by: 4) {
            let leaving = focusLineStates(clock, metrics, frame, clock.startSec(from) + 2.5, whole: false).map {
                var l = $0
                l.y -= lift
                l.set = 1
                return l
            }
            for l in focusWholeLines(leaving, metrics, frame, 0) where l.shown >= 0.02 {
                XCTAssertGreaterThanOrEqual(l.y, frame.topGone, "\(what) leaving by \(lift)", file: file, line: at)
            }
        }
    }

    /// Beside a cover the column ends between lines: no pixel mask, and what shows of a line stands inside the column.
    private func columnEndsBetweenLines(_ what: String, _ clock: Clock, _ metrics: [FocusLineMetric], _ frame: FocusLyricFrame,
                                        _ file: StaticString, _ at: UInt) {
        for y in stride(from: Float(0), to: frame.winBottom + 60, by: 2) {
            XCTAssertEqual(1, focusLyricCut(y, frame), "\(what): a mask at \(y)", file: file, line: at)
        }
        let room = frame.winBottom - frame.winTop
        func inside(_ lines: [FocusLineState], _ when: String, settled: Bool = false) {
            for l in lines {
                if l.rel == 0, settled, metrics[l.index].heightDp < room {
                    XCTAssertEqual(1, l.shown, accuracy: 0.001, "\(what), \(when): the current line", file: file, line: at)
                }
                if l.shown * (1 - l.soak) < 0.02 || metrics[l.index].heightDp > room { continue }
                XCTAssertLessThanOrEqual(l.y + metrics[l.index].heightDp * l.scale, frame.winBottom + 0.01,
                                         "\(what), \(when): line \(l.index)", file: file, line: at)
                XCTAssertGreaterThanOrEqual(l.y, 0, "\(what), \(when): line \(l.index)", file: file, line: at)
            }
        }
        for tick in 0..<(clock.lineCount * 5 * 15) {
            let t = Double(tick) / 15
            inside(focusLineStates(clock, metrics, frame, t), "\(t)", settled: t.truncatingRemainder(dividingBy: 5) > 3)
        }
        for place in stride(from: Float(0), to: Float(clock.lineCount - 1), by: 0.06) {
            inside(focusLineStates(clock, metrics, frame, Double(place), scroll: place), "dragged to \(place)")
        }
    }

    /// A tap anywhere on a line in sight (any row, the column's far end, the gap to its neighbour) goes to that line.
    private func everyLineTakesItsTap(_ what: String, _ lines: [FocusLineState], _ metrics: [FocusLineMetric],
                                      _ frame: FocusLyricFrame, _ file: StaticString, _ at: UInt) {
        func tap(_ x: Float, _ y: Float) -> FocusLyricTap? {
            focusLyricTap(lines, metrics, frame, x: x, y: y, start: { Double($0) * 5 })
        }
        func foot(_ l: FocusLineState) -> Float { l.y + metrics[l.index].heightDp * l.scale }
        func seen(_ l: FocusLineState, _ y: Float) -> Float { l.shown * (1 - l.soak) * focusLyricCut(y, frame) }
        let sight = lines.filter { seen($0, $0.y) > 0.5 }
        XCTAssertTrue(sight.contains { $0.rel == 0 }, what, file: file, line: at)
        for l in sight {
            var y = l.y + 0.5
            while y < foot(l), seen(l, y) > 0.5 {
                for x in [frame.lyricX - 8, frame.lyricX + 2, frame.lyricX + frame.lyricWidth / 2, frame.lyricX + frame.lyricWidth] {
                    let hit = tap(x, y)
                    XCTAssertEqual(l.index, hit?.line, "\(what): \(x), \(y)", file: file, line: at)
                    XCTAssertEqual(Double(l.index) * 5, hit?.startSec, file: file, line: at)
                }
                y += 4
            }
        }
        for l in lines where seen(l, l.y) < 0.2 && seen(l, foot(l)) < 0.2 {
            XCTAssertNotEqual(l.index, tap(frame.lyricX, (l.y + foot(l)) / 2)?.line, "\(what): faded", file: file, line: at)
        }
        XCTAssertNil(tap(frame.lyricX + frame.lyricWidth + 20, sight[0].y + 4), what, file: file, line: at)
    }

    func test_should_keepTheCurrentLineWhole_when_aSmallPhone() { check(Window(w: 375, h: 667, controls: 447, title: 565)) }
    func test_should_keepTheCurrentLineWhole_when_aPhone() { check(Window(w: 402, h: 874, controls: 620, title: 752)) }
    func test_should_keepTheCurrentLineWhole_when_aLargePhone() { check(Window(w: 440, h: 956, controls: 702, title: 834)) }
    func test_should_keepTheCurrentLineWhole_when_theTypeIsLarge() {
        check(Window(w: 402, h: 874, controls: 620, title: 752, type: 1.3))
    }
    func test_should_keepTheCurrentLineWhole_when_halfAnIPad() { check(Window(w: 507, h: 1032, controls: 778, title: 910)) }
    func test_should_keepTheCurrentLineWhole_when_anIPadInPortrait() { check(Window(w: 834, h: 1210, controls: 940, title: 1080)) }
    func test_should_keepTheCurrentLineWhole_when_aLargeIPadInPortrait() { check(Window(w: 1032, h: 1376, controls: 1100, title: 1245)) }
    func test_should_keepTheCurrentLineWhole_when_anIPadInLandscape() { check(Window(w: 1210, h: 834, controls: 740, title: 640, two: true)) }
    func test_should_keepTheCurrentLineWhole_when_aLargeIPadInLandscape() { check(Window(w: 1376, h: 1032, controls: 940, title: 830, two: true)) }

    // MARK: Two columns without lyrics

    func test_should_keepTheColumnClearOfTheCover_inEveryWindow() {
        for (w, h) in [(841, 701), (921, 528), (960, 600), (1280, 800), (1000, 500), (1210, 834), (1376, 1032), (981, 1032)]
            as [(Float, Float)] {
            let at = focusSoloLayout(w, h, textLeft: 24)
            let what = "\(w) x \(h)"
            XCTAssertEqual(0, at.cover[1], what)
            XCTAssertEqual(w - at.cover[2], at.cover[0], accuracy: 0.01, what)
            XCTAssertGreaterThanOrEqual(at.columnWidth, focusSoloColumnMin - 0.01, what)
            XCTAssertEqual(24, at.columnX, what)
            XCTAssertLessThanOrEqual(at.columnX + at.columnWidth, at.cover[0], what)
            XCTAssertLessThanOrEqual(at.cover[2], h, what)
        }
        // an 11-inch iPad on its side: the cover as high as the window (Android: x 376, side 834)
        XCTAssertEqual([376, 0, 834, 834], focusSoloLayout(1210, 834, textLeft: 48).cover)
    }

    func test_should_dissolveTowardTheType_only() {
        XCTAssertEqual([1, 0, 0, 0], focusSoloEdges(short: false))
        XCTAssertEqual([1, 0, 0, 1], focusSoloEdges(short: true))
    }

    func test_should_bringTheKeysInAfterTheLyricsMakeRoom() {
        XCTAssertEqual(1, focusKeysAlpha(0))
        XCTAssertEqual(0, focusKeysAlpha(0.7), accuracy: 1e-9)
        XCTAssertEqual(0, focusKeysAlpha(1))
        XCTAssertEqual(1, focusRoomShare(0.6))
    }

    func test_should_setTwoFactsAtMost_andOneOnAPhone() {
        let items = [("", "Harbor"), ("Producer", "A long name here"), ("Year", "2021"), ("Track", "2")]
        XCTAssertEqual(["A long name here", "2021", "2"], FocusInkAbout.facts(items.map { ($0.0, $0.1) }, single: true).map(\.value))
        XCTAssertEqual(["Harbor", "2", "2021", "A long name here"], FocusInkAbout.facts(items.map { ($0.0, $0.1) }, single: false).map(\.value))
        XCTAssertEqual(2, FocusInkAbout.rows(height: 200, rowHeight: 28, single: false))
        XCTAssertEqual(1, FocusInkAbout.rows(height: 58, rowHeight: 44, single: false))
        XCTAssertEqual(1, FocusInkAbout.rows(height: 200, rowHeight: 28, single: true))
    }
}
