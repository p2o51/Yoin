import Foundation
import MusicKit

/// Apple Music on ApplicationMusicPlayer. Items are catalog song ids (digits) or library song ids
/// ("i.…"); both resolve to `Song`s (cached) and go into one MusicKit queue so MusicKit moves between
/// them itself. State is sampled on a 0.5 s timer. Everything runs on the main actor.
@MainActor
final class MusicKitEngine {
    static let shared = MusicKitEngine()

    private var player: ApplicationMusicPlayer { .shared }
    private var cache: [String: Song] = [:]
    private var generation: Int64 = 0
    private var active = false
    /// Requested ids, by segment index.
    private var ids: [String] = []
    /// Songs actually in MusicKit's queue, and the segment index each one came from.
    private var queuedSongs: [Song] = []
    private var queuedIndices: [Int] = []
    private var loadTask: Task<Void, Never>?
    private var userPaused = false
    /// MusicKit reports `paused` for a moment after play() returns; until this time (or until it
    /// reports `playing`) a non-playing status counts as still starting.
    private var startingUntil = Date.distantPast
    private var endedEmitted = false
    private var wasPlaying = false
    private var lastIndex = -1
    private var lastPos: Double = 0
    private var lastDur: Double = 0
    private var lastEmitted = ""
    private lazy var ticker = MainTicker(interval: 0.5) { [weak self] in self?.tick(force: false) }

    private init() {}

    func setQueue(_ items: [String], start: Int, positionMs: Int64, autoplay: Bool, generation gen: Int64) {
        generation = gen
        ids = items
        active = !items.isEmpty
        endedEmitted = false
        userPaused = !autoplay
        wasPlaying = false
        lastEmitted = ""
        queuedSongs = []
        queuedIndices = []
        loadTask?.cancel()
        guard active else { player.stop(); return }
        loadTask = Task { @MainActor [weak self] in
            await self?.load(start: start, positionMs: positionMs, autoplay: autoplay, gen: gen)
        }
    }

    private func load(start: Int, positionMs: Int64, autoplay: Bool, gen: Int64) async {
        var step = "resolve"
        do {
            try await resolve(ids)
            guard gen == generation else { return }
            var songs: [Song] = []
            var indices: [Int] = []
            for (i, id) in ids.enumerated() {
                if let s = cache[id] {
                    songs.append(s); indices.append(i)
                } else {
                    emit(.error, ["\(Engine.musicKit.rawValue)", "\(gen)", "\(i)", "Apple Music song \(id) not found"])
                }
            }
            guard !songs.isEmpty else { return }
            let k = indices.firstIndex(where: { $0 >= start }) ?? 0
            queuedSongs = songs
            queuedIndices = indices
            step = "queue"
            player.queue = ApplicationMusicPlayer.Queue(for: songs, startingAt: songs[k])
            step = "prepareToPlay"
            try await player.prepareToPlay()
            guard gen == generation else { return }
            if positionMs > 0 { player.playbackTime = Double(positionMs) / 1000 }
            if autoplay {
                step = "play"
                startingUntil = Date().addingTimeInterval(3)
                try await player.play()
            }
            ticker.start()
            tick(force: true)
        } catch {
            guard gen == generation, !(error is CancellationError) else { return }
            emit(.error, ["\(Engine.musicKit.rawValue)", "\(gen)", "\(start)", "\(step): \(describe(error))"])
        }
    }

    /// Fetches songs that are not cached yet: catalog ids in batches, library ids in one request.
    private func resolve(_ wanted: [String]) async throws {
        let missing = Array(Set(wanted.filter { cache[$0] == nil }))
        let catalog = missing.filter { !$0.isEmpty && $0.allSatisfy(\.isNumber) }
        let library = missing.filter { !catalog.contains($0) }
        var i = 0
        while i < catalog.count {
            let chunk = catalog[i..<min(i + 100, catalog.count)].map { MusicItemID($0) }
            let request = MusicCatalogResourceRequest<Song>(matching: \.id, memberOf: chunk)
            for s in try await request.response().items { cache[s.id.rawValue] = s }
            i += 100
        }
        if !library.isEmpty {
            var request = MusicLibraryRequest<Song>()
            request.filter(matching: \.id, memberOf: library.map { MusicItemID($0) })
            for s in try await request.response().items { cache[s.id.rawValue] = s }
        }
    }

