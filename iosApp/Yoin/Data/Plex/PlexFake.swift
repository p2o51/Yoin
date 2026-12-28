#if DEBUG
import Foundation
import Network
import UIKit
import os

/// plex.tv and one or two Plex Media Servers in one process, with made-up accounts and a made-up library, for the tests
/// and for looking at the app without a Plex server (`-plexFake YES`). It checks tokens as they do, remembers all it is
/// asked, and makes its own pictures and sounds. Debug builds only.
final class PlexFake: @unchecked Sendable {
    struct Seen: Sendable, CustomStringConvertible {
        var method: String
        var path: String
        var query: [String: String]
        var headers: [String: String]
        var token: String? { headers["x-plex-token"] }
        var range: String? { headers["range"] }
        var description: String { "\(method) \(path) \(query)" }
    }

    struct Reply: Sendable {
        var status = 200
        var headers: [String: String] = [:]
        var body = Data()
        /// Chunked, without a length, as a transcode comes.
        var chunked = false
        /// The connection is cut after this many bytes of [body].
        var cutAfter: Int?
        /// Bytes a second; nil as fast as it goes.
        var rate: Int?

        static func json(_ text: String) -> Reply {
            Reply(headers: ["Content-Type": "application/json"], body: Data(text.utf8))
        }
        static func status(_ code: Int) -> Reply { Reply(status: code) }
    }

    struct Server: Sendable {
        var id: String
        var name: String
        /// Addresses as plex.tv lists them: uri, "local" / "remote" / "relay". Empty: this fake's own.
        var connections: [(uri: String, kind: String)] = []
    }

    struct Setup: Sendable {
        var accountToken = "account-token-1"
        /// What the server takes now, and what plex.tv says it takes.
        var serverToken = "server-token-1"
        var listedToken = "server-token-1"
        /// Whether the user finished on Plex's page, and whether the PIN is still known.
        var signedIn = true
        var pinGone = false
        var userId = "user-uuid-1"
        var userTitle = "Mira"
        var servers = [Server(id: PlexFake.serverId, name: "Attic")]
        var libraries = [("3", "Music")]
        /// Files are only sent converted, as over a relay.
        var convertsOnly = false
        /// Answers in place of the fake's own.
        var instead: (@Sendable (Seen) -> Reply?)?
        /// The converted stream is cut after this many bytes, once per entry.
        var cuts: [Int] = []
        var streamRate: Int?
    }

    static let serverId = "0123456789abcdef0123456789abcdef01234567"
    static let otherServerId = "fedcba9876543210fedcba9876543210fedcba98"
    static let otherPath = "/other"
    static func rawId(_ key: String) -> String { "\(serverId)_\(key)" }

    /// `-plexFake YES`: the one this launch plays with.
    static let launched: PlexFake? = {
        guard UserDefaults.standard.bool(forKey: "plexFake") else { return nil }
        let fake = PlexFake()
        fake.edit { setup in
            if UserDefaults.standard.bool(forKey: "plexFakeTwo") {
                setup.servers = [Server(id: serverId, name: "Attic"), Server(id: otherServerId, name: "Studio")]
                setup.libraries = [("3", "Music"), ("5", "Vinyl")]
            }
            setup.convertsOnly = UserDefaults.standard.bool(forKey: "plexFakeConverts")
        }
        return fake
    }()

    private let listener: NWListener
    private let stopped = DispatchSemaphore(value: 0)
    private let queue = DispatchQueue(label: "plex-fake")
    private let state = OSAllocatedUnfairLock(initialState: (setup: Setup(), seen: [Seen](), open: [NWConnection](), over: false))
    let library: PlexFakeLibrary

    init(library: PlexFakeLibrary = .demo) {
        self.library = library
        let options = NWParameters.tcp
        // This very address: on any other the port may be some other program's here.
        options.requiredLocalEndpoint = .hostPort(host: "127.0.0.1", port: .any)
        listener = try! NWListener(using: options)
        let ready = DispatchSemaphore(value: 0)
        listener.stateUpdateHandler = { [stopped] in
            if case .ready = $0 { ready.signal() }
            if case .cancelled = $0 { stopped.signal() }
        }
        listener.newConnectionHandler = { [weak self] connection in
            guard let self, !state.withLock({ $0.over }) else { return connection.cancel() }
            state.withLock { $0.open.append(connection) }
            connection.start(queue: DispatchQueue(label: "plex-fake-connection"))
            self.read(connection, Data())
        }
        listener.start(queue: queue)
        ready.wait()
    }

    deinit { stop() }

