import XCTest
@testable import Yoin

/// Android #378 (owner 2026-11-27) on iOS: two-column Jump Back In seated by the shelf's budget
/// (HomeGridJbi.swift, Android HomeGridJbiTest), the pinched list's staggered morph (HomeEditList.swift,
/// Android HomeEditListMorphTest), the greeting's balanced lines and the intro's order (HomeGreetingLine.swift).
@MainActor
final class HomePass1127Tests: XCTestCase {
    // MARK: Jump Back In on the grid

    /// The shelf's order: every signal first, then covers.
    private func shelf(signals: Int = 6, covers: Int = 40) -> [Bool] {
        Array(repeating: true, count: signals) + Array(repeating: false, count: covers)
    }

    private func signals(_ slots: [HomeGrid.Slot], _ cards: [Bool]) -> Int { slots.filter { cards[$0.index] }.count }

    private func assertNoHoles(_ slots: [HomeGrid.Slot], columns: Int, units: Int, file: StaticString = #filePath, line: UInt = #line) {
        var taken = Array(repeating: Array(repeating: false, count: columns), count: units)
        for slot in slots {
            for c in slot.column..<(slot.column + slot.span) {
                XCTAssertFalse(taken[slot.row][c], "overlap at \(slot.row),\(c)", file: file, line: line)
                taken[slot.row][c] = true
            }
        }
        for (r, row) in taken.enumerated() { XCTAssertTrue(row.allSatisfy { $0 }, "hole in row \(r): \(row)", file: file, line: line) }
    }

    /// Halves: Fold inner (398), the 840 boundary (378), ~410, Pixel Tablet landscape (598).
    private let halves: [CGFloat] = [378, 398, 410, 598]
    private let fullRows: [CGFloat] = [776, 816, 1216]

    func test_should_seatOneSignalAtMostAndMostlyCovers_when_jbiIsAHalfCell() {
        let cards = shelf()
        for width in halves {
            let columns = HomeGrid.columns(width: width)
            XCTAssertGreaterThanOrEqual(columns, 3, "\(width)")
            for units in 1...4 {
                let slots = HomeGrid.jbiSeat(signal: cards, columns: columns, units: units, half: true)
                let s = signals(slots, cards)
                XCTAssertLessThanOrEqual(s, 1, "\(width) × \(units)")
                XCTAssertGreaterThan(slots.count - s, s * 2, "\(width) × \(units)")
                assertNoHoles(slots, columns: columns, units: units)
            }
        }
    }

    func test_should_beAllCovers_when_aHalfIsOneUnitOfThreeColumns() {
        let cards = shelf()
        let slots = HomeGrid.jbiSeat(signal: cards, columns: HomeGrid.columns(width: 398), units: 1, half: true)
        XCTAssertEqual(signals(slots, cards), 0)
        XCTAssertEqual(slots.count, 3)
    }

    func test_should_keepOneSignal_when_theTabletHalfIsOneUnit() {
        let cards = shelf()
        let columns = HomeGrid.columns(width: 598)
        XCTAssertEqual(columns, 5)
        let slots = HomeGrid.jbiSeat(signal: cards, columns: columns, units: 1, half: true)
        XCTAssertEqual(signals(slots, cards), 1)
        // In the right-hand lane: its copy ends the row.
        XCTAssertEqual(slots.first { cards[$0.index] }?.column, columns - 2)
        assertNoHoles(slots, columns: columns, units: 1)
    }

    func test_should_followTheShelfBudget_when_jbiIsAFullRow() {
        let cards = shelf()
        for width in fullRows {
            let columns = HomeGrid.columns(width: width)
            for units in 1...4 {
                let slots = HomeGrid.jbiSeat(signal: cards, columns: columns, units: units, half: false)
                let s = signals(slots, cards)
                let budget = min(HomeRowPresets.jbiSignalLimit(rows: units, cells: columns * units), units)
                XCTAssertLessThanOrEqual(s, budget, "\(width) × \(units)")
                XCTAssertGreaterThanOrEqual(s, 1, "\(width) × \(units)")
                let perRow = Dictionary(grouping: slots.filter { cards[$0.index] }, by: \.row)
                XCTAssertTrue(perRow.values.allSatisfy { $0.count == 1 })
                assertNoHoles(slots, columns: columns, units: units)
            }
        }
    }

    func test_should_spreadSignalsDownTheRows_when_aFullRowTakesTwo() {
        let cards = shelf()
        let columns = HomeGrid.columns(width: 1216)
        let slots = HomeGrid.jbiSeat(signal: cards, columns: columns, units: 4, half: false)
        let s = slots.filter { cards[$0.index] }
        XCTAssertGreaterThanOrEqual(s.count, 2)
        let first = s.first { $0.index == 0 }!, second = s.first { $0.index == 1 }!
        XCTAssertEqual(first.row, 0)
        XCTAssertEqual(first.column, columns - 2)
        XCTAssertEqual(second.column, 0)
        XCTAssertGreaterThan(second.row, 0)
    }

