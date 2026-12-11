import MetalKit
import SwiftUI
import UIKit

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
 * cross-fades its two newest textures; the composite redraws ≤ 60 Hz while something glides, at the rung's quiet
 * rate (30 Hz) while only the pool moves, and never while nothing changes. A governor steps down the ladder when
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
    let light: FocusInkPalette
    let dark: FocusInkPalette
    let topLuminance: Float
    let edge: FocusEdgeShape
    let smallLight: MTLTexture
    let smallDark: MTLTexture
    let bandLight: MTLTexture
    let bandDark: MTLTexture

    init(songId: String, key: String, coverKey: String, cover: MTLTexture?, coverWidth: Float, coverHeight: Float,
         light: FocusInkPalette, dark: FocusInkPalette, topLuminance: Float, edge: FocusEdgeShape,
         smallLight: MTLTexture, smallDark: MTLTexture, bandLight: MTLTexture, bandDark: MTLTexture) {
        self.songId = songId
        self.key = key
        self.coverKey = coverKey
        self.cover = cover
        self.coverWidth = coverWidth
        self.coverHeight = coverHeight
        self.light = light
        self.dark = dark
        self.topLuminance = topLuminance
        self.edge = edge
        self.smallLight = smallLight
        self.smallDark = smallDark
        self.bandLight = bandLight
        self.bandDark = bandDark
    }

    func palette(_ dark: Bool) -> FocusInkPalette { dark ? self.dark : light }
    func small(_ dark: Bool) -> MTLTexture { dark ? smallDark : smallLight }
    func band(_ dark: Bool) -> MTLTexture { dark ? bandDark : bandLight }

    /// Reads one cover off the main thread: its palette in both themes and its textures.
    static func load(songId: String, key: String, coverKey: String, image: CGImage?,
                     device: MTLDevice) async -> FocusInkTrackArt? {
        await Task.detached(priority: .userInitiated) { () -> FocusInkTrackArt? in
            var source: FocusInkSource?
            if let image, let px = Self.pixels(image) {
                source = FocusInkSource.from(pixels: px.argb, width: px.w, height: px.h)
            }
            let src = source ?? FocusInkSource(sample40: [UInt32](repeating: 0xFF80_8080, count: 40 * 40),
                                               small32: [UInt32](repeating: 0xFF80_8080, count: 32 * 32),
                                               topLuminance: 0.2)
            let light = focusInkPalette(src, dark: false)
            let dark = focusInkPalette(src, dark: true)
            guard let sl = FocusInkRenderer.rgba(device: device, argb: light.small, size: 32),
                  let sd = FocusInkRenderer.rgba(device: device, argb: dark.small, size: 32),
                  let bl = FocusInkRenderer.rgba(device: device, argb: light.band, size: 32),
                  let bd = FocusInkRenderer.rgba(device: device, argb: dark.band, size: 32) else { return nil }
            let cover = image.flatMap { FocusInkRenderer.coverTexture(device: device, image: $0) }
            if cover == nil {
                FocusInkLog.log.error("Focus v15: no cover texture (image \(image == nil ? "missing" : "unreadable", privacy: .public))")
            }
            // the edge keyed on the artwork, not the song: one album's songs share their cover's wave edge (YOI-47)
            return FocusInkTrackArt(songId: songId, key: key, coverKey: coverKey, cover: cover,
                                    coverWidth: Float(cover?.width ?? 1), coverHeight: Float(cover?.height ?? 1),
                                    light: light, dark: dark, topLuminance: src.topLuminance, edge: FocusEdgeShape.of(coverKey),
                                    smallLight: sl, smallDark: sd, bandLight: bl, bandDark: bd)
        }.value
    }

    /// The image's pixels as opaque ARGB words, at most 512 px on a side (the palette reads 40 × 40 of it).
    private static func pixels(_ image: CGImage) -> (argb: [UInt32], w: Int, h: Int)? {
        let s = min(1, 512 / CGFloat(max(image.width, image.height)))
        let w = max(1, Int(CGFloat(image.width) * s)), h = max(1, Int(CGFloat(image.height) * s))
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
    var dark = false
    /// Where this session is on the quality ladder (the governor steps it down).
    private var level = FocusInkTier.normal.startLevel
    private var windowStart = 0.0, windowFrames = 0, windowMissed = 0, lastVsync = 0.0, shortest = Double.greatestFiniteMagnitude

    private let handoff = FocusInkHandoff()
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
    private var shownDark = false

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
    // YOI-70: the scrub's preview over the live lines: how much it shows (0…1), the frame it shows, the line a
    // release holds still until the live lyrics get there, and the song they belong to
    private var scrubShown: Float = 0
    private var scrubLines: [FocusLineState] = []
    private var scrubHold = -1
    private var scrubLine = -1
    private var scrubKey: String?
    // YOI-47: the like's heart and ring (stage points, its clock in s; NaN = none)
    private var likeX: Float = 0, likeY: Float = 0
    private var likeT = Double.nan
    private var likeStill = false

    // the transition
    private var lastOutward = false
    private var blendGeo: Float = 0, blendSink: Float = 0, blendSoak: Float = 0, blendFray: Float = 0
    private var blendT = 1.0
    private var chromeK: Float = 0
    private var controlsK: Float = 1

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
    }

    /// Focus moved or a song arrived: run the frame loop.
    func wake() {
        restFrames = 0
        if let view, view.isPaused { view.isPaused = false }
    }

    private var lyricWidthDp: Float {
        let w = Float(host.lyricColumn?.width ?? ((view?.bounds.width ?? 390) - 48))
        return max(120, w)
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
        // the type follows the lines' script (the CJK cascade) and the screen's scale
        if scriptSong != song.id {
            scriptSong = song.id
            songScript = YoinCJKScript.detect(forLines: song.lines.prefix(24).map(\.text))
        }
        let script = songScript
        let sizeKey = FocusInkAtlasBuilder.activeSize(columnWidth: CGFloat(lyricWidthDp))
        let bKey = "\(density)|\(script)|\(sizeKey)"
        if builder == nil || bKey != builderKey {
            builder = FocusInkAtlasBuilder.make(density: density, script: script, columnWidth: CGFloat(lyricWidthDp))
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

    /// At rest: the song's pool texture and glyphs are ready for focus.
    private func prepared(_ a: FocusInkTrackArt?) -> Bool {
        guard let a, poolArtKey == a.coverKey, renderer.poolB != nil else { return false }
        guard let l = lyricsNow, l.lineCount > 0 else { return true }
        return atlas != nil || atlasFailed
    }

    // MARK: Clocks

    /// The song clock: the reported position, run on smoothly between its ticks.
    private func songClock(_ dt: Double, reported: Double, playing: Bool, now: Double) -> Double {
        if reported != lastReported {
            // a lyric-tap seek jumps the clock at once; the player's stale reports are ignored until it gets there
            if now < seekHoldUntil, !seekTarget.isNaN, abs(reported - seekTarget) > 0.35 {
                lastReported = reported
                if playing { songSec += dt }
                return songSec
            }
            let jump = lastReported == -Double.greatestFiniteMagnitude || abs(reported - songSec) > 0.35 || !playing
            songSec = jump ? reported : songSec + (reported - songSec) * 0.25
            lastReported = reported
        } else if playing {
            songSec += dt
        }
        return songSec
    }

    /// Paused, the lyrics' clock runs on only until the current line's motion has settled, then holds.
    private func motionClock(_ lyr: FocusInkTrackLyrics, raw: Double, dt: Double, playing: Bool) -> Double {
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

    /// YOI-70: the scrub's preview over `live`. While a hold-and-drag is on, the still frame of the line the finger
    /// has moved to (fading in over a moment from the live one); let go on a line, the song's clock jumps there and
    /// that still frame holds until the live lyrics reach it (then they are the same); let go on the ×, the preview
    /// of where it began fades back into the live lines (Android FocusInkStage.scrubOver).
    private func scrubOver(_ live: [FocusLineState], lyr: FocusInkTrackLyrics, frame: FocusLyricFrame, songAt: Double,
                           dt: Double, now: Double, stepDp: Float) -> [FocusLineState] {
        let n = lyr.lineCount
        if scrubKey != lyr.key {
            // another song's lines: nothing of the last one's preview carries over
            scrubKey = lyr.key
            scrubShown = 0
            scrubLines = []
            scrubHold = -1
        }
        func still(_ i: Int) -> [FocusLineState] {
            focusLineStates(lyr, lyr.metrics, frame, lyr.startSec(i) + 1e-3, reducedMotion: true)
        }
        if let r = host.scrubReleased {
            host.scrubReleased = nil
            let t = r.targetLine
            if t >= 0, t < n {
                let sec = lyr.startSec(t)
                // the clock jumps at once; the player's stale reports are ignored until it gets there (songClock)
                seekTarget = sec
                seekHoldUntil = now + 2
                songSec = sec
                motionSec = sec
                scrubHold = t
                scrubLines = still(t)
            }
        }
        let target: Float
        scrubLine = -1
        if let scrub = host.scrub {
            if scrub.anchorLine < 0 { scrub.anchorLine = min(max(lyr.lineAt(songAt), 0), n - 1) }
            let pos = scrub.cancel ? Float(scrub.anchorLine)
                : focusScrubPosition(anchor: scrub.anchorLine, dyDp: Float(scrub.dy), lineCount: n, stepDp: stepDp)
            let line = min(max(Int(pos.rounded()), 0), n - 1)
            scrub.targetLine = line
            scrub.targetSec = lyr.startSec(line)
            scrubLines = focusScrubLines(pos, lineCount: n, stillAt: still)
            scrubHold = -1
            scrubLine = line
            target = 1
        } else if scrubHold >= 0 {
            let next = scrubHold + 1 < n ? lyr.startSec(scrubHold + 1) : nil
            if focusScrubHandedOver(songSec: songAt, targetStartSec: lyr.startSec(scrubHold), nextStartSec: next) {
                scrubHold = -1
                target = 0
            } else {
                scrubLine = scrubHold
                target = 1
            }
        } else {
            target = 0
        }
        // in over 0.18 s, back out (a cancel, a hand-back) over 0.3 s
        let step = Float(dt)
        scrubShown = target > scrubShown ? min(target, scrubShown + step / 0.18) : max(target, scrubShown - step / 0.3)
        if scrubShown <= 0 {
            scrubLines = []
            return live
        }
        return focusJoinLines(live, scrubLines, scrubShown)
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
            if shortest != .greatestFiniteMagnitude && gap > shortest * 1.6 { windowMissed += 1 }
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
        let origin = view.convert(CGPoint.zero, to: nil)
        guard size.width > 1, !host.controlsTop.isNaN else { return StepOut(prepared: false) }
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
        let appCover = host.appCover.map(local)
        let appLyricsTop = dpY(host.lyricsTop)
        let e = handoff.step(host.request && host.eligible ? 1 : 0, dt, reduced: reduced, appCover: appCover, appLyricsTop: appLyricsTop)
        let preparedNow = prepared(art)
        // once driving, it drives until back at rest: a track change re-prepares the next song in the middle of
        // focus (its first pool texture, its glyphs), which must not hand focus back to the app for a frame
        let drives = host.eligible && (preparedNow || (host.drives && (handoff.active || e > 0)))
        if host.drives != drives { host.drives = drives }
        host.stageProgress = e
        // the entry's phases hang off e; leaving has its own curve, and a reversal blends the two over .25 s
        let outward = !handoff.inward
        if outward != lastOutward {
            let was = focusEntry(e, reduced: reduced, outward: lastOutward)
            let now = focusEntry(e, reduced: reduced, outward: outward)
            blendGeo = was.geo - now.geo
            blendSink = was.sink - now.sink
            blendSoak = was.soak - now.soak
            blendFray = was.fray - now.fray
            blendT = 0
            lastOutward = outward
        }
        blendT += dt
        let bk = Float(min(max(1 - blendT / 0.25, 0), 1))
        var en = focusEntry(e, reduced: reduced, outward: outward)
        if bk > 0 {
            en.geo += blendGeo * bk
            en.sink += blendSink * bk
            en.soak += blendSoak * bk
            en.fray += blendFray * bk
        }
        let chromeTarget: Float = reduced ? e : (handoff.inward || e > 0.6 ? 1 : 0)
        chromeK += (chromeTarget - chromeK) * (1 - exp(-Float(dt) / 0.1))
        if abs(chromeK - chromeTarget) < 1e-3 { chromeK = chromeTarget }
        // the controls' own fade (at ease) for the lyric cut, eased like the layout's
        let cTarget = host.controlsShown
        controlsK += (cTarget - controlsK) * (1 - exp(-Float(dt) / 0.16))
        if abs(controlsK - cTarget) < 1e-3 { controlsK = cTarget }
        govern(now, active: handoff.active)

        perf.mark("A")
        // ---- tracks: the first one cuts in; later ones sink / rise while focus shows ----
        if let pending = pendingArt, pending !== art, pending !== incoming {
            // YOI-47 (51): the same cover (the album going on) has nothing to sink or rise: it stays, only the lyrics
            // change hands
            if art == nil || reduced || e < 0.3 || art?.coverKey == pending.coverKey {
                art = pending
                change.settle()
                incoming = nil
                lingering = nil
            } else if change.on {
                // another skip while one is under way: it hurries, this one follows (the latest wins)
                change.begin(reducedMotion: false)
            } else {
                change.request(requestDir)
                change.begin(reducedMotion: false)
                oldArt = art
                incoming = pending
                trackSeed = Float.random(in: 0..<40)
            }
        }
        if change.step(dt) {
            // half-way: the words and the pool's inks change hands; the old colours linger
            lingering = shown?.inks()
            paletteSeed = Float.random(in: 0..<20)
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
        let target = a.palette(dark)
        let tTitle = Color(focusArgb: FocusInkColor.toArgb(target.title))
        let tDim = Color(focusArgb: FocusInkColor.toArgb(target.dim))
        if host.textTitle != tTitle { host.textTitle = tTitle }
        if host.textDim != tDim { host.textDim = tDim }
        let lightBar = a.topLuminance < 0.42
        if host.lightStatusBar != lightBar { host.lightStatusBar = lightBar }
        if let sh = shown, shownDark == dark {
            sh.chase(target, chase(dt, FocusInkParams.trPal))
        } else {
            shown = FocusInkShown(target)
            shownDark = dark
        }
        let look = shown!

        perf.mark("B")
        // ---- geometry (points, stage-local): the cover runs from the app cover's RESTING rect to its focus rect ----
        let col = host.lyricColumn
        let restLatched = handoff.restCover
        // iOS: the two-column focus pose grows the app cover further than Android's, nearly to the title; the
        // stage's cover stops short of it so About keeps three lines under it (owner round 6e: About under the cover)
        let aboutCap: Float = host.twoColumn && !dpY(host.titleTop).isNaN ? dpY(host.titleTop) - Self.aboutRoom : .infinity
        // two columns (review, 2026-12-07): the cover at about 54 % of the height, as Android's reads on its tablet
        // (≈ 60 %), and a clear margin before the lyric column so its dissolve stays off the words
        let twoColumnCap: Float = host.twoColumn
            ? min(hDp * Self.twoColumnCoverHeightShare,
                  (col.map { Float($0.left) } ?? wDp) - Self.twoColumnLyricClearance)
            : .infinity
        let geo = focusStageGeometry(
            widthDp: wDp, heightDp: hDp, twoColumn: host.twoColumn,
            lyricLeftDp: col.map { Float($0.left) } ?? .nan, lyricWidthDp: lyricWidthDp,
            controlsTopDp: dpY(host.controlsTop), titleTopDp: dpY(host.titleTop),
            // the single column: the prototype's rule (clamp(PAUSE row − 199, cover + 40, cover + 83)), not the
            // app list's top — iOS's focus pose puts its list well under the grown cover, ~60 pt lower than
            // Android's, which left room for one line above the transport
            lyricsTopDp: !host.twoColumn ? .nan
                : handoff.focusLyricsTop.isNaN ? appLyricsTop : handoff.focusLyricsTop,
            lyricsBottomDp: dpY(host.lyricsBottom),
            // two columns: the app's own resting cover (Android round 6e: "the app cover's own size"), at most
            // 42 % of the width and with a wider clear margin before the lyric column, so the dissolve's smoke
            // stays out of the words (review: iOS's focus pose grew it past half the width)
            appCoverRightDp: host.twoColumn ? min(aboutCap, twoColumnCap)
                : ((restLatched ?? appCover).map { $0[0] + $0[2] } ?? 0),
            appCoverBottomDp: host.twoColumn ? min(aboutCap, twoColumnCap)
                : ((restLatched ?? appCover).map { $0[1] + $0[3] } ?? 0)
        )
        let full = geo.coverFull
        let sp = geo.spine.map { CGRect(x: CGFloat($0[0]), y: CGFloat($0[1]), width: CGFloat($0[2]), height: CGFloat($0[3])) }
        if host.spine != sp { host.spine = sp }
        let ab: CGRect? = geo.about.flatMap { t in
            let titleTop = dpY(host.titleTop)
            let end = titleTop.isNaN ? hDp - 120 : titleTop - 16
            // About shares the title's left edge (review: About flush left, the title indented)
            let x = host.titleLeft.isNaN ? CGFloat(t[0]) : host.titleLeft - origin.x
            return end - t[1] < 24 ? nil : CGRect(x: x, y: CGFloat(t[1]), width: CGFloat(t[2]) - (x - CGFloat(t[0])),
                                                  height: CGFloat(end - t[1]))
        }
        if host.aboutBlock != ab { host.aboutBlock = ab }
        let layout = geo.layout
        // the lines are drawn at the width they were laid out (and their glyphs drawn) for: a column reported at
        // another width (two columns: the rest pose's column, then the focus pose's) until the re-lay lands must not
        // squeeze or stretch the glyphs in their boxes
        var frame = geo.frame
        if let w = lyricsNow?.widthDp { frame.lyricWidth = w }
        let titleDp = dpY(host.titleTop)
        let restRow = Float(builder?.activeSize ?? CGFloat(FocusInkParams.fsActive)) * Float(FocusInkParams.lineHeight)
            * Float(FocusInkParams.fsRest / FocusInkParams.fsActive)
        if host.twoColumn {
            // the right column's lines start a little below the top, balancing the cover (≈ 16 % of the height), not under
            // iOS's shorter top bar
            frame.winTop = max(frame.winTop, hDp * 0.16)
        } else if !titleDp.isNaN {
            // single columns (phone and the big-cover column): as many lines as fit down to the title once the
            // controls step away (Android round 7c's emerge line, carried to the phone by the review); the cut
            // above the transport still clears the controls while they show. A line's top stops a rest row short
            // of the title's clearance, and the cut ends 24 pt above the artist line, so the last line never
            // touches it.
            frame.winBottom = titleDp - 24
            // YOI-47 (51): the column runs on down to just above the title, fading out toward it (focusLyricCutLine)
            frame.emergeAt = geo.spine != nil ? titleDp - Float(focusTitleClearance) - restRow
                : frame.winBottom - focusTitleRunOn
        }

        if perf.on, now - widthLogAt > 2 {
            widthLogAt = now
            FocusInkLog.log.info("FocusInk widths column \(self.lyricWidthDp) drawn \(self.lyricsNow?.widthDp ?? -1) pending \(self.pendingLyrics?.widthDp ?? -1) atlasMatches \(self.atlasLyrics === self.lyricsNow)")
        }
        let rest = restLatched ?? appCover ?? full
        let cover = focusEntryRect(rest, full, en)
        host.stageCover = CGRect(x: CGFloat(cover[0]) + origin.x, y: CGFloat(cover[1]) + origin.y,
                                 width: CGFloat(cover[2]), height: CGFloat(cover[3]))

        // ---- the pool's first texture for this song: bleed in when it lands ----
        let poolReady = renderer.poolB != nil && poolArtKey == a.coverKey
        poolIn = !poolReady ? 0 : reduced ? 1 : min(1, poolIn + Float(dt) / 0.3)
        if e <= 0.001 && poolReady { poolIn = 1 }
        let fronts = focusEntryFronts(en, cover, wDp, hDp, poolIn: poolIn)
        let coverCorner = 16 * density * (1 - (reduced ? e : en.geo))
        let melt = reduced ? e : en.melt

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
            // YOI-47: a tap on the lyrics stirs the ink a little where it landed (no seek)
            if settledIn && !reduced {
                ix.push(Float(stir.x - origin.x), Float(stir.y - origin.y), total: FocusInteractParams.summon * 0.5,
                        sg: 40, period: 0.45)
            }
        }
        perf.mark("D")
        let songRaw = lyricsNow?.key == host.song?.id
            ? songClock(dt, reported: host.position(), playing: playing, now: now) : songSec
        let song = lyricsNow.map { motionClock($0, raw: songRaw, dt: dt, playing: playing) } ?? songRaw
        let lyr = lyricsNow
        let songAt = song
        let shownAtlas = lyr != nil && atlasLyrics === lyr ? atlas : nil
        swap.step(dt, inReady: shownAtlas != nil && lyr != nil && lyr!.key == swap.inKey)
        let swapIn = lyr != nil && swap.entering(lyr!.key)
        let travel = (frame.winBottom - frame.winTop) * FocusLyricSwap.travel
        var ownLines: [FocusLineState] = []
        if let lyr, lyr.lineCount > 0 {
            ownLines = focusSeekLines(focusEntryLines(focusLineStates(lyr, lyr.metrics, frame, songAt, reducedMotion: reduced),
                                                      en, cover, inkFront: fronts[1], dir: frame.dir), ix.seek)
            // YOI-70: a hold-and-drag's preview (and a release's still frame) over the live lines
            ownLines = scrubOver(ownLines, lyr: lyr, frame: frame, songAt: songAt, dt: dt, now: now,
                                 stepDp: restRow + Float(FocusInkParams.gap))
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
        }
        // the song before, leaving: frozen at its last playhead, drifting up and dissolving
        var leavingLines: [FocusLineState] = []
        if let old = swap.old, swap.leaving {
            let lift = travel * Float(swap.dir) * swap.outLift()
            let alpha = swap.outAlpha()
            leavingLines = focusLineStates(old, old.metrics, frame, swap.oldSec, reducedMotion: reduced).map {
                var l = $0
                l.y -= lift
                l.yCenter -= lift
                l.entryOp *= alpha
                l.moving = true
                l.set = 1
                return l
            }
        }
        if lyr == nil || lyr!.lineCount == 0 {
            // no lines to scrub: a release with nowhere to land is dropped
            host.scrubReleased = nil
            scrubShown = 0
            scrubLines = []
            scrubHold = -1
            scrubLine = -1
        }
        let lines = leavingLines.isEmpty ? ownLines : focusSwapLines(ownLines, leavingLines, max: focusInkMaxLines)
        lastLines = ownLines
        perf.mark("E")
        // the lyric column (global): a tap there belongs to the lyrics (it stirs the ink; no seek)
        host.lyricArea = settledIn && (lyr?.lineCount ?? 0) > 0
            ? CGRect(x: origin.x + CGFloat(frame.lyricX - 12), y: origin.y + CGFloat(frame.winTop - 24),
                     width: CGFloat(frame.lyricWidth + 24), height: CGFloat(frame.winBottom - frame.winTop + 24))
            : nil
        if let lyr, !ownLines.isEmpty, let win0 = focusAtlasWindow(ownLines, lyr.lineCount) {
            let win = win0.lowerBound...min(lyr.lineCount - 1, win0.upperBound + 1)
            // the bold glyphs follow the line shown current (a scrub's preview, or the song's)
            let boldWin = focusBoldWindow(scrubLine >= 0 ? scrubLine : max(0, lyr.lineAt(songAt)), lyr.lineCount)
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
        let period = 1 / Double(lvl.poolHz)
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
                               glyphsFailed: atlasFailed, poolReady: poolReady, reduced: reduced)
        let ownsCover = ho.coverOwned > 0.5
        let ownsLyrics = drawNow && inkLyrics && !atlasFailed
        if host.ownsCover != ownsCover { host.ownsCover = ownsCover }
        if host.ownsLyrics != ownsLyrics { host.ownsLyrics = ownsLyrics }
        // the same through a track change's first texture of the next song
        let poolActive = ho.poolActive || (ho.drawing && host.poolActive)
        if host.poolActive != poolActive { host.poolActive = poolActive }

        // ---- pace: ≤ 60 Hz while something glides, the rung's quiet rate while only the pool moves ----
        let moving = change.on || (e > 1e-5 && e < 0.999) || poolIn < 1 || ix.active || ix.seek != nil
            || ix.reducedFade < 1 || abs(controlsK - cTarget) > 0.001
            || !likeT.isNaN || swap.leaving || swapIn || host.scrub != nil || scrubShown > 0
            || lines.contains { $0.entry > 0 || ($0.rel == 0 && $0.cur < 0.999) || ($0.rel == -2 && $0.soak < 0.5) }
        // a compositor that hands drawables back slowly (measured below) gets a frame every other vsync, so the
        // main thread never waits on it
        let gap = max(moving ? 0.0145 : 1 / Double(lvl.quietHz) - 0.002, drawableWait > 0.004 ? 1.0 / 30 - 0.002 : 0)
        let poolDue = now - lastPoolRequest >= period
        if now - lastDraw < gap && !(poolDue && !drawNow) {
            return StepOut(prepared: preparedNow)
        }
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
        hasher.combine(cover)
        hasher.combine(lines.count)
        hasher.combine(shownAtlas.map(ObjectIdentifier.init))
        hasher.combine(ObjectIdentifier(a))
        hasher.combine(dark)
        hasher.combine(frame.row1)
        hasher.combine(frame.winTop)
        hasher.combine(renderer.poolB.map { ObjectIdentifier($0.texture) })
        hasher.combine(level)
        hasher.combine(controlsK)
        hasher.combine(likeT)
        // YOI-70: the preview moves with the finger (the song's clock may stand still)
        hasher.combine(scrubShown)
        hasher.combine(host.scrub?.dy ?? .nan)
        hasher.combine(host.scrub?.cancel ?? false)
        let sig = hasher.finalize()
        if sig == lastSig && !poolDue { return StepOut(prepared: preparedNow) }

        let coverA = (change.on ? oldArt : a) ?? a
        let coverB = (change.on ? incoming : a) ?? a
        let input = FocusInkFrameInput(
            widthDp: wDp, heightDp: hDp, density: density, poolPx: poolPx, dark: dark,
            fieldTime: ft, spin: change.spin + (en.on && !reduced ? Double(en.spin) : 0), poolSeed: poolSeed!,
            shown: look, lingering: lingering, paletteSpread: change.paletteSpread, paletteSeed: paletteSeed,
            cover: cover, coverOn: coverA.cover != nil,
            coverSizeA: SIMD2(coverA.coverWidth, coverA.coverHeight),
            coverSizeB: SIMD2(coverB.coverWidth, coverB.coverHeight),
            edge: a.edge, coverTopLuminance: a.topLuminance, track: change, trackSeed: trackSeed,
            frame: frame, lines: shownAtlas == nil ? leavingLines : lines,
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
            focusCover: full,
            coverCorner: coverCorner,
            melt: melt,
            lyricsAlpha: 1,
            // the lines under the controls dim while they show — where the controls sit over the lyrics (not in two
            // columns, where they sit beside them)
            controlsShown: host.twoColumn ? 0 : controlsK,
            metricsOld: swap.old?.metrics ?? [],
            slotsOld: { [oldAtlas = swap.oldAtlas] in oldAtlas?.slot($0) },
            like: likeT.isNaN ? nil : SIMD4(likeX, likeY, Float(likeT), likeStill ? 1 : 0)
        )
        perf.mark("H")
        focusInkUniforms(input, into: &uniforms)
        if geo.spine != nil {
            // the big-cover column (review, 2026-12-07): a leaving line fades out fully before the window's top, as
            // the two-column window's lines do (Android round 7d), instead of tearing apart on the cover's foot
            let d = Float(view.contentScaleFactor)
            uniforms.comp.uLyrTop = SIMD4((frame.winTop - 52) * d, 44 * d, 0, 0)
        }
        let old = oldArt ?? a

        perf.mark("I")
        guard let cb = renderer.queue.makeCommandBuffer() else { return StepOut(prepared: preparedNow) }
        cb.label = "FocusInk"
        // the pool: a new texture when it is due and something in it changed (also at rest, to be ready)
        if poolDue && (!poolSame(uniforms.pool) || poolArtKey != a.coverKey) {
            // this song's first texture: the cross-fade starts from it
            let startOver = poolArtKey != a.coverKey
            poolArtKey = a.coverKey
            renderer.renderPool(cb, uniforms: uniforms.pool, impulses: uniforms.impulses, small: a.small(dark),
                                band: a.band(dark), smallB: old.small(dark), w: poolSize.0, h: poolSize.1, stamp: now,
                                startOver: startOver)
            perf.pool()
            lastPoolU = uniforms.pool
            lastPoolRequest = now
            if !drawNow {
                cb.commit()
                return StepOut(prepared: prepared(art))
            }
        }
        // never wait for a drawable on the main thread: with two frames still on their way (a compositor that is
        // behind), this tick only commits the pool and the next one draws
        let waitStart = CACurrentMediaTime()
        guard drawNow, sig != lastSig, framesInFlight < 2,
              let rp = view.currentRenderPassDescriptor, let drawable = view.currentDrawable else {
            cb.commit()
            perf.mark("end")
            return StepOut(prepared: preparedNow)
        }
        drawableWait += (CACurrentMediaTime() - waitStart - drawableWait) * 0.1
        framesInFlight += 1
        cb.addCompletedHandler { [weak self] _ in
            Task { @MainActor in self?.framesInFlight -= 1 }
        }
        lastSig = sig
        lastDraw = now
        rp.colorAttachments[0].loadAction = .clear
        rp.colorAttachments[0].clearColor = MTLClearColor(red: 0, green: 0, blue: 0, alpha: 0)
        if let enc = cb.makeRenderCommandEncoder(descriptor: rp) {
            enc.label = "FocusInk.composite"
            renderer.composite(enc, set: uniforms,
                               textures: .init(coverA: coverA.cover, coverB: coverB.cover,
                                               atlasR: shownAtlas?.regular, atlasB: shownAtlas?.bold,
                                               oldAtlasR: swap.oldAtlas?.regular, oldAtlasB: swap.oldAtlas?.bold),
                               targetPx: SIMD2(Float(drawable.texture.width), Float(drawable.texture.height)))
            enc.endEncoding()
        }
        cb.present(drawable)
        perf.draw(cb)
        cb.commit()
        perf.mark("end")
        return StepOut(prepared: preparedNow)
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
    }

    required init(coder: NSCoder) { fatalError() }
}

/// Focus v15's stage behind Now Playing's content (Android FocusInkStage). It prepares the song at rest and draws
/// nothing until focus; `dark` is the room's theme.
struct FocusInkStageView: UIViewRepresentable {
    var host: FocusInkHost
    var dark: Bool
    var reduceMotion: Bool

    final class Coordinator: NSObject, MTKViewDelegate {
        var engine: FocusInkEngine?

        func mtkView(_ view: MTKView, drawableSizeWillChange size: CGSize) {}

        func draw(in view: MTKView) {
            MainActor.assumeIsolated { engine?.frame(in: view) }
        }
    }

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> FocusInkMetalView {
        let renderer = FocusInkStageView.sharedRenderer
        let view = FocusInkMetalView(frame: .zero, device: renderer?.device)
        if let renderer {
            let engine = FocusInkEngine(renderer: renderer, host: host)
            engine.attach(view)
            context.coordinator.engine = engine
            view.delegate = context.coordinator
        } else {
            view.isPaused = true
        }
        view.layer.opacity = 0
        return view
    }

    func updateUIView(_ view: FocusInkMetalView, context: Context) {
        guard let engine = context.coordinator.engine else { return }
        if engine.dark != dark || engine.reduced != reduceMotion {
            engine.dark = dark
            engine.reduced = reduceMotion
        }
        engine.wake()
    }

    static func dismantleUIView(_ view: FocusInkMetalView, coordinator: Coordinator) {
        view.isPaused = true
        view.delegate = nil
        coordinator.engine?.host.wake = {}
        coordinator.engine = nil
    }

    /// One renderer (device, pipelines, tiles) for the app's life; nil where Metal can't build the shaders.
    @MainActor static let sharedRenderer: FocusInkRenderer? = FocusInkRenderer.make()
}
