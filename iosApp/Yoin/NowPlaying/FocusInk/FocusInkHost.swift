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
    /// The song's lyrics are still being fetched (the stage keeps the lyric area through a track change meanwhile).
    var lyricsLoading = false

    static func == (a: FocusInkSong, b: FocusInkSong) -> Bool {
        a.id == b.id && a.coverKey == b.coverKey && a.lines == b.lines && a.lyricsLoading == b.lyricsLoading
    }
}

struct FocusInkLyric: Equatable, Sendable {
    var start: Double
    var text: String
}

/// A lyric line as it stands on screen (global), for VoiceOver.
struct FocusLyricRow: Equatable {
    var line: Int
    var startSec: Double
    var text: String
    var frame: CGRect
    var current: Bool
}

/// A transport key tap (focus-interact): its centre (global points), when, and which.
struct FocusInkTransportTap {
    enum Kind { case playPause, next, previous }
    var center: CGPoint
    var at: Double
    var kind: Kind
}

/// `FocusKeyInks` as the controls' colours, with the paper's side.
struct FocusInkKeys: Equatable {
    struct Key: Equatable {
        var fill: Color
        var glyph: Color
        init(_ k: FocusKeyInk) {
            fill = Color(focusArgb: FocusInkColor.toArgb(k.fill))
            glyph = Color(focusArgb: FocusInkColor.toArgb(k.glyph))
        }
    }
    var strong: Key
    var middle: Key
    var quiet: Key
    var dark: Bool

    init(_ inks: FocusKeyInks, dark: Bool) {
        strong = Key(inks.strong)
        middle = Key(inks.middle)
        quiet = Key(inks.quiet)
        self.dark = dark
    }
}

@MainActor
@Observable
final class FocusInkHost {
    // MARK: Reported by the layouts

    /// A layout is showing a focus v15 can lay out (the phone column, the enlarged column, the two columns).
    var eligible = false
    /// The two-column layout (cover top-left, lyrics in the right column).
    var twoColumn = false
    /// Focus is asked for (the stage's target; Android's raw request, round 7c).
    @ObservationIgnored var request = false
    /// The ink lyrics' column (stage points): left edge and width. nil: the stage's own phone rule.
    @ObservationIgnored var lyricColumn: (left: CGFloat, width: CGFloat)?
    /// The width the lines' type size goes by, where they run wider than their column (Android lyricTypeColumn).
    @ObservationIgnored var lyricTypeColumn: CGFloat?
    /// Global points, written on layout, read per frame. NaN: not known.
    @ObservationIgnored var controlsTop: CGFloat = .nan
    @ObservationIgnored var titleTop: CGFloat = .nan
    /// The title's and the artist line's letters (global); the About facts' letters and the
    /// spine's; the times over it. The picture's ground comes up under each (FocusTextGround).
    @ObservationIgnored var titleInk: CGRect?
    @ObservationIgnored var artistInk: CGRect?
    var titleRect: CGRect? { titleInk.map { t in artistInk.map { t.union($0) } ?? t } }
    @ObservationIgnored var aboutInk: CGSize?
    @ObservationIgnored var spineInkLength: CGFloat = 0
    @ObservationIgnored var timesRect: CGRect?
    /// The title's left edge (global): About under the two-column cover lines up with it.
    @ObservationIgnored var titleLeft: CGFloat = .nan
    @ObservationIgnored var lyricsTop: CGFloat = .nan
    @ObservationIgnored var lyricsBottom: CGFloat = .nan
    /// The app cover's rect on screen (global): the stage latches it at rest as its start and end.
    @ObservationIgnored var appCover: CGRect?
    /// The same outside Focus: on the frame an entry starts SwiftUI has already laid `appCover` out for Focus.
    @ObservationIgnored var restingCover: CGRect?
    /// Two columns: the app cover's size in its focus pose (NaN = unknown), for a settled Focus cover.
    @ObservationIgnored var focusCoverSize: CGFloat = .nan
    /// The controls have stepped away at ease (any layout): the first tap only brings them back.
    @ObservationIgnored var controlsAway = false
    /// The page is folding into (or out of) the pill, scaled as a whole: what the layouts report then is that scale's,
    /// not a new layout.
    @ObservationIgnored var folding: @MainActor () -> Bool = { false }
    /// YOI-47: 0..1 share of the lyric layout (1 = lyrics, 0 = the composition without them).
    @ObservationIgnored var lyricsLaid: Float = 1
    /// The song and its clock.
    @ObservationIgnored var song: FocusInkSong?
    @ObservationIgnored var coverSource: (@MainActor () async -> CGImage?)?
    @ObservationIgnored var position: @MainActor () -> Double = { 0 }
    @ObservationIgnored var playing: @MainActor () -> Bool = { false }
    /// YOI-70: a finger holds the song's time on the progress bar, or its seek hasn't landed yet.
    @ObservationIgnored var scrubbing: @MainActor () -> Bool = { false }
    /// YOI-70: counts the times `position` was moved by hand (a progress-bar drag's preview, its release, a cancel).
    @ObservationIgnored var positionEpoch: @MainActor () -> Int = { 0 }
    /// Which way the last skip went (+1 next, −1 previous).
    @ObservationIgnored var skipDirection = 1
    @ObservationIgnored var transportTap: FocusInkTransportTap?
    /// A tap that brought the controls back (global): the ink parts from the finger.
    @ObservationIgnored var summonRequest: CGPoint?
    /// A tap on a lyric line (51): the song goes there, the lines glide to it.
    @ObservationIgnored var seekRequest: FocusLyricTap?
    /// A tap in the lyric column where no line stands stirs the ink a little (global).
    @ObservationIgnored var stirRequest: CGPoint?
    /// YOI-47: a double tap on the cover liked the song here (global): the heart and the ring, next frame.
    @ObservationIgnored var likeRequest: CGPoint?
    /// The transport (its keys, the progress bar and the times), global, or nil: while it shows, a tap there and
    /// within a margin round it is the controls', never the lyrics' (YOI-47, controls first).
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
    /// Two columns without lyrics: the text column's width beside the cover (`FocusSoloLayout`), else nil.
    var soloColumnWidth: CGFloat?
    /// The pool's own text tones (the palette's title and dim): the app's texts over the pool take them.
    var textTitle: Color?
    var textDim: Color?
    /// The transport's keys in the pool's own ink (FocusKeyInks), or nil before the first cover is read.
    var keyInks: FocusInkKeys?
    /// Status-bar icons over the cover's top: light where its top is dark.
    var lightStatusBar = false
    /// The picture stands under the status bar (`focusOwnsStatusBar`).
    var ownsStatusBar = false
    /// How much of the controls shows over the lyrics (1; at ease 0), on the stage's clock: the keys fade by it
    /// (`FocusKeysFade`), and the lines stay clear of them by as much.
    var keysShown: Double = 1

