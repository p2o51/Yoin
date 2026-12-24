import Foundation

/*
 * Where the stage puts things for one window (Android FocusInkUniforms.kt's geometry half): the cover's focus rect,
 * the pool's layout, the lyric frame, the quality ladder. Points throughout (Android dp).
 */

/// Where the pool's geometry comes from (the prototype's `SCREENS` entries).
struct FocusInkLayout: Equatable, Sendable {
    /// Which cover edges run into the pool: left, top, right, bottom.
    var edges: [Float]
    /// Which sides of the cover's rect reach past the screen (the spill): left, top, right, bottom.
    var far: [Float]
    var patternScale: Float
    /// Readable zone by distance from the cover (any layout) rather than by height (the phone).
    var general: Bool
    var calmX: [Float]
    var pivotDp: [Float]
    var dir: Float
    /// The side edges' dissolve depth, × the bottom's.
    var sideFeather: Float = 1
    /// How much of the pool's readability holds apply (1 the phone, art first elsewhere).
    var readable: Float = 1
    /// The bottom edge's dissolve depth, × the edge shape's.
    var bottomFeather: Float = 1
    /// The pool's spill of the cover's edge colours: its front's wobble ×, its reach ×, the flow's swirl ×.
    var bleedWobble: Float = 1
    var bleedReach: Float = 1
    var bleedSwirl: Float = 1
    /// How much the pool's ink tears the cover's dissolving edge (0: its own noise alone).
    var flowTear: Float = 0
    /// The pool's readable zone: 0 by height (the phone), 1 by distance from the cover ([general]); eased between.
    var layK: Float? = nil
    /// Where the cover's own ink ends (points from the left): the lyrics beside it stand on the paper.
    var inkEnd: Float = .infinity

    var effectiveLayK: Float { layK ?? (general ? 1 : 0) }

    /// The phone: cover full-bleed on top, only its bottom dissolves, the pool turns clockwise.
    static func phone(_ widthDp: Float, _ heightDp: Float) -> FocusInkLayout {
        FocusInkLayout(
            edges: [0, 0, 0, 1], far: [1, 0, 1, 0], patternScale: 1, general: false, calmX: [-1e5, 1e5],
            pivotDp: [Float(FocusInkParams.natX / 412.0 * Double(widthDp)), Float(FocusInkParams.natY / 915.0 * Double(heightDp))],
            dir: 1
        )
    }

    /// Near-square and wide windows (the prototype's 横·A): the cover on the left, its right edge into the pool.
    static func wide(_ lyricXDp: Float, _ widthDp: Float, _ heightDp: Float) -> FocusInkLayout {
        FocusInkLayout(
            edges: [0, 0, 1, 0], far: [1, 1, 0, 1], patternScale: 1.5, general: true,
            calmX: [lyricXDp - 42, widthDp], pivotDp: [lyricXDp - 42, heightDp * 0.55], dir: -1
        )
    }
}

/// The pool's texture resolution: `poolPxPerDp`, capped for very large windows (~420 k px at 1 px per point).
func focusPoolPx(_ widthDp: Float, _ heightDp: Float, _ poolPxPerDp: Float) -> Float {
    min(poolPxPerDp, (420_000 / (widthDp * heightDp)).squareRoot() * poolPxPerDp)
}

/// One rung of the quality ladder: the pool's px per point and render rate, whether the paper is granulated and the
/// blots use both blur levels, and the composite's rate while only the pool moves.
struct FocusInkLevel: Equatable, Sendable {
    var poolPx: Float
    var poolHz: Float
    var quality: Float
    var quietHz: Float
}

/// The ladder, best first.
let focusInkLevels: [FocusInkLevel] = [
    FocusInkLevel(poolPx: 0.5, poolHz: 30, quality: 1, quietHz: 60),
    FocusInkLevel(poolPx: 0.35, poolHz: 20, quality: 1, quietHz: 30),
    FocusInkLevel(poolPx: 0.3, poolHz: 15, quality: 1, quietHz: 30),
    FocusInkLevel(poolPx: 0.25, poolHz: 12, quality: 0, quietHz: 30),
    FocusInkLevel(poolPx: 0.25, poolHz: 10, quality: 0, quietHz: 20),
]