    func test_should_seatOnlyCovers_when_thereAreNoSignals() {
        let cards = shelf(signals: 0, covers: 12)
        let slots = HomeGrid.jbiSeat(signal: cards, columns: 3, units: 3, half: true)
        XCTAssertEqual(slots.map(\.index), Array(0..<9))
    }

    func test_should_pointEveryCellIntoTheCards_when_theShelfIsShort() {
        let cards = shelf(signals: 3, covers: 2)
        let slots = HomeGrid.jbiSeat(signal: cards, columns: 5, units: 3, half: true)
        XCTAssertEqual(Set(slots.map(\.index)).count, slots.count)
        XCTAssertTrue(slots.allSatisfy { cards.indices.contains($0.index) })
        XCTAssertLessThanOrEqual(signals(slots, cards), 1)
    }

    func test_should_takeNoSignal_when_theGridHasTwoColumns() {
        XCTAssertEqual(HomeGrid.jbiSignalLimit(columns: 2, units: 4, covers: 40, half: false), 0)
    }

    func test_should_spreadRowsEvenly_when_fewerCardsThanRows() {
        XCTAssertEqual(HomeGrid.jbiSpreadRows(count: 2, rows: 4), [0, 2])
        XCTAssertEqual(HomeGrid.jbiSpreadRows(count: 3, rows: 2), [0, 1, 2])
        XCTAssertEqual(HomeGrid.jbiSpreadRows(count: 0, rows: 3), [])
    }

    // MARK: The pinched list's morph

    func test_should_restAtBothEnds_when_theListIsOffOrOn() {
        for lane: CGFloat in [0, 0.3, 1] {
            XCTAssertEqual(HomeListMorph.morph(progress: 0, lane: lane), 0)
            XCTAssertEqual(HomeListMorph.morph(progress: 1, lane: lane), 1, accuracy: 1e-6)
        }
    }

    func test_should_foldTopBlocksFirst_when_theListIsOnItsWay() {
        let top = HomeListMorph.morph(progress: 0.4, lane: 0)
        let middle = HomeListMorph.morph(progress: 0.4, lane: 0.5)
        let bottom = HomeListMorph.morph(progress: 0.4, lane: 1)
        XCTAssertTrue(top > middle && middle > bottom)
        XCTAssertEqual(HomeListMorph.morph(progress: HomeListMorph.spread, lane: 1), 0, accuracy: 1e-6)
        XCTAssertEqual(HomeListMorph.morph(progress: 1 - HomeListMorph.spread, lane: 0), 1, accuracy: 1e-6)
    }

    func test_should_carryTheSpringsOvershoot_when_theListPassesOne() {
        XCTAssertGreaterThan(HomeListMorph.morph(progress: 1.02, lane: 0.5), 1)
        XCTAssertEqual(HomeListMorph.morph(progress: -0.03, lane: 0), 0)
    }

    func test_should_placeTheLane_when_aRowSitsInTheScrollArea() {
        XCTAssertEqual(HomeListMorph.lane(top: 50, area: (100, 1100)), 0)
        XCTAssertEqual(HomeListMorph.lane(top: 600, area: (100, 1100)), 0.5, accuracy: 1e-6)
        XCTAssertEqual(HomeListMorph.lane(top: 2000, area: (100, 1100)), 1)
        XCTAssertEqual(HomeListMorph.lane(top: 600, area: (500, 500)), 0)
    }

    func test_should_growThePlateFromItsBlock_when_theFoldRuns() {
        let own = CGRect(x: 0, y: 300, width: 360, height: 64)
        let band = CGRect(x: 0, y: 100, width: 360, height: 200)
        let start = HomeListMorph.plate(e: 0, own: own, band: band, below: false)
        XCTAssertEqual(start.rect, CGRect(x: -8, y: -206, width: 376, height: 212))
        XCTAssertEqual(HomeListMorph.plate(e: 1, own: own, band: band, below: false).rect, CGRect(x: 0, y: 0, width: 360, height: 64))
        // Off screen below: it rises from three quarters of a strip under its place.
        XCTAssertEqual(HomeListMorph.plate(e: 0, own: own, band: nil, below: true).rect.minY, 48)
    }

    // MARK: The header

    func test_should_balanceTwoLines_when_theGreetingWraps() {
        // A text 300 wide on one line, offered 200: two lines; the narrowest width keeping two lines is ≥ 150.
        let width = BalancedLinesLayout.balancedWidth(offered: 200, natural: 300) { $0 >= 162 }
        XCTAssertEqual(width, 162, accuracy: 1)
        // It never goes past what it is offered.
        XCTAssertEqual(BalancedLinesLayout.balancedWidth(offered: 200.4, natural: 300) { $0 >= 200.4 }, 200.4, accuracy: 0.01)
    }

    func test_should_riseTitleBeforeGreeting_when_theIntroPlays() {
        XCTAssertEqual(HomeIntro.titleAfterExit, 0.100)
        XCTAssertEqual(HomeIntro.greetingAfterTitle, 0.080)
        XCTAssertEqual(HomeGreetingMetrics.maxLines, 2)
        XCTAssertEqual(HomeGreetingMetrics.endGap, 8)
    }
}
