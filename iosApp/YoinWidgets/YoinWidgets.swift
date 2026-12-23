import AppIntents
import SwiftUI
import WidgetKit
#if WIDGET_RENDER_HARNESS
// YoinTests compiles the widget views to render them (WidgetRenderTests); the snapshot types are the app's.
@testable import Yoin
#endif

/*
 * Yoin's widgets (11-23 redesign with the owner's 11-29 rules, docs/platforms.md "Widgets"): Continue playing
 * (继续播放) and Memories, written the iOS way — system backgrounds (Memories in the album's own colour), system
 * margins, SF type and SF Symbols — on the Home Screen (small / medium / large) and in StandBy; Continue
 * playing also on the Lock Screen (circular, rectangular, inline); full colour, tinted and clear. They read the app's snapshot (WidgetSnapshot) and nothing else;
 * the gallery shows sample content until the app has written one.
 */
struct SnapshotEntry: TimelineEntry {
    let date: Date
    let snapshot: WidgetSnapshot?
    /// Memories' Shuffle offset for this widget's size when the entry was made (WidgetMemoryPick).
    var memoryOffset = 0
    /// Sample content (the gallery, before the app wrote anything).
    var isSample = false

    /// The memory this entry shows: one a day, moved on by Shuffle.
    var memoryIndex: Int {
        if isSample { return 0 }
        return WidgetMemoryPick.index(count: snapshot?.memories.count ?? 0, day: WidgetMemoryPick.day(date), offset: memoryOffset)
    }
}

/// Which widget a provider serves: the gallery's sample stands in for what that one has nothing of.
enum WidgetKindId { case play, memories }

/// The name a size's Shuffle offset is kept under (WidgetMemoryPick.offsetKey).
func widgetSizeName(_ family: WidgetFamily) -> String {
    switch family {
    case .systemMedium: "medium"
    case .systemLarge, .systemExtraLarge: "large"
    default: "small"
    }
}

/// One entry now, then one at each of the next seven midnights (Memories' day, "3 Months Ago" ageing); the app
/// reloads on a change, a key or Shuffle reloads at once.
struct SnapshotProvider: TimelineProvider {
    var kind: WidgetKindId

    func placeholder(in context: Context) -> SnapshotEntry {
        SnapshotEntry(date: .now, snapshot: WidgetSample.snapshot, isSample: true)
    }

    func getSnapshot(in context: Context, completion: @escaping (SnapshotEntry) -> Void) {
        completion(Self.entry(at: .now, kind: kind, family: context.family, preview: context.isPreview))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<SnapshotEntry>) -> Void) {
        let now = Date()
        var entries = [Self.entry(at: now, kind: kind, family: context.family, preview: false)]
        var at = now
        for _ in 0..<7 {
            guard let next = Calendar.current.nextDate(after: at, matching: DateComponents(hour: 0, minute: 0, second: 5),
                                                       matchingPolicy: .nextTime) else { break }
            entries.append(Self.entry(at: next, kind: kind, family: context.family, preview: false))
            at = next
        }
        completion(Timeline(entries: entries, policy: .atEnd))
    }

    /// The gallery (the first preview included) always shows a whole widget: the listener's own when there is
    /// something of theirs for this widget, else the sample — never the empty state (Android's first preview
    /// fell back to a broken layout).
    static func entry(at date: Date, kind: WidgetKindId, family: WidgetFamily, preview: Bool) -> SnapshotEntry {
        let s = WidgetStore.read()
        if preview && !hasContent(s, kind) { return SnapshotEntry(date: date, snapshot: WidgetSample.snapshot, isSample: true) }
        return SnapshotEntry(date: date, snapshot: s, memoryOffset: WidgetMemoryPick.storedOffset(widgetSizeName(family)))
    }

    static func hasContent(_ s: WidgetSnapshot?, _ kind: WidgetKindId) -> Bool {
        guard let s else { return false }
        switch kind {
        case .play: return PlayHero(s) != nil
        case .memories: return !s.memories.isEmpty
        }
    }
}

struct ContinuePlayingWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: WidgetStore.playKind, provider: SnapshotProvider(kind: .play)) { entry in
            ContinuePlayingWidgetView(entry: entry)
        }
        .configurationDisplayName(Text("Continue playing"))
        .description(Text("Play on from where you stopped; pause and skip while it plays"))
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge,
                            .accessoryCircular, .accessoryRectangular, .accessoryInline])
    }
}