/// Where a session starts on `focusInkLevels`: high is debug only, low is Low Power Mode.
enum FocusInkTier: Int, Sendable {
    case high = 0, normal = 1, low = 3
    var startLevel: Int { rawValue }
}

/// The two-column window's top edge: the lyrics are gone this far above its top, over `focusLyricTopFade`.
let focusLyricTopFadeGap: Float = 64
let focusLyricTopFade: Float = 56
/// Past the profile's own reach: the edge warp's widest swing plus room for the noise and the last 40 pt fade.
let focusCoverWarpReach: Float = 66 + 60
/// At least this much (points) for a leaving line to give way in, where the lyrics start on the cover's foot.
let focusLeaveFade: Float = 12
/// Two columns: the cover's running ink is gone this far into the lyrics (all but gone at their first letters).
let focusCoverInkEnd: Float = 8
/// How far a cover's dissolving edge runs on past its rect in two columns, as a share of its side.
let focusCoverInkRun: Float = 0.13
/// How far a column's cover is set down from the window's top, × its height, and how much of its top edge then
/// dissolves: a short wash, so lettering printed near the top keeps.
let focusTimedInset: Float = 0.05
let focusTimedInsetEdge: Float = 0.55 * 0.05 / 0.08
/// How far past the card's rect its fray may feather (points).
let focusCardFrayPad: Float = 6
/// Off the phone, the pool's readability holds at this share (art first, owner round 5).
let focusArtFirstReadable: Float = 0.2
/// Two columns: the cover's edges dissolve deeper (round 6), and its spill is carried out by the flow (round 6c); the ink
/// ends at the lyrics (`FocusInkLayout.inkEnd`).
let focusTwoColumnSideFeather: Float = 1.8
let focusTwoColumnBottomFeather: Float = 1.35
let focusTwoColumnBleedWobble: Float = 3
let focusTwoColumnBleedReach: Float = 1.4
let focusTwoColumnBleedSwirl: Float = 2.4
let focusTwoColumnFlowTear: Float = 1
let focusCappedSideFeather: Float = 1.45
let focusWideSideFeather: Float = 1.3
/// The spine's band and its clearance from the cover and the lyrics.
let focusSpineWidth: Float = 48
let focusSpineGap: Float = 20
/// The square / portrait-tablet cover: this share of the width, short of the spine's strip.
let focusBigCoverMaxShare: Float = 0.86
/// iOS: the big cover's largest share of the window's height (Android's tablet portrait foot, ≈ 54 %).
let focusBigCoverMaxHeightShare: Float = 0.54
/// The least room under the big cover for the lyrics (points).
let focusMinLyricsRoom: Float = 110
/// How far above the title an upcoming line's top may still show in the big-cover layouts.
let focusTitleClearance: Float = 40
/// Two lyric lines and their margin above the title.
let focusTwoLinesDp: Float = 150
/// From the big cover's foot to the window top.
let focusBigCoverLyricGap: Float = 8
/// The same where the window holds the cover to the room the lyrics leave it.
let focusCoverLyricGap: Float = 24
/// Two columns: the About facts under the cover — their left edge and their gap under the cover.
let focusAboutX: Float = 24
let focusAboutUnderCover: Float = 18
/// The narrowest window whose capped column puts the cover top-left with the spine.
let focusSpineMinWindow: Float = 600
/// Tracing paper: the fine grain's share of round 6's (−13 %).
let focusPaperGrain: Float = 0.87
/// How damp the room goes before the ink comes (the prototype's dampK).
let focusDampK: Float = 0.14

/// The ink lyrics' alpha at `yDp` (points): the column's long fade down to the title, the shader's `uLyrCut`.
func focusLyricCut(_ yDp: Float, _ frame: FocusLyricFrame) -> Float {
    let line = focusLyricCutLine(frame)
    let t = min(max((yDp - (line[0] - line[2])) / line[2], 0), 1)
    return 1 - line[1] * t * t * (3 - 2 * t)
}

/// YOI-47 (51, Android #499): the lyric column runs on down to just above the title and fades out toward it over a long
/// stretch — never a hard cut above the controls. (y where they are gone, how much, the fade's length; points.) No mask
/// where the lines fade each as a whole: phones, and beside a cover (`focusWholeLines`).
func focusLyricCutLine(_ frame: FocusLyricFrame) -> [Float] {
    // (a positive span even with no strength: smoothstep needs two different edges)
    if frame.wholePhraseEntry || frame.edgeFade > 0 { return [frame.winBottom, 0, 1] }
    let fade = focusLyricFadeLine(frame)
    return [fade.end, 1, fade.length]
}

