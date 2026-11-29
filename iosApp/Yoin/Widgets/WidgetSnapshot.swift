import Foundation
import SwiftUI

/*
 * Home screen widgets (Android widget/, parity A-F10): what the app hands its widget extension. The app
 * writes one snapshot — the account's recent listening (Play) and its album memories (Memory) — with each
 * cover as a small image file beside it, in the App Group's container; the extension only reads them. No
 * URLs (a Subsonic cover URL carries the sign-in), no credentials, no network in the extension.
 *
 * This file is compiled into both the app and the extension.
 */
struct WidgetSnapshot: Codable, Equatable, Sendable {
    /// 2: Continue playing's resume point and what plays now; a memory's excerpt (the 11-23 redesign).
    static let currentVersion = 2

    var version = WidgetSnapshot.currentVersion
    /// The account the snapshot is of (its profile id, never a credential).
    var account: String
    /// Recent listening, newest first (Android WidgetData.playItems).
    var play: [Play]
    /// Album memories, most recently heard first (Android WidgetData.memoryItems).
    var memories: [Memory]
    /// The app's neutral colours (Yoin's brand scheme), light and dark: what Play and the timeline sit on.
    var neutral: Neutral
    /// Where the listener stopped (Continue playing's Play picks up there); nil before anything played in Yoin.
    var resume: Resume? = nil
    /// What the player holds right now (playing or paused); nil when the app has nothing loaded.
    var nowPlaying: NowPlaying? = nil

    /// Continue playing's resume point: the album or playlist the listener was playing from, and the song and
    /// second they stopped at. Written on play, pause and song change (never per tick).
    struct Resume: Codable, Equatable, Sendable {
        var entity: Play.Entity
        var provider: String
        var id: String
        var title: String
        var subtitle: String
        var cover: String?
        var spotify: Bool
        /// The song they stopped on, and where in it.
        var trackId: String?
        var trackTitle: String?
        var positionSec: Double
        /// The song's own album and its cover: the Lock Screen's strip names albums only, never a playlist
        /// (owner 11-29); nil = the entity is that album.
        var trackAlbum: String? = nil
        var trackAlbumCover: String? = nil
    }

    /// The song the player holds (Continue playing while something is loaded).
    struct NowPlaying: Codable, Equatable, Sendable {
        var title: String
        var album: String
        var artist: String
        var cover: String?
        var isPlaying: Bool
        /// Spotify plays through the Spotify app: its keys bring Yoin forward (App Remote needs it in front).
        var spotify: Bool
        var canSkip: Bool
    }

    /// One "keep listening" item.
    struct Play: Codable, Equatable, Sendable, Identifiable {
        enum Entity: String, Codable, Sendable { case album, playlist, artist }
        var entity: Entity
        var provider: String
        var id: String
        var title: String
        var subtitle: String
        /// The cover's file in the snapshot's covers folder.
        var cover: String?
        /// Spotify artwork: nothing is drawn over it.
        var spotify: Bool
    }

    /// One album memory.
    struct Memory: Codable, Equatable, Sendable, Identifiable {
        var provider: String
        var albumId: String
        var albumName: String
        var artist: String?
        var cover: String?
        var spotify: Bool
        /// The album's score, else the tracks' average; nil = unrated (no score anywhere).
        var score: Double?
        /// The last play in Yoin (epoch ms); nil = never played here.
        var lastHeardAt: Int64?
        /// The listener's own or the generated title, when there is one.
        var title: String?
        /// Whole sentences from the review (else the newest note) that fit a large widget; nil = none fits.
        var excerpt: String? = nil
        var palette: Palette
        var id: String { "\(provider):\(albumId)" }
    }

    /// A cover's colours as ARGB (Android WidgetPalette).
    struct Palette: Codable, Equatable, Sendable {
        var base: UInt32
        var accent: UInt32
        var deep: UInt32
        var soft: UInt32

        static let fallback = Palette(base: 0xFF6B_5B95, accent: 0xFFF1_D9A7, deep: 0xFF2C_2540, soft: 0xFFE9_E2F2)
    }

    struct Neutral: Codable, Equatable, Sendable {
        struct Colors: Codable, Equatable, Sendable {
            var background: UInt32
            var onSurface: UInt32
            var onSurfaceVariant: UInt32
            var primary: UInt32
            var onPrimary: UInt32
            var shelf: UInt32
            var outline: UInt32
        }
        var light: Colors
        var dark: Colors

        static let fallback = Neutral(
            light: Colors(background: 0xFFF7_F2FA, onSurface: 0xFF1D_1B20, onSurfaceVariant: 0xFF49_4551,
                          primary: 0xFF6E_4BC4, onPrimary: 0xFFFF_FFFF, shelf: 0xFFE8_DEF8, outline: 0xFFCA_C4D0),
            dark: Colors(background: 0xFF1D_1B20, onSurface: 0xFFE6_E0E9, onSurfaceVariant: 0xFFCA_C4D0,
                         primary: 0xFFD0_BCFF, onPrimary: 0xFF38_1E72, shelf: 0xFF4A_4458, outline: 0xFF49_4551))
    }

