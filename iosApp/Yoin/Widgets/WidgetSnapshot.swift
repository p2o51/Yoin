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
    /// 3: Android's final rules (0.6.4): the resume point's queue index and length, Memories in the fixed daily
    /// order with excerpt candidates, ScoreEmblem images and the timeline.
    static let currentVersion = 3

    var version = WidgetSnapshot.currentVersion
    /// The account the snapshot is of (its profile id, never a credential).
    var account: String
    /// Recent listening, newest first (Android WidgetData.playItems).
    var play: [Play]
    /// Album memories in the widget's fixed daily order (WidgetMemoryPick.dailyOrder; Android MemoryWidgetPool).
    var memories: [Memory]
    /// The app's neutral colours (Yoin's brand scheme), light and dark: what Play and the timeline sit on.
    var neutral: Neutral
    /// Where the listener stopped (Continue playing's Play picks up there); nil before anything played in Yoin.
    var resume: Resume? = nil
    /// What the player holds right now (playing or paused); nil when the app has nothing loaded.
    var nowPlaying: NowPlaying? = nil
    /// The large Memories widget's timeline: indexes into [memories], most recently heard first (at most six,
    /// Android MemoryWidgetPool.TIMELINE_LIMIT).
    var memoryTimeline: [Int] = []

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
        /// The song's place in the queue (a hint when its id is no longer in the album / playlist) and its
        /// length (near the end, Play starts the next song: WidgetResume.start).
        var trackIndex: Int = 0
        var durationSec: Double = 0
        /// The song's own album and its cover: the Lock Screen's strip names albums only, never a playlist
        /// (owner 11-29); nil = the entity is that album.
        var trackAlbum: String? = nil
        var trackAlbumCover: String? = nil
        /// A playlist with no cover at all (not even the song's): its letter cover.
        var letterCover: LetterCover? = nil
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
        /// A playlist with no cover: its letter cover.
        var letterCover: LetterCover? = nil
    }

    /// A playlist's letter cover (Android LetterCover; the app's `LetterCover`), drawn by the app, which has its fonts
    /// and the shared letter rule: PNGs in the covers folder, and what the shape behind it wears, light and dark.
    struct LetterCover: Codable, Equatable, Sendable {
        var file: String
        var fileDark: String
        var backdrop: UInt32
        var backdropDark: UInt32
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
        /// The excerpt's candidates, best first (WidgetCopy.excerptCandidates; Android MemoryExcerpt's capped
        /// teaser): whole sentences only. Each size shows the first that fits, none when none does; never an ellipsis.
        var excerpts: [String] = []
        /// The app's ScoreEmblem for this memory as PNGs in the covers folder, light and dark (Android
        /// scoreEmblemBitmap): drawn by the app, which has the emblem's fonts and colours.
        var emblem: String? = nil
        var emblemDark: String? = nil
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
                      cover: p.cover, spotify: p.spotify, trackId: nil, trackTitle: nil, positionSec: 0,
                      letterCover: p.letterCover)
    }

    /// The recent items besides the hero (the larger sizes' list).
    var recents: [Play] {
        guard let hero = resumeOrLatest else { return play }
        return play.filter { !($0.provider == hero.provider && $0.id == hero.id) }
    }
}

/// Which memory the Memories widget shows on a day (Android MemoryWidgetPick, docs/platforms.md "Widgets"):
/// the pool is put in a fixed order first ([dailyOrder]: by a stable key, then Kotlin's seeded shuffle, so the
/// day's memory doesn't jump when a play reorders "recently heard"); the day's memory is
/// `order[(local days since 1970 + offset) mod n]`, moving on one a day and walking the whole pool before one
/// comes back. Shuffle adds one to the offset; a tap on the timeline sets it to that memory.
///
/// Android keeps the offset per widget (Glance state). A WidgetKit button's intent isn't told which widget it
/// was pressed on, so iOS keeps it per size: two Memories widgets of different sizes shuffle apart, two of the
/// same size together.
enum WidgetMemoryPick {
    /// Android ORDER_SEED, "YOIN".
    static let orderSeed: Int32 = 0x594F_494E

