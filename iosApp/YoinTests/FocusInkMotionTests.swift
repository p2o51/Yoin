import XCTest
@testable import Yoin

/// Android FocusInkMotionTest: Focus v15's line timing and track change, against the prototype's `frame()` /
/// `trStep()` rules.
final class FocusInkMotionTests: XCTestCase {
    /// The prototype's own clock: a line every 4.6 s.
    private struct FixedClock: FocusSongClock {
        var lineCount: Int
        var lineSec = 4.6
        func startSec(_ i: Int) -> Double { Double(i) * lineSec }
    }

    private struct ListClock: FocusSongClock {
        var starts: [Double]
        var lineCount: Int { starts.count }
        func startSec(_ i: Int) -> Double { starts[i] }
    }

    private let clock = FixedClock(lineCount: 20)
    private let metrics = [FocusLineMetric](repeating: FocusLineMetric(heightDp: 27 * 1.24, widthDp: 200), count: 20)
    /// The prototype's phone (412 × 915): window from 495, PAUSE row at 694.
    private let frame = FocusLyricFrame(winTop: 495, winBottom: 808, row1: 694, lyricX: 28, lyricWidth: 356)

    private func at(_ t: Double, reduced: Bool = false, track: FocusTrackPhase = .none) -> [FocusLineState] {
        focusLineStates(clock, metrics, frame, t, reducedMotion: reduced, track: track)
    }

    func test_should_easeAndSmoothstep_when_likeThePrototype() {
        XCTAssertEqual(0.0, focusEase(0.0))
        XCTAssertEqual(1.0, focusEase(1.0))
        XCTAssertEqual(1 - 0.125, focusEase(0.5), accuracy: 1e-12)
        XCTAssertEqual(0.5, sstep(0, 1, 0.5), accuracy: 1e-12)
        XCTAssertEqual(1.0, sstep(0, 0.16, 0.5))
    }

    func test_should_keepThreeSungLinesAndTheFullTabletWindow() {
        var tablet = frame
        tablet.winTop = 90
        tablet.winBottom = 735
        tablet.row1 = 711
        tablet.history = 3
        tablet.edgeFade = 1
        let lines = focusLineStates(clock, metrics, tablet, clock.startSec(5) + 0.2)
        XCTAssertTrue(lines.first { $0.rel == -4 }!.exitOn)
        XCTAssertEqual(3, lines.filter { (-3 ... -1).contains($0.rel) && !$0.exitOn }.count)
        XCTAssertTrue(lines.contains { $0.rel >= 7 })
        let settled = focusLineStates(clock, metrics, tablet, clock.startSec(5) + 2)
        XCTAssertEqual(90, settled.first { $0.rel == -3 }!.y, accuracy: 0.01)
        tablet.history = 1
        let original = focusLineStates(clock, metrics, tablet, clock.startSec(5) + 2)
        let step = metrics[0].heightDp * 0.875 + Float(FocusInkParams.gap)
        XCTAssertEqual(original.first { $0.rel == 0 }!.y + 2 * step, settled.first { $0.rel == 0 }!.y, accuracy: 0.01)
    }

    func test_should_keepDenseLinesContinuous_andLimitOverlappingExits() {
        for interval in [0.4, 0.6, 0.8, 1.0] {
            let fast = FixedClock(lineCount: metrics.count, lineSec: interval)
            let change = fast.startSec(10)
            let before = focusLineStates(fast, metrics, frame, change - 1e-6)
            let after = focusLineStates(fast, metrics, frame, change)
            for line in after where (7...11).contains(line.index) {
                let previous = before.first { $0.index == line.index }!
                XCTAssertEqual(previous.y, line.y, accuracy: 0.001)
                XCTAssertEqual(previous.scale, line.scale, accuracy: 0.001)
            }
            XCTAssertLessThanOrEqual(after.filter(\.exitOn).count, 2)
            XCTAssertTrue(after.filter(\.exitOn).allSatisfy { $0.stirStrength < 1 })
        }
    }

