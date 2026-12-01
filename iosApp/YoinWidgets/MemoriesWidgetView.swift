import SwiftUI
import WidgetKit
#if WIDGET_RENDER_HARNESS
@testable import Yoin
#endif

/// Memories (Android MemoryWidget as shipped in 0.6.4, the owner's 11-29 rules): one album memory a day from a
/// fixed order, Shuffle (换一张) moving this size's offset without opening Yoin, a tap opening Memories on it.
/// Small = Android 2×2, kept as it was with the ScoreEmblem in place of the Cookie12 badge; Medium = Android 4×2,
/// one memory in the album's own colour, the excerpt's last line on the cover's foot; Large = Android 4×4, the
/// memory and a timeline of the most recently heard. The ScoreEmblem is the app's own, drawn by the app as an
/// image (WidgetPublisher.emblemPNG). Nothing is drawn over a Spotify cover: the emblem moves beside it.
/// Excerpts are whole sentences: each size shows the first candidate that fits, never an ellipsis. No Lock
/// Screen sizes (Android's 4×1 / 2×1 are gone).
struct MemoriesWidgetView: View {
    var entry: SnapshotEntry
    /// A render harness's size (WidgetKit's family can't be set from outside); nil reads the system's.
    var familyOverride: WidgetFamily? = nil
    @Environment(\.widgetFamily) private var systemFamily
    private var family: WidgetFamily { familyOverride ?? systemFamily }
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        WidgetLookReader { look in
            if let snapshot = entry.snapshot, !snapshot.memories.isEmpty {
                let memories = snapshot.memories
                let i = min(entry.memoryIndex, memories.count - 1)
                let m = memories[i]
                let ink = MemoryInk(m.palette, dark: scheme == .dark, look: look)
                Group {
                    switch family {
                    case .systemMedium: MemoryMedium(memory: m, now: entry.date, ink: ink)
                    case .systemLarge:
                        MemoryLarge(memories: memories, timeline: snapshot.memoryTimeline.filter(memories.indices.contains),
                                    index: i, now: entry.date, ink: ink)
                    default: MemoryAnchor(item: m, lastHeard: WidgetCopy.lastHeard(m.lastHeardAt, now: entry.date), tones: ink)
                    }
                }
                .widgetURL(WidgetLink.memory(provider: m.provider, albumId: m.albumId).url)
                .containerBackground(for: .widget) { ink.bg }
            } else {
                WidgetEmptyView(text: "No memories yet", symbol: "sparkles.rectangle.stack")
                .widgetURL(WidgetLink.app.url)
                .containerBackground(for: .widget) { Color(.systemBackground) }
            }
        }
    }
}

/// One memory's colours (the album's own, Android WidgetPalette): a pale wash of it in light, its deep tone
/// in dark; ink from the same hue. Without the container (StandBy, tinted, clear) ink reads on black.
struct MemoryInk {
    var bg: Color, ink: Color, sub: Color, chip: Color, chipInk: Color
    /// The small widget's Cookie12 badge and its ink (as before the redesign).
    var badge: Color, deep: Color

    init(_ p: WidgetSnapshot.Palette, dark: Bool, look: WidgetLook = WidgetLook()) {
        bg = dark ? Self.blend(p.deep, 0xFF00_0000, 0.38) : Color(argb: p.soft)
        badge = Color(argb: p.accent)
        deep = Color(argb: p.deep)
        if !look.hasBackground || look.mode != .fullColor {
            ink = .white
            sub = .white.opacity(0.7)
            chip = .white.opacity(0.2)
            chipInk = .white
        } else {
            ink = dark ? Color(argb: p.soft) : Self.blend(p.deep, 0xFF00_0000, 0.2)
            sub = ink.opacity(0.68)
            chip = dark ? Color(argb: p.accent).opacity(0.85) : Color(argb: p.accent)
            chipInk = Color(argb: p.deep)
        }
    }

    static func blend(_ a: UInt32, _ b: UInt32, _ t: Double) -> Color {
        func ch(_ v: UInt32, _ s: UInt32) -> Double { Double((v >> s) & 0xFF) }
        func mix(_ s: UInt32) -> UInt32 { UInt32(ch(a, s) * (1 - t) + ch(b, s) * t) }
        return Color(argb: 0xFF00_0000 | mix(16) << 16 | mix(8) << 8 | mix(0))
    }
}

