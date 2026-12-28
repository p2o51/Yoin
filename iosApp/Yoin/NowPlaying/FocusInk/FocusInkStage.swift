import MetalKit
import SwiftUI
import UIKit
import YoinShared

/*
 * Focus v15 on iOS (Android FocusInkStage.kt; the owner's prototype yoin-focus-v15.html; docs/FOCUS-V15.md): the
 * cover laid at the top (full-bleed on a phone), its edge running into a slowly turning pool of its own inks, the
 * lyrics riding the pool, gathering out of the ink and bleeding back into it in place when they leave; on a track
 * change the old cover sinks while the new one rises.
 *
 * The stage is mounted whenever the layout can show it, so a song's cover, palette, glyphs and first pool texture
 * are ready BEFORE focus is tapped: the first frame of focus is already the stage. Its frame loop is the MTKView's
 * own display link, paused at rest once the song is prepared and woken by focus or a new song.
 *
 * Frame budget: the pool renders at 0.35 px per point and ≤ 20 Hz (the quality ladder's normal rung) and the frame
 * cross-fades its two newest textures. The background (the ink, the paper, a still cover) redraws at 30 Hz; the
 * lyrics stand on a transparent layer of their own over it and redraw ≤ 60 Hz while something glides. Paused, all
 * of it slows with the pool, and nothing is drawn while nothing changes. A governor steps down the ladder when
 * frames keep missing their vsync. Reduce Motion: one still frame and plain cuts.
 */

/// One track's art, read once (Android FocusTrackArt).
final class FocusInkTrackArt: @unchecked Sendable {
    let songId: String
    let key: String
    /// The artwork itself: consecutive songs of one album share it (YOI-47: no reload, no sink / rise).
    let coverKey: String
    let cover: MTLTexture?
    let coverWidth: Float
    let coverHeight: Float
    /// The room this cover makes: its paper, its light or dark side and its inks are the cover's own (FocusCoverInk).
    let palette: FocusInkPalette
    let topLuminance: Float
    let edge: FocusEdgeShape
    let small: MTLTexture
    let band: MTLTexture
    /// The faces and the detail the right edge keeps clear of: read when a layout first has such an edge (never on a
    /// phone), from a small copy that goes once it is read.
    @MainActor private(set) var subjects: FocusCoverSubjects?
    @MainActor private var small480: CGImage?
    /// The white or black bars the cover may be printed with.
    let matte: FocusCoverMatte

    init(songId: String, key: String, coverKey: String, cover: MTLTexture?, coverWidth: Float, coverHeight: Float,
         palette: FocusInkPalette, topLuminance: Float, edge: FocusEdgeShape, small: MTLTexture, band: MTLTexture,
         small480: CGImage?, matte: FocusCoverMatte) {
        self.songId = songId
        self.key = key
        self.coverKey = coverKey
        self.cover = cover
        self.coverWidth = coverWidth
        self.coverHeight = coverHeight
        self.palette = palette
        self.topLuminance = topLuminance
        self.edge = edge
        self.small = small
        self.band = band
        self.small480 = small480
        self.matte = matte
    }

    /// Starts reading the subjects, once; `done` when they are here.
    @MainActor func readSubjects(_ done: @escaping @MainActor () -> Void) {
        guard subjects == nil, let image = small480 else { return }
        small480 = nil
        Task { [weak self] in
            let read = await Task.detached(priority: .utility) { () -> FocusCoverSubjects in
                guard let detail = Self.pixels(image, max: 128) else { return .none }
                return FocusCoverSubjects(faces: focusCoverFaces(image),
                                          columns: focusColumnDetail(detail.argb, detail.w, detail.h))
            }.value
            self?.subjects = read
            done()
        }
    }

    /// Reads one cover off the main thread: its bars, its palette, its subjects and its textures.
    static func load(songId: String, key: String, coverKey: String, image: CGImage?,
                     device: MTLDevice) async -> FocusInkTrackArt? {
        await Task.detached(priority: .userInitiated) { () -> FocusInkTrackArt? in
            // everything below reads the picture inside its bars
            let whole = image.flatMap { Self.pixels($0) }
            let matte = whole.map { focusCoverMatte($0.argb, $0.w, $0.h) } ?? .none
            var inside = image
            if let image, !matte.isNone {
                let w = matte.window, iw = CGFloat(image.width), ih = CGFloat(image.height)
                inside = image.cropping(to: CGRect(x: CGFloat(w[0]) * iw, y: CGFloat(w[1]) * ih,
                                                   width: max(1, CGFloat(w[2]) * iw), height: max(1, CGFloat(w[3]) * ih)).integral)
            }
            let picture = matte.isNone ? whole : inside.flatMap { Self.pixels($0) }
            let src = picture.flatMap { FocusInkSource.from(pixels: $0.argb, width: $0.w, height: $0.h) }
                ?? FocusInkSource(sample40: [UInt32](repeating: 0xFF80_8080, count: 40 * 40),
                                  small32: [UInt32](repeating: 0xFF80_8080, count: 32 * 32),
                                  topLuminance: 0.2)
            let palette = focusCoverInk(src)
            guard let small = FocusInkRenderer.rgba(device: device, argb: palette.small, size: 32),
                  let band = FocusInkRenderer.rgba(device: device, argb: palette.band, size: 32) else { return nil }
            let cover = image.flatMap { FocusInkRenderer.coverTexture(device: device, image: $0, matte: matte) }
            if cover == nil {
                FocusInkLog.log.error("Focus v15: no cover texture (image \(image == nil ? "missing" : "unreadable", privacy: .public))")
            }
            // the edge keyed on the artwork, not the song: one album's songs share their cover's wave edge (YOI-47)
            return FocusInkTrackArt(songId: songId, key: key, coverKey: coverKey, cover: cover,
                                    coverWidth: Float(cover?.width ?? 1), coverHeight: Float(cover?.height ?? 1),
                                    palette: palette,
                                    // off a letterbox the status bar stands on the paper, not on the picture
                                    topLuminance: matte.inset[1] > 0 ? Float(FocusInkColor.relativeLuminance(palette.paper))
                                        : src.topLuminance,
                                    edge: FocusEdgeShape.of(coverKey), small: small, band: band,
                                    small480: inside.flatMap { Self.copy($0, max: 480) }, matte: matte)
        }.value
    }

    /// A copy of the image, at most `longest` px on a side.
    private static func copy(_ image: CGImage, max longest: CGFloat) -> CGImage? {
        let s = min(1, longest / CGFloat(Swift.max(image.width, image.height)))
        let w = Swift.max(1, Int(CGFloat(image.width) * s)), h = Swift.max(1, Int(CGFloat(image.height) * s))
        guard let ctx = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0,
                                  space: CGColorSpace(name: CGColorSpace.sRGB)!,
                                  bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return nil }
        ctx.interpolationQuality = .medium
        ctx.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
        return ctx.makeImage()
    }

    /// The image's pixels as opaque ARGB words, at most 512 px on a side (the palette reads 40 × 40 of it).
    private static func pixels(_ image: CGImage, max longest: CGFloat = 512) -> (argb: [UInt32], w: Int, h: Int)? {
        let s = min(1, longest / CGFloat(Swift.max(image.width, image.height)))
        let w = Swift.max(1, Int(CGFloat(image.width) * s)), h = Swift.max(1, Int(CGFloat(image.height) * s))
        var bytes = [UInt8](repeating: 0, count: w * h * 4)
        let ok = bytes.withUnsafeMutableBytes { raw -> Bool in
            guard let ctx = CGContext(data: raw.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
                                      space: CGColorSpace(name: CGColorSpace.sRGB)!,
                                      bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return false }
            ctx.interpolationQuality = .high
            ctx.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
            return true
        }
        guard ok else { return nil }
        var out = [UInt32](repeating: 0, count: w * h)
        for i in 0..<(w * h) {
            out[i] = 0xFF00_0000 | UInt32(bytes[i * 4]) << 16 | UInt32(bytes[i * 4 + 1]) << 8 | UInt32(bytes[i * 4 + 2])
        }
        return (out, w, h)
    }
}

/// One song's synced lines laid out at the current size (Android FocusTrackLyrics).
final class FocusInkTrackLyrics: FocusSongClock, @unchecked Sendable {
    let key: String
    let starts: [Double]
    let layouts: [FocusLineLayout]
    let metrics: [FocusLineMetric]
    let widthDp: Float
    /// The type the lines were laid out in (FocusInkAtlasBuilder's key): another size re-lays them.
    let builderKey: String

    init(key: String, starts: [Double], layouts: [FocusLineLayout], widthDp: Float, builderKey: String = "") {
        self.key = key
        self.starts = starts
        self.layouts = layouts
        metrics = layouts.map(\.metric)
        self.widthDp = widthDp
        self.builderKey = builderKey
    }

    var lineCount: Int { starts.count }
    func startSec(_ i: Int) -> Double { starts[i] }
}

/// Everything the stage keeps between frames, and one frame's work (Android FocusInkStageState).
@MainActor
final class FocusInkEngine {
    let renderer: FocusInkRenderer
    let host: FocusInkHost
    private weak var view: MTKView?

    var reduced = UIAccessibility.isReduceMotionEnabled
    /// Where this session is on the quality ladder (the governor steps it down).
    private var level = FocusInkTier.normal.startLevel
    private var windowStart = 0.0, windowFrames = 0, windowMissed = 0, lastVsync = 0.0, shortest = Double.greatestFiniteMagnitude

    private var handoff = FocusInkHandoff()
    /// How long ago Focus was left (s).
    private var leftFor = 0.0
    private(set) var drawing = false

    // songs
    private var songKey: String?
    private var pendingArt: FocusInkTrackArt?
    private var art: FocusInkTrackArt?
    private var pendingLyrics: FocusInkTrackLyrics?
    private var lyricsNow: FocusInkTrackLyrics?
    private var artTask: Task<Void, Never>?
    private var lyricsTask: Task<Void, Never>?
    private var requestDir = 1
    private var builder: FocusInkAtlasBuilder?
    private var builderKey = ""

    // track change
    private let change = FocusTrackChange()
    private var oldArt: FocusInkTrackArt?
    /// YOI-47: the lyrics' own track change (Now Playing's), whatever the cover does.
    private let swap = FocusLyricSwap()
    private var incoming: FocusInkTrackArt?
    private var lingering: FocusInks?
    private var paletteSeed: Float = 0
    private var trackSeed: Float = 0
    private var shown: FocusInkShown?
    /// The type tones the last change turns from, while the new song's paper is of the other polarity.
    private var typeFrom: (title: FocusRgb, dim: FocusRgb)?
    private var typeNow: (title: FocusRgb, dim: FocusRgb)?
    private var keyInksFor: FocusInkTrackArt?

    // clocks
    private var fieldTime = 14.0
    private var songSec = 0.0
    private var lastReported = -Double.greatestFiniteMagnitude
    private var lastDraw = 0.0
    private var lastSig = 0
    private var poolSeed: SIMD2<Float>?
    private var lastFrame = 0.0

