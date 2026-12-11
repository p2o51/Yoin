import SwiftUI

/*
 * YOI-70 (51, 12-12; Android FocusLyricScrub.kt): press and hold the lyrics, then drag — the lyrics follow the
 * finger as a preview (the line under the reading slot shows as the current one); let go and the song jumps to that
 * line; let go on the oval × that appeared above the finger and nothing changes. The pure parts are unit-tested
 * (FocusLyricScrubTests); the gesture is FocusInkTapLayer's, the drawing the stage's (FocusInkEngine.scrubOver), the
 * × FocusScrubCancelMark. The expanded Lyrics page's hold-and-drag (ExpandedLyricsList) shares the × and its hit test.
 */

/// A scrub in progress, written by the gesture, read by the stage each frame. `cancel` is observed (the × draws it);
/// everything else changes per frame and is not.
@MainActor
@Observable
final class FocusScrub {
    /// Where the hold landed (global points): the × sits above it.
    let startX: CGFloat
    let startY: CGFloat
    /// How far the finger has moved since the hold (points, + down).
    @ObservationIgnored var dy: CGFloat = 0
    /// The finger is on the ×: letting go now cancels (the preview goes back to where it was).
    var cancel = false
    /// The stage's: the line current when the hold began (−1 until the first frame sees it).
    @ObservationIgnored var anchorLine = -1
    /// The stage's: the line the preview shows as current now (the one a release seeks to), −1 for none.
    @ObservationIgnored var targetLine = -1
    /// The stage's: `targetLine`'s start on the song clock (s).
    @ObservationIgnored var targetSec = -1.0

    init(startX: CGFloat, startY: CGFloat) {
        self.startX = startX
        self.startY = startY
    }
}

enum FocusScrubParams {
    /// The × above the hold point (points, its centre).
    static let cancelLift: CGFloat = 72
    /// The ×'s hit radius (points): generous, the finger covers it.
    static let cancelRadius: CGFloat = 40
    /// The ×'s oval (points).
    static let cancelWidth: CGFloat = 64
    static let cancelHeight: CGFloat = 44
    /// The hold: still this long (Android's long-press timeout) …
    static let holdSec: TimeInterval = 0.4
    /// … within this far of where it went down (UIKit's long-press allowance; a drag before it is the pull-down's
    /// or the list's own scroll).
    static let slop: CGFloat = 10

    /// One line of drag (points) is this many lines of preview: a rest line's pitch, so the lines stay under the
    /// finger (the stage passes its own, at the type size it lays the lines out in).
    static let stepDp = Float(FocusInkParams.fsRest * FocusInkParams.lineHeight + FocusInkParams.gap)
}

/// The preview's position in lines (fractional): `anchor` when the finger is where it started; dragging up
/// (negative `dyDp`) moves on through the song, as scrolling a list does; clamped to the song's lines.
func focusScrubPosition(anchor: Int, dyDp: Float, lineCount: Int, stepDp: Float = FocusScrubParams.stepDp) -> Float {
    guard lineCount > 0 else { return 0 }
    return min(max(Float(anchor) - dyDp / stepDp, 0), Float(lineCount - 1))
}

/// The finger at (`x`, `y`) is on the × of a hold at (`startX`, `startY`) (all points).
func focusScrubOnCancel(_ x: CGFloat, _ y: CGFloat, startX: CGFloat, startY: CGFloat) -> Bool {
    let dx = x - startX
    let dy = y - (startY - FocusScrubParams.cancelLift)
    let r = FocusScrubParams.cancelRadius
    return dx * dx + dy * dy <= r * r
}

/// The lines with the preview at `position`: the still frames with line ⌊position⌋ and the next one current, joined
/// by the fraction (a line in only one of them fades with it). `stillAt` gives a still frame with line i current.
func focusScrubLines(_ position: Float, lineCount: Int, stillAt: (Int) -> [FocusLineState]) -> [FocusLineState] {
    guard lineCount > 0 else { return [] }
    let k = min(max(Int(position.rounded(.down)), 0), lineCount - 1)
    let f = min(max(position - Float(k), 0), 1)
    let a = stillAt(k)
    if f < 1e-4 || k + 1 >= lineCount { return a.map { var l = $0; l.moving = true; return l } }
    return focusJoinLines(a, stillAt(k + 1), f)
}

