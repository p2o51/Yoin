import Foundation
import YoinShared

/*
 * YOI-47 (Android #499, FocusInkLyricSwap.kt): a track change in Focus carries the lyrics the way Now Playing's open
 * lyrics do (LyricsTrackSlide): the finished song's lines drift up a quarter of the window and dissolve (the slow
 * effects fade, so they still read while they go), and the next song's rise in from a quarter below — both on the
 * same springs, reversed for a step back in the queue. The old lines hold their last playhead. The cover does its own
 * thing meanwhile (or nothing, for the same cover).
 */

/// A spring from 0 to 1 at rest, read at any time (Compose's `TargetBasedAnimation(spring)` on a Float): damping ratio
/// and stiffness from the shared motion tokens, mass 1, done once it stays within 0.01 of its target.
struct FocusSpringCurve: Sendable {
    let dampingRatio: Double
    let stiffness: Double
    /// When it has settled (s).
    let sec: Double

    init(dampingRatio: Double, stiffness: Double) {
        self.dampingRatio = dampingRatio
        self.stiffness = stiffness
        var last = 0.0
        var t = 0.0
        while t < 4 {
            if abs(Self.value(t, dampingRatio, stiffness) - 1) >= 0.01 { last = t }
            t += 0.001
        }
        sec = last + 0.001
    }

    init(_ s: YoinTokens.MotionSpring) {
        self.init(dampingRatio: Double(s.damping), stiffness: Double(s.stiffness))
    }

    /// The value at `t` s (1 once settled).
    func at(_ t: Double) -> Float {
        t >= sec ? 1 : Float(Self.value(max(t, 0), dampingRatio, stiffness))
    }

    /// x(t) of a unit step on a damped spring starting at rest (mass 1).
    private static func value(_ t: Double, _ z: Double, _ k: Double) -> Double {
        let w = k.squareRoot()
        if z < 1 {
            let wd = w * (1 - z * z).squareRoot()
            return 1 - exp(-z * w * t) * (cos(wd * t) + z * w / wd * sin(wd * t))
        }
        if z == 1 { return 1 - exp(-w * t) * (1 + w * t) }
        let s = (z * z - 1).squareRoot()
        let r1 = -w * (z - s), r2 = -w * (z + s)
        return 1 - (r2 * exp(r1 * t) - r1 * exp(r2 * t)) / (r2 - r1)
    }
}

/// The lyrics' own track change in Focus, whatever the cover does (Android FocusLyricSwap).
@MainActor
final class FocusLyricSwap {
    /// The song leaving, its glyphs, and where its playhead stopped.
    private(set) var old: FocusInkTrackLyrics?
    private(set) var oldAtlas: FocusInkAtlas?
    private(set) var oldSec = 0.0
    /// The song coming in (its lyrics' key), and the direction (+1 next, −1 back).
    private(set) var inKey: String?
    private(set) var dir = 1

    private var t = Double.nan
    private var inT = Double.nan

    /// The old lines still show.
    var leaving: Bool { old != nil && !t.isNaN && t < Self.outSec }

    /// The new song's lines are still rising in (from when their glyphs were ready).
    func entering(_ key: String?) -> Bool { key != nil && key == inKey && (inT.isNaN || inT < Self.inSec) }

    /// A song change while lines show: `from` leaves (frozen at `fromSec`), the song `toKey` comes in.
    func start(from: FocusInkTrackLyrics?, fromAtlas: FocusInkAtlas?, fromSec: Double, toKey: String?, direction: Int) {
        old = (from?.lineCount ?? 0) > 0 && fromAtlas != nil ? from : nil
        oldAtlas = old != nil ? fromAtlas : nil
        oldSec = fromSec
        inKey = toKey
        dir = direction < 0 ? -1 : 1
        t = 0
        inT = .nan
    }

    func clear() {
        old = nil
        oldAtlas = nil
        inKey = nil
        t = .nan
        inT = .nan
    }

