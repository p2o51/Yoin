import Foundation
import MusicKit

/// Apple Music on ApplicationMusicPlayer. Items are catalog song ids (digits) or library song ids
/// ("i.…"); both resolve to `Song`s (cached) and go into one MusicKit queue so MusicKit moves between
/// them itself. State is sampled on a 0.5 s timer. Everything runs on the main actor.
///
/// Queue edits, always after the current entry, change MusicKit's own queue so the song playing goes on:
/// insert right after it with `queue.insert(_:position: .afterCurrentEntry)`, at the end with `.tail`, elsewhere by
/// inserting into `queue.entries` (a RangeReplaceableCollection on macOS 14+); remove with `entries.remove(at:)`;
/// move = remove the entry + insert a new entry for the same song. Edits run in order, after the queue is prepared
/// (and skips wait for them). If MusicKit refuses one (it throws, or the entries don't come out as asked), the
/// engine falls back to ending after the current entry (as for a play-mode change) and sends `cut`: the song
/// plays on and the JVM loads what follows from its own queue — no gap in the song, only no gapless hand-over.
///
/// Play-mode changes mid-song ([replace], [setRepeatOne]) edit the same queue: the entries after the current one are
/// swapped for the new order (removed, then inserted `.afterCurrentEntry`), and repeat one is MusicKit's own
/// `repeatMode = .one`, so the song plays on and starts over by itself (`looped`) instead of being loaded again.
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
    /// The last queue edit in flight (edits run one after another, after the load).
    private var editTail: Task<Void, Never>?
    private var pendingEdits = 0
    /// An edit was refused and the queue now ends after the current entry: no more inserts or moves this generation.
    private var cut = false
    /// Repeat one as MusicKit's own repeat mode (the JVM's segment is then the one song).
    private var repeatOne = false
    /// Counts the requests that set MusicKit's queue or move in it (a load, a skip). Clicked fast, a newer one makes
    /// MusicKit fail the one before ("Queue was interrupted by another queue"): an older request's failure is then
    /// dropped (the song is fine; the newer request decides), and it never sets the queue again over the newer one.
    private var request: Int64 = 0
    /// The last skip the JVM asked for (YOI-138), until MusicKit has done it: its [req]uest, the segment [index] it goes
    /// to, whether it was already set again once ([corrected]), and when it came ([since]). Meanwhile MusicKit's current
    /// entry and time are the song before (or one an older request is still finishing), so no state is sent, and a skip
    /// that follows never steps relative to that entry ([skipStep]).
    private var settling: (req: Int64, index: Int, corrected: Bool, since: Date)?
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
        cut = false
        settling = nil
        if repeatOne { setRepeatOne(false) }
        queuedSongs = []
        queuedIndices = []
        loadTask?.cancel()
        let req = newRequest()
        guard active else { player.stop(); return }
        loadTask = Task { @MainActor [weak self] in
            await self?.load(start: start, positionMs: positionMs, autoplay: autoplay, gen: gen, req: req)
        }
    }

    private func newRequest() -> Int64 {
        request += 1
        return request
    }

    private func load(start: Int, positionMs: Int64, autoplay: Bool, gen: Int64, req: Int64) async {
        var step = "resolve"
        // A skip that reloads the segment (skipNow) settles when its load is over, however it ends.
        defer { if settling?.req == req { settling = nil } }
        do {
            try await resolve(ids)
            guard gen == generation else { return }
            var songs: [Song] = []
            var indices: [Int] = []
            var sf: String?
            for (i, id) in ids.enumerated() {
                if let s = cache[id] {
                    songs.append(s); indices.append(i)
                } else {
                    if sf == nil { sf = await storefront() }
                    guard gen == generation else { return }
                    let message = Self.idKind(id) == "catalog"
                        ? Self.unavailableMessage(id, storefront: sf ?? "?")
                        : "Apple Music song \(id) not found (library, storefront \(sf ?? "?"))"
                    emit(.error, ["\(Engine.musicKit.rawValue)", "\(gen)", "\(i)", message])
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
            try await prepareQueue(songs, indices, startAt: k, req: req)
            guard gen == generation else { return }
            if positionMs > 0 { player.playbackTime = Double(positionMs) / 1000 }
            if endAfterPending { endAfterPending = false; endAfterCurrentNow() }
            if autoplay {
                step = "play"
                startingUntil = Date().addingTimeInterval(3)
                try await player.play()
            }
            if settling?.req == req { settling = nil }
            ticker.start()
            tick(force: true)
        } catch {
            guard gen == generation, !(error is CancellationError) else { return }
            guard req == request else { say("mk: \(step) for item \(start) superseded (\(describe(error)))"); return }
            let sf = await storefront()
            guard gen == generation else { return }
            emit(.error, [
                "\(Engine.musicKit.rawValue)", "\(gen)", "\(start)",
                musicKitErrorPrefix(error) + "\(step): \(describe(error)) [song \(describeItem(start)), storefront \(sf)]",
            ])
        }
    }

    /// Loads [songs] into MusicKit starting at [k] and prepares it. `Queue(for:startingAt:)` refuses some
    /// catalog songs ("Prepare queue failed with unexpected start item", MPMusicPlayerControllerErrorDomain 6:
    /// seen with every song of a library EP whose catalog ids resolve and are playable): MusicKit matches the
    /// start item against the entries it built and doesn't find it. Then the whole list is queued without a
    /// start item and the current entry is moved to it; if MusicKit dropped entries, the queue starts at the
    /// start item (the songs before it left out; going back to one reloads from there, see skip(to:)).
    /// Once a newer request [req] came (MusicKit then fails this one: "Queue was interrupted by another queue"), it
    /// gives up instead of setting the queue again over the newer one.
    private func prepareQueue(_ songs: [Song], _ indices: [Int], startAt k: Int, req: Int64) async throws {
        queuedSongs = songs
        queuedIndices = indices
        player.queue = ApplicationMusicPlayer.Queue(for: songs, startingAt: songs[k])
        do {
            // YOIN_MK_NO_START_ITEM=1 takes the fallback below every time (to test it).
            if ProcessInfo.processInfo.environment["YOIN_MK_NO_START_ITEM"] != nil { throw MusicKitStartItemTest() }
            try await player.prepareToPlay()
        } catch {
            if error is CancellationError || isQueueInterrupted(error) || req != request { throw error }
            say("mk: prepare with a start item failed (\(describe(error))); queueing all, then moving to the start item")
            player.queue = ApplicationMusicPlayer.Queue(for: songs)
            try await player.prepareToPlay()
            if k > 0 {
                let entries = player.queue.entries
                if entries.count == songs.count {
                    player.queue.currentEntry = entries[entries.index(entries.startIndex, offsetBy: k)]
                } else {
                    // MusicKit dropped entries: fall back to starting the queue at the start item.
                    guard req == request else { throw CancellationError() }
                    queuedSongs = Array(songs[k...])
                    queuedIndices = Array(indices[k...])
                    player.queue = ApplicationMusicPlayer.Queue(for: queuedSongs)
                    try await player.prepareToPlay()
                }
            }
        }
    }

    /// Fetches songs that are not cached yet: catalog ids in batches, library ids in one request. Each song is
    /// cached under the id it was asked for: Apple can answer a catalog id with the song under another id (a
    /// re-delivered release, a single folded into its album), which a lookup by the returned id never finds
    /// ("Apple Music song … not found", the toast "Can't play"); see [matchCatalogIds].
    private func resolve(_ wanted: [String]) async throws {
        let missing = Array(Set(wanted.filter { cache[$0] == nil }))
        let catalog = missing.filter { !$0.isEmpty && $0.allSatisfy(\.isNumber) }
        let library = missing.filter { !catalog.contains($0) }
        var i = 0
        var unresolved: [String] = []
        var askedAlone = Set<String>()
        while i < catalog.count {
            let ids = Array(catalog[i..<min(i + 100, catalog.count)])
            if ids.count == 1 { askedAlone.insert(ids[0]) }
            let request = MusicCatalogResourceRequest<Song>(matching: \.id, memberOf: ids.map { MusicItemID($0) })
            // Not in this storefront's catalog: Apple answers 404 (seen for a library single's catalog id, jp).
            // Those ids stay missing, so the songs that are there still load and the missing one says why.
            let items: MusicItemCollection<Song>
            do { items = try await request.response().items } catch where Self.isNotFound(error) {
                say("mk: catalog \(ids.count == 1 ? "song \(ids[0])" : "\(ids.count) songs"): 404")
                items = []
            }
            for s in items { cache[s.id.rawValue] = s }
            let match = Self.matchCatalogIds(requested: ids, returned: items.map(\.id.rawValue))
            for (asked, got) in match.remapped {
                if let s = items.first(where: { $0.id.rawValue == got }) {
                    cache[asked] = s
                    say("mk: catalog song \(asked) came back as \(got)")
                }
            }
            unresolved += match.unresolved
            i += 100
        }
        // Asked one at a time (a few at most), so whatever comes back is that id's song; then the storefront's
        // equivalent of it (`filter[equivalents]`: the same recording under this storefront's id), when it streams.
        for id in unresolved.prefix(Self.singleLookups) {
            if !askedAlone.contains(id) {
                let request = MusicCatalogResourceRequest<Song>(matching: \.id, equalTo: MusicItemID(id))
                if let s = try? await request.response().items.first {
                    cache[id] = s
                    if s.id.rawValue != id { say("mk: catalog song \(id) came back as \(s.id.rawValue)") }
                    continue
                }
            }
            if let s = await equivalent(of: id) {
                cache[id] = s
                say("mk: catalog song \(id) isn't in this storefront; playing its equivalent \(s.id.rawValue)")
            }
        }
        if !library.isEmpty {
            var request = MusicLibraryRequest<Song>()
            request.filter(matching: \.id, memberOf: library.map { MusicItemID($0) })
            for s in try await request.response().items { cache[s.id.rawValue] = s }
        }
    }

    /// "catalog" (digits) or "library" ("i.…") for a log line.
    static func idKind(_ id: String) -> String { !id.isEmpty && id.allSatisfy(\.isNumber) ? "catalog" : "library" }

    /// The storefront's equivalent of catalog song [id] that can stream, or nil (none, or the request failed).
    private func equivalent(of id: String) async -> Song? {
        guard let sf = try? await MusicDataRequest.currentCountryCode,
              let url = Self.equivalentsURL(storefront: sf, id: id) else { return nil }
        guard let response = try? await MusicDataRequest(urlRequest: URLRequest(url: url)).response(),
              let songs = try? JSONDecoder().decode(MusicItemCollection<Song>.self, from: response.data) else { return nil }
        return songs.first { $0.playParameters != nil }
    }

    /// `GET /v1/catalog/{storefront}/songs?filter[equivalents]={id}` (Apple Music API).
    static func equivalentsURL(storefront: String, id: String) -> URL? {
        guard !storefront.isEmpty, storefront.allSatisfy({ $0.isLetter }), !id.isEmpty, id.allSatisfy(\.isNumber) else { return nil }
        return URL(string: "https://api.music.apple.com/v1/catalog/\(storefront)/songs?filter%5Bequivalents%5D=\(id)")
    }

    /// A MusicKit request that Apple answered 404 (the resource isn't in the storefront).
    static func isNotFound(_ error: Error) -> Bool {
        if let e = error as? MusicDataRequest.Error { return e.status == 404 }
        return false
    }

    /// The message for a catalog id that isn't in storefront [sf] (and has no equivalent there): starts
    /// `unavailable(<sf>): ` so the JVM's toast can name the region (MacPlayerEvent.Error.unavailableIn).
    static func unavailableMessage(_ id: String, storefront sf: String) -> String {
        "\(unavailablePrefix)(\(sf)): Apple Music song \(id) isn't in the \(sf) catalog (404, no equivalent)"
    }

    /// Catalog ids asked for one by one after a batch left them out.
    static let singleLookups = 10

    /// A catalog batch's answer against what was asked: ids answered under another id. Only an unambiguous pair
    /// counts (exactly one id missing and exactly one song nobody asked for, as when the batch is one song);
    /// otherwise the missing ids are [unresolved], to be asked one at a time.
    static func matchCatalogIds(requested: [String], returned: [String]) -> (remapped: [String: String], unresolved: [String]) {
        let got = Set(returned)
        let asked = Set(requested)
        var seen = Set<String>()
        let missing = requested.filter { !got.contains($0) && seen.insert($0).inserted }
        let extra = Array(Set(returned.filter { !asked.contains($0) }))
        if missing.count == 1, extra.count == 1 { return ([missing[0]: extra[0]], []) }
        return ([:], missing)
    }

    /// The Mac's Apple Music storefront for a log line ("?" when MusicKit can't say).
    private func storefront() async -> String {
        (try? await MusicDataRequest.currentCountryCode) ?? "?"
    }

    /// What MusicKit made of segment item [i], for a failure's message: the id asked for, the song's own id and
    /// whether it can stream (no play parameters: Apple lists it but won't play it here).
    private func describeItem(_ i: Int) -> String {
        guard i >= 0, i < ids.count else { return "item \(i)" }
        let id = ids[i]
        guard let s = cache[id] else { return "\(id) (unresolved)" }
        return "\(id)" + (s.id.rawValue == id ? "" : " as \(s.id.rawValue)")
            + (s.contentRating == .explicit ? " explicit" : "")
            + (s.playParameters == nil ? " (no playParameters)" : "")
    }

    private func currentIndex() -> Int {
        let q = player.queue
        guard let cur = q.currentEntry else { return -1 }
        if let k = q.entries.firstIndex(where: { $0.id == cur.id }), q.entries.count == queuedIndices.count {
            return queuedIndices[q.entries.distance(from: q.entries.startIndex, to: k)]
        }
        if case .song(let s)? = cur.item,
           let i = ids.firstIndex(of: s.id.rawValue) ?? ids.firstIndex(where: { cache[$0]?.id == s.id }) { return i }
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
        settling = nil
        if repeatOne { setRepeatOne(false) }
        loadTask?.cancel()
        ticker.stop()
        player.stop()
    }

    func skip(to index: Int) {
        afterEdits { [weak self] in self?.skipNow(to: index) }
    }

    private func skipNow(to index: Int) {
        guard active else { return }
        guard let k = queuedIndices.firstIndex(of: index) else {
            // Left out of MusicKit's queue (see prepareQueue): load the segment again from there.
            guard index >= 0, index < ids.count else { return }
            let gen = generation
            let req = newRequest()
            settling = (req, index, false, Date())
            userPaused = false
            endedEmitted = false
            wasPlaying = false
            loadTask?.cancel()
            loadTask = Task { @MainActor [weak self] in
                await self?.load(start: index, positionMs: 0, autoplay: true, gen: gen, req: req)
            }
            return
        }
        userPaused = false
        endedEmitted = false
        wasPlaying = false
        startingUntil = Date().addingTimeInterval(3)
        let step = Self.skipStep(to: k, current: queuedIndices.firstIndex(of: currentIndex()), settling: settling != nil)
        if step == .next {
            let req = newRequest()
            settling = (req, index, false, Date())
            Task { @MainActor in
                var failed = false
                do {
                    try await player.skipToNextEntry()
                    if req == request { try await player.play() }
                } catch {
                    failed = true
                    report(error, "next", req: req)
                }
                settle(req, failed: failed)
                // The load this skip interrupted may not have started the ticker.
                if active { ticker.start() }
                tick(force: true)
            }
        } else {
            let req = restart(at: queuedSongs[k])
            settling = (req, index, false, Date())
        }
    }

    enum SkipStep: Equatable { case next, restart }

    /// How a skip reaches MusicKit queue position [k]. MusicKit's own `skipToNextEntry` moves relative to whatever entry
    /// is current when it runs, so it is used only for the entry right after the current one with no earlier skip still
    /// in flight ([settling]); otherwise that entry may be the song before an older request lands (next → previous →
    /// next clicked fast stepped from the wrong song and ended on it, YOI-138). Everything else sets the queue again,
    /// starting at [k]: absolute, and the newest request interrupts the older ones.
    static func skipStep(to k: Int, current ck: Int?, settling: Bool) -> SkipStep {
        if !settling, let ck, k == ck + 1 { return .next }
        return .restart
    }

    /// Whether MusicKit, done with the latest skip, isn't on the song it asked for (landed at [current], wanted [target])
    /// and the queue is to be set again there: once ([corrected] after that), so a MusicKit that won't go there can't
    /// loop.
    static func needsCorrection(target: Int, current: Int, corrected: Bool) -> Bool {
        !corrected && current != target
    }

    /// Whether a state tick goes to the JVM: not while a skip is still settling (MusicKit's current entry and time
    /// are from before it), unless it has taken longer than [settleTimeout] (then MusicKit's word goes).
    static func sendsState(settlingSince since: Date?, now: Date = Date()) -> Bool {
        guard let since else { return true }
        return now.timeIntervalSince(since) >= settleTimeout
    }

    /// How long a skip may hold the state ticks back.
    static let settleTimeout: TimeInterval = 10

    /// Request [req] is over. If it is the latest skip's, the skip has settled: if MusicKit isn't on the song asked
    /// for, the queue is set again there, once ([needsCorrection]).
    private func settle(_ req: Int64, failed: Bool) {
        guard let s = settling, req == request else { return }
        settling = nil
        // The latest request wasn't a skip (Play after the segment finished): nothing to check.
        guard s.req == req, !failed, active else { return }
        let cur = currentIndex()
        guard Self.needsCorrection(target: s.index, current: cur, corrected: s.corrected),
              let k = queuedIndices.firstIndex(of: s.index) else { return }
        say("mk: skip to \(s.index) landed on \(cur); setting the queue there again")
        let r = restart(at: queuedSongs[k])
        settling = (r, s.index, true, Date())
    }

    /// Removes the entries after the current one from MusicKit's queue (and from ours, so the "finished"
    /// inference sees the current entry as the last).
    func endAfterCurrent() {
        afterEdits { [weak self] in self?.endAfterCurrentNow() }
    }

    private func endAfterCurrentNow() {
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

    /// Sets the queue again starting at [song] and plays it; returns its request.
    @discardableResult
    private func restart(at song: Song) -> Int64 {
        let gen = generation
        let req = newRequest()
        startingUntil = Date().addingTimeInterval(3)
        // Kept as the load: queue edits wait for it.
        loadTask = Task { @MainActor in
            var failed = false
            do {
                let k = queuedSongs.firstIndex(where: { $0.id == song.id }) ?? 0
                try await prepareQueue(queuedSongs, queuedIndices, startAt: k, req: req)
                guard gen == generation else { return }
                // A newer request came while this one prepared: that one decides, so this one doesn't play its song.
                guard req == request else { say("mk: skip to \(song.id) superseded before play"); return }
                try await player.play()
            } catch where !(error is CancellationError) {
                failed = true
                report(error, "skip", req: req)
            } catch {
                failed = true
            }
            settle(req, failed: failed)
            if active { ticker.start() }
            tick(force: true)
        }
        return req
    }

    func seek(toMs positionMs: Int64) {
        guard active else { return }
        player.playbackTime = Double(max(0, positionMs)) / 1000
        lastPos = player.playbackTime
        tick(force: true)
    }

    // MARK: Queue edits (segment indexes, always after the current entry)

    /// Inserts [items] (song ids) so the first is segment index [index].
    func insert(_ items: [String], at index: Int) {
        edit { [weak self] in await self?.insertNow(items, at: index) }
    }

    func remove(at index: Int, count: Int) {
        edit { [weak self] in self?.removeNow(at: index, count: count) }
    }

    func move(from: Int, to: Int) {
        edit { [weak self] in self?.moveNow(from: from, to: to) }
    }

    /// A play-mode change: every entry from segment index [index] on (after the current one) becomes [items], in one
    /// edit — the entries after the current one leave MusicKit's queue and the new ones go in right after it. The song
    /// playing is never touched; if MusicKit refuses, the queue ends after it as before ([fallBack]).
    func replace(from index: Int, with items: [String]) {
        edit { [weak self] in await self?.replaceNow(from: index, with: items) }
    }

    /// Repeat one as MusicKit's own repeat mode: the song starts over by itself, without a reload.
    func setRepeatOne(_ on: Bool) {
        repeatOne = on
        player.state.repeatMode = on ? .one : MusicPlayer.RepeatMode.none
    }

    /// Runs [op] after the queue is loaded and the edits before it are done; dropped if a new queue came meanwhile.
    private func edit(_ op: @escaping @MainActor () async -> Void) {
        let prev = editTail, load = loadTask, gen = generation
        pendingEdits += 1
        editTail = Task { @MainActor [weak self] in
            await prev?.value
            await load?.value
            if let self, gen == self.generation, self.active { await op() }
            self?.pendingEdits -= 1
        }
    }

    /// Runs [op] now, or after the edits still in flight (a skip must see the queue they leave).
    private func afterEdits(_ op: @escaping @MainActor () -> Void) {
        if pendingEdits == 0 { op() } else { edit { op() } }
    }

    /// The current entry's position in MusicKit's queue, when our bookkeeping matches its entries.
    private func currentOffset() -> Int? {
        let q = player.queue
        guard q.entries.count == queuedIndices.count, let cur = q.currentEntry,
              let k = q.entries.firstIndex(where: { $0.id == cur.id }) else { return nil }
        return q.entries.distance(from: q.entries.startIndex, to: k)
    }

    private func insertNow(_ items: [String], at index: Int) async {
        guard !items.isEmpty else { return }
        let at = max(0, min(index, ids.count))
        let n = items.count
        ids.insert(contentsOf: items, at: at)
        queuedIndices = queuedIndices.map { $0 >= at ? $0 + n : $0 }
        endedEmitted = false
        if cut { return }
        let gen = generation
        do { try await resolve(items) } catch {
            guard gen == generation else { return }
            fallBack("insert: resolve \(describe(error))"); return
        }
        guard gen == generation, active, !cut else { return }
        let sf = items.contains { cache[$0] == nil && Self.idKind($0) == "catalog" } ? await storefront() : "?"
        guard gen == generation, active, !cut else { return }
        var songs: [Song] = []
        var indices: [Int] = []
        for (k, id) in items.enumerated() {
            if let song = cache[id] {
                songs.append(song); indices.append(at + k)
            } else {
                let message = Self.idKind(id) == "catalog"
                    ? Self.unavailableMessage(id, storefront: sf) : "Apple Music song \(id) not found (library)"
                emit(.error, ["\(Engine.musicKit.rawValue)", "\(gen)", "\(at + k)", message])
            }
        }
        guard !songs.isEmpty else { return }
        // MusicKit position: after every entry that comes before [at].
        let offset = queuedIndices.firstIndex(where: { $0 >= at }) ?? queuedIndices.count
        guard let cur = currentOffset(), offset > cur else { fallBack("insert: queue out of step"); return }
        let before = player.queue.entries.count
        do {
            if offset == cur + 1 {
                try await player.queue.insert(songs, position: .afterCurrentEntry)
            } else if offset == before {
                try await player.queue.insert(songs, position: .tail)
            } else {
                let entries = player.queue.entries
                player.queue.entries.insert(
                    contentsOf: songs.map { MusicPlayer.Queue.Entry($0) },
                    at: entries.index(entries.startIndex, offsetBy: offset)
                )
            }
        } catch {
            guard gen == generation else { return }
            fallBack("insert: \(describe(error))"); return
        }
        guard gen == generation else { return }
        guard player.queue.entries.count == before + songs.count, entriesMatch(songs, at: offset) else {
            fallBack("insert: MusicKit's queue has \(player.queue.entries.count) entries, expected \(before + songs.count)")
            return
        }
        queuedSongs.insert(contentsOf: songs, at: offset)
        queuedIndices.insert(contentsOf: indices, at: offset)
        tick(force: true)
    }

    private func replaceNow(from index: Int, with items: [String]) async {
        let cur = currentIndex()
        guard cur >= 0 else { fallBack("replace: no current entry"); return }
        // Out with what follows (MusicKit's entries and ours), then the new order in after the current entry.
        endAfterCurrentNow()
        let at = max(cur + 1, min(index, ids.count))
        ids = Array(ids.prefix(at))
        endedEmitted = false
        if cut || items.isEmpty { tick(force: true); return }
        await insertNow(items, at: at)
    }

    private func removeNow(at index: Int, count: Int) {
        let end = min(ids.count, index + count)
        guard index >= 0, index < end else { return }
        let n = end - index
        ids.removeSubrange(index..<end)
        let doomed = queuedIndices.indices.filter { queuedIndices[$0] >= index && queuedIndices[$0] < end }
        if !doomed.isEmpty {
            guard let cur = currentOffset(), doomed.allSatisfy({ $0 > cur }) else {
                fallBack("remove: queue out of step")
                queuedIndices = queuedIndices.map { $0 >= end ? $0 - n : $0 }
                return
            }
            let before = player.queue.entries.count
            for k in doomed.reversed() {
                let entries = player.queue.entries
                player.queue.entries.remove(at: entries.index(entries.startIndex, offsetBy: k))
            }
            for k in doomed.reversed() {
                queuedSongs.remove(at: k)
                queuedIndices.remove(at: k)
            }
            if player.queue.entries.count != before - doomed.count {
                fallBack("remove: MusicKit's queue has \(player.queue.entries.count) entries, expected \(before - doomed.count)")
            }
        }
        queuedIndices = queuedIndices.map { $0 >= end ? $0 - n : $0 }
        tick(force: true)
    }

    private func moveNow(from: Int, to: Int) {
        guard ids.indices.contains(from), ids.indices.contains(to), from != to else { return }
        ids.insert(ids.remove(at: from), at: to)
        let remap = { (i: Int) -> Int in
            if i == from { return to }
            if from < to, i > from, i <= to { return i - 1 }
            if to < from, i >= to, i < from { return i + 1 }
            return i
        }
        guard !cut, let kf = queuedIndices.firstIndex(of: from) else {
            // Not in MusicKit's queue (unresolved, or cut off): only the bookkeeping moves.
            queuedIndices = queuedIndices.map(remap)
            return
        }
        var indices = queuedIndices.map(remap)
        var songs = queuedSongs
        let song = songs.remove(at: kf)
        indices.remove(at: kf)
        let ko = indices.firstIndex(where: { $0 > to }) ?? indices.count
        guard let cur = currentOffset(), kf > cur, ko > cur else {
            queuedIndices = queuedIndices.map(remap)
            fallBack("move: queue out of step"); return
        }
        let before = player.queue.entries.count
        var entries = player.queue.entries
        entries.remove(at: entries.index(entries.startIndex, offsetBy: kf))
        entries.insert(MusicPlayer.Queue.Entry(song), at: entries.index(entries.startIndex, offsetBy: ko))
        player.queue.entries = entries
        indices.insert(to, at: ko)
        songs.insert(song, at: ko)
        queuedIndices = indices
        queuedSongs = songs
        guard player.queue.entries.count == before, entriesMatch([song], at: ko) else {
            fallBack("move: MusicKit's queue came out as \(player.queue.entries.count) entries, expected \(before)")
            return
        }
        tick(force: true)
    }

    /// MusicKit's entries from [offset] are [songs] (where an entry says what it holds).
    private func entriesMatch(_ songs: [Song], at offset: Int) -> Bool {
        let entries = player.queue.entries
        for (k, song) in songs.enumerated() {
            let i = entries.index(entries.startIndex, offsetBy: offset + k)
            guard i < entries.endIndex else { return false }
            if case .song(let s)? = entries[i].item, s.id != song.id { return false }
        }
        return true
    }

    /// MusicKit refused an edit: end after the current entry (the song plays on) and tell the JVM, which goes on from
    /// its own queue when this song ends.
    private func fallBack(_ why: String) {
        say("mk: queue edit fell back to ending after the current entry (\(why))")
        endAfterCurrentNow()
        cut = true
        emit(.cut, ["\(Engine.musicKit.rawValue)", "\(generation)"])
    }

    /// Sends a failure of [step] to the JVM, unless a newer request than [req] came since (MusicKit failed this one for
    /// it: the newer one decides; see [request]).
    private func report(_ error: Error, _ step: String, req: Int64? = nil) {
        if let req, req != request {
            say("mk: \(step) superseded (\(describe(error)))")
            return
        }
        let index = currentIndex()
        emit(.error, [
            "\(Engine.musicKit.rawValue)", "\(generation)", "\(index)",
            musicKitErrorPrefix(error) + "\(step): \(describe(error)) [song \(describeItem(index))]",
        ])
    }

    private func tick(force: Bool) {
        guard active, !queuedSongs.isEmpty else { return }
        // A skip still settling: MusicKit's entry and time are from before it (sending them moved the JVM back, and a
        // click then stepped from the wrong song, YOI-138). No "ended" inferred from them either.
        if !Self.sendsState(settlingSince: settling?.since) { return }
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
        // Repeat one: MusicKit started the song over by itself (it was near its end and is back near the start).
        if repeatOne, playing, index >= 0, index == lastIndex, lastDur > 0, lastPos >= lastDur - 3, pos + 5 < lastPos {
            emit(.looped, ["\(Engine.musicKit.rawValue)", "\(generation)"])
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