    // interactions
    private let interactions = FocusInkInteractions()
    private var lastLines: [FocusLineState] = []
    private var lastTapSeen = 0.0
    private var seekTarget = Double.nan
    private var seekHoldUntil = 0.0
    private var motionSec = Double.nan
    /// How long the player's stale reports are ignored after a tapped line (s).
    private static let seekHoldSec = 1.5
    /// The stack while the song's clock skips: a drag on the progress bar, a seek.
    private let scroll = FocusLyricScroll()
    private var scrollFor: String?
    private var clockJumped = false
    /// How many lines showed after the current one in the last frame, and one more.
    private var linesBelow = 4
    /// The frame and origin `lastLines` were laid out in, for a tap on them.
    private var tapFrame: FocusLyricFrame?
    private var tapOrigin: CGPoint = .zero
    /// Lyrics that turned up once Focus was open: their own entry's clock (s; NaN = none).
    private var arriveFor: FocusInkTrackLyrics?
    private var arriveT = Double.nan
    /// The current line's room over the title, and over the shown controls.
    private var roomEase = FocusLineRoom.none, roomOver = FocusLineRoom.none
    /// YOI-70: the host's position source's jump count last seen (a progress-bar drag moved it).
    private var positionEpochSeen = 0
    // YOI-47: the like's heart and ring (stage points, its clock in s; NaN = none)
    private var likeX: Float = 0, likeY: Float = 0
    private var likeT = Double.nan
    private var likeStill = false

    // the transition
    private var laidOut: SIMD2<Float> = .zero
    /// The bars drawn off now (share of each side), and where the cover's right edge stands: both glide to a new cover's.
    private var matteInset: [Float]?
    private var cutK = Float.nan, cutF = Float.nan
    private var cutArt: FocusInkTrackArt?
    private var cutSubjects = FocusCoverSubjects.none
    private var cutValue = FocusCoverCut.full
    private static let cutGlideSec: Float = 0.35
    /// Paused, Focus renders at no less than this share of its playing rate.
    private static let pausedPaceMin: Float = 0.4
    /// The base and a still cover at 30 fps; the lines over them on their own layer, at the display's rate.
    private var background = FocusInkBackgroundClock()
    private var linesOnScreen = false
    private var controlsK: Float = 1
    private var controlsValue: Float = 1, controlsSpeed: Float = 0
    /// How much of the lines shows while the paper under them turns from light to dark or back.
    private var paperTurn: Float = 1
    /// How much of the About facts', the spine's and the times' ground shows.
    private var aboutK: Float = 0, spineK: Float = 0, timesK: Float = 1
    // YOI-47: centred no-lyrics composition (1 = lyrics layout, 0 = centred floating cover)
    private var lyricsLaidSongId: String?
    private var lyricsLaidLoadingSince = Double.nan
    private var songSince = 0.0
    /// A new song's composition waits this long at most for its cover (s).
    private static let coverWaitSec = 1.5
    private var lyricsLaidTarget: Float = 1
    private var lyricsLaidValue: Float = 1
    private var lyricsLaidSpeed: Float = 0

    // the pool
    private var poolArtKey: String?
    private var poolIn: Float = 0
    private var lastPoolRequest = -1.0
    private var lastPoolU: FocusInkPoolU?
    private var poolSize = (1, 1)
    private var uniforms = FocusInkUniformSet()

    // the atlas
    private var atlas: FocusInkAtlas?
    /// The lyrics (their layout at their width) the atlas was drawn for: by identity — two widths can wrap the same
    /// rows, and an atlas drawn for one column squeezed the glyphs in the other's boxes.
    private var atlasLyrics: FocusInkTrackLyrics?
    private var atlasTask: Task<Void, Never>?
    private var lastAtlasAsk: (ObjectIdentifier, ClosedRange<Int>?, ClosedRange<Int>?)?
    private var atlasFailed = false
    private var restFrames = 0
    let perf = FocusInkPerf()

    /// The atlas is built this many lines behind / ahead of what a frame needs (bold: ahead of its window).
    private static let atlasBehind = 2, atlasAhead = 8, atlasBoldAhead = 3
    /// Two columns: room kept under the stage's cover for About (its gap, three lines, the gap to the title).
    private static let aboutRoom: Float = Float(focusAboutUnderCover) + 3 * 24 + 16
    /// Two columns: the cover's largest share of the width, and its clear margin before the lyric column (pt).
    private static let twoColumnCoverHeightShare: Float = 0.54
    private static let twoColumnLyricClearance: Float = 64
    /// At rest, at most this many frames go into preparing a song before the loop sleeps.
    private static let restPrepareFrames = 90

    init(renderer: FocusInkRenderer, host: FocusInkHost) {
        self.renderer = renderer
        self.host = host
    }

    func attach(_ view: MTKView) {
        self.view = view
        host.wake = { [weak self] in self?.wake() }
        host.lyricTapAt = { [weak self] in self?.lyricTapAt($0) }
        host.lyricRows = { [weak self] in self?.lyricRows() ?? [] }
    }

    /// Resets transient Focus animation state when a resident `NowPlayingMorph` closes so
    /// reopening Compact never flashes a stale Focus Metal canvas or plays an unwanted Focus exit.
    func resetForClose() {
        handoff = FocusInkHandoff()
        leftFor = 0
        drawing = false
        controlsValue = 1
        controlsK = 1
        controlsSpeed = 0
        likeT = .nan
        lastFrame = 0
        places = nil
        interactions.clear()
        view?.layer.opacity = 0
        view?.layer.isOpaque = false
    }

    /// What the layouts last reported (global or page-local points), with the stage's own origin at that moment.
    private struct Places {
        var origin: CGPoint
        var size: CGSize
        var controlsTop, titleTop, titleLeft, lyricsTop, lyricsBottom: CGFloat
        var titleRect, timesRect, appCover, restingCover: CGRect?

        @MainActor init(_ host: FocusInkHost, _ view: UIView) {
            origin = host.coordsAreLocal ? .zero : view.convert(CGPoint.zero, to: nil)
            size = view.bounds.size
            controlsTop = host.controlsTop
            titleTop = host.titleTop
            titleLeft = host.titleLeft
            lyricsTop = host.lyricsTop
            lyricsBottom = host.lyricsBottom
            titleRect = host.titleRect
            timesRect = host.timesRect
            appCover = host.appCover
            restingCover = host.restingCover
        }
    }
    private var places: Places?

    /// Where everything stands now. While a pull-down shrinks the page in Focus, where it stood before that: the page is
    /// scaled as a whole, and its shrunk frames laid the scene out anew inside it.
    private func placesNow(_ view: UIView) -> Places {
        if let held = places, handoff.e >= 0.999, host.folding(), held.size == view.bounds.size { return held }
        let now = Places(host, view)
        places = now
        return now
    }

    /// The keys' share for this frame: they step away and come back on the app's own spring, on the stage's clock with
    /// the lines (two columns keep theirs beside the cover).
    private func stepControls(_ dt: Double, e: Float, inward: Bool) -> Float {
        if e <= 1e-5 || host.twoColumn {
            controlsValue = 1
            controlsSpeed = 0
            return 1
        }
        let to: Float = host.controlsAway ? 0 : 1
        if reduced {
            controlsSpeed = 0
            controlsValue += min(max(to - controlsValue, -Float(dt / focusReducedSec)), Float(dt / focusReducedSec))
        } else {
            focusSpringStep(&controlsValue, &controlsSpeed, to: to, dt: Float(dt), spring: Tokens.motion.expressiveSlowSpatial)
        }
        let k = min(max(controlsValue, 0), 1)
        return inward && host.controlsAway && !reduced ? min(k, focusKeysCap(e)) : k
    }

    /// The lines there are to read, where they stand (global).
    private func lyricRows() -> [FocusLyricRow] {
        guard let f = tapFrame, let lyr = lyricsNow, let song = host.song, song.id == lyr.key else { return [] }
        return lastLines.filter { $0.set == 0 && $0.shown > 0.2 && !$0.exitOn && lyr.metrics.indices.contains($0.index)
            && song.lines.indices.contains($0.index) }.map { l in
            let h = lyr.metrics[l.index].heightDp * l.scale
            return FocusLyricRow(line: l.index, startSec: lyr.startSec(l.index), text: song.lines[l.index].text,
                                 frame: CGRect(x: tapOrigin.x + CGFloat(f.lyricX), y: tapOrigin.y + CGFloat(l.yCenter - h / 2),
                                               width: CGFloat(f.lyricWidth), height: CGFloat(h)),
                                 current: l.rel == 0)
        }
    }

    /// Focus moved or a song arrived: run the frame loop.
    func wake() {
        restFrames = 0
        if let view, view.isPaused { view.isPaused = false }
    }

    /// The ink lyrics' column (stage points). When `!host.coordsAreLocal` (e.g. iPad Side Panel
    /// `panel == true` or non-morph Split View), `host.lyricColumn.left` is reported in global points,
    /// so subtracting `originX` aligns Focus ink lyrics inside the off-origin stage; when
    /// `host.coordsAreLocal` (phone / iPad Full morph), `lyricColumn.left` is already stage-local (F3).
    private func lyricColumnDp(originX: CGFloat) -> (left: Float, width: Float) {
        let size = view?.bounds.size ?? CGSize(width: 390, height: 844)
        return focusLocalLyricColumn(reported: host.lyricColumn, originX: originX,
                                     coordsAreLocal: host.coordsAreLocal,
                                     stageSize: size, twoColumn: host.twoColumn)
    }

    private var lyricWidthDp: Float { lyricColumnDp(originX: 0).width }

    /// The current line's type size (points, before the font scale).
    private var typeSize: Double {
        let size = view?.bounds.size ?? .zero
        return focusActiveSize(host.lyricTypeColumn.map { Float($0) } ?? lyricWidthDp,
                               portraitPhone: !host.twoColumn && Float(size.width) < focusSpineMinWindow
                                   && size.height > size.width)
    }

    // MARK: Songs

    /// The song the layout reports: its cover and lyrics are read and laid out at rest.
    private func syncSong(density: CGFloat) {
        guard let song = host.song else { return }
        let key = "\(song.id)|\(song.coverKey)"
        // YOI-47: the next song of the same album — its cover is the one showing (and no other is on its way): nothing
        // to load, decode or swap; the cover, its edge and the pool stay exactly as they are
        let pendingOther = pendingArt.map { $0 !== art && $0.coverKey != song.coverKey } ?? false
        if key != songKey, art?.coverKey == song.coverKey, !pendingOther {
            songKey = key
            requestDir = host.skipDirection < 0 ? -1 : 1
            artTask?.cancel()
        }
        if key != songKey {
            songKey = key
            requestDir = host.skipDirection < 0 ? -1 : 1
            artTask?.cancel()
            // skipped away and back before the covers changed hands: the one wanted is here already
            if let held = focusHeldArt(song.coverKey, pending: pendingArt, shown: art, keyOf: { $0.coverKey }) {
                pendingArt = held
                return syncLyrics(song, density: density)
            }
            let source = host.coverSource
            let device = renderer.device
            let id = song.id
            let coverKey = song.coverKey
            artTask = Task { [weak self] in
                let image = await source?()
                guard !Task.isCancelled else { return }
                let loaded = await FocusInkTrackArt.load(songId: id, key: key, coverKey: coverKey, image: image,
                                                         device: device)
                guard !Task.isCancelled, let self, let loaded else { return }
                self.pendingArt = loaded
                self.wake()
            }
        }
        syncLyrics(song, density: density)
    }

