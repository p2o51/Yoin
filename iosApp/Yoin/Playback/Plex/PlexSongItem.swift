import AVFoundation
import YoinShared

/// One Plex song in the player: what its server sends is found out when AVFoundation first asks for bytes. The file as
/// it is goes through the stream cache under a name of its own; an mp3 made on the way isn't kept.
@MainActor
final class PlexSongItem {
    enum State: Equatable { case opening, file, mp3 }

    let song: PlexUrls.Song
    let url: URL
    let pin: PlexSongStreams.Pin
    /// Read front to back, not played (Sing): an mp3 that breaks off isn't joined to another conversion.
    private let readsOnce: Bool
    /// Where in the song the player was asked to begin.
    let startSec: Double
    private(set) var state: State = .opening
    /// What the player's clock counts from: an mp3 begins where it was asked to.
    private(set) var baseSec: Double
    /// The song's length, as the server said it with an mp3.
    private(set) var durationSec: Double?
    private(set) var error: PlexError?
    /// Halfway the server sends the song another way: the two halves make no song, so it is opened anew.
    private(set) var mustReopen = false
    /// The server has said how it sends the song; called before the player gets a byte.
    var onOpened: ((PlexSongItem) -> Void)?
    /// All of an mp3 is here: where the player's own clock should stop.
    var onEndKnown: ((Double) -> Void)?

    private let streams: PlexSongStreams
    private var opened: PlexSongStreams.Opened?
    private let loader: PlexSongLoader

    init?(url: URL, startSec: Double, pin: PlexSongStreams.Pin? = nil, streams: PlexSongStreams, readsOnce: Bool = false) {
        guard let song = PlexUrls.song(of: url) else { return nil }
        self.song = song
        self.url = url
        self.pin = pin ?? streams.pin(song)
        self.startSec = startSec
        self.streams = streams
        self.readsOnce = readsOnce
        baseSec = startSec
        loader = PlexSongLoader(queue: streams.cache.queue)
        loader.begin = { [weak self] in Task { @MainActor in await self?.open() } }
    }

    func makeAsset() -> AVURLAsset { CachedAudio.asset(for: url, servedBy: loader, on: streams.cache.queue) }

    /// Reads the song without a player.
    func read(_ request: any CacheLoadingRequest & Sendable) { streams.cache.queue.async { [loader] in loader.add(request) } }

    /// Another item plays the song from here on: ends its connections at once.
    func close() { streams.cache.queue.async { [loader] in loader.close() } }

    /// The engine holds playback on such a failure; any other is this song's own, and the next one plays.
    var failureIsNetwork: Bool {
        guard let error else { return false }
        return switch error.kind {
        case .unauthorized, .unreachable, .noSecureConnection: true
        // One song the server stumbles over isn't the server's end.
        case .http: error.isTransient && error.httpStatus != 500
        default: error.isTransient
        }
    }

    // MARK: Opening

    private func open() async {
        // A song on the device needs no server.
        if !pin.converted, streams.isStored(song) { return serveFile() }
        do {
            var attempt = 0
            while opened == nil {
                do {
                    opened = try await streams.open(song, pin, atSec: startSec)
                } catch let error as PlexError where error.isTransient && attempt < 2 {
                    attempt += 1
                    try await Self.wait(attempt)
                }
            }
        } catch {
            return fail(PlexError(error) ?? PlexError(kind: .network))
        }
        guard let opened else { return }
        if opened.stream.transcoded { serveMp3(opened) } else { serveFile() }
    }

    private func serveFile() {
        state = .file
        baseSec = 0
        onOpened?(self)
        let upstream = PlexFileUpstream(item: self, net: streams.sessions.net, queue: streams.cache.queue)
        let (key, url, cache) = (song.fileCacheKey, url, streams.cache)
        loader.serve { AudioCacheLoader(key: key, origin: url, sequential: false, cache: cache, upstream: upstream) }
    }

    private func serveMp3(_ opened: PlexSongStreams.Opened) {
        guard let request = streams.sessions.net.request(opened.stream.address) else { return fail(PlexError(kind: .parse)) }
        state = .mp3
        baseSec = opened.startsAtSec
        durationSec = opened.durationSec ?? song.durationMs.map { Double($0) / 1000 }
        onOpened?(self)
        let (net, queue, expected) = (streams.sessions.net, streams.cache.queue, readsOnce ? nil : durationSec.map { $0 - baseSec })
        loader.serve {
            PlexMp3Loader(request, net: net, queue: queue, expectedSec: expected,
                          again: { [weak self] error, attempt, sec in
                              guard let self else { throw CancellationError() }
                              return try await self.mp3Request(after: error, attempt: attempt, atSec: sec)
                          },
                          ended: { [weak self] sec in Task { @MainActor in self?.onEndKnown?(sec) } },
                          failed: { [weak self] error in Task { @MainActor in self?.error = error } })
        }
    }

