import Foundation

/*
 * The ground under Focus's type (Android FocusTextGround.kt and the ground half of FocusInkUniforms.kt): where the
 * title, the artist and the facts stand, where the lyrics' bed starts, where the line being sung is, and the paper's
 * ink that comes up under each so the type reads at 4.5:1 on any cover.
 */

/// The type the app sets over the ink (points), how much of its ground shows, and its faintest `ink`; `aside` is the
/// fact set up the side of a cover (left, top, right, bottom), showing by `asideShown`.
struct FocusTextGround: Hashable {
    var left: Float
    var top: Float
    var right: Float
    var bottom: Float
    var shown: Float
    var ink: FocusRgb
    var aside: [Float]?
    var asideShown: Float = 0
    var thinning: Float = focusTextGroundUnder
}

let focusTextGroundUnder: Float = 0.34
/// (Android: 1.5. The iPad's title stands farther in, with the format's tags beside the artist: over the ink the cover
/// lets run at its foot, a ground that fell off that fast showed as a box. This one washes a little way over the cover.)
private let textGroundBeside: Float = 0.5
/// How far the type stands beside the big cover (0…1): two columns, as the composition without lyrics comes in.
func focusTextBeside(twoColumn: Bool, laid: Float) -> Float { twoColumn ? min(max(1 - laid, 0), 1) : 0 }

private let textGroundOff: Float = 1000

/// The ground for a title's block at `left`, `top`, `bottom` whose type is `width` wide, with the About facts (`about`:
/// their top and width, showing by `aboutShown`) or, with the controls, the song's times over it. By `beside` (0…1) the
/// cover stands next to it, not over it: the ground then thins out sooner. It runs on past the window's foot
/// and the side it stands at, so no end of it shows there.
func focusTextGround(left: Float, top: Float, bottom: Float, width: Float,
                     about: (top: Float, width: Float)? = nil, aboutShown: Float = 0,
                     windowWidth: Float, shown: Float, ink: FocusRgb,
                     aside: [Float]? = nil, asideShown: Float = 0,
                     times: (top: Float, width: Float)? = nil, timesShown: Float = 0,
                     beside: Float = 0) -> FocusTextGround? {
    guard (left + top + bottom + width).isFinite, width > 0 else { return nil }
    let k = about == nil ? 0 : min(max(aboutShown, 0), 1)
    let t = times == nil ? 0 : min(max(timesShown, 0), 1)
    func up(_ edge: Float?, _ by: Float) -> Float { edge.map { top + (min($0, top) - top) * by } ?? top }
    func out(_ length: Float?, _ by: Float) -> Float { length.map { max(width, width + ($0 - width) * by) } ?? width }
    let first = min(up(about?.top, k), up(times?.top, t))
    let right = left + max(out(about?.width, k), out(times?.width, t))
    let near = left <= windowWidth - right
    return FocusTextGround(
        left: near ? -textGroundOff : left,
        top: first,
        right: near ? right : windowWidth + textGroundOff,
        bottom: bottom + textGroundOff,
        shown: shown,
        ink: ink,
        aside: aside,
        asideShown: aside == nil ? 0 : asideShown,
        thinning: focusTextGroundUnder + (textGroundBeside - focusTextGroundUnder) * min(max(beside, 0), 1)
    )
}

/// Where a fact `length` long stands in the strip `spine` (x y w h): up its middle from its foot, inside its end fades.
func focusSpineInk(_ spine: [Float], _ length: Float) -> [Float] {
    let end: Float = 20, half: Float = 9
    let mid = spine[0] + spine[2] / 2
    let foot = spine[1] + spine[3] - end
    return [mid - half, max(foot - length, spine[1] + end), mid + half, foot]
}

// MARK: the lyrics

/// How far a line is there to be read, for its ground: whole a little before the line is, gone as it dries.
private func focusSeen(_ l: FocusLineState) -> Float {
    min(2 * l.shown, 1) * (1 - Float(sstep(0, 0.6, Double(l.soak))))
}

/// The ink's bed under the lyrics (points): where it starts, where it is whole, and how much of it there is. It is whole
/// from just above the first line there is to read, follows the lines as they move, and lets go of a leaving one as that
/// dries. Nil: no lines.
func focusInkBed(_ lines: [FocusLineState], _ frame: FocusLyricFrame) -> [Float]? {
    var top = Float.nan
    var strength: Float = 0
    // from the lowest up: each line lifts the bed to itself as far as it is there to be read
    for l in lines.reversed() {
        var seen = l
        // a leaving line is gone within a few frames; the bed lets go of it at the pace it dries
        if l.exitOn { seen.opacityIn = 1 }
        let there = focusSeen(seen)
        if there <= 0 { continue }
        top = top.isNaN ? l.y : min(top, top + (l.y - top) * there)
        strength = max(strength, there)
    }
    if top.isNaN { return nil }
    // a line gliding away takes no more of the cover along than the lines may stand on
    if frame.topGone.isFinite { top = max(top, min(frame.winTop, frame.topGone + focusLeaveFade)) }
    let whole = top - 8
    return [whole - 30, whole, 0.96 * strength]
}

