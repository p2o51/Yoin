import Foundation

/// Reads a Plex song for Sing the way the player has it: the same file, or an mp3 the server makes at the same quality.
/// It has a way to the song of its own (`PlexSongItem`), so it settles, keeps and forgets nothing for the player; only
/// the file's bytes land in the stream cache both read (Android `PlexSingStreams`).
@MainActor
final class PlexSingReader {
    /// How the player has the song. (Unchecked for the quality, an enum of Kotlin's.)
    struct Delivery: Equatable, @unchecked Sendable {
        var song: PlexUrls.Song
        var pin: PlexSongStreams.Pin
        var transcoded: Bool

        /// What its separation is kept under: the mp3 begins a little later than the file, so one is no use for the other.
        var stemId: String { song.fileCacheKey + (transcoded ? "|mp3/\(pin.quality.name)" : "") }

        static func == (a: Delivery, b: Delivery) -> Bool { a.stemId == b.stemId }
    }

    /// How long a song the player hasn't opened yet is waited for.
    static let playerOpens: Duration = .seconds(30)
    /// How often a song that broke off is read again.
    static let maxInterruptions = 12
    /// The waits before that: 3 s, 6 s, … at most 30 s.
    nonisolated static func retryWait(_ interruption: Int) -> Duration { .seconds(min(3 << min(interruption, 4), 30)) }

    var pause: (Duration) async throws -> Void = { try await Task.sleep(for: $0) }

    private let streams: PlexSongStreams
    /// The song in the player; nil once another plays.
    private let playing: () -> PlexSongItem?

    init(streams: PlexSongStreams, playing: @escaping () -> PlexSongItem?) {
        self.streams = streams
        self.playing = playing
    }

    var isPlaying: Bool { playing() != nil }

    /// Nil while the player hasn't opened the song.
    var delivery: Delivery? {
        guard let item = playing(), item.state != .opening else { return nil }
        return Delivery(song: item.song, pin: item.pin, transcoded: item.state == .mp3)
    }

    func awaitDelivery() async -> Delivery? {
        let deadline = ContinuousClock.now + Self.playerOpens
        while !Task.isCancelled {
            if let delivery { return delivery }
            guard ContinuousClock.now < deadline else { return nil }
            try? await Task.sleep(for: .milliseconds(50))
        }
        return nil
    }

    /// The whole song in a file the caller deletes. While the server can't be reached it is tried again: the file goes on
    /// from the bytes held, the mp3 begins anew, as no two conversions fit together.
    func read(_ delivery: Delivery) async throws -> SingSound {
        if !delivery.transcoded, let held = streams.cache.completeFile(delivery.song.fileCacheKey) {
            return SingSound(url: try SingCoreMLSeparator.stageCachedAudioFile(held.url, contentType: held.contentType,
                                                                              originURL: held.url))
        }
        var interruptions = 0
        /// Where the last mp3 ended too early: one that ends there again is all there is.
        var cutAt: Double?
        while true {
            do {
                let (sound, length) = try await readOnce(delivery)
                guard let length, let endSec = sound.durationSec, endSec < length - PlexMp3Loader.mayEndEarlySec,
                      cutAt != endSec else { return sound }
                cutAt = endSec
                try? FileManager.default.removeItem(at: sound.url)
                throw PlexError(kind: .network)
            } catch let error as PlexError where Self.isInterruption(error) && interruptions < Self.maxInterruptions {
                PlayTrace.log("Sing couldn't read the Plex song to its end (\(error.kind)), again later")
                try await pause(Self.retryWait(interruptions))
                interruptions += 1
            }
        }
    }

    static func isInterruption(_ error: PlexError) -> Bool { error.kind == .unreachable || error.isTransient && error.httpStatus != 500 }

    /// [length]: an mp3's, as the server gives it.
    private func readOnce(_ delivery: Delivery) async throws -> (SingSound, length: Double?) {
        guard let url = playing()?.url,
              let item = PlexSongItem(url: url, startSec: 0, pin: delivery.pin, streams: streams, readsOnce: true)
        else { throw CancellationError() }
        defer { item.close() }
        let queue = streams.cache.queue
        let spool = try PlexSingSpool()
        item.onOpened = { item in
            guard (item.state == .mp3) != delivery.transcoded else { return }
            queue.async { spool.fail(PlexError(kind: .playbackRefused, message: "The Plex server sends the song another way now")) }
        }
        // All of the mp3 is in the spool by then, and some of the silence the player needs.
        item.onEndKnown = { sec in queue.async { spool.end(at: sec) } }
        let read: PlexSingSpool.Read
        do {
            read = try await withTaskCancellationHandler {
                try await withCheckedThrowingContinuation { going in
                    queue.async { spool.start(going) }
                    item.read(spool)
                }
            } onCancel: {
                queue.async { spool.fail(CancellationError()) }
            }
        } catch {
            try? FileManager.default.removeItem(at: spool.file)
            throw error
        }
        let named = try SingCoreMLSeparator.stageCachedAudioFile(spool.file, contentType: read.contentType, originURL: spool.file)
        try? FileManager.default.removeItem(at: spool.file)
        guard delivery.transcoded else { return (SingSound(url: named), nil) }
        // Where the player's own ends, without the silence after it, and never past the song's length.
        let ends = [read.endSec, item.durationSec].compactMap { $0 }.min()
        return (SingSound(url: named, durationSec: ends), item.durationSec)
    }
}

/// A song written to a file, front to back, in place of a player's reading it. Everything but [file] on the cache's queue.
final class PlexSingSpool: CacheLoadingRequest, @unchecked Sendable {
    struct Read: Sendable {
        var contentType: String?
        var endSec: Double?
    }

    let file: URL
    private let handle: FileHandle
    private var going: CheckedContinuation<Read, Error>?
    private var result: Result<Read, Error>?
    private var contentType: String?

    init() throws {
        file = FileManager.default.temporaryDirectory.appendingPathComponent("sing-plex-\(UUID().uuidString)")
        try Data().write(to: file)
        handle = try FileHandle(forWritingTo: file)
    }

    func start(_ going: CheckedContinuation<Read, Error>) {
        if let result { return going.resume(with: result) }
        self.going = going
    }

    func end(at sec: Double) { settle(.success(Read(contentType: contentType, endSec: sec))) }

    private func settle(_ r: Result<Read, Error>) {
        guard result == nil else { return }
        result = r
        try? handle.close()
        going?.resume(with: r)
        going = nil
    }

    // MARK: CacheLoadingRequest

    var isDone: Bool { result != nil }
    var wantsInfo: Bool { contentType == nil }
    var dataRange: (offset: Int64, length: Int64?)? { (0, nil) }
    private(set) var currentOffset: Int64 = 0

    func fillInfo(length: Int64, contentType: String, byteRanges: Bool, wholeOnDisk: Bool) { self.contentType = contentType }

    func respond(_ data: Data) {
        guard !isDone else { return }
        do {
            try handle.write(contentsOf: data)
            currentOffset += Int64(data.count)
        } catch {
            settle(.failure(error))
        }
    }

    func finish() { settle(.success(Read(contentType: contentType))) }
    func fail(_ error: Error) { settle(.failure(error)) }
}