    private func syncLyrics(_ song: FocusInkSong, density: CGFloat) {
        // the type follows the lines' script (the CJK cascade) and the screen's scale
        if scriptSong != song.id {
            scriptSong = song.id
            songScript = YoinCJKScript.detect(forLines: song.lines.prefix(24).map(\.text))
        }
        let script = songScript
        let sizeKey = typeSize
        let bKey = "\(density)|\(script)|\(sizeKey)"
        if builder == nil || bKey != builderKey {
            builder = FocusInkAtlasBuilder.make(density: density, script: script, size: sizeKey)
            builderKey = bKey
            lastAtlasAsk = nil
        }
        let width = lyricWidthDp
        let lyricsKey = song.id
        if let p = pendingLyrics ?? lyricsNow, p.key == lyricsKey, abs(p.widthDp - width) < 2,
           p.starts.count == song.lines.count, p.builderKey == builderKey {
            return
        }
        if lyricsTask != nil, lastLyricsAsk == "\(lyricsKey)|\(width)|\(song.lines.count)|\(builderKey)" { return }
        lastLyricsAsk = "\(lyricsKey)|\(width)|\(song.lines.count)|\(builderKey)"
        lyricsTask?.cancel()
        guard let b = builder else { return }
        let lines = song.lines
        let active = Float(b.activeSize)
        let bk = builderKey
        lyricsTask = Task { [weak self] in
            let laid = await Task.detached(priority: .userInitiated) {
                FocusInkTrackLyrics(key: lyricsKey, starts: lines.map(\.start),
                                    layouts: focusLayoutLines(lines.map(\.text), width, active, { b.widthDp($0) }),
                                    widthDp: width, builderKey: bk)
            }.value
            guard !Task.isCancelled, let self else { return }
            self.pendingLyrics = laid
            self.lyricsTask = nil
            self.wake()
        }
    }
    private var lastLyricsAsk = ""
    private var scriptSong: String?
    private var framesInFlight = 0
    private var loggedFrame = false
    private var widthLogAt = 0.0
    /// How long getting a drawable takes (s, a running mean).
    private var drawableWait = 0.0
    private var songScript = YoinCJKScript.appDefault

    private func rebuildAtlas(_ layouts: [FocusLineLayout], _ lyr: FocusInkTrackLyrics, regular: ClosedRange<Int>?,
                              bold: ClosedRange<Int>?) {
        // one build at a time, and the same window not twice
        guard atlasTask == nil, let b = builder else { return }
        let ask = (ObjectIdentifier(lyr), regular, bold)
        if let l = lastAtlasAsk, l.0 == ask.0, l.1 == ask.1, l.2 == ask.2 { return }
        lastAtlasAsk = ask
        let device = renderer.device
        let width = lyr.widthDp
        atlasTask = Task { [weak self] in
            let built = await Task.detached(priority: .userInitiated) {
                b.build(device: device, layouts: layouts, lyricWidthDp: width, regular: regular, bold: bold)
            }.value
            guard let self else { return }
            self.atlasTask = nil
            if built == nil { self.atlasFailed = true }
            if let built, self.lyricsNow === lyr || self.pendingLyrics === lyr {
                self.atlas = built
                self.atlasLyrics = lyr
            }
            self.wake()
        }
    }

    /// The song's cover and its pool texture are here: enough for the stage to draw focus.
    private func poolReady(_ a: FocusInkTrackArt?) -> Bool {
        guard let a else { return false }
        return poolArtKey == a.coverKey && renderer.poolB != nil
    }

    /// At rest: the song's pool texture and glyphs (when the song has synced lines) are ready for focus.
    private func prepared(_ a: FocusInkTrackArt?) -> Bool {
        guard poolReady(a) else { return false }
        let songHasSynced = host.song.map { !$0.lines.isEmpty } ?? false
        if songHasSynced {
            guard let l = lyricsNow, l.key == host.song?.id, l.lineCount > 0 else { return false }
            return (atlas != nil && atlasLyrics === l) || atlasFailed
        }
        guard let l = lyricsNow, l.lineCount > 0 else { return true }
        return atlas != nil || atlasFailed
    }

    // MARK: Clocks

    /// The song clock: the reported position, run on smoothly between its ticks.
    private func songClock(_ dt: Double, reported: Double, playing: Bool, now: Double, scrubbing: Bool) -> Double {
        clockJumped = false
        if scrubbing {
            // the time under the finger, frame for frame
            songSec = reported
            lastReported = reported
            seekHoldUntil = 0
            return songSec
        }
        if reported != lastReported {
            // a lyric-tap seek jumps the clock at once; the player's stale reports are ignored until it gets there
            if now < seekHoldUntil, !seekTarget.isNaN, abs(reported - seekTarget) > 0.35 {
                lastReported = reported
                if playing { songSec += dt }
                return songSec
            }
            clockJumped = lastReported != -Double.greatestFiniteMagnitude && abs(reported - songSec) > 0.35
            let jump = lastReported == -Double.greatestFiniteMagnitude || clockJumped || !playing
            songSec = jump ? reported : songSec + (reported - songSec) * 0.25
            lastReported = reported
        } else if playing {
            let estimate = songSec + dt
            songSec = now < seekHoldUntil ? estimate
                : lyricsNow?.interpolatedTime(reported: reported, estimate: estimate) ?? estimate
        }
        return songSec
    }

    /// Paused, the lyrics' clock runs on only until the current line's motion has settled, then holds.
    private func motionClock(_ lyr: FocusInkTrackLyrics, raw: Double, dt: Double, playing: Bool) -> Double {
        // (carried by a drag or a seek, the lines go where the song is, back as well as on)
        if scroll.on {
            motionSec = raw
            return raw
        }
        if motionSec.isNaN || abs(motionSec - raw) > 3 || raw > motionSec { motionSec = raw }
        if !playing, lyr.lineCount > 0 {
            let i = max(0, lyr.lineAt(motionSec))
            let start = lyr.startSec(i)
            let next = i + 1 < lyr.lineCount ? lyr.startSec(i + 1) : .greatestFiniteMagnitude
            let hold = max(2.4, FocusInkParams.exitDur + 0.2, FocusInkParams.enDur + 0.2)
            let cap = min(next - 0.05, start + hold)
            if motionSec < cap { motionSec = min(cap, motionSec + dt) }
        }
        return motionSec
    }

    /// Frames that keep missing their vsync step the ladder down (2 s windows, ≥ 8 % missed).
    private func govern(_ now: Double, active: Bool) {
        guard active else {
            lastVsync = 0
            return
        }
        if lastVsync != 0 {
            let gap = now - lastVsync
            // the link ticks at ≤ 60 Hz (a ProMotion screen may tick at 120 now and then): a miss is a gap past
            // 1.6 of the 60 Hz frame, never of a lucky short one
            if gap > 0 && gap < shortest { shortest = max(gap, 1.0 / 60) }
            windowFrames += 1
            if focusVsyncMissed(gap: gap, shortest: shortest) { windowMissed += 1 }
        }
        lastVsync = now
        if windowStart == 0 { windowStart = now }
        if now - windowStart >= 2 {
            if windowFrames > 30, windowMissed * 100 > windowFrames * 8, level < focusInkLevels.count - 1 {
                level += 1
                FocusInkLog.log.info("Focus v15: \(self.windowMissed) of \(self.windowFrames) frames missed; quality level → \(self.level)")
            }
            windowStart = now
            windowFrames = 0
            windowMissed = 0
        }
    }

    /// The lyric line at a point (global) of the last frame.
    private func lyricTapAt(_ p: CGPoint) -> FocusLyricTap? {
        guard let f = tapFrame, let lyr = lyricsNow, lyr.lineCount > 0 else { return nil }
        return focusLyricTap(lastLines, lyr.metrics, f, x: Float(p.x - tapOrigin.x), y: Float(p.y - tapOrigin.y),
                             start: { lyr.startSec($0) })
    }

    /// A tapped line: the song's clock is there at once, and the lines glide from where they are.
    private func seekTo(_ tap: FocusLyricTap, _ frame: FocusLyricFrame, now: Double) {
        guard let lyr = lyricsNow, tap.line < lyr.lineCount else { return }
        let from = lyr.lineAt(songSec)
        let start = lyr.startSec(tap.line)
        // (a hair on: the player may land just short of the line)
        let target = start + 1e-3
        if tap.line == from || lastLines.isEmpty {
            // the line being sung, from its start: it stays where it is, the ink gives a little
            if !reduced { interactions.push(tap.x, tap.y, total: FocusInteractParams.summon * 0.5, sg: 40, period: 0.45) }
            scroll.hold()
        } else {
            var settled: [Int: Float] = [:]
            for l in focusLineStates(lyr, lyr.metrics, frame, start + FocusInkParams.scrollSec + 0.05, reducedMotion: true,
                                     controlsShown: controlsK) { settled[l.index] = l.y }
            interactions.seek(lastLines, lyr.metrics, frame, fromIdx: from, toIdx: tap.line, settledY: { settled[$0] },
                              reduced: reduced)
            scroll.release(start)
        }
        songSec = target
        motionSec = target
        seekTarget = target
        seekHoldUntil = now + Self.seekHoldSec
    }

    /// The entry the lines follow: the stage's own while it runs; once Focus is open, lyrics that turn up (their glyphs
    /// ready) replay the lines' part of it. `plain`: Reduce Motion, or a track change bringing them in its own way.
    private func arrivalEntry(_ lyr: FocusInkTrackLyrics?, ready: Bool, e: Float, _ en: FocusEntry, dt: Double,
                              plain: Bool) -> FocusEntry {
        guard let lyr, lyr.lineCount > 0, ready else { return en }
        if lyr !== arriveFor {
            // a re-lay of the same lines (the column moved) isn't an arrival
            let relaid = arriveFor.map { $0.key == lyr.key && $0.lineCount == lyr.lineCount } ?? false
            arriveFor = lyr
            arriveT = !plain && !relaid && (e >= 0.999 || e > 0.35 && !en.outward) ? 0 : .nan
        }
        if arriveT.isNaN { return en }
        if en.on && en.outward {
            arriveT = .nan
            return en
        }
        arriveT += dt
        let k = Float(arriveT / focusEntrySec)
        if k >= 1 {
            arriveT = .nan
            return en
        }
        return focusEntry(en.on ? min(k, en.e) : k)
    }

