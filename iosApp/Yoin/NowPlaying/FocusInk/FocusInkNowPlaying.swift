import SwiftUI
import UIKit

/*
 * Now Playing's side of Focus v15: the song the stage reads (the engine's, or the mock snapshot's for the
 * screenshots and the simulator), the tap layer over the stage (the cover's tap and double-tap like, summon, the lyrics' stir), and the
 * About facts under the two-column cover.
 */

@MainActor
enum FocusInkSongs {
    /// The prototype's fixed line length, for the mock snapshot's lines (they carry no times).
    static let mockLineSec = 4.6

    /// The engine's song: synced lines only (unsynced or none: the app's own list stays).
    static func song(id: String, coverKey: String, lines: [(ms: Int64, text: String)], synced: Bool,
                     loading: Bool = false) -> FocusInkSong {
        let synced: [FocusInkLyric] = synced
            ? lines.map { FocusInkLyric(start: Double($0.ms) / 1000, text: $0.text) }
                .filter { !$0.text.trimmingCharacters(in: .whitespaces).isEmpty }
                .sorted { $0.start < $1.start }
            : []
        return FocusInkSong(id: id, coverKey: coverKey, lines: synced, lyricsLoading: loading)
    }

    /// The mock snapshot's song: its lines a fixed 4.6 s apart.
    /// The mock snapshot's song: its lines a fixed 4.6 s apart, sung through three times (a song's length, so the
    /// tall windows fill as a real song's do).
    static func mockSong(id: String, coverKey: String, lines: [String]) -> FocusInkSong {
        let song = lines.isEmpty ? [] : Array(repeating: lines, count: 3).flatMap { $0 }
        return FocusInkSong(id: id, coverKey: coverKey,
                            lines: song.enumerated().map { FocusInkLyric(start: Double($0.offset) * mockLineSec, text: $0.element) })
    }

    /// The cover as an image: the server's (loaded through the app's cover cache), else the mock's mesh drawn at
    /// 1024 px.
    static func coverSource(palette: CoverPalette, seed: Int) -> @MainActor () async -> CGImage? {
        if let ref = palette.cover {
            return {
                // the app's cache holds a 640 px copy for its own views; the stage reads the original bytes the cache
                // kept on disk, up to 1600 px (Android loads the cover at the screen's width, ≤ 1600)
                if CoverArtwork.shared.image(ref) == nil { await CoverArtwork.shared.load(ref) }
                let file = CoverArtwork.file(for: ref.key)
                let full = await Task.detached(priority: .userInitiated) { () -> CGImage? in
                    let data = (try? Data(contentsOf: file)) ?? (ref.url.isFileURL ? try? Data(contentsOf: ref.url) : nil)
                    return data.flatMap { CoverArtwork.decode($0, maxPixel: 1600)?.cgImage }
                }.value
                return full ?? CoverArtwork.shared.image(ref)?.cgImage
            }
        }
        return {
            let renderer = ImageRenderer(content: CoverArt(palette: palette, cornerRadius: 0, seed: seed)
                .frame(width: 1024, height: 1024))
            renderer.scale = 1
            return renderer.cgImage
        }
    }
}

/// The mock snapshot's playhead (no engine song): it runs from the snapshot's active line while "playing".
@MainActor
final class FocusInkMockClock {
    private var base: Double
    private var since: Double?
    let length: Double
    var playing = true {
        didSet {
            guard playing != oldValue else { return }
            if playing { since = CACurrentMediaTime() } else { base = position; since = nil }
        }
    }

    init(activeLine: Int, lineCount: Int) {
        base = Double(max(0, activeLine)) * FocusInkSongs.mockLineSec + 0.4
        length = max(1, Double(lineCount * 3)) * FocusInkSongs.mockLineSec + 2
        since = CACurrentMediaTime()
    }

    var position: Double {
        let t = base + (since.map { CACurrentMediaTime() - $0 } ?? 0)
        return t.truncatingRemainder(dividingBy: length)
    }

    func seek(_ sec: Double) {
        base = sec
        if since != nil { since = CACurrentMediaTime() }
    }
}