    /// [pool] by [key] (ordinal), then shuffled exactly as Kotlin's `shuffled(Random(ORDER_SEED))` does.
    static func dailyOrder<T>(_ pool: [T], key: (T) -> String) -> [T] {
        var list = pool.map { (key($0), $0) }.sorted { Array($0.0.utf16).lexicographicallyPrecedes(Array($1.0.utf16)) }.map(\.1)
        var random = WidgetXorWow(seed: orderSeed)
        var i = list.count - 1
        while i >= 1 {
            let j = random.nextInt(until: i + 1)
            list.swapAt(i, j)
            i -= 1
        }
        return list
    }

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

    /// One offset per widget size ([size]: "small", "medium", "large").
    static func offsetKey(_ size: String) -> String { "widget.memories.offset.\(size)" }

    static func storedOffset(_ size: String) -> Int { defaults?.integer(forKey: offsetKey(size)) ?? 0 }

    static func store(offset: Int, size: String) { defaults?.set(offset, forKey: offsetKey(size)) }
}

/// Kotlin's `Random(seed: Int)` (XorWowRandom) and `nextInt(until)`, bit for bit: Android's daily order uses it.
struct WidgetXorWow {
    private var x, y, z, w, v, addend: UInt32

    init(seed: Int32) {
        let s1 = UInt32(bitPattern: seed), s2 = UInt32(bitPattern: seed >> 31)
        x = s1; y = s2; z = 0; w = 0; v = ~s1
        addend = (s1 << 10) ^ (s2 >> 4)
        for _ in 0..<64 { _ = nextInt() }
    }

    mutating func nextInt() -> Int32 {
        var t = x
        t ^= t >> 2
        x = y; y = z; z = w
        let v0 = v
        w = v0
        t = (t ^ (t << 1)) ^ v0 ^ (v0 << 4)
        v = t
        addend &+= 362_437
        return Int32(bitPattern: t &+ addend)
    }

    /// A value in 0..<[n] (n > 0).
    mutating func nextInt(until n: Int) -> Int {
        let n32 = Int32(n)
        if n32 & -n32 == n32 {
            let bits = Int32(n32.trailingZeroBitCount)
            guard bits > 0 else { return 0 }
            return Int(Int32(bitPattern: UInt32(bitPattern: nextInt()) >> UInt32(32 - bits)))
        }
        while true {
            let bits = Int32(bitPattern: UInt32(bitPattern: nextInt()) >> 1)
            let value = bits % n32
            if bits &- value &+ (n32 - 1) >= 0 { return Int(value) }
        }
    }
}

/// Where Continue playing's Play picks up (Android widgetResumeStart): the song found by id in the album /
/// playlist read again (a playlist may have moved it); a song that is gone resumes at its old place from the top,
/// clamped. A song stopped within [endGuardSec] of its end resumes at the next one, or at the top of the last.
enum WidgetResume {
    static let endGuardSec: Double = 5

    struct Start: Equatable {
        var index: Int
        var sec: Double
    }

    /// [ids] and [durations] (seconds; 0 = unknown) of the songs read again, in order. Nil when there are none.
    static func start(_ r: WidgetSnapshot.Resume, ids: [String], durations: [Double]) -> Start? {
        guard !ids.isEmpty else { return nil }
        guard let at = r.trackId.flatMap({ id in ids.firstIndex(of: id) }) else {
            return Start(index: min(max(r.trackIndex, 0), ids.count - 1), sec: 0)
        }
        let known = at < durations.count ? durations[at] : 0
        let length = known > 0 ? known : r.durationSec
        let nearEnd = length > 0 && r.positionSec >= length - endGuardSec
        if nearEnd { return Start(index: at < ids.count - 1 ? at + 1 : at, sec: 0) }
        return Start(index: at, sec: max(0, r.positionSec))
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
    /// The Inbox widget's keys (Android #530): Library › Inbox, then the add panel at that way's place.
    case inbox(InboxWay)
    /// Continue playing while a song is loaded: Now Playing.
    case nowPlaying
    case app

    /// A way into the Inbox from its widget: the add panel (`add`, the Lock Screen's), or straight to one of its
    /// places. `paste` and `scan` are the keys of widgets drawn before Inbox v3: they go where those things are now.
    enum InboxWay: String, Sendable, CaseIterable {
        case add, image, identify, text, paste, scan

        /// The widget's keys, in order (Android InboxWidget): a picture, 听歌识曲, a link or some words.
        static let keys: [InboxWay] = [.image, .identify, .text]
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
