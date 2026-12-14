import Foundation

/*
 * Lyric line layout for Focus v15 (Android FocusInkText.kt, the prototype's `buildAtlas` wrap): lines wrap at the
 * CURRENT line's size and weight, so a line keeps the same rows when it shrinks back to the rest size.
 */

/// Width of a text in points at the current line's size and weight.
typealias FocusTextMeasure = (String) -> Float

/// One lyric line laid out: its rows and its block size at the current size.
struct FocusLineLayout: Equatable, Sendable {
    var rows: [String]
    var metric: FocusLineMetric
}

/// The prototype's greedy wrap: words where the text has spaces, else characters (code points). A single word wider
/// than the column is broken into characters too.
func focusWrap(_ text: String, _ maxWidthDp: Float, _ measure: FocusTextMeasure) -> [String] {
    let hasSpace = text.contains { $0.isWhitespace }
    let tokens = hasSpace ? focusSplitKeepingSpaces(text) : focusCodePoints(text)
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
            focusCodePoints(w).forEach(push)
        } else {
            push(w)
        }
    }
    rows.append(focusTrim(cur))
    return rows
}

private func focusIsBlank(_ s: String) -> Bool { s.allSatisfy { $0.isWhitespace } }

private func focusTrim(_ s: String) -> String { s.trimmingCharacters(in: .whitespacesAndNewlines) }

private func focusTrimStart(_ s: String) -> String { String(s.drop { $0.isWhitespace }) }

/// The text's code points (Kotlin's `codePoints`), each as a string.
private func focusCodePoints(_ s: String) -> [String] { s.unicodeScalars.map { String($0) } }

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

/// Lines that need the bold (current-size) glyphs: the current one, the one just sung, the next two. Nil = none.
func focusBoldWindow(_ current: Int, _ lineCount: Int) -> ClosedRange<Int>? {
    let lo = max(0, current - 1)
    let hi = min(lineCount - 1, current + 2)
    return lo <= hi ? lo...hi : nil
}