/// The column's fade toward its foot (points): where it ends, and its length.
func focusLyricFadeLine(_ frame: FocusLyricFrame) -> (end: Float, length: Float) {
    if frame.wholePhraseEntry { return (frame.winBottom, 1) }
    let end = frame.winBottom - 4
    let win = frame.winBottom - frame.winTop
    // (a window of two lines — the big square cover's — keeps a short fade at the title: there is no room)
    let long = win < focusLongFadeMinWindow ? focusLyricFadeMin
        : min(max(win * focusLyricFadeShare, focusLyricFadeMin), focusLyricFadeMax)
    // where the controls sit over the column (one column), the fade starts no higher than their top: the lines above
    // them stay whole, those running on under them go faint toward the title
    return (end, frame.edgeFade > 0 ? long
        : min(long, max(end - (frame.row1 - Float(FocusInkParams.lyricCutGap)), focusLyricFadeMin)))
}

extension FocusLyricFrame {
    /// The frame the lines are masked in once they took their room: over the cover's foot where it now stands.
    func withRoom(_ room: FocusLineRoom) -> FocusLyricFrame {
        if room == .none || !topGone.isFinite { return self }
        let slack = max(winTop - topGone - focusLeaveFade, 0)
        var out = self
        out.topGone = topGone - room.coverGive
        out.winTop = winTop - room.coverGive - slack * room.drop
        return out
    }
}

/// The column's cover set down by `inset`, its foot `give` points higher: it goes back up first, and is smaller only by
/// what that leaves (from its corner beside the spine, else about its middle).
func focusCoverGiving(_ cover: [Float], _ inset: Float, _ give: Float) -> [Float] {
    let up = min(give, inset)
    let less = min(give - up, cover[3] * 0.5)
    return [cover[0] > 0.5 ? cover[0] + less / 2 : cover[0], cover[1] + inset - up, cover[2] - less, cover[3] - less]
}

/// Two columns: where the lyrics start (a share of the width) and their margin on the right.
let focusTabletLyricStart: Float = 0.53
let focusTabletLyricMargin: Float = 24

/// Two columns: the lyrics' width as the stage sets them, wrapped with the same right margin it keeps.
func focusWideLyricWidth(_ width: Float, _ height: Float, _ available: Float) -> Float {
    height >= 600 && width > height ? min(available, width * (1 - focusTabletLyricStart) - focusTabletLyricMargin) : available
}

/// The long fade toward the title: this share of the window, within these bounds (points).
let focusLyricFadeShare: Float = 0.36
let focusLyricFadeMin: Float = 28
let focusLyricFadeMax: Float = 260
/// Below this window height (points) the column has only its two lines' room: no long fade.
let focusLongFadeMinWindow: Float = 220
/// Where an upcoming line may still show above the window's foot in the single column (points; Android
/// FocusTitleRunOn, measured there from the title).
let focusTitleRunOn: Float = 16
/// Where the song's last line rests above the window's bottom (points): clear of the long fade's faintest part.
let focusEndTail: Float = 56

/// The floating cover's dissolve (Android FloatingFeather / FloatingSideFeather, YOI-47): shallower than the
/// lyric layouts' one or two dissolving edges so with all four running the picture keeps half its width clear.
let focusFloatingFeather: Float = 0.59
let focusFloatingSideFeather: Float = 0.77
/// How long a lyrics fetch may take before Focus eases into the centred composition (Android FocusLyricsLoadingHoldMs).
let focusLyricsLoadingHoldSec: Double = 1.2

/// YOI-47 (Android focusLyricsLaidTarget): 1 lays Focus out around its lyrics, 0 is the centred no-lyrics composition.
func focusLyricsLaidTarget(hasLines: Bool, loading: Bool, loadingHeld: Bool, last: Float) -> Float {
    if hasLines { return 1 }
    if !loading { return 0 }
    if loadingHeld { return 0 }
    return last
}

/// [a] eased toward [b] by [t] (point rects, x y w h).
func focusLerpRect(_ a: [Float], _ b: [Float], _ t: Float) -> [Float] {
    let k = min(max(t, 0), 1)
    return (0..<4).map { a[$0] + (b[$0] - a[$0]) * k }
}

