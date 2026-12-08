import XCTest
import YoinShared
@testable import Yoin

/// Android `LyricsLoadCoordinatorTest` (YOI-48), as iOS splits it: the pure rules (`LyricsPrefetch`) and
/// NowPlayingData's queue prefetch over them (miss back-off, cancel on a new plan, join, bounded memory,
/// a hand-applied pick).
@MainActor
final class LyricsPrefetchTests: XCTestCase {
    // MARK: Rules

    func test_candidates_areTheNextTwoInPlayOrder() {
        XCTAssertEqual(LyricsPrefetch.candidateIndices(count: 5, currentIndex: 1, repeatMode: .all, external: false), [2, 3])
        XCTAssertEqual(LyricsPrefetch.candidateIndices(count: 5, currentIndex: 3, repeatMode: .off, external: false), [4])
        XCTAssertEqual(LyricsPrefetch.candidateIndices(count: 5, currentIndex: 4, repeatMode: .off, external: false), [])
        // Repeat-all wraps to the queue's start, never back to the playing song.
        XCTAssertEqual(LyricsPrefetch.candidateIndices(count: 5, currentIndex: 4, repeatMode: .all, external: false), [0, 1])
        XCTAssertEqual(LyricsPrefetch.candidateIndices(count: 2, currentIndex: 1, repeatMode: .all, external: false), [0])
    }

    func test_candidates_areNone_underRepeatOneSpotifysOwnSongOrAnEmptyQueue() {
        XCTAssertEqual(LyricsPrefetch.candidateIndices(count: 5, currentIndex: 1, repeatMode: .one, external: false), [])
        XCTAssertEqual(LyricsPrefetch.candidateIndices(count: 5, currentIndex: 1, repeatMode: .all, external: true), [])
        XCTAssertEqual(LyricsPrefetch.candidateIndices(count: 1, currentIndex: 0, repeatMode: .all, external: false), [])
        XCTAssertEqual(LyricsPrefetch.candidateIndices(count: 3, currentIndex: nil, repeatMode: .all, external: false), [])
    }

    func test_wanted_skipsTheCurrentSongAndDuplicates() {
        XCTAssertEqual(LyricsPrefetch.wanted(["a", "cur", "a", "b", "c"], current: "cur"), ["a", "b"])
        XCTAssertEqual(LyricsPrefetch.wanted(["cur"], current: "cur"), [])
    }

    func test_missBackOff_isTenMinutes() {
        let t0 = Date(timeIntervalSince1970: 1_000_000)
        XCTAssertTrue(LyricsPrefetch.mayPrefetchAfterMiss(missedAt: nil, now: t0))
        XCTAssertFalse(LyricsPrefetch.mayPrefetchAfterMiss(missedAt: t0, now: t0.addingTimeInterval(9 * 60)))
        XCTAssertTrue(LyricsPrefetch.mayPrefetchAfterMiss(missedAt: t0, now: t0.addingTimeInterval(10 * 60)))
    }

    func test_cancellations_spareTheWantedThePlayingAndTheJoined() {
        let cancel = LyricsPrefetch.cancellations(running: ["a", "b", "cur", "j"], wanted: ["b"], current: "cur",
                                                  joined: ["j"])
        XCTAssertEqual(cancel, ["a"])
    }

    func test_evictions_dropTheOldestUnprotected() {
        let order = (0..<11).map { "s\($0)" }
        XCTAssertEqual(LyricsPrefetch.evictions(order: order, protected: ["s0"]), ["s1", "s2", "s3"])
        XCTAssertEqual(LyricsPrefetch.evictions(order: Array(order.prefix(8)), protected: []), [])
        XCTAssertEqual(LyricsPrefetch.touching(["a", "b", "c"], "a"), ["b", "c", "a"])
    }

    // MARK: NowPlayingData

    private final class Calls {
        var titles: [String] = []
    }

    private func makeData(
        autoFetch: @escaping @MainActor (String, String, Int64?) async throws -> LyricsResult?
    ) -> NowPlayingData {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("np-prefetch-test-\(UUID().uuidString)")
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        addTeardownBlock { try? FileManager.default.removeItem(at: dir) }
        return NowPlayingData(
            ratings: LocalRatings(fileURL: dir.appendingPathComponent("ratings.json")),
            hearts: FavoritesStore(),
            outbox: RatingOutbox(fileURL: nil),
            userStore: LyricsUserStore(fileURL: dir.appendingPathComponent("lyrics-user.json")),
            dependencies: .init(
                autoFetch: autoFetch,
                musicBrainzNames: { _, _ in [] },
                aiHasKey: { false },
                aiResolveReleaseNames: { _, _, _, _, _, _ in nil },
                acceptLanguages: { _ in [] }
            )
        )
    }

    private func track(_ id: String) -> PlayableTrack {
        PlayableTrack(id: id, provider: AppleMusicMapping.provider, title: "Song \(id)", artist: "Artist",
                      album: "Album", albumId: "al", durationSec: 200,
                      streamURL: URL(string: "https://example.com/am/\(id)")!)
    }

    private func hit(_ text: String) -> LyricsResult {
        let lrc = "[00:01.00]\(text)\n[00:05.00]second line"
        return LyricsResult(lrc: lrc, lyrics: LrcParser.shared.parse(raw: lrc), providerName: "netease", providerSongId: "1")
    }

    private func isLines(_ s: NowPlayingData.LyricsState?) -> Bool {
        if case .lines? = s { return true }
        return false
    }