    // MARK: The frame

    /// One display-link tick: steps the stage and draws if anything changed.
    func frame(in view: MTKView) {
        let now = CACurrentMediaTime()
        let dt = lastFrame == 0 ? 0 : min(0.1, now - lastFrame)
        lastFrame = now
        let scale = view.contentScaleFactor
        syncSong(density: scale)
        let t0 = CACurrentMediaTime()
        let out = step(now: now, dt: dt, view: view)
        perf.step(CACurrentMediaTime() - t0, now: now, level: level, poolSize: poolSize, active: handoff.active)
        let atRest = !(host.request && host.eligible) && !handoff.active
        if atRest {
            restFrames += 1
            if (out.prepared && pendingArt === art) || restFrames > Self.restPrepareFrames {
                view.isPaused = true
                lastFrame = 0
                restFrames = 0
            }
        } else {
            restFrames = 0
        }
    }

    private struct StepOut {
        var prepared: Bool
    }

    private func step(now: Double, dt: Double, view: MTKView) -> StepOut {
        perf.mark("start")
        let density = Float(view.contentScaleFactor)
        let size = view.bounds.size
        let at = placesNow(view)
        let origin = at.origin
        guard size.width > 1, !at.controlsTop.isNaN else { return StepOut(prepared: false) }
        if perf.on, !loggedFrame {
            loggedFrame = true
            FocusInkLog.log.info("FocusInk frame \(String(describing: view.convert(view.bounds, to: nil)), privacy: .public) window \(String(describing: view.window?.bounds), privacy: .public)")
        }
        let wDp = Float(size.width), hDp = Float(size.height)
        let lvl = focusInkLevels[level]
        let poolPx = focusPoolPx(wDp, hDp, lvl.poolPx)
        poolSize = (max(1, Int((wDp * poolPx).rounded())), max(1, Int((hDp * poolPx).rounded())))
        func local(_ r: CGRect) -> [Float] {
            [Float(r.minX - origin.x), Float(r.minY - origin.y), Float(r.width), Float(r.height)]
        }
        func dpY(_ g: CGFloat) -> Float { g.isNaN ? .nan : Float(g - origin.y) }

        // ---- the stage's own progress: the request's direction, at the script's pace ----
        let entering = host.request && handoff.e <= 0
        let appCover = (entering ? at.restingCover ?? at.appCover : at.appCover).map(local)
        let appLyricsTop = dpY(at.lyricsTop)
        let wanted = host.request && host.eligible && (art != nil || handoff.e > 0)
        leftFor = wanted ? 0 : leftFor + dt
        let e = handoff.step(wanted ? 1 : 0, wanted || reduced ? dt : focusLeavePace(dt, since: leftFor), reduced: reduced, appCover: appCover, appLyricsTop: appLyricsTop)
        let preparedNow = prepared(art)
        // once driving, it drives until back at rest: a track change re-prepares the next song in the middle of
        // focus (its first pool texture, its glyphs), which must not hand focus back to the app for a frame
        let drives = focusDrives(eligible: host.eligible, prepared: preparedNow, poolReady: poolReady(art),
                                 driving: host.drives, showing: handoff.active || e > 0)
        if host.drives != drives { host.drives = drives }
        host.stageProgress = e
        // a rotation or a resize: the latched places are the old window's
        if laidOut != SIMD2(wDp, hDp) {
            if laidOut != .zero { handoff.relayout() }
            laidOut = SIMD2(wDp, hDp)
        }
        // the entry's phases hang off e; leaving takes its own way home, and an entry turned back goes back its own
        let en = handoff.entry(reduced: reduced)
        // how much of the transport shows over the lyrics (FocusKeysFade draws it)
        let controlsBefore = controlsK
        controlsK = stepControls(dt, e: e, inward: handoff.inward)
        let controlsMoving = controlsK != controlsBefore || abs(controlsSpeed) > 0.02
        if host.keysShown != Double(controlsK) { host.keysShown = Double(controlsK) }
        let ownsBar = focusOwnsStatusBar(e, outward: en.outward)
        if host.ownsStatusBar != ownsBar { host.ownsStatusBar = ownsBar }
        func ease(_ v: inout Float, _ to: Bool) {
            let t: Float = to ? 1 : 0
            v += (t - v) * (reduced ? 1 : 1 - exp(-Float(dt) / 0.16))
            if abs(v - t) < 1e-3 { v = t }
        }
        ease(&aboutK, host.aboutBlock != nil && (host.twoColumn || host.controlsAway) && handoff.inward)
        ease(&spineK, host.spine != nil && handoff.inward)
        ease(&timesK, !host.controlsAway)
        govern(now, active: handoff.active)

        perf.mark("A")
        // ---- tracks: the first one cuts in; later ones sink / rise while focus shows ----
        if let pending = pendingArt, pending !== art, pending !== incoming {
            if art == nil || reduced || e < 0.3 {
                art = pending
                change.settle()
                incoming = nil
                lingering = nil
            } else if change.on {
                // another skip while one is under way: it hurries, this one follows (the latest wins)
                change.begin(reducedMotion: false)
            } else if art?.coverKey == pending.coverKey {
                // YOI-47 (51): the same cover (the album going on) has nothing to sink or rise: it stays, only the
                // lyrics change hands (and inks still spreading from the song before go on spreading)
                art = pending
            } else {
                change.request(requestDir)
                change.begin(reducedMotion: false)
                oldArt = art
                incoming = pending
                trackSeed = Float.random(in: 0..<40)
            }
        }
        let spreadBefore = change.paletteSpread
        if change.step(dt) {
            // half-way: the words and the pool's inks change hands; the old colours linger (what is really in the pool:
            // skipped on early, the inks before the last ones are most of it still)
            if let new = shown?.inks() { lingering = lingering.map { focusInksInPool($0, new, spreadBefore) } ?? new }
            paletteSeed = Float.random(in: 0..<20)
            // light type on a paper still light, or dark on dark, is no type at all: it waits for the pool, from where
            // the change before has brought it
            typeFrom = typeFrom == nil && art?.palette.dark == incoming?.palette.dark ? nil : typeNow
            art = incoming
        }
        if !change.on && incoming != nil {
            incoming = nil
            oldArt = nil
        }
        // the words: YOI-47 (51) — a new song's lines take over as Now Playing's lyrics do (FocusLyricSwap), whatever
        // the cover does (it may not change at all)
        do {
            let pl = pendingLyrics
            let now = lyricsNow
            let songId = host.song?.id
            let relayHold = pl != nil && now != nil && pl !== now && pl!.key == now!.key
                && now!.lineCount > 0 && pl!.lineCount > 0 && e > 1e-5 && atlasLyrics !== pl
            func leave(_ from: FocusInkTrackLyrics?, to toKey: String?) {
                guard e > 1e-3, !reduced, let from, from.key != toKey, swap.inKey != toKey else { return }
                swap.start(from: from, fromAtlas: atlasLyrics === from ? atlas : nil, fromSec: songSec, toKey: toKey,
                           direction: requestDir)
            }
            if relayHold, let pl {
                // the same song re-laid (its column moved) while its lines show: keep the old layout until the new
                // one's glyphs are built, then swap in one frame
                let i = max(0, pl.lineAt(songSec))
                let last = pl.lineCount - 1
                rebuildAtlas(pl.layouts, pl, regular: max(0, min(last, i - Self.atlasBehind - 2))...min(last, i + Self.atlasAhead + 4),
                             bold: max(0, min(last, i - 1))...min(last, i + 2 + Self.atlasBoldAhead))
            } else if let pl, pl !== now, pl.key == songId {
                if now?.key != pl.key {
                    leave(now, to: pl.key)
                    lastReported = -Double.greatestFiniteMagnitude
                }
                lyricsNow = pl
            } else if let now, now.key != songId {
                // the song moved on before its lyrics are laid out: the old lines leave all the same
                leave(now, to: songId)
                lyricsNow = nil
            }
        }
        if !change.lingerOn { lingering = nil }
        guard let a = art else {
            if drawing { drawing = false }
            if host.ownsCover { host.ownsCover = false }
            if host.ownsLyrics { host.ownsLyrics = false }
            if host.poolActive { host.poolActive = false }
            return StepOut(prepared: false)
        }
        if poolSeed == nil { poolSeed = focusPoolSeed(a.coverKey) }
        let target = a.palette
        let dark = target.dark
        if change.typeTurn >= 1 { typeFrom = nil }
        let typeTurn = typeFrom == nil ? 1 : change.typeTurn
        func turned(_ old: FocusRgb?, _ new: FocusRgb) -> FocusRgb {
            guard let old, typeTurn < 1 else { return new }
            return zip(old, new).map { $0 + ($1 - $0) * Double(typeTurn) }
        }
        let tones = (title: turned(typeFrom?.title, target.title), dim: turned(typeFrom?.dim, target.dim))
        typeNow = tones
        let tTitle = Color(focusArgb: FocusInkColor.toArgb(tones.title))
        let tDim = Color(focusArgb: FocusInkColor.toArgb(tones.dim))
        if host.textTitle != tTitle { host.textTitle = tTitle }
        if host.textDim != tDim { host.textDim = tDim }
        // (a paper of the other polarity takes a moment to turn: the keys turn with it, not ahead of it)
        if keyInksFor !== a, typeTurn >= 0.5 {
            keyInksFor = a
            host.keyInks = FocusInkKeys(focusKeyInks(target), dark: dark)
        }
        let lightBar = a.topLuminance < 0.42
        if host.lightStatusBar != lightBar { host.lightStatusBar = lightBar }
        if let sh = shown {
            let k = chase(dt, FocusInkParams.trPal)
            sh.chase(target, k, type: typeFrom == nil ? k : k * Double(change.lineTurn))
        } else {
            shown = FocusInkShown(target)
        }
        let look = shown!

        perf.mark("B")
        // ---- geometry (points, stage-local): the cover runs from the app cover's RESTING rect to its focus rect ----
        let col = lyricColumnDp(originX: origin.x)
        let restLatched = handoff.restCover
        // iOS: the two-column focus pose grows the app cover further than Android's, nearly to the title; the
        // stage's cover stops short of it so About keeps three lines under it (owner round 6e: About under the cover)
        let aboutCap: Float = host.twoColumn && !dpY(at.titleTop).isNaN ? dpY(at.titleTop) - Self.aboutRoom : .infinity
        // two columns in a short window: at about 54 % of the height, clear of the lyric column
        let twoColumnCap: Float = host.twoColumn
            ? min(hDp * Self.twoColumnCoverHeightShare,
                  col.left - Self.twoColumnLyricClearance)
            : .infinity
        // a column in portrait: the cover is set down a little from the top, its top edge a short wash (less without lyrics)
        let insetShare: Float = !host.twoColumn && hDp > wDp ? 0.08 + (focusTimedInset - 0.08) * lyricsLaidValue : 0
        let inset = insetShare * hDp
        let geo = focusStageGeometry(
            widthDp: wDp, heightDp: hDp, twoColumn: host.twoColumn,
            // (the lines are drawn at the width they were laid out for: a column reported at another width until the
            // re-lay lands must not squeeze or stretch the glyphs in their boxes)
            lyricLeftDp: col.left, lyricWidthDp: lyricsNow?.widthDp ?? col.width,
            controlsTopDp: dpY(at.controlsTop), titleTopDp: dpY(at.titleTop),
            // the single column: the prototype's rule (clamp(PAUSE row − 199, cover + 40, cover + 83)), not the
            // app list's top — iOS's focus pose puts its list well under the grown cover, ~60 pt lower than
            // Android's, which left room for one line above the transport
            lyricsTopDp: !host.twoColumn ? .nan
                : handoff.focusLyricsTop.isNaN ? appLyricsTop : handoff.focusLyricsTop,
            lyricsBottomDp: dpY(at.lyricsBottom),
            // two columns: a short window's cover (a taller one's is the window's own: focusStageGeometry)
            appCoverRightDp: host.twoColumn ? min(aboutCap, twoColumnCap)
                : ((restLatched ?? appCover).map { $0[0] + $0[2] } ?? 0),
            appCoverBottomDp: host.twoColumn ? min(aboutCap, twoColumnCap)
                : ((restLatched ?? appCover).map { $0[1] + $0[3] } ?? 0),
            coverInsetDp: inset
        )
        // YOI-47: without lyrics (or none after the loading hold) ease into the centred floating cover composition.
        let hasSyncedLines = (host.song?.lines.isEmpty == false)
        let lyricsLoading = host.song?.lyricsLoading == true
        let songKeyNow = host.song?.id
        if songKeyNow != lyricsLaidSongId {
            lyricsLaidSongId = songKeyNow
            lyricsLaidLoadingSince = (!hasSyncedLines && lyricsLoading) ? now : .nan
            let initial = focusLyricsLaidTarget(hasLines: hasSyncedLines, loading: lyricsLoading,
                                                loadingHeld: false, last: lyricsLaidTarget)
            songSince = now
            if e <= 0.3 || coverHere(a, now) { lyricsLaidTarget = initial }
            if e <= 1e-5 { lyricsLaidValue = initial }
        } else {
            if !hasSyncedLines && lyricsLoading {
                if lyricsLaidLoadingSince.isNaN { lyricsLaidLoadingSince = now }
            } else {
                lyricsLaidLoadingSince = .nan
            }
            let held = !lyricsLaidLoadingSince.isNaN && (now - lyricsLaidLoadingSince) >= focusLyricsLoadingHoldSec
            // (the cover still showing is the song before's: it keeps its place until it goes)
            if e <= 0.3 || coverHere(a, now) {
                lyricsLaidTarget = focusLyricsLaidTarget(hasLines: hasSyncedLines, loading: lyricsLoading,
                                                         loadingHeld: held, last: lyricsLaidTarget)
            }
        }
        if reduced || e <= 1e-5 {
            lyricsLaidValue = lyricsLaidTarget
            lyricsLaidSpeed = 0
        } else if lyricsLaidValue != lyricsLaidTarget {
            // Now Playing's own stage spring (Android rememberFocusLyricsLaid)
            focusSpringStep(&lyricsLaidValue, &lyricsLaidSpeed, to: lyricsLaidTarget, dt: Float(dt))
        }
        if abs(host.lyricsLaid - lyricsLaidValue) > 0.001 { host.lyricsLaid = lyricsLaidValue }
        let absent = min(max(1 - lyricsLaidValue, 0), 1)
        let titleLeft = at.titleLeft.isNaN ? focusAboutX : Float(at.titleLeft - origin.x)
        // two columns: the cover in the window's top right corner, the type in a column on its left (FocusSoloLayout)
        let solo = host.twoColumn ? focusSoloLayout(wDp, hDp, textLeft: titleLeft) : nil
        let soloWidth = solo != nil && lyricsLaidTarget < 0.5 ? solo.map { CGFloat($0.columnWidth) } : nil
        if host.soloColumnWidth != soloWidth { host.soloColumnWidth = soloWidth }
        // a column in portrait keeps the cover where it is with lyrics, set down a little further (Android)
        let floatAt: [Float]? = absent <= 0.001 || inset > 0 ? nil : solo?.cover
            ?? focusFloatingCover(widthDp: wDp, heightDp: hDp, controlsTopDp: dpY(at.controlsTop),
                                 titleTopDp: dpY(at.titleTop), twoColumn: false)
        var frame = geo.frame
        let titleDp = dpY(at.titleTop)
        frame.rowDp = Float(builder?.activeSize ?? CGFloat(FocusInkParams.fsActive)) * Float(FocusInkParams.lineHeight)
        if host.twoColumn && frame.history < 2 {
            // a short window's lines start a little below the top, balancing the cover
            frame.winTop = max(frame.winTop, hDp * 0.16)
        }
        // the whole current line's room, over the title at ease and over the controls while they show: the lines take
        // it themselves (focusLineStates), the cover's foot and the masks glide after them
        let roomK = reduced || e <= 0.001 ? 1 : 1 - exp(-Float(dt) / Self.cutGlideSec)
        func roomAt(_ shown: Float) -> FocusLineRoom {
            lyricsNow.map { focusLineRoom($0, $0.metrics, frame, songSec, shown) } ?? .none
        }
        let easeTarget = roomAt(0), overTarget = roomAt(1)
        roomEase = roomEase.glide(easeTarget, roomK)
        roomOver = roomOver.glide(overTarget, roomK)
        let room = roomEase.toward(roomOver, focusRoomShare(controlsK))
        let drawFrame = frame.withRoom(room)
        let roomMoving = roomEase != easeTarget || roomOver != overTarget || (controlsMoving && roomEase != roomOver)
        let lyricFull = focusCoverGiving(geo.coverFull, inset, room.coverGive)
        let full = floatAt.map { focusLerpRect(lyricFull, $0, absent) } ?? lyricFull
        let sp = floatAt != nil && absent > 0.5 ? nil : geo.spine.map { CGRect(x: CGFloat($0[0]), y: CGFloat($0[1]), width: CGFloat($0[2]), height: CGFloat($0[3])) }
        if host.spine != sp { host.spine = sp }
        // a phone without lyrics: the facts stand over the artist once the keys have gone
        let phoneAbout = floatAt == nil && inset > 0 && absent > 0.5 && sp == nil
            ? focusPortraitAbout(at.titleRect.map { $0.minX - origin.x } ?? .nan, CGFloat(dpY(at.titleTop)), CGFloat(wDp))
            : nil
        let ab: CGRect? = phoneAbout ?? geo.about.flatMap { t in
            let end = titleDp.isNaN ? hDp - 120 : titleDp - 8
            // About shares the title's left edge (review: About flush left, the title indented)
            let x = CGFloat(titleLeft)
            if let solo, absent > 0.5 {
                // without lyrics they stand right over the artist, in the title's column
                return CGRect(x: x, y: CGFloat(end - focusSoloAboutHeight), width: CGFloat(solo.columnWidth),
                              height: CGFloat(focusSoloAboutHeight))
            }
            return end - t[1] < 24 ? nil : CGRect(x: x, y: CGFloat(t[1]), width: CGFloat(t[2]) - (x - CGFloat(t[0])),
                                                  height: CGFloat(end - t[1]))
        }
        if host.aboutBlock != ab { host.aboutBlock = ab }
        var baseLayout = geo.layout
        if inset > 0 {
            // a short upper wash, so lettering printed near the top keeps
            baseLayout.edges[1] = focusTimedInsetEdge * insetShare / focusTimedInset
            baseLayout.far[1] = 0
        }
        let plainLayout = floatAt == nil ? baseLayout
            : focusFloatingLayout(baseLayout, absent,
                                  edges: solo.map { focusSoloEdges(short: $0.cover[3] < hDp - 0.5) } ?? [1, 1, 1, 1])

        if perf.on, now - widthLogAt > 2 {
            widthLogAt = now
            FocusInkLog.log.info("FocusInk widths column \(self.lyricWidthDp) drawn \(self.lyricsNow?.widthDp ?? -1) pending \(self.pendingLyrics?.widthDp ?? -1) atlasMatches \(self.atlasLyrics === self.lyricsNow)")
        }
        let rest = restLatched ?? appCover ?? full
        let cover = focusEntryRect(rest, full, en)
        host.stageCover = CGRect(x: CGFloat(cover[0]) + origin.x, y: CGFloat(cover[1]) + origin.y,
                                 width: CGFloat(cover[2]), height: CGFloat(cover[3]))

        // a cover printed with wide white or black bars: its edges draw in off them with the melt (and back out on
        // leaving, onto the app's own cover) before they dissolve, so no white is ever dissolved; on a track change
        // they glide to the new cover's
        let melt = reduced ? e : en.melt
        let barsOff = reduced ? melt : Float(sstep(0, 0.45, Double(melt)))
        let glide = 1 - exp(-Float(dt) / Self.cutGlideSec)
        let barsTarget = a.matte.inset
        let bars: [Float]
        if !reduced, e > 0.001, let from = matteInset {
            bars = (0..<4).map { i in
                let to = from[i] + (barsTarget[i] - from[i]) * glide
                return abs(to - barsTarget[i]) < 5e-4 ? barsTarget[i] : to
            }
        } else {
            bars = barsTarget
        }
        matteInset = bars
        let picture = focusMatteRect(cover, bars, barsOff)
        let pictureFull = focusMatteRect(full, bars, 1)
        var layout = plainLayout
        if bars.contains(where: { $0 != 0 }) {
            let depth = focusFadeBottom(a.edge, plainLayout) * pictureFull[3] * plainLayout.sideFeather
            layout = plainLayout.withMatte(bars, barsOff,
                                           min(1, focusMatteFeather * min(pictureFull[2], pictureFull[3]) / max(depth, 1)))
        }
        // where a dissolving right edge stands for this cover (clear of its faces), eased in with the melt and out for
        // the centred composition; a new cover's edge glides to its own place
        let cutTarget = absent > 0.5 ? FocusCoverCut.full
            : coverCut(a, plainLayout, pictureFull, lyricLeft: host.twoColumn ? frame.lyricX - pictureFull[0] : .nan)
        if reduced || cutK.isNaN || e <= 0.001 {
            cutK = cutTarget.k
            cutF = cutTarget.f
        } else {
            cutK += (cutTarget.k - cutK) * glide
            cutF += (cutTarget.f - cutF) * glide
            if abs(cutK - cutTarget.k) < 1e-3, abs(cutF - cutTarget.f) < 1e-3 {
                cutK = cutTarget.k
                cutF = cutTarget.f
            }
        }
        let edgeMoving = cutK != cutTarget.k || cutF != cutTarget.f || bars != barsTarget
        let cutOn = melt * (1 - absent)
        let coverCutNow = FocusCoverCut(
            k: 1 - (1 - cutK) * cutOn, f: 1 - (1 - cutF) * cutOn,
            bottom: cutTarget.bottom.isNaN ? .nan : focusFadeBottom(a.edge, layout) * (1 - cutOn) + cutTarget.bottom * cutOn
        )

        // ---- the pool's first texture for this song: bleed in when it lands ----
        let poolReady = renderer.poolB != nil && poolArtKey == a.coverKey
        poolIn = !poolReady ? 0 : reduced ? 1 : min(1, poolIn + Float(dt) / 0.3)
        if e <= 0.001 && poolReady { poolIn = 1 }
        let fronts = focusEntryFronts(en, cover, wDp, hDp, poolIn: poolIn)
        let coverCorner = 16 * density * (1 - (reduced ? e : en.geo))

        perf.mark("C")
        // ---- clocks ----
        // the pool slows to a quarter while paused (eased over ~1.2 s) and comes back on play
        if !reduced && e > 0.001 { fieldTime += dt * Double(interactions.flowK) }
        let ft = reduced ? 14.0 : fieldTime
        let playing = host.playing()
        // ---- interactions: taps on the ink lyrics, the transport, the stage ----
        let ix = interactions
        if e > 1e-5 { ix.step(dt, playing: playing) } else { ix.clear() }
        let settledIn = e >= 0.999
        if let tap = host.transportTap, tap.at != lastTapSeen {
            lastTapSeen = tap.at
            if settledIn && !reduced {
                let tx = Float(tap.center.x - origin.x), ty = Float(tap.center.y - origin.y)
                // the tap comes before the toggle: playing now means it is about to pause. YOI-47 (51): skips make no
                // ripple any more (the lyrics' own track change carries them)
                if tap.kind == .playPause { ix.ripple(tx, ty, playing ? "pause" : "play") }
            }
        }
        if let summon = host.summonRequest {
            host.summonRequest = nil
            if settledIn && !reduced {
                let sx = Float(summon.x - origin.x), sy = Float(summon.y - origin.y)
                // the controls surface out of the ink: it parts from the finger, and a little under the controls
                ix.push(sx, sy, total: FocusInteractParams.summon, sg: 70, period: 0.6)
                ix.push(frame.lyricX + frame.lyricWidth * 0.35, frame.row1 + 28, total: FocusInteractParams.summon * 0.6,
                        sg: 120, period: 0.7)
            }
        }
        if let like = host.likeRequest {
            host.likeRequest = nil
            if e > 0.5 {
                likeX = Float(like.x - origin.x)
                likeY = Float(like.y - origin.y)
                likeT = 0
                likeStill = reduced
                // the ring rides on the pool's own ripple (the play key's); Reduce Motion: the heart alone
                if !reduced { ix.ripple(likeX, likeY, "play") }
            }
        }
        if !likeT.isNaN {
            likeT += dt
            if likeT > (likeStill ? focusLikeStillSec : focusLikeSec) || e < 1e-5 { likeT = .nan }
        }
        if let stir = host.stirRequest {
            host.stirRequest = nil
            // a tap in the lyric column where no line stands stirs the ink a little
            if settledIn && !reduced {
                ix.push(Float(stir.x - origin.x), Float(stir.y - origin.y), total: FocusInteractParams.summon * 0.5,
                        sg: 40, period: 0.45)
            }
        }
        if let tapped = host.seekRequest {
            host.seekRequest = nil
            if settledIn, lyricsNow?.key == host.song?.id { seekTo(tapped, frame, now: now) }
        }
        perf.mark("D")
        let reportedNow = host.position()
        // (after the position: reading it tells whether a released drag's seek has landed)
        let scrubbing = host.scrubbing()
        let songRaw = lyricsNow?.key == host.song?.id
            ? songClock(dt, reported: reportedNow, playing: playing, now: now, scrubbing: scrubbing) : songSec
        // a finger on the progress bar, or a seek: the stack slides there on the list's spring (a line tapped has its
        // own glide)
        if lyricsNow?.key != scrollFor {
            scroll.reset()
            scrollFor = lyricsNow?.key
        }
        if scrubbing { ix.dropSeek() }
        if scrubbing || clockJumped { scroll.hold() }
        let epoch = host.positionEpoch()
        if epoch != positionEpochSeen {
            // YOI-70: a progress-bar drag moved the time (either way, a cancel back too): the lines go with it, even
            // a little backwards, which the motion clock otherwise holds off
            positionEpochSeen = epoch
            motionSec = songRaw
        }
        let song = lyricsNow.map { motionClock($0, raw: songRaw, dt: dt, playing: playing) } ?? songRaw
        let lyr = lyricsNow
        let songAt = song
        let shownAtlas = lyr != nil && atlasLyrics === lyr ? atlas : nil
        swap.step(dt, inReady: shownAtlas != nil && lyr != nil && lyr!.key == swap.inKey)
        let swapIn = lyr != nil && swap.entering(lyr!.key)
        // lines that turn up once Focus is open gather out of the ink as in the entry, from when their glyphs are ready
        let enLines = arrivalEntry(lyr, ready: shownAtlas != nil, e: e, en, dt: dt, plain: reduced || swapIn)
        let travel = (frame.winBottom - frame.winTop) * FocusLyricSwap.travel
        var ownLines: [FocusLineState] = []
        if let lyr, lyr.lineCount > 0 {
            let at = scroll.step(dt, lyr, songAt, scrubbing: scrubbing, jumped: clockJumped, reduced: reduced,
                                 held: shownAtlas?.regularRange, above: frame.history + 1, below: linesBelow)
            let live = focusLineStates(lyr, lyr.metrics, frame, songAt, reducedMotion: reduced, controlsShown: controlsK,
                                       scroll: at, calmBefore: scroll.calmBefore, whole: false)
            linesBelow = max(live.last?.rel ?? 0, 0) + 1
            ownLines = focusSeekLines(focusEntryLines(live, enLines, cover, inkFront: fronts[1], dir: frame.dir), ix.seek)
            if ix.reducedFade < 1 { ownLines = ownLines.map { var l = $0; l.entryOp *= ix.reducedFade; return l } }
            if swapIn {
                // a new song's lines rise in from a quarter below (YOI-47, Now Playing's lyric track change)
                let drop = travel * Float(swap.dir) * swap.inDrop()
                let alpha = swap.inAlpha()
                ownLines = ownLines.map {
                    var l = $0
                    l.y += drop
                    l.yCenter += drop
                    l.entryOp *= alpha
                    l.moving = true
                    return l
                }
            }
            // on a paper half-way between light and dark no ink reads: the lines wait it out
            let turning = typeFrom != nil && typeTurn < 0.7
            paperTurn += ((turning ? 0 : 1) - paperTurn) * (reduced ? 1 : 1 - exp(-Float(dt) / 0.07))
            if abs(paperTurn - (turning ? 0 : 1)) < 1e-3 { paperTurn = turning ? 0 : 1 }
            if paperTurn < 1 { ownLines = ownLines.map { var l = $0; l.entryOp *= paperTurn; l.moving = true; return l } }
            ownLines = focusWholeLines(ownLines, lyr.metrics, drawFrame, controlsK)
        }
        // the song before, leaving: frozen at its last playhead, drifting up and dissolving
        var leavingLines: [FocusLineState] = []
        // (laid out for another width — the window turned as the song changed — they go at once: drawn in this column their
        // glyphs would be squeezed)
        if let old = swap.old, swap.leaving, abs(old.widthDp - frame.lyricWidth) < 0.5 {
            let lift = travel * Float(swap.dir) * swap.outLift()
            let alpha = swap.outAlpha()
            let moved = focusLineStates(old, old.metrics, frame, swap.oldSec, reducedMotion: reduced,
                                        controlsShown: controlsK, whole: false).map {
                var l = $0
                l.y -= lift
                l.yCenter -= lift
                l.entryOp *= alpha
                l.moving = true
                l.set = 1
                return l
            }
            leavingLines = focusWholeLines(moved, old.metrics, frame, controlsK)
        }
        let lines = leavingLines.isEmpty ? ownLines : focusSwapLines(ownLines, leavingLines, max: focusInkMaxLines)
        lastLines = ownLines
        tapFrame = settledIn ? frame : nil
        tapOrigin = origin
        perf.mark("E")
        // the lyric column (global): a tap there belongs to the lyrics
        host.lyricArea = settledIn && (lyr?.lineCount ?? 0) > 0
            ? CGRect(x: origin.x + CGFloat(frame.lyricX - 12), y: origin.y + CGFloat(frame.winTop - 24),
                     width: CGFloat(frame.lyricWidth + 24), height: CGFloat(frame.winBottom - frame.winTop + 24))
            : nil
        if let lyr, let win0 = focusReadyWindow(ownLines, lyr.lineCount, current: lyr.lineAt(songAt)) {
            // carried, the glyphs wanted are those round the line under the finger, wherever the stack is by now
            let carried = scroll.on ? focusCarriedWindow(lyr.lineAt(songAt), above: frame.history + 1, below: linesBelow,
                                                         lyr.lineCount) : nil
            let win = carried ?? win0.lowerBound...min(lyr.lineCount - 1, win0.upperBound + 1)
            let boldWin = focusBoldWindow(max(0, lyr.lineAt(songAt)), lyr.lineCount)
            let have = atlasLyrics === lyr ? atlas : nil
            if have == nil || !have!.holds(regular: win, bold: boldWin) {
                // build well ahead, so a rebuild is rare and lands before its lines are needed (Android round 6)
                let last = lyr.lineCount - 1
                let askR = max(0, win.lowerBound - Self.atlasBehind)...min(last, win.upperBound + Self.atlasAhead)
                let askB = boldWin.map { $0.lowerBound...min(last, $0.upperBound + Self.atlasBoldAhead) }
                rebuildAtlas(lyr.layouts, lyr, regular: askR, bold: askB)
            }
        }

        perf.mark("F")
        // paused, the pool turns at a quarter of its pace: it renders and is composited proportionally less often, so
        // each frame still moves it as far as when playing
        let pace = Double(min(max(ix.flowK, Self.pausedPaceMin), 1))
        let period = 1 / (Double(lvl.poolHz) * pace)
        var poolMix: Float = 1
        if let pa = renderer.poolA, let pb = renderer.poolB, pb.stamp > pa.stamp {
            poolMix = Float(min(max((now - period - pa.stamp) / (pb.stamp - pa.stamp), 0), 1))
        }
        let drawNow = e > 1e-5
        if drawing != drawNow { drawing = drawNow }
        view.layer.opacity = drawNow ? 1 : 0
        // settled, the pool covers the screen: an opaque layer the compositor needn't blend over the room
        // (YOI-65: a pull-down moves the whole scene, intact; nothing fades under the finger)
        let opaque = e >= 0.999
        if view.layer.isOpaque != opaque { view.layer.isOpaque = opaque }
        // the hand-over to the app's own cover and list follows the stage
        // the stage keeps the lyric area through a lyric track change and while the song's lines are on their way
        // (YOI-47: the app's list flashed the next song's lines before the ink took them); unsynced text or no
        // lyrics at all stay the app's
        let songNow = host.song
        let linesComing = songNow.map { $0.lyricsLoading || (!$0.lines.isEmpty && lyr?.key != $0.id) } ?? false
        let inkLyrics = (lyr?.lineCount ?? 0) > 0 || swap.leaving || (swap.inKey != nil && linesComing)
        let ho = focusHandover(e, artReady: a.cover != nil, hasLyrics: inkLyrics,
                               glyphsFailed: atlasFailed, poolReady: poolReady, reduced: reduced,
                               outward: en.outward)
        let ownsCover = ho.coverOwned > 0.5
        let ownsLyrics = drawNow && inkLyrics && !atlasFailed
        if host.ownsCover != ownsCover { host.ownsCover = ownsCover }
        if host.ownsLyrics != ownsLyrics { host.ownsLyrics = ownsLyrics }
        // the same through a track change's first texture of the next song
        let poolActive = ho.poolActive || (ho.drawing && host.poolActive)
        if host.poolActive != poolActive { host.poolActive = poolActive }

        // ---- pace: ≤ 60 Hz while something glides, the rung's quiet rate while only the pool moves ----
        let stageMoving = (e > 1e-5 && e < 0.999) || abs(lyricsLaidValue - lyricsLaidTarget) > 0.001
        let moving = stageMoving || change.on || poolIn < 1 || ix.active || ix.seek != nil
            || ix.reducedFade < 1 || controlsMoving || roomMoving || edgeMoving || scroll.on || !arriveT.isNaN
            || !likeT.isNaN || (paperTurn > 0 && paperTurn < 1) || swap.leaving || swapIn
            || lines.contains { $0.entry > 0 || ($0.rel == 0 && $0.cur < 0.999) || ($0.exitOn && $0.soak < 0.5) }
        // a compositor that hands drawables back slowly (measured below) gets a frame every other vsync, so the
        // main thread never waits on it
        let gap = max(moving ? 0.0145 : 1 / (Double(lvl.quietHz) * pace) - 0.002,
                      drawableWait > 0.004 ? 1.0 / 30 - 0.002 : 0)
        let poolDue = now - lastPoolRequest >= period
        // the background (the base, and the cover with it) takes 30 frames a second; while the cover itself moves it
        // keeps the glide's rate, so the picture never lags its own edge
        let bgDue = stageMoving || change.on || edgeMoving || roomMoving || !likeT.isNaN || background.due(now)
        let owed = background.owed && bgDue
        if now - lastDraw < gap && !(poolDue && !drawNow) && !owed {
            return StepOut(prepared: preparedNow)
        }
        let text = textGround(at, ink: tones.dim, windowWidth: wDp, turned: typeTurn)
        perf.mark("G")
        var hasher = Hasher()
        hasher.combine(ft)
        hasher.combine(songAt)
        hasher.combine(e)
        hasher.combine(poolMix)
        hasher.combine(poolIn)
        hasher.combine(change.m)
        hasher.combine(change.spin)
        hasher.combine(change.linger)
        hasher.combine(picture)
        hasher.combine(coverCutNow.k)
        hasher.combine(coverCutNow.f)
        hasher.combine(text)
        hasher.combine(lines.count)
        hasher.combine(shownAtlas.map(ObjectIdentifier.init))
        hasher.combine(ObjectIdentifier(a))
        hasher.combine(dark)
        hasher.combine(frame.row1)
        hasher.combine(scroll.at)
        hasher.combine(room.lift)
        hasher.combine(room.drop)
        hasher.combine(frame.winTop)
        hasher.combine(renderer.poolB.map { ObjectIdentifier($0.texture) })
        hasher.combine(level)
        hasher.combine(controlsK)
        hasher.combine(lyricsLaidValue)
        hasher.combine(likeT)
        let sig = hasher.finalize()
        if sig == lastSig && !poolDue && !owed { return StepOut(prepared: preparedNow) }

        let coverA = (change.on ? oldArt : a) ?? a
        let coverB = (change.on ? incoming : a) ?? a
        let input = FocusInkFrameInput(
            widthDp: wDp, heightDp: hDp, density: density, poolPx: poolPx, dark: dark,
            fieldTime: ft, spin: change.spin + (en.on && !reduced ? Double(en.spin) : 0), poolSeed: poolSeed!,
            shown: look, lingering: lingering, paletteSpread: change.paletteSpread, paletteSeed: paletteSeed,
            cover: picture, coverOn: coverA.cover != nil,
            coverSizeA: SIMD2(coverA.coverWidth, coverA.coverHeight),
            coverSizeB: SIMD2(coverB.coverWidth, coverB.coverHeight),
            edge: a.edge, coverTopLuminance: a.topLuminance, track: change, trackSeed: trackSeed,
            frame: drawFrame, lines: shownAtlas == nil ? leavingLines : lines,
            metrics: lyr?.metrics ?? [], slots: { shownAtlas?.slot($0) },
            stirs: Self.entryStirs(lyr != nil && !reduced ? focusStirs(ownLines, lyr!.metrics, frame, trackOn: change.on) : [],
                                   en, cover, trackOn: change.on),
            poolMix: poolMix,
            quality: lvl.quality,
            layout: layout,
            entry: en.on && e > 1e-5 ? en : nil,
            interactions: reduced ? nil : ix,
            advDt: Float(min(max(now - lastPoolRequest, 0.016), 0.12)),
            flowK: ix.flowK,
            entryFronts: fronts,
            focusCover: pictureFull,
            coverCorner: coverCorner,
            melt: melt,
            lyricsAlpha: en.outward ? ho.lyricsOwned : 1,
            metricsOld: swap.old?.metrics ?? [],
            slotsOld: { [oldAtlas = swap.oldAtlas] in oldAtlas?.slot($0) },
            like: likeT.isNaN ? nil : SIMD4(likeX, likeY, Float(likeT), likeStill ? 1 : 0),
            coverCut: coverCutNow,
            coverMapA: focusMatteSampling(coverA.matte, bars, barsOff),
            coverMapB: focusMatteSampling(coverB.matte, bars, barsOff),
            textGround: text
        )
        perf.mark("H")
        focusInkUniforms(input, into: &uniforms)
        let old = oldArt ?? a

        perf.mark("I")
        guard let cb = renderer.queue.makeCommandBuffer() else { return StepOut(prepared: preparedNow) }
        cb.label = "FocusInk"
        // the pool: a new texture when it is due and something in it changed (also at rest, to be ready)
        if poolDue && (!poolSame(uniforms.pool) || poolArtKey != a.coverKey) {
            // this song's first texture: the cross-fade starts from it
            let startOver = poolArtKey != a.coverKey
            poolArtKey = a.coverKey
            renderer.renderPool(cb, uniforms: uniforms.pool, impulses: uniforms.impulses, small: a.small,
                                band: a.band, smallB: old.small, w: poolSize.0, h: poolSize.1, stamp: now,
                                startOver: startOver)
            perf.pool()
            lastPoolU = uniforms.pool
            lastPoolRequest = now
            if !drawNow {
                background.reset()
                cb.commit()
                // Update `host.drives` right after rendering the first pool texture at rest so
                // idle prewarm / cold Focus entry don't pause `MTKView` with `host.drives == false`.
                let preparedAfter = prepared(art)
                let drivesAfter = focusDrives(eligible: host.eligible, prepared: preparedAfter, poolReady: self.poolReady(art),
                                              driving: host.drives, showing: handoff.active || e > 0)
                if host.drives != drivesAfter { host.drives = drivesAfter }
                return StepOut(prepared: preparedAfter)
            }
        }
        // never wait for a drawable on the main thread: with two frames still on their way (a compositor that is
        // behind), this tick only commits the pool and the next one draws
        let waitStart = CACurrentMediaTime()
        let drawLines = uniforms.comp.uLyrAlpha.x > 0.002 && !uniforms.lines.isEmpty
        let needLines = drawLines || linesOnScreen
        if !drawNow { background.reset() }
        guard drawNow, sig != lastSig || owed, framesInFlight < 2, bgDue || needLines else {
            if drawNow, sig != lastSig, !bgDue { background.drew(now, background: false) }
            cb.commit()
            perf.mark("end")
            return StepOut(prepared: preparedNow)
        }
        let textures = FocusInkRenderer.CompositeTextures(
            coverA: coverA.cover, coverB: coverB.cover, atlasR: shownAtlas?.regular, atlasB: shownAtlas?.bold,
            oldAtlasR: swap.oldAtlas?.regular, oldAtlasB: swap.oldAtlas?.bold)
        // both layers' drawables first: a frame that moves the background and the lines shows them together
        let lineDrawable = needLines ? (view as? FocusInkMetalView)?.lineLayer.nextDrawable() : nil
        let base: (MTLRenderPassDescriptor, CAMetalDrawable)? = bgDue
            ? view.currentRenderPassDescriptor.flatMap { rp in view.currentDrawable.map { (rp, $0) } } : nil
        guard !(needLines && lineDrawable == nil), !(bgDue && base == nil) else {
            cb.commit()
            return StepOut(prepared: preparedNow)
        }
        drawableWait += (CACurrentMediaTime() - waitStart - drawableWait) * 0.1
        framesInFlight += 1
        cb.addCompletedHandler { [weak self] _ in
            Task { @MainActor in self?.framesInFlight -= 1 }
        }
        lastSig = sig
        lastDraw = now
        background.drew(now, background: bgDue)
        let clear = MTLClearColor(red: 0, green: 0, blue: 0, alpha: 0)
        if let (rp, drawable) = base {
            rp.colorAttachments[0].loadAction = .clear
            rp.colorAttachments[0].clearColor = clear
            if let enc = cb.makeRenderCommandEncoder(descriptor: rp) {
                enc.label = "FocusInk.background"
                renderer.background(enc, set: uniforms, textures: textures,
                                    targetPx: SIMD2(Float(drawable.texture.width), Float(drawable.texture.height)))
                enc.endEncoding()
            }
            cb.present(drawable)
        }
        if let lineDrawable {
            let rp = MTLRenderPassDescriptor()
            rp.colorAttachments[0].texture = lineDrawable.texture
            rp.colorAttachments[0].loadAction = .clear
            rp.colorAttachments[0].storeAction = .store
            rp.colorAttachments[0].clearColor = clear
            if let enc = cb.makeRenderCommandEncoder(descriptor: rp) {
                enc.label = "FocusInk.lines"
                renderer.lines(enc, set: uniforms, textures: textures,
                               targetPx: SIMD2(Float(lineDrawable.texture.width), Float(lineDrawable.texture.height)))
                enc.endEncoding()
            }
            cb.present(lineDrawable)
            linesOnScreen = drawLines
        }
        perf.draw(cb)
        cb.commit()
        perf.mark("end")
        return StepOut(prepared: preparedNow)
    }

