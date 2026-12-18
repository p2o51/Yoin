import os
import XCTest
@testable import Yoin

/// Home screen widgets' snapshot (Widgets/WidgetSnapshot, WidgetPublisher; Android widget/, parity A-F10):
/// its encoding, its links, its words, and when the app writes a new one.
@MainActor
final class WidgetSnapshotTests: XCTestCase {
    private func snapshot(play: [WidgetSnapshot.Play] = [], memories: [WidgetSnapshot.Memory] = []) -> WidgetSnapshot {
        WidgetSnapshot(account: "p1", play: play, memories: memories, neutral: .fallback)
    }

    private let album = WidgetSnapshot.Play(entity: .album, provider: "subsonic", id: "al-1", title: "Tide",
                                            subtitle: "Wave", cover: "abc.jpg", spotify: false)
    private let memory = WidgetSnapshot.Memory(provider: "spotify", albumId: "4x", albumName: "Glow", artist: "Aurora",
                                               cover: nil, spotify: true, score: 8.75, lastHeardAt: 1_700_000_000_000,
                                               title: "Night Swim", palette: .fallback)

    func test_should_roundTrip_when_encoded() throws {
        let s = snapshot(play: [album], memories: [memory])
        let data = try WidgetStore.encode(s)
        XCTAssertEqual(WidgetStore.decode(data), s)
        // Sorted keys: the same snapshot always writes the same bytes.
        XCTAssertEqual(try WidgetStore.encode(s), data)
    }

    func test_should_readNothing_when_anotherVersionWroteIt() throws {
        var s = snapshot(play: [album])
        s.version = 99
        XCTAssertNil(WidgetStore.decode(try WidgetStore.encode(s)))
        XCTAssertNil(WidgetStore.decode(Data("not json".utf8)))
    }

    func test_should_keepNoURLs_when_written() throws {
        // Covers travel as file names only: a Subsonic cover URL carries the sign-in.
        let json = String(decoding: try WidgetStore.encode(snapshot(play: [album], memories: [memory])), as: UTF8.self)
        XCTAssertFalse(json.contains("http"))
        XCTAssertFalse(json.contains("token"))
    }

    func test_should_writeAndReload_only_when_somethingChanged() {
        let s = snapshot(play: [album])
        XCTAssertTrue(WidgetPublisher.shouldWrite(old: nil, new: s))
        XCTAssertFalse(WidgetPublisher.shouldWrite(old: s, new: s))
        var played = s
        played.play.insert(WidgetSnapshot.Play(entity: .playlist, provider: "subsonic", id: "pl", title: "Mix",
                                                subtitle: "", cover: nil, spotify: false), at: 0)
        XCTAssertTrue(WidgetPublisher.shouldWrite(old: s, new: played))
        var rated = snapshot(memories: [memory])
        let before = rated
        rated.memories[0].score = 9
        XCTAssertTrue(WidgetPublisher.shouldWrite(old: before, new: rated))
        var switched = s
        switched.account = "p2"
        XCTAssertTrue(WidgetPublisher.shouldWrite(old: s, new: switched))
    }

    func test_should_roundTripLinks_when_tapped() {
        let links: [WidgetLink] = [.open(entity: .album, provider: "subsonic", id: "al 1/x"),
                                   .play(entity: .playlist, provider: "spotify", id: "37i9"),
                                   .memory(provider: "subsonic", albumId: "al-2"), .nowPlaying, .app]
        for l in links { XCTAssertEqual(WidgetLink(url: l.url), l) }
        XCTAssertNil(WidgetLink(url: URL(string: "yoin://auth/spotify/callback")!))
        XCTAssertNil(WidgetLink(url: URL(string: "yoin://widget/open?entity=album&provider=x")!))
    }

    func test_should_sayTheScoreToOneDecimal_halfUp() {
        XCTAssertEqual(WidgetCopy.score(8.75), "8.8")
        XCTAssertEqual(WidgetCopy.score(9), "9.0")
        XCTAssertEqual(WidgetCopy.score(7.04), "7.0")
    }

