import SwiftUI
import os

/*
 * What the Now Playing layouts tell Focus v15's stage, and what it tells them back (Android FocusInkHost).
 * Reports the layouts make on every layout pass and values the stage writes on every frame are plain
 * (@ObservationIgnored) fields, so a frame never re-evaluates Now Playing's body; the few hand-over switches the
 * layout reads are observed and change a handful of times per focus.
 */

enum FocusInkLog {
    static let log = Logger(subsystem: "com.gpo.yoin", category: "FocusInk")
}

/// One song as the stage reads it.
struct FocusInkSong: Equatable {
    /// The song's identity (a new one is a track change).
    var id: String
    /// The cover's identity (its URL, or the mock album's id).
    var coverKey: String
    /// Synced lines only, sorted: start (s) and text. Empty: no ink lyrics (the app's own list shows).
    var lines: [FocusInkLyric]

    static func == (a: FocusInkSong, b: FocusInkSong) -> Bool {
        a.id == b.id && a.coverKey == b.coverKey && a.lines == b.lines
    }
}

struct FocusInkLyric: Equatable, Sendable {
    var start: Double
    var text: String
}

/// A transport key tap (focus-interact): its centre (global points), when, and which.
struct FocusInkTransportTap {
    enum Kind { case playPause, next, previous }
    var center: CGPoint
    var at: Double
    var kind: Kind
}

@MainActor
@Observable
final class FocusInkHost {
    /// At most this many lines answer taps.
    static let maxHits = 16

    // MARK: Reported by the layouts

    /// A layout is showing a focus v15 can lay out (the phone column, the enlarged column, the two columns).
    var eligible = false
    /// The two-column layout (cover top-left, lyrics in the right column).
    var twoColumn = false
    /// Focus is asked for (the stage's target; Android's raw request, round 7c).
    @ObservationIgnored var request = false
    /// The ink lyrics' column (stage points): left edge and width. nil: the stage's own phone rule.
    @ObservationIgnored var lyricColumn: (left: CGFloat, width: CGFloat)?
    /// Global points, written on layout, read per frame. NaN: not known.
    @ObservationIgnored var controlsTop: CGFloat = .nan
    @ObservationIgnored var titleTop: CGFloat = .nan
    /// The title's left edge (global): About under the two-column cover lines up with it.
    @ObservationIgnored var titleLeft: CGFloat = .nan
    @ObservationIgnored var lyricsTop: CGFloat = .nan
    @ObservationIgnored var lyricsBottom: CGFloat = .nan
    /// The app cover's rect on screen (global): the stage latches it at rest as its start and end.
    @ObservationIgnored var appCover: CGRect?
    /// Two columns: the app cover's size in its focus pose (NaN = unknown), for a settled Focus cover.
    @ObservationIgnored var focusCoverSize: CGFloat = .nan
    /// The controls show (1) or have stepped away at ease (0): the ink lyrics stay clear of them by this much.
    @ObservationIgnored var controlsShown: Float = 1
    /// The controls have stepped away at ease (any layout): the first tap only brings them back.
    @ObservationIgnored var controlsAway = false
    /// The song and its clock.
    @ObservationIgnored var song: FocusInkSong?
    @ObservationIgnored var coverSource: (@MainActor () async -> CGImage?)?
    @ObservationIgnored var position: @MainActor () -> Double = { 0 }
    @ObservationIgnored var playing: @MainActor () -> Bool = { false }
    /// Which way the last skip went (+1 next, −1 previous).
    @ObservationIgnored var skipDirection = 1
    @ObservationIgnored var transportTap: FocusInkTransportTap?
    /// A lyric tap's seek (the line's index) and where it landed (global), read by the stage's next frame.
    @ObservationIgnored var seekRequest = -1
    @ObservationIgnored var seekTap: CGPoint?
    /// A tap that brought the controls back (global): the ink parts from the finger.
    @ObservationIgnored var summonRequest: CGPoint?
    /// The transport (its keys, the progress bar and the times), global, or nil: while it shows, a tap there and within
    /// `controlsTapMargin` of it is the controls', never a lyric line's (YOI-66; Android YOI-47's controls first).
    @ObservationIgnored var controlsRect: CGRect?

    // MARK: Written by the stage

    /// The stage has the song ready (cover, pool texture, glyphs) and the layout is eligible: Focus rides the
    /// stage's clock (the app's focus is animated on FocusInkClock, its cover and list handed over).
    var drives = false
    /// The stage draws and owns the cover: the layout hides its own (it still takes the taps).
    var ownsCover = false
    /// The stage draws the lyrics: the layout's list steps aside (on FocusInkClock's list curve).
    var ownsLyrics = false
    /// The pool paints the room: the background's own focus field steps aside.
    var poolActive = false
    /// Where the stage stands the album's spine (stage points), or nil.
    var spine: CGRect?
    /// Two columns: the About facts under the cover (stage points: x, top, width, bottom), or nil.
    var aboutBlock: CGRect?
    /// The pool's own text tones (the palette's title and dim): the app's texts over the pool take them.
    var textTitle: Color?
    var textDim: Color?
    /// Status-bar icons over the cover's top: light where its top is dark.
    var lightStatusBar = false