/// Two frames of the same lines joined at `f` (0 = `from`, 1 = `to`); a line in only one fades with it.
func focusJoinLines(_ from: [FocusLineState], _ to: [FocusLineState], _ f: Float) -> [FocusLineState] {
    if f <= 0 { return from }
    if f >= 1 { return to }
    func lerp(_ a: Float, _ b: Float) -> Float { a + (b - a) * f }
    var b: [Int: FocusLineState] = [:]
    for l in to { b[l.index] = l }
    var out: [FocusLineState] = []
    out.reserveCapacity(from.count + 2)
    var seen = Set<Int>()
    for la in from {
        seen.insert(la.index)
        var l = la
        if let lb = b[la.index] {
            l.y = lerp(la.y, lb.y)
            l.yCenter = lerp(la.yCenter, lb.yCenter)
            l.cur = lerp(la.cur, lb.cur)
            l.scale = lerp(la.scale, lb.scale)
            l.tone = lerp(la.tone, lb.tone)
            l.soak = lerp(la.soak, lb.soak)
            l.opacityIn = lerp(la.opacityIn, lb.opacityIn)
            l.entryOp = lerp(la.entryOp, lb.entryOp)
        } else {
            l.entryOp = la.entryOp * (1 - f)
        }
        l.moving = true
        out.append(l)
    }
    for lb in to where !seen.contains(lb.index) {
        var l = lb
        l.entryOp = lb.entryOp * f
        l.moving = true
        out.append(l)
    }
    return out
}

/// After a release the still frame of the line starting at `targetStartSec` holds until the live lyrics reach it: once the
/// scroll into that line and the line before's glide have run (`FocusInkParams.scrollSec`, `leaveGlideSec`), or the
/// next line has begun, the live frame is the same but for a line still dissolving above — the stage fades from the
/// still frame to the live one over a moment, so that one comes back softly. A song clock well before the line (a
/// skip, a seek from the bar) hands back at once.
func focusScrubHandedOver(songSec: Double, targetStartSec: Double, nextStartSec: Double?) -> Bool {
    songSec >= targetStartSec + max(FocusInkParams.scrollSec, FocusInkParams.leaveGlideSec)
        || (nextStartSec.map { songSec >= $0 } ?? false)
        || songSec < targetStartSec - 0.5
}

// MARK: - The ×

/// The scrub's ×: an oval on the inverse surface, filled with the error colour while the finger is on it (letting
/// go there cancels). Android drawScrubCancelMark.
struct ScrubCancelMark: View {
    var on: Bool
    var scheme: CoverScheme

    var body: some View {
        let ink = on ? scheme.onError : scheme.inverseOnSurface
        Capsule()
            .fill(on ? scheme.error : scheme.inverseSurface.opacity(0.9))
            .frame(width: FocusScrubParams.cancelWidth, height: FocusScrubParams.cancelHeight)
            .overlay {
                Path { p in
                    p.move(to: CGPoint(x: 0, y: 0))
                    p.addLine(to: CGPoint(x: 14, y: 14))
                    p.move(to: CGPoint(x: 0, y: 14))
                    p.addLine(to: CGPoint(x: 14, y: 0))
                }
                .stroke(ink, style: StrokeStyle(lineWidth: 2.5, lineCap: .round))
                .frame(width: 14, height: 14)
            }
            .allowsHitTesting(false)
            .accessibilityHidden(true)
    }
}

/// The × of a hold at `hold` (global points), drawn over whatever this overlays.
struct ScrubCancelOverlay: View {
    var hold: CGPoint?
    var on: Bool
    var scheme: CoverScheme

    var body: some View {
        GeometryReader { g in
            if let hold {
                let o = g.frame(in: .global).origin
                ScrubCancelMark(on: on, scheme: scheme)
                    .position(x: hold.x - o.x, y: hold.y - FocusScrubParams.cancelLift - o.y)
            }
        }
        .allowsHitTesting(false)
    }
}

/// Focus's ×: reads the host's scrub on its own, so a scrub's start, end and ×-entering re-render only this.
struct FocusScrubCancelMark: View {
    var host: FocusInkHost
    var scheme: CoverScheme

    var body: some View {
        let s = host.scrub
        ScrubCancelOverlay(hold: s.map { CGPoint(x: $0.startX, y: $0.startY) }, on: s?.cancel ?? false, scheme: scheme)
    }
}