    func test_should_sayHowLongAgo_inAndroidsSteps() {
        let zh = Bundle.main.preferredLocalizations.first?.hasPrefix("zh") ?? false
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        func ago(_ days: Double) -> String? {
            WidgetCopy.lastHeard(Int64((now.timeIntervalSince1970 - days * 86_400) * 1000), now: now)
        }
        XCTAssertNil(WidgetCopy.lastHeard(nil, now: now))
        XCTAssertEqual(ago(0.5), zh ? "今天" : "Today")
        XCTAssertEqual(ago(1), zh ? "1 天前" : "1 Day Ago")
        XCTAssertEqual(ago(12), zh ? "12 天前" : "12 Days Ago")
        XCTAssertEqual(ago(95), zh ? "3 个月前" : "3 Months Ago")
        XCTAssertEqual(ago(800), zh ? "2 年前" : "2 Years Ago")
    }

    func test_should_orderEligibleMemoriesForTheDay_andTimelineTheMostRecentlyHeard() {
        func m(_ id: String, played: Int64?, eligible: Bool = true) -> AlbumMemory {
            AlbumMemory(album: Album(id: MediaId(provider: "subsonic", rawId: id), title: id, artist: "", year: 0,
                                     palette: CoverPalette(a: .red, b: .green, c: .blue), tracks: []),
                        totalTracks: 1, ratedTrackCount: 0, coverage: 0, averageSongRating: nil, albumRating: 8,
                        noteCount: 0, lastWrittenAt: 1, playCount: 1, firstPlayedAt: played, lastPlayedAt: played,
                        isMemoryEligible: eligible)
        }
        let all = [m("a", played: 10), m("b", played: 30), m("c", played: 20, eligible: false), m("d", played: 5),
                   m("e", played: 40)]
        let order = WidgetPublisher.memoryOrder(MemoryDeck.Inputs(memories: all))
        // The eligible four, by key then Kotlin's seeded shuffle (n = 4 permutes [a b d e] the same on Android).
        XCTAssertEqual(Set(order.map(\.albumId)), ["a", "b", "d", "e"])
        XCTAssertEqual(order.map(\.albumId), WidgetMemoryPick.dailyOrder(["a", "b", "d", "e"]) { "subsonic:\($0)" })
        // A play reorders "recently heard" but not the day's order.
        var replayed = all
        replayed[0].lastPlayedAt = 99
        XCTAssertEqual(WidgetPublisher.memoryOrder(MemoryDeck.Inputs(memories: replayed)).map(\.albumId), order.map(\.albumId))
        let timeline = WidgetPublisher.timeline(order).map { order[$0].albumId }
        XCTAssertEqual(timeline, ["e", "b", "a", "d"])
    }

    func test_should_shuffleTheDailyOrderAsKotlinDoes() {
        // Vectors from Kotlin: (0 until n).toList().shuffled(Random(0x594F494E)) — Android MemoryWidgetPick.
        let vectors: [Int: [Int]] = [
            1: [0], 2: [0, 1], 3: [2, 1, 0], 5: [3, 1, 0, 2, 4], 8: [6, 0, 7, 4, 2, 3, 1, 5],
            13: [11, 9, 5, 0, 7, 1, 4, 10, 3, 2, 8, 6, 12],
            48: [7, 30, 34, 46, 6, 45, 22, 39, 11, 33, 13, 32, 4, 2, 8, 27, 40, 38, 20, 16, 43, 42, 37, 35, 41, 26, 31,
                 19, 23, 9, 47, 3, 10, 15, 1, 44, 24, 18, 21, 28, 14, 25, 17, 5, 12, 29, 36, 0],
        ]
        for (n, expected) in vectors {
            // Zero-padded keys sort as the numbers do.
            let order = WidgetMemoryPick.dailyOrder(Array(0..<n)) { String(format: "%03d", $0) }
            XCTAssertEqual(order, expected, "n = \(n)")
        }
    }

