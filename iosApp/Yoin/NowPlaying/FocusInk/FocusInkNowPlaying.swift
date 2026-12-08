import SwiftUI
import UIKit

/*
 * Now Playing's side of Focus v15: the song the stage reads (the engine's, or the mock snapshot's for the
 * screenshots and the simulator), the tap layer over the stage (lyric-tap seek, summon, the cover's tap), and the
 * About facts under the two-column cover.
 */

@MainActor
enum FocusInkSongs {
    /// The prototype's fixed line length, for the mock snapshot's lines (they carry no times).
    static let mockLineSec = 4.6

    /// The engine's song: synced lines only (unsynced or none: the app's own list stays).
    static func song(id: String, coverKey: String, lines: [(ms: Int64, text: String)], synced: Bool) -> FocusInkSong {
        let synced: [FocusInkLyric] = synced
            ? lines.map { FocusInkLyric(start: Double($0.ms) / 1000, text: $0.text) }
                .filter { !$0.text.trimmingCharacters(in: .whitespaces).isEmpty }
                .sorted { $0.start < $1.start }
            : []
        return FocusInkSong(id: id, coverKey: coverKey, lines: synced)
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
    private let length: Double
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

/// The taps Focus v15 answers (Android focusInkTaps): a tap on an ink lyric line seeks to it; on the stage's cover
/// it leaves focus; anywhere else while the controls are away it brings them back and parts the ink. Everywhere
/// else touches go through (the view isn't hit), so the transport, drags and the page's dismiss are untouched.
struct FocusInkTapLayer: UIViewRepresentable {
    var host: FocusInkHost
    var active: Bool
    var onSeek: (Int, Double) -> Void
    var onCover: () -> Void
    var onSummon: () -> Void

    final class TapView: UIView {
        weak var host: FocusInkHost?
        var active = false
        var onSeek: (Int, Double) -> Void = { _, _ in }
        var onCover: () -> Void = {}
        var onSummon: () -> Void = {}
        /// The controls were away when the finger came down (the touch itself wakes them).
        private var wasHidden = false

        override init(frame: CGRect) {
            super.init(frame: frame)
            backgroundColor = .clear
            let tap = UITapGestureRecognizer(target: self, action: #selector(tapped(_:)))
            tap.cancelsTouchesInView = true
            addGestureRecognizer(tap)
        }

        required init?(coder: NSCoder) { fatalError() }

        override func point(inside point: CGPoint, with event: UIEvent?) -> Bool {
            MainActor.assumeIsolated {
                guard active, let host, host.ownsLyrics || host.ownsCover, host.stageProgress >= 0.999 else { return false }
                let g = convert(point, to: nil)
                // the controls first (YOI-66): the ink lines run on under the transport, and their tap rects took
                // PLAY / PAUSE's taps (a seek instead of a pause)
                if host.onControls(g) { return false }
                wasHidden = host.controlsAway
                if wasHidden { return true }
                if host.hitLine(g) != nil { return true }
                return host.stageCover.contains(g)
            }
        }

        @objc private func tapped(_ r: UITapGestureRecognizer) {
            MainActor.assumeIsolated {
                guard let host else { return }
                let g = r.location(in: nil)
                if let k = host.hitLine(g), host.ownsLyrics, k < host.lineHitIndex.count {
                    host.seekTap = g
                    host.seekRequest = host.lineHitIndex[k]
                    host.wake()
                    onSeek(host.lineHitIndex[k], host.lineHitStart[k])
                } else if host.stageCover.contains(g) && !wasHidden {
                    onCover()
                } else if wasHidden {
                    host.summonRequest = g
                    host.wake()
                    onSummon()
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
        v.onSeek = onSeek
        v.onCover = onCover
        v.onSummon = onSummon
    }
}

/// Two columns: the About facts under the stage's cover (Android FocusInkAbout): as many as fit between the cover
/// and the title, the label at 60 %, turning a page every 9 s; wet type (a faint bleed of itself behind the letters).
struct FocusInkAbout: View {
    var items: [(label: String, value: String)]
    var rect: CGRect
    var color: Color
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
                (Text(it.label).foregroundStyle(color.opacity(0.6)) + Text("  ") + Text(it.value).foregroundStyle(color))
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