    func test_should_keepALineTooTallToWait_offTheTitle_when_itBecomesTheCurrentOne() {
        // (a system type of 200 %: eight rows, taller than the window over the title)
        var tall = metrics
        tall[1] = FocusLineMetric(heightDp: 340, widthDp: 300)
        var phone = frame
        phone.wholePhraseEntry = true
        phone.topGone = 420
        let from = clock.startSec(1)
        for step in 0...200 {
            let line = focusLineStates(clock, tall, phone, from + Double(step) * 0.01).first { $0.index == 1 }!
            let over = line.y + tall[1].heightDp * line.scale - phone.winBottom
            if over > 20 { XCTAssertLessThan(line.opacityIn, 0.05, "over the title by \(over) at \(step * 10) ms") }
        }
        let rest = focusLineStates(clock, tall, phone, from + 2.5).first { $0.index == 1 }!
        XCTAssertEqual(1, rest.opacityIn, accuracy: 0.001)
        XCTAssertLessThanOrEqual(rest.y + tall[1].heightDp, phone.winBottom)
    }

    func test_should_showTheCurrentLine_whateverTheHeightOfTheOneBefore() {
        var tall = metrics
        for i in 3...5 { tall[i] = FocusLineMetric(heightDp: 460, widthDp: 300) }
        var phone = frame
        phone.wholePhraseEntry = true
        phone.topGone = 420
        for i in 3...6 {
            // (coming up from under the one before, never down from over the cover)
            let first = (1...150).lazy.compactMap { step in
                focusLineStates(self.clock, tall, phone, self.clock.startSec(i) + Double(step) * 0.01)
                    .first { $0.index == i && $0.opacityIn > 0.05 }
            }.first!
            let line = focusLineStates(clock, tall, phone, clock.startSec(i) + 2.5).first { $0.rel == 0 }!
            XCTAssertEqual(i, line.index)
            XCTAssertGreaterThanOrEqual(first.y, line.y - 1)
            XCTAssertEqual(1, line.opacityIn, accuracy: 0.001)
            XCTAssertLessThanOrEqual(line.y + tall[i].heightDp, phone.winBottom)
        }
    }

    func test_should_restTheJustSungLineAtTheWindowTop_when_theScrollHasSettled() {
        let lines = at(5 * 4.6 + FocusInkParams.scrollSec + 0.1)
        let sung = lines.first { $0.rel == -1 }!
        let current = lines.first { $0.rel == 0 }!
        XCTAssertEqual(495, sung.y, accuracy: 0.01)
        XCTAssertEqual(1, current.cur, accuracy: 1e-6)
        XCTAssertEqual(1, current.scale, accuracy: 1e-6)
        XCTAssertEqual(0, sung.cur, accuracy: 1e-6)
        let sR = Float(FocusInkParams.fsRest / FocusInkParams.fsActive)
        XCTAssertEqual(495 + 27 * 1.24 * sR + 13, current.y, accuracy: 0.01)
    }

    func test_should_bleedTheLeavingLineInPlaceAtOnce_when_aLineChanges() {
        let lines = at(5 * 4.6 + 0.1)
        let leaving = lines.first { $0.rel == -2 }!
        XCTAssertTrue(leaving.exitOn)
        XCTAssertEqual(Float(0.1 / FocusInkParams.exitDur), leaving.soak, accuracy: 1e-6)
        XCTAssertEqual(Float(sstep(0, 0.16, 0.1)), leaving.start, accuracy: 1e-6)
        XCTAssertGreaterThan(leaving.advX, 0)
        let later = at(5 * 4.6 + FocusInkParams.exitDur + 0.05)
        XCTAssertTrue(later.allSatisfy { !($0.index == leaving.index && $0.rel <= -3) })
    }

    func test_should_gatherTheNewLineOutOfTheInk_when_itRisesBehindThePauseRow() {
        let early = at(5 * 4.6 + 0.1).filter { $0.entry > 0 }
        XCTAssertEqual(1, early.count)
        let entering = early[0]
        XCTAssertGreaterThanOrEqual(entering.rel, 1)
        let settled = at(5 * 4.6 + FocusInkParams.enDur + 0.01).first { $0.index == entering.index }!
        XCTAssertEqual(0, settled.entry)
        XCTAssertTrue(at(5 * 4.6 + 2.0).allSatisfy { $0.rel < 1 || $0.y < frame.row1 + Float(FocusInkParams.emerge) })
    }

    func test_should_flattenToTheHierarchy_when_r3() {
        let lines = at(5 * 4.6 + 2.0)
        XCTAssertEqual(0, lines.first { $0.rel == 0 }!.tone)
        XCTAssertEqual(0.05, lines.first { $0.rel == 1 }!.tone)
        XCTAssertEqual(0.09, lines.first { $0.rel == -1 }!.tone, accuracy: 1e-6)
        XCTAssertEqual(0.05, lines.first { $0.rel == 2 }!.tone)
        XCTAssertEqual(0.09, lines.first { $0.rel == 3 }!.tone, accuracy: 1e-6)
    }