    var url: URL { URL(string: "http://127.0.0.1:\(listener.port!.rawValue)")! }
    var seen: [Seen] { state.withLock { $0.seen } }
    func asked(_ path: String) -> [Seen] { seen.filter { $0.path == path } }
    func forget() { state.withLock { $0.seen = [] } }
    func edit(_ change: @Sendable (inout Setup) -> Void) { state.withLock { change(&$0.setup) } }
    var setup: Setup { state.withLock { $0.setup } }

    func stop() {
        guard state.withLock({ s in defer { s.over = true }; return !s.over }) else { return }
        listener.cancel()
        // Another may get the same port, and must be the only one there.
        _ = stopped.wait(timeout: .now() + 2)
        state.withLock { s in
            s.open.forEach { $0.cancel() }
            s.open = []
        }
    }

    func credentials(token: String? = nil, uri: String? = nil, kind: String = "LOCAL") -> PlexCredentials {
        let s = setup
        return PlexCredentials(accountToken: s.accountToken, userId: s.userId, userName: s.userTitle,
                               server: .init(id: Self.serverId, name: "Attic", accessToken: token ?? s.serverToken,
                                             connections: [.init(uri: uri ?? url.absoluteString, kind: kind)]),
                               libraryId: "3", libraryTitle: "Music")
    }

    // MARK: HTTP

    private func read(_ c: NWConnection, _ before: Data) {
        c.receive(minimumIncompleteLength: 1, maximumLength: 65_536) { [weak self] data, _, done, error in
            guard let self, let data, error == nil else { return c.cancel() }
            var all = before + data
            while let end = all.range(of: Data("\r\n\r\n".utf8)) {
                let head = String(decoding: all[all.startIndex..<end.lowerBound], as: UTF8.self)
                all = Data(all[end.upperBound...])
                guard let seen = Self.parse(head) else { return c.cancel() }
                state.withLock { $0.seen.append(seen) }
                send(answer(seen), to: c)
            }
            if done { c.cancel() } else { read(c, all) }
        }
    }

    private static func parse(_ head: String) -> Seen? {
        let lines = head.components(separatedBy: "\r\n")
        let first = lines[0].split(separator: " ")
        guard first.count >= 2, let c = URLComponents(string: String(first[1])) else { return nil }
        var headers: [String: String] = [:]
        for line in lines.dropFirst() {
            guard let colon = line.firstIndex(of: ":") else { continue }
            headers[line[..<colon].lowercased()] = line[line.index(after: colon)...].trimmingCharacters(in: .whitespaces)
        }
        let query = Dictionary((c.queryItems ?? []).map { ($0.name, $0.value ?? "") }, uniquingKeysWith: { $1 })
        return Seen(method: String(first[0]), path: c.path, query: query, headers: headers)
    }

    private func send(_ r: Reply, to c: NWConnection) {
        var head = "HTTP/1.1 \(r.status) X\r\n"
        for (name, value) in r.headers { head += "\(name): \(value)\r\n" }
        head += r.chunked ? "Transfer-Encoding: chunked\r\n\r\n" : "Content-Length: \(r.body.count)\r\n\r\n"
        c.send(content: Data(head.utf8), completion: .contentProcessed { _ in })
        guard r.chunked || r.cutAfter != nil || r.rate != nil else {
            c.send(content: r.body, completion: .contentProcessed { _ in })
            return
        }
        pump(r, from: 0, to: c)
    }

    private func pump(_ r: Reply, from: Int, to c: NWConnection) {
        let end = min(r.cutAfter ?? r.body.count, r.body.count)
        guard from < end else {
            if end < r.body.count { return c.forceCancel() }
            if r.chunked { c.send(content: Data("0\r\n\r\n".utf8), completion: .contentProcessed { _ in }) }
            return
        }
        let to = min(end, from + (r.rate.map { max(1, $0 / 20) } ?? 32_768))
        var piece = Data()
        if r.chunked { piece += Data((String(to - from, radix: 16) + "\r\n").utf8) }
        piece += r.body[from..<to]
        if r.chunked { piece += Data("\r\n".utf8) }
        c.send(content: piece, completion: .contentProcessed { [weak self] error in
            guard let self, error == nil else { return }
            if r.rate != nil {
                queue.asyncAfter(deadline: .now() + 0.05) { self.pump(r, from: to, to: c) }
            } else {
                pump(r, from: to, to: c)
            }
        })
    }

    // MARK: Answers

