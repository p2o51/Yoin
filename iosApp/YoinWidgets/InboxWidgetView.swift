import SwiftUI
import WidgetKit

/*
 * Inbox (Android InboxWidget, #530 / YOI-63; its three keys since YOI-146): the add panel's ways in, a tap from the Home
 * Screen. Each key opens Yoin on Library › Inbox with the panel at its place (OpenInboxIntent → WidgetLink.inbox): the
 * camera up, listening, or the field ready to type or paste into (iOS lets no app read the clipboard unasked).
 *
 * iOS sizes: Small = Android's 2×2 (the name, then three stacked pills); Medium = 4×2 (the name, then three tiles,
 * icon above word). On the Lock Screen a circle opens the panel. The neutral colours of the other widgets.
 */
struct InboxWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: WidgetStore.inboxKind, provider: InboxWidgetProvider()) { entry in
            InboxWidgetView(snapshot: entry.snapshot)
        }
        .configurationDisplayName(Text("widget.inbox.label"))
        .description(Text("widget.inbox.description"))
        .supportedFamilies([.systemSmall, .systemMedium, .accessoryCircular])
        .contentMarginsDisabled()
    }
}

/// Nothing changes on the widget but its colours (the snapshot's neutral ones): one entry, read when asked.
struct InboxWidgetProvider: TimelineProvider {
    func placeholder(in context: Context) -> SnapshotEntry { SnapshotEntry(date: .now, snapshot: nil) }

    func getSnapshot(in context: Context, completion: @escaping (SnapshotEntry) -> Void) {
        completion(SnapshotEntry(date: .now, snapshot: WidgetStore.read()))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<SnapshotEntry>) -> Void) {
        completion(Timeline(entries: [SnapshotEntry(date: .now, snapshot: WidgetStore.read())], policy: .never))
    }
}

/// One key: its way, its symbol and its word.
struct InboxWidgetKey: Identifiable {
    var way: WidgetLink.InboxWay
    var symbol: String
    var title: LocalizedStringKey
    var id: String { way.rawValue }

    /// Image, Identify song, Links and text (Android widget_inbox_*).
    static var all: [InboxWidgetKey] { WidgetLink.InboxWay.keys.map(InboxWidgetKey.init) }

    init(_ way: WidgetLink.InboxWay) {
        self.way = way
        switch way {
        case .add, .text, .paste:
            symbol = "yoin.link"
            title = "widget.inbox.text"
        case .identify:
            symbol = "yoin.mic"
            title = "widget.inbox.identify"
        case .image, .scan:
            symbol = "yoin.camera"
            title = "widget.inbox.image"
        }
    }
}

struct InboxWidgetView: View {
    var snapshot: WidgetSnapshot?
    @Environment(\.widgetFamily) private var family
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let ink = NeutralInk(snapshot?.neutral ?? .fallback, dark: colorScheme == .dark)
        Group {
            switch family {
            case .accessoryCircular:
                InboxWidgetCircle()
            case .systemMedium:
                InboxWidgetTiles(ink: ink)
            default:
                InboxWidgetPills(ink: ink)
            }
        }
        .containerBackground(for: .widget) {
            if family == .accessoryCircular { AccessoryWidgetBackground() } else { ink.bg }
        }
    }
}

/// The widget's name, small, over its keys.
private struct InboxWidgetName: View {
    var ink: NeutralInk

    var body: some View {
        Text("widget.inbox.label")
            .font(.system(size: 13, weight: .semibold))
            .foregroundStyle(ink.sub)
            .lineLimit(1)
            .accessibilityAddTraits(.isHeader)
    }
}

/// Small: the name, then the three keys as stacked pills (icon and word).
private struct InboxWidgetPills: View {
    var ink: NeutralInk

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            InboxWidgetName(ink: ink).padding(.leading, 4)
            ForEach(InboxWidgetKey.all) { key in
                Button(intent: OpenInboxIntent(key.way)) {
                    HStack(spacing: 8) {
                        Image(key.symbol)
                            .font(.system(size: 15, weight: .medium))
                            .foregroundStyle(ink.primary)
                            .frame(width: 18)
                        Text(key.title)
                            .font(.system(size: 13, weight: .medium))
                            .foregroundStyle(ink.ink)
                            .lineLimit(1)
                            .minimumScaleFactor(0.8)
                        Spacer(minLength: 0)
                    }
                    .padding(.horizontal, 12)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(ink.shelf, in: Capsule())
                }
                .buttonStyle(.plain)
            }
        }
        .padding(12)
        .widgetURL(WidgetLink.inbox(.add).url)
    }
}

/// Medium: the name, then three tiles side by side (icon above word).
private struct InboxWidgetTiles: View {
    var ink: NeutralInk

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            InboxWidgetName(ink: ink).padding(.leading, 4)
            HStack(spacing: 8) {
                ForEach(InboxWidgetKey.all) { key in
                    Button(intent: OpenInboxIntent(key.way)) {
                        VStack(spacing: 8) {
                            Image(key.symbol)
                                .font(.system(size: 22, weight: .medium))
                                .foregroundStyle(ink.onPrimary)
                                .frame(width: 44, height: 44)
                                .background(ink.primary, in: Circle())
                            Text(key.title)
                                .font(.system(size: 13, weight: .medium))
                                .foregroundStyle(ink.ink)
                                .multilineTextAlignment(.center)
                                .lineLimit(2)
                                .minimumScaleFactor(0.8)
                        }
                        .padding(.horizontal, 6)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .background(ink.shelf, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        .padding(12)
        .widgetURL(WidgetLink.inbox(.add).url)
    }
}

/// Lock Screen: the Inbox's mark; a tap opens the add panel.
private struct InboxWidgetCircle: View {
    var body: some View {
        Image(systemName: "tray.and.arrow.down.fill")
            .font(.system(size: 22, weight: .semibold))
            .widgetAccentable()
            .accessibilityLabel(Text("widget.inbox.label"))
            .widgetURL(WidgetLink.inbox(.add).url)
    }
}

#Preview("Small", as: .systemSmall) {
    InboxWidget()
} timeline: {
    SnapshotEntry(date: .now, snapshot: nil)
}

#Preview("Medium", as: .systemMedium) {
    InboxWidget()
} timeline: {
    SnapshotEntry(date: .now, snapshot: nil)
}