    func test_should_showAStillFrame_when_motionIsReduced() {
        let lines = at(5 * 4.6 + 0.05, reduced: true)
        XCTAssertEqual(1, lines.first { $0.rel == 0 }!.cur)
        XCTAssertTrue(lines.filter { $0.rel <= -2 }.allSatisfy { $0.soak == 1 })
        XCTAssertTrue(lines.allSatisfy { $0.entry == 0 })
    }

    func test_should_followRealTimestamps_when_linesAreUneven() {
        let uneven = ListClock(starts: [0, 1, 1.5, 6, 7])
        XCTAssertEqual(-1, uneven.lineAt(-0.5))
        XCTAssertEqual(2, uneven.lineAt(1.7))
        XCTAssertEqual(4, uneven.lineAt(99))
        let lines = focusLineStates(uneven, Array(repeating: metrics[0], count: 5), frame, 2.0)
        XCTAssertEqual(Float(0.5 / FocusInkParams.exitDur), lines.first { $0.index == 0 }!.soak, accuracy: 1e-6)
    }

    func test_should_letGoThenGather_when_theTrackChanges() {
        let tc = FocusTrackChange()
        tc.request(1)
        XCTAssertTrue(tc.begin(reducedMotion: false))
        var swaps = 0
        var t = 0.0
        while tc.on && t < 5 {
            if tc.step(1 / 60.0) {
                swaps += 1
                XCTAssertEqual(FocusInkParams.swapAt, tc.m, accuracy: 0.02)
                XCTAssertEqual(-0.15, tc.paletteSpread, accuracy: 0.01)
            }
            t += 1 / 60.0
        }
        XCTAssertEqual(1, swaps)
        XCTAssertEqual(FocusInkParams.trDur, t, accuracy: 0.05)
        XCTAssertTrue(tc.lingerOn)
        while tc.linger < FocusInkParams.trLinger * 0.16 { tc.step(1 / 60.0) }
        XCTAssertEqual(-0.15 + 1.3 * 0.66, tc.paletteSpread, accuracy: 0.02)
        for _ in 0..<Int(FocusInkParams.trLinger * 60) { tc.step(1 / 60.0) }
        XCTAssertFalse(tc.lingerOn)
        XCTAssertEqual(2, tc.paletteSpread)
        XCTAssertEqual(FocusInkParams.trSpin, tc.spin, accuracy: 1e-3)
    }

    func test_should_staggerTheOldWordsAndTheNew_when_theTrackChanges() {
        let lines = at(5 * 4.6 + 2.0, track: FocusTrackPhase(old: true, m: 0.3))
        XCTAssertTrue(lines.allSatisfy(\.exitOn))
        let sung = lines.first { $0.rel == -1 }!
        let next = lines.first { $0.rel == 1 }!
        XCTAssertGreaterThan(sung.soak, next.soak)
        let gathering = at(0.9, track: FocusTrackPhase(new: true, m: 0.8))
        XCTAssertTrue(gathering.filter { $0.rel >= -1 }.allSatisfy { $0.trackEntry && $0.entry > 0 })
    }

    func test_should_cutWithoutAnimation_when_reducedMotionBeginsAChange() {
        let tc = FocusTrackChange()
        XCTAssertTrue(tc.begin(reducedMotion: true))
        XCTAssertFalse(tc.on)
        XCTAssertEqual(FocusTrackPhase.none, tc.phase)
    }

    func test_should_hashLikeThePrototype_when_seeding() {
        XCTAssertEqual(Int32(bitPattern: 0x811C_9DC5), focusHash(""))
        XCTAssertEqual(Int32(bitPattern: 0xE40C_292C), focusHash("a"))
    }

    func test_should_growTheWetLinesQuad_when_itsInkDrifts() {
        let lines = at(5 * 4.6 + 1.0)
        let leaving = lines.first { $0.rel == -2 }!
        let box = focusLineBox(leaving, metrics[leaving.index], frame, 2.625)
        let quad = focusLineQuad(box, leaving)
        XCTAssertGreaterThan(quad[2], box[2] + 48)
        let still = lines.first { $0.rel == 0 }!
        let b2 = focusLineBox(still, metrics[still.index], frame, 2.625)
        XCTAssertEqual(focusLineQuad(b2, still), b2)
        XCTAssertNil(lines.first { $0.y > frame.winBottom + 10 })
    }
}
