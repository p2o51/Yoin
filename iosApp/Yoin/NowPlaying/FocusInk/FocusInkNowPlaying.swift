import SwiftUI
import UIKit

/*
 * Now Playing's side of Focus v15: the song the stage reads (the engine's, or the mock snapshot's for the
 * screenshots and the simulator), the tap layer over the stage (the cover's tap and double-tap like, a lyric line's seek, summon), and the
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
/// back and parts the ink; a tap on a lyric line goes to that line and brings the controls up for a short while, whether
/// they showed or not (51) — on the words of a line that runs over the cover's foot too. Everywhere else touches go through (the view isn't hit), so the transport, drags and the page's dismiss are untouched.
struct FocusInkTapLayer: UIViewRepresentable {
    var host: FocusInkHost
    var active: Bool
    var onCover: () -> Void
    /// The cover's double tap (global point), or nil where this song can't be liked (a single tap then exits at once).
    var onLike: ((CGPoint) -> Void)?
    var onSummon: () -> Void
    /// A lyric line was tapped: its start (s).
    var onLyric: (Double) -> Void = { _ in }

    /// How long a single tap on the cover waits for a second one (Android's double-tap timeout).
    static let doubleTapSec = 0.3

    final class TapView: UIView, UIGestureRecognizerDelegate {
        weak var host: FocusInkHost?
        var active = false
        var onCover: () -> Void = {}
        var onLike: ((CGPoint) -> Void)?
        var onSummon: () -> Void = {}
        var onLyric: (Double) -> Void = { _ in }
        /// The controls were away when the finger came down (the touch itself wakes them).
        private var wasHidden = false
        /// A single tap on the cover waiting to see whether a second one follows.
        private var pendingCover: DispatchWorkItem?
        /// The line under the finger as it came down: the touch wakes the controls, and by the time it lifts the lines
        /// have made way for them.
        private var down: (at: CGPoint, line: FocusLyricTap?)?

        override init(frame: CGRect) {
            super.init(frame: frame)
            backgroundColor = .clear
            let tap = UITapGestureRecognizer(target: self, action: #selector(tapped(_:)))
            tap.cancelsTouchesInView = true
            tap.delegate = self
            addGestureRecognizer(tap)
        }

        func gestureRecognizer(_ g: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
            MainActor.assumeIsolated {
                let p = host?.coordsAreLocal == true ? touch.location(in: self) : touch.windowPoint
                touchDown(at: p)
            }
            return true
        }

        func cancelPendingCover() {
            pendingCover?.cancel()
            pendingCover = nil
        }

        /// A finger came down at `g` (global).
        func touchDown(at g: CGPoint) {
            down = host.map { h in (g, h.ownsLyrics ? h.lyricTapAt(g) : nil) }
        }

        // MARK: VoiceOver: the ink's lines, each a button that plays from it

        private final class LineElement: UIAccessibilityElement {
            var line = -1
            weak var owner: TapView?
            private var row: FocusLyricRow? {
                MainActor.assumeIsolated { owner?.host?.lyricRows().first { $0.line == line } }
            }
            override var accessibilityFrame: CGRect {
                get {
                    guard let row else { return super.accessibilityFrame }
                    return MainActor.assumeIsolated {
                        guard let owner else { return row.frame }
                        let global = owner.host?.coordsAreLocal == true
                            ? owner.convert(row.frame, to: nil)
                            : row.frame
                        return owner.window.map { $0.convert(global, to: $0.screen.coordinateSpace) } ?? global
                    }
                }
                set { super.accessibilityFrame = newValue }
            }
            override var accessibilityTraits: UIAccessibilityTraits {
                get { row?.current == true ? [.button, .selected] : .button }
                set {}
            }
            override func accessibilityActivate() -> Bool {
                guard let row else { return false }
                MainActor.assumeIsolated { owner?.play(row) }
                return true
            }
        }
        private var lineElements: [LineElement] = []

        override var isAccessibilityElement: Bool { get { false } set {} }

        override var accessibilityElements: [Any]? {
            get {
                nonisolated(unsafe) var out: [Any] = []
                MainActor.assumeIsolated {
                    guard active, let host, host.ownsLyrics, host.stageProgress >= 0.999 else { return }
                    let old = lineElements
                    lineElements = host.lyricRows().map { row in
                        if let kept = old.first(where: { $0.line == row.line && $0.accessibilityLabel == row.text }) {
                            return kept
                        }
                        let e = LineElement(accessibilityContainer: self)
                        e.line = row.line
                        e.owner = self
                        e.accessibilityLabel = row.text
                        return e
                    }
                    out = lineElements
                }
                return out
            }
            set {}
        }

        fileprivate func play(_ row: FocusLyricRow) {
            guard let host else { return }
            host.seekRequest = FocusLyricTap(line: row.line, startSec: row.startSec, x: 0, y: 0, onText: true)
            host.wake()
            onLyric(row.startSec)
        }

        required init?(coder: NSCoder) { fatalError() }

        override func point(inside point: CGPoint, with event: UIEvent?) -> Bool {
            MainActor.assumeIsolated {
                guard active, let host, host.ownsLyrics || host.ownsCover, host.stageProgress >= 0.999 else { return false }
                let g = host.coordsAreLocal ? point : convert(point, to: nil)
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
                let p = host?.coordsAreLocal == true ? r.location(in: self) : r.windowPoint
                tap(at: p)
            }
        }

        /// A tap lifted at `g` (global).
        func tap(at g: CGPoint) {
            MainActor.assumeIsolated {
                guard let host else { return }
                // (a finger that wandered off is no tap on that line)
                let line = down.map { hypot($0.at.x - g.x, $0.at.y - g.y) < 24 ? $0.line : nil }
                    ?? (host.ownsLyrics ? host.lyricTapAt(g) : nil)
                down = nil
                let overCover = host.stageCover.contains(g)
                if let line, !overCover || line.onText {
                    host.seekRequest = line
                    host.wake()
                    onLyric(line.startSec)
                } else if overCover {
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
                            guard let self, self.active else { return }
                            self.pendingCover = nil
                            self.onCover()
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
        if !active { v.cancelPendingCover() }
        v.active = active
        v.onCover = onCover
        v.onLike = onLike
        v.onSummon = onSummon
        v.onLyric = onLyric
    }
}

/// The About facts (Android FocusInkAbout): right over the artist, two rows at most (one in a phone's column), turning a
/// page every 9 s, one after the other (both at once in one place are a blot, not words); wet type (a faint bleed of
/// itself behind the letters).
struct FocusInkAbout: View {
    var items: [(label: String, value: String)]
    var rect: CGRect
    var color: Color
    /// The labels' tone (YOI-47: the pool's continuous dim text tone, as the artist line's; nil: the value's at 60 %).
    var labelColor: Color? = nil
    /// A phone's column: one row, and only facts with a label (the fallback repeats the artist and title right below).
    var single = false
    var shown: Bool
    /// How much room the showing facts' letters take.
    var onInk: (CGSize) -> Void = { _ in }

    @State private var page = 0
    @State private var up = true
    @ScaledMetric(relativeTo: .subheadline) private var scale: CGFloat = 1

    static let maxRows = 2
    static let maxWidth: CGFloat = 360
    private static let fadeSec = 0.45

    /// The facts in the order they show, and how many at once.
    static func facts(_ items: [(label: String, value: String)], single: Bool) -> [(label: String, value: String)] {
        if single { return items.filter { !$0.label.trimmingCharacters(in: .whitespaces).isEmpty } }
        let length = { (it: (label: String, value: String)) in it.label.count + it.value.count }
        return items.enumerated().sorted { (length($0.element), $0.offset) < (length($1.element), $1.offset) }.map(\.element)
    }

    static func rows(height: CGFloat, rowHeight: CGFloat, single: Bool) -> Int {
        single ? 1 : min(max(Int(height / rowHeight), 1), maxRows)
    }

    var body: some View {
        let facts = Self.facts(items, single: single)
        let rowHeight = 28 * min(max(scale, 1), 1.6)
        let rows = Self.rows(height: rect.height, rowHeight: rowHeight, single: single)
        let pages = max(1, (facts.count + rows - 1) / rows)
        let set = Array(facts.dropFirst(page % pages * rows).prefix(rows))
        VStack(alignment: .leading, spacing: 0) {
            ForEach(Array(set.enumerated()), id: \.offset) { _, it in
                (Text(it.label).foregroundStyle(labelColor ?? color.opacity(0.6)) + Text(it.label.isEmpty ? "" : "  ")
                    + Text(it.value).foregroundStyle(color))
                    .yoinRole(Tokens.type.labelLarge)
                    .lineLimit(1)
                    // wet type: a blurred copy of itself at 45 % behind the letters, no box
                    .background(alignment: .leading) {
                        (Text(it.label) + Text(it.label.isEmpty ? "" : "  ") + Text(it.value))
                            .yoinRole(Tokens.type.labelLarge)
                            .foregroundStyle(color)
                            .lineLimit(1)
                            .blur(radius: 1.6)
                            .opacity(0.45)
                            .accessibilityHidden(true)
                    }
                    .frame(height: rowHeight, alignment: .leading)
            }
        }
        .onGeometryChange(for: CGSize.self) { $0.size } action: { onInk($0) }
        .opacity(up ? 1 : 0)
        .frame(width: min(rect.width, Self.maxWidth), height: rect.height, alignment: .bottomLeading)
        .position(x: rect.minX + min(rect.width, Self.maxWidth) / 2, y: rect.midY)
        // (the title settles lower as the transport steps away: the facts ride with it)
        .animation(Yoin.slowSpatial, value: rect)
        .opacity(shown && !facts.isEmpty ? 1 : 0)
        .animation(Yoin.effects, value: shown)
        .allowsHitTesting(false)
        .accessibilityHidden(!shown)
        .task(id: pages) {
            page = 0
            up = true
            guard pages > 1 else { return }
            await Self.turnPages(sleep: { try await Task.sleep(for: .seconds($0)) }, next: { page += 1 }) { on in
                withAnimation(on ? .easeOut(duration: Self.fadeSec) : .easeIn(duration: Self.fadeSec)) { up = on }
            }
        }
    }

    /// Turns the pages until cancelled. A cancelled wait ends it on the spot: the next set's own turn has begun by then,
    /// and a last fade out from here left that one unseen.
    static func turnPages(sleep: (Double) async throws -> Void, next: () -> Void, show: (Bool) -> Void) async {
        while true {
            do { try await sleep(9) } catch { return }
            show(false)
            do { try await sleep(fadeSec) } catch { return }
            next()
            show(true)
        }
    }
}
