import Foundation

/*
 * The mp3 a Plex server makes on the way has a variable bit rate whatever rate was asked for (LAME by quality; its
 * first frames are often 32 kbit/s), no length and no seek table. Its bytes say nothing about time, and AVPlayer's idea
 * of its length is wrong. So the server says how long the song is, a seek asks for a new stream that begins at a time,
 * and the frames counted here say where a lost connection goes on and when the song is over.
 */

/// Cuts an mp3 into whole frames as it comes, and counts their time.
struct PlexMp3Frames {
    private var held = Data()
    /// The time of all frames handed out.
    private(set) var seconds: Double = 0
    /// The last frame's header, for silence that fits it.
    private var header: [UInt8]?
    /// What is left of an ID3 tag in front.
    private var tagLeft = 0

    /// The whole frames in what has come so far. A tag or a half frame is never handed on.
    mutating func take(_ data: Data) -> Data {
        held.append(data)
        let bytes = [UInt8](held)
        var out = Data(), at = 0
        if header == nil, tagLeft == 0, bytes.count >= 10, bytes.starts(with: Array("ID3".utf8)) {
            tagLeft = 10 + bytes[6..<10].reduce(0) { $0 << 7 | Int($1 & 0x7F) }
        }
        if tagLeft > 0 {
            at = min(tagLeft, bytes.count)
            tagLeft -= at
        }
        while at + 4 <= bytes.count {
            guard let frame = Self.frame(bytes, at) else { at += 1; continue }
            guard at + frame.size <= bytes.count else { break }
            out.append(contentsOf: bytes[at..<(at + frame.size)])
            seconds += frame.seconds
            header = Array(bytes[at..<(at + 4)])
            at += frame.size
        }
        held = Data(bytes[at...])
        return out
    }

    /// The connection was lost within a frame: the next one brings it whole.
    mutating func dropHalf() { held = Data() }

    /// About [sec] of silence in the same format.
    func silence(_ sec: Double) -> Data {
        guard var h = header else { return Data() }
        // No checksum, 128 kbit/s in MPEG-1 (80 in MPEG-2), no padding.
        h[1] |= 1
        h[2] = (h[2] & 0x0C) | 0x90
        guard let frame = Self.frame(h, 0) else { return Data() }
        var one = Data(h)
        one.append(Data(count: frame.size - 4))
        var out = Data()
        for _ in 0..<Int((sec / frame.seconds).rounded(.up)) { out.append(one) }
        return out
    }

    private static let v1 = [0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320]
    private static let v2 = [0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160]
    private static let rates = [44_100, 48_000, 32_000]

    /// The Layer III frame whose header is at [at].
    private static func frame(_ b: [UInt8], _ at: Int) -> (size: Int, seconds: Double)? {
        guard b[at] == 0xFF, b[at + 1] & 0xE0 == 0xE0, b[at + 1] & 0x06 == 0x02 else { return nil }
        let version = (b[at + 1] >> 3) & 3, bitRate = Int(b[at + 2] >> 4), rate = Int(b[at + 2] >> 2) & 3
        guard version != 1, bitRate > 0, bitRate < 15, rate < 3 else { return nil }
        let hz = rates[rate] >> (version == 3 ? 0 : version == 2 ? 1 : 2)
        let kbps = version == 3 ? v1[bitRate] : v2[bitRate]
        let samples = version == 3 ? 1152 : 576
        return (samples / 8 * kbps * 1000 / hz + Int(b[at + 2] >> 1 & 1), Double(samples) / Double(hz))
    }
}

/// Serves one converted song to AVFoundation from a file it grows on disk, since the player reads earlier bytes again.
/// Everything runs on [queue].
///
/// AVPlayer takes a stream only with a length, so it is told a far too large one, and is never told that the bytes are
/// over: it would call that an error. Instead the item is told where to end ([ended]), with some silence after that.
final class PlexMp3Loader: CacheRequestServer, @unchecked Sendable {
    /// Asks for the song from a time of this stream on: after an error, the how many-th without a new frame.
    typealias Again = @Sendable (_ after: PlexError, _ attempt: Int, _ atSec: Double) async throws -> URLRequest

    /// Enough for the player to begin at all when only a second of the song is left.
    static let silenceSec = 12.0
    /// A stream that ends this much before the song does was cut.
    static let mayEndEarlySec = 3.0

    private let net: PlexNet
    private let queue: DispatchQueue
    private let expectedSec: Double?
    private let again: Again
    /// All of the song is here: how long the stream is.
    private let ended: @Sendable (Double) -> Void
    private let failed: @Sendable (PlexError) -> Void

    private let file: URL
    private var handle: FileHandle?
    private var length: Int64 = 0
    private var frames = PlexMp3Frames()
    private var transfer: PlexTransfer?
    private var requests: [CacheLoadingRequest] = []
    private var error: PlexError?
    private var attempt = 0
    /// Where the last connection was lost, when the one since brought nothing more.
    private var cutAt: Double?
    private var isOver = false
    private var closed = false