    /// One frame; `inReady`: the new song's glyphs are there. Its lines start rising once the old ones have mostly
    /// dissolved (`inGate`): 51 「全部向上一起溶解，然后下一首的歌词进来」 — never two legible songs in the same rows.
    func step(_ dt: Double, inReady: Bool) {
        if !t.isNaN { t += dt }
        if inKey != nil {
            if inT.isNaN {
                let oldGone = old == nil || t.isNaN || t >= Self.inStartSec
                if inReady && oldGone { inT = 0 }
            } else {
                inT += dt
            }
        }
        if !t.isNaN && t >= Self.outSec {
            old = nil
            oldAtlas = nil
        }
        if !inT.isNaN && inT >= Self.inSec && old == nil {
            inKey = nil
            t = .nan
            inT = .nan
        }
    }

    /// The leaving lines: how far up (share of the window × `dir`) and their alpha.
    func outLift() -> Float { t.isNaN ? 0 : Self.slide.at(t) }
    func outAlpha() -> Float { t.isNaN ? 1 : 1 - Self.fadeOutK.at(t) }

    /// The coming lines: how far below (share of the window × `dir`, 1 → 0) and their alpha.
    func inDrop() -> Float { inT.isNaN ? 1 : 1 - Self.slide.at(inT) }
    func inAlpha() -> Float { inT.isNaN ? 0 : Self.fadeInK.at(inT) }

    /// The share of the lyric window a song's lines travel (LyricsTrackSlide's quarter).
    nonisolated static let travel: Float = 0.25
    /// The old lines' alpha below which the new ones begin.
    nonisolated static let inGate: Float = 0.15

    // Now Playing's own springs (Android LyricsTrackTransition): the slide on the expressive default spatial spring,
    // the leaving lines on the slow effects fade, the coming ones on the default effects fade
    nonisolated static let slide = FocusSpringCurve(Tokens.motion.expressiveDefaultSpatial)
    nonisolated static let fadeOutK = FocusSpringCurve(Tokens.motion.expressiveSlowEffects)
    nonisolated static let fadeInK = FocusSpringCurve(Tokens.motion.expressiveDefaultEffects)
    nonisolated static let outSec = max(slide.sec, fadeOutK.sec)
    nonisolated static let inSec = max(slide.sec, fadeInK.sec)

    /// When the old lines have faded to `inGate` (s from the change): the new ones start rising then.
    nonisolated static let inStartSec: Double = {
        var lo = 0.0, hi = fadeOutK.sec
        for _ in 0..<40 {
            let mid = (lo + hi) / 2
            if 1 - fadeOutK.at(mid) > inGate { lo = mid } else { hi = mid }
        }
        return hi
    }()
    nonisolated static var totalSec: Double { inStartSec + inSec }
}

/// The lines one frame draws during a lyric track change (Android focusSwapLines): the coming song's only once they
/// show at all, the leaving song's first (they are the ones on screen when the change begins), and neither side
/// taking every slot — the leaving block keeps at least half of `max` while the coming one is in.
func focusSwapLines(_ own: [FocusLineState], _ leaving: [FocusLineState], max: Int) -> [FocusLineState] {
    let shown = own.filter { $0.opacityIn * $0.entryOp > 1e-4 }
    let gone = leaving.filter { $0.opacityIn * $0.entryOp > 1e-4 }
    if gone.isEmpty { return Array(shown.prefix(max)) }
    let keep = Array(gone.prefix(Swift.max(max / 2, max - shown.count)))
    return keep + Array(shown.prefix(max - keep.count))
}

/*
 * YOI-47 (51's pick), the like: a double tap on the Focus cover only ever likes. A liked song stays liked — the heart
 * and its ring play again, nothing is toggled. The like itself is the ♡ button's own call; this gate keeps a second
 * double tap from reaching that toggle before the first like has landed in the state (Android FocusLikeGate).
 */
final class FocusLikeGate {
    private let holdSec: Double
    private var pendingSong: String?
    private var pendingAt = 0.0

    init(holdSec: Double = FocusLikeGate.defaultHoldSec) { self.holdSec = holdSec }

    /// How long a like on its way holds back another (the state normally answers well within it).
    static let defaultHoldSec = 3.0

    /// Whether this double tap calls the like: only for a song not liked, and not while a like for it is on its way.
    func shouldLike(songId: String, starred: Bool, now: Double) -> Bool {
        if starred { return false }
        if pendingSong == songId && now - pendingAt < holdSec { return false }
        pendingSong = songId
        pendingAt = now
        return true
    }
}

/// The like's heart and ring (s): bloom, hold, dissolve; Reduce Motion's still fade.
let focusLikeSec = 3.8
let focusLikeStillSec = 1.5
