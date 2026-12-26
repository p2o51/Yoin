import Foundation

/// A key's fill and the glyph on it.
struct FocusKeyInk: Equatable, Sendable {
    var fill: FocusRgb
    var glyph: FocusRgb
}

/// Focus's keys in the pool's own ink (Android FocusKeyInks.kt): one hue, told apart by how far each has soaked into
/// the paper. Pause and a lit play mode are the title's ink itself, next and previous half of it, a resting play mode
/// a mere tint. The progress line is the strongest one's fill.
struct FocusKeyInks: Equatable, Sendable {
    var strong: FocusKeyInk
    var middle: FocusKeyInk
    var quiet: FocusKeyInk
}

/// The least contrast of a glyph on its key (4.5 : 1, with room for rounding to 8 bits).
let focusKeyGlyphContrast = 4.6
/// The least contrast of a key against the paper it stands on.
let focusKeyPaperContrast = 1.5

func focusKeyInks(_ palette: FocusInkPalette) -> FocusKeyInks {
    let paper = palette.paper, ink = palette.title
    let reach = FocusInkColor.contrastRatio(ink, paper)
    let middle = steeped(paper, ink, max(pow(reach, 0.5), 2))
    let quiet = steeped(paper, ink, max(pow(reach, 0.2), focusKeyPaperContrast))
    return FocusKeyInks(
        strong: FocusKeyInk(fill: ink, glyph: legible(ink, paper, ink)),
        middle: FocusKeyInk(fill: middle, glyph: legible(middle, paper, ink)),
        quiet: FocusKeyInk(fill: quiet, glyph: legible(quiet, paper, ink))
    )
}

private func toward(_ a: FocusRgb, _ b: FocusRgb, _ t: Double) -> FocusRgb { (0..<3).map { a[$0] + (b[$0] - a[$0]) * t } }

/// `from` taken toward `to` until it stands out from `from` by `contrast` (or all the way).
private func steeped(_ from: FocusRgb, _ to: FocusRgb, _ contrast: Double) -> FocusRgb {
    firstOf(from, to) { FocusInkColor.contrastRatio($0, from) >= contrast }
}

/// The better of the two inks on `fill`, taken on toward its own end of the scale until it reads.
private func legible(_ fill: FocusRgb, _ a: FocusRgb, _ b: FocusRgb) -> FocusRgb {
    typealias C = FocusInkColor
    let white: FocusRgb = [1, 1, 1], black: FocusRgb = [0, 0, 0]
    let best = C.contrastRatio(a, fill) >= C.contrastRatio(b, fill) ? a : b
    func reads(_ c: FocusRgb) -> Bool { C.contrastRatio(c, fill) >= focusKeyGlyphContrast }
    if reads(best) { return best }
    let near = C.relativeLuminance(best) > C.relativeLuminance(fill) ? white : black
    let strongest = C.contrastRatio(black, fill) >= C.contrastRatio(white, fill) ? black : white
    return firstOf(best, reads(near) ? near : strongest, reads)
}

/// The first colour on the way from `from` to `to` that `holds` (its far end if none does).
private func firstOf(_ from: FocusRgb, _ to: FocusRgb, _ holds: (FocusRgb) -> Bool) -> FocusRgb {
    var low = 0.0, high = 1.0
    for _ in 0..<16 {
        let mid = (low + high) / 2
        if holds(toward(from, to, mid)) { high = mid } else { low = mid }
    }
    return toward(from, to, high)
}