private extension WidgetSnapshot.Memory {
    var shownTitle: String { title ?? albumName }
    var scoreText: String { score.map(WidgetCopy.score) ?? "—" }
    var albumLine: String { [albumName, artist].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · ") }
    func heard(_ now: Date) -> String? { WidgetCopy.lastHeard(lastHeardAt, now: now) }
}

/// The memory's title, in the serif the app's titles use (New York).
@MainActor
private func memoryTitle(_ text: String, size: CGFloat, lines: Int, ink: MemoryInk) -> some View {
    Text(text)
        .font(.system(size: size, weight: .semibold, design: .serif))
        .foregroundStyle(ink.ink)
        .lineLimit(lines)
        .lineSpacing(1)
        .widgetAccentable()
}

private struct ShuffleKey: View {
    var size: CGFloat
    var ink: MemoryInk
    var widgetSize: String

    var body: some View {
        WidgetKey(intent: ShuffleMemoryIntent(size: widgetSize), symbol: "arrow.triangle.2.circlepath", size: size,
                  prominent: false, label: Text("Show Another"), tint: ink.chip, ink: ink.chipInk)
    }
}

/// The memory's ScoreEmblem (the app's, as the image it drew for this theme); a plain disc with the score
/// when there is no image (the gallery's sample).
struct MemoryEmblem: View {
    var memory: WidgetSnapshot.Memory
    var size: CGFloat
    var ink: MemoryInk
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        Group {
            if let image = Self.image(scheme == .dark ? memory.emblemDark ?? memory.emblem : memory.emblem) {
                Image(uiImage: image)
                    .resizable()
                    .widgetAccentedRenderingMode(.accentedDesaturated)
                    .scaledToFit()
            } else {
                ZStack {
                    Circle().fill(ink.badge).widgetAccentable()
                    Circle().strokeBorder(ink.deep.opacity(0.35), lineWidth: max(1, size * 0.03)).padding(size * 0.08)
                    Text(memory.score.map(WidgetCopy.score) ?? "—")
                        .font(.system(size: size * 0.3, weight: .bold, design: .rounded))
                        .foregroundStyle(ink.deep)
                }
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }

    static func image(_ file: String?) -> UIImage? {
        guard let file else { return nil }
        let url = file.hasPrefix("/") ? URL(fileURLWithPath: file) : WidgetStore.cover(file)
        return url.flatMap { UIImage(contentsOfFile: $0.path) }
    }
}

/// The excerpt: the first candidate that fits the space it is given, whole; nothing when none does.
private struct MemoryExcerpt: View {
    var candidates: [String]
    var font: Font
    var color: Color

    var body: some View {
        ViewThatFits(in: .vertical) {
            ForEach(Array(candidates.prefix(4).enumerated()), id: \.offset) { _, text in
                Text(text)
                    .font(font)
                    .foregroundStyle(color)
                    .lineSpacing(1)
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            Color.clear.frame(height: 0)
        }
    }
}

/// Small (Android 2×2): kept as it was before the redesign (owner 11-29: 「memories 2×2 想了想暂时还是按照现在的吧」)
/// with the ScoreEmblem for the Cookie12 badge (Android MemoryAnchorLayout, in its 184-unit grid): the cover 120 at
/// the bottom left, the emblem 110 at the top right biting its corner; on a Spotify cover both smaller and apart
/// (cover 112, emblem 68). Now on the day's memory, inside the system margins.
private struct MemoryAnchor: View {
    var item: WidgetSnapshot.Memory
    var lastHeard: String?
    var tones: MemoryInk

    var body: some View {
        GeometryReader { geo in
            let s = min(geo.size.width, geo.size.height)
            let u = s / 184
            let cover: (size: CGFloat, y: CGFloat) = item.spotify ? (112 * u, 72 * u) : (120 * u, 64 * u)
            let emblem: (size: CGFloat, x: CGFloat) = item.spotify ? (68 * u, 116 * u) : (110 * u, 74 * u)
            ZStack(alignment: .topLeading) {
                WidgetCover(file: item.cover, size: cover.size, placeholder: tones.badge)
                    .offset(y: cover.y)
                MemoryEmblem(memory: item, size: emblem.size, ink: tones)
                    .offset(x: emblem.x)
            }
            .frame(width: s, height: s, alignment: .topLeading)
            .frame(width: geo.size.width, height: geo.size.height)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text([item.score.map(WidgetCopy.score), lastHeard, item.title ?? item.albumName]
            .compactMap { $0 }.joined(separator: ", ")))
    }
}

/// "Heard 5 Days Ago" / "Heard today".
private func heardLine(_ m: WidgetSnapshot.Memory, _ now: Date) -> Text? {
    guard let heard = m.heard(now) else { return nil }
    return Text("Heard \(heard)")
}

/// Medium (Android 4×2): one memory beside its cover, the emblem on the cover's corner (beside it in the heard
/// line for Spotify artwork), Shuffle on top, and the excerpt's last line on the cover's foot (owner 11-29:
/// 「和专辑下面对齐」).
private struct MemoryMedium: View {
    var memory: WidgetSnapshot.Memory
    var now: Date
    var ink: MemoryInk