    /// The stage's own progress (0 rest … 1 focus), the chrome's and the edge dots' (per frame).
    @ObservationIgnored var stageProgress: Float = 0
    /// The lyric column (global) while the stage draws lines: a tap there belongs to the lyrics.
    @ObservationIgnored var lyricArea: CGRect?
    /// The lyric line at a point (global) of the last frame.
    @ObservationIgnored var lyricTapAt: @MainActor (CGPoint) -> FocusLyricTap? = { _ in nil }
    /// The lines there are to read in the last frame, for VoiceOver.
    @ObservationIgnored var lyricRows: @MainActor () -> [FocusLyricRow] = { [] }
    /// The stage cover's rect now (global), for taps on it.
    @ObservationIgnored var stageCover: CGRect = .zero
    /// The engine asks the frame loop to run (focus moved, a song arrived).
    @ObservationIgnored var wake: () -> Void = {}

    /// Round the transport, while it shows, a tap is the controls' (points).
    static let controlsTapMargin: CGFloat = 16

    /// A tap at `p` (global) is the transport's: it shows, and the tap is on it or within the margin round it.
    func onControls(_ p: CGPoint) -> Bool {
        focusTapOnControls(p, controls: controlsAway ? nil : controlsRect, margin: Self.controlsTapMargin)
    }

    /// A tap at `p` (global) is on the lyric column.
    func onLyrics(_ p: CGPoint) -> Bool { lyricArea?.contains(p) == true }

    /// The title has left the page (a short window's bar carries it): no ground, no facts where it stood.
    func titleGone() {
        titleInk = nil
        artistInk = nil
        titleTop = .nan
        titleLeft = .nan
    }

    /// Clears what a layout reported (another layout takes over).
    func resign() {
        eligible = false
        request = false
    }

