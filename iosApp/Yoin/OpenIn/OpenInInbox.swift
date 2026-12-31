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

    // MARK: Audio files (Inbox phase 2)

    static let filesKey = "openIn.inboxFiles"
    /// The extension's copies wait here (the App Group's container) until Yoin moves them into its own Inbox folder.
    static let incomingFolder = "InboxIncoming"

    /// An audio file the extension copied for the Inbox: its copy's name in [incomingFolder] and the name it was
    /// shared under.
    struct QueuedFile: Codable, Equatable {
        var copy: String
        var name: String
        var at: TimeInterval
        /// Which share it came with: its pictures are one entry (YOI-226). Nil: alone.
        var share: String?
    }

    /// A file waiting, where it is now.
    struct IncomingFile: Equatable {
        var url: URL
        var name: String
        var share: String?

        var isImage: Bool { url.lastPathComponent.hasPrefix(OpenInInbox.imagePrefix) }
    }

    /// A picture's copy is named with this (YOI-97): the app takes it in as a picture, not as audio.
    static let imagePrefix = "image-"
    /// The most pictures one share keeps (Android InboxImages.MAX_PER_SHARE).
    static let maxImages = 30

    /// The audio formats the Inbox keeps and iOS plays, by extension (Android's set without Ogg and Opus).
    static let audioFormats: Set<String> = ["mp3", "m4a", "aac", "flac", "wav", "alac", "aif", "aiff", "caf"]
    /// Audio Android keeps that iOS can't play: refused with a word of why ("iOS 暂不支持这种格式").
    static let unsupportedAudioFormats: Set<String> = ["ogg", "oga", "opus"]
    /// The largest file kept (a long lossless live set fits; Android MAX_BYTES).
    static let maxAudioBytes: Int64 = 600 * 1024 * 1024

    static var incomingDirectory: URL? {
        FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: appGroup)?
            .appendingPathComponent(incomingFolder, isDirectory: true)
    }

    /// The extension: keeps [copy] (already in [incomingDirectory]) for the Inbox, shared as [name] with the others of
    /// [share]. The files of the last [queueLimit] shares wait.
    static func enqueueFile(copy: String, name: String, share: String? = nil, now: Date = Date(),
                            into defaults: UserDefaults? = OpenInInbox.defaults) {
        guard let defaults else { return }
        var queue = queuedFiles(defaults)
        queue.append(QueuedFile(copy: copy, name: name, at: now.timeIntervalSince1970, share: share))
        var shares = Set<String>()
        let waiting = queue.reversed().prefix { shares.insert($0.share ?? $0.copy).inserted ? shares.count <= queueLimit : true }
        defaults.set(try? JSONEncoder().encode(Array(waiting.reversed())), forKey: filesKey)
    }

    /// The app: every waiting file, oldest first, removed from the queue as it is read (the copies stay where they
    /// are until the app moves them). Copies no longer there are skipped.
    static func takeQueuedFiles(now: Date = Date(), from defaults: UserDefaults? = OpenInInbox.defaults,
                                directory: URL? = OpenInInbox.incomingDirectory) -> [IncomingFile] {
        guard let defaults, let directory else { return [] }
        let queue = queuedFiles(defaults)
        defaults.removeObject(forKey: filesKey)
        return queue.compactMap { file in
            guard !file.copy.contains("/") else { return nil }
            let url = directory.appendingPathComponent(file.copy)
            guard now.timeIntervalSince1970 - file.at <= queueMaxAge, FileManager.default.fileExists(atPath: url.path) else {
                try? FileManager.default.removeItem(at: url)
                return nil
            }
            return IncomingFile(url: url, name: file.name, share: file.share)
        }
    }

    private static func queuedFiles(_ defaults: UserDefaults, key: String = filesKey) -> [QueuedFile] {
        guard let data = defaults.data(forKey: key) else { return [] }
        return (try? JSONDecoder().decode([QueuedFile].self, from: data)) ?? []
    }

    /// The app's own list (the extension never writes it): pictures out of the queue that are still being read for a
    /// code, so that one Yoin was closed over isn't lost.
    static let readingKey = "openIn.readingFiles"

    /// [file] is being read from now on, until [doneReading].
    static func startReading(_ file: IncomingFile, now: Date = Date(), in defaults: UserDefaults? = OpenInInbox.defaults) {
        guard let defaults else { return }
        let entry = QueuedFile(copy: file.url.lastPathComponent, name: file.name, at: now.timeIntervalSince1970, share: file.share)
        defaults.set(try? JSONEncoder().encode(queuedFiles(defaults, key: readingKey) + [entry]), forKey: readingKey)
    }

    /// [file] is kept, as itself or as what its code names.
    static func doneReading(_ file: IncomingFile, in defaults: UserDefaults? = OpenInInbox.defaults) {
        guard let defaults else { return }
        let left = queuedFiles(defaults, key: readingKey).filter { $0.copy != file.url.lastPathComponent }
        if left.isEmpty { defaults.removeObject(forKey: readingKey) } else { defaults.set(try? JSONEncoder().encode(left), forKey: readingKey) }
    }

    /// The pictures whose reading never ended (Yoin was closed over it), but for [busy], the ones being read right now.
    static func leftReading(except busy: Set<String>, in defaults: UserDefaults? = OpenInInbox.defaults,
                            directory: URL? = OpenInInbox.incomingDirectory) -> [IncomingFile] {
        guard let defaults, let directory else { return [] }
        return queuedFiles(defaults, key: readingKey).compactMap { file in
            guard !busy.contains(file.copy), !file.copy.contains("/") else { return nil }
            let left = IncomingFile(url: directory.appendingPathComponent(file.copy), name: file.name, share: file.share)
            guard FileManager.default.fileExists(atPath: left.url.path) else {
                doneReading(left, in: defaults)
                return nil
            }
            return left
        }
    }

    // MARK: Own servers (Inbox phase 2)

    /// The hosts of the listener's own Subsonic / Navidrome servers (no addresses, users or keys): the extension says
    /// "Already in your library" for a share link from one of them.
    static let ownHostsKey = "openIn.ownHosts"

    static func setOwnHosts(_ hosts: Set<String>, into defaults: UserDefaults? = OpenInInbox.defaults) {
        defaults?.set(hosts.sorted(), forKey: ownHostsKey)
    }

    static func ownHosts(from defaults: UserDefaults? = OpenInInbox.defaults) -> Set<String> {
        Set(defaults?.stringArray(forKey: ownHostsKey) ?? [])
    }

    /// A Navidrome public share link's or web-app link's host as the extension tells it without Yoin's parser
    /// (`…/share/<id>` or `…/app/#/album/…`): [login] when it needs a login. nil when [text] holds neither.
    static func navidromeGlance(_ text: String) -> (host: String, login: Bool)? {
        let detector = try? NSDataDetector(types: NSTextCheckingResult.CheckingType.link.rawValue)
        let range = NSRange(text.startIndex..., in: text)
        for url in detector?.matches(in: text, range: range).compactMap(\.url) ?? [] {
            guard let host = url.host?.lowercased(), ["http", "https"].contains(url.scheme?.lowercased() ?? "") else { continue }
            let parts = url.path.split(separator: "/").map(String.init)
            if let at = parts.lastIndex(of: "share"), at + 1 < parts.count,
               !["s", "d", "img", "static", "assets", "app"].contains(parts[at + 1]),
               parts.count - at - 2 <= 1 {
                return (host, false)
            }
            if url.absoluteString.contains("/app/#/") { return (host, true) }
        }
        return nil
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