    func test_should_resumeAtTheSongAndSecond_elseItsPlace_elseTheNextNearTheEnd() {
        func point(_ id: String?, at sec: Double, index: Int = 0, length: Double = 0) -> WidgetSnapshot.Resume {
            .init(entity: .album, provider: "subsonic", id: "al", title: "A", subtitle: "", cover: nil, spotify: false,
                  trackId: id, trackTitle: "S", positionSec: sec, trackIndex: index, durationSec: length)
        }
        let ids = ["t1", "t2", "t3"], lengths: [Double] = [200, 180, 240]
        XCTAssertEqual(WidgetResume.start(point("t2", at: 74), ids: ids, durations: lengths), .init(index: 1, sec: 74))
        // Moved in a playlist: found by id.
        XCTAssertEqual(WidgetResume.start(point("t3", at: 10, index: 0), ids: ids, durations: lengths), .init(index: 2, sec: 10))
        // Gone: its old place, from the top, clamped.
        XCTAssertEqual(WidgetResume.start(point("gone", at: 50, index: 1), ids: ids, durations: lengths), .init(index: 1, sec: 0))
        XCTAssertEqual(WidgetResume.start(point("gone", at: 50, index: 9), ids: ids, durations: lengths), .init(index: 2, sec: 0))
        // Within 5 s of the end: the next song; the last song from its top.
        XCTAssertEqual(WidgetResume.start(point("t2", at: 176), ids: ids, durations: lengths), .init(index: 2, sec: 0))
        XCTAssertEqual(WidgetResume.start(point("t3", at: 239), ids: ids, durations: lengths), .init(index: 2, sec: 0))
        // The saved length when the list doesn't know it.
        XCTAssertEqual(WidgetResume.start(point("t1", at: 98, length: 100), ids: ids, durations: [0, 0, 0]), .init(index: 1, sec: 0))
        XCTAssertNil(WidgetResume.start(point("t1", at: 0), ids: [], durations: []))
    }

    func test_should_nameAppleMusicAlbumsWithoutTheirKind() {
        XCTAssertEqual(WidgetCopy.albumName("PT Cruiser - Single", provider: AppleMusicMapping.provider), "PT Cruiser")
        XCTAssertEqual(WidgetCopy.albumName("Saturn - EP", provider: AppleMusicMapping.provider), "Saturn")
        XCTAssertEqual(WidgetCopy.albumName("Titanic Rising", provider: AppleMusicMapping.provider), "Titanic Rising")
        // Only Apple Music writes the kind into the name.
        XCTAssertEqual(WidgetCopy.albumName("Live - Single", provider: "subsonic"), "Live - Single")
    }

    func test_should_nameCoversWithoutTheURL() {
        let ref = CoverRef(url: URL(string: "http://h:4533/rest/getCoverArt.view?id=al-1&size=300&t=secret&s=salt")!)
        let name = WidgetPublisher.coverName(ref)
        XCTAssertTrue(name.hasSuffix(".jpg"))
        XCTAssertFalse(name.contains("secret"))
        // The sign-in in the query doesn't change the file.
        let other = CoverRef(url: URL(string: "http://h:4533/rest/getCoverArt.view?id=al-1&size=300&t=other&s=x")!)
        XCTAssertEqual(WidgetPublisher.coverName(other), name)
    }

    // MARK: 11-23 redesign

    func test_should_pickOneMemoryADay_andMoveOn_when_shuffled() {
        XCTAssertEqual(WidgetMemoryPick.index(count: 4, day: 20_000, offset: 0), 0)
        XCTAssertEqual(WidgetMemoryPick.index(count: 4, day: 20_001, offset: 0), 1)
        XCTAssertEqual(WidgetMemoryPick.index(count: 4, day: 20_000, offset: 1), 1)
        XCTAssertEqual(WidgetMemoryPick.index(count: 4, day: 20_000, offset: -1), 3)
        XCTAssertEqual(WidgetMemoryPick.index(count: 0, day: 20_000, offset: 3), 0)
        for i in 0..<5 {
            let o = WidgetMemoryPick.offset(showing: i, count: 5, day: 20_003)
            XCTAssertEqual(WidgetMemoryPick.index(count: 5, day: 20_003, offset: o), i)
        }
        // Local days: 1970-01-02 is day 1 wherever the clock is.
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone(identifier: "Asia/Shanghai")!
        let d = c.date(from: DateComponents(year: 1970, month: 1, day: 2, hour: 23))!
        XCTAssertEqual(WidgetMemoryPick.day(d, calendar: c), 1)
    }