struct MemoriesWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: WidgetStore.memoryKind, provider: SnapshotProvider(kind: .memories)) { entry in
            MemoriesWidgetView(entry: entry)
        }
        .configurationDisplayName(Text(verbatim: "Memories"))
        .description(Text("One of your album Memories a day; shuffle for another"))
        // No Lock Screen sizes: the owner removed Memories' 4×1 and 2×1 (11-29), which they would stand for.
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}

// MARK: Rendering mode

/// How the widget is being drawn, as the views need it: the system's mode, or a render harness's.
struct WidgetLook {
    enum Mode { case fullColor, accented, vibrant }
    var mode: Mode = .fullColor
    /// StandBy and a clear / tinted Home Screen drop the container background: ink then has to read on black.
    var hasBackground = true
}

private struct WidgetLookKey: EnvironmentKey {
    static let defaultValue: WidgetLook? = nil
}

extension EnvironmentValues {
    /// Set only by a render harness (YoinTests' widget sheets); the widget itself reads WidgetKit's values.
    var widgetLookOverride: WidgetLook? {
        get { self[WidgetLookKey.self] }
        set { self[WidgetLookKey.self] = newValue }
    }
}

/// Reads WidgetKit's rendering mode and container background, unless a harness overrides them.
struct WidgetLookReader<Content: View>: View {
    @Environment(\.widgetRenderingMode) private var renderingMode
    @Environment(\.showsWidgetContainerBackground) private var showsBackground
    @Environment(\.widgetLookOverride) private var override
    @ViewBuilder var content: (WidgetLook) -> Content

    var body: some View {
        if let override {
            content(override)
        } else {
            let mode: WidgetLook.Mode = switch renderingMode {
            case .accented: .accented
            case .vibrant: .vibrant
            default: .fullColor
            }
            content(WidgetLook(mode: mode, hasBackground: showsBackground))
        }
    }
}

// MARK: Pieces

/// The neutral colours for the current appearance (used by InboxWidgetView).
struct NeutralInk {
    var bg: Color, ink: Color, sub: Color, primary: Color, onPrimary: Color, shelf: Color, outline: Color

    init(_ n: WidgetSnapshot.Neutral, dark: Bool) {
        let c = dark ? n.dark : n.light
        bg = Color(argb: c.background); ink = Color(argb: c.onSurface); sub = Color(argb: c.onSurfaceVariant)
        primary = Color(argb: c.primary); onPrimary = Color(argb: c.onPrimary); shelf = Color(argb: c.shelf)
        outline = Color(argb: c.outline)
    }
}

/// Yoin's accent on the widgets (the brand violet), light and dark.
enum WidgetTone {
    static let accentLight = Color(argb: 0xFF6E_4BC4)
    static let accentDark = Color(argb: 0xFFCF_BCFF)
    static let onAccentLight = Color.white
    static let onAccentDark = Color(argb: 0xFF38_1E72)

    static func accent(_ scheme: ColorScheme) -> Color { scheme == .dark ? accentDark : accentLight }
    static func onAccent(_ scheme: ColorScheme) -> Color { scheme == .dark ? onAccentDark : onAccentLight }
}

/// A cover from the snapshot's folder (or a sample's colours): a rounded square, desaturated and tinted
/// with the rest of the widget in tinted mode, never drawn over.
struct WidgetCover: View {
    var file: String?
    /// A playlist's letter cover, for when it has no [file].
    var letter: WidgetSnapshot.LetterCover? = nil
    var size: CGFloat
    var radius: CGFloat = 6
    var placeholder: Color = Color(.tertiarySystemFill)
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        Group {
            if let colors = WidgetSample.coverColors(file) {
                LinearGradient(colors: colors, startPoint: .topLeading, endPoint: .bottomTrailing)
            } else if let image = image(file) ?? letter.flatMap({ image(scheme == .dark ? $0.fileDark : $0.file) }) {
                Image(uiImage: image)
                    .resizable()
                    .widgetAccentedRenderingMode(.accentedDesaturated)
                    .scaledToFill()
            } else {
                ZStack {
                    placeholder
                    Image(systemName: "music.note")
                        .font(.system(size: max(12, size * 0.3), weight: .medium))
                        .foregroundStyle(.secondary)
                }
            }
        }
        .frame(width: size, height: size)
        .clipShape(RoundedRectangle(cornerRadius: radius, style: .continuous))
    }

    private func image(_ file: String?) -> UIImage? {
        guard let url = file?.hasPrefix("/") == true ? URL(fileURLWithPath: file!) : WidgetStore.cover(file) else { return nil }
        return UIImage(contentsOfFile: url.path)
    }
}