    private let cover: CGFloat = 132

    var body: some View {
        HStack(alignment: .top, spacing: 18) {
            ZStack(alignment: .bottomTrailing) {
                WidgetCover(file: memory.cover, size: cover, placeholder: ink.chip)
                if !memory.spotify {
                    MemoryEmblem(memory: memory, size: 48, ink: ink).offset(x: 12, y: 8)
                }
            }
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 6) {
                    heardLine(memory, now)?.font(.caption2.weight(.semibold)).foregroundStyle(ink.sub).lineLimit(1)
                    if memory.spotify { MemoryEmblem(memory: memory, size: 26, ink: ink) }
                    Spacer(minLength: 0)
                    ShuffleKey(size: 26, ink: ink, widgetSize: "medium")
                }
                memoryTitle(memory.shownTitle, size: 17, lines: 2, ink: ink).padding(.top, 2)
                Text(memory.albumLine).font(.caption).foregroundStyle(ink.sub).lineLimit(1).padding(.top, 2)
                MemoryExcerpt(candidates: memory.excerpts, font: .footnote, color: ink.ink.opacity(0.9))
                    .frame(maxHeight: .infinity, alignment: .bottomLeading)
                    .padding(.top, 4)
            }
            .frame(maxWidth: .infinity, alignment: .topLeading)
            .frame(height: cover)
        }
        .frame(maxHeight: .infinity, alignment: .center)
    }
}

/// Large (Android 4×4): the memory — cover and emblem (in the heard line beside a Spotify cover), how long ago, its title and
/// album, Shuffle — the excerpt under it, and a timeline of the most recently heard; a cover there shows that
/// memory in this widget.
private struct MemoryLarge: View {
    var memories: [WidgetSnapshot.Memory]
    var timeline: [Int]
    var index: Int
    var now: Date
    var ink: MemoryInk

    private let cover: CGFloat = 148

    var body: some View {
        let m = memories[index]
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .top, spacing: 16) {
                ZStack(alignment: .bottomTrailing) {
                    WidgetCover(file: m.cover, size: cover, placeholder: ink.chip)
                    if !m.spotify { MemoryEmblem(memory: m, size: 56, ink: ink).offset(x: 14, y: 10) }
                }
                VStack(alignment: .leading, spacing: 0) {
                    HStack(alignment: .center, spacing: 6) {
                        heardLine(m, now)?.font(.caption.weight(.semibold)).foregroundStyle(ink.sub).lineLimit(1)
                        // Beside a Spotify cover, never on it.
                        if m.spotify { MemoryEmblem(memory: m, size: 30, ink: ink) }
                        Spacer(minLength: 0)
                        ShuffleKey(size: 30, ink: ink, widgetSize: "large")
                    }
                    memoryTitle(m.shownTitle, size: 21, lines: 3, ink: ink).padding(.top, 2)
                    Text(m.albumLine).font(.footnote).foregroundStyle(ink.sub).lineLimit(2).padding(.top, 3)
                    Spacer(minLength: 0)
                }
                .frame(height: cover)
            }
            MemoryExcerpt(candidates: m.excerpts, font: .subheadline, color: ink.ink.opacity(0.9))
                .frame(maxHeight: .infinity, alignment: .topLeading)
                .padding(.top, 18)
            if timeline.count > 1 {
                HStack(alignment: .top, spacing: 0) {
                    ForEach(Array(timeline.enumerated()), id: \.offset) { n, i in
                        if n > 0 { Spacer(minLength: 4) }
                        let it = memories[i]
                        Button(intent: ShowMemoryIntent(index: i, count: memories.count, size: "large")) {
                            VStack(spacing: 4) {
                                WidgetCover(file: it.cover, size: 40, radius: 5, placeholder: ink.chip)
                                    .opacity(i == index ? 1 : 0.62)
                                    .overlay {
                                        if i == index {
                                            RoundedRectangle(cornerRadius: 8, style: .continuous)
                                                .stroke(ink.ink, lineWidth: 2)
                                                .padding(-3)
                                                .widgetAccentable()
                                        }
                                    }
                                Text(WidgetCopy.lastHeard(it.lastHeardAt, now: now) ?? " ")
                                    .font(.system(size: 9, weight: i == index ? .bold : .medium))
                                    .foregroundStyle(i == index ? ink.ink : ink.sub)
                                    .multilineTextAlignment(.center)
                                    .lineLimit(2)
                                    .minimumScaleFactor(0.8)
                                    .frame(width: 46)
                            }
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(it.title ?? it.albumName)
                    }
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}