    private func fail(_ error: PlexError) {
        self.error = error
        loader.fail(error)
    }

    // MARK: Going on

    struct Way {
        var request: URLRequest
        var opened: PlexSongStreams.Opened
    }

    /// The way to the file as it is now.
    func fileRequest() async throws -> Way {
        if let opened, await streams.isCurrent(opened) { return try way(opened) }
        return try await openAgain(atSec: 0)
    }

    /// Another way to the song after [error], from [atSec] of this stream on. [used]: the one that failed (a file is read
    /// by several requests at once, and another may have found the new way already).
    func request(after error: PlexError, attempt: Int, used: PlexSongStreams.Opened?, atSec: Double) async throws -> Way {
        do {
            guard let failed = used ?? opened, attempt <= 4 else { throw error }
            if let used, let opened, opened.stream !== used.stream { return try way(opened) }
            switch error.kind {
            case .http where error.httpStatus == 500 && failed.stream.asDownload() != nil:
                // A file just added, which the server can't stream yet.
                opened = PlexSongStreams.Opened(session: failed.session, client: failed.client, stream: failed.stream.asDownload()!)
                return try way(opened!)
            case .unauthorized:
                guard try await failed.session.recover(failed.client, error) else { throw error }
            case .network, .timeout:
                _ = try await failed.session.recover(failed.client, error)
                if attempt > 1 { try await Self.wait(attempt - 1) }
            case .notFound where attempt == 1:
                // Tagged again or replaced, a file gets another address.
                let before = failed.stream.address.url
                let now = try await openAgain(atSec: atSec)
                if state == .file, now.opened.stream.address.url == before { throw error }
                return now
            case .maintenance, .rateLimited, .http where error.isTransient:
                try await Self.wait(attempt)
            default:
                throw error
            }
            return try await openAgain(atSec: atSec)
        } catch {
            let failure = PlexError(error) ?? PlexError(kind: .network)
            if !(error is CancellationError) { self.error = failure }
            throw failure
        }
    }

    private func mp3Request(after error: PlexError, attempt: Int, atSec: Double) async throws -> URLRequest {
        if readsOnce { throw error }
        return try await request(after: error, attempt: attempt, used: nil, atSec: atSec).request
    }

    private func openAgain(atSec: Double) async throws -> Way {
        var now = try await streams.open(song, pin, atSec: state == .mp3 ? baseSec + atSec : 0)
        guard now.stream.transcoded == (state == .mp3) else {
            mustReopen = true
            throw PlexError(kind: .playbackRefused, message: "The Plex server changed how it sends this song")
        }
        // Its new address may still be the one that only downloads.
        if let opened, opened.client === now.client, opened.stream.address.url.contains("download=1"),
           let download = now.stream.asDownload() { now.stream = download }
        opened = now
        return try way(now)
    }

    private func way(_ opened: PlexSongStreams.Opened) throws -> Way {
        guard let request = streams.sessions.net.request(opened.stream.address) else { throw PlexError(kind: .parse) }
        return Way(request: request, opened: opened)
    }

    private static func wait(_ attempt: Int) async throws { try await Task.sleep(for: .milliseconds(500 << min(attempt - 1, 3))) }
}

/// Holds AVFoundation's requests until the server has said how it sends the song, then passes them to the one that can
/// answer. Everything but [serve], [fail] and [begin] runs on [queue].
final class PlexSongLoader: CacheRequestServer, @unchecked Sendable {
    private let queue: DispatchQueue
    /// Set before the player sees the song: asks the server, once.
    var begin: () -> Void = {}
    private var begun = false
    private var server: (any CacheRequestServer & Sendable)?
    private var waiting: [CacheLoadingRequest] = []
    private var error: PlexError?
    private var closed = false

    init(queue: DispatchQueue) { self.queue = queue }

    func serve(_ make: @escaping @Sendable () -> any CacheRequestServer & Sendable) {
        queue.async { [self] in
            guard !closed else { return }
            let made = make()
            server = made
            waiting.forEach(made.add)
            waiting = []
        }
    }

    func fail(_ error: PlexError) {
        queue.async { [self] in
            self.error = error
            for r in waiting where !r.isDone { r.fail(error) }
            waiting = []
        }
    }

    func add(_ request: CacheLoadingRequest) {
        if closed { return request.fail(CancellationError()) }
        if let error { return request.fail(error) }
        if let server { return server.add(request) }
        waiting.append(request)
        if !begun {
            begun = true
            begin()
        }
    }

    func cancel(_ request: CacheLoadingRequest) {
        waiting.removeAll { $0 === request }
        server?.cancel(request)
    }