/// A round key (play / pause filled in the accent, next and Shuffle on a quiet fill).
struct WidgetKey<I: AppIntent>: View {
    var intent: I
    var symbol: String
    var size: CGFloat
    var prominent: Bool
    var label: Text
    var tint: Color? = nil
    var ink: Color? = nil
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        Button(intent: intent) {
            ZStack {
                if prominent {
                    Circle().fill(tint ?? WidgetTone.accent(scheme)).widgetAccentable()
                } else {
                    Circle().fill(tint ?? Color(.tertiarySystemFill))
                }
                Image(systemName: symbol)
                    .font(.system(size: size * 0.4, weight: .semibold))
                    .foregroundStyle(ink ?? (prominent ? WidgetTone.onAccent(scheme) : Color.primary))
                    .contentTransition(.symbolEffect(.replace))
            }
            .frame(width: size, height: size)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }
}

/// Nothing to show yet: one line; a tap opens the app.
struct WidgetEmptyView: View {
    var text: LocalizedStringKey
    var symbol: String

    var body: some View {
        VStack(spacing: 8) {
            Image(systemName: symbol).font(.system(size: 22, weight: .medium)).foregroundStyle(.secondary)
            Text(text)
                .font(.subheadline.weight(.medium))
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .widgetURL(WidgetLink.app.url)
    }
}

/// The Material backdrops Android draws under covers (MaterialShapes Bun / Ghostish, the outlines of
/// harmony/…/PlayCard.ets and Android WidgetArt, in a 100 × 100 box): the small Continue playing widget's
/// backing, as the owner drew it (11-29). Drawn from the same cubic outline, not approximated.
struct WidgetBackdrop: Shape {
    enum Kind { case bun, ghostish }
    var kind: Kind

    private static let bun = "M79.60 50.00 C79.96 50.12 80.33 50.23 80.69 50.35 C83.74 51.31 86.57 52.83 89.05 54.85 C95.42 60.02 98.88 67.97 98.35 76.16 C98.35 76.17 98.35 76.19 98.35 76.21 C97.48 89.59 86.37 100.00 72.96 100.00 C57.65 100.00 42.35 100.00 27.04 100.00 C13.63 100.00 2.52 89.59 1.65 76.21 C1.65 76.19 1.65 76.17 1.65 76.16 C1.12 67.97 4.58 60.02 10.95 54.85 C13.43 52.83 16.26 51.31 19.31 50.35 C19.67 50.23 20.04 50.12 20.40 50.00 C20.04 49.88 19.67 49.77 19.31 49.65 C16.26 48.69 13.43 47.17 10.95 45.15 C4.58 39.98 1.12 32.03 1.65 23.84 C1.65 23.83 1.65 23.81 1.65 23.79 C2.52 10.41 13.63 0.00 27.04 0.00 C42.35 0.00 57.65 0.00 72.96 0.00 C86.37 0.00 97.48 10.41 98.35 23.79 C98.35 23.81 98.35 23.83 98.35 23.84 C98.88 32.03 95.42 39.98 89.05 45.15 C86.57 47.17 83.74 48.69 80.69 49.65 C80.33 49.77 79.96 49.88 79.60 50.00 Z"
    private static let ghostish = "M50.00 0.00 C76.32 0.00 97.66 21.34 97.66 47.66 C97.66 57.11 97.66 66.56 97.66 76.00 C97.66 90.69 81.91 100.00 69.05 92.92 C66.86 91.71 64.67 90.50 62.47 89.30 C58.98 87.37 55.06 86.37 51.07 86.37 C50.36 86.37 49.64 86.37 48.93 86.37 C44.94 86.37 41.02 87.37 37.53 89.30 C35.33 90.50 33.14 91.71 30.95 92.92 C18.09 100.00 2.34 90.69 2.34 76.00 C2.34 66.56 2.34 57.11 2.34 47.66 C2.34 21.34 23.68 0.00 50.00 0.00 Z"