    /// True when `NowPlayingView` reports anchor frames in `nowPlayingPageSpace` (stage-local)
    /// rather than `.global` window coordinates, so `FocusInkEngine` does not subtract global origin.
    @ObservationIgnored var coordsAreLocal = false

    /// Resets Focus visual ownership when a resident Now Playing page closes so the next open
    /// never inherits stale `ownsCover`, `keysShown == 0`, or Focus status-bar polarity (YOI-187).
    func resetForClose() {
        request = false
        controlsAway = false
        if ownsCover { ownsCover = false }
        if ownsLyrics { ownsLyrics = false }
        if poolActive { poolActive = false }
        if ownsStatusBar { ownsStatusBar = false }
        if keysShown != 1 { keysShown = 1 }
        if spine != nil { spine = nil }
        if aboutBlock != nil { aboutBlock = nil }
        if soloColumnWidth != nil { soloColumnWidth = nil }
        stageProgress = 0
        lyricArea = nil
        stageCover = .zero
        summonRequest = nil
        seekRequest = nil
        stirRequest = nil
        likeRequest = nil
    }
}

/// The app's own lyrics step away in Focus: the ink draws them, or there are none timed to it (Android: the picture
/// alone, in every layout). While they load (`synced` nil, `none` false) the app's place holder stays.
func focusHidesList(inkDraws: Bool, none: Bool, synced: Bool?) -> Bool { inkDraws || none || synced == false }

/// The controls' tap priority in Focus (YOI-47, Android focusTapOnControls): their rect and a margin round it.
func focusTapOnControls(_ p: CGPoint, controls: CGRect?, margin: CGFloat) -> Bool {
    guard let r = controls, !r.isEmpty else { return false }
    return r.insetBy(dx: -margin, dy: -margin).contains(p)
}

/*
 * The app's side of Focus on the stage's clock (Android round 7c, "one clock"): the stage's progress e runs at the
 * script's pace in (0.52 s, easing in over 0.04 s) and on the settle spring out, 0.35 s with Reduce Motion
 * (FocusInkHandoff). The
 * app's own pose, chrome, list and text tones move by SwiftUI animations that run the same e(t) and the same
 * phase curves, started in the same transaction as the stage's target, so the two read as one move.
 */
enum FocusInkClock {
    enum Phase: Sendable {
        /// The app's pose (cover, layout): the sinking cover's ease (entry geo; exit focusExitPose).
        case pose
        /// The chrome (top bar, tabs, rating, pills): gone by e .33; back early in the exit.
        case chrome
        /// The app's lyric list: leaves over e .12–.50, comes back over e .40–.15.
        case list
        /// The texts' pool tones: over e .25–.75; leaving, at once (e 1–.82): the ink under the title goes first.
        case tones
    }

    /// The handoff's progress t seconds after Focus was asked for (the same ODE FocusInkHandoff integrates: v → rate
    /// with a 0.04 s time constant) or left (its spring).
    static func progress(_ t: Double, entering: Bool) -> Double {
        if !entering { return FocusExitSpring.progress(t) }
        let e = (t - focusEntryEase * (1 - exp(-t / focusEntryEase))) / focusEntrySec
        return min(max(e, 0), 1)
    }

    /// How far (0…1) a phase has come at stage progress e, entering or leaving (both read from rest = 0).
    static func fraction(_ phase: Phase, e: Double, entering: Bool) -> Double {
        let en = focusEntry(Float(e), reduced: false, outward: !entering)
        switch phase {
        case .pose: return Double(en.geo)
        case .chrome: return entering ? Double(en.chrome) : sstep(0, 0.6, e)
        case .list: return entering ? Double(en.oldLyrics) : Double(focusReturnInkShare(Float(e)))
        case .tones: return entering ? sstep(0.25, 0.75, e) : sstep(0.82, 1, e)
        }
    }

    static func duration(entering: Bool, reduced: Bool) -> Double {
        reduced ? focusReducedSec : entering ? focusEntrySec + focusEntryEase + 0.01 : FocusExitSpring.duration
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
        if time >= FocusInkClock.duration(entering: entering, reduced: false) { return nil }
        let e = FocusInkClock.progress(time, entering: entering)
        // entering, e runs 0 → 1; leaving, 1 → 0 and the change done is 1 − phase(e)
        let done = FocusInkClock.fraction(phase, e: e, entering: entering)
        let f = entering ? done : 1 - done
        return value.scaled(by: f)
    }
}