    static let empty = WidgetSnapshot(account: "", play: [], memories: [], neutral: .fallback)

    /// Continue playing's hero when nothing is loaded: the resume point, else the newest recent item from its start.
    var resumeOrLatest: Resume? {
        if let resume { return resume }
        guard let p = play.first(where: { $0.entity != .artist }) else { return nil }
        return Resume(entity: p.entity, provider: p.provider, id: p.id, title: p.title, subtitle: p.subtitle,
                      cover: p.cover, spotify: p.spotify, trackId: nil, trackTitle: nil, positionSec: 0)
    }

    /// The recent items besides the hero (the larger sizes' list).
    var recents: [Play] {
        guard let hero = resumeOrLatest else { return play }
        return play.filter { !($0.provider == hero.provider && $0.id == hero.id) }
    }
}

/// Which memory the Memories widget shows on a day (docs/platforms.md, "Widgets"): the memories in the
/// snapshot's order (most recently heard first), one a day — local days since 1970 plus the listener's
/// Shuffle offset, modulo the count. Shuffle adds one; a tap on the timeline sets the offset to that memory.
/// HarmonyOS's Memories card uses the same rule (lib/cards/memory_card.dart memoryCardIndex).
enum WidgetMemoryPick {
    static let offsetKey = "widget.memories.offset"

    static func day(_ date: Date, calendar: Calendar = .current) -> Int {
        let c = calendar.dateComponents([.year, .month, .day], from: date)
        var utc = Calendar(identifier: .gregorian)
        utc.timeZone = TimeZone(identifier: "UTC")!
        let midnight = utc.date(from: c) ?? date
        return Int((midnight.timeIntervalSince1970 / 86_400).rounded(.down))
    }

    static func index(count: Int, day: Int, offset: Int) -> Int {
        guard count > 0 else { return 0 }
        return ((day + offset) % count + count) % count
    }

    /// The offset that shows [index] on [day].
    static func offset(showing index: Int, count: Int, day: Int) -> Int {
        guard count > 0 else { return 0 }
        return ((index - day) % count + count) % count
    }

    static var defaults: UserDefaults? { UserDefaults(suiteName: WidgetStore.appGroup) }

    static var storedOffset: Int {
        get { defaults?.integer(forKey: offsetKey) ?? 0 }
        set { defaults?.set(newValue, forKey: offsetKey) }
    }
}

extension WidgetSnapshot.Play {
    var key: String { "\(entity.rawValue):\(provider):\(id)" }
}

/// Where the snapshot lives: the App Group shared by the app and the extension.
enum WidgetStore {
    static let appGroup = "group.com.gpo.yoin"
    /// Widget kinds (WidgetCenter reloads them by kind).
    static let playKind = "com.gpo.yoin.widget.play"
    static let memoryKind = "com.gpo.yoin.widget.memory"
    static let inboxKind = "com.gpo.yoin.widget.inbox"

    static var folder: URL? {
        FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: appGroup)?
            .appendingPathComponent("Widgets", isDirectory: true)
    }

    static func snapshotURL(in folder: URL) -> URL { folder.appendingPathComponent("snapshot.json") }
    static func coversURL(in folder: URL) -> URL { folder.appendingPathComponent("covers", isDirectory: true) }

    static func encode(_ s: WidgetSnapshot) throws -> Data {
        let e = JSONEncoder()
        e.outputFormatting = [.sortedKeys]
        return try e.encode(s)
    }

    /// A snapshot written by another version, or unreadable: none (the widget shows its empty state).
    static func decode(_ data: Data) -> WidgetSnapshot? {
        guard let s = try? JSONDecoder().decode(WidgetSnapshot.self, from: data),
              s.version == WidgetSnapshot.currentVersion else { return nil }
        return s
    }

    static func read(from folder: URL? = folder) -> WidgetSnapshot? {
        guard let folder, let data = try? Data(contentsOf: snapshotURL(in: folder)) else { return nil }
        return decode(data)
    }

    static func cover(_ name: String?, in folder: URL? = folder) -> URL? {
        guard let name, let folder else { return nil }
        return coversURL(in: folder).appendingPathComponent(name)
    }
}

/// Taps from a widget: what the app opens (yoin://widget/…, handled in YoinApp's onOpenURL).
enum WidgetLink: Equatable, Sendable {
    case open(entity: WidgetSnapshot.Play.Entity, provider: String, id: String)
    case play(entity: WidgetSnapshot.Play.Entity, provider: String, id: String)
    case memory(provider: String, albumId: String)
    /// The Inbox widget's keys (Android #530): Library › Inbox, then the "+" sheet's way in.
    case inbox(InboxWay)
    /// Continue playing while a song is loaded: Now Playing.
    case nowPlaying
    case app

    /// A way into the Inbox from its widget: the "+" sheet (`add`, the Lock Screen's), or straight to one of its
    /// ways in.
    enum InboxWay: String, Sendable, CaseIterable {
        case add, paste, identify, scan