    private func answer(_ asked: Seen) -> Reply {
        let s = setup
        var seen = asked, id = Self.serverId
        // The second server lives under a path of the first one's address.
        if seen.path.hasPrefix(Self.otherPath + "/") {
            seen.path.removeFirst(Self.otherPath.count)
            id = Self.otherServerId
        }
        if let own = s.instead?(asked) { return own }
        if seen.path.hasPrefix("/api/v2/") { return plexTv(seen, s) }
        if seen.path == "/identity" { return container(#""machineIdentifier":"\#(id)""#) }
        guard seen.token == s.serverToken else { return .status(401) }
        return media(seen, s)
    }

    private func plexTv(_ seen: Seen, _ s: Setup) -> Reply {
        func mine(_ body: String) -> Reply { seen.token == s.accountToken ? .json(body) : .status(401) }
        switch seen.path.dropFirst("/api/v2/".count) {
        case "pins": return .json(#"{"id":77,"code":"pin-code","expiresIn":1800,"authToken":null}"#)
        case "pins/77":
            if s.pinGone { return .status(404) }
            return .json(#"{"id":77,"code":"pin-code","authToken":\#(s.signedIn ? "\"\(s.accountToken)\"" : "null")}"#)
        case "user": return mine(#"{"uuid":"\#(s.userId)","username":"mira","title":"\#(s.userTitle)"}"#)
        case "resources":
            return mine("[" + s.servers.map { server in
                let list = server.connections.isEmpty ? [(uri: url.absoluteString + (server.id == Self.otherServerId ? Self.otherPath : ""), kind: "local")] : server.connections
                let connections = list.map { #"{"uri":"\#($0.uri)","local":\#($0.kind == "local"),"relay":\#($0.kind == "relay")}"# }
                return #"{"name":"\#(server.name)","clientIdentifier":"\#(server.id)","provides":"server","owned":true,"#
                    + #""accessToken":"\#(s.listedToken)","connections":[\#(connections.joined(separator: ","))]}"#
            }.joined(separator: ",") + "]")
        default: return .status(404)
        }
    }

    private func media(_ seen: Seen, _ s: Setup) -> Reply {
        let l = library
        let parts = seen.path.split(separator: "/").map(String.init)
        switch seen.path {
        case "/library/sections/all":
            return container(#""Directory":["# + s.libraries.map { #"{"key":"\#($0.0)","type":"artist","title":"\#($0.1)"}"# }
                .joined(separator: ",") + "]")
        case "/playlists": return page(seen, l.playlists.map(l.json))
        case "/hubs/search":
            let q = (seen.query["query"] ?? "").lowercased(), limit = Int(seen.query["limit"] ?? "") ?? 20
            func hub(_ type: String, _ all: [String]) -> String {
                #"{"type":"\#(type)","more":"\#(all.count > limit ? 1 : 0)","Metadata":[\#(all.prefix(limit).joined(separator: ","))]}"#
            }
            return container(#""Hub":["# + [
                hub("artist", l.artists.filter { $0.name.lowercased().contains(q) }.map(l.json)),
                hub("album", l.albums.filter { $0.title.lowercased().contains(q) }.map(l.json)),
                hub("track", l.songs.filter { ($0.title ?? "").lowercased().contains(q) }.map(l.json)),
            ].joined(separator: ",") + "]")
        case "/photo/:/transcode":
            return picture(seen.query["url"] ?? "", side: Int(seen.query["width"] ?? "") ?? 300)
        case "/music/:/transcode/universal/decision": return decision(seen, s)
        case "/music/:/transcode/universal/start.mp3": return convert(seen, s)
        case "/:/rate":
            l.rate(seen.query["key"] ?? "", seen.query["rating"].flatMap(Double.init))
            return .status(200)
        case "/:/scrobble": return l.has(seen.query["key"] ?? "") ? .status(200) : .status(404)
        default: break
        }
        if parts.count == 4, parts[0] == "library", parts[1] == "sections", parts[3] == "all" { return section(seen) }
        if parts.count >= 3, parts[0] == "library", parts[1] == "metadata" {
            if parts.last == "children" {
                let songs = l.songs.filter { $0.album == parts[2] }.map(l.json)
                return page(seen, songs.isEmpty ? l.albums.filter { $0.artist == parts[2] }.map(l.json) : songs)
            }
            return l.item(parts[2], full: true).map { container(#""Metadata":[\#($0)]"#) } ?? .status(404)
        }
        if parts.count >= 2, parts[0] == "playlists", let p = l.playlists.first(where: { $0.key == parts[1] }) {
            if parts.last == "items" { return page(seen, p.songs.compactMap { l.item($0, full: false) }) }
            return container(#""Metadata":[\#(l.json(p))]"#)
        }
        if parts.count == 3, parts[0] == "library", parts[1] == "streams" {
            return l.words[parts[2]].map { Reply(headers: ["Content-Type": "text/plain"], body: Data($0.utf8)) } ?? .status(404)
        }
        if parts.count == 5, parts[0] == "library", parts[1] == "parts", let song = l.song(parts[2]) {
            return ranged(l.sound(song), seen.range)
        }
        return .status(404)
    }

    private func section(_ seen: Seen) -> Reply {
        let l = library, order = seen.query["sort"] ?? ""
        func sorted<T>(_ all: [T], _ added: (T) -> Int, _ plays: (T) -> Int, _ rating: (T) -> Double?, _ name: (T) -> String) -> [T] {
            switch order {
            case "addedAt:desc": all.sorted { added($0) > added($1) }
            case "lastViewedAt:desc", "viewCount:desc": all.sorted { plays($0) > plays($1) }
            case "userRating:desc": all.sorted { rating($0) ?? -1 > rating($1) ?? -1 }
            default: all.sorted { name($0) < name($1) }
            }
        }
        switch seen.query["type"] {
        case "8": return page(seen, l.artists.sorted { $0.sort < $1.sort }.map(l.json))
        case "9":
            let mine = l.albums.filter { seen.query["artist.id"] == nil || $0.artist == seen.query["artist.id"] }
            return page(seen, sorted(mine, \.added, \.plays, { l.rating($0.key) }, \.title).map(l.json))
        default:
            return page(seen, sorted(l.songs, { $0.number }, { $0.plays }, { l.rating($0.key) }, { $0.title ?? "" }).map(l.json))
        }
    }

    private func decision(_ seen: Seen, _ s: Setup) -> Reply {
        let key = seen.query["path"]?.split(separator: "/").last.map(String.init) ?? ""
        guard let song = library.song(key) else { return .status(404) }
        if seen.query["directPlay"] == "1" {
            if s.convertsOnly { return container(#""generalDecisionCode":1001,"directPlayDecisionCode":3000"#) }
            return container(#""generalDecisionCode":1000,"directPlayDecisionCode":1000,"Metadata":[{"ratingKey":"\#(key)","Media":[{"Part":[{"key":"\#(library.partKey(song))","decision":"directplay"}]}]}]"#)
        }
        return container(#""generalDecisionCode":1001,"transcodeDecisionCode":1001,"Metadata":[{"ratingKey":"\#(key)","duration":\#(song.durationMs)}]"#)
    }

    /// The song from its `offset` on as an mp3 whose bit rate changes from frame to frame.
    private func convert(_ seen: Seen, _ s: Setup) -> Reply {
        let key = seen.query["path"]?.split(separator: "/").last.map(String.init) ?? ""
        guard let song = library.song(key) else { return .status(404) }
        let offset = Double(seen.query["offset"] ?? "") ?? 0
        let cut = state.withLock { s in s.setup.cuts.isEmpty ? nil : s.setup.cuts.removeFirst() }
        return Reply(headers: ["Content-Type": "audio/mpeg"],
                     body: PlexFakeSound.mp3(seconds: max(0, Double(song.durationMs) / 1000 - offset)),
                     chunked: true, cutAfter: cut, rate: s.streamRate)
    }

    private func ranged(_ all: Data, _ range: String?) -> Reply {
        var headers = ["Accept-Ranges": "bytes", "Content-Type": "audio/wav"]
        guard let range, range.hasPrefix("bytes=") else { return Reply(headers: headers, body: all) }
        let ends = range.dropFirst(6).split(separator: "-", omittingEmptySubsequences: false).map { Int($0) }
        let from = ends.first.flatMap { $0 } ?? 0
        guard from < all.count else { return Reply(status: 416, headers: ["Content-Range": "bytes */\(all.count)"]) }
        let to = min(ends.count > 1 ? ends[1] ?? all.count - 1 : all.count - 1, all.count - 1)
        headers["Content-Range"] = "bytes \(from)-\(to)/\(all.count)"
        return Reply(status: 206, headers: headers, body: all.subdata(in: from..<(to + 1)))
    }

    private func picture(_ path: String, side: Int) -> Reply {
        Reply(headers: ["Content-Type": "image/png"], body: PlexFakeSound.cover(path, side: min(side, 600)))
    }

    private func page(_ seen: Seen, _ items: [String]) -> Reply {
        let start = seen.headers["x-plex-container-start"].flatMap(Int.init) ?? 0
        let size = seen.headers["x-plex-container-size"].flatMap(Int.init) ?? items.count
        let some = items.dropFirst(start).prefix(size)
        return container(#""offset":\#(start),"totalSize":\#(items.count),"size":\#(some.count),"Metadata":[\#(some.joined(separator: ","))]"#)
    }

    private func container(_ inner: String) -> Reply { .json(#"{"MediaContainer":{\#(inner)}}"#) }
}
#endif
