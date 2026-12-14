import SwiftUI
import WidgetKit
import XCTest
@testable import Yoin

/// Renders every widget family into PNGs (the widget views are compiled into this target: project.yml,
/// WIDGET_RENDER_HARNESS) — Continue playing and Memories, Home Screen small / medium / large in light and dark,
/// StandBy, tinted mode, and Continue playing's Lock Screen circular / rectangular / inline. Runs only when the runner is given an
/// output folder (`TEST_RUNNER_WIDGET_RENDER_DIR=/path xcodebuild test …`); otherwise skipped.
///
/// What WidgetKit itself adds is drawn here the way the system draws it: the container (its corner and the
/// 16 pt content margins), the Lock Screen's monochrome, StandBy's black. Tinted mode is approximated: the
/// render in tinted mode's colours is turned monochrome and coloured with the tint, as the system's
/// compositor does (accent groups get the same tint here; on a device they are a brighter tint).
@MainActor
final class WidgetRenderTests: XCTestCase {
    private var outDir: URL!
    private var coversDir: URL?

    override func setUpWithError() throws {
        guard let dir = ProcessInfo.processInfo.environment["WIDGET_RENDER_DIR"], !dir.isEmpty else {
            throw XCTSkip("Set TEST_RUNNER_WIDGET_RENDER_DIR to render the widgets")
        }
        outDir = URL(fileURLWithPath: dir)
        try FileManager.default.createDirectory(at: outDir, withIntermediateDirectories: true)
        if let covers = ProcessInfo.processInfo.environment["WIDGET_RENDER_COVERS"], !covers.isEmpty {
            coversDir = URL(fileURLWithPath: covers)
        }
    }

    // MARK: Content

    private func cover(_ name: String, sample: Int) -> String {
        if let coversDir { return coversDir.appendingPathComponent("\(name)-256.webp").path }
        return "sample:\(sample)"
    }

    private func daysAgo(_ d: Double) -> Int64 { Int64(Date().addingTimeInterval(-d * 86_400).timeIntervalSince1970 * 1000) }

    private var recents: [WidgetSnapshot.Play] {
        [
            .init(entity: .album, provider: "subsonic", id: "weyes", title: "Titanic Rising", subtitle: "Weyes Blood",
                  cover: cover("weyes", sample: 0), spotify: false),
            .init(entity: .album, provider: "subsonic", id: "clairo", title: "Charm", subtitle: "Clairo",
                  cover: cover("clairo", sample: 1), spotify: false),
            .init(entity: .playlist, provider: "subsonic", id: "hannah", title: "夜里慢慢听", subtitle: "你的歌单 · 32 首",
                  cover: cover("hannah", sample: 2), spotify: false),
            .init(entity: .album, provider: "subsonic", id: "cocteau", title: "Heaven or Las Vegas", subtitle: "Cocteau Twins",
                  cover: cover("cocteau", sample: 3), spotify: false),
            .init(entity: .album, provider: "subsonic", id: "soda", title: "夏 / 狂熱", subtitle: "苏打绿",
                  cover: cover("soda", sample: 4), spotify: false),
        ]
    }

    private var zh: Bool { Bundle.main.preferredLocalizations.first?.hasPrefix("zh") ?? false }