    /// The song's own cover is the one showing (or is taking too long).
    private func coverHere(_ a: FocusInkTrackArt, _ now: Double) -> Bool {
        host.song.map { $0.coverKey == a.coverKey } ?? true || now - songSince > Self.coverWaitSec
    }

    /// Where the cover's right edge stands: only where it runs into the pool beside it (two columns, the big cover).
    private func coverCut(_ a: FocusInkTrackArt, _ lay: FocusInkLayout, _ full: [Float], lyricLeft: Float) -> FocusCoverCut {
        if lay.edges[2] < 0.5 || lay.edges[0] > 0.5 || !lay.general || full[2] <= 1 || full[3] <= 1 { return .full }
        let subjects = a.subjects ?? .none
        if a.subjects == nil { a.readSubjects { [weak self] in self?.wake() } }
        if a !== cutArt || subjects != cutSubjects {
            cutArt = a
            cutSubjects = subjects
            cutValue = focusCoverCut(subjects)
        }
        // the bottom keeps its short dissolve; a print running behind the lyric column loses detail earlier on the
        // right, except where that would cut through a face
        let band = focusRightBand(subjects, lyricLeft: lyricLeft, side: full[2], edge: cutValue.k)
        return FocusCoverCut(k: cutValue.k, f: band * full[2] / (focusWideBand * full[3] * lay.sideFeather), bottom: focusWideBand)
    }

