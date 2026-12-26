import SwiftUI

/*
 * YOI-70 (51): while a finger drags the progress bar, Now Playing shows the song where the finger is — Focus's
 * ink lyrics, the compact lyric lines, the expanded Lyrics page and the times all follow it before the seek
 * (Android NowPlayingTransportSignal.shownPositionMs). Let go and the seek lands there; slide up onto the oval ×
 * above the finger and let go, and the drag is called off (no seek, everything back on the song's own time).
 */

/// The pure rules behind the shown position and the bar's ×.
enum ScrubPreviewRules {
    /// A released drag's time is shown until the player is this close to it (s)…
    static let landedSec = 0.9
    /// …or for at most this long (s; a seek the player refused).
    static let holdMaxSec = 2.5
    /// A player that shows the seek's time at once can still report its old time in the next moment: being there
    /// only counts as landed for good this long (s) after the release.
    static let settleSec = 0.25

    /// What Now Playing shows as the song's time. No preview: the live one. A drag running (`releasedAt` nil):
    /// the finger's time. Released: the finger's time until the player gets within `landedSec` of it, or
    /// `holdMaxSec` has passed, so the lyrics don't flash back to where the song was before the seek lands.
    static func shownSec(live: Double, preview: Double?, releasedAt: Double?, now: Double) -> Double {
        guard let preview else { return live }
        guard let releasedAt else { return preview }
        return landed(live: live, preview: preview, releasedAt: releasedAt, now: now) ? live : preview
    }

    static func landed(live: Double, preview: Double, releasedAt: Double, now: Double) -> Bool {
        abs(live - preview) < landedSec || now - releasedAt > holdMaxSec
    }
}

/// The oval × that rides above the dragging finger (Android WaveProgressBar's cancelMark), in points from the
/// bar's own top edge (its 40 pt frame).
enum ScrubCancelMark {
    /// The ×'s centre sits this far above the bar's top…
    static let lift: CGFloat = 72
    /// …and the finger counts as on it once it is less than this far below that centre.
    static let reach: CGFloat = 30
    static let width: CGFloat = 64
    static let height: CGFloat = 44

    /// The finger (bar-local y; negative above the bar) is on the ×.
    static func isOn(fingerY: CGFloat) -> Bool { fingerY <= -(lift - reach) }

    /// The ×'s centre x for a finger at `fingerX` on a bar `barWidth` wide: over the finger, kept on the bar.
    static func centerX(fingerX: CGFloat, barWidth: CGFloat) -> CGFloat {
        let half = width / 2
        guard barWidth > width else { return barWidth / 2 }
        return min(max(fingerX, half), barWidth - half)
    }
}

/// The colours of the bar's × (CoverScheme's inverse surface; the error colour while the finger is on it).
public struct ScrubCancelColors {
    public var surface: Color
    public var ink: Color
    public var hot: Color
    public var onHot: Color

    public init(surface: Color, ink: Color, hot: Color, onHot: Color) {
        self.surface = surface
        self.ink = ink
        self.hot = hot
        self.onHot = onHot
    }
}

/// Now Playing's one override of the song's position while the progress bar is dragged. Put in the environment
/// by NowPlayingView; `PlaybackPosition`, the expanded list's line watcher and Focus's stage clock read the
/// position through `shownSec(_:)`.
@MainActor
@Observable
final class NowPlayingScrubPreview {
    /// The time under the finger (s), held after a release until the seek lands; nil: no drag (or the finger is
    /// on the ×).
    private(set) var previewSec: Double?
    @ObservationIgnored private var releasedAt: Double?
    /// The release's seek has landed: the live time shows from here on (so a later seek elsewhere within the
    /// hold never brings the dragged time back).
    @ObservationIgnored private var landed = false
    @ObservationIgnored private var generation = 0
    /// Counts the shown time's jumps by hand (a preview moving, a release, a cancel), for Focus's stage clock.
    @ObservationIgnored private(set) var epoch = 0
    @ObservationIgnored var clock: () -> Double = { ProcessInfo.processInfo.systemUptime }

    /// The finger's time while it drags (nil: lifted, or on the ×).
    func preview(_ sec: Double?) {
        generation &+= 1
        releasedAt = nil
        landed = false
        if previewSec != sec {
            previewSec = sec
            epoch &+= 1
        }
    }

    /// Let go on the bar: the seek's time shows until the player gets there.
    func released(_ sec: Double) {
        generation &+= 1
        let mine = generation
        releasedAt = clock()
        landed = false
        previewSec = sec
        epoch &+= 1
        // the hold's end clears it even if nothing redraws meanwhile (a paused song)
        Task { @MainActor [weak self] in
            try? await Task.sleep(for: .seconds(ScrubPreviewRules.holdMaxSec + 0.1))
            guard let self, self.generation == mine else { return }
            self.reset()
        }
    }

    /// A new song, or the page going away: nothing of a drag carries over.
    func reset() {
        generation &+= 1
        releasedAt = nil
        landed = false
        if previewSec != nil {
            previewSec = nil
            epoch &+= 1
        }
    }

    /// The shown time is held by hand (a finger on the bar, or a release whose seek hasn't landed): Focus's stage
    /// clock must not run on from it, or it drifts past the finger's time (Codex review on #556).
    var holdsTime: Bool { previewSec != nil && !landed }

    /// What Now Playing shows for the live position `live` (s).
    func shownSec(_ live: Double) -> Double {
        guard let preview = previewSec else { return live }
        if landed { return live }
        if let releasedAt, ScrubPreviewRules.landed(live: live, preview: preview, releasedAt: releasedAt, now: clock()) {
            landed = clock() - releasedAt >= ScrubPreviewRules.settleSec
            return live
        }
        return ScrubPreviewRules.shownSec(live: live, preview: preview, releasedAt: releasedAt, now: clock())
    }
}
