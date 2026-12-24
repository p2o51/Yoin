import Foundation

/*
 * Lyric line layout for Focus v15 (Android FocusInkText.kt, the prototype's `buildAtlas` wrap): lines wrap at the
 * CURRENT line's size and weight, so a line keeps the same rows when it shrinks back to the rest size.
 */

/// Width of a text in points at the current line's size and weight.
typealias FocusTextMeasure = (String) -> Float

/// The current line's type size (pt, before the font scale) for a lyric column; the rest keep 7:8 of it. A phone upright:
/// 20.8 / 18.2; another narrow column 22.4 / 19.6; else 25.6 / 22.4.
func focusActiveSize(_ columnWidthDp: Float, portraitPhone: Bool = false) -> Double {
    portraitPhone ? 20.8 : FocusInkParams.fsActive * (columnWidthDp < 420 ? 0.875 : 1)
}

/// One lyric line laid out: its rows and its block size at the current size.
struct FocusLineLayout: Equatable, Sendable {
    var rows: [String]
    var metric: FocusLineMetric
}

/// The prototype's greedy wrap (Android focusWrap): words where the text has spaces, else characters. A single word
/// wider than the column is broken into characters too; between CJK characters a row neither starts with closing
/// punctuation nor ends on an opening mark, and a Latin word among them stays whole; a short last row is evened out
/// with the rows before it.
func focusWrap(_ text: String, _ maxWidthDp: Float, _ measure: FocusTextMeasure) -> [String] {
    let hasSpace = text.contains { $0.isWhitespace }
    func pieces(_ word: String) -> [String] {
        focusCjkUnits(word).flatMap { measure($0) > maxWidthDp ? $0.map(String.init) : [$0] }
    }
    let tokens = hasSpace ? focusSplitKeepingSpaces(text) : pieces(text)
    var rows: [String] = []
    var cur = ""
    func push(_ t: String) {
        let tr = cur + t
        if measure(focusTrim(tr)) > maxWidthDp && !focusIsBlank(cur) {
            rows.append(focusTrim(cur))
            cur = focusTrimStart(t)
        } else {
            cur = tr
        }
    }
    for w in tokens {
        if hasSpace && !focusIsBlank(w) && measure(w) > maxWidthDp {
            pieces(w).forEach(push)
        } else {
            push(w)
        }
    }
    rows.append(focusTrim(cur))
    // A short word (or a character or two) stranded on the last row: break the lines again, evenly, over the same
    // number of rows.
    guard rows.count >= 2, let lastRow = rows.last, !lastRow.contains(where: { $0.isWhitespace }),
          measure(lastRow) < maxWidthDp * 0.35 else { return rows }
    // only the rows broken at a space or between CJK characters: a break inside a word that needed character
    // wrapping stays
    let end = focusTrim(text)
    var from = rows.count - 1
    var tail = lastRow
    while from > 0 {
        let before = rows[from - 1]
        if end.hasSuffix("\(before) \(tail)") {
            tail = "\(before) \(tail)"
        } else if end.hasSuffix(before + tail), before.last.map(focusIsCjk) == true || tail.first.map(focusIsCjk) == true {
            tail = before + tail
        } else {
            break
        }
        from -= 1
    }
    if from < rows.count - 1 {
        for (i, row) in focusEvenRows(tail, rows.count - from, maxWidthDp, measure).enumerated() { rows[from + i] = row }
    }
    return rows
}

/// Han, kana and their full-width punctuation: a row may break beside one. (Hangul breaks at its spaces.)
private func focusIsCjk(_ c: Character) -> Bool {
    guard let v = c.unicodeScalars.first?.value else { return false }
    return (0x2E80...0x30FF).contains(v) || (0x31F0...0x31FF).contains(v) || (0x3400...0x4DBF).contains(v)
        || (0x4E00...0x9FFF).contains(v) || (0xF900...0xFAFF).contains(v) || (0xFF00...0xFFEF).contains(v) || v > 0xFFFF
}

/// No row starts with these: closing marks, and in Japanese the small kana and the long-vowel mark.
private let focusNoRowStart = Set("、。，．！？；：）」』】》〉〕］｝”’…‥・ー々ぁぃぅぇぉっゃゅょゎァィゥェォッャュョヮヵヶ,.!?;:)]}%~～")
/// No row ends on these.
private let focusNoRowEnd = Set("（「『【《〈〔［｛“‘([{")
/// A row may end here as a phrase does.
private let focusPhraseEnd = Set("、。，．！？；：）」』】》…,.!?;:")

/// `word` at the places a row may break in it: beside CJK characters, their punctuation kept to them.
private func focusCjkUnits(_ word: String) -> [String] {
    if !word.contains(where: focusIsCjk) { return word.isEmpty ? [] : [word] }
    var out: [String] = []
    for c in word {
        if let last = out.last?.last,
           focusNoRowStart.contains(c) || focusNoRowEnd.contains(last) || (!focusIsCjk(c) && !focusIsCjk(last)) {
            out[out.count - 1].append(c)
        } else {
            out.append(String(c))
        }
    }
    return out
}

/// How much a break inside a CJK phrase costs, as a share of the column: a comma close to the middle wins.
private let focusInnerBreak: Float = 0.2