    /// The ground under the title and what stands with it, from what the layout last reported.
    private func textGround(_ at: Places, ink: FocusRgb, windowWidth: Float, turned: Float) -> FocusTextGround? {
        let origin = at.origin
        guard let title = at.titleRect else { return nil }
        let left = Float(title.minX - origin.x)
        let about = host.aboutInk.flatMap { ink in
            host.aboutBlock.map { (top: Float($0.minY), width: Float($0.minX + ink.width) - left) }
        }
        return focusTextGround(
            left: left, top: Float(title.minY - origin.y), bottom: Float(title.maxY - origin.y), width: Float(title.width),
            about: about, aboutShown: aboutK,
            windowWidth: windowWidth, shown: turned, ink: ink,
            aside: host.spine.map {
                focusSpineInk([Float($0.minX), Float($0.minY), Float($0.width), Float($0.height)], Float(host.spineInkLength))
            },
            asideShown: spineK * turned,
            times: at.timesRect.map { (top: Float($0.midY - origin.y), width: Float($0.maxX - origin.x) - left) },
            timesShown: timesK,
            beside: focusTextBeside(twoColumn: host.twoColumn, laid: lyricsLaidValue)
        )
    }

    private func poolSame(_ u: FocusInkPoolU) -> Bool {
        guard let l = lastPoolU else { return false }
        return withUnsafeBytes(of: l) { a in withUnsafeBytes(of: u) { b in a.elementsEqual(b) } }
    }

