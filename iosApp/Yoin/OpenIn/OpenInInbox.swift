import Foundation

/// The share extension's hand-off (App Review-safe, public API only): the extension keeps what was shared in the
/// App Group and says so; Yoin takes it the next time it comes to the front (or at once, when it is already in
/// front, through a Darwin notification) and saves it to the Inbox (`ShareToInbox`, Android #493 / YOI-46).
/// Shares wait in a small queue ([enqueue] / [takeQueued]) for up to [queueMaxAge], so several made while Yoin is
/// closed are all kept. Shared by the app and the extension (YoinShare). [put] / [take] are the older single slot
/// (a share from the previous extension, still taken once).
enum OpenInInbox {
    static let appGroup = "group.com.gpo.yoin"
    static let textKey = "openIn.sharedText"
    static let atKey = "openIn.sharedAt"
    /// Older than this, a share left behind (Yoin not opened) is dropped, not acted on.
    static let maxAge: TimeInterval = 10 * 60
    /// Posted by the extension after it saved a share: a Yoin already in front takes it now.
    static let darwinNotification = "com.gpo.yoin.openIn.shared"

    static var defaults: UserDefaults? { UserDefaults(suiteName: appGroup) }

    static func put(_ text: String, now: Date = Date(), into defaults: UserDefaults? = OpenInInbox.defaults) {
        defaults?.set(String(text.prefix(4000)), forKey: textKey)
        defaults?.set(now.timeIntervalSince1970, forKey: atKey)
    }

    /// The waiting share, removed as it is read; nil when none or too old.
    static func take(now: Date = Date(), from defaults: UserDefaults? = OpenInInbox.defaults) -> String? {
        guard let defaults, let text = defaults.string(forKey: textKey) else { return nil }
        let at = defaults.double(forKey: atKey)
        defaults.removeObject(forKey: textKey)
        defaults.removeObject(forKey: atKey)
        return now.timeIntervalSince1970 - at <= maxAge ? text : nil
    }

    // MARK: Inbox queue (Share to Yoin saves to the Inbox)

    static let queueKey = "openIn.inboxShares"
    /// At most this many shares wait (the oldest goes first).
    static let queueLimit = 20
    /// A share left this long without Yoin being opened is dropped.
    static let queueMaxAge: TimeInterval = 30 * 24 * 60 * 60

    struct Queued: Codable, Equatable {
        var text: String
        var at: TimeInterval
    }

    /// The extension: keeps [text] for the Inbox.
    static func enqueue(_ text: String, now: Date = Date(), into defaults: UserDefaults? = OpenInInbox.defaults) {
        guard let defaults else { return }
        var queue = queued(defaults)
        queue.append(Queued(text: String(text.prefix(4000)), at: now.timeIntervalSince1970))
        save(Array(queue.suffix(queueLimit)), defaults)
    }

    /// The app: every waiting share's text, oldest first, removed as it is read (and the older slot's, if any).
    static func takeQueued(now: Date = Date(), from defaults: UserDefaults? = OpenInInbox.defaults) -> [String] {
        guard let defaults else { return [] }
        let queue = queued(defaults).filter { now.timeIntervalSince1970 - $0.at <= queueMaxAge }
        defaults.removeObject(forKey: queueKey)
        return queue.map(\.text) + [take(now: now, from: defaults)].compactMap { $0 }
    }

    private static func queued(_ defaults: UserDefaults) -> [Queued] {
        guard let data = defaults.data(forKey: queueKey) else { return [] }
        return (try? JSONDecoder().decode([Queued].self, from: data)) ?? []
    }

    private static func save(_ queue: [Queued], _ defaults: UserDefaults) {
        defaults.set(try? JSONEncoder().encode(queue), forKey: queueKey)
    }

    /// What the extension can say about a shared link without Yoin's parser (it carries none of Yoin's code): the
    /// service by the host, the kind by the path. nil when it doesn't look like a music link; Yoin's own parser
    /// decides later.
    struct Glance: Equatable {
        enum Kind: String { case song, album, playlist, artist }
        var service: String
        var kind: Kind?
    }

    static func glance(_ text: String) -> Glance? {
        let detector = try? NSDataDetector(types: NSTextCheckingResult.CheckingType.link.rawValue)
        let range = NSRange(text.startIndex..., in: text)
        let urls = detector?.matches(in: text, range: range).compactMap(\.url) ?? []
        for url in urls {
            guard let host = url.host?.lowercased() else { continue }
            let path = url.path.lowercased()
            let query = url.query?.lowercased() ?? ""
            let service: String
            switch true {
            case host.hasSuffix("spotify.com") || host == "spotify.link": service = "Spotify"
            case host.hasSuffix("music.apple.com"): service = "Apple Music"
            case host.hasSuffix("tidal.com"): service = "TIDAL"
            case host.hasSuffix("qobuz.com"): service = "Qobuz"
            case host.hasSuffix("y.qq.com"): service = "QQ"
            case host.hasSuffix("music.163.com") || host.hasSuffix("163cn.tv"): service = "NetEase"
            case host.hasSuffix("music.amazon.com") || host.hasPrefix("music.amazon."): service = "Amazon Music"
            case host.hasSuffix("music.line.me"): service = "LINE MUSIC"
            case host.hasSuffix("deezer.com") || host == "deezer.page.link": service = "Deezer"
            default: continue
            }
            let kind: Glance.Kind?
            if path.contains("/playlist") { kind = .playlist }
            else if path.contains("/artist") || path.contains("singer") { kind = .artist }
            else if path.contains("/album") { kind = query.contains("i=") ? .song : .album }
            else if path.contains("/track") || path.contains("/song") { kind = .song }
            else { kind = nil }
            return Glance(service: service, kind: kind)
        }
        return nil
    }

    /// The extension: tell a running Yoin a share is waiting.
    static func postShared() {
        CFNotificationCenterPostNotification(CFNotificationCenterGetDarwinNotifyCenter(),
                                             CFNotificationName(darwinNotification as CFString), nil, nil, true)
    }
}