    /// [expectedSec]: how long the stream should be, from where it begins.
    init(_ request: URLRequest, net: PlexNet, queue: DispatchQueue, expectedSec: Double?, again: @escaping Again,
         ended: @escaping @Sendable (Double) -> Void, failed: @escaping @Sendable (PlexError) -> Void) {
        self.net = net
        self.queue = queue
        self.expectedSec = expectedSec
        self.again = again
        self.ended = ended
        self.failed = failed
        file = Self.newFile()
        handle = try? FileHandle(forUpdating: file)
        start(request)
    }

    deinit {
        transfer?.cancel()
        try? handle?.close()
        try? FileManager.default.removeItem(at: file)
    }

    func add(_ request: CacheLoadingRequest) {
        guard !closed else { return request.fail(CancellationError()) }
        requests.append(request)
        pump()
    }

    func cancel(_ request: CacheLoadingRequest) { requests.removeAll { $0 === request } }

    func close() {
        closed = true
        transfer?.cancel()
        for r in requests where !r.isDone { r.fail(CancellationError()) }
        requests = []
    }

    // MARK: Filling

    private func start(_ request: URLRequest) {
        transfer = PlexTransfer(request, net: net, queue: queue, onAnswer: { _ in },
                                onData: { [weak self] in self?.arrived($0) }, onEnd: { [weak self] in self?.cameToEnd($0) })
    }

    private func arrived(_ data: Data) {
        let whole = frames.take(data)
        guard !whole.isEmpty else { return }
        (attempt, cutAt) = (0, nil)
        append(whole)
        pump()
    }

    private func append(_ data: Data) {
        do {
            guard let handle else { throw CocoaError(.fileWriteUnknown) }
            try handle.seek(toOffset: UInt64(length))
            try handle.write(contentsOf: data)
            length += Int64(data.count)
        } catch {
            transfer?.cancel()
            fail(PlexError(kind: .parse, message: "No room for the song"))
        }
    }

    private func cameToEnd(_ error: PlexError?) {
        guard !closed, self.error == nil else { return }
        let at = frames.seconds
        let early = expectedSec.map { at < $0 - Self.mayEndEarlySec } ?? (at == 0)
        if let error {
            goOn(after: error)
        } else if early, cutAt != at {
            // Cut without a word, unless a second stream from here ends here too.
            cutAt = at
            goOn(after: PlexError(kind: .network))
        } else if at == 0 {
            fail(PlexError(kind: .playbackRefused))
        } else {
            isOver = true
            ended(at)
            append(frames.silence(Self.silenceSec))
            pump()
        }
    }

    private func goOn(after error: PlexError) {
        frames.dropHalf()
        attempt += 1
        let (attempt, at) = (attempt, frames.seconds)
        Task { [weak self, again, queue] in
            let next: Result<URLRequest, PlexError>
            do { next = .success(try await again(error, attempt, at)) } catch {
                next = .failure(PlexError(error) ?? PlexError(kind: .network))
            }
            queue.async {
                guard let self, !self.closed else { return }
                switch next {
                case .success(let request): self.start(request)
                case .failure(let error): self.fail(error)
                }
            }
        }
    }

    private func fail(_ error: PlexError) {
        self.error = error
        failed(error)
        pump()
    }

    // MARK: Serving

    private func pump() {
        for r in requests { serve(r) }
        requests.removeAll { $0.isDone }
    }

    private func serve(_ r: CacheLoadingRequest) {
        guard !r.isDone else { return }
        if r.wantsInfo {
            guard length > 0 else {
                if let error { r.fail(error) }
                return
            }
            r.fillInfo(length: AudioCacheLoader.unknownLength, contentType: "public.mp3", byteRanges: false, wholeOnDisk: false)
        }
        guard let range = r.dataRange else { return r.finish() }
        let end = range.length.map { range.offset + $0 } ?? .max
        while !r.isDone {
            let at = r.currentOffset
            if at >= end { return r.finish() }
            let n = min(end - at, length - at, Int64(AudioCacheLoader.chunk))
            guard n > 0, let handle, (try? handle.seek(toOffset: UInt64(at))) != nil,
                  let data = try? handle.read(upToCount: Int(n)), !data.isEmpty else {
                // What has come still plays; then the item says what went wrong. After the end it just waits.
                if let error, !isOver { r.fail(error) }
                return
            }
            r.respond(data)
        }
    }

    // MARK: Files

    private static let directory: URL = {
        let url = FileManager.default.temporaryDirectory.appending(path: "plex-mp3", directoryHint: .isDirectory)
        // Left by a run that was killed.
        try? FileManager.default.removeItem(at: url)
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }()

    private static func newFile() -> URL {
        let url = directory.appending(path: "\(UUID().uuidString).mp3")
        FileManager.default.createFile(atPath: url.path, contents: nil)
        return url
    }
}