    func close() {
        closed = true
        waiting = []
        server?.close()
        server = nil
    }
}

/// The file's bytes for the cache, from wherever the server is just now. A lost connection goes on at the byte reached.
final class PlexFileUpstream: CacheUpstream, @unchecked Sendable {
    private weak let item: PlexSongItem?
    private let codec: String?
    private let net: PlexNet
    private let queue: DispatchQueue

    @MainActor
    init(item: PlexSongItem, net: PlexNet, queue: DispatchQueue) {
        (self.item, codec, self.net, self.queue) = (item, item.song.codec, net, queue)
    }

    func fetch(_ url: URL, from offset: Int64?, onResponse: @escaping (UpstreamResponse) -> Void,
               onData: @escaping (Data) -> Void, onComplete: @escaping (Error?) -> Void) -> CacheUpstreamTask {
        let f = Fetch(item: item, codec: codec, net: net, queue: queue, next: offset ?? 0, onResponse: onResponse,
                      onData: onData, onComplete: onComplete)
        f.ask(after: nil)
        return f
    }

    /// Everything on [queue].
    private final class Fetch: CacheUpstreamTask, @unchecked Sendable {
        private weak let item: PlexSongItem?
        private let codec: String?
        private let net: PlexNet
        private let queue: DispatchQueue
        private var next: Int64
        private var total: Int64?
        private var answered = false
        private var attempt = 0
        private var opened: PlexSongStreams.Opened?
        private var transfer: PlexTransfer?
        private var cancelled = false
        private let onResponse: (UpstreamResponse) -> Void
        private let onData: (Data) -> Void
        private let onComplete: (Error?) -> Void

        init(item: PlexSongItem?, codec: String?, net: PlexNet, queue: DispatchQueue, next: Int64,
             onResponse: @escaping (UpstreamResponse) -> Void, onData: @escaping (Data) -> Void,
             onComplete: @escaping (Error?) -> Void) {
            (self.item, self.codec, self.net, self.queue, self.next) = (item, codec, net, queue, next)
            (self.onResponse, self.onData, self.onComplete) = (onResponse, onData, onComplete)
        }

        func cancel() {
            cancelled = true
            transfer?.cancel()
        }

        func ask(after error: PlexError?) {
            if error != nil { attempt += 1 }
            let (attempt, used) = (attempt, opened)
            Task { @MainActor in
                let way: Result<PlexSongItem.Way, PlexError>
                do {
                    guard let item else { throw CancellationError() }
                    way = .success(try await error == nil
                        ? item.fileRequest() : item.request(after: error!, attempt: attempt, used: used, atSec: 0))
                } catch {
                    way = .failure(PlexError(error) ?? PlexError(kind: .network))
                }
                queue.async { self.go(way) }
            }
        }

        private func go(_ way: Result<PlexSongItem.Way, PlexError>) {
            guard !cancelled else { return }
            switch way {
            case .failure(let error): onComplete(error)
            case .success(let way):
                opened = way.opened
                var request = way.request
                request.setValue("bytes=\(next)-", forHTTPHeaderField: "Range")
                transfer = PlexTransfer(request, net: net, queue: queue, onAnswer: { [weak self] in self?.answer($0) },
                                        onData: { [weak self] in self?.data($0) }, onEnd: { [weak self] in self?.end($0) })
            }
        }

        private func answer(_ a: PlexTransfer.Answer) {
            guard !cancelled else { return }
            let (start, whole) = a.range.map(URLSessionUpstream.parseContentRange) ?? (nil, a.length > 0 ? a.length : nil)
            if answered {
                // The rest of another file, or the whole one again.
                guard a.status == 206, start == next, whole == nil || total == nil || whole == total else {
                    transfer?.cancel()
                    return onComplete(PlexError(kind: .http, message: "The file changed"))
                }
                return
            }
            answered = true
            total = whole
            onResponse(UpstreamResponse(status: a.status, contentLength: a.length, rangeStart: start, totalLength: whole,
                                        mimeType: a.mime.flatMap { $0.hasPrefix("audio/") ? $0 : nil } ?? codec.map(Self.mime)))
        }

        private func data(_ d: Data) {
            guard !cancelled else { return }
            next += Int64(d.count)
            attempt = 0
            onData(d)
        }

        private func end(_ error: PlexError?) {
            guard !cancelled else { return }
            if let error { ask(after: error) } else { onComplete(nil) }
        }

        /// For a server that doesn't say what it sends.
        private static func mime(_ codec: String) -> String {
            switch codec {
            case "mp3", "mp2": "audio/mpeg"
            case "aac", "alac": "audio/mp4"
            default: "audio/\(codec)"
            }
        }
    }
}