    func test_should_offerWholeSentenceExcerpts_bestFirst() {
        // A review: its first two sentences (≤ 60 weighted), then the first alone; then the shortest note.
        XCTAssertEqual(WidgetCopy.excerptCandidates(review: "吉他像一层雾。人声在雾里说话。第三句。\n第二段。", notes: ["很长的一条笔记，写了很多。", "雾。"]),
                       ["吉他像一层雾。人声在雾里说话。", "吉他像一层雾。", "雾。"])
        XCTAssertEqual(WidgetCopy.excerptCandidates(review: "It scored 8.5 overall. Second one.", notes: []),
                       ["It scored 8.5 overall. Second one.", "It scored 8.5 overall."])
        // Two sentences over the cap: the first alone.
        let long = String(repeating: "长", count: 40) + "。" + String(repeating: "句", count: 30) + "。"
        XCTAssertEqual(WidgetCopy.excerptCandidates(review: long, notes: []), [String(repeating: "长", count: 40) + "。"])
        // No review: the first (newest) note, then the shortest.
        XCTAssertEqual(WidgetCopy.excerptCandidates(review: nil, notes: ["Newest note.", "Old."]), ["Newest note.", "Old."])
        XCTAssertEqual(WidgetCopy.excerptCandidates(review: "  ", notes: []), [])
        XCTAssertEqual(WidgetCopy.weightedLength("雾ab"), 2)
    }

    func test_should_leadWithTheResumePoint_elseTheNewestItem() {
        var s = snapshot(play: [album])
        XCTAssertEqual(s.resumeOrLatest?.id, "al-1")
        XCTAssertNil(s.resumeOrLatest?.trackId)
        XCTAssertEqual(s.recents.count, 0)
        s.resume = .init(entity: .playlist, provider: "subsonic", id: "pl", title: "Mix", subtitle: "", cover: nil,
                         spotify: false, trackId: "t9", trackTitle: "Song", positionSec: 42)
        XCTAssertEqual(s.resumeOrLatest?.id, "pl")
        XCTAssertEqual(s.recents.map(\.id), ["al-1"])
        XCTAssertEqual(WidgetStore.decode(try! WidgetStore.encode(s)), s)
    }

    func test_should_readOldSnapshotsAsNothing_when_anEarlierVersion() {
        // v1 (before the redesign) and v2 (before Android's final rules): the widget waits for the app's next write.
        for version in [1, 2] {
            var s = snapshot(play: [album])
            s.version = version
            XCTAssertNil(WidgetStore.decode(try! WidgetStore.encode(s)))
        }
    }

    @MainActor
    func test_should_clampHomeScrollState_pastArrowZone() {
        let scroll = HomeScrollState()
        scroll.update(0)
        XCTAssertEqual(scroll.arrowScrolled, 0)
        XCTAssertFalse(scroll.pastArrowZone)

        scroll.update(24)
        XCTAssertEqual(scroll.arrowScrolled, 24)
        XCTAssertFalse(scroll.pastArrowZone)

        scroll.update(48)
        XCTAssertEqual(scroll.arrowScrolled, 48)
        XCTAssertFalse(scroll.pastArrowZone)

        scroll.update(49)
        XCTAssertEqual(scroll.arrowScrolled, BubbleMetrics.arrowScrollFade + 1)
        XCTAssertTrue(scroll.pastArrowZone)

        // Scrolling far down Home keeps observed arrowScrolled pinned (zero overlay churn).
        let observedChanges = OSAllocatedUnfairLock(initialState: 0)
        withObservationTracking {
            _ = scroll.arrowScrolled
            _ = scroll.pastArrowZone
        } onChange: {
            observedChanges.withLock { $0 += 1 }
        }
        scroll.update(120)
        scroll.update(900)
        scroll.update(2400)
        XCTAssertEqual(observedChanges.withLock { $0 }, 0)
        XCTAssertEqual(scroll.rawScrolled, 2400)
    }

    @MainActor
    func test_should_renderEmblemCGImageAndPNG_withCoalescedObserveWindow() {
        XCTAssertGreaterThanOrEqual(WidgetPublisher.observeCoalesce, .milliseconds(150))
        let emblem = WidgetPublisher.Emblem(score: 8.5, kind: .album, rated: [true, false, true], onCover: true)
        let cg = WidgetPublisher.emblemCGImage(emblem, palette: .placeholder("w"), dark: false)
        XCTAssertNotNil(cg)
        let png = WidgetPublisher.emblemPNG(emblem, palette: .placeholder("w"), dark: false)
        XCTAssertNotNil(png)
        XCTAssertGreaterThan(png?.count ?? 0, 100)
    }
}