    /// focus-entry: one stir at the cover's dissolving edge (the idle third slot) while Focus comes in, unless a
    /// track change is stirring there.
    private static func entryStirs(_ base: [FocusStir], _ en: FocusEntry, _ cover: [Float], trackOn: Bool) -> [FocusStir] {
        if trackOn || !en.on || en.reduced || en.stir <= 0.001 { return base }
        let stir = FocusStir(cx: cover[0] + cover[2] / 2, cy: cover[1] + cover[3] * 0.97, rx: cover[2] * 0.45, ry: 74,
                             amp: 1.2 * en.stir, soak: Float(sstep(0.35, 1.40, Double(en.tau))), seed: 7.7)
        return Array(base.prefix(2)) + [stir]
    }
}

/// Converts the reported lyric column `(left, width)` into stage-local points: subtracts the stage
/// view's global `originX` only when `!coordsAreLocal` (e.g. iPad Side Panel or Split View where
/// anchors are global), never double-subtracting when `coordsAreLocal == true` (phone/Full morph),
/// then applies the narrow-column margin and wide-column measure adjustments (F3).
func focusLocalLyricColumn(reported: (left: CGFloat, width: CGFloat)?, originX: CGFloat,
                           coordsAreLocal: Bool = false, stageSize: CGSize,
                           twoColumn: Bool) -> (left: Float, width: Float) {
    let w = Float(stageSize.width), h = Float(stageSize.height)
    let shift = coordsAreLocal ? 0 : originX
    var left = reported.map { Float($0.left - shift) } ?? 24
    var width = reported.map { Float($0.width) } ?? w - 48
    if twoColumn {
        width = focusWideLyricWidth(w, h, width)
    } else if w < focusSpineMinWindow {
        left -= 6
        width += 12
    }
    return (left, max(120, width))
}

