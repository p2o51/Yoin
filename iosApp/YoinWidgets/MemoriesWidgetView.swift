import SwiftUI
import WidgetKit
#if WIDGET_RENDER_HARNESS
@testable import Yoin
#endif

/// Memories (Android MemoryWidget, the 11-23 redesign with the owner's 11-29 rules): one album memory a day.
/// Small = Android 2×2, kept as it was (the Cookie12 badge over the cover's corner, never over Spotify artwork);
/// Medium = Android 4×2, one memory in the album's own colour — its title (yours, else Yoin's), the score, how
/// long ago, the album, and an excerpt (whole sentences only) level with the cover's foot; Large = Android 4×4,
/// the memory and the others to pick from. Shuffle (换一张) shows another without opening Yoin; a tap opens
/// Memories on it. No Lock Screen sizes (Android's 4×1 / 2×1 are gone).
struct MemoriesWidgetView: View {
    var entry: SnapshotEntry
    /// A render harness's size (WidgetKit's family can't be set from outside); nil reads the system's.
    var familyOverride: WidgetFamily? = nil
    @Environment(\.widgetFamily) private var systemFamily
    private var family: WidgetFamily { familyOverride ?? systemFamily }
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        WidgetLookReader { look in
            if let memories = entry.snapshot?.memories, !memories.isEmpty {
                let i = entry.memoryIndex
                let m = memories[i]
                let ink = MemoryInk(m.palette, dark: scheme == .dark, look: look)
                Group {
                    switch family {
                    case .systemMedium: MemoryMedium(memory: m, now: entry.date, ink: ink)
                    case .systemLarge: MemoryLarge(memories: memories, index: i, now: entry.date, ink: ink)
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

    var body: some View {
        WidgetKey(intent: ShuffleMemoryIntent(), symbol: "arrow.triangle.2.circlepath", size: size, prominent: false,
                  label: Text("Show Another"), tint: ink.chip, ink: ink.chipInk)
    }
}


/// Small (Android 2×2): kept as it was before the redesign (owner 11-29: 「memories 2×2 想了想暂时还是按照现在的吧」)
/// — a big cover at the bottom left, the Cookie12 badge at the top right, over the cover's corner, or (Spotify
/// artwork) clear of it, the cover a little smaller; now on the day's memory, and with system margins.
private struct MemoryAnchor: View {
    var item: WidgetSnapshot.Memory
    var lastHeard: String?
    var tones: MemoryInk

    var body: some View {
        GeometryReader { geo in
            let s = min(geo.size.width, geo.size.height)
            let u = s / 184
            let cover: (size: CGFloat, y: CGFloat) = item.spotify ? (108 * u, 76 * u) : (120 * u, 64 * u)
            let badge: (size: CGFloat, x: CGFloat) = item.spotify ? (76 * u, 108 * u) : (110 * u, 74 * u)
            ZStack(alignment: .topLeading) {
                WidgetCover(file: item.cover, size: cover.size, placeholder: tones.badge)
                    .offset(y: cover.y)
                ScoreBadge(item: item, lastHeard: lastHeard, tones: tones, size: badge.size, u: u)
                    .offset(x: badge.x)
            }
            .frame(width: s, height: s, alignment: .topLeading)
            .frame(width: geo.size.width, height: geo.size.height)
        }
        .widgetURL(WidgetLink.memory(provider: item.provider, albumId: item.albumId).url)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text([item.score.map(WidgetCopy.score), lastHeard, item.title ?? item.albumName]
            .compactMap { $0 }.joined(separator: ", ")))
    }
}

/// The Cookie12 badge: the score in the middle (else when you heard it), and around the edge when you
/// heard it and the memory's title, in small capitals (Android cookieBadge).
private struct ScoreBadge: View {
    var item: WidgetSnapshot.Memory
    var lastHeard: String?
    var tones: MemoryInk
    var size: CGFloat
    var u: CGFloat

    var body: some View {
        let title = item.title ?? item.albumName
        let ring = ([item.score != nil ? lastHeard : nil, title].compactMap { $0 })
            .joined(separator: "  •  ").uppercased() + "  •  "
        ZStack {
            WidgetCookie().fill(tones.badge).widgetAccentable()
            if let score = item.score {
                Text(WidgetCopy.score(score))
                    .font(.system(size: 30 * u * size / (110 * u), weight: .bold))
                    .foregroundStyle(tones.deep)
            } else {
                Text((lastHeard ?? "").uppercased())
                    .font(.system(size: 12 * u, weight: .bold))
                    .multilineTextAlignment(.center)
                    .foregroundStyle(tones.deep)
                    .frame(width: size * 0.5)
            }
            // The ring needs room: a small (Spotify) badge keeps the middle only.
            if size >= 90 * u {
                RingText(text: ring, radius: size * 0.37, fontSize: 8 * u, color: tones.deep)
            }
        }
        .frame(width: size, height: size)
    }
}

/// Characters around a circle, clockwise from the top, as many as fit once round.
private struct RingText: View {
    var text: String
    var radius: CGFloat
    var fontSize: CGFloat
    var color: Color

    var body: some View {
        let chars = Array(text)
        let widths = chars.map { c -> CGFloat in
            c.unicodeScalars.contains { $0.value >= 0x2E80 } ? fontSize * 1.05 : (c == " " ? fontSize * 0.32 : fontSize * 0.66)
        }
        let full = 2 * CGFloat.pi * radius
        var shown: [(Character, CGFloat)] = []
        var at: CGFloat = 0
        for (c, w) in zip(chars, widths) where at + w <= full {
            shown.append((c, at + w / 2))
            at += w
        }
        return ZStack {
            ForEach(Array(shown.enumerated()), id: \.offset) { _, g in
                let angle = Double(g.1 / radius)
                Text(String(g.0))
                    .font(.system(size: fontSize, weight: .semibold))
                    .foregroundStyle(color)
                    .offset(y: -radius)
                    .rotationEffect(.radians(angle))
            }
        }
    }
}

/// Cookie12Sided (the app's CookieShape).
struct WidgetCookie: Shape {
    var lobes = 12
    var depth: CGFloat = 0.075

    func path(in rect: CGRect) -> Path {
        let c = CGPoint(x: rect.midX, y: rect.midY)
        let radius = min(rect.width, rect.height) / 2
        var path = Path()
        for i in 0...360 {
            let t = Double(i) / 360 * 2 * .pi
            let r = radius * (1 - depth / 2 + depth / 2 * CGFloat(cos(Double(lobes) * t)))
            let p = CGPoint(x: c.x + r * CGFloat(cos(t - .pi / 2)), y: c.y + r * CGFloat(sin(t - .pi / 2)))
            if i == 0 { path.move(to: p) } else { path.addLine(to: p) }
        }
        path.closeSubpath()
        return path
    }
}

/// Medium (Android 4×2): one memory beside its cover; the excerpt sits on the cover's foot (owner 11-29:
/// 「和专辑下面对齐」), the score and Shuffle on top.
private struct MemoryMedium: View {
    var memory: WidgetSnapshot.Memory
    var now: Date
    var ink: MemoryInk

    private let cover: CGFloat = 138

    var body: some View {
        HStack(alignment: .top, spacing: 16) {
            WidgetCover(file: memory.cover, size: cover, placeholder: ink.chip)
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 6) {
                    Text(memory.score.map(WidgetCopy.score) ?? String(localized: "Unrated"))
                        .font(.system(size: 13, weight: .bold, design: .rounded))
                        .monospacedDigit()
                        .foregroundStyle(ink.chipInk)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 3)
                        .background(ink.chip, in: Capsule())
                        .widgetAccentable()
                    if let heard = memory.heard(now) {
                        Text("Heard \(heard)").font(.caption2.weight(.semibold)).foregroundStyle(ink.sub).lineLimit(1)
                    }
                    Spacer(minLength: 0)
                    ShuffleKey(size: 28, ink: ink)
                }
                memoryTitle(memory.shownTitle, size: 18, lines: 2, ink: ink).padding(.top, 6)
                Text(memory.albumLine).font(.caption).foregroundStyle(ink.sub).lineLimit(1).padding(.top, 2)
                Spacer(minLength: 4)
                if let excerpt = memory.excerpt {
                    Text(excerpt)
                        .font(.footnote)
                        .foregroundStyle(ink.ink.opacity(0.9))
                        .lineLimit(2)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: cover, alignment: .topLeading)
        }
        .frame(maxHeight: .infinity, alignment: .center)
    }
}

private struct MemoryLarge: View {
    var memories: [WidgetSnapshot.Memory]
    var index: Int
    var now: Date
    var ink: MemoryInk