/// `text` over exactly `count` rows, none wider than `maxWidthDp`, as even as they go (the least sum of squared widths).
/// Empty where it doesn't fit.
private func focusEvenRows(_ text: String, _ count: Int, _ maxWidthDp: Float, _ measure: FocusTextMeasure) -> [String] {
    let chars = Array(text)
    // each unit's first character; a row is the text between two of them, trimmed
    var starts: [Int] = []
    var at = 0
    for word in focusSplitKeepingSpaces(text) {
        if !focusIsBlank(word) {
            var o = at
            for u in focusCjkUnits(word) {
                starts.append(o)
                o += u.count
            }
        }
        at += word.count
    }
    let n = starts.count
    guard n >= count else { return [] }
    func row(_ i: Int, _ j: Int) -> String { focusTrim(String(chars[starts[i]..<(j < n ? starts[j] : chars.count)])) }
    let inner = (focusInnerBreak * maxWidthDp) * (focusInnerBreak * maxWidthDp)
    var cost = [[Float]](repeating: [Float](repeating: .infinity, count: n + 1), count: n)
    for i in 0..<n {
        for j in (i + 1)...n {
            let w = measure(row(i, j))
            // (a longer row is only wider)
            if w > maxWidthDp { break }
            let before: Character = j < n ? chars[starts[j] - 1] : " "
            cost[i][j] = w * w + (before.isWhitespace || focusPhraseEnd.contains(before) ? 0 : inner)
        }
    }
    // best[r][j]: the first j units over r rows; cut[r][j]: where the last of them starts
    var best = [[Float]](repeating: [Float](repeating: .infinity, count: n + 1), count: count + 1)
    var cut = [[Int]](repeating: [Int](repeating: 0, count: n + 1), count: count + 1)
    best[0][0] = 0
    for r in 1...count {
        for j in r...n {
            for i in (r - 1)..<j where best[r - 1][i] + cost[i][j] < best[r][j] {
                best[r][j] = best[r - 1][i] + cost[i][j]
                cut[r][j] = i
            }
        }
    }
    guard best[count][n].isFinite else { return [] }
    var out: [String] = []
    var j = n
    for r in stride(from: count, through: 1, by: -1) {
        out.append(row(cut[r][j], j))
        j = cut[r][j]
    }
    return out.reversed()
}

private func focusIsBlank(_ s: String) -> Bool { s.allSatisfy { $0.isWhitespace } }

private func focusTrim(_ s: String) -> String { s.trimmingCharacters(in: .whitespacesAndNewlines) }

private func focusTrimStart(_ s: String) -> String { String(s.drop { $0.isWhitespace }) }

/// `text.split(/(\s+)/)`: words and the runs of space between them, in order.
private func focusSplitKeepingSpaces(_ s: String) -> [String] {
    var out: [String] = []
    var cur = ""
    var space: Bool?
    for ch in s {
        let isSpace = ch.isWhitespace
        if let sp = space, isSpace != sp {
            out.append(cur)
            cur = ""
        }
        cur.append(ch)
        space = isSpace
    }
    if !cur.isEmpty { out.append(cur) }
    return out
}

/// Lays out every line: rows at `maxWidthDp`, block height rows × `activeSizeDp` × line height.
func focusLayoutLines(_ texts: [String], _ maxWidthDp: Float, _ activeSizeDp: Float,
                      _ measure: FocusTextMeasure) -> [FocusLineLayout] {
    let lh = activeSizeDp * Float(FocusInkParams.lineHeight)
    return texts.map { t in
        let rows = focusWrap(t, maxWidthDp, measure)
        let w = rows.map(measure).max() ?? 0
        return FocusLineLayout(rows: rows, metric: FocusLineMetric(heightDp: Float(rows.count) * lh, widthDp: w))
    }
}

/// The lines the atlas must hold for a frame: everything drawn, plus the next line. Nil = none (Kotlin's
/// `IntRange.EMPTY`).
func focusAtlasWindow(_ lines: [FocusLineState], _ lineCount: Int) -> ClosedRange<Int>? {
    guard !lines.isEmpty, lineCount > 0 else { return nil }
    let lo = max(0, lines.map(\.index).min()!)
    let hi = min(lineCount - 1, lines.map(\.index).max()! + 1)
    return lo <= hi ? lo...hi : nil
}

/// The lines whose glyphs are built ahead: those drawn and the next; with none drawn (the song's intro, before its first
/// line) the ones coming up. Waiting for the first line kept Focus from being ready all through an intro.
func focusReadyWindow(_ lines: [FocusLineState], _ lineCount: Int, current: Int) -> ClosedRange<Int>? {
    if let drawn = focusAtlasWindow(lines, lineCount) { return drawn }
    guard lineCount > 0 else { return nil }
    let c = min(max(current, 0), lineCount - 1)
    return c...min(lineCount - 1, c + 1)
}

/// The lines to have ready while the stack is carried to line `current`: those round it, and some to go on.
func focusCarriedWindow(_ current: Int, above: Int, below: Int, _ lineCount: Int) -> ClosedRange<Int>? {
    guard lineCount > 0 else { return nil }
    let c = min(max(current, 0), lineCount - 1)
    let margin = 2
    return max(0, c - above - margin)...min(lineCount - 1, c + below + margin)
}

/// Lines that need the bold (current-size) glyphs: the current one, the one just sung, the next two. Nil = none.
func focusBoldWindow(_ current: Int, _ lineCount: Int) -> ClosedRange<Int>? {
    let lo = max(0, current - 1)
    let hi = min(lineCount - 1, current + 2)
    return lo <= hi ? lo...hi : nil
}