/// One frame of Now Playing's stage spring (`Tokens.motion.stageSettle`) from `value` at `speed`, landing on `to`.
func focusSpringStep(_ value: inout Float, _ speed: inout Float, to: Float, dt: Float,
                     spring s: YoinTokens.MotionSpring = Tokens.motion.stageSettle) {
    let k = Float(s.stiffness), c = 2 * Float(s.damping) * k.squareRoot()
    var left = min(max(dt, 0), 0.1)
    while left > 1e-6 {
        let h = min(left, 0.002)
        speed += (k * (to - value) - c * speed) * h
        value += speed * h
        left -= h
    }
    if abs(value - to) < 0.001, abs(speed) < 0.02 {
        value = to
        speed = 0
    }
}

extension Color {
    /// An opaque sRGB colour from 0xAARRGGBB.
    init(focusArgb c: UInt32) {
        self.init(.sRGB, red: Double((c >> 16) & 0xFF) / 255, green: Double((c >> 8) & 0xFF) / 255,
                  blue: Double(c & 0xFF) / 255, opacity: 1)
    }
}

// MARK: - The view

/// The Metal view the stage draws into: transparent where the pool hasn't reached yet (the app's room shows).
final class FocusInkMetalView: MTKView {
    /// The lyrics' own layer over the background: they move at the display's rate, the ink under them at 30 fps.
    let lineLayer = CAMetalLayer()

    override init(frame: CGRect, device: MTLDevice?) {
        super.init(frame: frame, device: device)
        isOpaque = false
        layer.isOpaque = false
        backgroundColor = .clear
        colorPixelFormat = FocusInkRenderer.colorFormat
        framebufferOnly = true
        enableSetNeedsDisplay = false
        preferredFramesPerSecond = 60
        isUserInteractionEnabled = false
        autoResizeDrawable = true
        (layer as? CAMetalLayer)?.colorspace = CGColorSpace(name: CGColorSpace.sRGB)
        (layer as? CAMetalLayer)?.presentsWithTransaction = false
        lineLayer.device = device
        lineLayer.pixelFormat = FocusInkRenderer.colorFormat
        lineLayer.framebufferOnly = true
        lineLayer.isOpaque = false
        lineLayer.colorspace = CGColorSpace(name: CGColorSpace.sRGB)
        // a tick without a drawable is skipped, never waited for a second
        lineLayer.allowsNextDrawableTimeout = true
        layer.addSublayer(lineLayer)
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        lineLayer.frame = bounds
        lineLayer.contentsScale = contentScaleFactor
        let size = CGSize(width: bounds.width * contentScaleFactor, height: bounds.height * contentScaleFactor)
        if size.width >= 1, size.height >= 1, lineLayer.drawableSize != size { lineLayer.drawableSize = size }
        CATransaction.commit()
    }

    required init(coder: NSCoder) { fatalError() }
}

/// Focus v15's stage behind Now Playing's content (Android FocusInkStage). It prepares the song at rest and draws
/// nothing until focus; the room's light or dark side is the cover's own, whatever the app's theme.
struct FocusInkStageView: UIViewRepresentable {
    var host: FocusInkHost
    var reduceMotion: Bool
    /// When false (resident Now Playing closed), the Metal view stays allocated but paused & hidden
    /// so reopening Now Playing skips synchronous `MTKView` / `CAMetalLayer` / `FocusInkEngine` setup.
    var active: Bool = true

    @MainActor
    final class Coordinator: NSObject, MTKViewDelegate {
        var engine: FocusInkEngine?
        weak var metalView: FocusInkMetalView?
        var active = true
        var appInBackground = false
        private var observing = false

        func startLifecycleObservers() {
            guard !observing else { return }
            observing = true
            let nc = NotificationCenter.default
            nc.addObserver(self, selector: #selector(handleWillResignActive),
                           name: UIApplication.willResignActiveNotification, object: nil)
            nc.addObserver(self, selector: #selector(handleDidBecomeActive),
                           name: UIApplication.didBecomeActiveNotification, object: nil)
        }

        func stopLifecycleObservers() {
            guard observing else { return }
            observing = false
            NotificationCenter.default.removeObserver(self)
        }

        @objc private func handleWillResignActive() {
            appInBackground = true
            metalView?.isPaused = true
        }

        @objc private func handleDidBecomeActive() {
            appInBackground = false
            if active { engine?.wake() }
        }

        func mtkView(_ view: MTKView, drawableSizeWillChange size: CGSize) {}

        func draw(in view: MTKView) {
            guard active, !appInBackground else {
                view.isPaused = true
                return
            }
            engine?.frame(in: view)
        }
    }

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> FocusInkMetalView {
        let renderer = FocusInkStageView.sharedRenderer
        let view = FocusInkMetalView(frame: .zero, device: renderer?.device)
        context.coordinator.metalView = view
        context.coordinator.active = active
        context.coordinator.startLifecycleObservers()
        if let renderer {
            let engine = FocusInkEngine(renderer: renderer, host: host)
            engine.attach(view)
            context.coordinator.engine = engine
            view.delegate = context.coordinator
            if !active { view.isPaused = true }
        } else {
            view.isPaused = true
        }
        view.layer.opacity = 0
        return view
    }

    func updateUIView(_ view: FocusInkMetalView, context: Context) {
        let wasActive = context.coordinator.active
        context.coordinator.active = active
        guard let engine = context.coordinator.engine else { return }
        if !active {
            view.isPaused = true
            if wasActive { engine.resetForClose() }
            view.layer.opacity = 0
            return
        }
        if !wasActive && !context.coordinator.appInBackground {
            engine.wake()
        }
        if engine.reduced != reduceMotion {
            engine.reduced = reduceMotion
            if !context.coordinator.appInBackground { engine.wake() }
        }
    }

    static func dismantleUIView(_ view: FocusInkMetalView, coordinator: Coordinator) {
        coordinator.stopLifecycleObservers()
        view.isPaused = true
        view.delegate = nil
        coordinator.engine?.host.wake = {}
        coordinator.engine = nil
        coordinator.metalView = nil
    }

    /// One renderer (device, pipelines, tiles) for the app's life; loaded asynchronously off-main via `FocusInkRendererStore`.
    @MainActor static var sharedRenderer: FocusInkRenderer? { FocusInkRendererStore.shared.renderer }
}
