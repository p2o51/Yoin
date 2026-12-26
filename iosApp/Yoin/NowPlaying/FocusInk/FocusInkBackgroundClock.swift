import Foundation

/// The background's own clock (Android FocusInkBackgroundClock, owner 2026-12: 30 fps is enough for the ink, the
/// lyrics and the controls keep the display's rate). The base (the pool's ink, the paper's grain, the wet fronts) and
/// the settled cover are drawn at most every `focusBackgroundFrame` of frame time; the lines over them on every frame.
struct FocusInkBackgroundClock {
    private var last: Double?
    /// A frame left the background behind: it still owes the screen its state, so the next due frame draws even if
    /// nothing else changed (a Reduce Motion fade must not end on a stale base).
    private(set) var owed = false

    /// The background may be drawn on the frame at `now` (seconds).
    func due(_ now: Double) -> Bool { focusBackgroundDue(now: now, last: last) }

    /// A frame was drawn at `now`; `background`: the base and the cover took it too.
    mutating func drew(_ now: Double, background: Bool) {
        if background { last = now }
        owed = !background
    }

    /// The stage stopped drawing: the next frame takes the background at once.
    mutating func reset() {
        last = nil
        owed = false
    }
}

/// Time, not frames: due once the period has passed since `last`, less a few ms so a refresh landing a hair early
/// isn't pushed to the next one (which would make it 20 fps on a 60 Hz screen). `last` nil: never drawn, due now.
func focusBackgroundDue(now: Double, last: Double?, period: Double = focusBackgroundFrame) -> Bool {
    guard let last else { return true }
    return now - last >= period - focusBackgroundSlack
}

let focusBackgroundFrame = 1.0 / 30
let focusBackgroundSlack = 0.004

/// The quality governor's rule: a frame is missed once its gap passes 1.6 × the shortest refresh seen,
/// never judged against more than 60 Hz (an adaptive display at rest is not a slow one).
func focusVsyncMissed(gap: Double, shortest: Double) -> Bool {
    shortest.isFinite && gap > max(shortest, 1.0 / 60) * 1.6
}