/// YOI-47 (Android focusFloatingLayout): a song without lyrics (or none yet) is the centred composition — the cover
/// floats with every edge dissolving into the pool, or stands in the window's corner (`edges`, `focusSoloEdges`). `k`
/// 0..1 eases `base` into it.
func focusFloatingLayout(_ base: FocusInkLayout, _ k: Float, edges: [Float] = [1, 1, 1, 1]) -> FocusInkLayout {
    if k <= 0 { return base }
    let t = min(max(k, 0), 1)
    func l(_ a: Float, _ b: Float) -> Float { a + (b - a) * t }
    var out = base
    out.edges = (0..<4).map { l(base.edges[$0], edges[$0]) }
    out.far = (0..<4).map { l(base.far[$0], 1 - edges[$0]) }
    out.general = true
    out.layK = l(base.effectiveLayK, 1)
    out.sideFeather = l(base.sideFeather, focusFloatingSideFeather)
    out.readable = l(base.readable, focusArtFirstReadable)
    out.bottomFeather = l(base.bottomFeather, focusFloatingFeather)
    out.bleedWobble = l(base.bleedWobble, 1)
    out.bleedReach = l(base.bleedReach, 1)
    out.bleedSwirl = l(base.bleedSwirl, 1)
    out.flowTear = l(base.flowTear, 0)
    // no lyrics to end at: the ink runs free again well before the cover is on its own side
    out.inkEnd = base.inkEnd + 2000 * t
    return out
}

/// A single column without lyrics (Android focusPortraitAbout): the About facts right over the artist, between the
/// title's own margins.
func focusPortraitAbout(_ left: CGFloat, _ top: CGFloat, _ width: CGFloat) -> CGRect? {
    guard left.isFinite, top.isFinite, left >= 0, width > 2 * left, top >= 64 else { return nil }
    return CGRect(x: left, y: top - 64, width: width - 2 * left, height: 56)
}

/// Centred floating cover rect (points, x y w h) for Focus without lyrics: keeps clear of the top bar and the
/// title/controls band so all four dissolving edges breathe in the ink pool.
func focusFloatingCover(
    widthDp: Float,
    heightDp: Float,
    controlsTopDp: Float,
    titleTopDp: Float,
    twoColumn: Bool
) -> [Float] {
    let topInset: Float = twoColumn ? 48 : 64
    let lowerBound = !controlsTopDp.isNaN ? controlsTopDp : (!titleTopDp.isNaN ? titleTopDp : heightDp * 0.72)
    let roomH = max(140, lowerBound - topInset - 28)
    let maxW = twoColumn ? min(widthDp * 0.46, 440) : min(widthDp * 0.78, 420)
    let side = max(120, min(maxW, roomH * (twoColumn ? 0.76 : 0.72)))
    let x = (widthDp - side) * 0.5
    let y = topInset + (roomH - side) * 0.48
    return [x, y, side, side]
}

/// The cover pass's reach (points, x y w h): the cover's rect grown past each dissolving edge.
func focusCoverReach(_ cover: [Float], _ layout: FocusInkLayout, _ fadeDepth: Float, _ melt: Float) -> [Float] {
    let pad = focusCardFrayPad
    if melt <= 0.002 { return [cover[0] - pad, cover[1] - pad, cover[2] + 2 * pad, cover[3] + 2 * pad] }
    let scale = min(max(cover[3] / 420, 1), 1.5)
    let warp = focusCoverWarpReach * scale + layout.flowTear * (60 * scale + 50)
    let bottom = 0.5 * fadeDepth * cover[3] + warp
    let side = 0.5 * fadeDepth * cover[3] * layout.sideFeather + warp
    // each edge's share scales its reach (Android YOI-47: an edge may ease in, the top one too)
    let l = side * layout.edges[0]
    let t = side * layout.edges[1]
    let r = side * layout.edges[2]
    let b = bottom * layout.edges[3]
    // no further than its ink runs, and never short of the cover itself
    let right = min(cover[0] + cover[2] + r + pad, max(layout.inkEnd, cover[0] + cover[2] + pad))
    return [cover[0] - l - pad, cover[1] - t - pad, right - (cover[0] - l - pad), cover[3] + t + b + 2 * pad]
}