/// The line being sung (points: left, top, right, bottom, and how much of it there is). Through a line change it takes
/// in both lines, each from its own middle outward, so neither is without its ground and nothing jumps. Nil: none.
func focusSungBox(_ lines: [FocusLineState], _ metrics: [FocusLineMetric], _ old: [FocusLineMetric],
                  _ frame: FocusLyricFrame) -> [Float]? {
    func there(_ l: FocusLineState) -> Float { l.cur * focusSeen(l) }
    func metric(_ l: FocusLineState) -> FocusLineMetric? {
        let set = l.set == 1 ? old : metrics
        return set.indices.contains(l.index) ? set[l.index] : nil
    }
    var sum: Float = 0
    var middle: Float = 0
    for l in lines where metric(l) != nil {
        sum += there(l)
        middle += there(l) * l.yCenter
    }
    if sum <= 0.01 { return nil }
    middle /= sum
    var top = middle
    var bottom = middle
    for l in lines {
        guard let m = metric(l) else { continue }
        let share = min(there(l) * 2, 1)
        if share <= 0 { continue }
        let half = m.heightDp * l.scale / 2
        top = min(top, middle + (l.yCenter - half - middle) * share)
        bottom = max(bottom, middle + (l.yCenter + half - middle) * share)
    }
    // A column's ground runs across the window like the cover's foot it stands on; beside a cover it keeps to its side.
    return [frame.edgeFade > 0 ? frame.lyricX : -1e4, top, 1e4, bottom, min(sum, 1)]
}

// MARK: the paper's ink under the type

/// The luminance a ground needs for type of `ink` (light on a `dark` one) to read at 4.5:1, with a little to spare for
/// the grain.
func focusTextNeed(_ ink: FocusRgb, dark: Bool) -> Double {
    let l = FocusInkColor.relativeLuminance(ink) + 0.05
    // more to spare on a dark ground: there the shader's gamma 2 takes a strong colour for darker than it is
    return dark ? max(l / 4.5 - 0.05, 0) / 1.16 : (4.5 * l - 0.05) * 1.06
}

/// The paper's ink that comes up under type whose ground must be at `need`: lit past it, or deepened below it.
func focusTextPaper(_ paper: FocusRgb, _ need: Double, dark: Bool) -> FocusRgb {
    dark ? focusPaperAt(paper, need * 0.65, dark: true) : focusPaperLit(paper, need * 1.4)
}

/// A grey's relative luminance as the shader reckons it (groundLum: gamma 2).
func focusGroundLum(_ luminance: Double) -> Double {
    let l = min(max(luminance, 0), 1)
    let s = l <= 0.0031308 ? l * 12.92 : 1.055 * pow(l, 1 / 2.4) - 0.055
    return s * s
}

/// The paper at a luminance that carries the current line's type: thinned under dark type, deepened under light.
func focusSungGround(_ paper: FocusRgb, dark: Bool) -> FocusRgb { focusPaperAt(paper, dark ? 0.095 : 0.33, dark: dark) }

/// The paper thinned (`dark`: deepened) as far as it takes to reach `luminance`.
func focusPaperAt(_ paper: FocusRgb, _ luminance: Double, dark: Bool) -> FocusRgb {
    let lum = FocusInkColor.relativeLuminance(paper)
    if dark ? lum <= luminance : lum >= luminance { return paper }
    let end = dark ? 0.0 : 1.0
    var low = 0.0
    var high = 1.0
    func at(_ t: Double) -> FocusRgb { paper.map { $0 + (end - $0) * t } }
    for _ in 0..<16 {
        let mid = (low + high) / 2
        let l = FocusInkColor.relativeLuminance(at(mid))
        if dark ? l > luminance : l < luminance { low = mid } else { high = mid }
    }
    return at(high)
}

/// The paper lit up in its own hue to `luminance` (thinned on from where a channel is full): never paler ink than its own.
func focusPaperLit(_ paper: FocusRgb, _ luminance: Double) -> FocusRgb {
    let most = paper.max() ?? 0
    if FocusInkColor.relativeLuminance(paper) >= luminance || most <= 0 { return focusPaperAt(paper, luminance, dark: false) }
    var low = 1.0
    var high = 1 / most
    func at(_ k: Double) -> FocusRgb { paper.map { min($0 * k, 1) } }
    if FocusInkColor.relativeLuminance(at(high)) < luminance { return focusPaperAt(at(high), luminance, dark: false) }
    for _ in 0..<16 {
        let mid = (low + high) / 2
        if FocusInkColor.relativeLuminance(at(mid)) < luminance { low = mid } else { high = mid }
    }
    return at(high)
}

/// How much of the paper's grain shows: a flat, solid paper keeps little of it, a strong colour the least.
func focusPaperTexture(_ solid: Float, _ paper: FocusRgb) -> Float {
    let chroma = Float(min(max((paper.max() ?? 0) - (paper.min() ?? 0), 0), 1))
    return 1 - solid * (0.48 + 0.38 * min(chroma / 0.72, 1))
}