    func test_prefetch_isNotAskedAgain_withinTenMinutesOfAMiss() async {
        let calls = Calls()
        let data = makeData { title, _, _ in
            calls.titles.append(title)
            return title == "Song miss" ? nil : self.hit(title)
        }
        var clock = Date(timeIntervalSince1970: 2_000_000)
        data.now = { clock }
        let miss = track("miss")
        await data.prefetchQueued(miss, client: nil, retryDelays: [])
        XCTAssertEqual(data.lyrics[NowPlayingData.key(miss)], NowPlayingData.LyricsState.none)
        XCTAssertNotNil(data.prefetchMisses[NowPlayingData.key(miss)])
        // Eight other songs push the miss out of memory.
        for i in 0..<9 { await data.prefetchQueued(track("s\(i)"), client: nil, retryDelays: []) }
        data.planLyricsPrefetch(current: NowPlayingData.key(track("s8")), wanted: [])
        XCTAssertNil(data.lyrics[NowPlayingData.key(miss)], "evicted beyond the memory of 8")
        XCTAssertLessThanOrEqual(data.lyrics.count, LyricsPrefetch.memoryKept)
        let before = calls.titles.filter { $0 == "Song miss" }.count
        await data.prefetchQueued(miss, client: nil, retryDelays: [])
        XCTAssertEqual(calls.titles.filter { $0 == "Song miss" }.count, before, "back-off: no lookup")
        clock = clock.addingTimeInterval(LyricsPrefetch.missRetry + 1)
        await data.prefetchQueued(miss, client: nil, retryDelays: [])
        XCTAssertEqual(calls.titles.filter { $0 == "Song miss" }.count, before + 1, "asked again after 10 min")
    }

    func test_memory_keepsThePinnedSongs() async {
        let data = makeData { title, _, _ in self.hit(title) }
        for i in 0..<12 { await data.prefetchQueued(track("m\(i)"), client: nil, retryDelays: []) }
        let first = NowPlayingData.key(track("m0"))
        data.planLyricsPrefetch(current: first, wanted: [NowPlayingData.key(track("m1"))])
        XCTAssertTrue(isLines(data.lyrics[first]), "the playing song stays")
        XCTAssertTrue(isLines(data.lyrics[NowPlayingData.key(track("m1"))]), "a wanted song stays")
        XCTAssertNil(data.lyrics[NowPlayingData.key(track("m2"))], "the oldest unpinned one goes")
        XCTAssertEqual(data.lyrics.count, LyricsPrefetch.memoryKept)
    }

    func test_newPlan_cancelsAPrefetchNobodyWants() async throws {
        let data = makeData { title, _, _ in
            try await Task.sleep(for: .seconds(30))
            return self.hit(title)
        }
        let a = track("a")
        let k = NowPlayingData.key(a)
        data.planLyricsPrefetch(current: "cur", wanted: [k])
        let running = Task { await data.prefetchQueued(a, client: nil, retryDelays: []) }
        try await waitUntil { data.queuePrefetchRunning.contains(k) }
        XCTAssertEqual(data.lyrics[k], .loading)
        data.planLyricsPrefetch(current: "cur", wanted: [NowPlayingData.key(track("b"))])
        await running.value
        XCTAssertNil(data.lyrics[k], "cancelled: back to not loaded, no miss recorded")
        XCTAssertNil(data.prefetchMisses[k])
        XCTAssertFalse(data.queuePrefetchRunning.contains(k))
    }

    func test_songStartingDuringItsPrefetch_joinsIt() async throws {
        let calls = Calls()
        let gate = Gate()
        let data = makeData { title, _, _ in
            calls.titles.append(title)
            await gate.wait()
            return self.hit(title)
        }
        let a = track("a")
        let k = NowPlayingData.key(a)
        let prefetch = Task { await data.prefetchQueued(a, client: nil, retryDelays: []) }
        try await waitUntil { data.queuePrefetchRunning.contains(k) }
        // The song starts: its own load joins the running lookup, and the new plan (it is now playing) keeps it.
        let prepare = Task { await data.prepare(a, client: nil) }
        try await waitUntil { !data.queuePrefetchRunning.contains(k) }
        data.planLyricsPrefetch(current: k, wanted: [])
        gate.open()
        await prefetch.value
        await prepare.value
        XCTAssertTrue(isLines(data.lyrics[k]))
        XCTAssertEqual(calls.titles, ["Song a"], "one lookup for the song")
    }

    func test_lyricsAppliedByHand_winOverARunningPrefetch() async throws {
        let gate = Gate()
        let data = makeData { title, _, _ in
            await gate.wait()
            return self.hit("provider \(title)")
        }
        let a = track("a")
        let k = NowPlayingData.key(a)
        let prefetch = Task { await data.prefetchQueued(a, client: nil, retryDelays: []) }
        try await waitUntil { data.queuePrefetchRunning.contains(k) }
        XCTAssertTrue(data.applyUserLyrics("[00:01.00]mine", for: a))
        XCTAssertFalse(data.queuePrefetchRunning.contains(k))
        gate.open()
        await prefetch.value
        guard case .lines(let l)? = data.lyrics[k] else { return XCTFail("lyrics gone") }
        XCTAssertEqual(l.lines, ["mine"], "the late answer never refills memory over the pick")
    }

    private func waitUntil(_ condition: @MainActor () -> Bool, timeout: Duration = .seconds(5)) async throws {
        let deadline = ContinuousClock.now + timeout
        while !condition() {
            guard ContinuousClock.now < deadline else { return XCTFail("condition never held") }
            try await Task.sleep(for: .milliseconds(5))
        }
    }
}

/// Holds a fake lookup until the test lets it go.
@MainActor
private final class Gate {
    private var waiters: [CheckedContinuation<Void, Never>] = []
    private var isOpen = false

    func wait() async {
        if isOpen { return }
        await withCheckedContinuation { waiters.append($0) }
    }

    func open() {
        isOpen = true
        waiters.forEach { $0.resume() }
        waiters = []
    }
}