/// The layout for one window: the cover's focus rect, the pool's layout and the lyric frame; the spine (points,
/// x y w h) where the layout has one; two columns: the About facts under the cover (x, top, width).
struct FocusStageGeometry: Equatable, Sendable {
    var coverFull: [Float]
    var layout: FocusInkLayout
    var frame: FocusLyricFrame
    var spine: [Float]?
    var about: [Float]?
}

/// The spine runs down the cover's side, clear of the status bar and short of the cover's dissolving foot.
private func spineBeside(_ x: Float, _ side: Float) -> [Float]? {
    let top: Float = 44
    let len = side - top - 40
    return len < 120 ? nil : [x, top, focusSpineWidth, len]
}

/// The layouts, after the prototype's screens (Android focusStageGeometry): a column (phone; capped at half the
/// height on tablets in portrait / near-square windows, the big cover top-left with the spine from 600 pt wide);
/// two columns (landscape: the cover top-left, the lyrics in the right column, the pool turning the other way).
/// NaN inputs: unknown (the prototype's rule). `coverInsetDp` is how far a column's cover is set down from the
/// window's top (the caller places it): the lyrics keep clear of its foot there.
func focusStageGeometry(
    widthDp: Float,
    heightDp: Float,
    twoColumn: Bool,
    lyricLeftDp: Float,
    lyricWidthDp: Float,
    controlsTopDp: Float,
    titleTopDp: Float,
    lyricsTopDp: Float,
    lyricsBottomDp: Float,
    appCoverRightDp: Float,
    appCoverBottomDp: Float,
    coverInsetDp: Float = 0
) -> FocusStageGeometry {
    let scale = min(max(min(widthDp, heightDp) / 470, 1), 1.9)
    if twoColumn && !lyricLeftDp.isNaN {
        // the print stays in the top left corner, its size and the lyrics' start the window's (Android's tablet); a short
        // window keeps the cover the app's own size
        let compactSide = max(min(max(appCoverRightDp, appCoverBottomDp), lyricLeftDp - 24), 120)
        let grow = Float(sstep(480, 600, Double(heightDp)))
        let spareRight = max(widthDp - lyricLeftDp - lyricWidthDp - focusTabletLyricMargin, 0)
        let lyricX = lyricLeftDp + min(spareRight, max(widthDp * focusTabletLyricStart - lyricLeftDp, 0)) * grow
        // (a near-square window's cover, and the ink that runs on past its edge, end before the lyrics)
        let square = 1 - Float(sstep(1.3, 1.55, Double(widthDp / heightDp)))
        let clear = (lyricX - focusCoverLyricGap * (1 - square / 2)) / (1 + focusCoverInkRun * square)
        let tabletSide = min(max(compactSide, min(heightDp * 0.76, lyricLeftDp * 1.16)), clear)
        let side = compactSide + (tabletSide - compactSide) * grow
        let bottom = lyricsBottomDp.isNaN ? heightDp - 40 : lyricsBottomDp
        return FocusStageGeometry(
            coverFull: [0, 0, side, side],
            layout: FocusInkLayout(
                edges: [0, 0, 1, 1], far: [1, 1, 0, 0], patternScale: scale, general: true,
                calmX: [lyricX - 60, widthDp], pivotDp: [lyricX - 20, heightDp * 0.54], dir: -1,
                sideFeather: focusTwoColumnSideFeather, readable: focusArtFirstReadable,
                bottomFeather: focusTwoColumnBottomFeather, bleedWobble: focusTwoColumnBleedWobble,
                bleedReach: focusTwoColumnBleedReach, bleedSwirl: focusTwoColumnBleedSwirl,
                flowTear: focusTwoColumnFlowTear, inkEnd: lyricX + focusCoverInkEnd
            ),
            frame: FocusLyricFrame(
                winTop: (lyricsTopDp.isNaN ? 96 : lyricsTopDp + 14) + 12 * grow, winBottom: bottom, row1: bottom - 24,
                lyricX: lyricX, lyricWidth: lyricWidthDp, dir: -1, edgeFade: 1,
                history: heightDp >= 600 && widthDp > heightDp ? 3 : 1
            ),
            spine: nil,
            about: [focusAboutX, min(compactSide + focusAboutUnderCover, heightDp * 0.68), compactSide - focusAboutX - 8]
        )
    }
    let halfSide = min(widthDp, heightDp * 0.5)
    let capped = halfSide < widthDp - 1
    let withSpine = capped && widthDp >= focusSpineMinWindow && widthDp - halfSide >= focusSpineWidth + 2 * focusSpineGap
    let titleDp = titleTopDp.isNaN ? controlsTopDp + 120 : titleTopDp
    // the inset over the cover, what the width's own cover leaves over the two lines, and the air kept there: on the
    // dissolve's tail where there is plenty, clear of the lines where the window holds the cover to the room it leaves
    let held = min(coverInsetDp, heightDp * focusTimedInset)
    let widest = min(widthDp - focusSpineWidth - 2 * focusSpineGap, widthDp * focusBigCoverMaxShare)
    let spare = titleDp - focusTwoLinesDp - held - widest
    let lyricGap = held > 0 ? min(max(focusCoverLyricGap + 16 - spare, focusBigCoverLyricGap), focusCoverLyricGap)
        : focusBigCoverLyricGap
    let side: Float
    if withSpine {
        // never so big that a short square window falls under two lines — set down, its foot stays above them
        let room = titleDp - (held > 0 ? focusTwoLinesDp + held + lyricGap : focusMinLyricsRoom)
        // iOS (review, 2026-12-07): on a portrait tablet (at least 5:4 tall) also at most 54 % of the height —
        // Android's cover foot on its 10:16 tablet; the iPad's 3:4 window put the foot at 64 % and left the lyrics a
        // short window. Near-square windows keep 51's big cover (round 6b).
        let heightCap = heightDp >= widthDp * 1.25 ? heightDp * focusBigCoverMaxHeightShare : Float.infinity
        side = max(halfSide, min(widest, room, heightCap))
    } else {
        // the cover and the inset over it share the half: on a short phone the lyrics have none to spare
        side = capped ? halfSide - held : halfSide
    }
    let foot = side + coverInsetDp
    let layout: FocusInkLayout
    if withSpine {
        layout = FocusInkLayout(
            edges: [0, 0, 1, 1], far: [1, 1, 0, 0], patternScale: scale, general: true, calmX: [-1e5, 1e5],
            pivotDp: [widthDp * 0.65, heightDp * 0.7], dir: 1, sideFeather: focusWideSideFeather,
            readable: focusArtFirstReadable
        )
    } else if capped {
        layout = FocusInkLayout(
            edges: [1, 0, 1, 1], far: [0, 1, 0, 0], patternScale: scale, general: true, calmX: [-1e5, 1e5],
            pivotDp: [widthDp * 0.65, heightDp * 0.7], dir: 1, sideFeather: focusCappedSideFeather,
            readable: focusArtFirstReadable
        )
    } else {
        layout = .phone(widthDp, heightDp)
    }
    // the app list's top (the hand-off), but never inside the cover's dissolve
    let winTop: Float
    if withSpine {
        winTop = min(foot + lyricGap, titleDp - focusTwoLinesDp)
    } else if lyricsTopDp.isNaN {
        winTop = min(max(controlsTopDp - 199, foot + 40), foot + 83)
    } else {
        winTop = max(lyricsTopDp + 14, foot + 24)
    }
    return FocusStageGeometry(
        coverFull: [withSpine ? 0 : (widthDp - side) / 2, 0, side, side],
        layout: layout,
        frame: FocusLyricFrame(
            winTop: winTop,
            winBottom: titleTopDp.isNaN ? controlsTopDp + 120 : titleTopDp,
            row1: controlsTopDp,
            lyricX: lyricLeftDp.isNaN ? 24 : lyricLeftDp,
            lyricWidth: lyricWidthDp,
            // the big-cover layouts: as many lines as fit between the cover's foot and the title
            emergeAt: titleDp - (withSpine ? focusTitleClearance : focusTitleRunOn),
            // (also where the window is too short for the long fade toward the title: there it sliced the next line)
            wholePhraseEntry: (widthDp < focusSpineMinWindow && heightDp > widthDp) || titleDp - winTop < focusLongFadeMinWindow,
            topGone: withSpine ? winTop - focusLeaveFade : min(foot, winTop - focusLeaveFade)
        ),
        spine: withSpine ? spineBeside(side + focusSpineGap, side) : nil,
        about: nil
    )
}