    func path(in rect: CGRect) -> Path {
        let tokens = (kind == .bun ? Self.bun : Self.ghostish).split(separator: " ")
        var path = Path()
        var i = 0
        func point() -> CGPoint {
            let x = Double(tokens[i]) ?? 0, y = Double(tokens[i + 1]) ?? 0
            i += 2
            return CGPoint(x: rect.minX + rect.width * x / 100, y: rect.minY + rect.height * y / 100)
        }
        while i < tokens.count {
            let t = tokens[i]
            if t.hasPrefix("M") {
                let x = Double(t.dropFirst()) ?? 0
                i += 1
                let y = Double(tokens[i]) ?? 0
                i += 1
                path.move(to: CGPoint(x: rect.minX + rect.width * x / 100, y: rect.minY + rect.height * y / 100))
            } else if t.hasPrefix("C") {
                let x = Double(t.dropFirst()) ?? 0
                i += 1
                let y = Double(tokens[i]) ?? 0
                i += 1
                let c1 = CGPoint(x: rect.minX + rect.width * x / 100, y: rect.minY + rect.height * y / 100)
                let c2 = point()
                let to = point()
                path.addCurve(to: to, control1: c1, control2: c2)
            } else {
                path.closeSubpath()
                i += 1
            }
        }
        return path
    }
}

// MARK: Sample content

/// What the gallery shows before Yoin has written anything (the Tips demo library: made-up albums, their
/// covers drawn from their colours, never a real account's).
enum WidgetSample {
    private static let palettes: [[UInt32]] = [
        [0xFF2F_4A7A, 0xFFF2_B04C], [0xFFB8_432F, 0xFFF4_C9A8], [0xFF5E_8C6A, 0xFFEA_D9A0],
        [0xFF6B_4FA3, 0xFFE3_8BB5], [0xFFD9_A441, 0xFF2B_5C8A], [0xFF2E_6E73, 0xFFE4_664A],
    ]

    static func coverColors(_ file: String?) -> [Color]? {
        guard let file, file.hasPrefix("sample:"), let i = Int(file.dropFirst(7)), palettes.indices.contains(i) else { return nil }
        return palettes[i].map(Color.init(argb:))
    }

    static var snapshot: WidgetSnapshot {
        func play(_ i: Int, _ e: WidgetSnapshot.Play.Entity, _ t: String, _ s: String) -> WidgetSnapshot.Play {
            .init(entity: e, provider: "sample", id: "s\(i)", title: t, subtitle: s, cover: "sample:\(i)", spotify: false)
        }
        func memory(_ i: Int, _ album: String, _ artist: String, _ title: String, _ score: Double?, days: Int,
                    _ excerpt: String?, _ palette: WidgetSnapshot.Palette) -> WidgetSnapshot.Memory {
            .init(provider: "sample", albumId: "m\(i)", albumName: album, artist: artist, cover: "sample:\(i)",
                  spotify: false, score: score,
                  lastHeardAt: Int64(Date().addingTimeInterval(-Double(days) * 86_400).timeIntervalSince1970 * 1000),
                  title: title, excerpts: excerpt.map { [$0] } ?? [], palette: palette)
        }
        let plays = [play(0, .album, "Harbour Lights", "Mira Sol"), play(1, .album, "Paper Moons", "The Lanterns"),
                     play(2, .playlist, String(localized: "Late Night Mix"), "Yoin"), play(3, .album, "Night Garden", "Okto"),
                     play(4, .album, "Golden Hour", "Mira Sol")]
        let memories = [
            memory(5, "Blue Rooms", "Halden", String(localized: "Night walks in the rain"), 8.6, days: 92,
                   String(localized: "The second side is the one I keep coming back to."),
                   .init(base: 0xFF2E_6E73, accent: 0xFFCF_E6E2, deep: 0xFF14_3436, soft: 0xFFDA_EAE8)),
            memory(1, "Paper Moons", "The Lanterns", String(localized: "Late trains home"), 7.8, days: 5, nil,
                   .init(base: 0xFFB8_432F, accent: 0xFFF4_C9A8, deep: 0xFF4E_1C14, soft: 0xFFF4_DED8)),
            memory(2, "Low Tide", "Ines Varga", "Low Tide", 8.2, days: 0, nil,
                   .init(base: 0xFF5E_8C6A, accent: 0xFFEA_D9A0, deep: 0xFF23_372B, soft: 0xFFE0_EAE2)),
            memory(3, "Night Garden", "Okto", "Night Garden", nil, days: 40, nil,
                   .init(base: 0xFF6B_4FA3, accent: 0xFFE3_8BB5, deep: 0xFF2A_1F45, soft: 0xFFE5_DFF1)),
        ]
        let resume = WidgetSnapshot.Resume(entity: .album, provider: "sample", id: "s0", title: "Harbour Lights",
                                           subtitle: "Mira Sol", cover: "sample:0", spotify: false, trackId: "t1",
                                           trackTitle: "Northbound", positionSec: 0)
        return WidgetSnapshot(account: "", play: plays, memories: memories, neutral: .fallback, resume: resume,
                              memoryTimeline: Array(memories.indices))
    }
}