    private func currentIndex() -> Int {
        let q = player.queue
        guard let cur = q.currentEntry else { return -1 }
        if let k = q.entries.firstIndex(where: { $0.id == cur.id }), q.entries.count == queuedIndices.count {
            return queuedIndices[q.entries.distance(from: q.entries.startIndex, to: k)]
        }
        if case .song(let s)? = cur.item, let i = ids.firstIndex(of: s.id.rawValue) { return i }
        return -1
    }

    private func currentDuration() -> Double {
        if case .song(let s)? = player.queue.currentEntry?.item, let d = s.duration { return d }
        return 0
    }

    func play() {
        guard active else { return }
        userPaused = false
        if endedEmitted, let last = queuedSongs.last {
            // Finished: start the segment again from its last item.
            endedEmitted = false
            restart(at: last)
            return
        }
        startingUntil = Date().addingTimeInterval(3)
        Task { @MainActor in
            do { try await player.play() } catch { report(error, "play") }
            tick(force: true)
        }
    }

    func pause() {
        userPaused = true
        startingUntil = .distantPast
        player.pause()
        tick(force: true)
    }

    func stop() {
        active = false
        loadTask?.cancel()
        ticker.stop()
        player.stop()
    }

    func skip(to index: Int) {
        guard active, let k = queuedIndices.firstIndex(of: index) else { return }
        userPaused = false
        endedEmitted = false
        startingUntil = Date().addingTimeInterval(3)
        let cur = currentIndex()
        if let ck = queuedIndices.firstIndex(of: cur), k == ck + 1 {
            Task { @MainActor in
                do { try await player.skipToNextEntry(); try await player.play() } catch { report(error, "next") }
                tick(force: true)
            }
        } else {
            restart(at: queuedSongs[k])
        }
    }

    private func restart(at song: Song) {
        let gen = generation
        startingUntil = Date().addingTimeInterval(3)
        Task { @MainActor in
            do {
                player.queue = ApplicationMusicPlayer.Queue(for: queuedSongs, startingAt: song)
                try await player.prepareToPlay()
                guard gen == generation else { return }
                try await player.play()
            } catch { report(error, "skip") }
            tick(force: true)
        }
    }

    func seek(toMs positionMs: Int64) {
        guard active else { return }
        player.playbackTime = Double(max(0, positionMs)) / 1000
        lastPos = player.playbackTime
        tick(force: true)
    }

    private func report(_ error: Error, _ step: String) {
        emit(.error, ["\(Engine.musicKit.rawValue)", "\(generation)", "\(currentIndex())", "\(step): \(describe(error))"])
    }

    private func tick(force: Bool) {
        guard active, !queuedSongs.isEmpty else { return }
        let status = player.state.playbackStatus
        var playing = status == .playing || status == .seekingForward || status == .seekingBackward
        if status == .playing { startingUntil = .distantPast }
        if !playing, !userPaused, Date() < startingUntil { playing = true }
        let index = currentIndex()
        let pos = player.playbackTime
        let dur = currentDuration()

        // MusicKit has no "queue finished" signal: playback stops (or the entry goes away) right
        // after the last entry was near its end, without us pausing it.
        if wasPlaying, !playing, !userPaused, !endedEmitted {
            let onLast = index == -1 || index == queuedIndices.last
            let nearEnd = lastDur > 0 && lastPos >= lastDur - 2.0
            if player.queue.currentEntry == nil || (onLast && nearEnd && lastIndex == queuedIndices.last) {
                endedEmitted = true
                wasPlaying = false
                emit(.ended, ["\(Engine.musicKit.rawValue)", "\(generation)"])
                return
            }
        }
        wasPlaying = playing
        lastIndex = index
        lastPos = pos
        lastDur = dur

        let key = "\(playing)|\(index)|\(ms(dur))"
        guard force || playing || key != lastEmitted else { return }
        lastEmitted = key
        emit(.state, [
            "\(Engine.musicKit.rawValue)", "\(generation)", playing ? "1" : "0",
            "\(index)", "\(max(0, ms(pos)))", dur > 0 ? "\(ms(dur))" : "-1",
            index >= 0 && index < ids.count ? ids[index] : "",
        ])
    }
}
