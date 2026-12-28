import Foundation
import YoinShared

/// Picks a Plex song's stream when the player opens it, by the same rules as a Subsonic song's: the network and the
/// output decide the quality. The server has the last word: a file it won't send as it is comes as an mp3 (Android
/// `PlexSongStreams`).
@MainActor
final class PlexSongStreams {
    static let shared = PlexSongStreams()

    /// How a song is asked for again: it keeps the quality it started with, whatever the network does meanwhile.
    struct Pin: Equatable {
        var quality: StreamQuality
        var sourceKbps: Int?
        /// The file as it is won't play here, however small it is.
        var converted = false
    }

    struct Opened {
        var session: PlexSession
        var client: PlexClient
        var stream: PlexStream

        /// Where in the song the stream begins; a file always begins at its start.
        var startsAtSec: Double { stream.transcoded ? Double(stream.startsAtMs) / 1000 : 0 }
        /// The song's length as the server gives it with an mp3.
        var durationSec: Double? { stream.durationMs.map { Double($0.int64Value) / 1000 } }
    }

    let sessions: PlexSessions
    let cache: AudioCache
    /// The quality a song opened now plays at, and whether the network is one that costs nothing (`PlaybackSystem`).
    var quality: () -> StreamQuality = { .original }
    var unmetered: () -> Bool = { false }

    init(sessions: PlexSessions? = nil, cache: AudioCache = .shared) {
        self.sessions = sessions ?? .shared
        self.cache = cache
    }

    /// What AVFoundation plays as it is, in the containers Plex keeps it in; anything else is only good converted.
    /// Nothing said about the codec: tried as it is.
    nonisolated static func decodes(_ codec: String?) -> Bool {
        guard let codec else { return true }
        return ["mp3", "mp2", "aac", "alac", "flac", "wav", "aiff", "ac3", "eac3", SongFormat.eac3Joc].contains(codec.lowercased())
    }

    /// The whole file is on the device: it plays with no server to ask.
    func isStored(_ song: PlexUrls.Song) -> Bool { cache.isComplete(song.fileCacheKey) }

    /// How [song] would be asked for just now. [converted]: the file turned out not to play here.
    func pin(_ song: PlexUrls.Song, converted: Bool = false) -> Pin {
        let chosen = quality()
        if converted || !Self.decodes(song.codec) {
            return Pin(quality: chosen == .original ? .kbps320 : chosen, sourceKbps: nil, converted: true)
        }
        return Pin(quality: chosen, sourceKbps: song.sourceKbps)
    }

    /// [song]'s stream; an mp3 begins at [atSec], a file is read from any byte.
    func open(_ song: PlexUrls.Song, _ pin: Pin, atSec: Double) async throws -> Opened {
        guard let session = sessions.of(song.owner.profileId) else { throw PlexError(kind: .unauthorized) }
        let offset = Int64((max(0, min(atSec, lastSec(song))) * 1000).rounded())
        return try await session.call { client in
            guard client.server.id == song.owner.serverId else { throw PlexError(kind: .wrongServer) }
            // A new id each time: the server ends the conversion an id already names.
            let stream = try await client.stream(trackId: song.rawId, quality: pin.quality,
                                                 sourceKbps: pin.sourceKbps.map { KotlinInt(int: Int32(clamping: $0)) },
                                                 network: self.network(client), sessionId: UUID().uuidString.lowercased(),
                                                 offsetMs: offset)
            return Opened(session: session, client: client, stream: stream)
        }
    }

    /// Whether [opened]'s address is still the way to its server.
    func isCurrent(_ opened: Opened) async -> Bool {
        guard let now = try? await opened.session.open() else { return false }
        return now === opened.client
    }

    /// At the very end the server has nothing to send.
    private func lastSec(_ song: PlexUrls.Song) -> Double {
        song.durationMs.map { max(0, Double($0) / 1000 - 1) } ?? .infinity
    }

    private func network(_ client: PlexClient) -> PlexNetwork {
        if client.connection.kind == .local { return .lan }
        return unmetered() ? .wan : .cellular
    }
}

/// One request for a song's bytes. Every callback lands on [queue].
final class PlexTransfer: NSObject, URLSessionDataDelegate, @unchecked Sendable {
    struct Answer: Sendable {
        var status: Int
        var length: Int64
        var mime: String?
        var range: String?
    }

    private let queue: DispatchQueue
    private let onAnswer: @Sendable (Answer) -> Void
    private let onData: @Sendable (Data) -> Void
    private let onEnd: @Sendable (PlexError?) -> Void
    private var task: URLSessionDataTask?
    // queue only:
    private var over = false

    init(_ request: URLRequest, net: PlexNet, queue: DispatchQueue, onAnswer: @escaping @Sendable (Answer) -> Void,
         onData: @escaping @Sendable (Data) -> Void, onEnd: @escaping @Sendable (PlexError?) -> Void) {
        (self.queue, self.onAnswer, self.onData, self.onEnd) = (queue, onAnswer, onData, onEnd)
        super.init()
        let task = net.session.dataTask(with: request)
        // The certificate check and the refusal to follow a redirect stay the session's.
        task.delegate = self
        self.task = task
        task.resume()
    }

    /// On [queue]: nothing is called after it.
    func cancel() {
        over = true
        task?.cancel()
    }

    private func then(_ body: @escaping @Sendable () -> Void) {
        queue.async { if !self.over { body() } }
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive response: URLResponse) async
        -> URLSession.ResponseDisposition {
        guard let http = response as? HTTPURLResponse else { return .cancel }
        let mime = http.mimeType?.lowercased()
        // An error page, not a song.
        let words = mime.map { $0.hasPrefix("text/") || $0.hasSuffix("json") || $0.hasSuffix("xml") } ?? false
        guard (200..<300).contains(http.statusCode), !words else {
            let error = Self.error(status: (200..<300).contains(http.statusCode) ? 500 : http.statusCode)
            queue.async {
                guard !self.over else { return }
                self.over = true
                self.onEnd(error)
            }
            return .cancel
        }
        let answer = Answer(status: http.statusCode, length: http.expectedContentLength, mime: mime,
                            range: http.value(forHTTPHeaderField: "Content-Range"))
        then { self.onAnswer(answer) }
        return .allow
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
        then { self.onData(data) }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        // Its words can name the server: only what kind it was goes on.
        let failed = error.map { PlexError(kind: ($0 as NSError).code == NSURLErrorTimedOut ? .timeout : .network) }
        queue.async {
            guard !self.over else { return }
            self.over = true
            self.onEnd(failed)
        }
    }

    static func error(status: Int) -> PlexError {
        let kind: PlexError.Kind = switch status {
        case 401: .unauthorized
        case 403: .forbidden
        case 404: .notFound
        case 429: .rateLimited
        case 503: .maintenance
        default: .http
        }
        return PlexError(kind: kind, httpStatus: status)
    }
}
