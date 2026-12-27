import CoreGraphics
import Foundation

/*
 * Where every piece of the Inbox's wall lies (Inbox v3.1; Android ui/inbox/InboxWallPlan.kt): each day's covers in
 * columns of equal squares, the newest of today four squares large on a window with room for it. Pure numbers in
 * points, so the page, the flights and the tests read the same places.
 */

/// The wall's measures for one page: its columns, a square's side ([cell]), and the spaces between.
struct InboxWallMetrics: Equatable {
    var width: CGFloat
    var edge: CGFloat = 16
    var lane: CGFloat = 12
    var columns: Int
    var cell: CGFloat
    /// The words under a square: the air above them and their two lines.
    var words: CGFloat
    var rowGap: CGFloat = 28
    var dayGap: CGFloat = 40
    var dayHeading: CGFloat = 44
    var top: CGFloat = 28
    /// The newest piece of today may be two squares by two.
    var hero = false
    var rtl = false

    var row: CGFloat { cell + words + rowGap }
    var heroSide: CGFloat { cell * 2 + lane }

    /// The words under a square start this far below it.
    static let wordsGap: CGFloat = 12

    /// The wall in a page [width] wide and [height] high. [title], [byline], [heading]: the lines' heights as the
    /// text size has them; [wide]: not a phone held upright; [compactHeight]: a phone on its side.
    static func of(width: CGFloat, height: CGFloat, title: CGFloat, byline: CGFloat, heading: CGFloat,
                   wide: Bool, compactHeight: Bool, rtl: Bool) -> InboxWallMetrics {
        let roomy = wide && !compactHeight && width >= 560
        let lane: CGFloat = roomy ? 24 : 12
        let words = wordsGap + title + byline
        let columns = columns(width: width - 32, lane: lane, viewportHeight: height, words: words, compactHeight: compactHeight)
        let cell = max(1, (width - 32 - lane * CGFloat(columns - 1)) / CGFloat(columns))
        return InboxWallMetrics(width: width, lane: lane, columns: columns, cell: cell, words: words,
                                dayHeading: max(44, heading + 16), hero: roomy, rtl: rtl)
    }

    /// The number of columns for [width] of wall: two on a phone, three on a tablet held upright, then by the width.
    /// A short window keeps its squares small enough for a whole row to be seen.
    static func columns(width: CGFloat, lane: CGFloat, viewportHeight: CGFloat, words: CGFloat, compactHeight: Bool) -> Int {
        if compactHeight {
            let side = max(96, viewportHeight - words - 40)
            return max(2, Int(((width + lane) / (side + lane)).rounded(.up)))
        }
        if width < 600 { return 2 }
        return max(3, Int(((width + lane) / wideCell).rounded()))
    }

    /// A wide page's square and the lane after it: about what a 1280 wide window's five columns come to.
    private static let wideCell: CGFloat = 248
}

/// A piece's place: its square's top left and side ([k]); [day] its day, [row] and [column] in it. x is the screen's
/// own (mirrored in a right-to-left layout).
struct InboxSlot: Equatable {
    var id: String
    var x: CGFloat
    var y: CGFloat
    var k: CGFloat
    var hero: Bool
    var day: Date
    var row: Int
    var column: Int
}

struct InboxHeading: Equatable {
    var day: Date
    var y: CGFloat
}

struct InboxWallPlan: Equatable {
    var metrics: InboxWallMetrics
    var slots: [InboxSlot]
    var headings: [InboxHeading]
    var height: CGFloat

    /// The plan for [days] (newest first). [today] is the day whose newest piece may be large.
    @MainActor
    static func make(_ metrics: InboxWallMetrics, days: [(day: Date, ids: [String])], today: Date,
                     shelves: InboxShelves) -> InboxWallPlan {
        var slots: [InboxSlot] = []
        var headings: [InboxHeading] = []
        var y = metrics.top
        for (day, ids) in days where !ids.isEmpty {
            headings.append(InboxHeading(day: day, y: y))
            y += metrics.dayHeading
            let hero = metrics.hero && day == today && ids.count > 2 && metrics.columns > 2
            let cells = shelves.place(ids, columns: metrics.columns, hero: hero)
            var last = 0
            for (i, id) in ids.enumerated() {
                let (column, row) = cells[i]
                let big = hero && i == 0
                let k = big ? metrics.heroSide : metrics.cell
                let left = metrics.edge + CGFloat(column) * (metrics.cell + metrics.lane)
                slots.append(InboxSlot(id: id, x: metrics.rtl ? metrics.width - left - k : left,
                                       y: y + CGFloat(row) * metrics.row, k: k, hero: big, day: day, row: row, column: column))
                last = max(last, row + (big ? 1 : 0))
            }
            y += CGFloat(last + 1) * metrics.row - metrics.rowGap + metrics.dayGap
        }
        return InboxWallPlan(metrics: metrics, slots: slots, headings: headings, height: slots.isEmpty ? 0 : y)
    }
}

/// The columns remember their pieces: one that comes in pushes its own column down, one that leaves lets its own
/// close up, and nothing jumps from a row to another. Kept per number of columns, and apart for a wall with a large
/// piece, so turning an iPad and turning it back finds every piece where it was.
@MainActor
final class InboxShelves {
    private struct Key: Hashable { var columns: Int; var hero: Bool }
    private var memory: [Key: [String: Int]] = [:]

    /// Column and row of each of [ids]; with [hero], the first takes the first two columns' first two rows.
    func place(_ ids: [String], columns count: Int, hero: Bool) -> [(column: Int, row: Int)] {
        let key = Key(columns: count, hero: hero)
        var known = memory[key] ?? [:]
        func taken(_ c: Int) -> Int { hero && c < 2 ? 2 : 0 }
        var length = (0..<count).map(taken)
        var column = [Int](repeating: -1, count: ids.count)
        for (i, id) in ids.enumerated() {
            if hero && i == 0 {
                known[id] = nil
                column[i] = 0
            } else if let c = known[id], c < count {
                length[c] += 1
                column[i] = c
            }
        }
        func lowest() -> Int { length.indices.min { length[$0] < length[$1] } ?? 0 }
        for i in ids.indices where column[i] < 0 {
            let c = lowest()
            column[i] = c
            length[c] += 1
        }
        // No column more than one piece longer than another: the last of the longest moves over.
        while true {
            let most = length.max() ?? 0
            let high = length.lastIndex(of: most) ?? 0
            let low = lowest()
            if length[high] - length[low] <= 1 { break }
            guard let i = column.lastIndex(of: high), i >= (hero ? 1 : 0) else { break }
            column[i] = low
            length[high] -= 1
            length[low] += 1
        }
        var next = (0..<count).map(taken)
        var out: [(column: Int, row: Int)] = []
        for (i, id) in ids.enumerated() {
            if hero && i == 0 {
                out.append((0, 0))
            } else {
                known[id] = column[i]
                out.append((column[i], next[column[i]]))
                next[column[i]] += 1
            }
        }
        memory[key] = known
        return out
    }
}