/// The taps Focus v15 answers (Android focusInkTaps, YOI-47): the controls first — a tap on the transport or within
/// 16 pt of it while it shows is always theirs; on the stage's cover a single tap leaves focus and a double tap likes
/// the song (the single tap then waits out the double-tap interval); with the controls away any other tap brings them
/// back and parts the ink; a tap on the lyrics no longer seeks — it stirs the ink a little where it landed. Everywhere
/// else touches go through (the view isn't hit), so the transport, drags and the page's dismiss are untouched.
///
/// YOI-70: a hold on the lyric column (still for the long-press time, within UIKit's slop: a drag before it is the
/// pull-down's) starts a scrub (FocusLyricScrub): the stage previews the line the finger has moved to, letting go seeks
/// there, letting go on the × above the hold changes nothing. Once the hold has begun UIKit's exclusivity fails the tap
/// and the page's pull-down for that touch; `onScrubbing` also tells the page, so its pull-down ignores the moves.
struct FocusInkTapLayer: UIViewRepresentable {
    var host: FocusInkHost
    var active: Bool
    var onCover: () -> Void
    /// The cover's double tap (global point), or nil where this song can't be liked (a single tap then exits at once).
    var onLike: ((CGPoint) -> Void)?
    var onSummon: () -> Void
    /// YOI-70: a scrub began (true) or ended (false).
    var onScrubbing: (Bool) -> Void = { _ in }
    /// YOI-70: a scrub was let go on a line: seek the song there (s).
    var onScrubSeek: (Double) -> Void = { _ in }

    /// How long a single tap on the cover waits for a second one (Android's double-tap timeout).
    static let doubleTapSec = 0.3

    final class TapView: UIView, UIGestureRecognizerDelegate {
        weak var host: FocusInkHost?
        var active = false
        var onCover: () -> Void = {}
        var onLike: ((CGPoint) -> Void)?
        var onSummon: () -> Void = {}
        var onScrubbing: (Bool) -> Void = { _ in }
        var onScrubSeek: (Double) -> Void = { _ in }
        /// YOI-70: the lyrics' hold (a scrub while it lasts).
        private var hold: UILongPressGestureRecognizer!
        /// The controls were away when the finger came down (the touch itself wakes them).
        private var wasHidden = false
        /// A single tap on the cover waiting to see whether a second one follows.
        private var pendingCover: DispatchWorkItem?

        override init(frame: CGRect) {
            super.init(frame: frame)
            backgroundColor = .clear
            let tap = UITapGestureRecognizer(target: self, action: #selector(tapped(_:)))
            tap.cancelsTouchesInView = true
            addGestureRecognizer(tap)
            hold = UILongPressGestureRecognizer(target: self, action: #selector(held(_:)))
            hold.minimumPressDuration = FocusScrubParams.holdSec
            hold.allowableMovement = FocusScrubParams.slop
            hold.delegate = self
            addGestureRecognizer(hold)
        }

        /// YOI-70: only a touch on the lyric column (not the controls, not the cover) may become a scrub, and only
        /// while the stage draws the lines, settled in.
        func gestureRecognizer(_ g: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
            guard g === hold else { return true }
            return MainActor.assumeIsolated {
                guard active, let host, host.ownsLyrics, host.stageProgress >= 0.999 else { return false }
                let p = touch.location(in: nil)
                return !host.onControls(p) && !host.stageCover.contains(p) && host.onLyrics(p)
            }
        }

        @objc private func held(_ r: UILongPressGestureRecognizer) {
            MainActor.assumeIsolated {
                guard let host else { return }
                let p = r.location(in: nil)
                switch r.state {
                case .began:
                    let scrub = FocusScrub(startX: p.x, startY: p.y)
                    host.scrub = scrub
                    host.wake()
                    UIImpactFeedbackGenerator(style: .medium).impactOccurred()
                    onScrubbing(true)
                case .changed:
                    guard let scrub = host.scrub else { return }
                    scrub.dy = p.y - scrub.startY
                    let on = focusScrubOnCancel(p.x, p.y, startX: scrub.startX, startY: scrub.startY)
                    if on != scrub.cancel {
                        scrub.cancel = on
                        UISelectionFeedbackGenerator().selectionChanged()
                    }
                case .ended, .cancelled, .failed:
                    guard let scrub = host.scrub else { return }
                    host.scrub = nil
                    onScrubbing(false)
                    // let go on a line other than the one it began on (on the ×, or the touch taken away: nothing)
                    if r.state == .ended, !scrub.cancel, scrub.targetLine >= 0, scrub.targetLine != scrub.anchorLine {
                        host.scrubReleased = scrub
                        onScrubSeek(scrub.targetSec)
                    }
                    host.wake()
                default:
                    break
                }
            }
        }

        required init?(coder: NSCoder) { fatalError() }

        override func point(inside point: CGPoint, with event: UIEvent?) -> Bool {
            MainActor.assumeIsolated {
                guard active, let host, host.ownsLyrics || host.ownsCover, host.stageProgress >= 0.999 else { return false }
                let g = convert(point, to: nil)
                // the controls first (YOI-66: the lyric column runs on under the transport and took PLAY / PAUSE's taps;
                // Android YOI-47: on a Fold's cover screen PLAY's taps landed on the line above it)
                if host.onControls(g) { return false }
                wasHidden = host.controlsAway
                // the cover always takes its own taps (at ease too: its double tap's first tap isn't a summon)
                if host.stageCover.contains(g) { return true }
                if wasHidden { return true }
                return host.ownsLyrics && host.onLyrics(g)
            }
        }

        @objc private func tapped(_ r: UITapGestureRecognizer) {
            MainActor.assumeIsolated {
                guard let host else { return }
                let g = r.location(in: nil)
                if host.stageCover.contains(g) {
                    guard let like = onLike else {
                        onCover()
                        return
                    }
                    if let p = pendingCover {
                        // the second tap: a like, never a toggle (the single tap's exit is called off)
                        p.cancel()
                        pendingCover = nil
                        like(g)
                        return
                    }
                    let exit = DispatchWorkItem { [weak self] in
                        MainActor.assumeIsolated {
                            self?.pendingCover = nil
                            self?.onCover()
                        }
                    }
                    pendingCover = exit
                    DispatchQueue.main.asyncAfter(deadline: .now() + FocusInkTapLayer.doubleTapSec, execute: exit)
                } else if wasHidden {
                    host.summonRequest = g
                    host.wake()
                    onSummon()
                } else if host.onLyrics(g) {
                    host.stirRequest = g
                    host.wake()
                }
            }
        }
    }

    func makeUIView(context: Context) -> TapView {
        let v = TapView()
        update(v)
        return v
    }

    func updateUIView(_ v: TapView, context: Context) { update(v) }

    private func update(_ v: TapView) {
        v.host = host
        v.active = active
        v.onCover = onCover
        v.onLike = onLike
        v.onSummon = onSummon
        v.onScrubbing = onScrubbing
        v.onScrubSeek = onScrubSeek
    }
}

/// Two columns: the About facts under the stage's cover (Android FocusInkAbout): as many as fit between the cover
/// and the title, the label at 60 %, turning a page every 9 s; wet type (a faint bleed of itself behind the letters).
struct FocusInkAbout: View {
    var items: [(label: String, value: String)]
    var rect: CGRect
    var color: Color
    /// The labels' tone (YOI-47: the pool's continuous dim text tone, as the artist line's; nil: the value's at 60 %).
    var labelColor: Color? = nil
    var shown: Bool