        /// The widget's keys, in order (Android InboxWidget): Paste link, Identify song, Scan barcode.
        static let keys: [InboxWay] = [.paste, .identify, .scan]
    }

    var url: URL {
        var c = URLComponents()
        c.scheme = "yoin"
        c.host = "widget"
        switch self {
        case .open(let e, let p, let id), .play(let e, let p, let id):
            c.path = self.isPlay ? "/play" : "/open"
            c.queryItems = [.init(name: "entity", value: e.rawValue), .init(name: "provider", value: p),
                            .init(name: "id", value: id)]
        case .memory(let p, let id):
            c.path = "/memory"
            c.queryItems = [.init(name: "provider", value: p), .init(name: "id", value: id)]
        case .inbox(let way):
            c.path = "/inbox/\(way.rawValue)"
        case .nowPlaying:
            c.path = "/now-playing"
        case .app:
            c.path = "/app"
        }
        return c.url!
    }

    private var isPlay: Bool { if case .play = self { true } else { false } }

    init?(url: URL) {
        guard url.scheme == "yoin", url.host == "widget" else { return nil }
        let q = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
        func v(_ n: String) -> String? { q.first { $0.name == n }?.value }
        switch url.path {
        case "/open", "/play":
            guard let e = v("entity").flatMap(WidgetSnapshot.Play.Entity.init(rawValue:)),
                  let p = v("provider"), let id = v("id"), !id.isEmpty else { return nil }
            self = url.path == "/play" ? .play(entity: e, provider: p, id: id) : .open(entity: e, provider: p, id: id)
        case "/memory":
            guard let p = v("provider"), let id = v("id"), !id.isEmpty else { return nil }
            self = .memory(provider: p, albumId: id)
        case "/now-playing":
            self = .nowPlaying
        case "/app":
            self = .app
        case let path where path.hasPrefix("/inbox/"):
            guard let way = InboxWay(rawValue: String(path.dropFirst("/inbox/".count))) else { return nil }
            self = .inbox(way)
        default:
            return nil
        }
    }
}

/// The widgets' words (Android widget_* strings).
enum WidgetCopy {
    /// "9.2": one decimal, half up, as the Memories seal reads it.
    static func score(_ value: Double) -> String {
        let tenths = Int((value * 10).rounded(.toNearestOrAwayFromZero))
        return "\(tenths / 10).\(abs(tenths % 10))"
    }

    /// A widget's excerpt: the longest run of whole sentences from the start of [text]'s first paragraph that
    /// keeps within [maxChars]; nil when even the first sentence is longer (MemorySentences' rule, as the
    /// Memories card picks; never a cut sentence).
    static func excerpt(_ text: String?, maxChars: Int = 64) -> String? {
        guard let text = text?.trimmingCharacters(in: .whitespacesAndNewlines), !text.isEmpty else { return nil }
        let paragraph = text.split(separator: "\n", maxSplits: 1, omittingEmptySubsequences: true).first.map(String.init) ?? text
        let stops: Set<Character> = ["。", "！", "？", "!", "?", "."]
        let closers: Set<Character> = ["”", "’", "」", "）", ")"]
        var sentences: [String] = []
        var current = ""
        let chars = Array(paragraph)
        var i = 0
        while i < chars.count {
            current.append(chars[i])
            let next = i + 1 < chars.count ? chars[i + 1] : nil
            if stops.contains(chars[i]) && !(chars[i] == "." && next?.isNumber == true) {
                while i + 1 < chars.count, closers.contains(chars[i + 1]) || stops.contains(chars[i + 1]) {
                    i += 1
                    current.append(chars[i])
                }
                sentences.append(current.trimmingCharacters(in: .whitespaces))
                current = ""
            }
            i += 1
        }
        let tail = current.trimmingCharacters(in: .whitespaces)
        if !tail.isEmpty { sentences.append(tail) }
        var best: String?
        var joined = ""
        for s in sentences {
            let cjk = joined.last.map { $0.unicodeScalars.contains { $0.value >= 0x2E80 } } ?? true
            let candidate = joined.isEmpty ? s : joined + (cjk ? "" : " ") + s
            guard candidate.count <= maxChars else { break }
            joined = candidate
            best = candidate
        }
        return best
    }

    /// "3 Months Ago", "Today": how long since it was last heard; nil when never played in Yoin.
    static func lastHeard(_ at: Int64?, now: Date = Date()) -> String? {
        guard let at else { return nil }
        let days = max(0, Int((now.timeIntervalSince1970 * 1000 - Double(at)) / 86_400_000))
        if days < 1 { return String(localized: "Today") }
        if days < 31 { return String(localized: "\(days) Days Ago") }
        if days < 365 { return String(localized: "\(max(1, days / 30)) Months Ago") }
        return String(localized: "\(days / 365) Years Ago")
    }
}

extension Color {
    init(argb: UInt32) {
        self.init(.sRGB,
                  red: Double((argb >> 16) & 0xFF) / 255,
                  green: Double((argb >> 8) & 0xFF) / 255,
                  blue: Double(argb & 0xFF) / 255,
                  opacity: Double((argb >> 24) & 0xFF) / 255)
    }
}