    var body: some View {
        let m = memories[index]
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .top, spacing: 16) {
                WidgetCover(file: m.cover, size: 150, placeholder: ink.chip)
                VStack(alignment: .leading, spacing: 0) {
                    Text(m.score == nil ? "Not rated yet" : "Score")
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(ink.sub)
                    Text(m.scoreText)
                        .font(.system(size: 46, weight: .bold, design: .rounded))
                        .monospacedDigit()
                        .foregroundStyle(ink.ink)
                        .widgetAccentable()
                    if let heard = m.heard(now) {
                        Text("Heard \(heard)").font(.footnote).foregroundStyle(ink.sub).lineLimit(1)
                    }
                    Spacer(minLength: 4)
                    ShuffleKey(size: 34, ink: ink)
                }
                .frame(height: 150)
            }
            memoryTitle(m.shownTitle, size: 23, lines: 2, ink: ink).padding(.top, 14)
            Text(m.albumLine).font(.footnote).foregroundStyle(ink.sub).lineLimit(1).padding(.top, 2)
            if let excerpt = m.excerpt {
                Text(excerpt)
                    .font(.subheadline)
                    .foregroundStyle(ink.ink.opacity(0.9))
                    .lineLimit(2)
                    .padding(.top, 8)
            }
            Spacer(minLength: 8)
            HStack(spacing: 10) {
                ForEach(Array(memories.prefix(7).enumerated()), id: \.element.id) { i, it in
                    Button(intent: ShowMemoryIntent(index: i, count: memories.count)) {
                        WidgetCover(file: it.cover, size: 34, radius: 5, placeholder: ink.chip)
                            .opacity(i == index ? 1 : 0.6)
                            .overlay {
                                if i == index {
                                    RoundedRectangle(cornerRadius: 7, style: .continuous)
                                        .stroke(ink.ink, lineWidth: 2)
                                        .padding(-3)
                                        .widgetAccentable()
                                }
                            }
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(it.title ?? it.albumName)
                }
            }
            .padding(.leading, 3)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}