    @State private var page = 0

    var body: some View {
        let lineH: CGFloat = 24
        let perPage = max(1, Int(rect.height / lineH))
        let pages = max(1, Int((Double(items.count) / Double(perPage)).rounded(.up)))
        let start = min(page % pages * perPage, max(0, items.count - 1))
        let shownItems = Array(items.dropFirst(start).prefix(perPage))
        VStack(alignment: .leading, spacing: 0) {
            ForEach(Array(shownItems.enumerated()), id: \.offset) { _, it in
                (Text(it.label).foregroundStyle(labelColor ?? color.opacity(0.6)) + Text("  ") + Text(it.value).foregroundStyle(color))
                    .yoinRole(Tokens.type.labelLarge)
                    .lineLimit(1)
                    .frame(height: lineH, alignment: .leading)
            }
        }
        .id(page)
        .transition(.opacity.animation(.easeInOut(duration: 0.9)))
        // wet type: a blurred copy of itself at 45 % behind the letters, no box
        .background { wet(shownItems) }
        .frame(width: rect.width, height: rect.height, alignment: .topLeading)
        .position(x: rect.midX, y: rect.midY)
        .opacity(shown && !items.isEmpty ? 1 : 0)
        .animation(Yoin.effects, value: shown)
        .allowsHitTesting(false)
        .accessibilityHidden(!shown)
        .task(id: pages) {
            guard pages > 1 else { return }
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(9))
                withAnimation(.easeInOut(duration: 0.9)) { page += 1 }
            }
        }
    }

    private func wet(_ shownItems: [(label: String, value: String)]) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(Array(shownItems.enumerated()), id: \.offset) { _, it in
                (Text(it.label) + Text("  ") + Text(it.value))
                    .yoinRole(Tokens.type.labelLarge)
                    .foregroundStyle(color)
                    .lineLimit(1)
                    .frame(height: 24, alignment: .leading)
            }
        }
        .blur(radius: 1.6)
        .opacity(0.45)
        .frame(maxWidth: .infinity, alignment: .topLeading)
    }
}
