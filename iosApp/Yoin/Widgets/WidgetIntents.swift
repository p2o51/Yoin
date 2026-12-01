import AppIntents
import Foundation
import WidgetKit

/*
 * The widgets' buttons (11-23 redesign). Compiled into both targets.
 *
 * Play / pause / next are AudioPlaybackIntents: the system performs them in the app's process, waking Yoin in
 * the background when it isn't running, so the home screen stays where it is (WidgetPlayback, app target).
 * Spotify plays through the Spotify app, whose App Remote needs Yoin in front: its keys use the …InApp twins
 * (openAppWhenRun). Shuffle and a timeline tap only move which memory shows: they run in the extension.
 */

/// What a playback key asks for.
enum WidgetPlaybackAction: String, Sendable {
    /// Continue playing's Play: resume what is loaded, else pick up at the snapshot's resume point.
    case resume
    /// Pause, or resume when paused.
    case toggle
    case next
}

/// Play / pause / next in the background (Subsonic, Apple Music).
struct WidgetPlaybackIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Play"
    static let isDiscoverable: Bool = false

    @Parameter(title: "Action") var action: String

    init() {}

    init(_ action: WidgetPlaybackAction) {
        self.action = action.rawValue
    }

    @MainActor
    func perform() async throws -> some IntentResult {
        if let a = WidgetPlaybackAction(rawValue: action) {
            await WidgetRequests.perform(a)
        }
        return .result()
    }
}

/// The Inbox widget's keys (Android InboxWidget, #530): open Yoin on Library › Inbox and its "+" sheet's way in —
/// paste the link on the clipboard, identify a song, scan an album's barcode. Runs in the app (openAppWhenRun), so a
/// small widget's three keys each work. Compiled into both targets.
struct OpenInboxIntent: AppIntent {
    static let title: LocalizedStringResource = "Inbox"
    static let openAppWhenRun: Bool = true
    static let isDiscoverable: Bool = false

    @Parameter(title: "Way") var way: String

    init() {}

    init(_ way: WidgetLink.InboxWay) {
        self.way = way.rawValue
    }

    @MainActor
    func perform() async throws -> some IntentResult {
        if let w = WidgetLink.InboxWay(rawValue: way) { WidgetRequests.deliver(.inbox(w)) }
        return .result()
    }
}

/// The same keys for Spotify: Yoin comes forward (App Remote plays only with Yoin in front).
struct WidgetPlaybackInAppIntent: AppIntent {
    static let title: LocalizedStringResource = "Play"
    static let openAppWhenRun: Bool = true
    static let isDiscoverable: Bool = false

    @Parameter(title: "Action") var action: String

    init() {}

    init(_ action: WidgetPlaybackAction) {
        self.action = action.rawValue
    }

    @MainActor
    func perform() async throws -> some IntentResult {
        if let a = WidgetPlaybackAction(rawValue: action) {
            await WidgetRequests.perform(a)
        }
        return .result()
    }
}

/// Memories' 「换一张」 / Shuffle: the next memory in the order, in the extension (WidgetMemoryPick). The offset is
/// per widget size: WidgetKit doesn't say which widget a button was on.
struct ShuffleMemoryIntent: AppIntent {
    static let title: LocalizedStringResource = "Show Another"
    static let isDiscoverable: Bool = false

    @Parameter(title: "Size") var size: String

    init() {}

    init(size: String) {
        self.size = size
    }

    func perform() async throws -> some IntentResult {
        WidgetMemoryPick.store(offset: WidgetMemoryPick.storedOffset(size) + 1, size: size)
        return .result()
    }
}

/// A cover on the large Memories widget's timeline: that memory, for today.
struct ShowMemoryIntent: AppIntent {
    static let title: LocalizedStringResource = "Memories"
    static let isDiscoverable: Bool = false

    @Parameter(title: "Index") var index: Int
    @Parameter(title: "Count") var count: Int
    @Parameter(title: "Size") var size: String

    init() {}

    init(index: Int, count: Int, size: String) {
        self.index = index
        self.count = count
        self.size = size
    }

    func perform() async throws -> some IntentResult {
        WidgetMemoryPick.store(offset: WidgetMemoryPick.offset(showing: index, count: count, day: WidgetMemoryPick.day(.now)),
                               size: size)
        return .result()
    }
}

/// Widget taps for the app: handled at once once the app's model is up, else kept for it.
@MainActor
enum WidgetRequests {
    static var handler: ((WidgetLink) -> Void)? {
        didSet {
            guard let handler, let p = pending else { return }
            pending = nil
            handler(p)
        }
    }
    private(set) static var pending: WidgetLink?

    /// The app's player (set in YoinApp.init, so an intent that woke Yoin in the background finds it); nil
    /// in the extension, which never plays.
    static var playback: ((WidgetPlaybackAction) async -> Void)?

    static func deliver(_ link: WidgetLink) {
        if let handler { handler(link) } else { pending = link }
    }

    static func perform(_ action: WidgetPlaybackAction) async {
        await playback?(action)
    }
}