    /// The stage's own progress (0 rest … 1 focus), the chrome's and the edge dots' (per frame).
    @ObservationIgnored var stageProgress: Float = 0
    /// The ink lines a tap can find (global rects), their indices and start times (s).
    @ObservationIgnored var lineHits: [CGRect] = []
    @ObservationIgnored var lineHitIndex: [Int] = []
    @ObservationIgnored var lineHitStart: [Double] = []
    @ObservationIgnored var lineHitGap: CGFloat = 13
    /// The stage cover's rect now (global), for taps on it.
    @ObservationIgnored var stageCover: CGRect = .zero
    /// The engine asks the frame loop to run (focus moved, a song arrived).
    @ObservationIgnored var wake: () -> Void = {}

    /// The line a tap at `p` (global) aims at (the prototype's lineAt), or nil: its slot in `lineHits`.
    func hitLine(_ p: CGPoint) -> Int? {
        var best: Int?
        var bd = CGFloat.greatestFiniteMagnitude
        let g = lineHitGap / CGFloat(FocusInkParams.gap)
        for (k, b) in lineHits.enumerated() {
            if p.x < b.minX - 16 * g || p.x > b.maxX + 20 * g { continue }
            let d = p.y < b.minY ? b.minY - p.y : p.y > b.maxY ? p.y - b.maxY : 0
            if d <= lineHitGap / 2 + 3 * g && d < bd {
                bd = d
                best = k
            }
        }
        return best
    }

    /// Round the transport, while it shows, a tap is the controls' (points).
    static let controlsTapMargin: CGFloat = 16

    /// A tap at `p` (global) is the transport's: it shows, and the tap is on it or within the margin round it.
    func onControls(_ p: CGPoint) -> Bool {
        guard !controlsAway, let r = controlsRect, !r.isEmpty else { return false }
        return r.insetBy(dx: -Self.controlsTapMargin, dy: -Self.controlsTapMargin).contains(p)
    }

    /// Clears what a layout reported (another layout takes over).
    func resign() {
        eligible = false
        request = false
    }
}

/*
 * The app's side of Focus on the stage's clock (Android round 7c, "one clock"): the stage's progress e runs at the
 * script's pace — 0.9 s in, 0.5 s out, 0.35 s with Reduce Motion — easing in over 0.06 s (FocusInkHandoff). The
 * app's own pose, chrome, list and text tones move by SwiftUI animations that run the same e(t) and the same
 * phase curves, started in the same transaction as the stage's target, so the two read as one move.
 */
enum FocusInkClock {
    enum Phase: Sendable {
        /// The app's pose (cover, layout): the sinking cover's ease (entry geo; exit e³).
        case pose
        /// The chrome (top bar, tabs, rating, pills): gone by e .33; back early in the exit.
        case chrome
        /// The app's lyric list: leaves over e .12–.50.
        case list
        /// The texts' pool tones: over e .25–.75.
        case tones
    }

    /// The handoff's progress t seconds after the target flipped (from rest, the same ODE FocusInkHandoff
    /// integrates: v → rate with a 0.06 s time constant).
    static func progress(_ t: Double, duration: Double) -> Double {
        let tau = 0.06
        let rate = 1 / duration
        let e = rate * (t - tau * (1 - exp(-t / tau)))
        return min(max(e, 0), 1)
    }

    /// How far (0…1) a phase has come at stage progress e, entering or leaving (both read from rest = 0).
    static func fraction(_ phase: Phase, e: Double, entering: Bool) -> Double {
        let en = focusEntry(Float(e), reduced: false, outward: !entering)
        switch phase {
        case .pose: return Double(en.geo)
        case .chrome: return entering ? Double(en.chrome) : sstep(0, 0.6, e)
        case .list: return Double(en.oldLyrics)
        case .tones: return sstep(0.25, 0.75, e)
        }
    }

    static func duration(entering: Bool, reduced: Bool) -> Double {
        reduced ? focusReducedSec : entering ? focusEntrySec : focusExitSec
    }

    static func animation(_ phase: Phase, entering: Bool, reduced: Bool) -> Animation {
        if reduced { return .linear(duration: focusReducedSec) }
        return Animation(FocusInkPhaseAnimation(phase: phase, entering: entering))
    }
}

/// A SwiftUI animation that runs a property along one of the stage's phase curves (FocusInkClock).
struct FocusInkPhaseAnimation: CustomAnimation {
    var phase: FocusInkClock.Phase
    var entering: Bool

    func animate<V: VectorArithmetic>(value: V, time: TimeInterval, context: inout AnimationContext<V>) -> V? {
        let dur = FocusInkClock.duration(entering: entering, reduced: false)
        // a little past the clock's own end: the 0.06 s ease-in delays arrival by about that much
        if time >= dur + 0.08 { return nil }
        let e = FocusInkClock.progress(time, duration: dur)
        // entering, e runs 0 → 1; leaving, 1 → 0 and the change done is 1 − phase(e)
        let f = entering ? FocusInkClock.fraction(phase, e: e, entering: true)
                         : 1 - FocusInkClock.fraction(phase, e: 1 - e, entering: false)
        return value.scaled(by: f)
    }
}