    /// A memory with the app's ScoreEmblem drawn for it, light and dark (WidgetPublisher.emblemPNG), as the app writes it.
    private func memory(_ provider: String, _ id: String, _ album: String, _ artist: String, sample: Int, score: Double?,
                        days: Double, title: String, excerpts: [String], rated: [Bool],
                        _ p: WidgetSnapshot.Palette) -> WidgetSnapshot.Memory {
        let spotify = provider == "spotify"
        var m = WidgetSnapshot.Memory(provider: provider, albumId: id, albumName: album, artist: artist,
                                      cover: cover(id, sample: sample), spotify: spotify, score: score,
                                      lastHeardAt: daysAgo(days), title: title, excerpts: excerpts, palette: p)
        let palette = CoverPalette(a: Color(argb: p.base), b: Color(argb: p.accent), c: Color(argb: p.deep))
        let emblem = WidgetPublisher.Emblem(score: score, kind: score == nil ? .unrated : .album, rated: rated,
                                            onCover: !spotify)
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("widget-emblems", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        for dark in [false, true] {
            let url = dir.appendingPathComponent(WidgetPublisher.emblemName(emblem, palette: palette, dark: dark))
            if let data = WidgetPublisher.emblemPNG(emblem, palette: palette, dark: dark) {
                try? data.write(to: url)
                if dark { m.emblemDark = url.path } else { m.emblem = url.path }
            }
        }
        return m
    }

    private var memories: [WidgetSnapshot.Memory] {
        let r10 = [true, true, false, true, true, true, false, true, true, true]
        return [
            memory("subsonic", "weyes", "Titanic Rising", "Weyes Blood", sample: 0, score: 8.6, days: 95,
                   title: zh ? "八月的每个夜晚" : "Every night in August",
                   excerpts: zh ? ["一张关于末日的专辑，却温柔得像一场很长的拥抱。我每年八月都会重听。", "一张关于末日的专辑，却温柔得像一场很长的拥抱。"]
                       : ["A record about the end of the world that holds you like a long embrace. I come back every August.",
                          "A record about the end of the world that holds you like a long embrace."],
                   rated: r10, .init(base: 0xFF2B_4974, accent: 0xFFB9_C7DC, deep: 0xFF10_1C2D, soft: 0xFFD5_DBE4)),
            memory("applemusic", "cocteau", "Heaven or Las Vegas", "Cocteau Twins", sample: 3, score: 9.2, days: 5,
                   title: zh ? "雾里说话的人" : "Someone talking in the fog",
                   excerpts: zh ? ["吉他像一层雾，人声在雾里说话。"] : ["The guitars are a fog, and the voice talks inside it."],
                   rated: Array(repeating: true, count: 10),
                   .init(base: 0xFFE1_3E28, accent: 0xFFF3_B5AC, deep: 0xFF55_150D, soft: 0xFFF9_D8D4)),
            memory("spotify", "clairo", "Charm", "Clairo", sample: 1, score: 8.1, days: 0,
                   title: zh ? "周日下午，窗帘拉开一半" : "Sunday afternoon, curtains half open",
                   excerpts: zh ? ["整张唱片就是白天的《Titanic Rising》。"] : ["The whole record is Titanic Rising by daylight."],
                   rated: [true, true, true, false, true, true, true, true, false, true, true],
                   .init(base: 0xFF88_663F, accent: 0xFFDC_C9B2, deep: 0xFF30_220F, soft: 0xFFEB_E2D7)),
            memory("subsonic", "soda", "夏 / 狂熱", "苏打绿", sample: 4, score: 7.8, days: 400,
                   title: zh ? "那年夏天的最后一场雨" : "The last rain of that summer",
                   excerpts: zh ? ["他夏了夏天，我们也是。"] : ["He summered the summer, and so did we."],
                   rated: Array(repeating: true, count: 12) + [false],
                   .init(base: 0xFF9F_5350, accent: 0xFFE4_C2C0, deep: 0xFF3B_1C1B, soft: 0xFFF0_DEDD)),
            memory("subsonic", "illit", "Low Tide", "Ines Varga", sample: 2, score: nil, days: 60,
                   title: "Low Tide", excerpts: [], rated: Array(repeating: false, count: 8),
                   .init(base: 0xFF5E_8C6A, accent: 0xFFEA_D9A0, deep: 0xFF23_372B, soft: 0xFFE0_EAE2)),
        ]
    }

    private var resume: WidgetSnapshot.Resume {
        .init(entity: .album, provider: "subsonic", id: "weyes", title: "Titanic Rising", subtitle: "Weyes Blood",
              cover: cover("weyes", sample: 0), spotify: false, trackId: "t2", trackTitle: "Andromeda", positionSec: 74,
              trackIndex: 1, durationSec: 342)
    }

    private func snapshot(playing: Bool?) -> WidgetSnapshot {
        var s = WidgetSnapshot(account: "p1", play: recents, memories: memories, neutral: .fallback, resume: resume,
                               memoryTimeline: [2, 1, 4, 0, 3])
        if let playing {
            s.nowPlaying = .init(title: "Andromeda", album: "Titanic Rising", artist: "Weyes Blood",
                                 cover: cover("weyes", sample: 0), isPlaying: playing, spotify: false, canSkip: true)
        }
        return s
    }

    // MARK: Sheet

    private enum Kind: String { case jump, memories }
    private enum Look: String { case light, dark, tinted, standby, lock }

    private func size(_ f: WidgetFamily) -> CGSize {
        switch f {
        case .systemSmall: CGSize(width: 170, height: 170)
        case .systemMedium: CGSize(width: 364, height: 170)
        case .systemLarge: CGSize(width: 364, height: 382)
        case .accessoryCircular: CGSize(width: 72, height: 72)
        case .accessoryRectangular: CGSize(width: 172, height: 76)
        default: CGSize(width: 300, height: 26)
        }
    }

    private func background(_ kind: Kind, _ entry: SnapshotEntry, dark: Bool) -> Color {
        if kind == .jump { return dark ? Color(white: 0.11) : .white }
        guard let ms = entry.snapshot?.memories, !ms.isEmpty else { return dark ? Color(white: 0.11) : .white }
        return MemoryInk(ms[entry.memoryIndex].palette, dark: dark).bg
    }

    @ViewBuilder
    private func widget(_ kind: Kind, _ entry: SnapshotEntry, _ f: WidgetFamily) -> some View {
        switch kind {
        case .jump: ContinuePlayingWidgetView(entry: entry, familyOverride: f)
        case .memories: MemoriesWidgetView(entry: entry, familyOverride: f)
        }
    }

    /// One widget as the system would place it.
    private func tile(_ kind: Kind, _ entry: SnapshotEntry, _ f: WidgetFamily, _ look: Look) -> some View {
        let s = size(f)
        let accessory = [.accessoryCircular, .accessoryRectangular, .accessoryInline].contains(f)
        let dark = look != .light
        let mode: WidgetLook.Mode = accessory || look == .lock ? .vibrant : look == .tinted ? .accented : .fullColor
        let hasBackground = !(look == .standby || look == .tinted || accessory)
        let renderingMode: WidgetRenderingMode = mode == .vibrant ? .vibrant : mode == .accented ? .accented : .fullColor
        return widget(kind, entry, f)
            .environment(\.widgetLookOverride, WidgetLook(mode: mode, hasBackground: hasBackground))
            .environment(\.widgetRenderingMode, renderingMode)
            .environment(\.colorScheme, dark ? .dark : .light)
            .foregroundStyle(accessory ? Color.white : Color.primary)
            .padding(accessory ? 0 : 16)
            .frame(width: s.width, height: s.height)
            .background {
                if accessory {
                    if f == .accessoryCircular { Circle().fill(.white.opacity(0.18)) }
                } else if look == .tinted {
                    RoundedRectangle(cornerRadius: 26, style: .continuous).fill(Color(white: 0.16))
                } else if look != .standby {
                    RoundedRectangle(cornerRadius: 26, style: .continuous).fill(background(kind, entry, dark: dark))
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: accessory ? 0 : 26, style: .continuous))
    }

    @discardableResult
    private func render(_ view: some View, name: String, tint: UIColor? = nil, monochrome: Bool = false,
                        canvas: Color) throws -> UIImage {
        let renderer = ImageRenderer(content: view)
        renderer.scale = 3
        guard var image = renderer.uiImage else { throw XCTSkip("render failed: \(name)") }
        if let tint { image = colorize(image, tint: tint) } else if monochrome { image = colorize(image, tint: .white) }
        // Onto the wallpaper / StandBy black / Lock Screen.
        let framed = ZStack {
            canvas
            Image(uiImage: image).resizable().frame(width: image.size.width, height: image.size.height)
        }
        .frame(width: image.size.width + 24, height: image.size.height + 24)
        let out = ImageRenderer(content: framed)
        out.scale = 3
        let final = out.uiImage ?? image
        try final.pngData()?.write(to: outDir.appendingPathComponent("\(name).png"))
        return final
    }

    /// Tinted / Lock Screen: luminance kept as alpha, coloured with [tint] (the system's monochrome pass).
    private func colorize(_ image: UIImage, tint: UIColor) -> UIImage {
        guard let ci = CIImage(image: image) else { return image }
        let mono = ci.applyingFilter("CIColorControls", parameters: [kCIInputSaturationKey: 0])
        let colored = mono.applyingFilter("CIColorMonochrome", parameters: [
            kCIInputColorKey: CIColor(color: tint), kCIInputIntensityKey: 1,
        ])
        let ctx = CIContext()
        guard let cg = ctx.createCGImage(colored, from: ci.extent) else { return image }
        return UIImage(cgImage: cg, scale: image.scale, orientation: .up)
    }

    func test_should_render_every_family_when_asked() throws {
        var fromPlaylist = snapshot(playing: nil)
        fromPlaylist.resume = .init(entity: .playlist, provider: "subsonic", id: "hannah", title: "夜里慢慢听",
                                    subtitle: "你的歌单", cover: cover("hannah", sample: 2), spotify: false, trackId: "t5",
                                    trackTitle: "GRWM (Get Ready With Me)", positionSec: 30, trackAlbum: "MAMIHLAPINATAPAI",
                                    trackAlbumCover: cover("illit", sample: 3))
        let states: [(String, WidgetSnapshot)] = [("resume", snapshot(playing: nil)), ("playing", snapshot(playing: true)),
                                                  ("paused", snapshot(playing: false)), ("playlist", fromPlaylist)]
        let home: [WidgetFamily] = [.systemSmall, .systemMedium, .systemLarge]
        let lock: [WidgetFamily] = [.accessoryCircular, .accessoryRectangular, .accessoryInline]
        func name(_ f: WidgetFamily) -> String {
            switch f {
            case .systemSmall: "small"
            case .systemMedium: "medium"
            case .systemLarge: "large"
            case .accessoryCircular: "circular"
            case .accessoryRectangular: "rectangular"
            default: "inline"
            }
        }
        let wallpaperLight = Color(red: 0.78, green: 0.80, blue: 0.86)
        let wallpaperDark = Color(red: 0.10, green: 0.11, blue: 0.16)
        for (state, s) in states {
            let entry = SnapshotEntry(date: .now, snapshot: s, memoryOffset: WidgetMemoryPick.offset(
                showing: 0, count: s.memories.count, day: WidgetMemoryPick.day(.now)))
            for f in home {
                try render(tile(.jump, entry, f, .light), name: "jump-\(state)-\(name(f))-light", canvas: wallpaperLight)
                try render(tile(.jump, entry, f, .dark), name: "jump-\(state)-\(name(f))-dark", canvas: wallpaperDark)
                try render(tile(.jump, entry, f, .tinted), name: "jump-\(state)-\(name(f))-tinted",
                           tint: UIColor(red: 0.98, green: 0.80, blue: 0.55, alpha: 1), canvas: Color(red: 0.2, green: 0.15, blue: 0.1))
            }
            try render(tile(.jump, entry, .systemSmall, .standby), name: "jump-\(state)-small-standby", canvas: .black)
            for f in lock {
                try render(tile(.jump, entry, f, .lock), name: "jump-\(state)-\(name(f))-lock", monochrome: true,
                           canvas: Color(red: 0.22, green: 0.28, blue: 0.42))
            }
        }
        // Memories: a rated one with a two-sentence excerpt, an Apple Music one, a Spotify one (nothing on its
        // cover), and an unrated one with no excerpt.
        let s = snapshot(playing: nil)
        for i in [0, 1, 2, 4] {
            let entry = SnapshotEntry(date: .now, snapshot: s, memoryOffset: WidgetMemoryPick.offset(
                showing: i, count: s.memories.count, day: WidgetMemoryPick.day(.now)))
            for f in home {
                try render(tile(.memories, entry, f, .light), name: "memories-\(i)-\(name(f))-light", canvas: wallpaperLight)
                try render(tile(.memories, entry, f, .dark), name: "memories-\(i)-\(name(f))-dark", canvas: wallpaperDark)
                try render(tile(.memories, entry, f, .tinted), name: "memories-\(i)-\(name(f))-tinted",
                           tint: UIColor(red: 0.98, green: 0.80, blue: 0.55, alpha: 1), canvas: Color(red: 0.2, green: 0.15, blue: 0.1))
            }
            try render(tile(.memories, entry, .systemSmall, .standby), name: "memories-\(i)-small-standby", canvas: .black)
        }
        // The gallery: sample content (before Yoin wrote anything) and the empty widgets.
        let sample = SnapshotEntry(date: .now, snapshot: WidgetSample.snapshot, isSample: true)
        let empty = SnapshotEntry(date: .now, snapshot: nil)
        for f in home {
            try render(tile(.jump, sample, f, .light), name: "gallery-jump-\(name(f))", canvas: wallpaperLight)
            try render(tile(.memories, sample, f, .light), name: "gallery-memories-\(name(f))", canvas: wallpaperLight)
        }
        try render(tile(.jump, empty, .systemSmall, .light), name: "empty-jump-small", canvas: wallpaperLight)
        try render(tile(.memories, empty, .systemSmall, .dark), name: "empty-memories-small-dark", canvas: wallpaperDark)
    }
}
