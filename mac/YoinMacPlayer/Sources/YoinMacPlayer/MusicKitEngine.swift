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
    /// endAfterCurrent() arrived while the queue was still loading: applied once it is prepared.
    private var endAfterPending = false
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
        endAfterPending = false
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
            if ProcessInfo.processInfo.environment["YOIN_MK_DEBUG"] != nil {
                for (j, s) in songs.enumerated() {
                    say("mk queue[\(j)] req=\(ids[indices[j]]) got=\(s.id.rawValue) playable=\(s.playParameters != nil) \(j == k ? "<start" : "")")
                }
            }
            step = "prepareToPlay"
            try await prepareQueue(songs, indices, startAt: k)
            guard gen == generation else { return }
            if positionMs > 0 { player.playbackTime = Double(positionMs) / 1000 }
            if endAfterPending { endAfterPending = false; endAfterCurrent() }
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

    /// Loads [songs] into MusicKit starting at [k] and prepares it. `Queue(for:startingAt:)` refuses some
    /// catalog songs ("Prepare queue failed with unexpected start item", MPMusicPlayerControllerErrorDomain 6:
    /// seen with every song of a library EP whose catalog ids resolve and are playable): MusicKit matches the
    /// start item against the entries it built and doesn't find it. Then the whole list is queued without a
    /// start item and the current entry is moved to it; if MusicKit dropped entries, the queue starts at the
    /// start item (the songs before it left out; going back to one reloads from there, see skip(to:)).
    private func prepareQueue(_ songs: [Song], _ indices: [Int], startAt k: Int) async throws {
        queuedSongs = songs
        queuedIndices = indices
        player.queue = ApplicationMusicPlayer.Queue(for: songs, startingAt: songs[k])
        do {
            // YOIN_MK_NO_START_ITEM=1 takes the fallback below every time (to test it).
            if ProcessInfo.processInfo.environment["YOIN_MK_NO_START_ITEM"] != nil { throw MusicKitStartItemTest() }
            try await player.prepareToPlay()
        } catch {
            if error is CancellationError { throw error }
            say("mk: prepare with a start item failed (\(describe(error))); queueing all, then moving to the start item")
            player.queue = ApplicationMusicPlayer.Queue(for: songs)
            try await player.prepareToPlay()
            if k > 0 {
                let entries = player.queue.entries
                if entries.count == songs.count {
                    player.queue.currentEntry = entries[entries.index(entries.startIndex, offsetBy: k)]
                } else {
                    // MusicKit dropped entries: fall back to starting the queue at the start item.
                    queuedSongs = Array(songs[k...])
                    queuedIndices = Array(indices[k...])
                    player.queue = ApplicationMusicPlayer.Queue(for: queuedSongs)
                    try await player.prepareToPlay()
                }
            }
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
        guard active else { return }
        guard let k = queuedIndices.firstIndex(of: index) else {
            // Left out of MusicKit's queue (see prepareQueue): load the segment again from there.
            guard index >= 0, index < ids.count else { return }
            let gen = generation
            userPaused = false
            endedEmitted = false
            loadTask?.cancel()
            loadTask = Task { @MainActor [weak self] in
                await self?.load(start: index, positionMs: 0, autoplay: true, gen: gen)
            }
            return
        }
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

    /// Removes the entries after the current one from MusicKit's queue (and from ours, so the "finished"
    /// inference sees the current entry as the last).
    func endAfterCurrent() {
        guard active else { return }
        guard !queuedSongs.isEmpty, let cur = player.queue.currentEntry else { endAfterPending = true; return }
        let entries = player.queue.entries
        guard let k = entries.firstIndex(where: { $0.id == cur.id }) else { return }
        let pos = entries.distance(from: entries.startIndex, to: k)
        let after = entries.index(after: k)
        if after < entries.endIndex {
            player.queue.entries.removeSubrange(after..<entries.endIndex)
        }
        if entries.count == queuedIndices.count, pos < queuedIndices.count {
            queuedSongs = Array(queuedSongs.prefix(pos + 1))
            queuedIndices = Array(queuedIndices.prefix(pos + 1))
        } else {
            let index = currentIndex()
            if let j = queuedIndices.firstIndex(of: index) {
                queuedSongs = Array(queuedSongs.prefix(j + 1))
                queuedIndices = Array(queuedIndices.prefix(j + 1))
            }
        }
    }

    private func restart(at song: Song) {
        let gen = generation
        startingUntil = Date().addingTimeInterval(3)
        Task { @MainActor in
            do {
                let k = queuedSongs.firstIndex(where: { $0.id == song.id }) ?? 0
                try await prepareQueue(queuedSongs, queuedIndices, startAt: k)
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

private struct MusicKitStartItemTest: Error {}
