import Foundation

// Jump Back In on the two-column grid (Android ui/home/HomeGridJbi.kt, owner 2026-11-27, 「三个这个摆成一排，零
// 作用」): a half cell showed nothing but memory 1×2s, one to a row. The shelf comes signal cards first, and the
// grid packed that list row-major with no signal budget: at three cover columns each 1×2 left one column the next
// 1×2 didn't fit, so every unit row was a 1×2 and a hole, and the covers never came. Here the grid seats it by the
// shelf's own rules: the signal budget of the phone and the templated panes (`jbiSignalLimit`,
// `jbiSparseSignalLimit`), never more than a quarter of the cells and one to a row, a single one in a half; each
// sits in its row's right-hand lane (its copy ends the row, as the templates prefer), the next on the left, spread
// down the rows (`jbiSpreadRows`); covers fill every other cell in reading order, so no row has a hole while
// covers last.

extension HomeGrid {
    private static let jbiSignalSpan = 2
    private static let jbiSignalMinColumns = 3
    private static let jbiCellsPerSignal = 4

    /// Signal cards (rating / note 1×2s) Jump Back In takes on a grid of [columns] × [units] with [covers]
    /// covers to hand (Android `homeGridJbiSignalLimit`): `jbiSignalLimit` and `jbiSparseSignalLimit`, at most
    /// a quarter of the cells (a single row of three or four is all covers), one to a row, and one in a [half]
    /// cell. None on fewer than three columns: a 1×2 there would be the whole row. Pure.
    static func jbiSignalLimit(columns: Int, units: Int, covers: Int, half: Bool) -> Int {
        guard columns >= jbiSignalMinColumns, units >= 1 else { return 0 }
        let cells = columns * units
        let limit = min(HomeRowPresets.jbiSignalLimit(rows: units, cells: cells),
                        jbiSparseSignalLimit(covers: covers, columns: columns),
                        (cells - 1) / jbiCellsPerSignal,
                        units)
        return half ? min(limit, 1) : limit
    }

    /// Cards ([signal] true for a 1×2 signal card; the shelf's order: signals first, then covers by rank) seated
    /// on [columns] × [units] cells, each slot's `index` pointing into the cards (Android `homeGridJbiSeat`): the
    /// signals the budget allows, spread down the rows and alternating right-hand lane / left; covers row-major
    /// around them. The others wait for a larger count. Pure.
    static func jbiSeat(signal: [Bool], columns: Int, units: Int, half: Bool) -> [Slot] {
        let cols = max(columns, 1)
        let rows = max(units, 1)
        let covers = signal.indices.filter { !signal[$0] }
        let signals = signal.indices.filter { signal[$0] }
        let count = min(signals.count, jbiSignalLimit(columns: cols, units: rows, covers: covers.count, half: half))
        // A short shelf spreads its signals over the rows it fills, not over empty ones.
        let filled = min(max((count * jbiSignalSpan + covers.count + cols - 1) / cols, 1), rows)
        let signalRows = jbiSpreadRows(count: count, rows: filled)
        var taken = Array(repeating: Array(repeating: false, count: cols), count: rows)
        var out: [Slot] = []
        for k in 0..<count {
            let row = signalRows[k]
            let column = k % 2 == 0 ? cols - jbiSignalSpan : 0
            taken[row][column] = true
            taken[row][column + 1] = true
            out.append(Slot(index: signals[k], row: row, column: column, span: jbiSignalSpan))
        }
        var next = covers.makeIterator()
        outer: for r in 0..<rows {
            for c in 0..<cols where !taken[r][c] {
                guard let i = next.next() else { break outer }
                out.append(Slot(index: i, row: r, column: c, span: 1))
            }
        }
        return out.sorted { ($0.row, $0.column) < ($1.row, $1.column) }
    }

    /// The rows [count] cards take on a shelf of [rows] rows, spread evenly (Android `jbiSpreadRows`): card `i` on
    /// row ⌈i × rows ÷ count⌉, the first on the top row, never two on one row; more cards than rows, one per row
    /// from the top. Pure.
    static func jbiSpreadRows(count: Int, rows: Int) -> [Int] {
        guard count > 0 else { return [] }
        if count > rows { return Array(0..<count) }
        return (0..<count).map { i in (i * rows + count - 1) / count }
    }
}
